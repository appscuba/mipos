package com.example.ui.inventory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.money.MoneyMath
import com.example.core.units.UnitConverter
import com.example.data.local.db.entity.CategoryEntity
import com.example.data.license.LicenseRepository
import com.example.data.license.PlanLimits
import com.example.data.license.PlanStatus
import kotlinx.coroutines.flow.first
import com.example.data.repository.BusinessRepository
import com.example.data.repository.InventoryOverview
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.ProductWithDetails
import com.example.data.repository.SaveProductRequest
import com.example.data.repository.StockAdjustmentRequest
import com.example.ui.MODULE_UI_STATE_KEEP_ALIVE_MS
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import java.math.BigDecimal

enum class StockStatusFilter(val label: String) {
  ALL("Todos"),
  LOW_STOCK("Stock bajo"),
  OUT_OF_STOCK("Agotados"),
}

data class InventoryUiState(
  val businessId: Long = 0L,
  val isLoading: Boolean = true,
  val searchQuery: String = "",
  val selectedCategoryId: Long? = null,
  val selectedModality: ProductModality? = null,
  val stockFilter: StockStatusFilter = StockStatusFilter.ALL,
  val items: List<ProductWithDetails> = emptyList(),
  val filteredItems: List<ProductWithDetails> = emptyList(),
  /** (1.3.21, H4) Productos archivados (con foto conservada) y si se está viendo esa lista. */
  val archivedItems: List<ProductWithDetails> = emptyList(),
  val showArchived: Boolean = false,
  val categories: List<CategoryEntity> = emptyList(),
  val productCountsByCategory: Map<Long, Int> = emptyMap(),
  val gramsPerPound: BigDecimal = UnitConverter.GRAMS_PER_POUND,
  val primaryCurrency: String = "CUP",
  /** Tasa USD actual de elTOQUE (referencia del último sync), o null si no hay. */
  val eltoqueUsdRate: BigDecimal? = null,
  val totalInventoryValueBase: BigDecimal = MoneyMath.ZERO,
  val lowStockCount: Int = 0,
  val outOfStockCount: Int = 0,
  /** (1.3.17) Umbral de stock bajo por defecto para productos nuevos. */
  val defaultLowStockGrams: BigDecimal = BigDecimal.ZERO,
  val defaultLowStockUnits: BigDecimal = BigDecimal.ZERO,
  val feedbackMessage: String? = null,
  val isError: Boolean = false,
)

private data class InventoryFilters(
  val searchQuery: String = "",
  val selectedCategoryId: Long? = null,
  val selectedModality: ProductModality? = null,
  val stockFilter: StockStatusFilter = StockStatusFilter.ALL,
  /** (1.3.21, H4) Ver la lista de archivados en vez de la de activos. */
  val showArchived: Boolean = false,
)

class InventoryViewModel(
  private val businessIdFlow: StateFlow<Long>,
  private val inventoryRepository: InventoryRepository,
  private val licenseRepository: LicenseRepository? = null,
  private val businessRepository: BusinessRepository? = null,
) : ViewModel() {

  private val filters = MutableStateFlow(InventoryFilters())
  private val feedback = MutableStateFlow<Pair<String, Boolean>?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val overviewFlow = businessIdFlow.flatMapLatest { bizId ->
    if (bizId <= 0L) {
      flowOf(
        InventoryOverview(
          items = emptyList(),
          categories = emptyList(),
          gramsPerPound = UnitConverter.GRAMS_PER_POUND,
          primaryCurrency = "CUP",
          totalInventoryValueBase = MoneyMath.ZERO,
          lowStockCount = 0,
          outOfStockCount = 0,
        ),
      )
    } else {
      inventoryRepository.observeInventoryOverview(bizId)
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  private val archivedFlow = businessIdFlow.flatMapLatest { bizId ->
    if (bizId <= 0L) {
      flowOf(emptyList())
    } else {
      inventoryRepository.observeArchivedProducts(bizId)
    }
  }

  private val baseUiState: StateFlow<InventoryUiState> = combine(
    businessIdFlow,
    overviewFlow,
    filters,
    feedback,
    businessRepository?.observeEltoqueUsdRate() ?: flowOf(null),
  ) { bizId, overview, currentFilters, msg, eltoqueUsdRate ->
    val q = currentFilters.searchQuery.trim().lowercase()
    val filtered = overview.items.filter { item ->
      val matchesSearch = q.isEmpty() ||
        item.product.name.lowercase().contains(q) ||
        item.product.sku.lowercase().contains(q) ||
        item.product.barcode.lowercase().contains(q)
      val matchesCategory = currentFilters.selectedCategoryId == null ||
        item.product.categoryId == currentFilters.selectedCategoryId
      val matchesModality = currentFilters.selectedModality == null ||
        item.product.modality == currentFilters.selectedModality.code
      val matchesStock = when (currentFilters.stockFilter) {
        StockStatusFilter.ALL -> true
        StockStatusFilter.LOW_STOCK -> item.isLowStock
        StockStatusFilter.OUT_OF_STOCK -> item.isOutOfStock
      }
      matchesSearch && matchesCategory && matchesModality && matchesStock
    }

    val countsByCat = overview.items
      .mapNotNull { it.product.categoryId }
      .groupingBy { it }
      .eachCount()

    InventoryUiState(
      businessId = bizId,
      isLoading = bizId <= 0L,
      searchQuery = currentFilters.searchQuery,
      selectedCategoryId = currentFilters.selectedCategoryId,
      selectedModality = currentFilters.selectedModality,
      stockFilter = currentFilters.stockFilter,
      items = overview.items,
      filteredItems = filtered,
      showArchived = currentFilters.showArchived,
      categories = overview.categories,
      productCountsByCategory = countsByCat,
      gramsPerPound = overview.gramsPerPound,
      primaryCurrency = overview.primaryCurrency,
      eltoqueUsdRate = eltoqueUsdRate,
      totalInventoryValueBase = overview.totalInventoryValueBase,
      lowStockCount = overview.lowStockCount,
      outOfStockCount = overview.outOfStockCount,
      defaultLowStockGrams = overview.defaultLowStockGrams,
      defaultLowStockUnits = overview.defaultLowStockUnits,
      feedbackMessage = msg?.first,
      isError = msg?.second ?: false,
    )
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    // (1.3.21) El cálculo pesado (filtros, totales, agregados de
    // Room) corre en Default, no en el hilo principal, y el flujo
    // sigue vivo 5 min tras salir del módulo: volver a él no
    // re-suscribe ni recalcula nada durante la transición.
    started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
    initialValue = InventoryUiState(),
  )

  /**
   * (1.3.21, H4) Segunda etapa: los archivados se combinan aparte.
   * Un `combine` de 6 flujos no resuelve en este proyecto (el
   * compilador cae al overload vararg y no infiere los tipos), así
   * que la base usa 5 flujos y los archivados se añaden aquí con un
   * `combine` de 2. Los archivados se filtran solo por la búsqueda.
   */
  val uiState: StateFlow<InventoryUiState> = baseUiState.combine(archivedFlow) { state, archived ->
    val q = state.searchQuery.trim().lowercase()
    state.copy(
      archivedItems = archived.filter { item ->
        q.isEmpty() ||
          item.product.name.lowercase().contains(q) ||
          item.product.sku.lowercase().contains(q) ||
          item.product.barcode.lowercase().contains(q)
      },
    )
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
    initialValue = InventoryUiState(),
  )

  fun updateSearch(query: String) = filters.update { it.copy(searchQuery = query) }
  fun selectCategory(categoryId: Long?) = filters.update { it.copy(selectedCategoryId = categoryId) }
  fun selectModality(modality: ProductModality?) = filters.update { it.copy(selectedModality = modality) }
  fun selectStockFilter(filter: StockStatusFilter) = filters.update { it.copy(stockFilter = filter) }
  /** (1.3.21, H4) Cambia entre la lista de activos y la de archivados. */
  fun toggleShowArchived() = filters.update { it.copy(showArchived = !it.showArchived) }
  fun clearFeedback() { feedback.value = null }

  /** (1.3.21, H4) Reactiva un producto archivado (conserva su foto). */
  fun reactivateProduct(productId: Long) {
    val bizId = businessIdFlow.value
    if (bizId <= 0L) return
    viewModelScope.launch {
      try {
        inventoryRepository.reactivateProduct(bizId, productId)
        feedback.value = "Producto reactivado." to false
      } catch (e: Exception) {
        feedback.value = (e.message ?: "No se pudo reactivar el producto.") to true
      }
    }
  }

  fun saveProduct(request: SaveProductRequest, onSaved: (Long) -> Unit = {}) {
    viewModelScope.launch {
      try {
        val isNewProduct = request.productId == null || request.productId <= 0L
        val license = licenseRepository?.snapshot?.first()
        val plan = license?.plan() ?: PlanStatus.TRIAL
        val currentCount = uiState.value.items.size
        if (isNewProduct && plan == PlanStatus.FREE && currentCount >= PlanLimits.MAX_PRODUCTS) {
          feedback.value = "Plan gratuito: llegaste a los 30 productos. Activa una licencia para añadir más." to true
          return@launch
        }
        val id = inventoryRepository.saveProduct(request)
        feedback.value = (if (isNewProduct && plan == PlanStatus.FREE && currentCount + 1 >= PlanLimits.PRODUCT_WARNING_AT) {
          "Producto guardado correctamente. Aviso: te acercas al límite de 30 productos del plan gratuito."
        } else "Producto guardado correctamente.") to false
        onSaved(id)
      } catch (e: Exception) {
        feedback.value = (e.message ?: "No se pudo guardar el producto.") to true
      }
    }
  }

  fun saveCategory(name: String, description: String = "", colorHex: String = "#FFA510", categoryId: Long? = null) {
    val bizId = businessIdFlow.value
    if (bizId <= 0L) return
    viewModelScope.launch {
      try {
        inventoryRepository.saveCategory(
          businessId = bizId,
          categoryId = categoryId,
          name = name,
          description = description,
          colorHex = colorHex,
        )
        feedback.value = "Categoría guardada." to false
      } catch (e: Exception) {
        feedback.value = (e.message ?: "Error al guardar categoría.") to true
      }
    }
  }

  fun deleteCategory(categoryId: Long) {
    val bizId = businessIdFlow.value
    if (bizId <= 0L) return
    viewModelScope.launch {
      try {
        inventoryRepository.deleteCategory(bizId, categoryId)
        if (filters.value.selectedCategoryId == categoryId) {
          filters.update { it.copy(selectedCategoryId = null) }
        }
        feedback.value = "Categoría eliminada." to false
      } catch (e: Exception) {
        feedback.value = (e.message ?: "Error al eliminar categoría.") to true
      }
    }
  }

  fun archiveCategory(categoryId: Long) {
    val bizId = businessIdFlow.value
    if (bizId <= 0L) return
    viewModelScope.launch {
      try {
        inventoryRepository.archiveCategory(bizId, categoryId)
        if (filters.value.selectedCategoryId == categoryId) {
          filters.update { it.copy(selectedCategoryId = null) }
        }
        feedback.value = "Categoría desactivada." to false
      } catch (e: Exception) {
        feedback.value = (e.message ?: "Error al desactivar categoría.") to true
      }
    }
  }

  fun recordStockAdjustment(request: StockAdjustmentRequest, onSuccess: () -> Unit = {}) {
    viewModelScope.launch {
      try {
        inventoryRepository.recordStockAdjustment(request)
        feedback.value = "Movimiento de inventario registrado." to false
        onSuccess()
      } catch (e: Exception) {
        feedback.value = (e.message ?: "No se pudo ajustar el inventario.") to true
      }
    }
  }

  class Factory(
    private val businessIdFlow: StateFlow<Long>,
    private val inventoryRepository: InventoryRepository,
    private val licenseRepository: LicenseRepository? = null,
    private val businessRepository: BusinessRepository? = null,
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      InventoryViewModel(businessIdFlow, inventoryRepository, licenseRepository, businessRepository) as T
  }
}

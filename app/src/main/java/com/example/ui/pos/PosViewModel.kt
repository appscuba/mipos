package com.example.ui.pos

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.core.cost.CostEngine
import com.example.core.money.MoneyMath
import com.example.core.pricing.WholesalePricing
import com.example.core.units.UnitConverter
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.local.db.entity.CategoryEntity
import com.example.data.local.db.entity.CustomerEntity
import com.example.data.local.db.entity.ExchangeRateEntity
import com.example.data.local.db.entity.ProductEntity
import com.example.data.repository.BusinessRepository
import com.example.data.repository.BusinessWorkspaceSnapshot
import com.example.data.repository.ConfirmSaleRequest
import com.example.data.repository.InventoryOverview
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.ProductWithDetails
import com.example.data.repository.SaleLineInput
import com.example.data.repository.SalePaymentInput
import com.example.data.repository.SaleRepository
import com.example.data.repository.SaleWithDetails
import com.example.ui.MODULE_UI_STATE_KEEP_ALIVE_MS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

data class PosCartItem(
  val lineId: String = UUID.randomUUID().toString(),
  val productWithDetails: ProductWithDetails,
  val unitLabel: String,
  val enteredQuantity: BigDecimal,
  val conversionFactorToBase: BigDecimal,
  val overrideUnitSalePriceBase: BigDecimal? = null,
  val gramsPerPound: BigDecimal,
  /** true si la línea se cobra con precio mayorista (1.3.15). */
  val isWholesale: Boolean = false,
  /** Precio mayorista por unidad de venta, solo cuando isWholesale es true. */
  val wholesalePricePerSaleUnit: BigDecimal? = null,
  /** Precio minorista efectivo en moneda base (USD × tasa si aplica). */
  val effectiveSalePrice: BigDecimal = productWithDetails.product.salePrice,
) {
  val baseQuantityDeducted: BigDecimal
    get() = UnitConverter.toBaseUnits(enteredQuantity, conversionFactorToBase)

  /** Cantidad en unidades de venta (lb, kg, g o u según el producto). */
  val saleUnits: BigDecimal
    get() {
      val product = productWithDetails.product
      return CostEngine.toSaleUnits(
        baseQuantity = baseQuantityDeducted,
        modality = ProductModality.fromCode(product.modality),
        defaultSaleUnit = product.defaultSaleUnit,
        gramsPerPound = gramsPerPound,
      )
    }

  val lineTotalBase: BigDecimal
    get() {
      if (overrideUnitSalePriceBase != null) {
        return MoneyMath.multiply(overrideUnitSalePriceBase, enteredQuantity)
      }
      if (isWholesale && wholesalePricePerSaleUnit != null) {
        return MoneyMath.multiply(wholesalePricePerSaleUnit, saleUnits)
      }
      return MoneyMath.multiply(effectiveSalePrice, saleUnits)
    }
}

private data class PosDraftState(
  val searchQuery: String = "",
  val selectedCategoryId: Long? = null,
  val cartItems: List<PosCartItem> = emptyList(),
  val selectedCustomerId: Long? = null,
  val discountBase: BigDecimal = MoneyMath.ZERO,
  val clientRequestId: String = UUID.randomUUID().toString(),
  val isSaving: Boolean = false,
  val feedbackMessage: String? = null,
)

data class PosUiState(
  val businessId: Long = 0L,
  val business: BusinessEntity? = null,
  val products: List<ProductWithDetails> = emptyList(),
  val filteredProducts: List<ProductWithDetails> = emptyList(),
  val categories: List<CategoryEntity> = emptyList(),
  val customers: List<CustomerEntity> = emptyList(),
  val exchangeRates: List<ExchangeRateEntity> = emptyList(),
  val primaryCurrency: String = "CUP",
  val gramsPerPound: BigDecimal = UnitConverter.GRAMS_PER_POUND,
  val allowNegativeStock: Boolean = false,
  val searchQuery: String = "",
  val selectedCategoryId: Long? = null,
  val cartItems: List<PosCartItem> = emptyList(),
  val selectedCustomerId: Long? = null,
  val subtotalBase: BigDecimal = MoneyMath.ZERO,
  val discountBase: BigDecimal = MoneyMath.ZERO,
  val totalBase: BigDecimal = MoneyMath.ZERO,
  val isSaving: Boolean = false,
  val feedbackMessage: String? = null,
  val completedSale: SaleWithDetails? = null,
)

class PosViewModel(
  private val businessIdFlow: StateFlow<Long>,
  private val saleRepository: SaleRepository,
  private val inventoryRepository: InventoryRepository,
  private val businessRepository: BusinessRepository,
  private val currentUserIdProvider: () -> Long? = { null },
) : ViewModel() {

  private val draft = MutableStateFlow(PosDraftState())

  /** Comprobante de la venta que se acaba de confirmar (solo esa venta). */
  private val completedSale = MutableStateFlow<SaleWithDetails?>(null)

  @OptIn(ExperimentalCoroutinesApi::class)
  private val domainFlow = businessIdFlow.flatMapLatest { bizId ->
    if (bizId <= 0L) {
      flowOf(null)
    } else {
      combine(
        inventoryRepository.observeInventoryOverview(bizId),
        saleRepository.observeCustomers(bizId),
        saleRepository.observeExchangeRates(bizId),
        businessRepository.observeWorkspaceSnapshot(),
      ) { inventory, customers, rates, workspace ->
        PosDomainBundle(
          businessId = bizId,
          inventory = inventory,
          customers = customers,
          rates = rates,
          workspace = workspace,
        )
      }
    }
  }

  val uiState: StateFlow<PosUiState> = combine(domainFlow, draft, completedSale) { bundle, d, sale ->
    if (bundle == null) {
      PosUiState(isSaving = d.isSaving, feedbackMessage = d.feedbackMessage)
    } else {
      val q = d.searchQuery.trim().lowercase()
      val filtered = bundle.inventory.items.filter { item ->
        val matchesCat = d.selectedCategoryId == null || item.product.categoryId == d.selectedCategoryId
        val matchesQuery = q.isEmpty() ||
          item.product.name.lowercase().contains(q) ||
          item.product.sku.lowercase().contains(q) ||
          item.product.barcode.lowercase().contains(q)
        matchesCat && matchesQuery
      }

      val subtotal = d.cartItems.fold(MoneyMath.ZERO) { acc, item ->
        MoneyMath.add(acc, item.lineTotalBase)
      }
      val safeDiscount = d.discountBase.min(subtotal).max(MoneyMath.ZERO)
      val total = MoneyMath.subtract(subtotal, safeDiscount).max(MoneyMath.ZERO)

      PosUiState(
        businessId = bundle.businessId,
        business = bundle.workspace.business,
        products = bundle.inventory.items,
        filteredProducts = filtered,
        categories = bundle.inventory.categories,
        customers = bundle.customers,
        exchangeRates = bundle.rates,
        primaryCurrency = bundle.inventory.primaryCurrency,
        gramsPerPound = bundle.inventory.gramsPerPound,
        allowNegativeStock = bundle.workspace.settings?.allowNegativeStock ?: false,
        searchQuery = d.searchQuery,
        selectedCategoryId = d.selectedCategoryId,
        cartItems = d.cartItems,
        selectedCustomerId = d.selectedCustomerId,
        subtotalBase = subtotal,
        discountBase = safeDiscount,
        totalBase = total,
        isSaving = d.isSaving,
        feedbackMessage = d.feedbackMessage,
        completedSale = sale,
      )
    }
  }.flowOn(Dispatchers.Default).stateIn(
    scope = viewModelScope,
    // (1.3.21) El cálculo pesado (filtros, totales, agregados de
    // Room) corre en Default, no en el hilo principal, y el flujo
    // sigue vivo 5 min tras salir del módulo: volver a él no
    // re-suscribe ni recalcula nada durante la transición.
    started = SharingStarted.WhileSubscribed(MODULE_UI_STATE_KEEP_ALIVE_MS),
    initialValue = PosUiState(),
  )

  fun updateSearch(query: String) {
    draft.update { it.copy(searchQuery = query) }
  }

  /**
   * (1.3.17) Busca un producto por el código escaneado con la cámara y
   * lo devuelve para abrir el selector de cantidad. Si no existe, avisa
   * con el snackbar en vez de abrir nada.
   */
  fun findProductByBarcode(code: String, onFound: (ProductWithDetails) -> Unit) {
    val bizId = uiState.value.businessId
    val clean = code.trim()
    if (bizId <= 0L || clean.isEmpty()) return
    viewModelScope.launch {
      val found = inventoryRepository.getProductByBarcode(bizId, clean)
      if (found == null) {
        draft.update { it.copy(feedbackMessage = "No hay ningún producto con el código $clean.") }
      } else {
        onFound(found)
      }
    }
  }

  /** (1.3.17) Aviso cuando el usuario niega el permiso de cámara para escanear. */
  fun notifyCameraDenied() {
    draft.update { it.copy(feedbackMessage = "Sin permiso de cámara no se puede escanear.") }
  }

  fun selectCategory(categoryId: Long?) {
    draft.update { it.copy(selectedCategoryId = categoryId) }
  }

  fun selectCustomer(customerId: Long?) {
    draft.update { it.copy(selectedCustomerId = customerId) }
  }

  fun setDiscount(discountBase: BigDecimal) {
    draft.update { it.copy(discountBase = discountBase.max(MoneyMath.ZERO)) }
  }

  fun clearFeedback() {
    draft.update { it.copy(feedbackMessage = null) }
  }

  fun dismissReceipt() {
    completedSale.value = null
  }

  fun addItemToCart(
    productWithDetails: ProductWithDetails,
    unitLabel: String,
    enteredQuantity: BigDecimal,
    conversionFactorToBase: BigDecimal,
    overrideUnitSalePriceBase: BigDecimal? = null,
    onSuccess: () -> Unit,
  ) {
    if (enteredQuantity <= BigDecimal.ZERO) {
      draft.update { it.copy(feedbackMessage = "La cantidad debe ser mayor que cero.") }
      return
    }

    val state = uiState.value
    val product = productWithDetails.product
    val requestedNewBase = UnitConverter.toBaseUnits(enteredQuantity, conversionFactorToBase)
    val alreadyInCartBase = state.cartItems
      .filter { it.productWithDetails.product.id == product.id }
      .fold(BigDecimal.ZERO) { acc, line -> acc.add(line.baseQuantityDeducted) }

    if (product.trackInventory && !state.allowNegativeStock &&
      alreadyInCartBase.add(requestedNewBase) > product.stockBaseQty
    ) {
      draft.update {
        it.copy(
          feedbackMessage = "Stock insuficiente para '${product.name}'. Disponible: ${MoneyMath.formatQuantity(product.stockBaseQty)} ${product.baseUnit}.",
        )
      }
      return
    }

    draft.update { current ->
      // El precio de la línea se decide aquí, en un solo sitio: el diálogo
      // del POS solo lo previsualiza con las mismas funciones puras.
      val (isWholesale, wholesalePrice, effectivePrice) = resolveLinePricing(
        product = product,
        enteredQuantity = enteredQuantity,
        conversionFactorToBase = conversionFactorToBase,
        overrideUnitSalePriceBase = overrideUnitSalePriceBase,
        gramsPerPound = state.gramsPerPound,
      )
      // Merge identical product + unitLabel + override price if already in cart
      val existingIndex = current.cartItems.indexOfFirst {
        it.productWithDetails.product.id == product.id &&
          it.unitLabel == unitLabel &&
          it.conversionFactorToBase.compareTo(conversionFactorToBase) == 0 &&
          ((it.overrideUnitSalePriceBase == null && overrideUnitSalePriceBase == null) ||
            (it.overrideUnitSalePriceBase != null && overrideUnitSalePriceBase != null &&
              it.overrideUnitSalePriceBase.compareTo(overrideUnitSalePriceBase) == 0)) &&
          it.isWholesale == isWholesale &&
          it.effectiveSalePrice.compareTo(effectivePrice) == 0
      }

      val updatedCart = if (existingIndex >= 0) {
        current.cartItems.toMutableList().also { list ->
          val old = list[existingIndex]
          val mergedQty = old.enteredQuantity.add(enteredQuantity).setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP)
          // Al fusionar, la cantidad total puede cruzar la mínima
          // mayorista (o salir de ella): se revalúa el precio.
          val repriced = resolveLinePricing(
            product = product,
            enteredQuantity = mergedQty,
            conversionFactorToBase = old.conversionFactorToBase,
            overrideUnitSalePriceBase = old.overrideUnitSalePriceBase,
            gramsPerPound = state.gramsPerPound,
          )
          list[existingIndex] = old.copy(
            enteredQuantity = mergedQty,
            isWholesale = repriced.first,
            wholesalePricePerSaleUnit = repriced.second,
            effectiveSalePrice = repriced.third,
          )
        }
      } else {
        current.cartItems + PosCartItem(
          productWithDetails = productWithDetails,
          unitLabel = unitLabel,
          enteredQuantity = enteredQuantity.setScale(MoneyMath.QUANTITY_SCALE, RoundingMode.HALF_UP),
          conversionFactorToBase = conversionFactorToBase,
          overrideUnitSalePriceBase = overrideUnitSalePriceBase,
          gramsPerPound = state.gramsPerPound,
          isWholesale = isWholesale,
          wholesalePricePerSaleUnit = wholesalePrice,
          effectiveSalePrice = effectivePrice,
        )
      }
      current.copy(cartItems = updatedCart, feedbackMessage = null)
    }
    onSuccess()
  }

  /**
   * Decide el precio de una línea: mayorista si la cantidad en unidades de
   * venta alcanza la mínima del producto (y no es una presentación con
   * precio propio), y precio minorista = el precio guardado del producto.
   * El precio NUNCA se actualiza solo con elTOQUE (1.3.15, corrección de
   * Pedrito): el dueño lo pone a mano, o lo calcula con «Usar elTOQUE» en
   * la edición del producto.
   */
  private fun resolveLinePricing(
    product: ProductEntity,
    enteredQuantity: BigDecimal,
    conversionFactorToBase: BigDecimal,
    overrideUnitSalePriceBase: BigDecimal?,
    gramsPerPound: BigDecimal,
  ): Triple<Boolean, BigDecimal?, BigDecimal> {
    val effectivePrice = product.salePrice
    if (overrideUnitSalePriceBase != null) {
      return Triple(false, null, effectivePrice)
    }
    val baseQty = UnitConverter.toBaseUnits(enteredQuantity, conversionFactorToBase)
    val saleUnits = CostEngine.toSaleUnits(
      baseQuantity = baseQty,
      modality = ProductModality.fromCode(product.modality),
      defaultSaleUnit = product.defaultSaleUnit,
      gramsPerPound = gramsPerPound,
    )
    val wholesalePrice = WholesalePricing.resolveWholesalePrice(product, saleUnits)
    return Triple(wholesalePrice != null, wholesalePrice, effectivePrice)
  }

  fun quickAddDefaultUnit(productWithDetails: ProductWithDetails) {
    val product = productWithDetails.product
    val modality = ProductModality.fromCode(product.modality)
    val state = uiState.value
    val (unitLabel, qty, factor) = if (modality == ProductModality.WEIGHT) {
      when (product.defaultSaleUnit) {
        "KG" -> Triple("kg", BigDecimal.ONE, UnitConverter.GRAMS_PER_KILOGRAM)
        "GRAM" -> Triple("g", BigDecimal("100"), BigDecimal.ONE)
        else -> Triple("lb", BigDecimal.ONE, state.gramsPerPound)
      }
    } else {
      Triple("u", BigDecimal.ONE, BigDecimal.ONE)
    }
    addItemToCart(
      productWithDetails = productWithDetails,
      unitLabel = unitLabel,
      enteredQuantity = qty,
      conversionFactorToBase = factor,
      overrideUnitSalePriceBase = null,
      onSuccess = {},
    )
  }

  fun quickDecrementDefaultUnit(productWithDetails: ProductWithDetails) {
    val product = productWithDetails.product
    val modality = ProductModality.fromCode(product.modality)
    val state = uiState.value
    val (unitLabel, step) = if (modality == ProductModality.WEIGHT) {
      when (product.defaultSaleUnit) {
        "KG" -> "kg" to BigDecimal.ONE
        "GRAM" -> "g" to BigDecimal("100")
        else -> "lb" to BigDecimal.ONE
      }
    } else {
      "u" to BigDecimal.ONE
    }
    val matchingLine = state.cartItems.lastOrNull {
      it.productWithDetails.product.id == product.id &&
        it.unitLabel == unitLabel &&
        it.overrideUnitSalePriceBase == null
    } ?: return
    updateCartItemQuantity(matchingLine.lineId, matchingLine.enteredQuantity.subtract(step))
  }

  fun updateCartItemQuantity(lineId: String, newQty: BigDecimal) {
    if (newQty <= BigDecimal.ZERO) {
      removeCartItem(lineId)
      return
    }
    val state = uiState.value
    val target = state.cartItems.firstOrNull { it.lineId == lineId } ?: return
    val product = target.productWithDetails.product
    val otherLinesBase = state.cartItems
      .filter { it.lineId != lineId && it.productWithDetails.product.id == product.id }
      .fold(BigDecimal.ZERO) { acc, l -> acc.add(l.baseQuantityDeducted) }
    val newBase = UnitConverter.toBaseUnits(newQty, target.conversionFactorToBase)

    if (product.trackInventory && !state.allowNegativeStock && otherLinesBase.add(newBase) > product.stockBaseQty) {
      draft.update {
        it.copy(feedbackMessage = "Stock máximo alcanzado para '${product.name}'.")
      }
      return
    }

    draft.update { current ->
      current.copy(
        cartItems = current.cartItems.map { item ->
          if (item.lineId == lineId) {
            // Al cambiar la cantidad, la línea puede entrar o salir del
            // mayorista: se revalúa el precio con la cantidad nueva.
            val repriced = resolveLinePricing(
              product = product,
              enteredQuantity = newQty,
              conversionFactorToBase = item.conversionFactorToBase,
              overrideUnitSalePriceBase = item.overrideUnitSalePriceBase,
              gramsPerPound = state.gramsPerPound,
            )
            item.copy(
              enteredQuantity = newQty,
              isWholesale = repriced.first,
              wholesalePricePerSaleUnit = repriced.second,
              effectiveSalePrice = repriced.third,
            )
          } else {
            item
          }
        },
      )
    }
  }

  fun removeCartItem(lineId: String) {
    draft.update { current ->
      current.copy(cartItems = current.cartItems.filterNot { it.lineId == lineId })
    }
  }

  fun clearCart() {
    draft.update {
      it.copy(
        cartItems = emptyList(),
        discountBase = MoneyMath.ZERO,
        selectedCustomerId = null,
        clientRequestId = UUID.randomUUID().toString(),
      )
    }
  }

  fun quickCreateCustomer(name: String, phone: String, onCreated: (Long) -> Unit) {
    val bizId = uiState.value.businessId
    if (bizId <= 0L) return
    viewModelScope.launch {
      draft.update { it.copy(isSaving = true) }
      try {
        val id = saleRepository.saveCustomer(businessId = bizId, name = name, phone = phone)
        draft.update {
          it.copy(
            isSaving = false,
            selectedCustomerId = id,
            feedbackMessage = "Cliente '$name' creado",
          )
        }
        onCreated(id)
      } catch (e: Exception) {
        draft.update {
          it.copy(isSaving = false, feedbackMessage = e.message ?: "No se pudo crear el cliente.")
        }
      }
    }
  }

  fun confirmSale(
    payments: List<SalePaymentInput>,
    notes: String,
    onSuccess: (Long) -> Unit,
  ) {
    val state = uiState.value
    val currentDraft = draft.value
    if (currentDraft.isSaving) {
      draft.update { it.copy(feedbackMessage = "La venta ya se está procesando. Espera un momento.") }
      return
    }
    if (state.businessId <= 0L) {
      draft.update { it.copy(feedbackMessage = "No se pudo iniciar la venta: el negocio todavía no está cargado. Vuelve a entrar al punto de venta.") }
      return
    }
    if (state.cartItems.isEmpty()) {
      draft.update { it.copy(feedbackMessage = "Agrega al menos un producto antes de finalizar la compra.") }
      return
    }

    viewModelScope.launch {
      draft.update { it.copy(isSaving = true) }
      try {
        val saleId = saleRepository.confirmSale(
          ConfirmSaleRequest(
            businessId = state.businessId,
            customerId = state.selectedCustomerId,
            // (DINERO) La venta guarda quién la atendió para el
            // comprobante («Atendido por: nombre (rol)»).
            userId = currentUserIdProvider(),
            clientRequestId = currentDraft.clientRequestId,
            discountBase = state.discountBase,
            payments = payments,
            notes = notes,
            lines = state.cartItems.map { item ->
              SaleLineInput(
                productId = item.productWithDetails.product.id,
                productName = item.productWithDetails.product.name,
                unitLabel = item.unitLabel,
                enteredQuantity = item.enteredQuantity,
                conversionFactorToBase = item.conversionFactorToBase,
                overrideUnitSalePriceBase = item.overrideUnitSalePriceBase,
                isWholesale = item.isWholesale,
                wholesalePricePerSaleUnit = item.wholesalePricePerSaleUnit,
                effectiveSalePrice = item.effectiveSalePrice,
              )
            },
          ),
        )
        draft.update {
          it.copy(
            cartItems = emptyList(),
            discountBase = MoneyMath.ZERO,
            selectedCustomerId = null,
            clientRequestId = UUID.randomUUID().toString(),
            isSaving = false,
            feedbackMessage = "Venta confirmada correctamente",
          )
        }
        // El comprobante se carga solo para esta venta (1.3.16).
        completedSale.value = saleRepository.getSaleWithDetails(saleId)
        onSuccess(saleId)
      } catch (e: Exception) {
        draft.update {
          it.copy(
            isSaving = false,
            feedbackMessage = e.message ?: "Error al confirmar la venta.",
          )
        }
      }
    }
  }

  private data class PosDomainBundle(
    val businessId: Long,
    val inventory: InventoryOverview,
    val customers: List<CustomerEntity>,
    val rates: List<ExchangeRateEntity>,
    val workspace: BusinessWorkspaceSnapshot,
  )

  class Factory(
    private val businessIdFlow: StateFlow<Long>,
    private val saleRepository: SaleRepository,
    private val inventoryRepository: InventoryRepository,
    private val businessRepository: BusinessRepository,
    private val currentUserIdProvider: () -> Long? = { null },
  ) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      PosViewModel(
        businessIdFlow, saleRepository, inventoryRepository, businessRepository, currentUserIdProvider,
      ) as T
  }
}

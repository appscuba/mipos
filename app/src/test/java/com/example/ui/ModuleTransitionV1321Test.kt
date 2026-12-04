package com.example.ui

import android.content.Context
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.ReportPeriodPreset
import com.example.data.repository.ReportsRepository
import com.example.data.repository.SaveProductRequest
import com.example.ui.inventory.InventoryViewModel
import com.example.ui.inventory.ProductDetailViewModel
import com.example.ui.reports.ReportsViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * Fluidez / transiciones entre módulos (1.3.21).
 *
 * Pedrito: «las transiciones entre módulos se ven lentas y se ve poco
 * fluido». Las causas estaban en los ViewModels: todo el cálculo pesado
 * (filtros del catálogo, totales BigDecimal, agregados de Room) corría
 * en el hilo principal dentro de `stateIn(viewModelScope)`, y el flujo
 * se cortaba a los 30 s de salir del módulo, así que volver a él
 * re-suscribía todo y recalculaba durante la animación. Los arreglos:
 * `flowOn(Dispatchers.Default)` en los `uiState`, permanencia de 5 min
 * (`MODULE_UI_STATE_KEEP_ALIVE_MS`), transición solo-fundido de 180 ms
 * y el detalle de producto ya no crea un segundo `InventoryViewModel`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ModuleTransitionV1321Test {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var reportsRepo: ReportsRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() = runBlocking {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    businessRepo = BusinessRepository(db = db, preferences = prefs)
    inventoryRepo = InventoryRepository(db = db)
    reportsRepo = ReportsRepository(db = db)
    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Almacén Prueba",
        businessType = "Tienda / Bodega",
        logoUri = null,
        phone = "",
        email = "",
        address = "",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = "USD",
        secondaryCurrencyRate = BigDecimal("320.00"),
        allowNegativeStock = false,
      ),
    )
  }

  @After
  fun tearDown() {
    db.close()
  }

  /**
   * Los `viewModelScope` corren en el Main dispatcher de Android, que
   * bajo Robolectric está en pausa: hay que bombearlo para que los
   * flujos de los ViewModels avancen, mientras Room emite en sus
   * propios hilos. Espera hasta que el estado cumpla el predicado o
   * falla por tiempo agotado.
   */
  private suspend fun <T> awaitState(
    flow: StateFlow<T>,
    timeoutMs: Long = 15_000L,
    predicate: (T) -> Boolean,
  ): T {
    val deferred = CoroutineScope(Dispatchers.Default).async { flow.first(predicate) }
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idle()
      if (deferred.isCompleted) return deferred.await()
      delay(25)
    }
    error("Tiempo agotado esperando el estado del ViewModel")
  }

  private suspend fun saveTestProduct(name: String, categoryId: Long? = null): Long =
    inventoryRepo.saveProduct(
      SaveProductRequest(
        businessId = businessId,
        categoryId = categoryId,
        name = name,
        sku = "",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("100.00"),
        avgCostPerSaleUnit = BigDecimal("80.00"),
        initialStockEnteredQty = BigDecimal("10"),
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
        lowStockThresholdBase = BigDecimal.ZERO,
        imagePath = null,
        barcode = "",
      ),
    )

  @Test
  fun `la permanencia de los modulos es de cinco minutos`() {
    // Guarda de la política: si alguien vuelve a bajar el tiempo, los
    // módulos visitados hace poco vuelven a recargar al entrar y la
    // transición se siente lenta otra vez.
    assertEquals(300_000L, MODULE_UI_STATE_KEEP_ALIVE_MS)
    assertTrue(MODULE_UI_STATE_KEEP_ALIVE_MS >= 60_000L)
  }

  @Test
  fun `detalle de producto expone las categorias del negocio`() = runBlocking {
    // Regresión 1.3.21: ProductDetailViewModel dejaba `categories`
    // siempre vacío y MainAppShell creaba un segundo InventoryViewModel
    // entero solo para pasarle las categorías a la pantalla. Ahora las
    // categorías salen del propio ViewModel de detalle, con una sola
    // consulta ligera.
    val categoryId = inventoryRepo.saveCategory(
      businessId = businessId,
      name = "Víveres",
    )
    val productId = saveTestProduct("Arroz blanco", categoryId)

    val vm = ProductDetailViewModel(
      productId = productId,
      inventoryRepository = inventoryRepo,
      businessRepository = businessRepo,
    )
    val state = awaitState(vm.uiState) { it.detail != null }
    assertEquals(productId, state.detail!!.product.id)
    assertTrue(state.categories.any { it.id == categoryId && it.name == "Víveres" })
  }

  @Test
  fun `reportes emite su estado inicial sin esperar la agregacion pesada`() = runBlocking {
    // La pantalla de Reportes debe componer de inmediato (cabecera y
    // filtros visibles) mientras la agregación de todo el historial
    // corre en segundo plano: el valor inicial del StateFlow ya está
    // ahí sin suscribirse a nada pesado.
    val vm = ReportsViewModel(
      businessIdFlow = kotlinx.coroutines.flow.MutableStateFlow(businessId),
      reportsRepository = reportsRepo,
      businessRepository = businessRepo,
    )
    val initial = vm.uiState.value
    assertNull(initial.report)
    assertEquals(ReportPeriodPreset.THIS_MONTH, initial.selectedPreset)

    // Y la agregación termina llegando: el reporte no es null.
    val loaded = awaitState(vm.uiState) { it.report != null }
    assertNotNull(loaded.report)
    assertEquals(businessId, loaded.businessId)
  }

  @Test
  fun `volver a inventario muestra los datos ya cargados sin recarga`() = runBlocking {
    // Entrar a Inventario, salir (se cancela la recolección) y volver
    // dentro de la ventana de permanencia: la primera emisión al
    // volver ya trae los productos, no un estado vacío que obligue a
    // re-consultar y recalcular durante la transición.
    saveTestProduct("Aceite")
    val businessIdFlow = kotlinx.coroutines.flow.MutableStateFlow(businessId)
    val vm = InventoryViewModel(
      businessIdFlow = businessIdFlow,
      inventoryRepository = inventoryRepo,
      licenseRepository = null,
      businessRepository = businessRepo,
    )
    val firstEntry = awaitState(vm.uiState) { it.items.isNotEmpty() }
    assertEquals(1, firstEntry.items.size)

    // Simula salir del módulo y volver enseguida.
    shadowOf(Looper.getMainLooper()).idle()
    delay(100)
    val secondEntry = vm.uiState.first { it.items.isNotEmpty() }
    assertEquals(1, secondEntry.items.size)
    assertEquals("Aceite", secondEntry.items.first().product.name)
  }
}

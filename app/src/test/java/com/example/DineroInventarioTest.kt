package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.SaveProductRequest
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

/**
 * (DINERO) Modalidad peso ↔ unidades con stock y costo a 4 decimales.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DineroInventarioTest {

  private lateinit var db: AppDatabase
  private lateinit var inventoryRepo: InventoryRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() { runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    val businessRepo = BusinessRepository(db = db, preferences = AppPreferencesDataStore(context))
    inventoryRepo = InventoryRepository(db = db)
    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Bodega Dinero",
        businessType = "Tienda",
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

  }

  @After
  fun tearDown() {
    db.close()
  }

  private fun request(
    productId: Long? = null,
    modality: ProductModality,
    cost: String,
    stock: String = "0",
  ) = SaveProductRequest(
    productId = productId,
    businessId = businessId,
    categoryId = null,
    name = "Arroz",
    sku = "ARR",
    modality = modality,
    defaultSaleUnit = if (modality == ProductModality.WEIGHT) "POUND" else "UNIT",
    salePrice = BigDecimal("500.00"),
    avgCostPerSaleUnit = BigDecimal(cost),
    initialStockEnteredQty = BigDecimal(stock),
    initialStockUnitLabel = if (modality == ProductModality.WEIGHT) "lb" else "u",
    initialStockFactorToBase = if (modality == ProductModality.WEIGHT) {
      BigDecimal("453.59237")
    } else {
      BigDecimal.ONE
    },
  )

  @Test
  fun `cambiar de peso a unidades con stock se bloquea`() = runBlocking {
    val productId = inventoryRepo.saveProduct(
      request(modality = ProductModality.WEIGHT, cost = "300.00", stock = "10"),
    )
    val result = runCatching {
      inventoryRepo.saveProduct(
        request(productId = productId, modality = ProductModality.UNIT, cost = "300.00"),
      )
    }
    assertTrue(result.isFailure)
    assertTrue(result.exceptionOrNull()!!.message!!.contains("modalidad"))
    // El producto queda como estaba.
    val saved = db.inventoryDao().getProductById(productId)!!
    assertEquals(ProductModality.WEIGHT.code, saved.modality)
    assertEquals("g", saved.baseUnit)
  }

  @Test
  fun `cambiar de modalidad sin stock si se permite`() = runBlocking {
    val productId = inventoryRepo.saveProduct(
      request(modality = ProductModality.WEIGHT, cost = "300.00", stock = "0"),
    )
    inventoryRepo.saveProduct(
      request(productId = productId, modality = ProductModality.UNIT, cost = "300.00"),
    )
    val saved = db.inventoryDao().getProductById(productId)!!
    assertEquals(ProductModality.UNIT.code, saved.modality)
    assertEquals("u", saved.baseUnit)
  }

  @Test
  fun `editar sin tocar el costo no lo redondea a centavos`() = runBlocking {
    val productId = inventoryRepo.saveProduct(
      request(modality = ProductModality.UNIT, cost = "10.1234", stock = "5"),
    )
    var saved = db.inventoryDao().getProductById(productId)!!
    assertEquals(0, BigDecimal("10.1234").compareTo(saved.avgCostPerSaleUnit))

    // El formulario viejo enviaba el costo redondeado a 2 decimales.
    inventoryRepo.saveProduct(
      request(productId = productId, modality = ProductModality.UNIT, cost = "10.12"),
    )
    saved = db.inventoryDao().getProductById(productId)!!
    assertEquals(0, BigDecimal("10.1234").compareTo(saved.avgCostPerSaleUnit))

    // Un cambio real de costo sí se guarda, a 4 decimales.
    inventoryRepo.saveProduct(
      request(productId = productId, modality = ProductModality.UNIT, cost = "11.5678"),
    )
    saved = db.inventoryDao().getProductById(productId)!!
    assertEquals(0, BigDecimal("11.5678").compareTo(saved.avgCostPerSaleUnit))
  }
}

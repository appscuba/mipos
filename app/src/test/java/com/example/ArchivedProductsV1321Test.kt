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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

/**
 * Regresión 1.3.21 (H4, lista de archivados): archivar mueve el producto
 * a la lista de archivados (con su foto intacta) y reactivar lo devuelve
 * a la lista de activos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ArchivedProductsV1321Test {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var photosDir: File
  private var businessId: Long = 0L

  @Before
  fun setUp() = runBlocking {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    businessRepo = BusinessRepository(db = db, preferences = prefs)
    photosDir = File(context.cacheDir, "product_photos_archived_v1321").apply { mkdirs() }
    inventoryRepo = InventoryRepository(db = db, photosDir = photosDir)

    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Negocio Archivados",
        businessType = "Bodega",
        logoUri = null,
        phone = "555-8888",
        email = "",
        address = "Av Central",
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

  private fun saveRequest(
    name: String,
    barcode: String = "",
    imagePath: String? = null,
  ) = SaveProductRequest(
    productId = null,
    businessId = businessId,
    categoryId = null,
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
    imagePath = imagePath,
    barcode = barcode,
  )

  @Test
  fun `archivar mueve el producto a archivados y reactivar lo devuelve a activos`() = runBlocking {
    val temp = File(photosDir, "tmp_arch.jpg").apply { writeBytes(ByteArray(32) { 0x41 }) }
    val id = inventoryRepo.saveProduct(saveRequest(name = "Arroz", imagePath = temp.absolutePath))
    val finalPath = File(photosDir, "product_$id.jpg").absolutePath
    assertTrue(File(finalPath).exists())

    val activeBefore = inventoryRepo.observeInventoryOverview(businessId).first()
    assertTrue(activeBefore.items.any { it.product.id == id })
    assertTrue(inventoryRepo.observeArchivedProducts(businessId).first().none { it.product.id == id })

    inventoryRepo.archiveProduct(businessId, id)

    val activeAfter = inventoryRepo.observeInventoryOverview(businessId).first()
    assertTrue(activeAfter.items.none { it.product.id == id })
    val archived = inventoryRepo.observeArchivedProducts(businessId).first()
    assertEquals(listOf(id), archived.map { it.product.id })
    assertEquals(finalPath, archived.single().product.imagePath)
    assertTrue("archivar no debe borrar la foto", File(finalPath).exists())

    inventoryRepo.reactivateProduct(businessId, id)

    val activeAgain = inventoryRepo.observeInventoryOverview(businessId).first()
    assertTrue(activeAgain.items.any { it.product.id == id })
    assertTrue(inventoryRepo.observeArchivedProducts(businessId).first().none { it.product.id == id })
    assertEquals(finalPath, activeAgain.items.single { it.product.id == id }.product.imagePath)
    assertTrue(File(finalPath).exists())
  }

  @Test
  fun `reactivar con codigo de barras ya tomado falla sin cambiar nada`() = runBlocking {
    val first = inventoryRepo.saveProduct(saveRequest(name = "Primero", barcode = "12345"))
    val second = inventoryRepo.saveProduct(saveRequest(name = "Segundo", barcode = "99999"))
    inventoryRepo.archiveProduct(businessId, first)
    // El segundo toma el código del primero mientras está archivado.
    inventoryRepo.saveProduct(
      SaveProductRequest(
        productId = second,
        businessId = businessId,
        categoryId = null,
        name = "Segundo",
        sku = "",
        modality = ProductModality.UNIT,
        defaultSaleUnit = "UNIT",
        salePrice = BigDecimal("100.00"),
        avgCostPerSaleUnit = BigDecimal("80.00"),
        initialStockEnteredQty = BigDecimal("10"),
        initialStockUnitLabel = "u",
        initialStockFactorToBase = BigDecimal.ONE,
        lowStockThresholdBase = BigDecimal.ZERO,
        barcode = "12345",
      ),
    )
    try {
      inventoryRepo.reactivateProduct(businessId, first)
      fail("reactivar con código duplicado debe fallar")
    } catch (e: Exception) {
      assertTrue(e.message!!.contains("12345"))
    }
    assertFalse(inventoryRepo.observeProductDetail(first).first()!!.product.isActive)
  }
}

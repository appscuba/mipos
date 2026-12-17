package com.example

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ProductPhotoStorage
import com.example.data.backup.AutoBackupWorker
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.FinanceRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.SaveProductRequest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal

/**
 * Mejoras de la 1.3.17 a nivel de repositorio y dominio:
 * foto y código de barras del producto, aviso de stock bajo,
 * arqueo de caja con conteo de billetes, abonos parciales a
 * deudas y poda de copias automáticas.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase11V1317Test {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var financeRepo: FinanceRepository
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
    financeRepo = FinanceRepository(db = db)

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

  private suspend fun saveTestProduct(
    name: String,
    barcode: String = "",
    imagePath: String? = null,
    stockQty: BigDecimal = BigDecimal("10"),
    lowStockThreshold: BigDecimal = BigDecimal.ZERO,
  ): Long = inventoryRepo.saveProduct(
    SaveProductRequest(
      businessId = businessId,
      categoryId = null,
      name = name,
      sku = "",
      modality = ProductModality.UNIT,
      defaultSaleUnit = "UNIT",
      salePrice = BigDecimal("100.00"),
      avgCostPerSaleUnit = BigDecimal("80.00"),
      initialStockEnteredQty = stockQty,
      initialStockUnitLabel = "u",
      initialStockFactorToBase = BigDecimal.ONE,
      lowStockThresholdBase = lowStockThreshold,
      imagePath = imagePath,
      barcode = barcode,
    ),
  )

  @Test
  fun `guardar producto con codigo de barras y encontrarlo por codigo`() = runBlocking {
    val id = saveTestProduct("Aceite", barcode = "8500123456789")

    val found = inventoryRepo.getProductByBarcode(businessId, "8500123456789")
    assertNotNull(found)
    assertEquals(id, found!!.product.id)
    assertEquals("Aceite", found.product.name)
    assertEquals("8500123456789", found.product.barcode)

    // Código desconocido: null, sin romper nada.
    assertNull(inventoryRepo.getProductByBarcode(businessId, "0000000000000"))
    assertNull(inventoryRepo.getProductByBarcode(businessId, ""))
    assertNull(inventoryRepo.getProductByBarcode(businessId, "   "))
  }

  @Test
  fun `la foto del producto se guarda y se mueve a su ruta final`() = runBlocking {
    val photosDir = File(context.cacheDir, "product_photos_test").apply { mkdirs() }
    val temp = File(photosDir, "tmp_12345.jpg").apply { writeBytes(ByteArray(16) { 0x41 }) }

    val finalPath = ProductPhotoStorage.finalizePhoto(photosDir, temp.absolutePath, 7L)
    assertEquals(File(photosDir, "product_7.jpg").absolutePath, finalPath)
    assertTrue(File(finalPath).exists())
    assertFalse(temp.exists())
    assertTrue(ProductPhotoStorage.exists(finalPath))

    // Quitar la foto borra el archivo.
    ProductPhotoStorage.deletePhoto(finalPath)
    assertFalse(File(finalPath).exists())
    assertFalse(ProductPhotoStorage.exists(finalPath))
  }

  @Test
  fun `la foto elegida se copia a temporal reducida y se puede leer`() = runBlocking {
    // Regresión 1.3.20: decodeDownscaled devolvía null con CUALQUIER
    // imagen (el decode de dimensiones con inJustDecodeBounds devuelve
    // null y el `?: return null` lo tomaba por "no se pudo abrir"), así
    // que saveTempPhoto fallaba siempre y la foto no se agregaba nunca.
    val bitmap = Bitmap.createBitmap(2000, 1500, Bitmap.Config.ARGB_8888).apply {
      eraseColor(android.graphics.Color.RED)
    }
    val source = File(context.cacheDir, "foto_origen.png").apply {
      FileOutputStream(this).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }
    val tempPath = ProductPhotoStorage.saveTempPhoto(context, Uri.fromFile(source))
    val tempFile = File(tempPath)
    assertTrue(tempFile.exists())
    assertTrue(tempFile.length() > 0L)

    val decoded = ProductPhotoStorage.decodeDownscaled(context, Uri.fromFile(source))
    assertNotNull(decoded)
    assertTrue(maxOf(decoded!!.width, decoded.height) <= ProductPhotoStorage.MAX_DIMENSION_PX)
  }

  @Test
  fun `guardar producto con foto la mueve a su ruta final y la guarda en base de datos`() = runBlocking {
    // Regresión 1.3.20: el flujo completo (temporal -> product_<id>.jpg
    // -> imagePath en la BD) no tenía cobertura: el test anterior solo
    // llamaba a finalizePhoto directamente, y el repositorio de los
    // tests se creaba sin photosDir, con lo que el temporal quedaba como
    // ruta final en vez de moverse. Aquí el repositorio lleva photosDir,
    // como en la app real.
    val photosDir = File(context.cacheDir, "product_photos_repo_test").apply { mkdirs() }
    val repo = InventoryRepository(db = db, photosDir = photosDir)

    suspend fun saveWithPhoto(productId: Long?, tempPath: String?): Long =
      repo.saveProduct(
        SaveProductRequest(
          productId = productId,
          businessId = businessId,
          categoryId = null,
          name = "Arroz con foto",
          sku = "",
          modality = ProductModality.UNIT,
          defaultSaleUnit = "UNIT",
          salePrice = BigDecimal("100.00"),
          avgCostPerSaleUnit = BigDecimal("80.00"),
          initialStockEnteredQty = BigDecimal("10"),
          initialStockUnitLabel = "u",
          initialStockFactorToBase = BigDecimal.ONE,
          lowStockThresholdBase = BigDecimal.ZERO,
          imagePath = tempPath,
          barcode = "",
        ),
      )

    val temp = File(photosDir, "tmp_repo123.jpg").apply { writeBytes(ByteArray(32) { 0x42 }) }
    val id = saveWithPhoto(null, temp.absolutePath)
    val expected = File(photosDir, "product_$id.jpg").absolutePath
    val saved = repo.observeProductDetail(id).first()
    assertNotNull(saved)
    assertEquals(expected, saved!!.product.imagePath)
    assertTrue(File(expected).exists())
    assertTrue(ProductPhotoStorage.exists(saved.product.imagePath))
    assertFalse(temp.exists())

    // Editar con otra foto reemplaza el archivo sin cambiar la ruta.
    val temp2 = File(photosDir, "tmp_repo456.jpg").apply { writeBytes(ByteArray(32) { 0x43 }) }
    saveWithPhoto(id, temp2.absolutePath)
    val edited = repo.observeProductDetail(id).first()
    assertNotNull(edited)
    assertEquals(expected, edited!!.product.imagePath)
    assertTrue(File(expected).exists())
    assertFalse(temp2.exists())
  }

  @Test
  fun `el tamano de muestra reduce imagenes grandes y deja las pequenas`() {
    // Potencia de 2: 3000x2000 con tope 1024 -> 4 (750x500); 5000x4000 -> 8.
    assertEquals(4, ProductPhotoStorage.computeSampleSize(3000, 2000, 1024))
    assertEquals(1, ProductPhotoStorage.computeSampleSize(800, 600, 1024))
    assertEquals(8, ProductPhotoStorage.computeSampleSize(5000, 4000, 1024))
  }

  @Test
  fun `el aviso de stock bajo se activa cuando el stock cae al umbral o menos`() = runBlocking {
    val id = saveTestProduct("Sal", stockQty = BigDecimal("5"), lowStockThreshold = BigDecimal("10"))
    val overview = inventoryRepo.observeInventoryOverview(businessId).first()
    val item = overview.items.first { it.product.id == id }
    assertTrue(item.isLowStock)
    assertFalse(item.isOutOfStock)
    assertEquals(1, overview.lowStockCount)

    // Por encima del umbral, no hay aviso.
    val okId = saveTestProduct("Pimienta", stockQty = BigDecimal("50"), lowStockThreshold = BigDecimal("10"))
    val overview2 = inventoryRepo.observeInventoryOverview(businessId).first()
    val okItem = overview2.items.first { it.product.id == okId }
    assertFalse(okItem.isLowStock)
  }

  @Test
  fun `el arqueo cierra la caja con el total del conteo y guarda el registro`() = runBlocking {
    val sessionId = financeRepo.openCashSession(
      businessId = businessId,
      openingCashBase = BigDecimal("1000"),
      notes = "Apertura de prueba",
    )

    val closed = financeRepo.closeCashSessionWithCount(
      businessId = businessId,
      sessionId = sessionId,
      counts = mapOf(1000 to 1, 500 to 2, 100 to 3),
    )
    // Contado: 1000 + 1000 + 300 = 2300. Esperado: 1000 de apertura.
    assertEquals("CLOSED", closed.status)
    assertEquals(0, BigDecimal("2300").compareTo(closed.countedCashBase))
    assertEquals(0, BigDecimal("1000").compareTo(closed.expectedCashBase))
    assertEquals(0, BigDecimal("1300").compareTo(closed.differenceBase))

    val counts = financeRepo.observeCashCountsForSession(sessionId).first()
    assertEquals(1, counts.size)
    assertEquals("CUP:1000=1;500=2;100=3", counts[0].countsText)
    assertEquals(0, BigDecimal("2300").compareTo(counts[0].countedTotalBase))
    assertEquals(0, BigDecimal("1300").compareTo(counts[0].differenceBase))
  }

  @Test
  fun `el arqueo con faltante da diferencia negativa`() = runBlocking {
    val sessionId = financeRepo.openCashSession(
      businessId = businessId,
      openingCashBase = BigDecimal("5000"),
    )
    val closed = financeRepo.closeCashSessionWithCount(
      businessId = businessId,
      sessionId = sessionId,
      counts = mapOf(1000 to 4, 500 to 1),
    )
    assertEquals(0, BigDecimal("4500").compareTo(closed.countedCashBase))
    assertEquals(0, BigDecimal("-500").compareTo(closed.differenceBase))
  }

  @Test
  fun `los abonos parciales actualizan el saldo y quedan en el historial`() = runBlocking {
    val customerId = financeRepo.saveCustomer(businessId = businessId, name = "Juan Pérez")
    val debtId = financeRepo.createCustomerDebt(
      businessId = businessId,
      customerId = customerId,
      amountOriginal = BigDecimal("5000"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
    )

    // (1.3.21, M1) Los cobros en efectivo exigen caja abierta: se abre
    // la sesión de pruebas para que los abonos en efectivo queden en el arqueo.
    financeRepo.openCashSession(businessId, BigDecimal("100000.00"), "Caja de pruebas")

    financeRepo.collectCustomerDebt(
      businessId = businessId,
      debtId = debtId,
      amountOriginal = BigDecimal("2000"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      paymentMethod = "CASH",
    )
    var debt = db.financeDao().getDebtById(debtId)!!
    assertEquals("PARTIAL", debt.status)
    assertEquals(0, BigDecimal("2000").compareTo(debt.paidBase))
    assertEquals(0, BigDecimal("3000").compareTo(debt.remainingBase))

    financeRepo.collectCustomerDebt(
      businessId = businessId,
      debtId = debtId,
      amountOriginal = BigDecimal("1000"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      paymentMethod = "TRANSFER",
    )
    debt = db.financeDao().getDebtById(debtId)!!
    assertEquals(0, BigDecimal("2000").compareTo(debt.remainingBase))

    // Historial: dos abonos, con fecha y monto; el más reciente primero.
    val payments = financeRepo.observeDebtPayments(debtId).first()
    assertEquals(2, payments.size)
    assertEquals(0, BigDecimal("1000").compareTo(payments[0].convertedAmountBase))
    assertEquals("TRANSFER", payments[0].paymentMethod)
    assertEquals(0, BigDecimal("2000").compareTo(payments[1].convertedAmountBase))
    assertEquals("CASH", payments[1].paymentMethod)

    // El abono final salda la deuda.
    financeRepo.collectCustomerDebt(
      businessId = businessId,
      debtId = debtId,
      amountOriginal = BigDecimal("2000"),
      currencyCode = "CUP",
      exchangeRateToBase = BigDecimal.ONE,
      paymentMethod = "CASH",
    )
    debt = db.financeDao().getDebtById(debtId)!!
    assertEquals("PAID", debt.status)
    assertEquals(0, BigDecimal.ZERO.compareTo(debt.remainingBase))
    assertEquals(3, financeRepo.observeDebtPayments(debtId).first().size)
  }

  @Test
  fun `la poda de copias automaticas guarda solo las 3 mas recientes`() {
    val dir = File(context.cacheDir, "auto_backups_test").apply { mkdirs() }
    val now = System.currentTimeMillis()
    (1..5).forEach { i ->
      File(dir, "auto_$i.gcbk").apply {
        writeBytes(ByteArray(8) { i.toByte() })
        setLastModified(now - (5 - i) * 1000L)
      }
    }
    // Un archivo que no es copia automática no se toca.
    File(dir, "manual.gcbk").apply { writeBytes(ByteArray(8)) }

    AutoBackupWorker.pruneOldCopies(dir)

    val kept = dir.listFiles()!!.map { it.name }.sorted()
    assertEquals(listOf("auto_3.gcbk", "auto_4.gcbk", "auto_5.gcbk", "manual.gcbk"), kept)
    assertEquals(AutoBackupWorker.MAX_KEPT_COPIES, kept.count { it.startsWith("auto_") })
  }
}

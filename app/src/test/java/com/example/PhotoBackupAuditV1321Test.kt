package com.example

import android.content.Context
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.common.ProductPhotoStorage
import com.example.core.security.BackupCrypto
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BackupRepository
import com.example.data.repository.BusinessRepository
import com.example.data.repository.FullBackupPayload
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.InventoryRepository
import com.example.data.repository.ProductModality
import com.example.data.repository.SaveProductRequest
import com.example.ui.inventory.ProductFormDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.math.BigDecimal

/**
 * Regresión 1.3.21 (auditoría sobre la 1.3.19): fotos, respaldo y datos.
 *
 * - H4: archivar conserva la foto y reactivar la devuelve.
 * - M2: código de barras duplicado al crear y al editar.
 * - M3: el respaldo avisa de las fotos excluidas y la restauración no
 *   pisa las fotos actuales si la transacción falla.
 * - M6: Guardar no se puede tocar mientras la foto se está copiando.
 * - M8: la foto anterior sobrevive si la copia falla; las operaciones
 *   de disco ocurren fuera de la transacción.
 * - B7: sin directorio de fotos, nunca se persiste una ruta temporal.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoBackupAuditV1321Test {

  @get:Rule
  val composeTestRule = createComposeRule()

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var inventoryRepo: InventoryRepository
  private lateinit var backupRepo: BackupRepository
  private lateinit var photosDir: File
  private var businessId: Long = 0L

  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

  @Before
  fun setUp() = runBlocking {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    businessRepo = BusinessRepository(db = db, preferences = prefs)
    photosDir = File(context.cacheDir, "product_photos_v1321").apply { mkdirs() }
    inventoryRepo = InventoryRepository(db = db, photosDir = photosDir)
    backupRepo = BackupRepository(db = db, preferences = prefs, photosDir = photosDir)

    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Negocio Fotos",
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
    productId: Long? = null,
    name: String,
    barcode: String = "",
    imagePath: String? = null,
    removeImage: Boolean = false,
  ) = SaveProductRequest(
    productId = productId,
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
    removeImage = removeImage,
    barcode = barcode,
  )

  private fun tempPhoto(name: String, bytes: ByteArray): File =
    File(photosDir, name).apply { writeBytes(bytes) }

  private suspend fun productDetail(id: Long) =
    inventoryRepo.observeProductDetail(id).first()

  // H4: archivar conserva la foto y reactivar la devuelve intacta.
  @Test
  fun `archivar conserva la foto y reactivar devuelve el producto con su foto`() = runBlocking {
    val temp = tempPhoto("tmp_h4.jpg", ByteArray(32) { 0x41 })
    val id = inventoryRepo.saveProduct(saveRequest(name = "Arroz con foto", imagePath = temp.absolutePath))
    val finalPath = File(photosDir, "product_$id.jpg").absolutePath
    assertEquals(finalPath, productDetail(id)!!.product.imagePath)
    assertTrue(File(finalPath).exists())

    inventoryRepo.archiveProduct(businessId, id)
    val archived = productDetail(id)!!
    assertFalse(archived.product.isActive)
    assertEquals(finalPath, archived.product.imagePath)
    assertTrue("archivar no debe borrar la foto", File(finalPath).exists())

    inventoryRepo.reactivateProduct(businessId, id)
    val reactivated = productDetail(id)!!
    assertTrue(reactivated.product.isActive)
    assertEquals(finalPath, reactivated.product.imagePath)
    assertTrue(File(finalPath).exists())

    // Quitar la foto explícitamente sí la borra (flujo distinto de archivar).
    inventoryRepo.saveProduct(saveRequest(productId = id, name = "Arroz con foto", removeImage = true))
    assertNull(productDetail(id)!!.product.imagePath)
    assertFalse(File(finalPath).exists())
  }

  // H4: reactivar con el código ya usado por otro activo debe fallar.
  @Test
  fun `reactivar falla si otro producto activo ya usa su codigo de barras`() = runBlocking {
    val a = inventoryRepo.saveProduct(saveRequest(name = "Producto A", barcode = "1111111111111"))
    inventoryRepo.archiveProduct(businessId, a)
    inventoryRepo.saveProduct(saveRequest(name = "Producto B", barcode = "1111111111111"))

    try {
      inventoryRepo.reactivateProduct(businessId, a)
      fail("reactivar con código duplicado debe fallar")
    } catch (e: IllegalStateException) {
      assertTrue(e.message!!.contains("1111111111111"))
    }
    assertFalse(productDetail(a)!!.product.isActive)
  }

  // M2: duplicados al crear y al editar; vacío permitido; el propio código, no.
  @Test
  fun `el codigo de barras duplicado se rechaza al crear y al editar`() = runBlocking {
    val a = inventoryRepo.saveProduct(saveRequest(name = "Producto A", barcode = "2222222222222"))

    try {
      inventoryRepo.saveProduct(saveRequest(name = "Producto B", barcode = "2222222222222"))
      fail("crear con código duplicado debe fallar")
    } catch (e: IllegalStateException) {
      assertTrue(e.message!!.contains("2222222222222"))
    }

    // Sin código se pueden crear varios productos.
    inventoryRepo.saveProduct(saveRequest(name = "Sin código 1", barcode = ""))
    inventoryRepo.saveProduct(saveRequest(name = "Sin código 2", barcode = ""))

    // Editar otro producto para ponerle el código de A también falla.
    val c = inventoryRepo.saveProduct(saveRequest(name = "Producto C", barcode = "3333333333333"))
    try {
      inventoryRepo.saveProduct(saveRequest(productId = c, name = "Producto C", barcode = "2222222222222"))
      fail("editar con código duplicado debe fallar")
    } catch (e: IllegalStateException) {
      assertTrue(e.message!!.contains("2222222222222"))
    }

    // Editar A conservando su propio código sí funciona.
    inventoryRepo.saveProduct(saveRequest(productId = a, name = "Producto A editado", barcode = "2222222222222"))
    assertEquals("Producto A editado", productDetail(a)!!.product.name)
  }

  // M8: si la copia falla, la foto anterior sigue intacta y no quedan stagings.
  @Test
  fun `finalizePhoto fallido conserva la foto anterior y no deja staging`() {
    val finalFile = File(photosDir, "product_9.jpg").apply { writeBytes("OLD".toByteArray()) }
    val sourceDir = File(photosDir, "tmp_source_dir").apply { mkdirs() }

    try {
      ProductPhotoStorage.finalizePhoto(photosDir, sourceDir.absolutePath, 9L)
      fail("copiar desde un directorio debe fallar")
    } catch (e: Exception) {
      // Esperado: la copia no se puede hacer.
    }

    assertTrue("la foto anterior debe sobrevivir", finalFile.exists())
    assertEquals("OLD", finalFile.readText())
    assertTrue(
      "no debe quedar staging huérfano",
      photosDir.listFiles().orEmpty().none { it.name.startsWith("tmp_finalize") },
    )
  }

  // M8: la copia con éxito sustituye la foto y limpia el staging.
  @Test
  fun `finalizePhoto con exito sustituye la foto anterior sin dejar staging`() {
    val finalFile = File(photosDir, "product_10.jpg").apply { writeBytes("OLD".toByteArray()) }
    val temp = tempPhoto("tmp_ok.jpg", "NEW".toByteArray())

    val result = ProductPhotoStorage.finalizePhoto(photosDir, temp.absolutePath, 10L)
    assertEquals(finalFile.absolutePath, result)
    assertEquals("NEW", finalFile.readText())
    assertFalse(temp.exists())
    assertTrue(
      photosDir.listFiles().orEmpty().none { it.name.startsWith("tmp_finalize") },
    )
  }

  // B7: sin photosDir, una foto temporal nunca se persiste en BD.
  @Test
  fun `sin directorio de fotos guardar con temporal falla y no crea el producto`() = runBlocking {
    val repoSinFotos = InventoryRepository(db = db)
    val temp = tempPhoto("tmp_b7.jpg", ByteArray(16) { 0x42 })

    try {
      repoSinFotos.saveProduct(saveRequest(name = "Con foto sin dir", imagePath = temp.absolutePath))
      fail("sin photosDir debe fallar antes de crear el producto")
    } catch (e: IllegalStateException) {
      assertTrue(e.message!!.contains("foto"))
    }

    val overview = inventoryRepo.observeInventoryOverview(businessId).first()
    assertTrue(overview.items.none { it.product.name == "Con foto sin dir" })
  }

  // B7: al editar sin photosDir, la foto anterior se conserva.
  @Test
  fun `sin directorio de fotos editar con temporal falla y conserva la foto anterior`() = runBlocking {
    val temp = tempPhoto("tmp_b7b.jpg", ByteArray(16) { 0x43 })
    val id = inventoryRepo.saveProduct(saveRequest(name = "Con foto", imagePath = temp.absolutePath))
    val finalPath = File(photosDir, "product_$id.jpg").absolutePath
    assertTrue(File(finalPath).exists())

    val repoSinFotos = InventoryRepository(db = db)
    val temp2 = tempPhoto("tmp_b7c.jpg", ByteArray(16) { 0x44 })
    try {
      repoSinFotos.saveProduct(
        saveRequest(productId = id, name = "Con foto editada", imagePath = temp2.absolutePath),
      )
      fail("sin photosDir debe fallar antes de tocar el producto")
    } catch (e: IllegalStateException) {
      assertTrue(e.message!!.contains("foto"))
    }

    assertEquals(finalPath, productDetail(id)!!.product.imagePath)
    assertTrue(File(finalPath).exists())
  }

  // M3: la foto mayor de 1,5 MB se reporta como excluida, no se pierde en silencio.
  @Test
  fun `exportar avisa de la foto mayor de 1,5 MB y si incluye la pequena`() = runBlocking {
    val smallTemp = tempPhoto("tmp_small.jpg", ByteArray(32) { 0x51 })
    val smallId = inventoryRepo.saveProduct(saveRequest(name = "Foto pequeña", imagePath = smallTemp.absolutePath))
    val bigTemp = tempPhoto("tmp_big.jpg", ByteArray(32) { 0x52 })
    val bigId = inventoryRepo.saveProduct(saveRequest(name = "Foto grande", imagePath = bigTemp.absolutePath))
    // La foto grande crece después de guardarse (p. ej. restaurada desde otro teléfono).
    File(photosDir, "product_$bigId.jpg").writeBytes(ByteArray(2_000_000) { 0x53 })

    val result = backupRepo.exportEncryptedBackupWithReport(
      businessId = businessId,
      passphrase = "clave123",
      context = context,
    )
    assertTrue(result.bytes.isNotEmpty())
    assertEquals(1, result.excludedPhotos.size)
    assertEquals(bigId, result.excludedPhotos.first().id)
    assertEquals("Foto grande", result.excludedPhotos.first().name)
    assertTrue(result.excludedPhotos.first().reason.contains("1,5 MB"))

    val plain = BackupCrypto.decryptBackup(result.bytes, "clave123")
    val payload = json.decodeFromString<FullBackupPayload>(plain)
    assertTrue(payload.productPhotosBase64.containsKey(smallId))
    assertFalse(payload.productPhotosBase64.containsKey(bigId))
  }

  // M3: restaurar en otro teléfono devuelve la foto desde el respaldo.
  @Test
  fun `restaurar devuelve la foto del producto desde el respaldo`() = runBlocking {
    val temp = tempPhoto("tmp_restore.jpg", "PHOTO".toByteArray())
    val id = inventoryRepo.saveProduct(saveRequest(name = "Para restaurar", imagePath = temp.absolutePath))
    val target = File(photosDir, "product_$id.jpg")
    assertEquals("PHOTO", target.readText())

    val bytes = backupRepo.exportEncryptedBackup(
      businessId = businessId,
      passphrase = "clave123",
      context = context,
    )
    // Simular otro teléfono: el archivo ya no existe en disco.
    assertTrue(target.delete())

    val summary = backupRepo.restoreEncryptedBackup(
      context = context,
      fileBytes = bytes,
      passphrase = "clave123",
      currentBusinessId = businessId,
    )
    assertEquals(1, summary.photosRestoredCount)
    assertEquals(0, summary.photosMissingCount)
    assertTrue(target.exists())
    assertEquals("PHOTO", target.readText())
    assertEquals(target.absolutePath, productDetail(id)!!.product.imagePath)
  }

  // M3: si la transacción de restauración falla, las fotos actuales sobreviven.
  @Test
  fun `si la restauracion falla las fotos actuales siguen intactas`() = runBlocking {
    val temp = tempPhoto("tmp_atomic.jpg", "OLD".toByteArray())
    val id = inventoryRepo.saveProduct(saveRequest(name = "Original", imagePath = temp.absolutePath))
    val target = File(photosDir, "product_$id.jpg")
    assertEquals("OLD", target.readText())

    val bytes = backupRepo.exportEncryptedBackup(
      businessId = businessId,
      passphrase = "clave123",
      context = context,
    )
    // Manipular el respaldo: un producto fantasma con un negocio que no
    // existe rompe la clave foránea y la transacción debe fallar.
    val plain = BackupCrypto.decryptBackup(bytes, "clave123")
    val payload = json.decodeFromString<FullBackupPayload>(plain)
    val ghost = payload.products.first().copy(
      id = 9999L,
      businessId = 999_999L,
      name = "Fantasma",
      imagePath = "/no/existe/product_9999.jpg",
    )
    val tampered = payload.copy(
      products = payload.products + ghost,
      productPhotosBase64 = payload.productPhotosBase64 +
        (9999L to java.util.Base64.getEncoder().encodeToString("NEW".toByteArray())),
    )
    val tamperedBytes = BackupCrypto.encryptBackup(
      json.encodeToString(tampered),
      businessName = "Negocio Fotos",
      passphrase = "clave123",
    )

    try {
      backupRepo.restoreEncryptedBackup(
        context = context,
        fileBytes = tamperedBytes,
        passphrase = "clave123",
        currentBusinessId = businessId,
      )
      fail("la restauración con clave foránea rota debe fallar")
    } catch (e: Exception) {
      // Esperado: la transacción no confirma.
    }

    // La BD sigue con el producto original y la foto actual intacta.
    assertEquals("Original", productDetail(id)!!.product.name)
    assertEquals(target.absolutePath, productDetail(id)!!.product.imagePath)
    assertTrue(target.exists())
    assertEquals("OLD", target.readText())
    // La foto fantasma nunca llegó a su ruta final.
    assertFalse(File(photosDir, "product_9999.jpg").exists())
  }

  // M6: al abrir el formulario, Guardar está activo y no hay indicador de copia.
  @Test
  fun `al abrir el formulario Guardar esta activo y no hay indicador de copiando foto`() {
    composeTestRule.setContent {
      ProductFormDialog(
        businessId = businessId,
        categories = emptyList(),
        gramsPerPound = BigDecimal("453.59237"),
        primaryCurrency = "CUP",
        onSave = {},
        onDismiss = {},
      )
    }
    composeTestRule.onNodeWithTag("product_save_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("product_save_button").assertIsEnabled()
    composeTestRule.onAllNodesWithTag("product_photo_copying_indicator").assertCountEquals(0)
  }
}

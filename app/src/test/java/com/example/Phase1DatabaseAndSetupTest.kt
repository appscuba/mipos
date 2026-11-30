package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.db.AppDatabase
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.BusinessRepository
import com.example.data.repository.InitialBusinessSetupRequest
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
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Phase1DatabaseAndSetupTest {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var repository: BusinessRepository

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    repository = BusinessRepository(db = db, preferences = prefs)
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `configuracion inicial persiste negocio monedas equivalencia roles y categorias`() = runBlocking {
    val businessId = repository.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Mercado Central",
        businessType = "Tienda / Bodega",
        logoUri = null,
        phone = "5551234",
        email = "ventas@mercadocentral.cu",
        address = "Calle Real #10",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = "USD",
        secondaryCurrencyRate = BigDecimal("320.0000"),
        allowNegativeStock = false,
      ),
    )

    assertTrue(businessId > 0L)
    val snapshot = repository.observeWorkspaceSnapshot().first()
    assertNotNull(snapshot.business)
    assertEquals("Mercado Central", snapshot.business?.name)
    assertEquals("CUP", snapshot.business?.primaryCurrency)
    // (1.3.12) La equivalencia guardada es siempre la internacional fija.
    assertEquals(0, BigDecimal("453.59237").compareTo(snapshot.settings?.gramsPerPound))
    assertEquals(2, snapshot.exchangeRates.size)
    assertEquals(5, snapshot.categoriesCount)
    // The setup seeds the complete expense catalog, including operating costs
    // needed for accurate profit and cash-flow reporting.
    assertEquals(14, snapshot.expenseCategoriesCount)
    val expenseCategoryNames = db.catalogDao().observeExpenseCategories(businessId).first()
      .map { it.name }
      .toSet()
    assertTrue("Debe incluir salarios", "Salarios" in expenseCategoryNames)
    assertTrue("Debe incluir transporte", "Transporte" in expenseCategoryNames)

    val ownerRole = db.securityDao().getRoleByCode("OWNER")
    val clerkRole = db.securityDao().getRoleByCode("CLERK")
    assertNotNull(ownerRole)
    assertNotNull(clerkRole)
    val ownerPermissions = db.securityDao().getPermissionsForRole(ownerRole!!.id)
    val clerkPermissions = db.securityDao().getPermissionsForRole(clerkRole!!.id)
    assertTrue(ownerPermissions.size >= 11)
    assertEquals(2, clerkPermissions.size)

    val userPrefs = prefs.preferencesFlow.first()
    assertTrue(userPrefs.isOnboardingCompleted)
    assertEquals(businessId, userPrefs.activeBusinessId)
  }

  @Test
  fun `actualizar configuracion mantiene la equivalencia internacional y registra auditoria`() = runBlocking {
    val businessId = repository.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Café Habana",
        businessType = "Cafetería / Restaurante",
        logoUri = null,
        phone = "",
        email = "",
        address = "",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = null,
        secondaryCurrencyRate = null,
        allowNegativeStock = false,
      ),
    )

    repository.updateBusinessSettings(
      businessId = businessId,
      businessName = "Café Habana Express",
      businessType = "Cafetería / Restaurante",
      logoUri = null,
      phone = "5559999",
      email = "",
      address = "Obispo 25",
      primaryCurrency = "CUP",
      allowNegativeStock = true,
    )

    val snapshot = repository.observeWorkspaceSnapshot().first()
    assertEquals("Café Habana Express", snapshot.business?.name)
    // (1.3.12) Actualizar la configuración no cambia la equivalencia:
    // siempre es la internacional fija.
    assertEquals(0, BigDecimal("453.59237").compareTo(snapshot.settings?.gramsPerPound))
    assertEquals(true, snapshot.settings?.allowNegativeStock)

    val logs = db.securityDao().observeRecentAuditLogs(businessId).first()
    assertTrue(logs.any { it.action == "SETTINGS_UPDATED" })
  }

  @Test
  fun `migracion limpia la uri content vieja del logo`() = runBlocking {
    repository.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Mercado Central",
        businessType = "Tienda / Bodega",
        logoUri = "content://com.android.providers.media.documents/document/image%3A123",
        phone = "5551234",
        email = "ventas@mercadocentral.cu",
        address = "Calle Real #10",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = null,
        secondaryCurrencyRate = null,
        allowNegativeStock = false,
      ),
    )

    repository.migrateStaleBusinessLogo(context)

    // (1.3.13) La URI content:// de antes de la 1.3.11 ya no se puede
    // leer: se limpia para que Inicio muestre el icono en vez del
    // círculo vacío.
    val snapshot = repository.observeWorkspaceSnapshot().first()
    assertNull(snapshot.business?.logoUri)
  }

  @Test
  fun `migracion conserva el logo interno existente y limpia el archivo ausente`() = runBlocking {
    val logosDir = java.io.File(context.filesDir, "business").apply { mkdirs() }
    val logoFile = java.io.File(logosDir, "store_logo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    repository.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Mercado Central",
        businessType = "Tienda / Bodega",
        logoUri = android.net.Uri.fromFile(logoFile).toString(),
        phone = "5551234",
        email = "ventas@mercadocentral.cu",
        address = "Calle Real #10",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = null,
        secondaryCurrencyRate = null,
        allowNegativeStock = false,
      ),
    )

    repository.migrateStaleBusinessLogo(context)

    var snapshot = repository.observeWorkspaceSnapshot().first()
    assertEquals(android.net.Uri.fromFile(logoFile).toString(), snapshot.business?.logoUri)

    // Si el archivo interno desaparece, la URI también se limpia.
    logoFile.delete()
    repository.migrateStaleBusinessLogo(context)
    snapshot = repository.observeWorkspaceSnapshot().first()
    assertNull(snapshot.business?.logoUri)
  }

  @Test
  fun `guardar solo el logo persiste sin tocar el resto`() = runBlocking {
    val businessId = repository.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Mercado Central",
        businessType = "Tienda / Bodega",
        logoUri = null,
        phone = "5551234",
        email = "ventas@mercadocentral.cu",
        address = "Calle Real #10",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = null,
        secondaryCurrencyRate = null,
        allowNegativeStock = false,
      ),
    )

    repository.updateBusinessLogo(businessId, "file:///data/logo.jpg")

    val snapshot = repository.observeWorkspaceSnapshot().first()
    assertEquals("file:///data/logo.jpg", snapshot.business?.logoUri)
    assertEquals("Mercado Central", snapshot.business?.name)
    assertEquals("CUP", snapshot.business?.primaryCurrency)
  }
}

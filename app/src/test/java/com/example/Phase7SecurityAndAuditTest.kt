package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.PinHasher
import com.example.data.local.db.AppDatabase
import com.example.data.local.db.entity.AuditLogEntity
import com.example.data.preferences.AppPreferencesDataStore
import com.example.data.repository.AppPermissions
import com.example.data.repository.BusinessRepository
import com.example.data.repository.InitialBusinessSetupRequest
import com.example.data.repository.SecurityRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class Phase7SecurityAndAuditTest {

  private lateinit var context: Context
  private lateinit var db: AppDatabase
  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var businessRepo: BusinessRepository
  private lateinit var securityRepo: SecurityRepository
  private var businessId: Long = 0L

  @Before
  fun setUp() = runBlocking {
    context = ApplicationProvider.getApplicationContext()
    db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    prefs = AppPreferencesDataStore(context)
    businessRepo = BusinessRepository(db = db, preferences = prefs)
    securityRepo = SecurityRepository(db = db, preferences = prefs)

    businessId = businessRepo.completeInitialSetup(
      InitialBusinessSetupRequest(
        businessName = "Tienda Segura",
        businessType = "Tienda",
        logoUri = null,
        phone = "",
        email = "",
        address = "",
        primaryCurrency = "CUP",
        secondaryCurrencyCode = null,
        secondaryCurrencyRate = null,
        gramsPerPound = BigDecimal("500"),
        allowNegativeStock = false,
      ),
    )
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `pin hasher verifica pin correcto rechaza incorrecto y gestiona roles propietario vs dependiente`() = runBlocking {
    val hash = PinHasher.hashPin("4821")
    assertFalse(hash.contains("4821"))
    assertTrue(PinHasher.verifyPin("4821", hash))
    assertFalse(PinHasher.verifyPin("9999", hash))

    val owner = db.securityDao().observeUsers(businessId).first().first()
    val clerkId = securityRepo.createUser(
      businessId = businessId,
      fullName = "Marta Cajera",
      username = "marta",
      roleCode = "CLERK",
      pin = "1234",
      actorUserId = owner.id,
    )

    // Dependiente puede vender y cerrar caja, pero no acceder a reportes ni crear usuarios
    securityRepo.requirePermission(clerkId, AppPermissions.POS_SELL)
    securityRepo.requirePermission(clerkId, AppPermissions.CASH_CLOSE)

    var deniedReports = false
    try {
      securityRepo.requirePermission(clerkId, AppPermissions.REPORTS_COST_PROFIT)
    } catch (_: IllegalArgumentException) {
      deniedReports = true
    }
    assertTrue(deniedReports)

    // Cambiar usuario a Marta exige PIN válido
    var rejectedWrongPin = false
    try {
      securityRepo.switchUser(businessId, clerkId, "0000")
    } catch (_: IllegalArgumentException) {
      rejectedWrongPin = true
    }
    assertTrue(rejectedWrongPin)

    securityRepo.switchUser(businessId, clerkId, "1234")
    val session = securityRepo.observeActiveSession(flowOf(businessId)).first()
    assertTrue(session.hasPermission(AppPermissions.POS_SELL))
    assertFalse(session.hasPermission(AppPermissions.REPORTS_COST_PROFIT))
    assertFalse(session.hasPermission(AppPermissions.USERS_MANAGE))

    // Bloquear y desbloquear sesión con PIN
    securityRepo.lockSession()
    assertTrue(securityRepo.observeActiveSession(flowOf(businessId)).first().isPinLocked)
    assertFalse(securityRepo.unlockSession(clerkId, "5555"))
    assertTrue(securityRepo.unlockSession(clerkId, "1234"))
    assertFalse(securityRepo.observeActiveSession(flowOf(businessId)).first().isPinLocked)

    // Bitácora de auditoría registra creación y cambio de usuario
    val logs = securityRepo.observeAuditLogs(businessId).first()
    assertTrue(logs.any { it.action == "USER_CREATED" })
    assertTrue(logs.any { it.action == "USER_SWITCHED" })
    assertTrue(logs.any { it.action == "SESSION_UNLOCKED" })
  }

  @Test
  fun `administrador puede editar usuario y el pin queda intacto`() = runBlocking {
    val owner = db.securityDao().observeUsers(businessId).first().first()
    val clerkId = securityRepo.createUser(
      businessId = businessId,
      fullName = "Marta Cajera",
      username = "marta",
      roleCode = "CLERK",
      pin = "1234",
      actorUserId = owner.id,
    )

    securityRepo.updateUser(
      businessId = businessId,
      targetUserId = clerkId,
      fullName = "Marta Vendedora",
      username = "martav",
      roleCode = "CLERK",
      actorUserId = owner.id,
    )
    val updated = db.securityDao().getUserById(clerkId)!!
    assertEquals("Marta Vendedora", updated.fullName)
    assertEquals("martav", updated.username)
    // El PIN no se toca al editar: sigue siendo el mismo.
    assertTrue(PinHasher.verifyPin("1234", updated.pinHash!!))

    // El dependiente no puede editar usuarios.
    var deniedEdit = false
    try {
      securityRepo.updateUser(businessId, clerkId, "Otra", "otra", "CLERK", clerkId)
    } catch (_: IllegalArgumentException) {
      deniedEdit = true
    }
    assertTrue(deniedEdit)

    // No se puede degradar al último Propietario activo.
    var deniedDemote = false
    try {
      securityRepo.updateUser(businessId, owner.id, owner.fullName, owner.username, "CLERK", owner.id)
    } catch (_: IllegalArgumentException) {
      deniedDemote = true
    }
    assertTrue(deniedDemote)
  }

  @Test
  fun `administrador puede eliminar usuario y quedan reglas de proteccion`() = runBlocking {
    val owner = db.securityDao().observeUsers(businessId).first().first()
    val clerkId = securityRepo.createUser(
      businessId = businessId,
      fullName = "Marta Cajera",
      username = "marta",
      roleCode = "CLERK",
      pin = "1234",
      actorUserId = owner.id,
    )

    // El dependiente no puede eliminar usuarios.
    var deniedDelete = false
    try {
      securityRepo.deleteUser(businessId, clerkId, clerkId)
    } catch (_: IllegalArgumentException) {
      deniedDelete = true
    }
    assertTrue(deniedDelete)

    // No se puede eliminar el usuario activo en sesión.
    var deniedSelfDelete = false
    try {
      securityRepo.deleteUser(businessId, owner.id, owner.id)
    } catch (_: IllegalArgumentException) {
      deniedSelfDelete = true
    }
    assertTrue(deniedSelfDelete)

    // Eliminar: el usuario desaparece y queda en la bitácora.
    securityRepo.deleteUser(businessId, clerkId, owner.id)
    assertNull(db.securityDao().getUserById(clerkId))
    val logs = securityRepo.observeAuditLogs(businessId).first()
    assertTrue(logs.any { it.action == "USER_DELETED" })
  }

  @Test
  fun `propietario vacia bitacora y queda registrado el ultimo vaciado`() = runBlocking {
    val owner = db.securityDao().observeUsers(businessId).first().first()
    // La configuración inicial ya deja registros (p. ej. BUSINESS_CONFIGURED).
    val existing = securityRepo.observeAuditLogs(businessId).first().size
    db.securityDao().insertAuditLog(
      AuditLogEntity(businessId = businessId, userId = owner.id, action = "SALE_CREATED", entityType = "SALE", details = "Venta V-00001"),
    )
    db.securityDao().insertAuditLog(
      AuditLogEntity(businessId = businessId, userId = owner.id, action = "PRODUCT_CREATED", entityType = "PRODUCT", details = "Producto Arroz"),
    )

    val deleted = securityRepo.clearAuditLogs(businessId = businessId, actorUserId = owner.id)
    assertEquals(existing + 2, deleted)

    val remaining = securityRepo.observeAuditLogs(businessId).first()
    assertEquals(1, remaining.size)
    assertEquals("AUDIT_LOG_CLEARED", remaining.first().action)
    assertTrue(remaining.first().details.contains("${existing + 2} registros"))
  }

  @Test
  fun `dependiente no puede vaciar la bitacora`() = runBlocking {
    val owner = db.securityDao().observeUsers(businessId).first().first()
    val clerkId = securityRepo.createUser(
      businessId = businessId,
      fullName = "Marta Cajera",
      username = "marta",
      roleCode = "CLERK",
      pin = "1234",
      actorUserId = owner.id,
    )

    var denied = false
    try {
      securityRepo.clearAuditLogs(businessId = businessId, actorUserId = clerkId)
    } catch (_: IllegalArgumentException) {
      denied = true
    }
    assertTrue(denied)
    // La bitácora no se tocó.
    assertTrue(securityRepo.observeAuditLogs(businessId).first().none { it.action == "AUDIT_LOG_CLEARED" })
  }
}

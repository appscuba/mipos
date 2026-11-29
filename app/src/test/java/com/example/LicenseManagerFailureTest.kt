package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.license.LicenseApiClient
import com.example.data.license.LicenseApiException
import com.example.data.license.LicenseManager
import com.example.data.license.LicenseResponse
import com.example.data.license.LicenseRules
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.SocketException

/**
 * Tests del mensaje de error de validación de licencia: la app debe
 * decir la causa REAL (servidor lento, error HTTP, app sin permiso
 * de red) en lugar del genérico «sin conexión».
 *
 * La causa raíz del error reportado por Pedrito: el APK de la rama
 * PR #6 no tenía el permiso INTERNET en el manifiesto, así que
 * Android negaba el socket (EACCES / Permission denied) aunque el
 * teléfono tuviera 4G. La rama combinada sí lo tiene (viene del
 * PR #3); este test fija que ese fallo se reporte como falta de
 * permiso de la app, no como falta de conexión.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LicenseManagerFailureTest {

  private class FakeClient(
    private val result: Result<LicenseResponse>,
  ) : LicenseApiClient("https://example.invalid", "mipos") {
    override suspend fun validate(
      licenseKey: String,
      installationId: String,
      appVersion: String,
    ): Result<LicenseResponse> = result

    override suspend fun activate(
      licenseKey: String,
      installationId: String,
      appVersion: String,
    ): Result<LicenseResponse> = result
  }

  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var context: Context

  @Before
  fun setup() {
    context = ApplicationProvider.getApplicationContext()
    prefs = AppPreferencesDataStore(context)
  }

  private fun managerWith(result: Result<LicenseResponse>) =
    LicenseManager(context, prefs, FakeClient(result))

  @Test
  fun `servidor lento dice que tardo demasiado y no sin conexion`() = runBlocking {
    prefs.saveLicenseKey("PROBE-KEY-0000")
    val result = managerWith(
      Result.failure(LicenseApiException.Timeout(SocketException("timeout")))
    ).check()
    assertEquals(LicenseManager.State.BLOCKED, result.state)
    assertTrue(result.message.contains("tardó demasiado"))
    assertTrue(!result.message.contains("Sin conexión"))
  }

  @Test
  fun `error HTTP del servidor dice el codigo`() = runBlocking {
    prefs.saveLicenseKey("PROBE-KEY-0000")
    val result = managerWith(
      Result.failure(LicenseApiException.HttpStatus(503, null))
    ).check()
    assertEquals(LicenseManager.State.BLOCKED, result.state)
    assertTrue(result.message.contains("HTTP 503"))
  }

  @Test
  fun `socket sin permiso INTERNET pide actualizar la app`() = runBlocking {
    prefs.saveLicenseKey("PROBE-KEY-0000")
    val result = managerWith(
      Result.failure(SocketException("socket failed: EACCES (Permission denied)"))
    ).check()
    assertEquals(LicenseManager.State.ERROR, result.state)
    assertTrue(result.message.contains("permiso para usar internet"))
    assertTrue(result.message.contains("Actualiza la app"))
  }

  @Test
  fun `servidor lento con licencia usable sigue activa sin conexion`() = runBlocking {
    prefs.saveLicenseKey("PROBE-KEY-0000")
    prefs.saveLicenseValidation(
      status = LicenseRules.STATUS_ACTIVE,
      expiresAt = 0L, // Sin fecha de fin: licencia de por vida.
      validatedAt = System.currentTimeMillis(),
      grantExpiresAt = 0L,
    )
    val result = managerWith(
      Result.failure(LicenseApiException.Timeout(SocketException("timeout")))
    ).check()
    assertEquals(LicenseManager.State.OFFLINE_ACTIVE, result.state)
  }
}

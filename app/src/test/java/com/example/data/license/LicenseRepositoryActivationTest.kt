package com.example.data.license

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Regresión del bug de la 1.3.1: requestApproval guardaba la clave ANTES
 * de leer el estado, así que la clave guardada siempre coincidía y una
 * clave nueva con un estado "active" residual (de la validación por
 * teléfono de la 1.3.0) iba a /validate en vez de /activate. /validate
 * de una licencia "pendiente" responde DEVICE_MISMATCH y la app lo
 * mostraba como «licencia inválida» sin intentar /activate jamás.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LicenseRepositoryActivationTest {
  private val oldKey = "LH-AAAA-BBBB-CCCC"
  private val newKey = "LH-DDDD-EEEE-FFFF"
  private val installationId = "STP-658D-2690-CBAO"
  private val expiresIso = "2026-12-29T04:46:13Z"

  private class RecordingClient(
    private val validateResponse: Result<LicenseResponse>,
    private val activateResponse: Result<LicenseResponse>,
  ) : LicenseApiClient("https://appscuba.vercel.app", "mipos") {
    var validateCalls = 0
    var activateCalls = 0

    override suspend fun activate(licenseKey: String, installationId: String, appVersion: String): Result<LicenseResponse> {
      activateCalls++
      return activateResponse
    }

    override suspend fun validate(licenseKey: String, installationId: String, appVersion: String): Result<LicenseResponse> {
      validateCalls++
      return validateResponse
    }
  }

  private fun activeResponse() = Result.success(LicenseResponse.fromJson(JSONObject(
    """{"valid":true,"status":"activa","application":"mipos","plan":"Mensual","expires_at":"$expiresIso","installation_id":"$installationId","server_time":"2026-11-29T18:00:00Z","message":"","code":null}""",
  )))

  private fun mismatchResponse() = Result.success(LicenseResponse.fromJson(JSONObject(
    """{"valid":false,"status":"pendiente","application":"mipos","plan":null,"expires_at":null,"installation_id":"$installationId","server_time":"2026-11-29T18:00:00Z","message":"Aún no activada.","code":"DEVICE_MISMATCH"}""",
  )))

  private suspend fun repositoryWith(
    client: RecordingClient,
    preKey: String,
    preStatus: String,
  ): Pair<LicenseRepository, AppPreferencesDataStore> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val preferences = AppPreferencesDataStore(context)
    preferences.ensureLicenseIdentity(installationId, System.currentTimeMillis())
    preferences.saveLicenseResult(preKey, preStatus, 0L, 0L)
    val repository = LicenseRepository(preferences, LicenseValidator(client, networkChecker = null))
    return repository to preferences
  }

  @Test
  fun newKeyWithResidualActiveStatusCallsActivateNotValidate() = runTest {
    val client = RecordingClient(validateResponse = activeResponse(), activateResponse = activeResponse())
    val (repository, _) = repositoryWith(client, preKey = oldKey, preStatus = "active")

    val result = repository.requestApproval(newKey)

    assertEquals("active", result.status)
    assertEquals(1, client.activateCalls)
    assertEquals(0, client.validateCalls)
  }

  @Test
  fun sameKeyWithActiveStatusCallsValidate() = runTest {
    val client = RecordingClient(validateResponse = activeResponse(), activateResponse = activeResponse())
    val (repository, _) = repositoryWith(client, preKey = oldKey, preStatus = "active")

    val result = repository.requestApproval(oldKey)

    assertEquals("active", result.status)
    assertEquals(0, client.activateCalls)
    assertEquals(1, client.validateCalls)
  }

  @Test
  fun validateDeviceMismatchRetriesActivate() = runTest {
    val client = RecordingClient(validateResponse = mismatchResponse(), activateResponse = activeResponse())
    val (repository, _) = repositoryWith(client, preKey = oldKey, preStatus = "active")

    val result = repository.requestApproval(oldKey)

    assertEquals("active", result.status)
    assertEquals(1, client.validateCalls)
    assertEquals(1, client.activateCalls)
  }

  @Test
  fun keyChangeResetsSavedStatusWhenServerUnreachable() = runTest {
    val client = RecordingClient(
      validateResponse = Result.failure(RuntimeException("sin red")),
      activateResponse = Result.failure(RuntimeException("sin red")),
    )
    val (repository, preferences) = repositoryWith(client, preKey = oldKey, preStatus = "active")

    val result = repository.requestApproval(newKey)

    assertEquals("unavailable", result.status)
    // El reseteo ocurrió antes de la llamada: el estado "active" residual
    // no sobrevive al cambio de clave aunque el servidor no responda.
    assertEquals("", preferences.currentLicenseValues().licenseStatus)
    assertEquals(newKey, preferences.currentLicenseValues().licenseKey)
  }

  @Test
  fun generateInstallationIdIsDeterministicForSameFingerprint() {
    val fingerprint = "0123456789abcdef".repeat(4) // 64 hex
    val first = LicenseRepository(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      LicenseValidator(RecordingClient(activeResponse(), activeResponse()), networkChecker = null),
    ).generateInstallationId(fingerprint)

    assertEquals("STP-0123-4567-89AB", first)
    assertEquals(
      first,
      LicenseRepository(
        AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
        LicenseValidator(RecordingClient(activeResponse(), activeResponse()), networkChecker = null),
      ).generateInstallationId(fingerprint),
    )
    // Sin fingerprint (ANDROID_ID vacío) sale un ID aleatorio con formato válido.
    assertTrue(LicenseRepository(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      LicenseValidator(RecordingClient(activeResponse(), activeResponse()), networkChecker = null),
    ).generateInstallationId("").matches(Regex("STP-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}")))
    // Fingerprints distintos dan IDs distintos.
    assertTrue(first != LicenseRepository(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      LicenseValidator(RecordingClient(activeResponse(), activeResponse()), networkChecker = null),
    ).generateInstallationId("fedcba9876543210".repeat(4)))
  }

  @Test
  fun installationIdGeneratedOnceAndReusedAcrossInitializations() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val preferences = AppPreferencesDataStore(context)
    val repository = LicenseRepository(
      preferences,
      LicenseValidator(RecordingClient(activeResponse(), activeResponse()), networkChecker = null),
    )
    // Si no hay ID guardado, fijar uno conocido para que el test no
    // dependa del orden de ejecución (el DataStore se comparte).
    if (preferences.currentInstallationId().isBlank()) {
      preferences.ensureLicenseIdentity("STP-AAAA-BBBB-CCCC", System.currentTimeMillis())
    }
    val before = preferences.currentInstallationId()
    assertTrue(before.matches(Regex("STP-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}")))

    // initialize() no debe regenerar ni sobrescribir el ID guardado,
    // ni siquiera llamándolo dos veces seguidas.
    repository.initialize()
    assertEquals(before, preferences.currentInstallationId())
    repository.initialize()
    assertEquals(before, preferences.currentInstallationId())
  }

  @Test
  fun trialWithoutActiveStatusCallsActivate() = runTest {
    val client = RecordingClient(validateResponse = activeResponse(), activateResponse = activeResponse())
    val context = ApplicationProvider.getApplicationContext<Context>()
    val preferences = AppPreferencesDataStore(context)
    preferences.ensureLicenseIdentity(installationId, System.currentTimeMillis())
    // Sin clave ni estado guardados (prueba de 15 días): limpiar lo que
    // dejara otro test, porque el DataStore se comparte en la clase.
    preferences.saveLicenseResult("", "", 0L, 0L)
    val repository = LicenseRepository(preferences, LicenseValidator(client, networkChecker = null))

    val result = repository.requestApproval(newKey)

    assertEquals("active", result.status)
    assertEquals(1, client.activateCalls)
    assertEquals(0, client.validateCalls)
    assertTrue(result.activationAttempted)
  }
}

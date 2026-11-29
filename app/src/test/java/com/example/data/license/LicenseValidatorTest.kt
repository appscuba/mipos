package com.example.data.license

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LicenseValidatorTest {
  @Test
  fun freeAccessModeUnlocksAllFeaturesWithoutAnActiveServerLicense() {
    val snapshot = LicenseSnapshot("STP-TEST-1234", "", "expired", 1L, 0L, 1L)

    assertTrue(PlanLimits.FREE_ACCESS_MODE)
    assertEquals(PlanStatus.LICENSED, snapshot.plan(now = Long.MAX_VALUE))
  }

  @Test
  fun licenseKeyNormalizesLowercaseAndMissingDashes() {
    assertEquals("LH-AB12-CD34-EF56", normalizeLicenseKey("lh-ab12-cd34-ef56"))
    assertEquals("LH-AB12-CD34-EF56", normalizeLicenseKey("lhab12cd34ef56"))
    assertEquals("LH-AB12-CD34-EF56", normalizeLicenseKey("  LH AB12 CD34 EF56  "))
  }

  @Test
  fun licenseKeyRejectsPhoneNumbersAndShortValues() {
    assertNull(normalizeLicenseKey("+53 5327 4074"))
    assertNull(normalizeLicenseKey("LH-AB12"))
    assertNull(normalizeLicenseKey(""))
    assertFalse(isValidLicenseKeyFormat("53274074"))
    assertTrue(isValidLicenseKeyFormat("LH-B645-XZQX-Y42G"))
  }

  @Test
  fun validResponseMapsToActiveWithIsoExpiration() {
    val response = LicenseResponse.fromJson(JSONObject(
      """{"valid":true,"status":"activa","application":"mipos","plan":"Mensual","expires_at":"2026-12-29T04:46:13Z","installation_id":"STP-658D-2690-CBAO","server_time":"2026-11-29T18:00:00Z","message":"","code":null}""",
    ))

    val result = mapLicenseResponse(response)

    assertEquals("active", result.status)
    assertEquals(1_798_519_573_000L, result.expiresAt)
  }

  @Test
  fun deviceMismatchMapsToInvalidWithRealMessage() {
    val response = LicenseResponse.fromJson(JSONObject(
      """{"valid":false,"status":"activa","application":"mipos","plan":null,"expires_at":"2026-12-29T17:48:59Z","installation_id":"STP-658D-2690-CBAO","server_time":"2026-11-29T18:00:00Z","message":"Esta licencia ya está vinculada a otro dispositivo.","code":"DEVICE_MISMATCH"}""",
    ))

    val result = mapLicenseResponse(response)

    assertEquals("invalid", result.status)
    assertEquals("DEVICE_MISMATCH", result.code)
    assertTrue(result.message.orEmpty().contains("otro dispositivo"))
    assertTrue(result.message.orEmpty().contains("actívala en este equipo"))
  }

  @Test
  fun deviceMismatchAfterActivateAttemptSaysToUnlinkFromPanel() {
    val response = LicenseResponse.fromJson(JSONObject(
      """{"valid":false,"status":"activa","application":"mipos","plan":null,"expires_at":"2026-12-29T17:48:59Z","installation_id":"STP-658D-2690-CBAO","server_time":"2026-11-29T18:00:00Z","message":"Esta licencia ya está vinculada a otro dispositivo.","code":"DEVICE_MISMATCH"}""",
    ))

    val result = mapLicenseResponse(response, activationAttempted = true)

    assertEquals("invalid", result.status)
    assertEquals("DEVICE_MISMATCH", result.code)
    assertTrue(result.activationAttempted)
    assertTrue(result.message.orEmpty().contains("panel"))
    assertTrue(result.message.orEmpty().contains("desvincule"))
    assertFalse(result.message.orEmpty().contains("actívala en este equipo"))
  }

  @Test
  fun licenseNotFoundSaysItDoesNotExist() {
    val result = mapLicenseResponse(responseWith(code = "LICENSE_NOT_FOUND", valid = false))

    assertEquals("invalid", result.status)
    assertEquals("LICENSE_NOT_FOUND", result.code)
    assertTrue(result.message.orEmpty().contains("no existe"))
    assertTrue(result.message.orEmpty().contains("Verifica la clave"))
  }

  @Test
  fun expiredRevokedAndNotFoundMapToTheirStatuses() {
    val expired = mapLicenseResponse(responseWith(code = "LICENSE_EXPIRED", valid = false))
    assertEquals("expired", expired.status)

    val revoked = mapLicenseResponse(responseWith(code = "LICENSE_REVOKED", valid = false))
    assertEquals("revoked", revoked.status)

    val notFound = mapLicenseResponse(responseWith(code = "LICENSE_NOT_FOUND", valid = false))
    assertEquals("invalid", notFound.status)
    assertEquals("LICENSE_NOT_FOUND", notFound.code)
  }

  @Test
  fun rateLimitedAndServerErrorAreUnavailableWithoutTouchingSavedState() {
    assertEquals("unavailable", mapLicenseResponse(responseWith(code = "RATE_LIMITED", valid = false)).status)
    assertEquals("unavailable", mapLicenseResponse(responseWith(code = "SERVER_ERROR", valid = false)).status)
  }

  @Test
  fun isoDatesWithOffsetParseToMilliseconds() {
    assertEquals(1_798_519_573_000L, parseIsoToMs("2026-12-29T04:46:13Z"))
    assertEquals(1_798_519_573_000L, parseIsoToMs("2026-12-29T04:46:13+00:00"))
    assertEquals(0L, parseIsoToMs("not-a-date"))
    assertEquals(0L, parseIsoToMs(null))
  }

  @Test
  fun activateWithoutInternetNeverCallsTheServer() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val explodingClient = object : LicenseApiClient("https://appscuba.vercel.app", "mipos") {
      override suspend fun activate(licenseKey: String, installationId: String, appVersion: String): Result<LicenseResponse> =
        error("no se debió llamar al servidor sin internet")
    }
    val validator = LicenseValidator(explodingClient, NetworkChecker(context))

    val result = validator.activate("LH-AB12-CD34-EF56", "STP-658D-2690-CBAO", "1.3.0")

    assertEquals("no_internet", result.status)
    assertTrue(result.message.orEmpty().contains("Sin internet"))
  }

  @Test
  fun activateWithFakeServerReturnsActive() = runTest {
    val fakeClient = object : LicenseApiClient("https://appscuba.vercel.app", "mipos") {
      override suspend fun activate(licenseKey: String, installationId: String, appVersion: String): Result<LicenseResponse> =
        Result.success(responseWith(code = null, valid = true))
    }
    val validator = LicenseValidator(fakeClient, networkChecker = null)

    val result = validator.activate("LH-AB12-CD34-EF56", "STP-658D-2690-CBAO", "1.3.0")

    assertEquals("active", result.status)
  }

  private fun responseWith(code: String?, valid: Boolean): LicenseResponse =
    LicenseResponse.fromJson(JSONObject(
      """{"valid":$valid,"status":"activa","application":"mipos","plan":"Mensual","expires_at":"2026-12-29T04:46:13Z","installation_id":"STP-658D-2690-CBAO","server_time":"2026-11-29T18:00:00Z","message":"","code":${if (code == null) "null" else "\"$code\""}}""",
    ))
}

package com.example.data.license

import com.example.BuildConfig
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

class LicenseRepository(
  private val preferences: AppPreferencesDataStore,
  private val validator: LicenseValidator = LicenseValidator(),
) {
  private val appVersion: String = BuildConfig.VERSION_NAME

  val snapshot: Flow<LicenseSnapshot> = preferences.preferencesFlow.map { prefs ->
    LicenseSnapshot(prefs.installationId, prefs.licenseKey, prefs.licenseStatus,
      prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt)
  }

  suspend fun initialize() {
    val now = System.currentTimeMillis()
    preferences.ensureLicenseIdentity(generateInstallationId(preferences.deviceIdentityFingerprint()), now)
  }

  private fun generateInstallationId(fingerprint: String): String {
    val hex = if (fingerprint.length == 64 && fingerprint.all { it in "0123456789abcdefABCDEF" }) fingerprint.take(12).uppercase()
    else ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0').uppercase() }
    return "STP-" + hex.chunked(4).joinToString("-")
  }

  /**
   * Activación con clave de licencia de LicenseHub.
   * La primera vez vincula la clave a este equipo (/activate); si la
   * misma clave ya estaba activa aquí, solo la revalida (/validate).
   * Los estados "unavailable" y "no_internet" no tocan el estado guardado.
   */
  suspend fun requestApproval(licenseKey: String): LicenseValidationResult {
    val normalized = normalizeLicenseKey(licenseKey)
      ?: return LicenseValidationResult("invalid", message = "La clave tiene el formato LH-XXXX-XXXX-XXXX. Revísala y vuelve a intentarlo.")
    preferences.saveLicenseKey(normalized)
    val installationId = preferences.currentInstallationId()
    val saved = preferences.currentLicenseValues()
    val result = if (saved.licenseKey == normalized && saved.licenseStatus == "active") {
      validator.validate(normalized, installationId, appVersion)
    } else {
      validator.activate(normalized, installationId, appVersion)
    }
    saveIfDecided(normalized, result)
    return result
  }

  /**
   * Vincula la clave a este equipo cuando estaba atada a otro
   * dispositivo (DEVICE_MISMATCH). Solo se llama desde el botón
   * «Activar en este equipo» de la pantalla de activación.
   */
  suspend fun activateOnThisDevice(licenseKey: String): LicenseValidationResult {
    val normalized = normalizeLicenseKey(licenseKey)
      ?: return LicenseValidationResult("invalid", message = "La clave tiene el formato LH-XXXX-XXXX-XXXX. Revísala y vuelve a intentarlo.")
    val result = validator.activate(normalized, preferences.currentInstallationId(), appVersion)
    saveIfDecided(normalized, result)
    return result
  }

  suspend fun revalidateIfDue() {
    if (PlanLimits.FREE_ACCESS_MODE) return
    val prefs = preferences.currentLicenseValues()
    if (prefs.installationId.isBlank() || prefs.licenseKey.isBlank() || prefs.licenseStatus != "active") return
    val now = System.currentTimeMillis()
    if (prefs.lastLicenseValidation > 0L && now - prefs.lastLicenseValidation < PlanLimits.REVALIDATE_AFTER_HOURS * 3_600_000L) return
    val result = validator.validate(prefs.licenseKey, prefs.installationId, appVersion)
    if (result.status == "active") {
      preferences.saveLicenseResult(prefs.licenseKey, result.status, result.expiresAt, now)
    } else if (result.status != "unavailable" && result.status != "no_internet") {
      preferences.saveLicenseResult(prefs.licenseKey, result.status, result.expiresAt, 0L)
    }
  }

  private suspend fun saveIfDecided(licenseKey: String, result: LicenseValidationResult) {
    if (result.status == "unavailable" || result.status == "no_internet") return
    preferences.saveLicenseResult(licenseKey, result.status, result.expiresAt,
      if (result.status == "active") System.currentTimeMillis() else 0L)
  }
}

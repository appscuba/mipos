package com.example.data.license

import cu.pedritotech.stockplus.BuildConfig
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
      prefs.licenseExpiresAt, prefs.lastLicenseValidation, prefs.firstLaunchAt,
      prefs.licenseActivatedAt)
  }

  suspend fun initialize() {
    val now = System.currentTimeMillis()
    // El ID se genera UNA sola vez y se reutiliza siempre. Leer primero
    // y generar solo si no hay ninguno guardado: generar uno nuevo en
    // cada arranque (o en cada instalación) invalida las licencias
    // atadas al ID anterior. El valor guardado en DataStore es la única
    // fuente de verdad; el fingerprint solo sirve para el primer ID.
    val storedId = preferences.currentInstallationId()
    val installationId = storedId.ifBlank { generateInstallationId(preferences.deviceIdentityFingerprint()) }
    preferences.ensureLicenseIdentity(installationId, now)
  }

  /**
   * ID estable derivado del fingerprint del dispositivo (SHA-256 de
   * "packageName:ANDROID_ID"). Es determinista para el mismo
   * fingerprint, así que sobrevive a reinstalaciones siempre que la
   * firma de la app no cambie: ANDROID_ID depende de la clave de
   * firma, por eso CI usa un debug.keystore fijo y compartido (ver
   * .github/workflows/android-ci.yml); si cada build firmara con una
   * clave distinta, el fingerprint y el ID cambiarían en cada
   * instalación y ninguna licencia atada a un ID validaría.
   * Sin fingerprint (ANDROID_ID vacío) se genera uno aleatorio, que
   * se persiste una sola vez en DataStore como cualquier otro ID.
   */
  internal fun generateInstallationId(fingerprint: String): String {
    val hex = if (fingerprint.length == 64 && fingerprint.all { it in "0123456789abcdefABCDEF" }) fingerprint.take(12).uppercase()
    else ByteArray(6).also { SecureRandom().nextBytes(it) }.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0').uppercase() }
    return "STP-" + hex.chunked(4).joinToString("-")
  }

  /**
   * Activación con clave de licencia de LicenseHub.
   * La primera vez vincula la clave a este equipo (/activate); si la
   * misma clave ya estaba activa aquí, solo la revalida (/validate).
   * La decisión se toma con la clave y el estado guardados ANTES de
   * escribir la clave nueva: guardar primero y leer después hacía que
   * la clave guardada siempre coincidiera y cualquier clave nueva con
   * un estado "active" residual fuera a /validate, donde una licencia
   * "pendiente" responde DEVICE_MISMATCH y se mostraba como inválida.
   * Al cambiar de clave se resetea el estado guardado, así que una
   * clave nueva nunca hereda el estado de la anterior (ni el de la
   * prueba de 15 días). Los estados "unavailable" y "no_internet" no
   * tocan el estado guardado.
   */
  suspend fun requestApproval(licenseKey: String): LicenseValidationResult {
    val normalized = normalizeLicenseKey(licenseKey)
      ?: return LicenseValidationResult("invalid", message = "La clave tiene el formato LH-XXXX-XXXX-XXXX. Revísala y vuelve a intentarlo.")
    val installationId = preferences.currentInstallationId()
    // Leer ANTES de sobrescribir: la decisión depende del estado anterior.
    val previous = preferences.currentLicenseValues()
    val keyChanged = previous.licenseKey.isNotBlank() && previous.licenseKey != normalized
    val shouldValidate = previous.licenseKey == normalized && previous.licenseStatus == "active"
    if (keyChanged) {
      preferences.saveLicenseResult(normalized, "", 0L, 0L)
    } else {
      preferences.saveLicenseKey(normalized)
    }
    var result = if (shouldValidate) {
      validator.validate(normalized, installationId, appVersion)
    } else {
      validator.activate(normalized, installationId, appVersion)
    }
    if (shouldValidate && result.status == "invalid" && result.code == LicenseErrorCodes.DEVICE_MISMATCH) {
      // /validate nunca activa una licencia "pendiente": reintentar con
      // /activate, que la vincula a este equipo. Es idempotente si la
      // clave ya estaba vinculada aquí (already_bound -> ok). Si la clave
      // está atada a otro equipo, /activate vuelve a dar DEVICE_MISMATCH
      // y el resultado ya trae activationAttempted = true, así que la
      // pantalla muestra el mensaje del panel y no el botón de activar.
      result = validator.activate(normalized, installationId, appVersion)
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

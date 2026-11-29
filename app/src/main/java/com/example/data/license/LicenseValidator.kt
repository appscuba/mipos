package com.example.data.license

import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Estado de una validación de licencia contra LicenseHub.
 * - "active": licencia válida en este equipo.
 * - "invalid": la clave no es válida en este equipo (clave inexistente,
 *   vinculada a otro dispositivo, etc.). Ver [code].
 * - "revoked": licencia revocada o suspendida.
 * - "expired": licencia vencida.
 * - "unavailable": el servidor no respondió o devolvió un error
 *   transitorio; el estado guardado no se toca.
 * - "no_internet": el teléfono no tiene internet; no se llamó al servidor.
 */
data class LicenseValidationResult(
  val status: String,
  val expiresAt: Long = 0L,
  val message: String? = null,
  val code: String? = null,
  /**
   * true cuando el resultado viene de una llamada a /activate (o de un
   * reintento con /activate). La pantalla lo usa para decidir si el botón
   * «Activar en este equipo» puede resolver algo: si ya se intentó
   * activar y el servidor sigue diciendo DEVICE_MISMATCH, la licencia
   * está atada a otro equipo y solo se resuelve desde el panel.
   */
  val activationAttempted: Boolean = false,
)

/**
 * Validador de licencias contra LicenseHub (https://appscuba.vercel.app).
 * La app envía {application_slug, license_key, installation_id,
 * app_version, platform} y la API responde si la clave es válida
 * para este equipo. El teléfono nunca es identidad en este sistema.
 */
class LicenseValidator(
  private val apiClient: LicenseApiClient = LicenseApiClient(
    PlanLimits.LICENSEHUB_URL,
    PlanLimits.APPLICATION_SLUG,
  ),
  private val networkChecker: NetworkChecker? = null,
) {
  /** Primera activación: vincula la clave a este equipo. */
  suspend fun activate(
    licenseKey: String,
    installationId: String,
    appVersion: String,
  ): LicenseValidationResult = call({ apiClient.activate(licenseKey, installationId, appVersion) }, activationAttempted = true)

  /** Validación posterior: comprueba que la clave siga vigente en este equipo. */
  suspend fun validate(
    licenseKey: String,
    installationId: String,
    appVersion: String,
  ): LicenseValidationResult = call({ apiClient.validate(licenseKey, installationId, appVersion) }, activationAttempted = false)

  private suspend fun call(
    request: suspend () -> Result<LicenseResponse>,
    activationAttempted: Boolean,
  ): LicenseValidationResult {
    if (networkChecker?.isOnline() == false) return noInternetResult()
    return request().fold(
      onSuccess = { mapLicenseResponse(it, activationAttempted) },
      onFailure = { serverUnreachableResult() },
    )
  }
}

private fun noInternetResult() = LicenseValidationResult(
  status = "no_internet",
  message = "Sin internet en el teléfono. Conéctate a Wi-Fi o datos móviles e inténtalo de nuevo.",
)

private fun serverUnreachableResult() = LicenseValidationResult(
  status = "unavailable",
  message = "El servidor de licencias no responde. Inténtalo de nuevo en unos minutos.",
)

/** Convierte una respuesta de la API de LicenseHub al estado local. */
internal fun mapLicenseResponse(response: LicenseResponse, activationAttempted: Boolean = false): LicenseValidationResult {
  val expiresMs = parseIsoToMs(response.expiresAt)
  if (response.valid) {
    return LicenseValidationResult(
      status = "active",
      expiresAt = expiresMs,
      message = response.message.takeIf { it.isNotBlank() },
      code = response.code,
      activationAttempted = activationAttempted,
    )
  }
  return when (response.code) {
    LicenseErrorCodes.LICENSE_EXPIRED ->
      LicenseValidationResult("expired", expiresMs, LicenseMessages.forCode(response.code, response.message), response.code, activationAttempted)
    LicenseErrorCodes.LICENSE_REVOKED, LicenseErrorCodes.LICENSE_SUSPENDED ->
      LicenseValidationResult("revoked", expiresMs, LicenseMessages.forCode(response.code, response.message), response.code, activationAttempted)
    LicenseErrorCodes.RATE_LIMITED, LicenseErrorCodes.SERVER_ERROR ->
      LicenseValidationResult("unavailable", 0L, LicenseMessages.forCode(response.code, response.message), response.code, activationAttempted)
    LicenseErrorCodes.LICENSE_NOT_FOUND ->
      LicenseValidationResult(
        status = "invalid",
        expiresAt = expiresMs,
        message = "La licencia no existe. Verifica la clave escrita e inténtalo de nuevo.",
        code = response.code,
        activationAttempted = activationAttempted,
      )
    LicenseErrorCodes.DEVICE_MISMATCH ->
      LicenseValidationResult(
        status = "invalid",
        expiresAt = expiresMs,
        // /validate de una licencia "pendiente" (aún no activada) responde
        // DEVICE_MISMATCH: ahí el botón «Activar en este equipo» sí lo
        // resuelve. Si ya se intentó /activate y sigue el mismo código,
        // la clave está atada a otro equipo y solo se resuelve en el panel.
        message = if (activationAttempted) {
          "Esta licencia está vinculada a otro dispositivo. Pide a PedritoTech que la desvincule desde el panel de LicenseHub o genera una licencia nueva con el ID de este equipo."
        } else {
          "Esta licencia está vinculada a otro dispositivo. Pide a PedritoTech que la desvincule o actívala en este equipo."
        },
        code = response.code,
        activationAttempted = activationAttempted,
      )
    else ->
      LicenseValidationResult("invalid", expiresMs, LicenseMessages.forCode(response.code, response.message), response.code, activationAttempted)
  }
}

/** Normaliza una clave escrita por el usuario al formato LH-XXXX-XXXX-XXXX, o null si no encaja. */
internal fun normalizeLicenseKey(raw: String): String? {
  val compact = raw.uppercase().filter { it.isLetterOrDigit() }
  if (!compact.matches(Regex("LH[0-9A-Z]{12}"))) return null
  return "LH-" + compact.substring(2).chunked(4).joinToString("-")
}

internal fun isValidLicenseKeyFormat(raw: String): Boolean = normalizeLicenseKey(raw) != null

/** ISO 8601 (p. ej. 2026-12-29T17:48:59Z o con +00:00) a milisegundos; 0 si no se puede leer. */
internal fun parseIsoToMs(iso: String?): Long {
  if (iso.isNullOrBlank()) return 0L
  val patterns = listOf(
    "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    "yyyy-MM-dd'T'HH:mm:ssXXX",
    "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
    "yyyy-MM-dd'T'HH:mm:ss'Z'",
  )
  for (pattern in patterns) {
    val parsed = runCatching {
      SimpleDateFormat(pattern, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(iso)
    }.getOrNull()
    if (parsed != null) return parsed.time
  }
  return 0L
}

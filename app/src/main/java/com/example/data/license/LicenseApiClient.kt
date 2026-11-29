package com.example.data.license

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Errores con causa de [LicenseApiClient], para que la app pueda decir
 * la causa REAL en lugar de un genérico «sin conexión»:
 * - [Network]: el equipo no llegó al servidor (sin red, DNS, o la app
 *   sin permiso INTERNET — el APK de la rama PR #6 no lo tenía y por
 *   eso validaba «sin conexión» con 4G).
 * - [Timeout]: el servidor tardó demasiado (cold start de Vercel).
 * - [HttpStatus]: el servidor respondió un HTTP de error sin cuerpo
 *   JSON de LicenseHub (p. ej. 500 de Vercel).
 * - [InvalidResponse]: la respuesta no es el JSON esperado.
 */
sealed class LicenseApiException(message: String, cause: Throwable? = null) :
    Exception(message, cause) {
    class Network(cause: Throwable) :
        LicenseApiException("Sin conexión de red: ${cause.message}", cause)

    class Timeout(cause: Throwable) :
        LicenseApiException("Tiempo de espera agotado con LicenseHub", cause)

    class HttpStatus(val code: Int, val bodyPreview: String? = null) :
        LicenseApiException("LicenseHub respondió HTTP $code")

    class InvalidResponse(cause: Throwable? = null) :
        LicenseApiException("La respuesta de LicenseHub no es válida", cause)
}

/**
 * Cliente HTTP de la API v1 de LicenseHub.
 * Usa HttpURLConnection: sin dependencias y sin Google Play Services
 * (el mismo enfoque que usaba el cliente del sistema anterior).
 * Las llamadas se ejecutan en Dispatchers.IO.
 *
 * Timeouts: el despliegue de Vercel tarda ~11 s en arrancar en frío
 * (medido 2026-11-29); con 15 s un 4G lento lo superaba y la app
 * informaba «sin conexión» cuando el servidor solo iba lento.
 */
open class LicenseApiClient(
    private val baseUrl: String, // https://appscuba.vercel.app
    private val applicationSlug: String // "mipos"
) {

    open suspend fun activate(
        licenseKey: String,
        installationId: String,
        appVersion: String
    ): Result<LicenseResponse> = post("/api/v1/licenses/activate", licenseKey, installationId, appVersion)

    open suspend fun validate(
        licenseKey: String,
        installationId: String,
        appVersion: String
    ): Result<LicenseResponse> = post("/api/v1/licenses/validate", licenseKey, installationId, appVersion)

    open suspend fun status(
        licenseKey: String,
        installationId: String,
        appVersion: String
    ): Result<LicenseResponse> = post("/api/v1/licenses/status", licenseKey, installationId, appVersion)

    private suspend fun post(
        path: String,
        licenseKey: String,
        installationId: String,
        appVersion: String
    ): Result<LicenseResponse> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("application_slug", applicationSlug)
                .put("license_key", licenseKey)
                .put("installation_id", installationId)
                .put("app_version", appVersion)
                .put("platform", "android")
            val conn = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20_000
                readTimeout = 45_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            try {
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                    // Sin cuerpo de error (p. ej. 502/503 de Vercel): no hay
                    // JSON que parsear; es un error del servidor, no «sin
                    // conexión». Antes esto era un NullPointerException.
                    ?: return@withContext Result.failure(
                        LicenseApiException.HttpStatus(code, null)
                    )
                val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
                val json = try {
                    JSONObject(text)
                } catch (e: JSONException) {
                    // Página HTML de error de Vercel, redirección, etc.
                    return@withContext Result.failure(LicenseApiException.InvalidResponse(e))
                }
                // La API responde con el cuerpo firmado también en errores de
                // negocio (404/403): el modelo se parsea igual y la decisión
                // se toma por "valid" + "code", no por el HTTP status. Pero
                // un JSON que no es de LicenseHub (sin "valid" ni "code")
                // no se puede interpretar como respuesta de licencia.
                if (!json.has("valid") && !json.has("code")) {
                    return@withContext Result.failure(LicenseApiException.InvalidResponse())
                }
                Result.success(LicenseResponse.fromJson(json))
            } finally {
                conn.disconnect()
            }
        } catch (e: LicenseApiException) {
            Result.failure(e)
        } catch (e: SocketTimeoutException) {
            Result.failure(LicenseApiException.Timeout(e))
        } catch (e: UnknownHostException) {
            Result.failure(LicenseApiException.Network(e))
        } catch (e: SocketException) {
            Result.failure(LicenseApiException.Network(e))
        } catch (e: IOException) {
            Result.failure(LicenseApiException.Network(e))
        } catch (e: JSONException) {
            Result.failure(LicenseApiException.InvalidResponse(e))
        }
    }
}

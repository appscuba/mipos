package com.example.data.update

import cu.pedritotech.stockplus.BuildConfig
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * Detección automática de nuevas versiones de Stock+ (1.3.9).
 *
 * Cuando se sube una versión nueva a pedritotech.cu, la app lo detecta
 * sola: descarga la página de descarga de la app, extrae la versión de
 * la línea «Descargar Stock+ vX.Y.Z» y la compara con la instalada.
 *
 * - La comprobación automática corre al arrancar, en segundo plano y
 *   como mucho una vez cada 24 h (la última comprobación queda en
 *   DataStore). Sin internet o si la página no se puede leer: silencio
 *   total, ningún error visible y no se toca la versión guardada.
 * - La app NUNCA descarga el APK: solo avisa y abre la página en el
 *   navegador para que el usuario descargue desde ahí.
 */
const val UPDATE_PAGE_URL = "https://pedritotech.cu/aplicacion-inventario-cuba/"
const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

/** «Descargar Stock+ v1.3.9 — StockPlus v1.3.9.apk (20,8 MB)» */
private val PUBLISHED_VERSION_REGEX = Regex("""Descargar Stock\+ v(\d+)\.(\d+)\.(\d+)""")

/** Versión publicada en pedritotech.cu, o null si la página no trae la línea. */
fun parsePublishedVersion(html: String): String? {
  val match = PUBLISHED_VERSION_REGEX.find(html) ?: return null
  return "${match.groupValues[1]}.${match.groupValues[2]}.${match.groupValues[3]}"
}

/**
 * Comparación semántica de versiones «X.Y.Z»: > 0 si [a] es más nueva
 * que [b], 0 si son iguales, < 0 si es más vieja. Los componentes que
 * no son números se tratan como 0; «1.3.10» > «1.3.9» (no es orden
 * alfabético).
 */
fun compareVersions(a: String, b: String): Int {
  val partsA = a.split(".").map { it.toIntOrNull() ?: 0 }
  val partsB = b.split(".").map { it.toIntOrNull() ?: 0 }
  val size = maxOf(partsA.size, partsB.size)
  for (i in 0 until size) {
    val diff = (partsA.getOrElse(i) { 0 }) - (partsB.getOrElse(i) { 0 })
    if (diff != 0) return diff
  }
  return 0
}

/** true si la versión publicada es más nueva que la instalada. */
fun isNewerVersion(publishedVersion: String, currentVersion: String): Boolean =
  compareVersions(publishedVersion, currentVersion) > 0

/**
 * Resultado de una comprobación MANUAL de actualizaciones (1.3.10):
 * la comprobación manual muestra SIEMPRE el resultado, a diferencia de
 * la automática al arrancar, que solo avisa cuando hay versión nueva.
 */
sealed interface UpdateCheckResult {
  /** Hay una versión más nueva publicada. */
  data class Available(val version: String) : UpdateCheckResult
  /** La instalada es la última publicada. */
  data class UpToDate(val version: String) : UpdateCheckResult
  /** No se pudo comprobar (sin internet o página ilegible). */
  data object Unavailable : UpdateCheckResult
}

/** Clasifica el resultado de una comprobación a partir de la versión publicada. */
fun evaluateUpdateCheck(publishedVersion: String?, currentVersion: String): UpdateCheckResult =
  when {
    publishedVersion == null -> UpdateCheckResult.Unavailable
    isNewerVersion(publishedVersion, currentVersion) -> UpdateCheckResult.Available(publishedVersion)
    else -> UpdateCheckResult.UpToDate(currentVersion)
  }

class AppUpdateChecker(
  private val preferences: AppPreferencesDataStore,
  private val fetcher: suspend (String) -> String = ::defaultFetchPage,
) {
  /**
   * Comprueba si hay versión nueva. Devuelve la versión publicada si es
   * más nueva que la instalada, o null en cualquier otro caso (misma
   * versión, sin internet, página ilegible). Nunca lanza excepciones.
   *
   * (1.3.12) Si la página no se puede leer, NO se esconde una versión
   * nueva ya conocida: se devuelve la guardada en DataStore (si sigue
   * siendo más nueva que la instalada), para que el aviso de Inicio no
   * desaparezca por un fallo transitorio de red.
   */
  suspend fun checkForUpdate(
    currentVersion: String = BuildConfig.VERSION_NAME,
    now: Long = System.currentTimeMillis(),
  ): String? {
    val storedAvailable = preferences.preferencesFlow.first().availableUpdateVersion
      ?.takeIf { isNewerVersion(it, currentVersion) }
    val published = runCatching { parsePublishedVersion(fetcher(UPDATE_PAGE_URL)) }.getOrNull()
      ?: return storedAvailable
    val available = if (isNewerVersion(published, currentVersion)) published else null
    preferences.recordUpdateCheck(now, available)
    return available
  }

  /**
   * Comprobación automática de arranque: solo consulta la red si la
   * última comprobación fue hace más de 24 h; si no, devuelve la
   * versión disponible ya guardada (o null).
   */
  suspend fun checkIfDue(
    currentVersion: String = BuildConfig.VERSION_NAME,
    now: Long = System.currentTimeMillis(),
  ): String? {
    val prefs = preferences.preferencesFlow.first()
    if (now - prefs.lastUpdateCheckAt < UPDATE_CHECK_INTERVAL_MS) {
      return prefs.availableUpdateVersion
    }
    return checkForUpdate(currentVersion, now)
  }

  /** Comprobación manual («Buscar actualizaciones»): consulta siempre. */
  suspend fun checkNow(
    currentVersion: String = BuildConfig.VERSION_NAME,
    now: Long = System.currentTimeMillis(),
  ): String? = checkForUpdate(currentVersion, now)

  /**
   * Comprobación manual con resultado completo (1.3.10): consulta
   * siempre y devuelve si hay versión nueva, si está al día o si no se
   * pudo comprobar, para que la pantalla muestre el resultado en los
   * dos casos. Nunca lanza excepciones.
   */
  suspend fun checkNowDetailed(
    currentVersion: String = BuildConfig.VERSION_NAME,
    now: Long = System.currentTimeMillis(),
  ): UpdateCheckResult {
    val published = runCatching { parsePublishedVersion(fetcher(UPDATE_PAGE_URL)) }.getOrNull()
    val result = evaluateUpdateCheck(published, currentVersion)
    if (result != UpdateCheckResult.Unavailable) {
      preferences.recordUpdateCheck(now, (result as? UpdateCheckResult.Available)?.version)
    }
    return result
  }
}

/**
 * Descarga de la página con User-Agent de navegador normal: pedritotech.cu
 * está detrás de Cloudflare y un User-Agent propio de app puede ser
 * bloqueado con 403 (lo mismo que pasaba con elTOQUE, corregido en la
 * 1.3.4 con este mismo User-Agent).
 */
internal suspend fun defaultFetchPage(url: String): String = withContext(Dispatchers.IO) {
  val connection = URL(url).openConnection() as HttpURLConnection
  try {
    connection.connectTimeout = 10_000
    connection.readTimeout = 10_000
    connection.setRequestProperty("Accept", "text/html")
    connection.setRequestProperty("Accept-Language", "es-CU,es;q=0.9")
    connection.setRequestProperty(
      "User-Agent",
      "Mozilla/5.0 (Linux; Android 14; SM-A176U) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
    )
    connection.connect()
    if (connection.responseCode != HttpURLConnection.HTTP_OK) {
      throw java.io.IOException("pedritotech.cu respondió HTTP ${connection.responseCode}")
    }
    connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
  } finally {
    connection.disconnect()
  }
}

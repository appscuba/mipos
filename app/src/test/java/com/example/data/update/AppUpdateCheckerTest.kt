package com.example.data.update

import androidx.test.core.app.ApplicationProvider
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Detección automática de nuevas versiones (1.3.9): parseo de la versión
 * publicada en la línea «Descargar Stock+ vX.Y.Z» de pedritotech.cu y
 * comparación semántica de versiones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppUpdateCheckerTest {

  private val samplePage = """
    <html><body>
    <p>Stock+ es la app para gestionar tu negocio en Cuba.</p>
    <p><a href="https://drive.google.com/uc?export=download&id=ABC123">Descargar Stock+ v1.3.9 — StockPlus v1.3.9.apk (20,8 MB)</a></p>
    </body></html>
  """.trimIndent()

  @Test
  fun parsePublishedVersionExtractsVersionFromDownloadLine() {
    assertEquals("1.3.9", parsePublishedVersion(samplePage))
  }

  @Test
  fun parsePublishedVersionReturnsNullWithoutDownloadLine() {
    assertNull(parsePublishedVersion("<html><body><p>Sin enlace de descarga</p></body></html>"))
  }

  @Test
  fun newerPatchVersionIsDetected() {
    assertTrue(isNewerVersion("1.3.9", "1.3.8"))
    assertTrue(isNewerVersion("1.3.10", "1.3.9"))
  }

  @Test
  fun sameVersionIsNotNewer() {
    assertFalse(isNewerVersion("1.3.9", "1.3.9"))
  }

  @Test
  fun olderVersionIsNotNewer() {
    assertFalse(isNewerVersion("1.3.8", "1.3.9"))
    assertFalse(isNewerVersion("1.2.9", "1.3.0"))
  }

  @Test
  fun compareVersionsIsNumericNotLexicographic() {
    // «1.3.10» > «1.3.9»: como texto sería al revés («1» < «9»).
    assertTrue(compareVersions("1.3.10", "1.3.9") > 0)
    assertTrue(compareVersions("1.4.0", "1.3.9") > 0)
    assertTrue(compareVersions("2.0.0", "1.9.9") > 0)
    assertEquals(0, compareVersions("1.3.9", "1.3.9"))
    assertTrue(compareVersions("1.3.8", "1.3.9") < 0)
  }

  // (1.3.10) La búsqueda manual muestra SIEMPRE el resultado: nueva
  // versión, al día o no se pudo comprobar.

  @Test
  fun evaluateUpdateCheckDistinguishesAvailableUpToDateAndUnavailable() {
    assertEquals(UpdateCheckResult.Available("1.3.10"), evaluateUpdateCheck("1.3.10", "1.3.9"))
    assertEquals(UpdateCheckResult.UpToDate("1.3.9"), evaluateUpdateCheck("1.3.9", "1.3.9"))
    assertEquals(UpdateCheckResult.UpToDate("1.3.9"), evaluateUpdateCheck("1.3.8", "1.3.9"))
    assertEquals(UpdateCheckResult.Unavailable, evaluateUpdateCheck(null, "1.3.9"))
  }

  @Test
  fun checkNowDetailedReturnsAvailableWhenNewerVersionPublished() = runBlocking {
    val checker = AppUpdateChecker(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      fetcher = { samplePage.replace("v1.3.9", "v1.3.10") },
    )
    assertEquals(
      UpdateCheckResult.Available("1.3.10"),
      checker.checkNowDetailed(currentVersion = "1.3.9"),
    )
  }

  @Test
  fun checkNowDetailedReturnsUpToDateWhenSameVersionPublished() = runBlocking {
    val checker = AppUpdateChecker(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      fetcher = { samplePage },
    )
    assertEquals(
      UpdateCheckResult.UpToDate("1.3.9"),
      checker.checkNowDetailed(currentVersion = "1.3.9"),
    )
  }

  @Test
  fun checkNowDetailedReturnsUnavailableWhenPageCannotBeRead() = runBlocking {
    val checker = AppUpdateChecker(
      AppPreferencesDataStore(ApplicationProvider.getApplicationContext()),
      fetcher = { throw java.io.IOException("sin internet") },
    )
    assertEquals(
      UpdateCheckResult.Unavailable,
      checker.checkNowDetailed(currentVersion = "1.3.9"),
    )
  }

  // (1.3.12) Aviso persistente en Inicio: si la página no se puede leer,
  // una versión nueva YA conocida no se esconde por un fallo de red.

  @Test
  fun checkForUpdateFallsBackToStoredVersionWhenPageCannotBeRead() = runBlocking {
    val preferences = AppPreferencesDataStore(ApplicationProvider.getApplicationContext())
    preferences.recordUpdateCheck(System.currentTimeMillis(), "1.3.13")
    val checker = AppUpdateChecker(
      preferences,
      fetcher = { throw java.io.IOException("sin internet") },
    )
    assertEquals("1.3.13", checker.checkForUpdate(currentVersion = "1.3.12"))
  }

  @Test
  fun checkForUpdateFallsBackToStoredVersionWhenPageHasNoDownloadLine() = runBlocking {
    val preferences = AppPreferencesDataStore(ApplicationProvider.getApplicationContext())
    preferences.recordUpdateCheck(System.currentTimeMillis(), "1.3.13")
    val checker = AppUpdateChecker(
      preferences,
      fetcher = { "<html><body><p>Sin enlace de descarga</p></body></html>" },
    )
    assertEquals("1.3.13", checker.checkForUpdate(currentVersion = "1.3.12"))
  }

  @Test
  fun checkForUpdateReturnsNullWhenStoredVersionIsNotNewerAndPageCannotBeRead() = runBlocking {
    val preferences = AppPreferencesDataStore(ApplicationProvider.getApplicationContext())
    preferences.recordUpdateCheck(System.currentTimeMillis(), "1.3.12")
    val checker = AppUpdateChecker(
      preferences,
      fetcher = { throw java.io.IOException("sin internet") },
    )
    assertNull(checker.checkForUpdate(currentVersion = "1.3.12"))
  }
}

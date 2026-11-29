package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.license.LicenseGate
import com.example.core.license.LicenseHubGate
import com.example.core.license.LicensedFeature
import com.example.data.license.LicenseRules
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tests de la puerta LicenseHubGate (rama combinada): la puerta de
 * tasas elTOQUE refleja el estado validado contra LicenseHub.
 *
 * - Sin licencia guardada: bloqueada (no hay llamada de red).
 * - Licencia activa validada (estado `active`, sin fecha de fin):
 *   permitida.
 * - Licencia con estado no activo (p. ej. `expired`): bloqueada.
 *
 * No se prueba aquí la validación contra el servidor (eso es
 * LicenseManager / LicenseApiClient): el gate solo lee el último
 * estado verificado que LicenseManager guardó en preferencias.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LicenseHubGateTest {

  private lateinit var prefs: AppPreferencesDataStore
  private lateinit var gate: LicenseGate

  @Before
  fun setup() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    prefs = AppPreferencesDataStore(context)
    gate = LicenseHubGate(prefs)
  }

  @Test
  fun `sin licencia guardada las tasas quedan bloqueadas`() = runBlocking {
    assertFalse(gate.isLicensed(LicensedFeature.RATES_AUTO_UPDATE))
    assertFalse(gate.isRatesAutoUpdateLicensed())
  }

  @Test
  fun `licencia activa validada permite actualizar tasas`() = runBlocking {
    prefs.saveLicenseValidation(
      status = LicenseRules.STATUS_ACTIVE,
      expiresAt = 0L, // Sin fecha de fin: licencia de por vida.
      validatedAt = System.currentTimeMillis(),
      grantExpiresAt = 0L,
    )
    assertTrue(gate.isLicensed(LicensedFeature.RATES_AUTO_UPDATE))
    assertTrue(gate.isRatesAutoUpdateLicensed())
  }

  @Test
  fun `licencia vencida bloquea las tasas`() = runBlocking {
    prefs.saveLicenseValidation(
      status = "expired",
      expiresAt = System.currentTimeMillis() - 1_000L,
      validatedAt = System.currentTimeMillis(),
      grantExpiresAt = 0L,
    )
    assertFalse(gate.isLicensed(LicensedFeature.RATES_AUTO_UPDATE))
  }
}

package com.example.core.license

import com.example.data.license.LicenseRules
import com.example.data.preferences.AppPreferencesDataStore
import kotlinx.coroutines.flow.first

/**
 * Puerta de licencia conectada a LicenseHub (PR #6).
 *
 * Es la implementación que el PR #3 dejó prevista en [LicenseGate]:
 * en lugar de inventar una licencia, lee el estado que el
 * [com.example.data.license.LicenseManager] ya validó contra
 * LicenseHub (https://appscuba.vercel.app) con firma Ed25519 y
 * guardó en preferencias.
 *
 * - Licencia válida según LicenseHub (estado `active` y tiempo
 *   restante según la cuenta regresiva local): las tasas elTOQUE
 *   se actualizan (manual y automática cada hora).
 * - Sin licencia, vencida, suspendida o revocada: las tasas quedan
 *   bloqueadas, exactamente como diseñó el PR #3, sin ninguna
 *   llamada de red a elTOQUE.
 *
 * No hace llamadas de red: la revalidación contra el servidor la
 * hace el LicenseManager al arrancar la app (MainActivity) y desde
 * la pantalla de licencia; aquí solo se consulta el último estado
 * verificado. Por eso también funciona sin conexión, mientras la
 * cuenta regresiva local siga vigente.
 */
class LicenseHubGate(
  private val preferences: AppPreferencesDataStore,
) : LicenseGate {
  override suspend fun isLicensed(feature: LicensedFeature): Boolean {
    if (feature != LicensedFeature.RATES_AUTO_UPDATE) return false
    val prefs = preferences.preferencesFlow.first()
    return LicenseRules.isUsable(prefs, System.currentTimeMillis())
  }
}

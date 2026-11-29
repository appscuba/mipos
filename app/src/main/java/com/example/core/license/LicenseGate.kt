package com.example.core.license

/**
 * Puerta de licencia para las funciones de pago de Stock+.
 *
 * Hoy la única función bajo licencia es la actualización de tasas desde
 * elTOQUE (manual y automática cada hora). Sin licencia activa, la app
 * sigue funcionando exactamente igual que antes, con las tasas manuales:
 * la puerta solo bloquea la novedad, nunca el modo offline actual.
 *
 * CONEXIÓN CON LicenseHub (rama combinada): [LicenseHubGate]
 * implementa esta interfaz delegando en el estado que el
 * LicenseManager del PR #6 ya validó contra LicenseHub con firma
 * Ed25519 y guardó en preferencias. [DefaultLicenseGate] queda solo
 * como implementación de pruebas / sin licencia.
 * No se inventa aquí ningún servidor de licencias, clave ni
 * validación local: la implementación por defecto devuelve `false`
 * hasta que LicenseHub exista de verdad.
 */
enum class LicensedFeature {
  RATES_AUTO_UPDATE,
}

interface LicenseGate {
  suspend fun isLicensed(feature: LicensedFeature): Boolean

  suspend fun isRatesAutoUpdateLicensed(): Boolean =
    isLicensed(LicensedFeature.RATES_AUTO_UPDATE)
}

/** Implementación por defecto: sin licencia activa. */
class DefaultLicenseGate : LicenseGate {
  override suspend fun isLicensed(feature: LicensedFeature): Boolean = false
}

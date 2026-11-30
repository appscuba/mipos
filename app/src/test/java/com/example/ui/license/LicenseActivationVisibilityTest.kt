package com.example.ui.license

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Visibilidad de la pantalla de activación (1.3.10): con licencia
 * activa solo se muestra la tarjeta de vigencia y los detalles (ID,
 * clave, mensajes, diagnóstico) quedan ocultos hasta que el usuario
 * los despliega. Sin licencia activa, la pantalla se muestra completa.
 */
class LicenseActivationVisibilityTest {

  @Test
  fun activeLicenseHidesDetailsUntilExpanded() {
    assertFalse(shouldShowActivationDetails(isLicenseActive = true, detailsExpanded = false))
    assertTrue(shouldShowActivationDetails(isLicenseActive = true, detailsExpanded = true))
  }

  @Test
  fun inactiveLicenseAlwaysShowsDetails() {
    assertTrue(shouldShowActivationDetails(isLicenseActive = false, detailsExpanded = false))
    assertTrue(shouldShowActivationDetails(isLicenseActive = false, detailsExpanded = true))
  }
}

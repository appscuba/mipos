package com.example.data.license

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * El resumen del plan en Configuración debe mostrar una licencia activa
 * real aunque FREE_ACCESS_MODE esté encendido: si no, una activación
 * correcta no se distingue de no tener licencia.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlanSummaryTest {

  private val now = 1_800_000_000_000L // ~2027-01-15

  @Test
  fun activePermanentLicenseShowsLifetime() {
    val snapshot = LicenseSnapshot(
      deviceId = "STP-TEST-1234",
      licenseKey = "LH-AB12-CD34-EF56",
      serverStatus = "active",
      expiresAt = 0L,
      lastSuccessfulValidation = now,
      firstLaunchAt = now - 86_400_000L,
    )

    assertEquals("Licencia activa — de por vida", planSummary(snapshot, now))
  }

  @Test
  fun activeLicenseWithExpiryShowsDate() {
    val expiresAt = now + 30L * 86_400_000L
    val expectedDate = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(expiresAt))
    val snapshot = LicenseSnapshot(
      deviceId = "STP-TEST-1234",
      licenseKey = "LH-AB12-CD34-EF56",
      serverStatus = "active",
      expiresAt = expiresAt,
      lastSuccessfulValidation = now,
      firstLaunchAt = now - 86_400_000L,
    )

    assertEquals("Licencia activa — válida hasta $expectedDate", planSummary(snapshot, now))
  }

  @Test
  fun expiredLicenseFallsBackToFreeAccessText() {
    val snapshot = LicenseSnapshot(
      deviceId = "STP-TEST-1234",
      licenseKey = "LH-AB12-CD34-EF56",
      serverStatus = "active",
      expiresAt = now - 86_400_000L,
      lastSuccessfulValidation = now - 86_400_000L,
      firstLaunchAt = now - 86_400_000L,
    )

    assertEquals(
      "Acceso completo gratuito — todas las funciones desbloqueadas",
      planSummary(snapshot, now),
    )
  }

  @Test
  fun noLicenseShowsFreeAccessText() {
    val snapshot = LicenseSnapshot(
      deviceId = "STP-TEST-1234",
      licenseKey = "",
      serverStatus = "",
      expiresAt = 0L,
      lastSuccessfulValidation = 0L,
      firstLaunchAt = now - 86_400_000L,
    )

    assertEquals(
      "Acceso completo gratuito — todas las funciones desbloqueadas",
      planSummary(snapshot, now),
    )
  }
}

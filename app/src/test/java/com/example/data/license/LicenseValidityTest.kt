package com.example.data.license

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * La tarjeta de Inicio muestra la vigencia de la licencia activada, sea
 * cual sea el periodo validado en el servidor: permanente, 30 días o
 * cualquier otro. Sin licencia activa no hay tarjeta.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LicenseValidityTest {

  private val now = 1_800_000_000_000L // ~2027-01-15

  private fun snapshot(serverStatus: String, expiresAt: Long) = LicenseSnapshot(
    deviceId = "STP-TEST-1234",
    licenseKey = "LH-AB12-CD34-EF56",
    serverStatus = serverStatus,
    expiresAt = expiresAt,
    lastSuccessfulValidation = now,
    firstLaunchAt = now - 86_400_000L,
  )

  private fun date(ms: Long) =
    SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(Date(ms))

  @Test
  fun permanentLicenseShowsLifetime() {
    assertEquals("De por vida", licenseValidityDetail(snapshot("active", 0L), now))
  }

  @Test
  fun thirtyDayLicenseShowsDateAndRemainingDays() {
    val expiresAt = now + 30L * 86_400_000L

    assertEquals(
      "Válida hasta ${date(expiresAt)} · te quedan 30 días",
      licenseValidityDetail(snapshot("active", expiresAt), now),
    )
  }

  @Test
  fun oneDayLeftUsesSingular() {
    val expiresAt = now + 86_400_000L

    assertEquals(
      "Válida hasta ${date(expiresAt)} · te queda 1 día",
      licenseValidityDetail(snapshot("active", expiresAt), now),
    )
  }

  @Test
  fun noLicenseShowsNothing() {
    assertNull(licenseValidityDetail(snapshot("", 0L), now))
  }

  @Test
  fun expiredLicenseShowsNothing() {
    assertNull(licenseValidityDetail(snapshot("active", now - 86_400_000L), now))
  }
}

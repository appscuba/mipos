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
 * Tarjeta de licencia de la pantalla de activación (1.3.8): vigencia con
 * barra de progreso. La barra es la fracción que queda del periodo total
 * (desde la activación hasta el vencimiento).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LicenseProgressTest {

  private val now = 1_800_000_000_000L // ~2027-01-15
  private val day = 86_400_000L

  private fun snapshot(
    serverStatus: String,
    expiresAt: Long,
    activatedAt: Long = 0L,
  ) = LicenseSnapshot(
    deviceId = "STP-TEST-1234",
    licenseKey = "LH-AB12-CD34-EF56",
    serverStatus = serverStatus,
    expiresAt = expiresAt,
    lastSuccessfulValidation = now,
    firstLaunchAt = now - day,
    licenseActivatedAt = activatedAt,
  )

  private fun longDate(ms: Long) =
    SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale("es")).format(Date(ms))

  @Test
  fun thirtyDayLicenseShowsBarWithUsedAndRemaining() {
    val expiresAt = now + 29L * day
    val activatedAt = now - day

    val progress = licenseProgress(snapshot("active", expiresAt, activatedAt), now)!!

    assertEquals("Válida hasta ${longDate(expiresAt)}", progress.expiresText)
    assertEquals("Te quedan 29 días", progress.remainingText)
    assertEquals(29f / 30f, progress.fractionRemaining!!, 0.001f)
    assertEquals(1, progress.usedDays)
    assertEquals(29, progress.remainingDays)
  }

  @Test
  fun oneDayLeftUsesSingular() {
    val expiresAt = now + day
    val activatedAt = now - 29L * day

    val progress = licenseProgress(snapshot("active", expiresAt, activatedAt), now)!!

    assertEquals("Te queda 1 día", progress.remainingText)
    assertEquals(1, progress.remainingDays)
    assertEquals(29, progress.usedDays)
  }

  @Test
  fun permanentLicenseShowsLifetimeWithFullBar() {
    val progress = licenseProgress(snapshot("active", 0L), now)!!

    assertEquals("De por vida", progress.expiresText)
    // (1.3.9) «De por vida» sale una sola vez: remainingText es null en
    // permanente, antes se duplicaba (línea gris + línea verde).
    assertNull(progress.remainingText)
    assertEquals(1f, progress.fractionRemaining!!, 0.001f)
    assertNull(progress.usedDays)
    assertNull(progress.remainingDays)
  }

  @Test
  fun unknownActivationDateShowsTextWithoutBar() {
    val expiresAt = now + 29L * day

    val progress = licenseProgress(snapshot("active", expiresAt, 0L), now)!!

    assertEquals("Te quedan 29 días", progress.remainingText)
    assertEquals(29, progress.remainingDays)
    assertNull(progress.fractionRemaining)
    assertNull(progress.usedDays)
  }

  @Test
  fun noLicenseShowsNothing() {
    assertNull(licenseProgress(snapshot("", 0L), now))
  }

  @Test
  fun expiredLicenseShowsNothing() {
    assertNull(licenseProgress(snapshot("active", now - day, now - 30L * day), now))
  }
}

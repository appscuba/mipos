package com.example.data.plans

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Planes y precios desde LicenseHub (1.3.10): parseo de la respuesta de
 * `GET /api/v1/plans`, formato de duración y precio, y fallback (null)
 * cuando el endpoint no se puede leer.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RemotePlansTest {

  private val sampleJson = """
    {"application_slug":"mipos","plans":[
      {"id":1,"name":"Mensual","description":"Licencia mensual","price_cup":10,"duration_days":30,"max_devices":1},
      {"id":2,"name":"Permanente","description":null,"price_cup":250,"duration_days":null,"max_devices":1}
    ]}
  """.trimIndent()

  @Test
  fun parseRemotePlansMapsAllFields() {
    val plans = parseRemotePlans(sampleJson)
    assertEquals(2, plans.size)

    val monthly = plans[0]
    assertEquals("Mensual", monthly.name)
    assertEquals("Licencia mensual", monthly.description)
    assertEquals(10.0, monthly.priceCup)
    assertEquals(30, monthly.durationDays)
    assertEquals(1, monthly.maxDevices)

    val permanent = plans[1]
    assertEquals("Permanente", permanent.name)
    assertNull(permanent.description)
    assertEquals(250.0, permanent.priceCup)
    assertNull(permanent.durationDays)
  }

  @Test
  fun parseRemotePlansReturnsEmptyForInvalidJson() {
    assertTrue(parseRemotePlans("{no es json").isEmpty())
    assertTrue(parseRemotePlans("{}").isEmpty())
    assertTrue(parseRemotePlans("""{"application_slug":"mipos","plans":[]}""").isEmpty())
    // Un plan sin nombre se salta; el válido se conserva.
    val mixed = """{"plans":[{"name":"","price_cup":5},{"name":"Mensual","duration_days":30}]}"""
    val plans = parseRemotePlans(mixed)
    assertEquals(1, plans.size)
    assertEquals("Mensual", plans[0].name)
    assertNull(plans[0].priceCup)
  }

  @Test
  fun formatPlanDurationPermanentIsDePorVida() {
    assertEquals("De por vida", formatPlanDuration(null))
    assertEquals("30 días", formatPlanDuration(30))
    assertEquals("1 días", formatPlanDuration(1))
  }

  @Test
  fun formatPlanPriceFormatsCup() {
    assertEquals("10 CUP", formatPlanPrice(10.0))
    assertEquals("10.5 CUP", formatPlanPrice(10.5))
    assertNull(formatPlanPrice(null))
  }

  @Test
  fun fetchRemotePlansUsesFetcherResult() = runBlocking {
    val plans = fetchRemotePlans(fetcher = { sampleJson })
    assertEquals(2, plans?.size)
    assertEquals("Mensual", plans?.get(0)?.name)
  }

  @Test
  fun fetchRemotePlansReturnsNullOnFetcherFailure() = runBlocking {
    val plans = fetchRemotePlans(fetcher = { throw java.io.IOException("sin internet") })
    assertNull(plans)
  }
}

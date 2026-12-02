package com.example

import com.example.core.pricing.EffectivePrice
import com.example.data.local.db.entity.ExchangeRateEntity
import com.example.data.local.db.entity.ProductEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class EffectivePriceTest {

  private fun usdRate(rate: String) = ExchangeRateEntity(
    businessId = 1L,
    currencyCode = "USD",
    currencyName = "Dólar",
    symbol = "$",
    rateToBase = BigDecimal(rate),
  )

  private fun product(
    salePrice: String = "500",
    usdReference: String? = "1.25",
    autoUpdate: Boolean = true,
  ) = ProductEntity(
    businessId = 1L,
    name = "Azúcar",
    modality = "WEIGHT",
    baseUnit = "g",
    salePrice = BigDecimal(salePrice),
    defaultSaleUnit = "POUND",
    usdReferencePrice = usdReference?.let { BigDecimal(it) },
    autoUpdatePriceWithRate = autoUpdate,
  )

  @Test
  fun `con el interruptor activo el precio es USD por tasa vigente`() {
    // 1.25 USD × 380 CUP = 475 CUP.
    val price = EffectivePrice.resolve(product(), listOf(usdRate("380")))
    assertEquals(0, BigDecimal("475.00").compareTo(price))
  }

  @Test
  fun `si la tasa sube el precio sube`() {
    // 1.25 USD × 450 CUP = 562.50 CUP.
    val price = EffectivePrice.resolve(product(), listOf(usdRate("450")))
    assertEquals(0, BigDecimal("562.50").compareTo(price))
  }

  @Test
  fun `si la tasa baja el precio baja`() {
    // 1.25 USD × 300 CUP = 375 CUP: el cambio es en los dos sentidos.
    val price = EffectivePrice.resolve(product(), listOf(usdRate("300")))
    assertEquals(0, BigDecimal("375.00").compareTo(price))
  }

  @Test
  fun `sin el interruptor el precio sigue fijo aunque haya tasa`() {
    val price = EffectivePrice.resolve(product(autoUpdate = false), listOf(usdRate("450")))
    assertEquals(0, BigDecimal("500.00").compareTo(price))
  }

  @Test
  fun `sin tasa USD guardada se queda el precio fijo`() {
    val price = EffectivePrice.resolve(product(), emptyList())
    assertEquals(0, BigDecimal("500.00").compareTo(price))
  }

  @Test
  fun `sin precio de referencia en USD se queda el precio fijo`() {
    val price = EffectivePrice.resolve(product(usdReference = null), listOf(usdRate("450")))
    assertEquals(0, BigDecimal("500.00").compareTo(price))
  }

  @Test
  fun `la tasa USD inactiva no se usa`() {
    val inactive = usdRate("450").copy(isActive = false)
    val price = EffectivePrice.resolve(product(), listOf(inactive))
    assertEquals(0, BigDecimal("500.00").compareTo(price))
  }
}

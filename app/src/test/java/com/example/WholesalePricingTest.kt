package com.example

import com.example.core.pricing.WholesalePricing
import com.example.data.local.db.entity.ProductEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class WholesalePricingTest {

  private fun sugar(
    wholesalePrice: BigDecimal? = BigDecimal("470"),
    wholesaleMin: BigDecimal? = BigDecimal("10"),
  ) = ProductEntity(
    businessId = 1L,
    name = "Azúcar",
    modality = "WEIGHT",
    baseUnit = "g",
    salePrice = BigDecimal("500"),
    defaultSaleUnit = "POUND",
    wholesalePricePerSaleUnit = wholesalePrice,
    wholesaleMinSaleUnits = wholesaleMin,
  )

  @Test
  fun `por debajo de la minima no aplica el mayorista`() {
    assertNull(WholesalePricing.resolveWholesalePrice(sugar(), BigDecimal("9")))
    assertFalse(WholesalePricing.applies(sugar(), BigDecimal("9")))
  }

  @Test
  fun `justo en la minima aplica el mayorista`() {
    assertEquals(0, BigDecimal("470").compareTo(WholesalePricing.resolveWholesalePrice(sugar(), BigDecimal("10"))!!))
    assertTrue(WholesalePricing.applies(sugar(), BigDecimal("10")))
  }

  @Test
  fun `por encima de la minima aplica el mayorista`() {
    assertEquals(0, BigDecimal("470").compareTo(WholesalePricing.resolveWholesalePrice(sugar(), BigDecimal("12"))!!))
  }

  @Test
  fun `sin precio mayorista nunca aplica`() {
    assertNull(WholesalePricing.resolveWholesalePrice(sugar(wholesalePrice = null), BigDecimal("100")))
  }

  @Test
  fun `sin minima definida nunca aplica aunque haya precio`() {
    assertNull(WholesalePricing.resolveWholesalePrice(sugar(wholesaleMin = null), BigDecimal("100")))
  }

  @Test
  fun `precio mayorista cero o negativo nunca aplica`() {
    assertNull(WholesalePricing.resolveWholesalePrice(sugar(wholesalePrice = BigDecimal.ZERO), BigDecimal("100")))
    assertNull(WholesalePricing.resolveWholesalePrice(sugar(wholesalePrice = BigDecimal("-5")), BigDecimal("100")))
  }

  @Test
  fun `12 libras mayoristas totalizan 5640 CUP`() {
    val price = WholesalePricing.resolveWholesalePrice(sugar(), BigDecimal("12"))!!
    val lineTotal = price.multiply(BigDecimal("12")).setScale(2, java.math.RoundingMode.HALF_UP)
    assertEquals(0, BigDecimal("5640.00").compareTo(lineTotal))
  }

  @Test
  fun `9 libras minoristas totalizan 4500 CUP con el precio fijo`() {
    val price = WholesalePricing.resolveWholesalePrice(sugar(), BigDecimal("9"))
    val lineTotal = (price ?: BigDecimal("500")).multiply(BigDecimal("9")).setScale(2, java.math.RoundingMode.HALF_UP)
    assertEquals(0, BigDecimal("4500.00").compareTo(lineTotal))
  }

  @Test
  fun `la minima se mide en unidades de venta, no en gramos`() {
    // 12 lb en gramos son 5443.1084 g: la comparación debe hacerse contra
    // la mínima de 10 lb, no contra 10 g.
    assertTrue(WholesalePricing.applies(sugar(), BigDecimal("12")))
    assertFalse(WholesalePricing.applies(sugar(), BigDecimal("5")))
  }
}

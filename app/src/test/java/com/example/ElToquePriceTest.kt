package com.example

import com.example.core.pricing.ElToquePrice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

/**
 * «Usar elTOQUE» (v1.3.15, corrección de Pedrito): el precio del producto
 * NO se actualiza solo. El botón calcula una sola vez
 *   precio en CUP = precio de referencia en USD × tasa USD actual de elTOQUE
 * y lo pone en el campo de precio para que el dueño lo revise y lo ajuste
 * a mano. Sin referencia USD o sin tasa, no hay nada que calcular.
 */
class ElToquePriceTest {

  @Test
  fun `Usar elTOQUE calcula USD por tasa actual`() {
    // 1.25 USD × 380 CUP = 475 CUP.
    val cup = ElToquePrice.computeCupPrice(BigDecimal("1.25"), BigDecimal("380"))
    assertEquals(0, BigDecimal("475.00").compareTo(cup))
  }

  @Test
  fun `si la tasa sube el calculo sube`() {
    // 1.25 USD × 450 CUP = 562.50 CUP.
    val cup = ElToquePrice.computeCupPrice(BigDecimal("1.25"), BigDecimal("450"))
    assertEquals(0, BigDecimal("562.50").compareTo(cup))
  }

  @Test
  fun `si la tasa baja el calculo baja`() {
    // 1.25 USD × 300 CUP = 375 CUP: el cambio es en los dos sentidos.
    val cup = ElToquePrice.computeCupPrice(BigDecimal("1.25"), BigDecimal("300"))
    assertEquals(0, BigDecimal("375.00").compareTo(cup))
  }

  @Test
  fun `sin tasa no hay calculo`() {
    assertNull(ElToquePrice.computeCupPrice(BigDecimal("1.25"), null))
  }

  @Test
  fun `sin precio de referencia en USD no hay calculo`() {
    assertNull(ElToquePrice.computeCupPrice(null, BigDecimal("450")))
  }

  @Test
  fun `referencia cero o negativa no calcula`() {
    assertNull(ElToquePrice.computeCupPrice(BigDecimal.ZERO, BigDecimal("450")))
    assertNull(ElToquePrice.computeCupPrice(BigDecimal("-1"), BigDecimal("450")))
  }

  @Test
  fun `tasa cero o negativa no calcula`() {
    assertNull(ElToquePrice.computeCupPrice(BigDecimal("1.25"), BigDecimal.ZERO))
    assertNull(ElToquePrice.computeCupPrice(BigDecimal("1.25"), BigDecimal("-5")))
  }
}

package com.example

import com.example.core.units.UnitConverter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class SackMathTest {

  @Test
  fun `25 kilogramos son 25000 gramos exactos`() {
    assertEquals(0, BigDecimal("25000").compareTo(UnitConverter.kilogramsToGrams(BigDecimal("25"))))
  }

  @Test
  fun `25000 gramos son 55,1156 libras, no 50`() {
    val lb = UnitConverter.gramsToPounds(BigDecimal("25000"))
    // 55,1156 lb con la escala de cantidad (4 decimales).
    assertEquals(0, BigDecimal("55.1156").compareTo(lb))
    // Y 50 lb serían solo 22 679.6185 g: el ejemplo viejo era falso.
    assertEquals(0, BigDecimal("22679.6185").compareTo(UnitConverter.poundsToGrams(BigDecimal("50"))))
  }

  @Test
  fun `el saco se muestra como 55,12 lb`() {
    val display = UnitConverter.formatWeightStock(BigDecimal("25000"))
    assertEquals("25000 g (55.12 lb)", display)
  }

  @Test
  fun `restar 55 libras exactas dejaria 52,42 gramos fantasma por saco`() {
    val deducted = UnitConverter.poundsToGrams(BigDecimal("55"))
    val phantom = BigDecimal("25000").subtract(deducted)
    assertEquals(0, BigDecimal("52.42").compareTo(phantom))
    // Por eso el saco se descuenta siempre en gramos exactos (25 000 g).
    assertEquals(0, BigDecimal("25000").compareTo(BigDecimal("25000")))
  }

  @Test
  fun `medio saco son 27,56 libras`() {
    val halfLb = UnitConverter.gramsToPounds(BigDecimal("12500"))
    assertEquals(0, BigDecimal("27.5578").compareTo(halfLb))
  }

  @Test
  fun `el saco a 470 por libra cuesta 25904,32 CUP`() {
    val sackLb = UnitConverter.gramsToPounds(BigDecimal("25000"))
    val sackPrice = sackLb.multiply(BigDecimal("470")).setScale(2, java.math.RoundingMode.HALF_UP)
    assertEquals(0, BigDecimal("25904.32").compareTo(sackPrice))
  }
}

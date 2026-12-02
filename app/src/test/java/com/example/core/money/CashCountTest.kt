package com.example.core.money

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Arqueo de caja (1.3.17): lógica pura del conteo de billetes CUP.
 * Sin Android: corre como test unitario normal.
 */
class CashCountTest {

  @Test
  fun `el total suma denominacion por cantidad`() {
    val total = CashCount.total(mapOf(1000 to 2, 500 to 1, 100 to 3, 3 to 4, 1 to 7))
    assertEquals(0, BigDecimal("2819").compareTo(total))
  }

  @Test
  fun `el total de un conteo vacio es cero`() {
    assertEquals(0, BigDecimal.ZERO.compareTo(CashCount.total(emptyMap())))
  }

  @Test
  fun `el total rechaza cantidades negativas`() {
    try {
      CashCount.total(mapOf(100 to -1))
      throw AssertionError("Debía fallar con cantidad negativa.")
    } catch (e: IllegalArgumentException) {
      assertTrue(e.message!!.contains("negativa"))
    }
  }

  @Test
  fun `serializar guarda solo cantidades mayores que cero de mayor a menor`() {
    val text = CashCount.serialize(mapOf(100 to 5, 1000 to 1, 50 to 0, 500 to 2))
    assertEquals("1000=1;500=2;100=5", text)
  }

  @Test
  fun `serializar un conteo vacio es texto vacio`() {
    assertEquals("", CashCount.serialize(emptyMap()))
  }

  @Test
  fun `parsear devuelve el conteo y ignora entradas mal formadas`() {
    val parsed = CashCount.parse("1000=2;500=1;basura;100=;50=-1;=3;20=4")
    assertEquals(mapOf(1000 to 2, 500 to 1, 20 to 4), parsed)
  }

  @Test
  fun `parsear texto vacio devuelve mapa vacio`() {
    assertTrue(CashCount.parse("").isEmpty())
    assertTrue(CashCount.parse("   ").isEmpty())
  }

  @Test
  fun `serializar y parsear son inversos`() {
    val counts = mapOf(1000 to 1, 200 to 3, 10 to 7, 1 to 2)
    assertEquals(counts, CashCount.parse(CashCount.serialize(counts)))
  }

  @Test
  fun `la diferencia es positivo para sobrante y negativo para faltante`() {
    assertEquals(0, BigDecimal("150").compareTo(CashCount.difference(BigDecimal("1150"), BigDecimal("1000"))))
    assertEquals(0, BigDecimal("-80").compareTo(CashCount.difference(BigDecimal("920"), BigDecimal("1000"))))
    assertEquals(0, BigDecimal.ZERO.compareTo(CashCount.difference(BigDecimal("1000"), BigDecimal("1000"))))
  }

  @Test
  fun `las denominaciones son las del peso cubano en circulacion`() {
    assertEquals(listOf(1000, 500, 200, 100, 50, 20, 10, 5, 3, 1), CashCount.DENOMINATIONS_CUP)
  }
}

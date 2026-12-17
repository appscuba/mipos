package com.example.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * (DINERO) Importes con separador de miles, tolerancia de un centavo
 * y cobro exacto en USD. Antes «1,000.50» caía a 0 en los formularios
 * y el cobro exacto en USD dejaba centavos de deuda.
 */
class MoneyMathParseDineroTest {

  private fun assertMoney(expected: String, actual: BigDecimal?) {
    assertEquals(0, BigDecimal(expected).compareTo(actual))
  }

  @Test
  fun `separador de miles en formato ingles y espanol`() {
    assertMoney("1000.50", MoneyMath.parseMoneyOrNull("1,000.50"))
    assertMoney("1000.50", MoneyMath.parseMoneyOrNull("1.000,50"))
    assertMoney("1000000.00", MoneyMath.parseMoneyOrNull("1,000,000"))
    assertMoney("1000000.00", MoneyMath.parseMoneyOrNull("1.000.000"))
    assertMoney("1234567.89", MoneyMath.parseMoneyOrNull("1,234,567.89"))
    assertMoney("1234567.89", MoneyMath.parseMoneyOrNull("1.234.567,89"))
    assertMoney("1000.50", MoneyMath.parseMoneyOrNull("1 000,50"))
    assertMoney("1000.50", MoneyMath.parseMoneyOrNull("\$1,000.50"))
    assertMoney("-1000.50", MoneyMath.parseMoneyOrNull("-1.000,50"))
  }

  @Test
  fun `un solo separador sigue siendo decimal como siempre`() {
    assertMoney("1.50", MoneyMath.parseMoneyOrNull("1,500"))
    assertMoney("1.00", MoneyMath.parseMoneyOrNull("1.000"))
    assertMoney("250.75", MoneyMath.parseMoneyOrNull("250,75"))
    assertMoney("250.75", MoneyMath.parseMoneyOrNull("250.75"))
    assertMoney("0.50", MoneyMath.parseMoneyOrNull(",5"))
  }

  @Test
  fun `texto invalido devuelve null en vez de cero`() {
    assertNull(MoneyMath.parseMoneyOrNull(""))
    assertNull(MoneyMath.parseMoneyOrNull("abc"))
    assertNull(MoneyMath.parseMoneyOrNull("1.2.3.4.5"))
    assertNull(MoneyMath.parseMoneyOrNull("12a34"))
    assertNull(MoneyMath.parseDecimalOrNull("1,2,3"))
  }

  @Test
  fun `money y decimal interpretan miles y lanzan si es invalido`() {
    assertMoney("1000.50", MoneyMath.money("1,000.50"))
    assertMoney("1000.5000", MoneyMath.decimal("1.000,50"))
    assertTrue(runCatching { MoneyMath.money("abc") }.isFailure)
  }

  @Test
  fun `tolerancia de un centavo salda el pendiente`() {
    assertMoney("0", MoneyMath.pendingAfterPayment(BigDecimal("100.00"), BigDecimal("99.99")))
    assertMoney("0", MoneyMath.pendingAfterPayment(BigDecimal("100.00"), BigDecimal("100.01")))
    assertMoney("0.02", MoneyMath.pendingAfterPayment(BigDecimal("100.00"), BigDecimal("99.98")))
    assertMoney("40.00", MoneyMath.pendingAfterPayment(BigDecimal("100.00"), BigDecimal("60.00")))
  }

  @Test
  fun `cobro exacto en USD cubre el total sin dejar centavos`() {
    // Total 1000 CUP a 333 CUP/USD: el exacto es 3.00 USD, que a la
    // tasa del día solo cubre 999.00 y dejaba 1.00 de deuda.
    val total = BigDecimal("1000.00")
    val rate = BigDecimal("333.0000")
    val exactUsd = MoneyMath.exactForeignAmount(total, rate)
    assertMoney("3.00", exactUsd)
    assertMoney("999.00", MoneyMath.convertToBase(exactUsd, rate))

    val effectiveRate = MoneyMath.exactForeignRate(total, exactUsd)
    assertMoney("1000.00", MoneyMath.convertToBase(exactUsd, effectiveRate))
    assertMoney("0", MoneyMath.pendingAfterPayment(total, MoneyMath.convertToBase(exactUsd, effectiveRate)))
  }

  @Test
  fun `USD en billetes es efectivo fisico`() {
    assertTrue(MoneyMath.isPhysicalCashMethod("CASH"))
    assertTrue(MoneyMath.isPhysicalCashMethod("USD"))
    assertTrue(!MoneyMath.isPhysicalCashMethod("TRANSFER"))
    assertTrue(!MoneyMath.isPhysicalCashMethod("OTHER"))
  }
}

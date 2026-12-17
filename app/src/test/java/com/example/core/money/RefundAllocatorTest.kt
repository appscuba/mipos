package com.example.core.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** (DINERO) La devolución sigue el método original, no todo efectivo. */
class RefundAllocatorTest {

  private fun source(method: String, currency: String, physical: Boolean, original: String, base: String) =
    RefundSource(method, currency, physical, BigDecimal(original), BigDecimal(base))

  private fun assertBase(expected: String, slice: RefundSlice) {
    assertEquals(0, BigDecimal(expected).compareTo(slice.baseAmount))
  }

  @Test
  fun `venta mixta efectivo y transferencia devuelve proporcional`() {
    val sources = listOf(
      source("CASH", "CUP", true, "500.00", "500.00"),
      source("TRANSFER", "CUP", false, "500.00", "500.00"),
    )
    val refund = RefundAllocator.allocate(sources, emptyList(), BigDecimal("200.00"))
    assertEquals(2, refund.size)
    assertBase("100.00", refund.first { it.paymentMethod == "CASH" })
    assertBase("100.00", refund.first { it.paymentMethod == "TRANSFER" })
  }

  @Test
  fun `venta en USD devuelve USD fisico no CUP del cajon`() {
    val sources = listOf(source("USD", "USD", true, "10.00", "3200.00"))
    val refund = RefundAllocator.allocate(sources, emptyList(), BigDecimal("1600.00"))
    assertEquals(1, refund.size)
    assertEquals("USD", refund.single().currencyCode)
    assertTrue(refund.single().isPhysicalCash)
    assertEquals(0, BigDecimal("5.00").compareTo(refund.single().originalAmount))
    assertBase("1600.00", refund.single())
  }

  @Test
  fun `segunda devolucion descuenta lo ya devuelto por metodo`() {
    val sources = listOf(
      source("CASH", "CUP", true, "500.00", "500.00"),
      source("TRANSFER", "CUP", false, "500.00", "500.00"),
    )
    // Primera devolución histórica: salió todo en efectivo.
    val already = listOf(RefundSlice("CASH", "CUP", true, BigDecimal("200.00"), BigDecimal("200.00")))
    // Quedan 300 efectivo + 500 transferencia; devolver 400 reparte 150/250.
    val refund = RefundAllocator.allocate(sources, already, BigDecimal("400.00"))
    assertBase("150.00", refund.first { it.paymentMethod == "CASH" })
    assertBase("250.00", refund.first { it.paymentMethod == "TRANSFER" })
  }

  @Test
  fun `anular devuelve todo lo que queda metodo a metodo`() {
    val sources = listOf(
      source("CASH", "CUP", true, "500.00", "500.00"),
      source("USD", "USD", true, "10.00", "3200.00"),
      source("TRANSFER", "CUP", false, "300.00", "300.00"),
    )
    val already = listOf(RefundSlice("CASH", "CUP", true, BigDecimal("500.00"), BigDecimal("500.00")))
    val refund = RefundAllocator.allocate(sources, already, BigDecimal("999999.00"))
    assertEquals(2, refund.size)
    assertBase("3200.00", refund.first { it.paymentMethod == "USD" })
    assertBase("300.00", refund.first { it.paymentMethod == "TRANSFER" })
  }

  @Test
  fun `redondeo no pierde ni inventa centavos`() {
    val sources = listOf(
      source("CASH", "CUP", true, "100.00", "100.00"),
      source("TRANSFER", "CUP", false, "100.00", "100.00"),
      source("OTHER", "CUP", false, "100.00", "100.00"),
    )
    val refund = RefundAllocator.allocate(sources, emptyList(), BigDecimal("100.00"))
    val total = refund.fold(BigDecimal.ZERO) { acc, s -> acc.add(s.baseAmount) }
    assertEquals(0, BigDecimal("100.00").compareTo(total))
    assertTrue(refund.all { it.baseAmount <= BigDecimal("100.00") })
  }
}

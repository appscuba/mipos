package com.example

import com.example.data.repository.SaleDetailDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** (DINERO) El respaldo conserva isWholesale de la línea de venta. */
class DineroRespaldoWholesaleTest {

  private val dto = SaleDetailDto(
    id = 1L,
    saleId = 2L,
    productId = 3L,
    productNameSnapshot = "Arroz",
    unitLabel = "lb",
    enteredQuantity = "10",
    appliedEquivalence = "453.59237",
    baseQuantityDeducted = "4535.9237",
    returnedBaseQuantity = "0",
    unitSalePriceBase = "400.00",
    historicalUnitCostBase = "300.00",
    lineTotalBase = "4000.00",
    lineCostBase = "3000.00",
    lineGrossProfitBase = "1000.00",
    isWholesale = true,
  )

  @Test
  fun `isWholesale sobrevive al JSON del respaldo`() {
    val json = Json.encodeToString(dto)
    assertTrue(json.contains("\"isWholesale\":true"))
    assertEquals(dto, Json.decodeFromString<SaleDetailDto>(json))
  }

  @Test
  fun `respaldo viejo sin isWholesale se lee como minorista`() {
    val oldJson = """
      {"id":1,"saleId":2,"productId":3,"productNameSnapshot":"Arroz","unitLabel":"lb",
      "enteredQuantity":"10","appliedEquivalence":"453.59237","baseQuantityDeducted":"4535.9237",
      "returnedBaseQuantity":"0","unitSalePriceBase":"400.00","historicalUnitCostBase":"300.00",
      "lineTotalBase":"4000.00","lineCostBase":"3000.00","lineGrossProfitBase":"1000.00"}
    """.trimIndent()
    val decoded = Json.decodeFromString<SaleDetailDto>(oldJson)
    assertEquals(false, decoded.isWholesale)
  }
}

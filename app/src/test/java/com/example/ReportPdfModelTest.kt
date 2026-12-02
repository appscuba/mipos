package com.example

import com.example.core.pdf.ReportPdfModel
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.local.db.entity.PaymentEntity
import com.example.data.local.db.entity.SaleDetailEntity
import com.example.data.local.db.entity.SaleEntity
import com.example.data.repository.BusinessReportSnapshot
import com.example.data.repository.ExpenseCategoryTotal
import com.example.data.repository.InventoryReportRow
import com.example.data.repository.ProductProfitabilityRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ReportPdfModelTest {

  private fun snapshot() = BusinessReportSnapshot(
    primaryCurrency = "CUP",
    salesCount = 2,
    purchasesCount = 1,
    expensesCount = 1,
    netSalesBase = BigDecimal("10640"),
    cogsBase = BigDecimal("8000"),
    grossProfitBase = BigDecimal("2640"),
    grossMarginPercent = BigDecimal("24.8"),
    operatingExpensesBase = BigDecimal("500"),
    expenseBreakdown = listOf(ExpenseCategoryTotal("Transporte", BigDecimal("500"), 1)),
    netProfitBase = BigDecimal("2140"),
    netMarginPercent = BigDecimal("20.1"),
    totalPurchasesBase = BigDecimal("9000"),
    extraIncomeBase = BigDecimal.ZERO,
    investedCapitalBase = BigDecimal.ZERO,
    ownerWithdrawalsBase = BigDecimal.ZERO,
    inventoryValueBase = BigDecimal("25904.32"),
    currentCashDrawerBase = BigDecimal("10000"),
    customerReceivableBase = BigDecimal.ZERO,
    supplierPayableBase = BigDecimal.ZERO,
    productProfitability = listOf(
      ProductProfitabilityRow(1L, "Azúcar", "12 lb", BigDecimal("5640"), BigDecimal("4800"), BigDecimal("840"), BigDecimal("14.9")),
    ),
    paymentMethodTotals = mapOf("CASH" to BigDecimal("10640")),
    inventoryRows = listOf(
      InventoryReportRow("Azúcar", "25000 g (55.12 lb)", "lb", BigDecimal("400"), BigDecimal("25904.32"), isLowStock = false),
      InventoryReportRow("Sal", "100 g (0.22 lb)", "lb", BigDecimal("50"), BigDecimal("11.03"), isLowStock = true),
    ),
  )

  @Test
  fun `el reporte trae encabezado, resumen, ventas, inventario y pie`() {
    val model = ReportPdfModel.buildReport(snapshot(), "Maná Shop", "Mes")
    assertTrue(model.title.contains("Maná Shop"))
    assertTrue(model.headerLines.any { it.contains("Mes") })
    assertEquals("Generado con Stock+", model.footerText)
    val titles = model.sections.map { it.title }
    assertTrue(titles.contains("Resumen del período"))
    assertTrue(titles.contains("Ventas por producto"))
    assertTrue(titles.contains("Inventario completo"))
    assertTrue(titles.contains("Gastos por categoría"))
    assertTrue(titles.contains("Pagos por método"))
  }

  @Test
  fun `el inventario completo muestra existencias, costo, valor y stock bajo`() {
    val model = ReportPdfModel.buildReport(snapshot(), "Maná Shop", "Mes")
    val inventory = model.sections.first { it.title == "Inventario completo" }
    val table = inventory.table!!
    assertEquals(listOf("Producto", "Existencias", "Unidad", "Costo", "Valor"), table.headers)
    assertTrue(table.rows.any { it[0] == "Azúcar" && it[1] == "25000 g (55.12 lb)" && it[4].contains("25,904.32") })
    assertTrue(table.rows.any { it[0] == "Sal (stock bajo)" })
    // Fila de totales con el valor del inventario.
    assertTrue(table.footer!!.last().contains("25,904.32"))
  }

  @Test
  fun `el comprobante marca el mayorista y la equivalencia del saco`() {
    val business = BusinessEntity(
      id = 1L, name = "Maná Shop", businessType = "Tienda / Bodega",
      phone = "555-1234", address = "Calle 10", primaryCurrency = "CUP",
    )
    val sale = SaleEntity(
      id = 1L, businessId = 1L, receiptNumber = "V-00001", clientRequestId = "r1",
      saleDate = 0L, currencyCode = "CUP", subtotalBase = BigDecimal("31544.32"),
      totalBase = BigDecimal("31544.32"), totalOriginal = BigDecimal("31544.32"),
      paidBase = BigDecimal("31544.32"), totalCostOfGoodsBase = BigDecimal("26800"),
      grossProfitBase = BigDecimal("4744.32"),
    )
    val details = listOf(
      SaleDetailEntity(
        saleId = 1L, productId = 1L, productNameSnapshot = "Azúcar",
        unitLabel = "lb", enteredQuantity = BigDecimal("12"),
        appliedEquivalence = BigDecimal("453.59237"), baseQuantityDeducted = BigDecimal("5443.1084"),
        unitSalePriceBase = BigDecimal("470"), historicalUnitCostBase = BigDecimal("400"),
        lineTotalBase = BigDecimal("5640"), lineCostBase = BigDecimal("4800"),
        lineGrossProfitBase = BigDecimal("840"), isWholesale = true,
      ),
      SaleDetailEntity(
        saleId = 1L, productId = 1L, productNameSnapshot = "Azúcar",
        unitLabel = "Saco", enteredQuantity = BigDecimal.ONE,
        appliedEquivalence = BigDecimal("25000"), baseQuantityDeducted = BigDecimal("25000"),
        unitSalePriceBase = BigDecimal("25904.32"), historicalUnitCostBase = BigDecimal("22000"),
        lineTotalBase = BigDecimal("25904.32"), lineCostBase = BigDecimal("22000"),
        lineGrossProfitBase = BigDecimal("3904.32"),
      ),
    )
    val model = ReportPdfModel.buildReceipt(
      business = business, sale = sale, details = details,
      payments = listOf(
        PaymentEntity(businessId = 1L, referenceType = "SALE", referenceId = 1L, paymentMethod = "CASH", currencyCode = "CUP", originalAmount = BigDecimal("31544.32"), exchangeRateToBase = BigDecimal.ONE, convertedAmountBase = BigDecimal("31544.32"), isPhysicalCash = true, paymentDate = 0L),
      ),
      customerName = null,
    )
    assertTrue(model.title.contains("V-00001"))
    assertTrue(model.headerLines.any { it.contains("Maná Shop") })
    val products = model.sections.first { it.title == "Productos" }.table!!
    val wholesaleRow = products.rows[0]
    assertTrue(wholesaleRow[1].contains("12 lb (Mayorista)"))
    assertTrue(wholesaleRow[3].contains("5,640.00"))
    val sackRow = products.rows[1]
    assertTrue(sackRow[1].contains("1 Saco"))
    // Equivalencia del saco en la misma línea: 25 000 g = 55.12 lb.
    assertTrue(sackRow[1].contains("25000 g (55.12 lb)"))
    assertTrue(sackRow[3].contains("25,904.32"))
    val totals = model.sections.first { it.title == "Totales" }.table!!
    assertTrue(totals.rows.any { it[0] == "TOTAL" && it[1].contains("31,544.32") })
    assertEquals("Generado con Stock+", model.footerText)
  }

  @Test
  fun `el logo del negocio viaja en el modelo y solo vale file`() {
    assertEquals("/data/data/app/files/logo.png", ReportPdfModel.logoPathFromUri("file:///data/data/app/files/logo.png"))
    assertEquals("/data/data/app/files/logo.png", ReportPdfModel.logoPathFromUri("/data/data/app/files/logo.png"))
    assertNull(ReportPdfModel.logoPathFromUri("content://com.android.providers.media/logo"))
    assertNull(ReportPdfModel.logoPathFromUri(null))
    assertNull(ReportPdfModel.logoPathFromUri(""))
    val model = ReportPdfModel.buildReport(snapshot(), "Maná Shop", "Mes", logoPath = "/data/logo.png")
    assertEquals("/data/logo.png", model.logoPath)
  }

  @Test
  fun `la nota de equivalencia solo aparece en presentaciones`() {
    val base = SaleDetailEntity(
      saleId = 1L, productId = 1L, productNameSnapshot = "Azúcar",
      unitLabel = "lb", enteredQuantity = BigDecimal("2"),
      appliedEquivalence = BigDecimal("453.59237"), baseQuantityDeducted = BigDecimal("907.1847"),
      unitSalePriceBase = BigDecimal("500"), historicalUnitCostBase = BigDecimal("400"),
      lineTotalBase = BigDecimal("1000"), lineCostBase = BigDecimal("800"),
      lineGrossProfitBase = BigDecimal("200"),
    )
    assertEquals("", ReportPdfModel.presentationEquivalenceNote(base, BigDecimal("453.59237")))
    val sack = base.copy(unitLabel = "Saco", appliedEquivalence = BigDecimal("25000"))
    assertEquals("\n(25000 g (55.12 lb))", ReportPdfModel.presentationEquivalenceNote(sack, BigDecimal("453.59237")))
    val box = base.copy(unitLabel = "Caja", appliedEquivalence = BigDecimal("12"))
    assertEquals("\n(12 u)", ReportPdfModel.presentationEquivalenceNote(box, BigDecimal("453.59237")))
  }
}

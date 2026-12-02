package com.example

import com.example.core.xlsx.ReportXlsxModel
import com.example.core.xlsx.XlsxCell
import com.example.core.xlsx.XlsxSheet
import com.example.core.xlsx.XlsxStyle
import com.example.core.xlsx.XlsxWorkbook
import com.example.core.xlsx.XlsxWriter
import com.example.data.repository.BusinessReportSnapshot
import com.example.data.repository.ExpenseCategoryTotal
import com.example.data.repository.InventoryReportRow
import com.example.data.repository.ProductProfitabilityRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream

class XlsxWriterTest {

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

  /** Lee el .xlsx generado y devuelve el contenido de cada entrada del ZIP. */
  private fun readZip(bytes: ByteArray): Map<String, String> {
    val entries = mutableMapOf<String, String>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
      var entry = zip.nextEntry
      while (entry != null) {
        entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
        entry = zip.nextEntry
      }
    }
    return entries
  }

  @Test
  fun `el xlsx es un ZIP valido con todas las partes y las tres hojas`() {
    val bytes = XlsxWriter.write(ReportXlsxModel.build(snapshot(), "Maná Shop", "Mes"))
    // Firma ZIP.
    assertEquals('P', bytes[0].toInt().toChar())
    assertEquals('K', bytes[1].toInt().toChar())

    val zip = readZip(bytes)
    val expected = listOf(
      "[Content_Types].xml",
      "_rels/.rels",
      "xl/workbook.xml",
      "xl/_rels/workbook.xml.rels",
      "xl/worksheets/sheet1.xml",
      "xl/worksheets/sheet2.xml",
      "xl/worksheets/sheet3.xml",
      "xl/sharedStrings.xml",
      "xl/styles.xml",
    )
    for (name in expected) assertTrue("falta $name", zip.containsKey(name))

    val workbook = zip.getValue("xl/workbook.xml")
    assertTrue(workbook.contains("Resumen"))
    assertTrue(workbook.contains("Inventario"))
    assertTrue(workbook.contains("Productos"))
  }

  @Test
  fun `el resumen trae ventas netas y ganancia neta como numeros`() {
    val zip = readZip(XlsxWriter.write(ReportXlsxModel.build(snapshot(), "Maná Shop", "Mes")))
    val shared = zip.getValue("xl/sharedStrings.xml")
    assertTrue(shared.contains("Ganancia neta (20.1%)"))
    assertTrue(shared.contains("Balance y Patrimonio"))
    val sheet1 = zip.getValue("xl/worksheets/sheet1.xml")
    assertTrue(sheet1.contains("<v>10640</v>"))
    assertTrue(sheet1.contains("<v>2140</v>"))
    assertTrue(sheet1.contains("<v>25904.32</v>"))
  }

  @Test
  fun `el inventario completo trae productos, stock, costo, valor y stock bajo`() {
    val zip = readZip(XlsxWriter.write(ReportXlsxModel.build(snapshot(), "Maná Shop", "Mes")))
    val shared = zip.getValue("xl/sharedStrings.xml")
    assertTrue(shared.contains("Azúcar"))
    assertTrue(shared.contains("25000 g (55.12 lb)"))
    assertTrue(shared.contains("Sal (stock bajo)"))
    val sheet2 = zip.getValue("xl/worksheets/sheet2.xml")
    assertTrue(sheet2.contains("<v>25904.32</v>"))
    assertTrue(sheet2.contains("<v>400</v>"))
    assertTrue(shared.contains("Total inventario"))
  }

  @Test
  fun `los productos traen ingresos, costo, ganancia y margen`() {
    val zip = readZip(XlsxWriter.write(ReportXlsxModel.build(snapshot(), "Maná Shop", "Mes")))
    val sheet3 = zip.getValue("xl/worksheets/sheet3.xml")
    assertTrue(sheet3.contains("<v>5640</v>"))
    assertTrue(sheet3.contains("<v>840</v>"))
    assertTrue(sheet3.contains("<v>14.9</v>"))
  }

  @Test
  fun `los estilos incluyen el formato de moneda y la negrita de encabezado`() {
    val zip = readZip(XlsxWriter.write(ReportXlsxModel.build(snapshot(), "Maná Shop", "Mes")))
    val styles = zip.getValue("xl/styles.xml")
    assertTrue(styles.contains("numFmtId=\"164\""))
    assertTrue(styles.contains("#,##0.00"))
  }

  @Test
  fun `los caracteres especiales se escapan en el XML`() {
    val workbook = XlsxWorkbook(
      sheets = listOf(
        XlsxSheet(
          "Prueba",
          listOf(listOf(XlsxCell.text("Café & Té <test>"), XlsxCell.money(BigDecimal("12.50")))),
        ),
      ),
    )
    val zip = readZip(XlsxWriter.write(workbook))
    val shared = zip.getValue("xl/sharedStrings.xml")
    assertTrue(shared.contains("Café &amp; Té &lt;test&gt;"))
    assertTrue(zip.getValue("xl/worksheets/sheet1.xml").contains("<v>12.50</v>"))
  }
}

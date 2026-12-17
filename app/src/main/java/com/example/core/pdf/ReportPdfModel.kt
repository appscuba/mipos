package com.example.core.pdf

import com.example.core.money.MoneyMath
import com.example.core.units.UnitConverter
import com.example.data.local.db.entity.BusinessEntity
import com.example.data.local.db.entity.PaymentEntity
import com.example.data.local.db.entity.SaleDetailEntity
import com.example.data.local.db.entity.SaleEntity
import com.example.data.repository.BusinessReportSnapshot
import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Modelo de documento PDF independiente de Android: se puede construir y
 * probar en tests unitarios sin PdfDocument. El renderizado vive en
 * [PdfRenderer] y solo dibuja lo que este modelo describe.
 */
data class PdfTable(
  val headers: List<String>,
  val rows: List<List<String>>,
  /** Fila final en negrita (totales). null = sin fila de totales. */
  val footer: List<String>? = null,
)

data class PdfSection(
  val title: String,
  val table: PdfTable? = null,
  val lines: List<String> = emptyList(),
)

data class PdfDocumentModel(
  val title: String,
  val headerLines: List<String>,
  val sections: List<PdfSection>,
  val footerText: String = "Generado con Stock+",
  /** Ruta local del logo del negocio (file:// ya resuelta), o null. */
  val logoPath: String? = null,
)

object ReportPdfModel {

  /**
   * Resuelve la ruta local del logo a partir del logoUri guardado en el
   * negocio. Solo file:// sirve para el PDF: las content:// son permisos
   * temporales que ya no existen al generar el documento.
   */
  fun logoPathFromUri(logoUri: String?): String? {
    if (logoUri.isNullOrBlank()) return null
    val path = logoUri.removePrefix("file://")
    return if (path.startsWith("/")) path else null
  }

  fun buildReport(
    snapshot: BusinessReportSnapshot,
    businessName: String,
    periodLabel: String,
    generatedAtMillis: Long = System.currentTimeMillis(),
    logoPath: String? = null,
  ): PdfDocumentModel {
    val cur = snapshot.primaryCurrency
    val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
      .format(Date(generatedAtMillis))
    val money = { value: BigDecimal -> MoneyMath.format(value, cur) }

    val summaryRows = listOf(
      listOf("Ventas realizadas", snapshot.salesCount.toString()),
      listOf("Ventas netas", money(snapshot.netSalesBase)),
      listOf("Costo de ventas", money(snapshot.cogsBase)),
      listOf("Ganancia bruta (${MoneyMath.formatQuantity(snapshot.grossMarginPercent)}%)", money(snapshot.grossProfitBase)),
      listOf("Gastos operativos", money(snapshot.operatingExpensesBase)),
      listOf("Ganancia neta (${MoneyMath.formatQuantity(snapshot.netMarginPercent)}%)", money(snapshot.netProfitBase)),
      listOf("Compras del período", money(snapshot.totalPurchasesBase)),
      listOf("Ingresos extra", money(snapshot.extraIncomeBase)),
      listOf("Capital invertido", money(snapshot.investedCapitalBase)),
      listOf("Retiros del dueño", money(snapshot.ownerWithdrawalsBase)),
      listOf("Valor del inventario", money(snapshot.inventoryValueBase)),
      listOf("Caja actual", money(snapshot.currentCashDrawerBase)),
      listOf("Cuentas por cobrar", money(snapshot.customerReceivableBase)),
      listOf("Cuentas por pagar", money(snapshot.supplierPayableBase)),
    )

    val sections = mutableListOf(
      PdfSection(
        title = "Resumen del período",
        table = PdfTable(
          headers = listOf("Concepto", "Importe"),
          rows = summaryRows,
        ),
      ),
    )

    if (snapshot.productProfitability.isNotEmpty()) {
      sections += PdfSection(
        title = "Ventas por producto",
        table = PdfTable(
          headers = listOf("Producto", "Cantidad", "Ingresos", "Costo", "Ganancia", "Margen"),
          rows = snapshot.productProfitability.map { row ->
            listOf(
              row.productName,
              row.unitsSummary,
              money(row.revenueBase),
              money(row.costBase),
              money(row.grossProfitBase),
              "${MoneyMath.formatQuantity(row.marginPercent)}%",
            )
          },
        ),
      )
    }

    // Inventario completo: existencias, unidad, costo y valor por producto.
    sections += PdfSection(
      title = "Inventario completo",
      table = PdfTable(
        headers = listOf("Producto", "Existencias", "Unidad", "Costo", "Valor"),
        rows = snapshot.inventoryRows.map { row ->
          listOf(
            row.productName + if (row.isLowStock) " (stock bajo)" else "",
            row.stockDisplay,
            row.unitLabel,
            money(row.costPerSaleUnit),
            money(row.inventoryValueBase),
          )
        },
        footer = listOf("Total inventario", "", "", "", money(snapshot.inventoryValueBase)),
      ),
    )

    if (snapshot.expenseBreakdown.isNotEmpty()) {
      sections += PdfSection(
        title = "Gastos por categoría",
        table = PdfTable(
          headers = listOf("Categoría", "Cantidad", "Total"),
          rows = snapshot.expenseBreakdown.map { row ->
            listOf(row.categoryName, row.expenseCount.toString(), money(row.totalBase))
          },
          footer = listOf("Total gastos", snapshot.expensesCount.toString(), money(snapshot.operatingExpensesBase)),
        ),
      )
    }

    if (snapshot.paymentMethodTotals.isNotEmpty()) {
      sections += PdfSection(
        title = "Pagos por método",
        table = PdfTable(
          headers = listOf("Método", "Total"),
          rows = snapshot.paymentMethodTotals.entries.map { (method, total) ->
            listOf(paymentMethodLabel(method), money(total))
          },
        ),
      )
    }

    return PdfDocumentModel(
      title = "Reporte financiero — $businessName",
      headerLines = listOf(
        businessName,
        "Período: $periodLabel",
        "Generado: $dateStr",
      ),
      sections = sections,
      logoPath = logoPath,
    )
  }

  fun buildReceipt(
    business: BusinessEntity?,
    sale: SaleEntity,
    details: List<SaleDetailEntity>,
    payments: List<PaymentEntity>,
    customerName: String?,
    attendedByLabel: String? = null,
    gramsPerPound: BigDecimal = UnitConverter.GRAMS_PER_POUND,
    logoPath: String? = logoPathFromUri(business?.logoUri),
  ): PdfDocumentModel {
    val cur = business?.primaryCurrency ?: sale.currencyCode
    val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())
      .format(Date(sale.saleDate))
    val money = { value: BigDecimal -> MoneyMath.format(value, cur) }

    val headerLines = mutableListOf(business?.name ?: "Stock+")
    business?.phone?.takeIf { it.isNotBlank() }?.let { headerLines += "Tel: $it" }
    business?.address?.takeIf { it.isNotBlank() }?.let { headerLines += it }
    headerLines += "Comprobante: ${sale.receiptNumber}"
    headerLines += "Fecha: $dateStr"
    headerLines += "Cliente: ${customerName ?: "Cliente al contado"}"
    // (DINERO) Quién atendió la venta, desde el usuario guardado.
    attendedByLabel?.takeIf { it.isNotBlank() }?.let { headerLines += "Atendido por: $it" }
    if (sale.status == "ANNULLED") headerLines += "ESTADO: ANULADA"
    if (sale.status == "PARTIALLY_RETURNED") headerLines += "ESTADO: DEVOLUCIÓN PARCIAL"

    val rows = details.map { d ->
      val wholesaleMark = if (d.isWholesale) " (Mayorista)" else ""
      val qtyCell = "${MoneyMath.formatQuantity(d.enteredQuantity)} ${d.unitLabel}$wholesaleMark" +
        presentationEquivalenceNote(d, gramsPerPound)
      val returnedNote = if (d.returnedBaseQuantity > BigDecimal.ZERO) {
        "\n(Devuelto: ${MoneyMath.formatQuantity(d.returnedBaseQuantity)})"
      } else {
        ""
      }
      listOf(
        d.productNameSnapshot,
        qtyCell + returnedNote,
        money(d.unitSalePriceBase),
        money(d.lineTotalBase),
      )
    }

    val totalsRows = mutableListOf<List<String>>(
      listOf("Subtotal", money(sale.subtotalBase)),
    )
    if (sale.discountBase > BigDecimal.ZERO) {
      totalsRows += listOf("Descuento", "-${money(sale.discountBase)}")
    }
    totalsRows += listOf("TOTAL", money(sale.totalBase))
    totalsRows += listOf("Pagado", money(sale.paidBase))
    if (sale.pendingDebtBase > BigDecimal.ZERO) {
      totalsRows += listOf("Saldo pendiente", money(sale.pendingDebtBase))
    }

    val sections = mutableListOf(
      PdfSection(
        title = "Productos",
        table = PdfTable(
          headers = listOf("Producto", "Cantidad", "Precio", "Total"),
          rows = rows,
        ),
      ),
      PdfSection(
        title = "Totales",
        table = PdfTable(
          headers = listOf("Concepto", "Importe"),
          rows = totalsRows,
        ),
      ),
    )

    if (payments.isNotEmpty()) {
      sections += PdfSection(
        title = "Pagos",
        table = PdfTable(
          headers = listOf("Método", "Importe"),
          rows = payments.map { p ->
            val base = if (p.currencyCode != cur) {
              " (${money(p.convertedAmountBase)})"
            } else {
              ""
            }
            listOf(paymentMethodLabel(p.paymentMethod), "${MoneyMath.format(p.originalAmount, p.currencyCode)}$base")
          },
        ),
      )
    }

    return PdfDocumentModel(
      title = "Comprobante ${sale.receiptNumber}",
      headerLines = headerLines,
      sections = sections,
      logoPath = logoPath,
    )
  }

  /**
   * Nota de equivalencia de una línea de presentación, p. ej.
   * «(25 000 g = 55.12 lb)» para 1 saco. Las unidades base (lb, g, kg, u)
   * no llevan nota: su equivalencia ya es la propia unidad.
   * La equivalencia por unidad es [SaleDetailEntity.appliedEquivalence]:
   * gramos por unidad en presentaciones de peso, unidades por unidad en
   * presentaciones por unidad. Se distingue por magnitud: una presentación
   * de peso guarda cientos o miles de gramos; una por unidad, pocas
   * unidades (el umbral de 100 cubre el saco de 25 000 g y la caja de 12 u).
   */
  fun presentationEquivalenceNote(
    detail: SaleDetailEntity,
    gramsPerPound: BigDecimal,
  ): String {
    val baseUnits = setOf("lb", "g", "kg", "u")
    if (detail.unitLabel.lowercase(Locale.ROOT) in baseUnits) return ""
    val perUnit = detail.appliedEquivalence
    if (perUnit <= BigDecimal.ZERO) return ""
    return if (perUnit >= BigDecimal("100")) {
      "\n(${UnitConverter.formatWeightStock(perUnit, gramsPerPound)})"
    } else {
      "\n(${MoneyMath.formatQuantity(perUnit)} u)"
    }
  }

  private fun paymentMethodLabel(method: String): String = when (method) {
    "CASH" -> "Efectivo"
    "TRANSFER" -> "Transferencia"
    "USD" -> "USD"
    else -> method
  }
}

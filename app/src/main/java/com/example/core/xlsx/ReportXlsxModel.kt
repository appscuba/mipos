package com.example.core.xlsx

import com.example.data.repository.BusinessReportSnapshot

/**
 * Reporte en Excel a partir del mismo [BusinessReportSnapshot] que usa el
 * PDF ([com.example.core.pdf.ReportPdfModel]): no se duplica ninguna lógica
 * de cálculo, todos los valores ya vienen calculados en el snapshot.
 * Los importes van como números (no como texto) para que Excel pueda
 * sumarlos; las existencias van como texto («25000 g (55.12 lb)»).
 *
 * Hojas: Resumen (Estado de Resultados + Balance y Patrimonio + gastos +
 * formas de pago), Inventario (completo) y Productos (rentabilidad).
 */
object ReportXlsxModel {

  fun build(
    snapshot: BusinessReportSnapshot,
    businessName: String,
    periodLabel: String,
  ): XlsxWorkbook {
    val summaryRows = mutableListOf<List<XlsxCell>>(
      listOf(XlsxCell.text("Reporte financiero — $businessName", XlsxStyle.BOLD)),
      listOf(XlsxCell.text("Período: $periodLabel")),
      listOf(),
      listOf(XlsxCell.header("Estado de Resultados"), XlsxCell.header("Importe (${snapshot.primaryCurrency})")),
      listOf(XlsxCell.text("Ventas netas (${snapshot.salesCount})"), XlsxCell.money(snapshot.netSalesBase)),
      listOf(XlsxCell.text("Costo mercancía vendida (COGS)"), XlsxCell.money(snapshot.cogsBase)),
      listOf(XlsxCell.text("Ganancia bruta (${snapshot.grossMarginPercent}%)"), XlsxCell.money(snapshot.grossProfitBase, bold = true)),
      listOf(XlsxCell.text("Gastos operativos (${snapshot.expensesCount})"), XlsxCell.money(snapshot.operatingExpensesBase)),
      listOf(XlsxCell.text("Ganancia neta (${snapshot.netMarginPercent}%)"), XlsxCell.money(snapshot.netProfitBase, bold = true)),
      listOf(),
      listOf(XlsxCell.header("Balance y Patrimonio"), XlsxCell.header("Importe (${snapshot.primaryCurrency})")),
      listOf(XlsxCell.text("Valor inventario (al costo)"), XlsxCell.money(snapshot.inventoryValueBase)),
      listOf(XlsxCell.text("Efectivo en caja abierta"), XlsxCell.money(snapshot.currentCashDrawerBase)),
      listOf(XlsxCell.text("Compras del período (${snapshot.purchasesCount})"), XlsxCell.money(snapshot.totalPurchasesBase)),
      listOf(XlsxCell.text("Cuentas por cobrar (Clientes)"), XlsxCell.money(snapshot.customerReceivableBase)),
      listOf(XlsxCell.text("Cuentas por pagar (Proveedores)"), XlsxCell.money(snapshot.supplierPayableBase)),
      listOf(XlsxCell.text("Capital invertido"), XlsxCell.money(snapshot.investedCapitalBase)),
      listOf(XlsxCell.text("Retiros del dueño"), XlsxCell.money(snapshot.ownerWithdrawalsBase)),
    )
    if (snapshot.expenseBreakdown.isNotEmpty()) {
      summaryRows.add(emptyList())
      summaryRows += listOf(XlsxCell.header("Gastos por categoría"), XlsxCell.header("Total (${snapshot.primaryCurrency})"))
      for (expense in snapshot.expenseBreakdown) {
        summaryRows += listOf(
          XlsxCell.text("${expense.categoryName} (${expense.expenseCount})"),
          XlsxCell.money(expense.totalBase),
        )
      }
    }
    if (snapshot.paymentMethodTotals.isNotEmpty()) {
      summaryRows.add(emptyList())
      summaryRows += listOf(XlsxCell.header("Ingresos por forma de pago"), XlsxCell.header("Total (${snapshot.primaryCurrency})"))
      for ((method, total) in snapshot.paymentMethodTotals) {
        summaryRows += listOf(XlsxCell.text(method), XlsxCell.money(total))
      }
    }

    val inventoryRows = mutableListOf<List<XlsxCell>>(
      listOf(
        XlsxCell.header("Producto"),
        XlsxCell.header("Existencias"),
        XlsxCell.header("Unidad"),
        XlsxCell.header("Costo (${snapshot.primaryCurrency})"),
        XlsxCell.header("Valor (${snapshot.primaryCurrency})"),
      ),
    )
    for (row in snapshot.inventoryRows) {
      inventoryRows += listOf(
        XlsxCell.text(row.productName + if (row.isLowStock) " (stock bajo)" else ""),
        XlsxCell.text(row.stockDisplay),
        XlsxCell.text(row.unitLabel),
        XlsxCell.money(row.costPerSaleUnit),
        XlsxCell.money(row.inventoryValueBase),
      )
    }
    inventoryRows += listOf(
      XlsxCell.text("Total inventario", XlsxStyle.BOLD),
      XlsxCell.text(""),
      XlsxCell.text(""),
      XlsxCell.text(""),
      XlsxCell.money(snapshot.inventoryValueBase, bold = true),
    )

    val productRows = mutableListOf<List<XlsxCell>>(
      listOf(
        XlsxCell.header("Producto"),
        XlsxCell.header("Cantidad"),
        XlsxCell.header("Ingresos (${snapshot.primaryCurrency})"),
        XlsxCell.header("Costo (${snapshot.primaryCurrency})"),
        XlsxCell.header("Ganancia (${snapshot.primaryCurrency})"),
        XlsxCell.header("Margen %"),
      ),
    )
    for (row in snapshot.productProfitability) {
      productRows += listOf(
        XlsxCell.text(row.productName),
        XlsxCell.text(row.unitsSummary),
        XlsxCell.money(row.revenueBase),
        XlsxCell.money(row.costBase),
        XlsxCell.money(row.grossProfitBase),
        XlsxCell(number = row.marginPercent),
      )
    }

    return XlsxWorkbook(
      sheets = listOf(
        XlsxSheet("Resumen", summaryRows),
        XlsxSheet("Inventario", inventoryRows),
        XlsxSheet("Productos", productRows),
      ),
    )
  }
}

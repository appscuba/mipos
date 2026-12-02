package com.example.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.money.MoneyMath
import com.example.core.pdf.PdfRenderer
import com.example.core.pdf.PdfShare
import com.example.core.pdf.ReportPdfModel
import com.example.core.xlsx.ReportXlsxModel
import com.example.core.xlsx.XlsxShare
import com.example.core.xlsx.XlsxWriter
import com.example.data.repository.ProductProfitabilityRow
import com.example.data.repository.ReportPeriodPreset
import com.example.ui.components.MoneyText
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium
import com.example.ui.components.SelectedGreenChipColors
import java.math.BigDecimal

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(
  viewModel: ReportsViewModel,
  modifier: Modifier = Modifier,
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val report = state.report
  var showExportDialog by remember { mutableStateOf(false) }

  // (1.3.15) Flujo del PDF, compartido por el botón directo y por el
  // diálogo de formato: mismo archivo, mismo intent de compartir.
  fun sharePdfReport() {
    val snapshot = state.report ?: return
    val label = if (state.customRangeMillis != null) "Rango personalizado" else state.selectedPreset.label
    val model = ReportPdfModel.buildReport(
      snapshot = snapshot,
      businessName = state.businessName,
      periodLabel = label,
      logoPath = ReportPdfModel.logoPathFromUri(state.business?.logoUri),
    )
    val file = PdfRenderer.render(
      context = context,
      model = model,
      fileName = PdfShare.reportFileName(label),
    )
    context.startActivity(PdfShare.shareIntent(context, file, "Compartir reporte PDF"))
  }

  fun shareExcelReport() {
    val snapshot = state.report ?: return
    val label = if (state.customRangeMillis != null) "Rango personalizado" else state.selectedPreset.label
    val workbook = ReportXlsxModel.build(
      snapshot = snapshot,
      businessName = state.businessName,
      periodLabel = label,
    )
    val file = XlsxShare.writeFile(
      context = context,
      bytes = XlsxWriter.write(workbook),
      fileName = XlsxShare.reportFileName(label),
    )
    context.startActivity(XlsxShare.shareIntent(context, file, "Compartir reporte Excel"))
  }

  if (showExportDialog) {
    ExportFormatDialog(
      onExcel = {
        showExportDialog = false
        shareExcelReport()
      },
      onPdf = {
        showExportDialog = false
        sharePdfReport()
      },
      onDismiss = { showExportDialog = false },
    )
  }

  Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), modifier = modifier.fillMaxSize()) { innerPadding ->
    Box(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      LazyColumn(
        modifier = Modifier
          .widthIn(max = 920.dp)
          .fillMaxSize()
          .testTag("reports_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        item {
          // (1.3.15) En un teléfono estrecho (360 dp) el título y los dos
          // botones no caben en una sola fila: el último botón se salía de
          // la pantalla y se leía «Exp» / «orta». El título va en su línea
          // (con ellipsis por seguridad) y los botones en su propia fila,
          // cada uno con la mitad del ancho, con su texto completo.
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
              "Período de Análisis",
              style = MaterialTheme.typography.titleMedium,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            if (report != null) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                // (1.3.15) Reporte en PDF con encabezado, tablas y pie.
                OutlinedButton(
                  onClick = { sharePdfReport() },
                  modifier = Modifier.weight(1f).height(48.dp).testTag("reports_pdf_button"),
                ) {
                  Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("PDF", maxLines = 1)
                }
                OutlinedButton(
                  onClick = { showExportDialog = true },
                  modifier = Modifier.weight(1f).height(48.dp).testTag("reports_share_button"),
                ) {
                  Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(6.dp))
                  Text("Exportar", maxLines = 1)
                }
              }
            }
          }
          Spacer(Modifier.height(6.dp))
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReportPeriodPreset.entries.forEach { preset ->
              FilterChip(
                colors = SelectedGreenChipColors(),
                selected = state.selectedPreset == preset && state.customRangeMillis == null,
                onClick = { viewModel.selectPreset(preset) },
                label = { Text(preset.label) },
                modifier = Modifier.testTag("report_preset_${preset.name.lowercase()}"),
              )
            }
          }
        }

        if (report != null) {
          val cur = report.primaryCurrency

          item {
            Card(
              shape = MaterialTheme.shapes.large,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
              Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Text("Estado de Resultados", style = MaterialTheme.typography.titleMedium)
                ReportLine("Ventas netas (${report.salesCount})", MoneyMath.format(report.netSalesBase, cur), tag = "report_net_sales")
                ReportLine("- Costo mercancía vendida (COGS)", MoneyMath.format(report.cogsBase, cur), tag = "report_cogs")
                HorizontalDivider()
                ReportLine(
                  label = "Ganancia bruta (${report.grossMarginPercent}%)",
                  value = MoneyMath.format(report.grossProfitBase, cur),
                  highlightColor = MaterialTheme.colorScheme.primary,
                  tag = "report_gross_profit",
                )
                ReportLine("- Gastos operativos (${report.expensesCount})", MoneyMath.format(report.operatingExpensesBase, cur), tag = "report_expenses")
                HorizontalDivider()
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    "Ganancia neta (${report.netMarginPercent}%)",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f, fill = false),
                  )
                  MoneyText(
                    text = MoneyMath.format(report.netProfitBase, cur),
                    style = MonoMetricLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (report.netProfitBase >= BigDecimal.ZERO) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.End,
                    testTag = "report_net_profit",
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          if (report.expenseBreakdown.isNotEmpty()) {
            item {
              Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.testTag("report_expense_breakdown"),
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text("Gastos por categoría", style = MaterialTheme.typography.titleMedium)
                  report.expenseBreakdown.forEach { expense ->
                    ReportLine("${expense.categoryName} (${expense.expenseCount})", MoneyMath.format(expense.totalBase, cur))
                  }
                }
              }
            }
          }

          item {
            Card(
              shape = MaterialTheme.shapes.medium,
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
              Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Text("Balance y Patrimonio Actual", style = MaterialTheme.typography.titleMedium)
                ReportLine("Valor inventario (al costo)", MoneyMath.format(report.inventoryValueBase, cur), tag = "report_inventory_value")
                ReportLine("Efectivo en caja abierta", MoneyMath.format(report.currentCashDrawerBase, cur))
                ReportLine("Compras del período (${report.purchasesCount})", MoneyMath.format(report.totalPurchasesBase, cur))
                ReportLine("Cuentas por cobrar (Clientes)", MoneyMath.format(report.customerReceivableBase, cur))
                ReportLine("Cuentas por pagar (Proveedores)", MoneyMath.format(report.supplierPayableBase, cur))
                ReportLine("Capital invertido / Retiros", "${MoneyMath.format(report.investedCapitalBase, cur)} / ${MoneyMath.format(report.ownerWithdrawalsBase, cur)}")
              }
            }
          }

          if (report.paymentMethodTotals.isNotEmpty()) {
            item {
              Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              ) {
                Column(
                  modifier = Modifier.padding(16.dp),
                  verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Text("Ingresos por Forma de Pago", style = MaterialTheme.typography.titleMedium)
                  report.paymentMethodTotals.forEach { (method, total) ->
                    ReportLine(method, MoneyMath.format(total, cur))
                  }
                }
              }
            }
          }

          item {
            Text(
              "Rentabilidad por Producto (${report.productProfitability.size})",
              style = MaterialTheme.typography.titleMedium,
            )
          }

          if (report.productProfitability.isEmpty()) {
            item {
              Card(
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
              ) {
                Text(
                  text = "Sin ventas registradas en este período.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.padding(16.dp),
                )
              }
            }
          } else {
            items(report.productProfitability, key = { it.productId }) { row ->
              ProductProfitCard(row = row, currency = cur)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReportLine(
  label: String,
  value: String,
  highlightColor: androidx.compose.ui.graphics.Color? = null,
  tag: String? = null,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      label,
      style = MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(1f, fill = false),
    )
    MoneyText(
      text = value,
      style = MonoMetricMedium,
      fontWeight = FontWeight.SemiBold,
      color = highlightColor ?: MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.End,
      testTag = tag,
      modifier = Modifier.weight(1f),
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProductProfitCard(
  row: ProductProfitabilityRow,
  currency: String,
) {
  Card(
    shape = MaterialTheme.shapes.medium,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    modifier = Modifier.testTag("report_product_${row.productId}"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
          row.productName,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f, fill = false),
        )
        Text(
          text = "Margen: ${row.marginPercent}%",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
        )
      }
      Text(
        text = "Volumen vendido: ${row.unitsSummary}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      // (1.3.15) En un teléfono estrecho los tres importes no caben en una
      // fila: con FlowRow pasan a la siguiente línea en vez de recortarse.
      FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp),
      ) {
        Text("Ing: ${MoneyMath.format(row.revenueBase, currency)}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Text("Costo: ${MoneyMath.format(row.costBase, currency)}", style = MaterialTheme.typography.bodySmall, maxLines = 1)
        Text(
          text = "+${MoneyMath.format(row.grossProfitBase, currency)}",
          style = MonoMetricMedium,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.tertiary,
          maxLines = 1,
        )
      }
    }
  }
}

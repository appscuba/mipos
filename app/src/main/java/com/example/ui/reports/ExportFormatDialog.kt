package com.example.ui.reports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/**
 * Diálogo de elección de formato al exportar el reporte (1.3.15).
 * Excel = archivo .xlsx real con Resumen, Inventario y Productos.
 * PDF = el reporte PDF actual.
 */
@Composable
fun ExportFormatDialog(
  onExcel: () -> Unit,
  onPdf: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Exportar reporte") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Elige el formato del archivo:")
        OutlinedButton(
          onClick = onExcel,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_format_excel"),
        ) {
          Icon(Icons.Filled.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("Excel (.xlsx)")
        }
        OutlinedButton(
          onClick = onPdf,
          modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_format_pdf"),
        ) {
          Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("PDF")
        }
      }
    },
    confirmButton = {},
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("export_format_cancel"),
      ) {
        Text("Cancelar")
      }
    },
    modifier = Modifier.testTag("export_format_dialog"),
  )
}

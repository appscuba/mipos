package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.MonoMetricLarge
import com.example.ui.theme.MonoMetricMedium

/**
 * Fila etiqueta + monto (1.3.18): el monto nunca se parte ni se monta
 * sobre la etiqueta. La etiqueta se encoge primero (una línea, elipsis)
 * y el monto usa [MoneyText], que lo encoge hasta 11sp para caber en
 * una sola línea con cifras tabulares.
 *
 * Patrón ya usado en Reportes (ReportLine): la etiqueta conserva su
 * ancho y el monto toma el resto, encogiéndose sin partirse.
 *
 * La etiqueta va sin peso (una línea, elipsis) para que no se recorte:
 * se mide primero y el monto se encoge con MoneyText en el espacio
 * que queda. Si la etiqueta es muy larga, el monto baja hasta 11sp
 * antes de recortarse; en la práctica las etiquetas de la app son
 * cortas y los montos caben sin encogerse.
 */
@Composable
fun MoneyRow(
  label: String,
  amount: String,
  modifier: Modifier = Modifier,
  labelStyle: TextStyle = MaterialTheme.typography.bodyMedium,
  labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
  amountStyle: TextStyle = MonoMetricMedium,
  amountColor: Color = Color.Unspecified,
  amountFontWeight: FontWeight? = null,
  testTag: String? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = label,
      style = labelStyle,
      color = labelColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    MoneyText(
      text = amount,
      style = amountStyle,
      color = amountColor,
      fontWeight = amountFontWeight,
      textAlign = TextAlign.End,
      testTag = testTag,
      modifier = Modifier.weight(1f),
    )
  }
}

/**
 * Fila de total destacado (1.3.18): la etiqueta va en su propia línea y
 * el monto en otra línea alineado a la derecha, sin partirse nunca.
 * Para totales grandes como «Efectivo esperado en caja», donde etiqueta
 * y monto juntos en una fila no caben en pantallas estrechas.
 */
@Composable
fun MoneyTotalRow(
  label: String,
  amount: String,
  modifier: Modifier = Modifier,
  labelStyle: TextStyle = MaterialTheme.typography.titleMedium,
  labelColor: Color = Color.Unspecified,
  amountStyle: TextStyle = MonoMetricLarge,
  amountColor: Color = MaterialTheme.colorScheme.primary,
  amountFontWeight: FontWeight? = FontWeight.Bold,
  testTag: String? = null,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Text(
      text = label,
      style = labelStyle,
      color = labelColor,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.fillMaxWidth(),
    )
    MoneyText(
      text = amount,
      style = amountStyle,
      color = amountColor,
      fontWeight = amountFontWeight,
      textAlign = TextAlign.End,
      testTag = testTag,
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

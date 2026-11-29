package com.example.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoMetricMedium

/**
 * Texto de importes con cifras tabulares (JetBrains Mono + `tnum`).
 *
 * Los negocios manejan volúmenes grandes de dinero, así que un importe largo
 * como "12,345,678.90 CUP" nunca debe montarse sobre el texto vecino ni
 * cortarse: este componente reduce el tamaño de fuente hasta que el texto
 * completo quepa en el ancho disponible (mínimo [minFontSize]) y solo usa
 * elipsis si ni siquiera al tamaño mínimo cabe. Siempre es una sola línea.
 *
 * La fuente monoespaciada hace que todos los dígitos midan lo mismo, por lo
 * que el ancho necesario es predecible: nº de caracteres × 0,6 × tamaño.
 *
 * Accesibilidad y tests: el `testTag` que el llamador ponga en [modifier]
 * debe seguir exponiendo el texto del importe, así que los descendientes se
 * fusionan en la semántica de este componente (`mergeDescendants = true`):
 * sin esa fusión, el nodo con el testTag es el `BoxWithConstraints` y no
 * expone el texto del `Text` interno (por ejemplo, un test que hace
 * `assertTextEquals("300.00 CUP")` sobre el nodo fallaría).
 */
@Composable
fun MoneyText(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MonoMetricMedium,
  color: Color = Color.Unspecified,
  fontWeight: FontWeight? = null,
  textAlign: TextAlign? = null,
  minFontSize: TextUnit = 11.sp,
) {
  BoxWithConstraints(modifier = modifier.semantics(mergeDescendants = true) {}) {
    val fittedSize = remember(text, maxWidth, style) {
      val base = style.fontSize
      if (base == TextUnit.Unspecified) {
        base
      } else {
        val approxCharWidth = base.value * 0.6f
        val neededWidth = text.length * approxCharWidth
        val availableWidth = maxWidth.value
        val fitted = if (availableWidth > 0 && neededWidth > availableWidth) {
          base.value * availableWidth / neededWidth
        } else {
          base.value
        }
        maxOf(fitted, minFontSize.value).sp
      }
    }
    Text(
      text = text,
      style = style.copy(fontSize = fittedSize),
      color = color,
      fontWeight = fontWeight,
      textAlign = textAlign,
      maxLines = 1,
      softWrap = false,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

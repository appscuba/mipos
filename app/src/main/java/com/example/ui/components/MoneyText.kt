package com.example.ui.components

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoMetricMedium

/**
 * Texto de dinero con cifras tabulares (JetBrains Mono) que se encoge
 * automáticamente hasta [minFontSize] (suelo legible de 12sp) para caber
 * en una sola línea; solo como último recurso recorta con elipsis, por
 * lo que el llamador debe darle todo el ancho o apilar la fila para que
 * ninguna cifra quede oculta. Las cifras nunca se montan
 * sobre el texto vecino: si el contenedor es demasiado estrecho, el
 * llamador debe apilar los bloques en dos filas en vez de ponerlos
 * lado a lado.
 */
@Composable
fun MoneyText(
  text: String,
  modifier: Modifier = Modifier,
  style: TextStyle = MonoMetricMedium,
  minFontSize: TextUnit = 12.sp,
  color: Color = Color.Unspecified,
  fontWeight: FontWeight? = null,
  textAlign: TextAlign? = null,
  testTag: String? = null,
) {
  BoxWithConstraints(modifier = modifier) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val maxWidthPx = with(density) { maxWidth.toPx() }
    val baseSp = if (style.fontSize != TextUnit.Unspecified) style.fontSize.value else 15f
    val minSp = minFontSize.value
    val fontSize = remember(text, maxWidthPx, style) {
      var sizeSp = baseSp
      while (sizeSp > minSp) {
        val measured = measurer.measure(
          text = AnnotatedString(text),
          style = style.copy(fontSize = sizeSp.sp),
        )
        if (measured.size.width <= maxWidthPx) break
        sizeSp -= 1f
      }
      sizeSp.sp
    }
    Text(
      text = text,
      style = style.copy(fontSize = fontSize),
      color = color,
      fontWeight = fontWeight,
      textAlign = textAlign,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier
        .fillMaxWidth()
        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
  }
}

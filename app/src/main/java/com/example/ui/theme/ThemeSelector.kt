package com.example.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private fun themeModeLabel(mode: ThemeMode): String = when (mode) {
  ThemeMode.DARK -> "Oscuro"
  ThemeMode.LIGHT -> "Claro"
  ThemeMode.SYSTEM -> "Sistema"
}

private fun themeModeIcon(mode: ThemeMode): ImageVector = when (mode) {
  ThemeMode.DARK -> Icons.Filled.DarkMode
  ThemeMode.LIGHT -> Icons.Filled.LightMode
  ThemeMode.SYSTEM -> Icons.Filled.Settings
}

/**
 * Selector de tema como control segmentado: una sola fila con todos los
 * segmentos del mismo ancho y alto, mismo radio de borde y mismo estilo de
 * texto. El segmento seleccionado usa el verde oscuro de la app con texto
 * blanco (buen contraste en tema oscuro y claro); los no seleccionados no
 * tienen fondo, solo borde fino y texto gris. Al ser una fila con pesos
 * iguales, no se corta ni se descuadra en pantallas pequeñas o de baja
 * resolución.
 */
@Composable
fun ThemeSegmentedControl(
  options: List<ThemeMode>,
  selected: ThemeMode,
  onSelect: (ThemeMode) -> Unit,
  modifier: Modifier = Modifier,
  testTagPrefix: String = "",
) {
  Row(
    modifier = modifier
      .fillMaxWidth()
      .height(48.dp)
      .clip(RoundedCornerShape(12.dp))
      .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)),
  ) {
    options.forEach { mode ->
      val isSelected = mode == selected
      Box(
        modifier = Modifier
          .weight(1f)
          .fillMaxHeight()
          .background(if (isSelected) DeepGreenSelected else Color.Transparent)
          .clickable { onSelect(mode) }
          .then(if (testTagPrefix.isNotEmpty()) Modifier.testTag("$testTagPrefix${mode.name.lowercase()}") else Modifier),
        contentAlignment = Alignment.Center,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Icon(
            imageVector = themeModeIcon(mode),
            contentDescription = null,
            tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
          )
          Text(
            text = themeModeLabel(mode),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

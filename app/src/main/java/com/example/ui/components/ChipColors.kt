package com.example.ui.components

import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableChipColors
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Colores del chip seleccionado en Stock+: VERDE SÓLIDO con texto BLANCO,
 * tanto en tema oscuro como en claro (usa el verde `tertiary` del tema
 * activo: #22C55E en oscuro, #15803D en claro).
 *
 * El marrón anterior venía de los colores por defecto de FilterChip, que
 * usan `secondaryContainer` del tema (en oscuro es AmberContainerDark,
 * 0xFF3A280E). No se toca el token del tema porque `secondaryContainer`
 * también lo usan insignias y tarjetas; el verde se aplica solo a los
 * chips seleccionables.
 */
@Composable
fun SelectedGreenChipColors(): SelectableChipColors =
  FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.tertiary,
    selectedLabelColor = Color.White,
    selectedLeadingIconColor = Color.White,
    selectedTrailingIconColor = Color.White,
  )

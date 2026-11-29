package com.example.ui.components

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Padding inferior de las listas en pantallas con botón «+» flotante:
 * FAB 56 dp + margen del Scaffold 16 dp + respiro 24 dp. Con menos,
 * el último elemento quedaba tapado por el botón flotante.
 */
val ScreenListBottomWithFab = 96.dp

/**
 * Padding inferior de las listas sin FAB: respiro para que la última
 * tarjeta se vea completa por encima de la barra de navegación.
 */
val ScreenListBottomPlain = 24.dp

/**
 * Padding final de las filas horizontales de filtros (chips): sin él,
 * el último chip quedaba cortado por el borde derecho al desplazar.
 */
val FilterRowEndPadding = 16.dp

/**
 * Scaffold de pantalla dentro del shell principal ([MainAppShell]).
 *
 * Causa raíz del corte por el borde inferior: cada pantalla usaba su
 * propio `Scaffold` con los insets de sistema por defecto, que el
 * shell ya había reservado (barra superior, barra de navegación
 * inferior y barra del sistema). Ese doble conteo encogía el área de
 * las listas (la «banda oscura» inferior) y dejaba el botón flotante
 * y la última tarjeta en posiciones incoherentes. Aquí los insets son
 * cero: el área que recibe la pantalla ya termina por encima de la
 * barra de navegación, así que el contenido y el FAB quedan donde
 * deben sin sumar insets dos veces.
 *
 * No usar fuera del shell: pantallas a pantalla completa como el
 * Setup inicial siguen con su propio Scaffold e insets.
 */
@Composable
fun StockScreenScaffold(
  modifier: Modifier = Modifier,
  snackbarHost: @Composable () -> Unit = {},
  floatingActionButton: @Composable () -> Unit = {},
  content: @Composable (PaddingValues) -> Unit,
) {
  Scaffold(
    modifier = modifier,
    contentWindowInsets = WindowInsets(0, 0, 0, 0),
    snackbarHost = snackbarHost,
    floatingActionButton = floatingActionButton,
    content = content,
  )
}

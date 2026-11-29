package com.example.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Duración del fundido de colores al cambiar de tema (claro ↔ oscuro). */
private const val THEME_CROSSFADE_MS = 400

enum class ThemeMode {
  DARK,
  LIGHT,
  SYSTEM,
}

private val DarkColorScheme = darkColorScheme(
  primary = AmberAccent,
  onPrimary = MidnightBackground,
  primaryContainer = DeepBlueContainer,
  onPrimaryContainer = IceWhiteText,
  secondary = SkyInfo,
  onSecondary = MidnightBackground,
  secondaryContainer = AmberContainerDark,
  onSecondaryContainer = AmberAccentSoft,
  tertiary = EmeraldSuccess,
  onTertiary = MidnightBackground,
  tertiaryContainer = EmeraldContainerDark,
  onTertiaryContainer = IceWhiteText,
  background = MidnightBackground,
  onBackground = IceWhiteText,
  surface = SlateSurface,
  onSurface = IceWhiteText,
  surfaceVariant = SlateSurfaceElevated,
  onSurfaceVariant = MutedBlueGrey,
  surfaceContainerLowest = MidnightBackground,
  surfaceContainerLow = SlateSurface,
  surfaceContainer = SlateSurface,
  surfaceContainerHigh = SlateSurface,
  surfaceContainerHighest = SlateSurfaceElevated,
  outline = SubtleBorderDark,
  outlineVariant = DeepBlueContainer,
  error = CoralDanger,
  onError = Color.White,
  errorContainer = CoralContainerDark,
  onErrorContainer = IceWhiteText,
)

private val LightColorScheme = lightColorScheme(
  primary = DeepNavyPrimaryLight,
  onPrimary = Color.White,
  primaryContainer = SoftBlueSurfaceVariant,
  onPrimaryContainer = InkNavyText,
  secondary = AmberAccentLight,
  onSecondary = Color.White,
  secondaryContainer = Color(0xFFFFF3DC),
  onSecondaryContainer = InkNavyText,
  tertiary = Color(0xFF15803D),
  onTertiary = Color.White,
  tertiaryContainer = Color(0xFFDCFCE7),
  onTertiaryContainer = Color(0xFF052E16),
  background = CrispLightBackground,
  onBackground = InkNavyText,
  surface = PureWhiteSurface,
  onSurface = InkNavyText,
  surfaceVariant = SoftBlueSurfaceVariant,
  onSurfaceVariant = MutedSlateText,
  surfaceContainerLowest = PureWhiteSurface,
  surfaceContainerLow = CrispLightBackground,
  surfaceContainer = PureWhiteSurface,
  surfaceContainerHigh = SoftBlueSurfaceVariant,
  surfaceContainerHighest = Color(0xFFDCE4F2),
  outline = SubtleBorderLight,
  outlineVariant = SoftBlueSurfaceVariant,
  error = Color(0xFFDC2626),
  onError = Color.White,
  errorContainer = Color(0xFFFEE2E2),
  onErrorContainer = Color(0xFF450A0A),
)

val AppShapes = Shapes(
  extraSmall = RoundedCornerShape(8.dp),
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(20.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun GestorComercialTheme(
  themeMode: ThemeMode = ThemeMode.DARK,
  content: @Composable () -> Unit,
) {
  val useDark = when (themeMode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
  }

  // Fundido animado de colores al cambiar de tema: cada color del
  // esquema interpola hacia su valor nuevo durante 400 ms, en vez de
  // un cambio instantáneo. La navegación no se toca (el NavHost y su
  // estado quedan intactos), así que cambiar de tema en mitad de la
  // navegación no reinicia el módulo ni muestra pantallas en negro:
  // el fondo raíz es una Surface con el color animado.
  val targetScheme = if (useDark) DarkColorScheme else LightColorScheme
  val colorScheme = animatedColorScheme(targetScheme)

  MaterialTheme(
    colorScheme = colorScheme,
    typography = Typography,
    shapes = AppShapes,
    content = content,
  )
}

/** Un color del esquema, animado hacia su valor objetivo. */
@Composable
private fun animatedColor(targetValue: Color): Color {
  val animated by animateColorAsState(
    targetValue = targetValue,
    animationSpec = tween(durationMillis = THEME_CROSSFADE_MS, easing = FastOutSlowInEasing),
    label = "themeColor",
  )
  return animated
}

/**
 * El esquema de color objetivo con cada color animado: al cambiar de
 * tema, toda la paleta hace crossfade junta. En la primera composición
 * no hay animación (empieza en el valor objetivo).
 */
@Composable
private fun animatedColorScheme(target: ColorScheme): ColorScheme {
  return target.copy(
    primary = animatedColor(target.primary),
    onPrimary = animatedColor(target.onPrimary),
    primaryContainer = animatedColor(target.primaryContainer),
    onPrimaryContainer = animatedColor(target.onPrimaryContainer),
    inversePrimary = animatedColor(target.inversePrimary),
    secondary = animatedColor(target.secondary),
    onSecondary = animatedColor(target.onSecondary),
    secondaryContainer = animatedColor(target.secondaryContainer),
    onSecondaryContainer = animatedColor(target.onSecondaryContainer),
    tertiary = animatedColor(target.tertiary),
    onTertiary = animatedColor(target.onTertiary),
    tertiaryContainer = animatedColor(target.tertiaryContainer),
    onTertiaryContainer = animatedColor(target.onTertiaryContainer),
    background = animatedColor(target.background),
    onBackground = animatedColor(target.onBackground),
    surface = animatedColor(target.surface),
    onSurface = animatedColor(target.onSurface),
    surfaceVariant = animatedColor(target.surfaceVariant),
    onSurfaceVariant = animatedColor(target.onSurfaceVariant),
    surfaceTint = animatedColor(target.surfaceTint),
    inverseSurface = animatedColor(target.inverseSurface),
    inverseOnSurface = animatedColor(target.inverseOnSurface),
    error = animatedColor(target.error),
    onError = animatedColor(target.onError),
    errorContainer = animatedColor(target.errorContainer),
    onErrorContainer = animatedColor(target.onErrorContainer),
    outline = animatedColor(target.outline),
    outlineVariant = animatedColor(target.outlineVariant),
    scrim = animatedColor(target.scrim),
    surfaceBright = animatedColor(target.surfaceBright),
    surfaceContainer = animatedColor(target.surfaceContainer),
    surfaceContainerHigh = animatedColor(target.surfaceContainerHigh),
    surfaceContainerHighest = animatedColor(target.surfaceContainerHighest),
    surfaceContainerLow = animatedColor(target.surfaceContainerLow),
    surfaceContainerLowest = animatedColor(target.surfaceContainerLowest),
    surfaceDim = animatedColor(target.surfaceDim),
  )
}

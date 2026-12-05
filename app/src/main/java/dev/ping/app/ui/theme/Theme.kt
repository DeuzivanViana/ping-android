package dev.ping.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** A strictly monochrome palette, every tone derived from black. */
object Mono {
    val Black = Color(0xFF000000)
    val Ink = Color(0xFF070707)      // app background layers
    val Coal = Color(0xFF0E0E0E)     // cards
    val Graphite = Color(0xFF161616) // raised elements
    val Smoke = Color(0xFF1F1F1F)    // borders, dividers
    val Ash = Color(0xFF2E2E2E)      // tracks, inactive
    val Steel = Color(0xFF5C5C5C)    // tertiary text
    val Fog = Color(0xFF8E8E8E)      // secondary text
    val Mist = Color(0xFFC4C4C4)     // secondary series
    val Snow = Color(0xFFF2F2F2)     // primary text
    val White = Color(0xFFFFFFFF)    // accents
}

private val colors = darkColorScheme(
    primary = Mono.White,
    onPrimary = Mono.Black,
    primaryContainer = Mono.Graphite,
    onPrimaryContainer = Mono.Snow,
    secondary = Mono.Mist,
    onSecondary = Mono.Black,
    secondaryContainer = Mono.Graphite,
    onSecondaryContainer = Mono.Snow,
    tertiary = Mono.Fog,
    onTertiary = Mono.Black,
    background = Mono.Black,
    onBackground = Mono.Snow,
    surface = Mono.Black,
    onSurface = Mono.Snow,
    surfaceVariant = Mono.Graphite,
    onSurfaceVariant = Mono.Fog,
    surfaceContainerLowest = Mono.Black,
    surfaceContainerLow = Mono.Ink,
    surfaceContainer = Mono.Coal,
    surfaceContainerHigh = Mono.Graphite,
    surfaceContainerHighest = Mono.Smoke,
    surfaceBright = Mono.Ash,
    surfaceDim = Mono.Black,
    inverseSurface = Mono.Snow,
    inverseOnSurface = Mono.Black,
    outline = Mono.Ash,
    outlineVariant = Mono.Smoke,
    error = Mono.White,
    onError = Mono.Black,
    errorContainer = Mono.Graphite,
    onErrorContainer = Mono.Snow,
    scrim = Mono.Black,
)

val MonoFont = FontFamily.Monospace

private val base = Typography()
private val typography = Typography(
    displayLarge = base.displayLarge.copy(fontWeight = FontWeight.Light, letterSpacing = (-1.5).sp),
    displayMedium = base.displayMedium.copy(fontWeight = FontWeight.Light, letterSpacing = (-1).sp),
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelSmall = base.labelSmall.copy(letterSpacing = 1.2.sp, fontWeight = FontWeight.Medium),
)

val NumberStyle = TextStyle(fontFamily = MonoFont, fontWeight = FontWeight.Medium)

@Composable
fun PingTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, content = content)
}

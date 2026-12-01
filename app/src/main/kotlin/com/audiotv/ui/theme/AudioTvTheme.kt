package com.audiotv.ui.theme

import androidx.compose.material3.MaterialTheme as ComposeMaterial3Theme
import androidx.compose.material3.darkColorScheme as composeDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Typography
import androidx.tv.material3.darkColorScheme
import kotlin.math.max
import kotlin.math.min

/**
 * WCAG 2.1 AA/AAA compliant dark palette designed for 10-foot 4K TV viewing.
 * - Normal text contrast >= 7:1 on Background (#0B0E17) and Surface (#141926)
 * - Muted/supporting text >= 6:1
 * - Non-text UI borders & focus rings >= 3.5:1
 */
object AudioTvColors {
    val Background = Color(0xFF0B0E17)
    val Surface = Color(0xFF141926)
    val SurfaceElevated = Color(0xFF1F273B)
    val InputContainer = Color(0xFF192031)
    val Primary = Color(0xFF8AB4FF)          // ~8.6:1 on Background, ~7.6:1 on Surface
    val OnPrimary = Color(0xFF06122B)        // ~8.2:1 on Primary
    val Secondary = Color(0xFFB4CCFF)        // ~11.8:1 on Background
    val TextPrimary = Color(0xFFF8FAFC)      // ~18.0:1 on Background
    val TextSecondary = Color(0xFFCBD5E1)    // ~12.4:1 on Background
    val TextMuted = Color(0xFF94A3B8)        // ~7.0:1 on Background, ~6.2:1 on Surface
    val GlassBorder = Color(0xFF64748B)      // ~3.7:1 on Surface (WCAG 2.1 Non-Text AA)
    val FocusBorder = Color(0xFFFFFFFF)      // ~16+:1 high-visibility TV D-pad focus ring
    val Error = Color(0xFFFF8A95)            // ~7.3:1 on Background
    val Success = Color(0xFF6EE7B7)          // ~12.5:1 on Background
    val DisabledContainer = Color(0xFF232B3E)
    val DisabledContent = Color(0xFF94A3B8)  // ~5.2:1 on DisabledContainer
}

/**
 * Guarantees a dynamic album-extracted accent color achieves at least [minContrast]
 * against dark TV surfaces by lightening its HSL lightness if necessary.
 */
fun ensureAccessibleOnDark(colorInt: Int, minContrast: Double = 5.0): Color {
    val bgArgb = AudioTvColors.Surface.toArgb()
    if (ColorUtils.calculateContrast(colorInt, bgArgb) >= minContrast) {
        return Color(colorInt)
    }
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(colorInt, hsl)
    var lightness = max(hsl[2], 0.55f)
    var candidate = colorInt
    while (lightness <= 0.92f) {
        hsl[2] = lightness
        candidate = ColorUtils.HSLToColor(hsl)
        if (ColorUtils.calculateContrast(candidate, bgArgb) >= minContrast) {
            return Color(candidate)
        }
        lightness += 0.05f
    }
    return AudioTvColors.Primary
}

/**
 * Picks high-contrast foreground text/icon color (near-black or near-white) for any button background.
 */
fun contrastingOnColor(background: Color): Color {
    val lum = background.luminance()
    val whiteContrast = (1.05) / (lum + 0.05)
    val darkContrast = (lum + 0.05) / (0.015 + 0.05)
    return if (darkContrast >= whiteContrast) AudioTvColors.OnPrimary else AudioTvColors.TextPrimary
}

fun contrastRatio(fg: Color, bg: Color): Double {
    val l1 = max(fg.luminance().toDouble(), bg.luminance().toDouble())
    val l2 = min(fg.luminance().toDouble(), bg.luminance().toDouble())
    return (l1 + 0.05) / (l2 + 0.05)
}

private val TvDarkColorScheme = darkColorScheme(
    primary = AudioTvColors.Primary,
    onPrimary = AudioTvColors.OnPrimary,
    secondary = AudioTvColors.Secondary,
    onSecondary = AudioTvColors.OnPrimary,
    background = AudioTvColors.Background,
    onBackground = AudioTvColors.TextPrimary,
    surface = AudioTvColors.Surface,
    onSurface = AudioTvColors.TextPrimary,
    surfaceVariant = AudioTvColors.SurfaceElevated,
    onSurfaceVariant = AudioTvColors.TextSecondary,
    error = AudioTvColors.Error,
    onError = AudioTvColors.OnPrimary,
)

private val ComposeM3DarkColorScheme = composeDarkColorScheme(
    primary = AudioTvColors.Primary,
    onPrimary = AudioTvColors.OnPrimary,
    secondary = AudioTvColors.Secondary,
    onSecondary = AudioTvColors.OnPrimary,
    background = AudioTvColors.Background,
    onBackground = AudioTvColors.TextPrimary,
    surface = AudioTvColors.Surface,
    onSurface = AudioTvColors.TextPrimary,
    surfaceVariant = AudioTvColors.SurfaceElevated,
    onSurfaceVariant = AudioTvColors.TextSecondary,
    outline = AudioTvColors.GlassBorder,
    error = AudioTvColors.Error,
    onError = AudioTvColors.OnPrimary,
)

private val TvTypography = Typography(
    displaySmall = TextStyle(
        fontSize = 36.sp,
        lineHeight = 44.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
    ),
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        lineHeight = 38.sp,
        fontWeight = FontWeight.Bold,
    ),
    headlineMedium = TextStyle(
        fontSize = 24.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        lineHeight = 26.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Medium,
    ),
    bodyLarge = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Normal,
    ),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
    ),
)

@Composable
fun AudioTvTheme(content: @Composable () -> Unit) {
    ComposeMaterial3Theme(colorScheme = ComposeM3DarkColorScheme) {
        MaterialTheme(
            colorScheme = TvDarkColorScheme,
            typography = TvTypography,
            content = content,
        )
    }
}

package com.quicknote.app

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

// ---------------------------------------------------------------------------------------------
// Priority colors. Mid-tone hues chosen to read on both the light (#F6F6FA) and dark (#0F0F15)
// backgrounds, as text, as a dot and as a 12–16% tint behind text.
// ---------------------------------------------------------------------------------------------
val HighColor = Color(0xFFE5484D)    // coral red
val MediumColor = Color(0xFFE8960F)  // brand amber, a touch deeper than the icon spark for contrast on white
val LowColor = Color(0xFF2FA474)     // calm jade

/** In low-stimulation mode the three priority colours become three quiet greys, darkest for high. */
fun Priority.color() = if (Appearance.calm) when (this) {
    Priority.HIGH -> Color(0xFF6E6E7A); Priority.MEDIUM -> Color(0xFF9A9AA6); Priority.LOW -> Color(0xFFBDBDC7)
} else when (this) { Priority.HIGH -> HighColor; Priority.MEDIUM -> MediumColor; Priority.LOW -> LowColor }

// ---------------------------------------------------------------------------------------------
// Brand palette: deep indigo (#2B2A6B, from the launcher icon) with an amber spark (#F5A524).
// ---------------------------------------------------------------------------------------------
private object Brand {
    val Indigo = Color(0xFF2B2A6B)
}

/** The amber "spark" from the launcher icon, for small AI/Claude accents. */
val SparkColor = Color(0xFFF5A524)

// Neutral, low-chroma surfaces so content leads; indigo is kept for the few things you act on.
// Cards sit on surfaceContainerLowest (white / near-black), the page on background.
private val LightColors = lightColorScheme(
    primary = Color(0xFF4A47D1),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE9E8FD),
    onPrimaryContainer = Brand.Indigo,
    inversePrimary = Color(0xFFB4B2FF),
    secondary = Color(0xFF5E5E6E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEBEBF1),
    onSecondaryContainer = Color(0xFF1C1C26),
    tertiary = Color(0xFF9A5B00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFEBC2),
    onTertiaryContainer = Color(0xFF3A2400),
    background = Color(0xFFF5F5F7),
    onBackground = Color(0xFF141418),
    surface = Color(0xFFF5F5F7),
    onSurface = Color(0xFF141418),
    surfaceVariant = Color(0xFFE8E8ED),
    onSurfaceVariant = Color(0xFF6A6A76),
    surfaceTint = Color(0xFF4A47D1),
    inverseSurface = Color(0xFF232329),
    inverseOnSurface = Color(0xFFF3F3F6),
    error = Color(0xFFD13A42),
    onError = Color.White,
    errorContainer = Color(0xFFFFE4E4),
    onErrorContainer = Color(0xFF5C0A12),
    outline = Color(0xFFB4B4BE),
    outlineVariant = Color(0xFFE4E4EA),
    scrim = Color(0xFF0B0B10),
    surfaceBright = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFE4E4E9),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFBFC),
    surfaceContainer = Color(0xFFF0F0F3),
    surfaceContainerHigh = Color(0xFFEAEAEE),
    surfaceContainerHighest = Color(0xFFE3E3E8),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFADAAFF),
    onPrimary = Color(0xFF1C1A5C),
    primaryContainer = Color(0xFF2E2C78),
    onPrimaryContainer = Color(0xFFE5E4FF),
    inversePrimary = Color(0xFF4A47D1),
    secondary = Color(0xFFC4C4D2),
    onSecondary = Color(0xFF2C2C38),
    secondaryContainer = Color(0xFF26262E),
    onSecondaryContainer = Color(0xFFE4E4EE),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF432A00),
    tertiaryContainer = Color(0xFF3F2B05),
    onTertiaryContainer = Color(0xFFFFDDA3),
    background = Color(0xFF0B0B0E),
    onBackground = Color(0xFFECECF1),
    surface = Color(0xFF0B0B0E),
    onSurface = Color(0xFFECECF1),
    surfaceVariant = Color(0xFF24242B),
    onSurfaceVariant = Color(0xFF9C9CA8),
    surfaceTint = Color(0xFFADAAFF),
    inverseSurface = Color(0xFFECECF1),
    inverseOnSurface = Color(0xFF18181D),
    error = Color(0xFFFF8A8F),
    onError = Color(0xFF5C0A12),
    errorContainer = Color(0xFF451518),
    onErrorContainer = Color(0xFFFFDADB),
    outline = Color(0xFF55555F),
    outlineVariant = Color(0xFF25252C),
    scrim = Color.Black,
    surfaceBright = Color(0xFF2A2A31),
    surfaceDim = Color(0xFF0B0B0E),
    surfaceContainerLowest = Color(0xFF151519),
    surfaceContainerLow = Color(0xFF17171C),
    surfaceContainer = Color(0xFF1C1C22),
    surfaceContainerHigh = Color(0xFF232329),
    surfaceContainerHighest = Color(0xFF2B2B32),
)

/** A colour theme: the same calm neutrals, with a different accent for the things you act on. */
enum class Palette(val label: String, val swatch: Color) {
    INDIGO("Indigo", Color(0xFF4A47D1)),
    SAGE("Sage", Color(0xFF2F6B55)),
    SAND("Sand", Color(0xFF8A5A2B)),
    SLATE("Slate", Color(0xFF3F5F7A)),
}

private fun ColorScheme.accent(primary: Color, onPrimary: Color, container: Color, onContainer: Color, inverse: Color) =
    copy(primary = primary, onPrimary = onPrimary, primaryContainer = container, onPrimaryContainer = onContainer, inversePrimary = inverse, surfaceTint = primary)

private fun paletteScheme(p: Palette, dark: Boolean): ColorScheme = when (p) {
    Palette.INDIGO -> if (dark) DarkColors else LightColors
    Palette.SAGE ->
        if (dark) DarkColors.accent(Color(0xFF9AD4BC), Color(0xFF0B3B2B), Color(0xFF1F4D3D), Color(0xFFCDEFE0), Color(0xFF2F6B55))
        else LightColors.accent(Color(0xFF2F6B55), Color.White, Color(0xFFDDEFE6), Color(0xFF0E3B2C), Color(0xFF9AD4BC))
    Palette.SAND ->
        if (dark) DarkColors.accent(Color(0xFFE6BE94), Color(0xFF442B0D), Color(0xFF5A3D1C), Color(0xFFFBE3C8), Color(0xFF8A5A2B))
        else LightColors.accent(Color(0xFF8A5A2B), Color.White, Color(0xFFF6E6D3), Color(0xFF3D2408), Color(0xFFE6BE94))
    Palette.SLATE ->
        if (dark) DarkColors.accent(Color(0xFFA9C7DE), Color(0xFF14303F), Color(0xFF2B475A), Color(0xFFD6E8F5), Color(0xFF3F5F7A))
        else LightColors.accent(Color(0xFF3F5F7A), Color.White, Color(0xFFDDE8F1), Color(0xFF13293A), Color(0xFFA9C7DE))
}

private fun mix(a: Color, b: Color, t: Float) = Color(
    red = a.red + (b.red - a.red) * t, green = a.green + (b.green - a.green) * t, blue = a.blue + (b.blue - a.blue) * t, alpha = 1f,
)

/** Low-stimulation mode: accents, warnings and highlights are pulled most of the way towards grey. */
private fun ColorScheme.calmed(): ColorScheme = copy(
    primary = mix(primary, onSurface, 0.6f),
    primaryContainer = surfaceContainerHigh, onPrimaryContainer = onSurface,
    tertiary = onSurfaceVariant, tertiaryContainer = surfaceContainerHigh, onTertiaryContainer = onSurface,
    error = mix(error, onSurfaceVariant, 0.6f), errorContainer = surfaceContainerHigh, onErrorContainer = onSurface,
    surfaceTint = onSurfaceVariant, inversePrimary = mix(inversePrimary, inverseOnSurface, 0.6f),
)

// ---------------------------------------------------------------------------------------------
// Typography: system sans with tight, confident display/headline sizes and relaxed body text.
// ---------------------------------------------------------------------------------------------
private val Sans = FontFamily.SansSerif

private fun style(size: Int, line: Int, weight: FontWeight, tracking: Double) = TextStyle(
    fontFamily = Sans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp, letterSpacing = tracking.em,
)

val QuickNoteTypography = Typography(
    displayLarge = style(54, 60, FontWeight.SemiBold, -0.03),
    displayMedium = style(44, 50, FontWeight.SemiBold, -0.028),
    displaySmall = style(36, 42, FontWeight.SemiBold, -0.025),
    headlineLarge = style(32, 38, FontWeight.Bold, -0.03),
    headlineMedium = style(27, 33, FontWeight.SemiBold, -0.02),
    headlineSmall = style(23, 29, FontWeight.SemiBold, -0.015),
    titleLarge = style(20, 26, FontWeight.SemiBold, -0.01),
    titleMedium = style(16, 22, FontWeight.SemiBold, -0.005),
    titleSmall = style(14, 20, FontWeight.SemiBold, 0.0),
    bodyLarge = style(16, 24, FontWeight.Normal, 0.0),
    bodyMedium = style(14, 21, FontWeight.Normal, 0.005),
    bodySmall = style(12, 17, FontWeight.Normal, 0.01),
    labelLarge = style(14, 20, FontWeight.Medium, 0.005),
    labelMedium = style(12, 16, FontWeight.Medium, 0.02),
    labelSmall = style(11, 14, FontWeight.Medium, 0.03),
)

val QuickNoteShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// ---------------------------------------------------------------------------------------------
// Appearance settings, observable so Settings changes apply instantly.
// ---------------------------------------------------------------------------------------------
enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

object Appearance {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
    var dynamicColor by mutableStateOf(false)
    var palette by mutableStateOf(Palette.INDIGO)
    /** Low-stimulation mode: muted colours everywhere (and it switches Reduce motion on). */
    var calm by mutableStateOf(false)
    /** Multiplies the phone's own text size. */
    var textScale by mutableStateOf(1f)
    internal var loaded = false

    fun load(p: Prefs) {
        mode = runCatching { ThemeMode.valueOf(p.themeMode) }.getOrDefault(ThemeMode.SYSTEM)
        dynamicColor = p.dynamicColor
        Motion.reduced = p.reduceMotion
        palette = runCatching { Palette.valueOf(p.palette) }.getOrDefault(Palette.INDIGO)
        calm = p.calmMode
        textScale = p.textScale
        loaded = true
    }
}

/** True when the app is currently drawn with the dark scheme (respects the in-app override). */
@Composable
fun isAppInDarkTheme(): Boolean = when (Appearance.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

@Composable
fun QuickNoteTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    if (!Appearance.loaded) Appearance.load(Prefs(ctx))
    val dark = isAppInDarkTheme()
    val scheme: ColorScheme = when {
        Appearance.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        else -> paletteScheme(Appearance.palette, dark)
    }.let { if (Appearance.calm) it.calmed() else it }

    // Edge-to-edge: bars are transparent (enableEdgeToEdge), so we only pick icon contrast to match
    // the in-app theme, which may differ from the system setting.
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }

    // Text size is the phone's own setting times the app's, so every screen follows it.
    val density = LocalDensity.current
    val scaled = remember(density, Appearance.textScale) { Density(density.density, density.fontScale * Appearance.textScale) }
    CompositionLocalProvider(LocalDensity provides scaled) {
        MaterialTheme(colorScheme = scheme, typography = QuickNoteTypography, shapes = QuickNoteShapes, content = content)
    }
}

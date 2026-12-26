package pl.btmap.mobile.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Colours outside Material's scheme: signal quality, cards, data accents. */
@Immutable
data class BtmapColors(
    val isDark: Boolean,
    val good: Color,
    val fair: Color,
    val poor: Color,
    val bad: Color,
    val muted: Color,
    val faint: Color,
    val card: Color,
    val cardRaised: Color,
    val divider: Color,
    val accent: Color,
    val meterTrack: Color,
    /** Outline of cards: a hairline in the classic look, none with Material 3's tonal surfaces. */
    val cardBorder: Color = divider,
    /** Material 3 style: components use M3 widgets (navigation bar, switches, buttons). */
    val m3: Boolean = false,
    /** Tones and surfaces of the new look; null in the older two. */
    val palette: Palette? = null,
    val surfaces: NovaSurfaces? = null,
) {
    val nova: Boolean get() = palette != null

    /** Operator brand colours are tuned for dark backgrounds; darken them on light ones. */
    fun brand(color: Color): Color = if (isDark) color else lerp(color, Color.Black, 0.28f)
}

private val BrandGreen = Color(0xFF176F5B)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF52D6A9),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF123B31),
    onPrimaryContainer = Color(0xFFB4F1DA),
    background = Color(0xFF090B0A),
    onBackground = Color(0xFFEEF1EF),
    surface = Color(0xFF111413),
    onSurface = Color(0xFFEEF1EF),
    surfaceVariant = Color(0xFF181C1A),
    onSurfaceVariant = Color(0xFF98A29D),
    outline = Color(0xFF272D2A),
)

private val LightScheme = lightColorScheme(
    primary = BrandGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9F1E7),
    onPrimaryContainer = Color(0xFF0B3B2F),
    background = Color(0xFFF3F5F4),
    onBackground = Color(0xFF111413),
    surface = Color.White,
    onSurface = Color(0xFF111413),
    surfaceVariant = Color(0xFFEDF0EE),
    onSurfaceVariant = Color(0xFF5B6560),
    outline = Color(0xFFDCE1DE),
)

private val DarkExtra = BtmapColors(
    isDark = true,
    good = Color(0xFF52D6A9), fair = Color(0xFFD4D65A), poor = Color(0xFFF2A54A), bad = Color(0xFFF2675F),
    muted = Color(0xFF8A938F), faint = Color(0xFF5A635F),
    card = Color(0xFF111513), cardRaised = Color(0xFF181D1B), divider = Color(0xFF212725),
    accent = Color(0xFF52D6A9), meterTrack = Color(0xFF232A27),
)

private val LightExtra = BtmapColors(
    isDark = false,
    good = Color(0xFF119067), fair = Color(0xFF8C9A10), poor = Color(0xFFD27A1F), bad = Color(0xFFD23F3A),
    muted = Color(0xFF6B7570), faint = Color(0xFFA3ABA7),
    card = Color.White, cardRaised = Color(0xFFF4F6F5), divider = Color(0xFFE5E9E7),
    accent = BrandGreen, meterTrack = Color(0xFFE6EAE8),
)

// Material 3 scheme generated from the BTMap green (#176F5B), full tonal surface set.
private val M3Light = lightColorScheme(
    primary = Color(0xFF006B55), onPrimary = Color.White, primaryContainer = Color(0xFF9EF2D4), onPrimaryContainer = Color(0xFF002019),
    secondary = Color(0xFF4B635A), onSecondary = Color.White, secondaryContainer = Color(0xFFCDE8DC), onSecondaryContainer = Color(0xFF072018),
    tertiary = Color(0xFF406376), onTertiary = Color.White, tertiaryContainer = Color(0xFFC4E7FF), onTertiaryContainer = Color(0xFF001E2C),
    error = Color(0xFFBA1A1A), onError = Color.White, errorContainer = Color(0xFFFFDAD6), onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF5FBF7), onBackground = Color(0xFF171D1A), surface = Color(0xFFF5FBF7), onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDBE5DF), onSurfaceVariant = Color(0xFF3F4945), outline = Color(0xFF6F7975), outlineVariant = Color(0xFFBFC9C3),
    inverseSurface = Color(0xFF2B322F), inverseOnSurface = Color(0xFFECF2EE), inversePrimary = Color(0xFF82D5B8),
    surfaceDim = Color(0xFFD5DBD8), surfaceBright = Color(0xFFF5FBF7),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFEFF5F1), surfaceContainer = Color(0xFFE9EFEB),
    surfaceContainerHigh = Color(0xFFE4EAE6), surfaceContainerHighest = Color(0xFFDEE4E0),
)

private val M3Dark = darkColorScheme(
    primary = Color(0xFF82D5B8), onPrimary = Color(0xFF00382B), primaryContainer = Color(0xFF005140), onPrimaryContainer = Color(0xFF9EF2D4),
    secondary = Color(0xFFB2CCC1), onSecondary = Color(0xFF1E352D), secondaryContainer = Color(0xFF344C43), onSecondaryContainer = Color(0xFFCDE8DC),
    tertiary = Color(0xFFA8CBE2), onTertiary = Color(0xFF0F3446), tertiaryContainer = Color(0xFF284B5D), onTertiaryContainer = Color(0xFFC4E7FF),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005), errorContainer = Color(0xFF93000A), onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF0F1512), onBackground = Color(0xFFDEE4E0), surface = Color(0xFF0F1512), onSurface = Color(0xFFDEE4E0),
    surfaceVariant = Color(0xFF3F4945), onSurfaceVariant = Color(0xFFBFC9C3), outline = Color(0xFF89938E), outlineVariant = Color(0xFF3F4945),
    inverseSurface = Color(0xFFDEE4E0), inverseOnSurface = Color(0xFF2B322F), inversePrimary = Color(0xFF006B55),
    surfaceDim = Color(0xFF0F1512), surfaceBright = Color(0xFF353B38),
    surfaceContainerLowest = Color(0xFF0A0F0D), surfaceContainerLow = Color(0xFF171D1A), surfaceContainer = Color(0xFF1B211E),
    surfaceContainerHigh = Color(0xFF252B28), surfaceContainerHighest = Color(0xFF303633),
)

/**
 * Extra colours for the Material 3 style, taken from the scheme's tonal surfaces. Signal colours stay
 * fixed: they carry meaning (strong → weak) and must not follow the wallpaper.
 */
private fun m3Extra(scheme: ColorScheme, dark: Boolean): BtmapColors {
    val signal = if (dark) DarkExtra else LightExtra
    return signal.copy(
        muted = scheme.onSurfaceVariant,
        faint = scheme.outline,
        card = scheme.surfaceContainer,
        cardRaised = scheme.surfaceContainerHighest,
        divider = scheme.outlineVariant,
        accent = scheme.primary,
        meterTrack = scheme.surfaceContainerHighest,
        cardBorder = Color.Transparent,
        m3 = true,
    )
}

private val M3Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(28.dp),
)

private val NovaShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp), extraLarge = RoundedCornerShape(34.dp),
)

private val BaseTypography = Typography()

/** Tabular figures keep columns of numbers from jittering on every refresh. */
private val Tnum = "tnum"

private val BtmapTypography = BaseTypography.copy(
    displaySmall = BaseTypography.displaySmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = Tnum, letterSpacing = (-1).sp),
    headlineMedium = BaseTypography.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    titleLarge = BaseTypography.titleLarge.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = 0.2.sp),
    bodyLarge = BaseTypography.bodyLarge.copy(fontFeatureSettings = Tnum),
    bodyMedium = BaseTypography.bodyMedium.copy(fontFeatureSettings = Tnum),
    bodySmall = BaseTypography.bodySmall.copy(fontFeatureSettings = Tnum),
    labelLarge = BaseTypography.labelLarge.copy(fontFeatureSettings = Tnum),
    labelMedium = BaseTypography.labelMedium.copy(fontFeatureSettings = Tnum, fontWeight = FontWeight.SemiBold),
    labelSmall = BaseTypography.labelSmall.copy(fontFeatureSettings = Tnum, letterSpacing = 0.6.sp),
)

val LocalBtmapColors = staticCompositionLocalOf { DarkExtra }

/** [palette] colours the new look; the older ones have their own scheme. */
@Composable
fun BtmapTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    design: Design = Design.NOVA,
    dynamic: Boolean = false,
    palette: Palette = Palettes.NEUTRAL,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val m3 = design == Design.M3
    val nova = design == Design.NOVA
    val tones = if (nova) ((if (dynamic) Palettes.wallpaper() else null) ?: palette).animated() else palette
    val scheme = when {
        nova -> novaScheme(tones, dark)
        !m3 -> if (dark) DarkScheme else LightScheme
        dynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> if (dark) M3Dark else M3Light
    }
    val extra = if (nova) novaExtra(tones, dark) else if (m3) m3Extra(scheme, dark) else if (dark) DarkExtra else LightExtra
    CompositionLocalProvider(LocalBtmapColors provides extra) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (nova) NovaTypography else BtmapTypography,
            shapes = if (nova) NovaShapes else if (m3) M3Shapes else Shapes(),
        ) {
            // Surface sets LocalContentColor, so plain Text follows the theme.
            Surface(color = scheme.background, contentColor = scheme.onBackground, content = content)
        }
    }
}

object Btmap {
    val colors: BtmapColors
        @Composable get() = LocalBtmapColors.current

    /** Large numeric readout style (signal hero). */
    val numeric: TextStyle
        @Composable get() = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum")
}

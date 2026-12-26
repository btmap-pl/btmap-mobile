package pl.btmap.mobile.ui.theme

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import pl.btmap.core.radio.Operator
import pl.btmap.mobile.R

/** Interface style; [NOVA] is drawn in the colour of the network, the other two are the older looks. */
enum class Design { NOVA, M3, CLASSIC }

/** Tones of one operator's colour. */
@Immutable
data class Palette(
    /** Large filled areas, and what is written on them. */
    val base: Color, val on: Color, val soft: Color,
    /** Selected chips and accents on dark surfaces, and what is written on them. */
    val light: Color, val dark: Color,
    /** Quiet tinted tiles on dark surfaces. */
    val container: Color,
    /** Map pins and dots. */
    val pin: Color,
)

object Palettes {
    private fun p(base: Long, on: Long, soft: Long, light: Long, dark: Long, container: Long, pin: Long) =
        Palette(Color(base), Color(on), Color(soft), Color(light), Color(dark), Color(container), Color(pin))

    /** No single network: both SIMs at once, or none yet. */
    val NEUTRAL = p(0xFF3A3947, 0xFFFFFFFF, 0xFFD3D1DE, 0xFFDCD9E8, 0xFF1A1922, 0xFF33333C, 0xFFA9A8B4)
    private val PLAY = p(0xFF6B3FC4, 0xFFFFFFFF, 0xFFE3D8FF, 0xFFD2BFFF, 0xFF22005D, 0xFF382763, 0xFF9A6CFF)
    private val PLUS = p(0xFF00783C, 0xFFFFFFFF, 0xFFC8F4D5, 0xFF86E3A5, 0xFF00210C, 0xFF0F4527, 0xFF1FBE69)
    private val ORANGE = p(0xFFFF7A00, 0xFF1C0B00, 0xFF4D2300, 0xFFFFB881, 0xFF2F1500, 0xFF5A2F06, 0xFFFF7A00)
    private val TMOBILE = p(0xFFDB0070, 0xFFFFFFFF, 0xFFFFE1ED, 0xFFFFAFCC, 0xFF3E001D, 0xFF5E0D37, 0xFFFF3B9A)

    fun of(operator: Operator?): Palette = operator?.let { of(it.btmapName, it.color) } ?: NEUTRAL

    fun of(btmapName: String?, color: Long?): Palette = when {
        btmapName == null -> color?.let(::from) ?: NEUTRAL
        btmapName == "Play" -> PLAY
        btmapName == "Plus" -> PLUS
        btmapName.startsWith("Orange") -> ORANGE
        btmapName.startsWith("T-Mobile") || btmapName.startsWith("Telekom") -> TMOBILE
        else -> color?.let(::from) ?: NEUTRAL
    }

    private val made = HashMap<Long, Palette>()

    /** The same tones for any other brand colour. */
    private fun from(argb: Long): Palette = synchronized(made) {
        made.getOrPut(argb) {
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(argb.toInt(), it) }
            fun tone(lightness: Float, saturation: Float = hsl[1]) = Color(ColorUtils.HSLToColor(floatArrayOf(hsl[0], saturation.coerceAtMost(hsl[1]), lightness)))
            // As bright as white text on it allows.
            var l = hsl[2].coerceIn(0.2f, 0.55f)
            while (l > 0.2f && ColorUtils.calculateContrast(android.graphics.Color.WHITE, tone(l).toArgb()) < 4.5) l -= 0.02f
            Palette(tone(l), Color.White, tone(0.92f), tone(0.80f), tone(0.12f), tone(0.22f, 0.6f), tone(hsl[2].coerceAtLeast(0.55f)))
        }
    }

    /** From the wallpaper (Material You, Android 12+). */
    @Composable
    fun wallpaper(): Palette? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        val context = LocalContext.current
        val d = dynamicDarkColorScheme(context)
        val l = dynamicLightColorScheme(context)
        return Palette(l.primary, l.onPrimary, l.primaryContainer, d.primary, d.onPrimary, d.primaryContainer, d.primary)
    }
}

/** Changes tone by tone when another SIM is chosen. */
@Composable
fun Palette.animated(): Palette {
    @Composable fun f(c: Color): Color { val a by animateColorAsState(c, tween(380), label = "palette"); return a }
    return Palette(f(base), f(on), f(soft), f(light), f(dark), f(container), f(pin))
}

/** Surfaces of the new look: neutral, so the operator's colour is the only one that speaks. */
@Immutable
data class NovaSurfaces(
    val background: Color, val card: Color, val raised: Color, val nav: Color,
    /** Controls floating over a map. */
    val floating: Color, val floatingRaised: Color,
    val text: Color, val muted: Color, val off: Color,
)

internal val NovaDark = NovaSurfaces(
    background = Color(0xFF0C0C10), card = Color(0xFF1A1A20), raised = Color(0xFF2B2B34), nav = Color(0xFF131318),
    floating = Color(0xF217171C), floatingRaised = Color(0xFF33333C),
    text = Color(0xFFF3F2F7), muted = Color(0xFFA9A8B4), off = Color(0xFF3B3B46),
)
internal val NovaLight = NovaSurfaces(
    background = Color(0xFFF2F0F7), card = Color.White, raised = Color(0xFFEBE8F2), nav = Color(0xFFFBFAFF),
    floating = Color(0xF2FFFFFF), floatingRaised = Color(0xFFE4E1EC),
    text = Color(0xFF1A1922), muted = Color(0xFF5F5D6B), off = Color(0xFFD3D0DC),
)

internal fun novaExtra(p: Palette, dark: Boolean): BtmapColors {
    val s = if (dark) NovaDark else NovaLight
    return BtmapColors(
        isDark = dark,
        good = if (dark) Color(0xFF58DCA4) else Color(0xFF0B7A4D),
        fair = if (dark) Color(0xFFF0D75C) else Color(0xFF857000),
        poor = if (dark) Color(0xFFFFA95A) else Color(0xFFB35300),
        bad = if (dark) Color(0xFFFF7A72) else Color(0xFFB3261E),
        muted = s.muted, faint = if (dark) Color(0xFF7D7C89) else Color(0xFF8A8896),
        card = s.card, cardRaised = s.raised, divider = if (dark) Color(0xFF33333C) else Color(0xFFDEDAE8),
        accent = if (dark) p.light else p.base,
        meterTrack = s.off, cardBorder = Color.Transparent, m3 = true, palette = p, surfaces = s,
    )
}

internal fun novaScheme(p: Palette, dark: Boolean): ColorScheme {
    val s = if (dark) NovaDark else NovaLight
    val e = novaExtra(p, dark)
    val container = if (dark) p.container else p.light
    val onContainer = if (dark) p.light else p.dark
    return (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = e.accent, onPrimary = if (dark) p.dark else p.on, primaryContainer = container, onPrimaryContainer = onContainer,
        secondary = e.accent, onSecondary = if (dark) p.dark else p.on, secondaryContainer = container, onSecondaryContainer = onContainer,
        tertiary = e.accent, onTertiary = if (dark) p.dark else p.on, tertiaryContainer = container, onTertiaryContainer = onContainer,
        background = s.background, onBackground = s.text, surface = s.background, onSurface = s.text,
        surfaceVariant = s.raised, onSurfaceVariant = s.muted, surfaceTint = Color.Transparent,
        surfaceDim = s.background, surfaceBright = s.raised, surfaceContainerLowest = s.background, surfaceContainerLow = s.card,
        surfaceContainer = s.card, surfaceContainerHigh = s.raised, surfaceContainerHighest = s.raised,
        outline = e.faint, outlineVariant = e.divider, error = e.bad, onError = if (dark) Color(0xFF3B0300) else Color.White,
    )
}

val Manrope = FontFamily(
    Font(R.font.manrope_medium, FontWeight.Medium),
    Font(R.font.manrope_medium, FontWeight.Normal),
    Font(R.font.manrope_semibold, FontWeight.SemiBold),
    Font(R.font.manrope_bold, FontWeight.Bold),
)

internal val NovaTypography = Typography().let { t ->
    fun TextStyle.m(weight: FontWeight, spacing: Double = 0.0) = copy(fontFamily = Manrope, fontWeight = weight, letterSpacing = spacing.sp, fontFeatureSettings = "tnum")
    Typography(
        displayLarge = t.displayLarge.m(FontWeight.SemiBold, -3.0), displayMedium = t.displayMedium.m(FontWeight.SemiBold, -2.0),
        displaySmall = t.displaySmall.m(FontWeight.SemiBold, -1.5),
        headlineLarge = t.headlineLarge.m(FontWeight.Bold, -1.0), headlineMedium = t.headlineMedium.m(FontWeight.Bold, -0.8),
        headlineSmall = t.headlineSmall.m(FontWeight.Bold, -0.6),
        titleLarge = t.titleLarge.m(FontWeight.Bold, -0.4), titleMedium = t.titleMedium.m(FontWeight.Bold, -0.2), titleSmall = t.titleSmall.m(FontWeight.Bold),
        bodyLarge = t.bodyLarge.m(FontWeight.Medium), bodyMedium = t.bodyMedium.m(FontWeight.Medium), bodySmall = t.bodySmall.m(FontWeight.Medium),
        labelLarge = t.labelLarge.m(FontWeight.Bold), labelMedium = t.labelMedium.m(FontWeight.SemiBold), labelSmall = t.labelSmall.m(FontWeight.SemiBold),
    )
}

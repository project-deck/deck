package dev.ryly.deck.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.R
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.ThemeMode

@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.AUTO -> isSystemInDarkTheme()
}

/** Scheme for a preset seed; the white seed always uses the monochrome palette. */
fun seedScheme(seed: Int, style: String, dark: Boolean): ColorScheme = dynamicColorScheme(
    seedColor = Color(seed),
    isDark = dark,
    isAmoled = false,
    style = if (seed == SEED_WHITE) PaletteStyle.Monochrome
    else runCatching { PaletteStyle.valueOf(style) }.getOrDefault(PaletteStyle.TonalSpot),
)

/** The color scheme for [look] in light or [dark] mode. */
@Composable
fun rememberScheme(dark: Boolean, look: Look): ColorScheme {
    val context = LocalContext.current
    return remember(context, dark, look) {
        val base = if (look.seed == SEED_SYSTEM) {
            if (dark) repair(dynamicDarkColorScheme(context)) else dynamicLightColorScheme(context)
        } else {
            seedScheme(look.seed, look.style, dark)
        }
        when {
            dark && look.pureBlack -> base.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black)
            dark -> base.copy(background = base.surfaceContainerLowest, surface = base.surfaceContainerLowest)
            else -> base.copy(background = base.surfaceContainerLow, surface = base.surfaceContainerLow)
        }
    }
}

@Composable
fun AppTheme(dark: Boolean, look: Look, roundedText: Boolean, content: @Composable () -> Unit) =
    SchemeTheme(rememberScheme(dark, look), roundedText, content)

@Composable
fun SchemeTheme(scheme: ColorScheme, roundedText: Boolean, content: @Composable () -> Unit) {
    val typography = remember(roundedText) { typography(if (roundedText) 100f else 0f) }
    MaterialExpressiveTheme(colorScheme = scheme, motionScheme = MotionScheme.expressive(), typography = typography) {
        CompositionLocalProvider(LocalContentColor provides scheme.onSurface, content = content)
    }
}

/** The color scheme of one deck page. */
@Composable
fun pageScheme(vm: MainViewModel, page: Int): ColorScheme {
    val look = vm.pageLook(page)
    return rememberScheme(look.theme.isDark(), look)
}

/** Every color of [a] blended toward [b] by [t], for themes that follow a page swipe. */
fun lerpScheme(a: ColorScheme, b: ColorScheme, t: Float): ColorScheme {
    if (t <= 0f) return a
    if (t >= 1f) return b
    fun l(x: Color, y: Color) = lerp(x, y, t)
    return a.copy(
        primary = l(a.primary, b.primary), onPrimary = l(a.onPrimary, b.onPrimary),
        primaryContainer = l(a.primaryContainer, b.primaryContainer), onPrimaryContainer = l(a.onPrimaryContainer, b.onPrimaryContainer),
        inversePrimary = l(a.inversePrimary, b.inversePrimary),
        secondary = l(a.secondary, b.secondary), onSecondary = l(a.onSecondary, b.onSecondary),
        secondaryContainer = l(a.secondaryContainer, b.secondaryContainer), onSecondaryContainer = l(a.onSecondaryContainer, b.onSecondaryContainer),
        tertiary = l(a.tertiary, b.tertiary), onTertiary = l(a.onTertiary, b.onTertiary),
        tertiaryContainer = l(a.tertiaryContainer, b.tertiaryContainer), onTertiaryContainer = l(a.onTertiaryContainer, b.onTertiaryContainer),
        background = l(a.background, b.background), onBackground = l(a.onBackground, b.onBackground),
        surface = l(a.surface, b.surface), onSurface = l(a.onSurface, b.onSurface),
        surfaceVariant = l(a.surfaceVariant, b.surfaceVariant), onSurfaceVariant = l(a.onSurfaceVariant, b.onSurfaceVariant),
        surfaceTint = l(a.surfaceTint, b.surfaceTint),
        inverseSurface = l(a.inverseSurface, b.inverseSurface), inverseOnSurface = l(a.inverseOnSurface, b.inverseOnSurface),
        error = l(a.error, b.error), onError = l(a.onError, b.onError),
        errorContainer = l(a.errorContainer, b.errorContainer), onErrorContainer = l(a.onErrorContainer, b.onErrorContainer),
        outline = l(a.outline, b.outline), outlineVariant = l(a.outlineVariant, b.outlineVariant),
        scrim = l(a.scrim, b.scrim),
        surfaceBright = l(a.surfaceBright, b.surfaceBright), surfaceDim = l(a.surfaceDim, b.surfaceDim),
        surfaceContainer = l(a.surfaceContainer, b.surfaceContainer),
        surfaceContainerHigh = l(a.surfaceContainerHigh, b.surfaceContainerHigh),
        surfaceContainerHighest = l(a.surfaceContainerHighest, b.surfaceContainerHighest),
        surfaceContainerLow = l(a.surfaceContainerLow, b.surfaceContainerLow),
        surfaceContainerLowest = l(a.surfaceContainerLowest, b.surfaceContainerLowest),
    )
}

/** Theme of one deck page: its own colors, or Home's when it inherits. */
@Composable
fun PageTheme(vm: MainViewModel, page: Int, content: @Composable () -> Unit) {
    val look = vm.pageLook(page)
    AppTheme(look.theme.isDark(), look, vm.settings.roundedText, content)
}

val ColorScheme.isDark: Boolean get() = background.luminance() < 0.5f

/**
 * Colors for a widget: a Material You role, white, or a "#RRGGBB" preset rendered as its own scheme.
 * [container]/[onContainer] is the dim variant (light on dark) and [fill]/[onFill] the bright one.
 */
@Composable
fun widgetColors(color: String): AccentColors {
    val c = MaterialTheme.colorScheme
    return when (color) {
        "white" -> if (c.isDark) {
            AccentColors(Color(0xFF1F1F1F), Color.White, Color.White, Color.Black)
        } else {
            AccentColors(Color(0xFFE3E3E3), Color.Black, Color.Black, Color.White)
        }
        "primary" -> AccentColors(c.primaryContainer, c.onPrimaryContainer, c.primary, c.onPrimary)
        "secondary" -> AccentColors(c.secondaryContainer, c.onSecondaryContainer, c.secondary, c.onSecondary)
        "tertiary" -> AccentColors(c.tertiaryContainer, c.onTertiaryContainer, c.tertiary, c.onTertiary)
        "neutral" -> AccentColors(c.surfaceContainerHighest, c.onSurface, c.inverseSurface, c.inverseOnSurface)
        "error" -> AccentColors(c.errorContainer, c.onErrorContainer, c.error, c.onError)
        else -> {
            val dark = c.isDark
            remember(color, dark) {
                // Fixed tones so every preset has the same bright/dim contrast (the old Fidelity
                // container kept the seed's own tone: vivid yellow, but dark indigo).
                val seed = runCatching { android.graphics.Color.parseColor(color) }.getOrDefault(0xFF808080.toInt())
                val hct = Hct.fromInt(seed)
                val p = TonalPalette.fromHueAndChroma(hct.hue, maxOf(hct.chroma, 36.0))
                fun t(tone: Int) = Color(p.tone(tone))
                if (dark) AccentColors(t(25), t(90), t(85), t(15)) else AccentColors(t(90), t(15), t(40), t(100))
            }
        }
    }
}

fun hex(argb: Int) = "#%06X".format(argb and 0xFFFFFF)

@OptIn(ExperimentalTextApi::class)
private fun typography(rond: Float): Typography {
    val family = FontFamily(
        listOf(300, 400, 500, 600, 700).map { w ->
            Font(
                R.font.google_sans_flex,
                weight = FontWeight(w),
                variationSettings = FontVariation.Settings(FontVariation.weight(w), FontVariation.Setting("ROND", rond)),
            )
        },
    )
    val t = Typography()
    return Typography(
        displayLarge = t.displayLarge.copy(fontFamily = family),
        displayMedium = t.displayMedium.copy(fontFamily = family),
        displaySmall = t.displaySmall.copy(fontFamily = family),
        headlineLarge = t.headlineLarge.copy(fontFamily = family),
        headlineMedium = t.headlineMedium.copy(fontFamily = family),
        headlineSmall = t.headlineSmall.copy(fontFamily = family),
        titleLarge = t.titleLarge.copy(fontFamily = family),
        titleMedium = t.titleMedium.copy(fontFamily = family),
        titleSmall = t.titleSmall.copy(fontFamily = family),
        bodyLarge = t.bodyLarge.copy(fontFamily = family),
        bodyMedium = t.bodyMedium.copy(fontFamily = family),
        bodySmall = t.bodySmall.copy(fontFamily = family),
        labelLarge = t.labelLarge.copy(fontFamily = family),
        labelMedium = t.labelMedium.copy(fontFamily = family),
        labelSmall = t.labelSmall.copy(fontFamily = family),
    )
}

/**
 * Some system themes (e.g. ColorBlendr monochrome + pitch black) collapse the accent
 * container tones to pure black, which hides every tonal control. Rebuild any
 * container that ends up darker than the surface it sits on from the surface + accent.
 */
private fun repair(base: ColorScheme): ColorScheme {
    val floor = base.surfaceContainerHigh.luminance()
    fun container(c: Color, accent: Color) =
        if (c.luminance() < floor) lerp(base.surfaceContainerHighest, accent, 0.16f) else c
    fun on(c: Color, container: Color, accent: Color) =
        if (container.luminance() < 0.3f && c.luminance() < 0.3f) accent else c

    val primaryContainer = container(base.primaryContainer, base.primary)
    val secondaryContainer = container(base.secondaryContainer, base.secondary)
    val tertiaryContainer = container(base.tertiaryContainer, base.tertiary)
    return base.copy(
        primaryContainer = primaryContainer,
        onPrimaryContainer = on(base.onPrimaryContainer, primaryContainer, base.primary),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = on(base.onSecondaryContainer, secondaryContainer, base.secondary),
        tertiaryContainer = tertiaryContainer,
        onTertiaryContainer = on(base.onTertiaryContainer, tertiaryContainer, base.tertiary),
        outlineVariant = if (base.outlineVariant.luminance() < floor) lerp(base.surfaceContainerHighest, base.onSurface, 0.15f) else base.outlineVariant,
    )
}

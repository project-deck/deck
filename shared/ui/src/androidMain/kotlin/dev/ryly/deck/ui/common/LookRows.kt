package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_android

// The color settings for a Look (Home's or a deck page's on Deck, DeckTV's), shared by both apps.

private val THEME_OPTIONS = listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.AUTO to "Auto")

/** Style, hue, theme and pure black for Home or one deck page. */
@Composable
fun ColumnScope.LookRows(look: Look, onChange: (Look) -> Unit) {
    HueRows(look, onChange)
    ChoiceRow("Theme", THEME_OPTIONS, look.theme) { onChange(look.copy(theme = it)) }
    PureBlackRow(look, onChange)
}

@Composable
fun PureBlackRow(look: Look, onChange: (Look) -> Unit) =
    SwitchRow("Pure black", look.pureBlack, description = "Use black backgrounds to save power on OLED screens.") {
        onChange(look.copy(pureBlack = it))
    }

/**
 * Palette styles by their Android 17 names, from least to most colorful. Bold is Fidelity, not
 * Expressive: Expressive turns the main color to another hue, so it wouldn't match the slider.
 */
private val HUE_STYLES = listOf("Neutral" to "Neutral", "TonalSpot" to "Soft", "Vibrant" to "Bright", "Fidelity" to "Bold")

/** Style (System, Monochrome or one of [HUE_STYLES]), then the hue slider for those four. */
@Composable
fun ColumnScope.HueRows(look: Look, onChange: (Look) -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = c.isDark
    val current by rememberUpdatedState(look)
    val change by rememberUpdatedState(onChange)
    val custom = look.seed != SEED_SYSTEM && look.seed != SEED_WHITE
    // Styles preview in the chosen hue, or in the hue on screen until one is chosen, which is
    // also where picking a style from System or Monochrome starts.
    val seed = if (custom) look.seed else hueSeed(seedHue(c.primary.toArgb()))
    val white = seedScheme(SEED_WHITE, look.style, dark)
    val options = listOf(
        ChoiceOption("System", c.surfaceContainerHighest to c.onSurface, Res.drawable.ic_android),
        ChoiceOption("Monochrome", white.primary to white.onPrimary),
    ) + HUE_STYLES.map { (style, name) ->
        val s = seedScheme(seed, style, dark)
        ChoiceOption(
            name, s.primary to s.onPrimary,
            brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(s.primary, s.tertiary)),
        )
    }
    val styleIndex = HUE_STYLES.indexOfFirst { it.first == look.style }
    val selected = when {
        look.seed == SEED_SYSTEM -> 0
        look.seed == SEED_WHITE -> 1
        styleIndex >= 0 -> styleIndex + 2
        else -> -1 // A style from before these four (Expressive).
    }
    val opener = rememberChoiceOpener()
    SettingRow(
        "Style",
        modifier = Modifier.focusRequester(opener.row),
        onClick = {
            opener.open(ChoicePopup("Style", options, selected, swatches = true, labeled = true) { i ->
                val l = current
                when (i) {
                    0 -> change(l.copy(seed = SEED_SYSTEM))
                    1 -> change(l.copy(seed = SEED_WHITE))
                    else -> change(l.copy(seed = seed, style = HUE_STYLES[i - 2].first))
                }
            })
        },
    ) { ValueText(options.getOrNull(selected)?.label ?: look.style) }
    if (!custom) return
    // Keep the hue the slider set: turning it into a color and back drifts a little, and near
    // 0° it comes back as 359°, which threw the handle to the other end.
    val lastHue = remember { floatArrayOf(-1f) }
    val hue = remember(look.seed) {
        lastHue[0].takeIf { it >= 0f && hueSeed(it) == look.seed }
            ?: seedHue(look.seed).let { if (it >= HUE_MAX) 0f else it }
    }
    HueRow(hue) { lastHue[0] = it; change(current.copy(seed = hueSeed(it))) }
}

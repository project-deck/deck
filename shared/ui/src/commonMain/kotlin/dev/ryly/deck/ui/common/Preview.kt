package dev.ryly.deck.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.pickerName
import dev.ryly.deck.web.ViewChip
import dev.ryly.deck.web.ViewSeries
import dev.ryly.deck.web.ViewState

// Add widget shows each widget as it looks, drawn by the same code as the deck, but small and
// with its name always on it.

/**
 * [w] drawn at [scale] times its size on the deck, with no actions. A scale under 1 draws it as
 * if its cells were bigger, so its icon and label stay readable in a small preview.
 */
@Composable
fun WidgetPreview(env: WidgetEnv, w: Widget, scale: Float, modifier: Modifier = Modifier) {
    val outer = LocalDensity.current
    val inner = remember(outer, scale) { Density(outer.density * scale, outer.fontScale) }
    Box(modifier) {
        CompositionLocalProvider(LocalDensity provides inner) { WidgetContent(env, w, enabled = false) }
    }
}

/**
 * A new widget as Add widget previews it: the type's name shown as its label, and a background
 * even where it starts without one (Text, Icon and Duration start flat and white), in the same
 * color as the other previews, so it reads as a tile like them.
 */
fun Widget.asPreview(): Widget = copy(label = type.pickerName, showLabel = true)
    .let { if (it.supportsTone() && it.tone == Tone.FLAT) it.withTone(Tone.DIM).copy(color = "primary") else it }

/**
 * Live state for Add widget's previews: [base]'s real state for widgets that have it without
 * being set up (this device's brightness, a desktop's volume), sample values for the rest
 * (an OBS scene, a web or AI widget), never dimmed, and always with the name for [WidgetLive.previewLabel].
 */
class PreviewEnv(private val base: WidgetEnv) : WidgetEnv {
    override val editing = true

    @Composable
    override fun live(w: Widget): WidgetLive {
        val t = w.type
        if (t == WidgetType.AI_MULTI) {
            val view = ViewState(
                series = listOf(
                    ViewSeries("Claude 5h", 82.0, unit = "%", icon = "claude"),
                    ViewSeries("Claude 7d", 64.0, unit = "%", icon = "claude"),
                    ViewSeries("Codex", 91.0, unit = "%", icon = "codex"),
                ),
            )
            return viewLive(w, view).copy(previewLabel = w.label.ifBlank { t.pickerName }, online = true)
        }
        if (t == WidgetType.HA_CONTROL) {
            val view = ViewState(
                on = true,
                label = "Desk lamp",
                icon = "lightbulb",
                value = 72.0,
                min = 0.0,
                max = 100.0,
                unit = "%",
                chips = listOf(
                    ViewChip("warm", "Warm", active = true),
                    ViewChip("neutral", "Neutral"),
                    ViewChip("cool", "Cool"),
                ),
            )
            return viewLive(w, view).copy(previewLabel = w.label.ifBlank { t.pickerName }, online = true)
        }
        val real = !t.web && !t.obs && !t.ai && t != WidgetType.PICTURE && t != WidgetType.APP &&
            t != WidgetType.PC_COMMAND && t != WidgetType.PC_KEYS
        val l = if (real) base.live(w) else WidgetLive(level = 0.5f)
        return l.copy(previewLabel = w.label.ifBlank { t.pickerName }, label = null, online = true, disabled = false, failedAt = null)
    }

    override fun act(w: Widget, a: WidgetAction) {}
}

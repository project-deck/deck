package dev.ryly.deck.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import dev.ryly.deck.data.Item
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetTemplate
import dev.ryly.deck.data.supportsTone

// Add widget shows each widget template as it looks, drawn by the same code as the deck,
// with realistic materialized preview items for Panel and Meters.

@Composable
fun WidgetPreview(env: WidgetEnv, w: Widget, scale: Float, modifier: Modifier = Modifier) {
    val outer = LocalDensity.current
    val inner = remember(outer, scale) { Density(outer.density * scale, outer.fontScale) }
    Box(modifier) {
        CompositionLocalProvider(LocalDensity provides inner) { WidgetContent(env, w, enabled = false) }
    }
}

/** Builds a realistic preview widget for a [WidgetTemplate] in Add widget. */
fun WidgetTemplate.asPreviewWidget(desk: String? = null): Widget {
    val base = build(0L, 0, desk).copy(w = previewW, h = previewH)
    val populatedVisual = when (val v = base.visual) {
        is Visual.Panel -> v.copy(
            main = v.main?.takeUnless { it is Source.Ha && it.entity.isBlank() } ?: Source.Ha(entity = "light.studio_light"),
            mainStyle = SliderLook.TRACK,
            items = listOf(
                Item.Slot("prev:ad", Source.Ha(entity = "switch.adaptive_lighting_studio"), SlotOp.TOGGLE, "Adaptive", "wb_auto"),
                Item.Preset("prev:k1", kelvin = 2200),
                Item.Preset("prev:k2", kelvin = 2700),
                Item.Preset("prev:k3", kelvin = 4000),
                Item.Preset("prev:k4", kelvin = 5500),
            ),
        )
        is Visual.Meters -> {
            val isAi = id == "ai.overview"
            v.copy(
                items = if (isAi) listOf(
                    Item.Slot("prev:1", Source.Ai(desk, "claude", "5h", fallbackTitle = "Claude 5h"), label = "Claude 5h", glyph = "claude"),
                    Item.Slot("prev:2", Source.Ai(desk, "claude", "week", fallbackTitle = "Claude 7d"), label = "Claude 7d", glyph = "claude"),
                    Item.Slot("prev:3", Source.Ai(desk, "codex", "5h", fallbackTitle = "Codex"), label = "Codex", glyph = "codex"),
                ) else listOf(
                    Item.Slot("prev:1", Source.Ha(entity = "sensor.living_room_temp"), label = "Living room", glyph = "thermostat"),
                    Item.Slot("prev:2", Source.Ha(entity = "sensor.humidity"), label = "Humidity", glyph = "water_drop"),
                ),
            )
        }
        else -> v
    }
    val look = base.look.copy(
        label = name,
        showLabel = true,
        color = if (base.visual.supportsTone() && base.tone == Tone.FLAT) "primary" else base.look.color.ifEmpty { "primary" },
        tone = if (base.visual.supportsTone() && base.tone == Tone.FLAT) Tone.DIM else base.look.tone,
    )
    return base.copy(visual = populatedVisual, look = look)
}

/**
 * Live state for Add widget's previews: uses [base]'s real state for local/desktop controls that
 * work immediately, and realistic sample values for unconfigured HA, OBS, AI, and Web previews.
 */
class PreviewEnv(private val base: WidgetEnv, private val previewTitle: String? = null) : WidgetEnv {
    override val editing = true
    override val clock24 get() = base.clock24

    @Composable
    override fun clockLive(): LiveState = base.clockLive().copy(previewLabel = previewTitle ?: "Clock")

    @Composable
    override fun live(source: Source): LiveState {
        return when (source) {
            is Source.Ha -> when {
                source.entity.startsWith("switch.adaptive") -> LiveState(online = true, on = true, label = "Adaptive")
                source.entity.startsWith("light.") -> LiveState(online = true, on = true, level = 0.72f, value = 72.0, unit = "%", label = "Studio Light", icon = "lightbulb")
                source.entity.contains("temp") -> LiveState(online = true, level = 0.64f, value = 21.5, unit = "°C", valueText = "21.5 °C", label = "Living room")
                source.entity.contains("humidity") -> LiveState(online = true, level = 0.48f, value = 48.0, unit = "%", valueText = "48%", label = "Humidity")
                else -> LiveState(online = true, on = true, level = 0.65f, value = 65.0, unit = "%", previewLabel = previewTitle)
            }
            is Source.Ai -> when (source.provider) {
                "claude" -> LiveState(online = true, level = if (source.window == "week") 0.64f else 0.82f, value = if (source.window == "week") 64.0 else 82.0, unit = "%", valueText = if (source.window == "week") "64%" else "82%", icon = "claude")
                "codex" -> LiveState(online = true, level = 0.91f, value = 91.0, unit = "%", valueText = "91%", icon = "codex")
                else -> LiveState(online = true, level = 0.75f, value = 75.0, unit = "%", valueText = "75%", previewLabel = previewTitle)
            }
            is Source.Web, is Source.Obs, is Source.Picture, is Source.App ->
                LiveState(online = true, level = 0.6f, value = 60.0, unit = "%", previewLabel = previewTitle)
            is Source.Desktop -> when (source.what) {
                dev.ryly.deck.data.DesktopControl.COMMAND, dev.ryly.deck.data.DesktopControl.KEYS ->
                    LiveState(online = true, previewLabel = previewTitle)
                else -> base.live(source).copy(online = true, disabled = false, previewLabel = previewTitle)
            }
            is Source.Deck -> base.live(source).copy(online = true, disabled = false, previewLabel = previewTitle)
        }
    }

    override fun act(widgetId: Long, source: Source?, action: SourceAction) {}
}

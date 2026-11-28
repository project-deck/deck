package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

// Slider rows for settings pages, shared by Deck and DeckTV.

@Composable
fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    description: String? = null,
    onEditingChange: (Boolean) -> Unit = {},
    onChangeFinished: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val step = (range.endInclusive - range.start) / 20f
    val latestEditing by rememberUpdatedState(onEditingChange)
    val latestFinished by rememberUpdatedState(onChangeFinished)
    SettingRow(title, description = description, stackable = true, onStep = { d -> onChange((value + d * step).coerceIn(range)) }) { editing ->
        var wasEditing by remember { mutableStateOf(false) }
        LaunchedEffect(editing) {
            if (editing != wasEditing) {
                wasEditing = editing
                latestEditing(editing)
                if (!editing) latestFinished()
            }
        }
        Slider(
            value, onChange, valueRange = range,
            onValueChangeFinished = onChangeFinished,
            modifier = Modifier
                // Below the title on a narrow row, the full width. Beside it, half the row, up to
                // 360 dp: every slider lines up, and at a high UI scale none squeezes its title.
                .layout { m, c ->
                    val w = if (stacked) c.maxWidth else minOf(c.maxWidth / 2, 360.dp.roundToPx())
                    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
                .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp),
        )
    }
}

/** The hue slider's end: 360° is 0° again. */
const val HUE_MAX = 359f

/**
 * A slider over every hue; what it colors follows it while it moves. [range] and [track] can add
 * stops past the hues (DeckTV's clock has white before them).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HueRow(
    hue: Float,
    title: String = "Hue",
    range: ClosedFloatingPointRange<Float> = 0f..HUE_MAX,
    track: Brush = Brush.horizontalGradient(HUE_STOPS),
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    SettingRow(title, enabled = enabled, stackable = true, onStep = { d -> onChange((hue + d * 10f).coerceIn(range)) }) { editing ->
        val state = remember { androidx.compose.material3.SliderState(hue, trackRange = range) }
        // The stored hue is the source of truth; the slider only reports moves.
        androidx.compose.runtime.SideEffect { if (state.value != hue) state.value = hue }
        Slider(
            state, onChange,
            modifier = (if (stacked) Modifier.fillMaxWidth() else Modifier.width(360.dp))
                .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp)
                // Its own layer, so the handle's outline can cut through the track to whatever
                // is behind the row, focused or not.
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
            thumb = { HueThumb() },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .clip(CircleShape)
                        .background(track),
                )
            },
        )
    }
}

/** The hue slider's handle: a bar with a see-through outline cut out of the track around it. */
@Composable
private fun HueThumb() {
    val bar = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(width = HUE_THUMB_WIDTH + HUE_THUMB_CUT * 2, height = 44.dp)
            .drawBehind {
                val cut = HUE_THUMB_CUT.toPx()
                drawRoundRect(
                    Color.Black, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Clear,
                )
                drawRoundRect(
                    bar,
                    topLeft = androidx.compose.ui.geometry.Offset(cut, 0f),
                    size = androidx.compose.ui.geometry.Size(size.width - cut * 2, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius((size.width - cut * 2) / 2),
                )
            },
    )
}

private val HUE_THUMB_WIDTH = 4.dp
private val HUE_THUMB_CUT = 4.dp

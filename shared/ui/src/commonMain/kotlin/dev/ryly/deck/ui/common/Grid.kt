package dev.ryly.deck.ui.common

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Widget
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_home
import dev.ryly.deck.res.ic_widgets
import kotlin.math.min
import kotlin.math.roundToInt

/** Spacing of the deck grid, in dp. The deck and the desktop editor lay pages out with these. */
object DeckSpacing {
    val GAP = 16.dp
    val SIDE_PAD = 28.dp
    val TOP_PAD = 28.dp
    val BOTTOM_PAD = 44.dp
    /** Room for the edit-mode toolbar. */
    val BOTTOM_PAD_EDIT = 116.dp
}

/**
 * Where the grid sits, in px relative to the deck screen. Every page shares it. Cells are square
 * and the gap is the same both ways, snapped to whole pixels; leftover space goes to the margins.
 */
data class DeckGrid(val cols: Int, val rows: Int, val cell: Int, val gap: Int, val origin: Offset) {
    val pitch: Int get() = cell + gap
    fun span(n: Int) = cell * n + gap * (n - 1)
    fun topLeft(x: Int, y: Int) = origin + Offset((x * pitch).toFloat(), (y * pitch).toFloat())

    /** Position in cell units of a widget whose top-left corner is at [px]. */
    fun cells(px: Offset) = (px - origin) / pitch.toFloat()

    /** [w] moved to the cell nearest [topLeftPx], kept inside the grid. */
    fun snap(w: Widget, topLeftPx: Offset): Widget {
        val c = cells(topLeftPx)
        return w.copy(
            x = c.x.roundToInt().coerceIn(0, (cols - w.w).coerceAtLeast(0)),
            y = c.y.roundToInt().coerceIn(0, (rows - w.h).coerceAtLeast(0)),
        )
    }

    /** The grid cell at [px], or null outside the grid (gaps count as the cell before them). */
    fun cellAt(px: Offset): Pair<Int, Int>? {
        val c = cells(px)
        if (c.x < 0f || c.y < 0f) return null
        val x = c.x.toInt()
        val y = c.y.toInt()
        return if (x < cols && y < rows) x to y else null
    }

    companion object {
        /** The grid for a deck screen of [widthPx]×[heightPx]. [shiftDp] is the OLED pixel shift. */
        fun compute(
            density: Density, widthPx: Float, heightPx: Float, cols: Int, rows: Int,
            bottomPad: Dp = DeckSpacing.BOTTOM_PAD, shiftDp: Offset = Offset.Zero,
        ): DeckGrid = with(density) {
            val gap = DeckSpacing.GAP.roundToPx()
            val left = DeckSpacing.SIDE_PAD.toPx()
            val top = DeckSpacing.TOP_PAD.toPx()
            val aw = widthPx - 2 * left
            val ah = heightPx - top - bottomPad.toPx()
            val cell = min((aw - gap * (cols - 1)) / cols, (ah - gap * (rows - 1)) / rows).toInt().coerceAtLeast(1)
            val gw = cell * cols + gap * (cols - 1)
            val gh = cell * rows + gap * (rows - 1)
            DeckGrid(
                cols, rows, cell, gap,
                Offset(
                    (left + (aw - gw) / 2 + shiftDp.x.dp.toPx()).roundToInt().toFloat(),
                    (top + (ah - gh) / 2 + shiftDp.y.dp.toPx()).roundToInt().toFloat(),
                ),
            )
        }
    }
}

/** Empty deck or page prompt, with an optional hint line. */
@Composable
fun EmptyState(title: String, hint: String? = null) {
    val c = MaterialTheme.colorScheme
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.foundation.Canvas(Modifier.size(56.dp)) {
            val stroke = 4.dp.toPx()
            val eyeR = 3.2.dp.toPx()
            val eyeY = size.height * 0.36f
            drawCircle(c.onSurfaceVariant, eyeR, androidx.compose.ui.geometry.Offset(size.width * 0.34f, eyeY))
            drawCircle(c.onSurfaceVariant, eyeR, androidx.compose.ui.geometry.Offset(size.width * 0.66f, eyeY))
            drawArc(
                color = c.onSurfaceVariant,
                startAngle = 20f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = androidx.compose.ui.geometry.Offset(size.width * 0.24f, size.height * 0.34f),
                size = androidx.compose.ui.geometry.Size(size.width * 0.52f, size.height * 0.42f),
                style = androidx.compose.ui.graphics.drawscope.Stroke(
                    width = stroke,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round,
                ),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, color = c.onSurface)
        Spacer(Modifier.height(6.dp))
        Text("Long press to add widgets", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
        if (hint != null) {
            Spacer(Modifier.height(6.dp))
            Text(hint, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
        }
    }
}

@Composable
fun PageDots(count: Int, current: Int, modifier: Modifier = Modifier, onPick: ((Int) -> Unit)? = null) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val w by animateDpAsState(if (i == current) 26.dp else 8.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "dot")
            Box(
                Modifier
                    .size(w, 8.dp)
                    .clip(CircleShape)
                    .background(if (i == current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant)
                    .then(if (onPick != null) Modifier.clickableNoIndication { onPick(i) } else Modifier),
            )
        }
    }
}

internal fun Modifier.clickableNoIndication(onClick: () -> Unit): Modifier =
    pointerInput(onClick) { detectTapGestures { onClick() } }

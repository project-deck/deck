package dev.ryly.deck.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Series

// The graph look of progress widgets: a value over time, drawn where the fill bar would be.
// Data only changes when a new value arrives, so nothing here animates on its own.

/**
 * [series] drawn from [from] to [to] (epoch ms) with values in [min]..[max]. The last value holds
 * until [now]. [pace] adds a faint dashed line from its first value at [from] to its second at [to]:
 * for usage limits, where the value would be if the limit were used evenly.
 */
data class GraphData(
    val series: Series,
    val from: Long,
    val to: Long,
    val now: Long,
    val min: Float = 0f,
    val max: Float = 100f,
    val pace: Pair<Float, Float>? = null,
) {
    /** Where the pace line is at [now], 0..1 of the range, or null without one. */
    val paceNow: Float? get() = pace?.let { (a, b) ->
        val f = ((now - from).toFloat() / (to - from).coerceAtLeast(1L)).coerceIn(0f, 1f)
        ((a + (b - a) * f - min) / ((max - min).takeIf { it > 0f } ?: 1f)).coerceIn(0f, 1f)
    }
}

/** Room left above [GraphData.max], so a full graph's line stays visible. */
private const val HEADROOM = 0.12f

/** Where a value at [fraction] (0..1 of the graph's range) is drawn, from the top of a graph [height] tall. */
fun graphY(fraction: Float, height: Float): Float = height - fraction.coerceIn(0f, 1f) * height * (1f - HEADROOM)

/** The filled area under [g]'s line, or null when there's no span to fill (empty or single point). */
fun graphAreaPath(g: GraphData, size: Size): Path? {
    val s = g.series
    if (s.isEmpty()) return null
    val w = size.width
    val h = size.height
    val span = (g.to - g.from).coerceAtLeast(1L).toFloat()
    val range = (g.max - g.min).takeIf { it > 0f } ?: 1f
    fun x(t: Long) = (t - g.from) / span * w
    fun y(v: Float) = h - ((v - g.min) / range).coerceIn(0f, 1f) * h * (1f - HEADROOM)
    val end = x(minOf(g.now, g.to).coerceAtLeast(s.t[s.size - 1]))
    if (end - x(s.t[0]) < 1f) return null
    return Path().apply {
        for (i in 0 until s.size) {
            val px = x(s.t[i])
            val py = y(s.v[i])
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        lineTo(end, y(s.v[s.size - 1]))
        lineTo(end, h)
        lineTo(x(s.t[0]), h)
        close()
    }
}

fun DrawScope.drawGraph(g: GraphData, color: Color, paceColor: Color, paceOnFillColor: Color = paceColor) {
    val w = size.width
    val h = size.height
    val span = (g.to - g.from).coerceAtLeast(1L).toFloat()
    val range = (g.max - g.min).takeIf { it > 0f } ?: 1f
    fun x(t: Long) = (t - g.from) / span * w
    fun y(v: Float) = h - ((v - g.min) / range).coerceIn(0f, 1f) * h * (1f - HEADROOM)

    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 6.dp.toPx()))
    fun drawPace(c: Color) {
        g.pace?.let { (a, b) ->
            drawLine(c, Offset(0f, y(a)), Offset(w, y(b)), strokeWidth = 1.5.dp.toPx(), pathEffect = dash)
        }
    }

    drawPace(paceColor)
    val s = g.series
    if (s.isEmpty()) return
    val line = Path()
    for (i in 0 until s.size) {
        val px = x(s.t[i])
        val py = y(s.v[i])
        if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
    }
    // The last value holds until now.
    val end = x(minOf(g.now, g.to).coerceAtLeast(s.t[s.size - 1]))
    line.lineTo(end, y(s.v[s.size - 1]))
    // A single fresh sample is a dot, not an area.
    if (end - x(s.t[0]) < 1f) {
        drawCircle(color, 2.5.dp.toPx(), Offset(end, y(s.v[s.size - 1])))
        return
    }
    val area = Path().apply {
        addPath(line)
        lineTo(end, h)
        lineTo(x(s.t[0]), h)
        close()
    }
    drawPath(area, color)
    drawPath(line, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    if (g.pace != null) {
        clipPath(area) { drawPace(paceOnFillColor) }
    }
}

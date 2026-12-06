package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Fit-to-content pill options for simple multi-option picks (Display as, Style).
 * Shares the surface, highlight, and height of full-width tab-like Choice controls,
 * and wraps in balanced rows so no single orphan sits alone on the last line.
 */
@Composable
fun <T> OptionChips(
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    onPick: (T) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    BalancedFlowRow(modifier = modifier, horizontalGap = 8.dp, verticalGap = 8.dp) {
        options.forEach { (value, label) ->
            val sel = value == selected
            Box(
                Modifier
                    .heightIn(min = 40.dp)
                    .clip(CircleShape)
                    .background(if (sel) c.primary else c.surfaceContainerHighest)
                    .clickable { onPick(value) }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (sel) c.onPrimary else c.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * A wrapping row that distributes items evenly across the minimum number of lines needed,
 * avoiding a single orphan item on the last line whenever a balanced split fits.
 */
@Composable
fun BalancedFlowRow(
    modifier: Modifier = Modifier,
    horizontalGap: Dp = 8.dp,
    verticalGap: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val childConstraints = constraints.copy(minWidth = 0, minHeight = 0)
        val placeables = measurables.map { it.measure(childConstraints) }
        val n = placeables.size
        if (n == 0) return@Layout layout(constraints.minWidth, constraints.minHeight) {}

        val hGap = horizontalGap.roundToPx()
        val vGap = verticalGap.roundToPx()
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else Int.MAX_VALUE

        val pref = IntArray(n + 1)
        for (i in 0 until n) pref[i + 1] = pref[i] + placeables[i].width
        fun rowWidth(start: Int, end: Int): Int =
            (pref[end] - pref[start]) + (end - start - 1).coerceAtLeast(0) * hGap

        // Minimum rows required by a greedy pack.
        val greedy = mutableListOf<IntRange>()
        var rowStart = 0
        for (i in 1 until n) {
            if (rowWidth(rowStart, i + 1) > maxW) {
                greedy += rowStart until i
                rowStart = i
            }
        }
        greedy += rowStart until n

        val rows: List<IntRange> = if (greedy.size <= 1) {
            greedy
        } else {
            val rCount = greedy.size
            val idealCount = n.toFloat() / rCount
            val idealWidth = (pref[n] + (n - rCount) * hGap).toFloat() / rCount
            val normW = maxW.coerceAtLeast(1).toFloat()

            val dp = Array(rCount + 1) { FloatArray(n + 1) { Float.POSITIVE_INFINITY } }
            val prev = Array(rCount + 1) { IntArray(n + 1) { -1 } }
            dp[0][0] = 0f

            for (r in 1..rCount) {
                for (end in r..n) {
                    var best = Float.POSITIVE_INFINITY
                    var bestStart = -1
                    for (start in (r - 1) until end) {
                        val base = dp[r - 1][start]
                        if (base.isInfinite()) continue
                        val cnt = end - start
                        val rw = rowWidth(start, end)
                        if (cnt > 1 && rw > maxW) continue

                        val orphanPenalty = if (cnt == 1 && n > rCount) 1_000_000_000f else 0f
                        val dc = cnt - idealCount
                        val dw = (rw - idealWidth) / normW
                        // Prefer balanced item counts, balanced widths, and earlier rows >= later rows (e.g. 3+2 over 2+3).
                        val cost = base + orphanPenalty + dc * dc * 10_000f + dw * dw * 1_000f + r * cnt * 5f
                        if (cost < best) {
                            best = cost
                            bestStart = start
                        }
                    }
                    dp[r][end] = best
                    prev[r][end] = bestStart
                }
            }

            if (dp[rCount][n].isInfinite()) {
                greedy
            } else {
                val out = ArrayDeque<IntRange>()
                var cur = n
                for (r in rCount downTo 1) {
                    val start = prev[r][cur]
                    out.addFirst(start until cur)
                    cur = start
                }
                out.toList()
            }
        }

        val rowHeights = rows.map { range -> range.maxOf { placeables[it].height } }
        val totalW = rows.maxOf { rowWidth(it.first, it.last + 1) }
            .coerceIn(constraints.minWidth, constraints.maxWidth)
        val totalH = (rowHeights.sum() + (rows.size - 1).coerceAtLeast(0) * vGap)
            .coerceIn(constraints.minHeight, constraints.maxHeight)

        layout(totalW, totalH) {
            var y = 0
            rows.forEachIndexed { rIdx, range ->
                val rh = rowHeights[rIdx]
                var x = 0
                for (i in range) {
                    val p = placeables[i]
                    p.placeRelative(x, y + (rh - p.height) / 2)
                    x += p.width + hGap
                }
                y += rh + vGap
            }
        }
    }
}

/**
 * Column count for a fixed-size grid (such as color swatches) that uses the fewest rows
 * within [maxCols] while balancing rows so no single orphan sits alone on the last row.
 */
fun balancedGridColumns(count: Int, maxCols: Int): Int {
    if (count <= 0) return 1
    val cap = maxCols.coerceAtLeast(1)
    val rows = (count + cap - 1) / cap
    return (count + rows - 1) / rows
}

/**
 * Lays out [items] in evenly aligned rows with no single orphan on the last row.
 */
@Composable
fun <T> BalancedSwatchGrid(
    items: List<T>,
    preferredSize: Dp,
    minSize: Dp = 36.dp,
    gap: Dp = 8.dp,
    maxCols: Int = 7,
    modifier: Modifier = Modifier,
    item: @Composable (entry: T, size: Dp) -> Unit,
) {
    if (items.isEmpty()) return
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val maxFit = ((maxWidth + gap) / (minSize + gap)).toInt().coerceIn(1, maxCols)
        val cols = balancedGridColumns(items.size, maxFit)
        val size = ((maxWidth - gap * (cols - 1)) / cols).coerceAtMost(preferredSize)
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            items.chunked(cols).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                    row.forEach { entry -> item(entry, size) }
                }
            }
        }
    }
}

package dev.ryly.deck.ui.common

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Moved unchanged from app/ (Scale.kt). edgeFor stays there, with UiScale.

/**
 * Screen-edge margins. A margin is the same size on screen at any UI scale (only the content
 * between the margins zooms), and on a screen that isn't the box's shape ([UiScale]) the extra
 * room is added to it, so Home, All apps, Gallery, Settings and the wizard keep their content
 * inside the box. Backgrounds, and anything that scrolls, still run to the screen's edges.
 *
 * [x] and [y] are the room around the box; [k] turns a margin at 100% into dp at this scale.
 */
@Immutable
data class Edge(val x: Dp = 0.dp, val y: Dp = 0.dp, val k: Float = 1f) {
    /** A left or right margin that is [d] at 100%. */
    fun h(d: Dp) = d * k + x

    /** A top or bottom margin that is [d] at 100%. */
    fun v(d: Dp) = d * k + y

    /** [d] at 100%, the same size on screen at any scale, without the room around the box. */
    fun fixed(d: Dp) = d * k
}

val LocalEdge = compositionLocalOf { Edge() }

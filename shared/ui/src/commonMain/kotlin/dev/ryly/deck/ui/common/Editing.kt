package dev.ryly.deck.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.supportsTone
import dev.ryly.deck.res.*

/** Sizes and timings shared by the deck's edit mode and the desktop editor. */
object EditSpec {
    /** Widget corner radius on the grid. */
    val CORNER = 28.dp
    /** Holding a dragged widget this close to the screen edge flips to the next page... */
    val FLIP_EDGE = 56.dp
    /** ...after this long... */
    const val FLIP_DELAY_MS = 550L
    /** ...taking this long to scroll over. */
    const val FLIP_ANIM_MS = 700
    /** Width of the tab that shows which page a held widget would flip to. */
    val FLIP_TAB = 40.dp
    /** Positions animate in cell units; stop the spring when it's this close. */
    val CELL_THRESHOLD = Offset(0.002f, 0.002f)
}

/** A widget with no background of its own (a flat tone). */
val Widget.isFlat get() = visual.supportsTone() && tone == Tone.FLAT

/** A widget lifted off the grid, following the pointer: shadow, focus ring, slightly enlarged. */
@Composable
fun LiftedWidget(
    env: WidgetEnv,
    w: Widget,
    grid: DeckGrid,
    modifier: Modifier = Modifier,
    lifted: Boolean = true,
    fade: Float = 1f,
    topLeft: () -> Offset,
) {
    val alpha by animateFloatAsState(fade, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fade")
    val d = LocalDensity.current
    val shape = RoundedCornerShape(EditSpec.CORNER)
    Box(
        Modifier
            .offset { topLeft().round() }
            .size(with(d) { grid.span(w.w).toDp() }, with(d) { grid.span(w.h).toDp() })
            .zIndex(2f)
            .graphicsLayer {
                if (lifted) { scaleX = 1.03f; scaleY = 1.03f }
                this.alpha = alpha
            }
            .dropShadow(shape, Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.6f)))
            .ring(1f, focusBrush(), shape, gap = 6.dp, width = 4.dp)
            .then(if (w.isFlat) Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainer) else Modifier)
            .then(modifier),
    ) { WidgetContent(env, w, enabled = false) }
}

/**
 * The neighboring page a held widget is about to flip to, peeking in from the screen edge on side
 * [dir] (-1 left, 1 right) in that page's [scheme]: square on the outside, rounded on the inside,
 * with an arrow centered in the grid's side margin. [widthPx] is the deck screen's width.
 */
@Composable
fun BoxScope.FlipTab(dir: Int, visible: Boolean, grid: DeckGrid, widthPx: Float, scheme: ColorScheme) {
    val d = LocalDensity.current
    val motion = MaterialTheme.motionScheme
    val ih = with(d) { grid.span(grid.rows).toDp() }
    val iy = with(d) { grid.origin.y.toDp() }
    val margin: Dp = with(d) { if (dir < 0) grid.origin.x.toDp() else (widthPx - grid.origin.x - grid.span(grid.cols)).toDp() }
    val gutter = ((margin - EditSpec.FLIP_TAB) / 2).coerceAtLeast(6.dp)
    val corner = 20.dp
    AnimatedVisibility(
        visible,
        modifier = Modifier
            .align(if (dir < 0) Alignment.TopStart else Alignment.TopEnd)
            .offset(y = iy)
            // Above the held widget, including its floating copy (LiftedWidget, z 2).
            .zIndex(3f),
        enter = fadeIn(motion.defaultEffectsSpec()) + slideInHorizontally(motion.defaultEffectsSpec()) { it * dir },
        exit = fadeOut(motion.fastEffectsSpec()) + slideOutHorizontally(motion.fastEffectsSpec()) { it * dir },
    ) {
        Box(
            Modifier
                .size(gutter + EditSpec.FLIP_TAB, ih)
                .clip(
                    if (dir < 0) RoundedCornerShape(topEnd = corner, bottomEnd = corner)
                    else RoundedCornerShape(topStart = corner, bottomStart = corner),
                )
                .background(scheme.primaryContainer),
            contentAlignment = if (dir < 0) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(Modifier.width(EditSpec.FLIP_TAB), contentAlignment = Alignment.Center) {
                Ico(
                    if (dir < 0) Res.drawable.ic_g_chevron_left else Res.drawable.ic_chevron_right,
                    tint = scheme.onPrimaryContainer, size = 32.dp,
                )
            }
        }
    }
}

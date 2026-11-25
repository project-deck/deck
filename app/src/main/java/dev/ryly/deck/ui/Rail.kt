package dev.ryly.deck.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.ui.common.innerFocusRing
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.abs

// A rail: the vertical list of tabs (Settings) or sources (Add widget) beside a scrolling page.
// An entry can open to list its page's groups, which grow out of it while the rail scrolls them
// into view.

/** A rail's scroll, and its visible box, which an opening entry scrolls its links into. */
internal class RailState(val scroll: ScrollState, val margin: Dp) {
    var viewport: LayoutCoordinates? = null
}

@Composable
internal fun rememberRailState(margin: Dp = 28.dp): RailState {
    val scroll = rememberScrollState()
    return remember(scroll, margin) { RailState(scroll, margin) }
}

/** The rail's scrolling box. Put the rail's padding after it. */
internal fun Modifier.rail(state: RailState): Modifier = onPlaced { state.viewport = it }.verticalScroll(state.scroll)

/** NavItem's height, and the gap a rail leaves between entries: room kept for the next entry. */
private val ENTRY = 56.dp
private val ENTRY_GAP = 6.dp

/**
 * One entry in a rail, and, while [open], its [links] under it (two or more; one needs no list).
 * Opening grows the links out of the entry and scrolls the rail to show them and the next entry,
 * as long as the entry itself stays in view.
 */
@Composable
internal fun RailEntry(
    rail: RailState,
    icon: DrawableResource,
    label: String,
    selected: Boolean,
    open: Boolean,
    links: List<String>,
    current: String?,
    modifier: Modifier = Modifier,
    selectOnFocus: Boolean = true,
    onFocusSelect: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    linkModifier: (String) -> Modifier = { Modifier },
    onLinkFocus: ((String) -> Unit)? = null,
    onLink: (String) -> Unit,
    onClick: () -> Unit,
) {
    // Keep the last list while it closes: the page that listed its groups may already be gone.
    val kept = remember { arrayOf(emptyList<String>()) }
    if (links.size > 1) kept[0] = links
    val shown = open && links.size > 1
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    Column(Modifier.onPlaced { coords[0] = it }) {
        NavItem(icon, label, selected, modifier, selectOnFocus, trailing, onFocusSelect, onClick)
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<androidx.compose.ui.unit.IntSize>()
        val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        AnimatedVisibility(
            shown,
            enter = expandVertically(spatial, expandFrom = Alignment.Top) + fadeIn(effects),
            exit = shrinkVertically(spatial, shrinkTowards = Alignment.Top) + fadeOut(effects),
        ) {
            Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                kept[0].forEach { title ->
                    // Closing links are clipped, not moved: their bounds still reach below this
                    // entry, where Down would find them and lose focus once they're gone.
                    RailLink(
                        title, current == title,
                        linkModifier(title).focusProperties { canFocus = shown },
                        onFocus = onLinkFocus?.let { f -> { f(title) } },
                    ) { onLink(title) }
                }
            }
        }
    }
    FollowOpening(rail, shown) { coords[0] }
}

/**
 * While an entry opens, scrolls the rail a little each frame toward showing all of it and the
 * next entry below it, without scrolling the entry's own top out of view. Following the growing
 * size frame by frame keeps the scroll as smooth as the growth.
 */
@Composable
private fun FollowOpening(rail: RailState, open: Boolean, entry: () -> LayoutCoordinates?) {
    val density = LocalDensity.current
    val find by rememberUpdatedState(entry)
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        val margin = with(density) { rail.margin.toPx() }
        val below = with(density) { (ENTRY_GAP + ENTRY).toPx() }
        val start = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val vp = rail.viewport?.takeIf { it.isAttached }
            val me = find()?.takeIf { it.isAttached }
            var d = 0f
            if (vp != null && me != null) {
                val top = vp.localPositionOf(me, Offset.Zero).y
                val bottom = top + me.size.height + below
                d = (bottom - (vp.size.height - margin)).coerceAtLeast(0f).coerceAtMost(top - margin)
                if (top < margin) d = top - margin
                if (abs(d) > 0.5f) rail.scroll.dispatchRawDelta(d * 0.3f)
            }
            val ms = (now - start) / 1_000_000
            if ((ms > 600 && abs(d) < 1f) || ms > 1500) break
        }
    }
}

/** A group under an entry in a rail, lined up with the names above it. */
@Composable
internal fun RailLink(
    text: String,
    current: Boolean,
    modifier: Modifier = Modifier,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val bg by animateColorAsState(if (focused) c.surfaceContainerHigh else Color.Transparent, fade, label = "bg")
    val fg by animateColorAsState(if (current) c.primary else c.onSurfaceVariant, fade, label = "fg")
    val focus by rememberUpdatedState(onFocus)
    LaunchedEffect(focused) { if (focused) focus?.invoke() }
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        // Lines up with the names above (NavItem: 20 + 24 icon + 16).
        modifier = modifier.fillMaxWidth().height(36.dp).clip(CircleShape).background(bg)
            .innerFocusRing(focused, CircleShape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(start = 60.dp, end = 16.dp).wrapContentHeight(Alignment.CenterVertically),
    )
}

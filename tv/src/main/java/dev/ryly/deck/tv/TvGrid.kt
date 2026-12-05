package dev.ryly.deck.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.DisposableEffect
import dev.ryly.deck.res.ic_apps
import dev.ryly.deck.ui.common.LocalFocusLayer
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import dev.ryly.deck.res.Res
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.focusRing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The TV-safe margins: nothing important goes closer to the screen's edge. */
val SIDE = 48.dp
val TOP = 27.dp

/** Where the grid's first row starts, under the top bar. */
val GRID_TOP = 112.dp

const val COLUMNS = 4
val GAP = 16.dp
/** Room kept under the focused row, so part of the next one shows. */
private val AHEAD = 64.dp
val TILE_SHAPE = RoundedCornerShape(16.dp)
/** Recommendation cards are this much taller than a tile. */
private const val REC_SCALE = 1.35f

/** One place in a [TvGrid]. */
sealed interface Cell { val key: String }

class AppCell(val app: TvApp) : Cell {
    override val key get() = app.pkg
}

/** Home's All apps button, a full row. Once [open], it's the Hidden apps divider, and can't be focused. */
data class MoreCell(val open: Boolean) : Cell {
    override val key = MORE_KEY
}

/** Home's row of recommendations, a full row above the apps. Left and Right move along it. */
class RecsCell(val cards: List<RecCard>) : Cell {
    override val key = RECS_KEY
}

/** The grid's focusable cells by row, as d-pad moves see them (the divider isn't one). */
private class Rows(cells: List<Cell>) {
    val rows = ArrayList<List<Int>>()
    val rowOf = IntArray(cells.size) { -1 }
    val colOf = IntArray(cells.size)

    init {
        var row: MutableList<Int>? = null
        for ((i, cell) in cells.withIndex()) {
            if (cell is RecsCell) {
                row = null
                rowOf[i] = rows.size
                rows += listOf(i)
                continue
            }
            if (cell is MoreCell) {
                row = null
                if (!cell.open) { rowOf[i] = rows.size; rows += listOf(i) }
                continue
            }
            val r = row?.takeIf { it.size < COLUMNS } ?: ArrayList<Int>().also { rows += it; row = it }
            rowOf[i] = rows.lastIndex
            colOf[i] = r.size
            r += i
        }
    }
}

/**
 * Home's 4-column grid of 16:9 app tiles, under its row of recommendations, if it has one ([RecsCell]).
 * Up and Down stay in their column; Up from the first row calls [onTopEdge]. While a tile is [lifted], the d-pad carries it
 * ([onMoveLifted]) instead of moving focus. [entry] focuses the cell that last had focus (or the
 * first one), for coming back from outside the grid.
 *
 * It scrolls a whole row at a time: the focused row stays second from the top, so the row above
 * and the whole row below are always in view. Scrolls glide slowly ([Glide]): it's a big screen.
 */
@Composable
fun TvGrid(
    cells: List<Cell>,
    grid: LazyGridState,
    onClick: (Cell) -> Unit,
    onLongClick: (TvApp) -> Unit,
    modifier: Modifier = Modifier,
    onRecClick: (RecCard) -> Unit = {},
    onRecLongClick: (RecCard) -> Unit = {},
    recsReset: Int = 0,
    onRecFocused: (Int) -> Unit = {},
    recsGoTo: String? = null,
    onRecsGoneTo: () -> Unit = {},
    focusTarget: FocusTarget? = null,
    lifted: String? = null,
    onMoveLifted: (Int) -> Unit = {},
    onTopEdge: () -> Unit = {},
    onFocused: (String) -> Unit = {},
    entry: FocusRequester? = null,
) {
    val scope = rememberCoroutineScope()
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun req(key: String) = requesters.getOrPut(key) { FocusRequester() }
    val keys = cells.map { it.key }
    val currentKeys by rememberUpdatedState(keys)
    val nav = remember(cells) { Rows(cells) }
    val currentNav by rememberUpdatedState(nav)
    val first = keys.firstOrNull()
    val currentFirst by rememberUpdatedState(first)
    var lastFocused by remember { mutableStateOf<String?>(null) }
    // The cell with focus now; null while focus is outside the grid.
    val focusedKey = remember { arrayOfNulls<String>(1) }
    // Focus was last in the grid, not gone up to the top bar: a popup closing brings it back here.
    val inGrid = remember { booleanArrayOf(false) }
    val entryKey = lastFocused?.takeIf { it in keys && nav.rowOf[keys.indexOf(it)] >= 0 } ?: first
    // The column Up and Down keep to, past the full-width All apps row.
    val column = remember { intArrayOf(0) }
    val density = LocalDensity.current
    val glide = remember(grid) { Glide(grid, scope) }
    // Where the focused row's top goes, from the top of the screen: one row down from the grid's top.
    val pivot = remember { floatArrayOf(0f) }
    // The recommendations' height, taller than a row of tiles.
    val recsHeight = remember { intArrayOf(0) }
    val gap = with(density) { GAP.toPx() }

    /**
     * Glides the grid so the cell at [i] is on the pivot row, if it can scroll that way. Under the
     * recommendations, the pivot is under them instead, so they show in full.
     */
    fun glideTo(i: Int) = glide.by {
        val info = grid.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == i } ?: return@by 0f
        val above = currentNav.rows.getOrNull(currentNav.rowOf.getOrElse(i) { -1 } - 1)?.first()
        val to = if (above != null && currentKeys.getOrNull(above) == RECS_KEY) {
            with(density) { GRID_TOP.toPx() } + recsHeight[0] + gap
        } else pivot[0]
        item.offset.y - info.viewportStartOffset - to
    }

    /** Focuses the cell at [i]. [onlyVisible]: d-pad moves wait for the grid to catch up. */
    fun focusAt(i: Int, onlyVisible: Boolean = false): Boolean {
        val key = currentKeys.getOrNull(i) ?: return false
        val visible = grid.layoutInfo.visibleItemsInfo.any { it.index == i }
        if (visible && runCatching { req(key).requestFocus() }.getOrDefault(false)) return true
        if (onlyVisible) return false
        // Off screen: scroll so the row above it is at the top, then focus it.
        val row = currentNav.rowOf[i]
        val above = currentNav.rows.getOrNull(row - 1)?.first() ?: i
        scope.launch {
            grid.animateScrollToItem(above)
            withFrameNanos { }
            runCatching { req(key).requestFocus() }
        }
        return true
    }

    fun focusKey(key: String) = currentKeys.indexOf(key).takeIf { it >= 0 }?.let(::focusAt) ?: false

    // Reordered under focus (Recently opened, as DeckTV comes back): focus stays on its cell, so
    // Up and Down follow it to its new column, and the grid follows it to its new row.
    LaunchedEffect(nav) {
        val k = lastFocused ?: return@LaunchedEffect
        val i = keys.indexOf(k).takeIf { it >= 0 && nav.rowOf[it] >= 0 } ?: return@LaunchedEffect
        if (cells[i] !is MoreCell && cells[i] !is RecsCell) column[0] = nav.colOf[i]
        if (focusedKey[0] != k) return@LaunchedEffect
        withFrameNanos { }
        if (grid.layoutInfo.visibleItemsInfo.any { it.index == i }) glideTo(i)
        else grid.animateScrollToItem(nav.rows.getOrNull(nav.rowOf[i] - 1)?.first() ?: i)
    }

    // The recommendations went while focused (an app took its own down, or Settings turned them
    // off): focus goes to the first app. Not if focus had gone up to the Quick bar.
    LaunchedEffect(RECS_KEY in keys) {
        if (RECS_KEY in keys || lastFocused != RECS_KEY || !inGrid[0]) return@LaunchedEffect
        withFrameNanos { }
        first?.let(::focusKey)
    }

    // The first tile, once there is one; after that focus stays where the user left it.
    LaunchedEffect(first != null) {
        if (first == null) return@LaunchedEffect
        delay(50)
        runCatching { req(first).requestFocus() }
    }

    // A target goes once the grid has laid out the cells it might be after, and before a closing
    // popup's own focus handling (80 ms) can put focus somewhere else. Coming in from a popup,
    // focus goes to the target, or else back to the cell that had it (the screen's own focus
    // restorer would send it to the first cell). Focus landing on any other cell while a target
    // is [pending] goes straight on to the target.
    val layer = LocalFocusLayer.current
    val pending = remember { arrayOfNulls<String>(1) }
    DisposableEffect(layer) {
        // A cell that's gone since (the recommendations) sends focus to the first one.
        layer?.restoreFocus = {
            (pending[0] ?: lastFocused.takeIf { inGrid[0] }?.let { k -> k.takeIf { it in currentKeys } ?: currentFirst })
                ?.let(::focusKey) ?: false
        }
        onDispose { layer?.restoreFocus = null }
    }
    LaunchedEffect(focusTarget) {
        val t = focusTarget ?: return@LaunchedEffect
        pending[0] = t.key
        withFrameNanos { }
        focusKey(t.key)
        delay(1000)
        pending[0] = null
    }

    fun onKey(e: KeyEvent, i: Int): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        if (lifted != null && currentKeys[i] == lifted) {
            val d = when (e.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                Key.DirectionUp -> -COLUMNS
                Key.DirectionDown -> COLUMNS
                else -> return false
            }
            onMoveLifted(d)
            return true
        }
        val n = currentNav
        val r = n.rowOf[i]
        if (r < 0) return false
        // Into the recommendations, the first row, it scrolls up to them if it has to: they're
        // taller than a row, so the grid's glide may not have brought them into view.
        fun toRow(to: Int) = n.rows[to].let {
            val target = it[minOf(column[0], it.lastIndex)]
            focusAt(target, onlyVisible = currentKeys[target] != RECS_KEY)
        }
        return when (e.key) {
            Key.DirectionUp -> {
                if (r == 0) { inGrid[0] = false; onTopEdge() } else toRow(r - 1)
                true
            }
            Key.DirectionDown -> { if (r < n.rows.lastIndex) toRow(r + 1); true }
            // The recommendations move along themselves.
            Key.DirectionLeft -> currentKeys[i] != RECS_KEY && n.colOf[i] == 0
            Key.DirectionRight -> currentKeys[i] != RECS_KEY && n.colOf[i] == n.rows[r].lastIndex
            else -> false
        }
    }

    // A carried tile keeps itself on the pivot row as it moves.
    val liftedAt = lifted?.let(keys::indexOf) ?: -1
    LaunchedEffect(liftedAt) {
        if (liftedAt < 0) return@LaunchedEffect
        withFrameNanos { }
        glideTo(liftedAt)
    }

    BoxWithConstraints(modifier.fillMaxSize()) {
        val tileW = (maxWidth - SIDE * 2 - GAP * (COLUMNS - 1)) / COLUMNS
        val screenW = maxWidth
        pivot[0] = with(density) { (GRID_TOP + tileW * 9f / 16f + GAP).toPx() }
        val placement = MaterialTheme.motionScheme.defaultEffectsSpec<androidx.compose.ui.unit.IntOffset>()
        // Focus never scrolls the grid by itself: [glideTo] does, as focus moves.
        CompositionLocalProvider(LocalBringIntoViewSpec provides NoBringIntoView) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(COLUMNS),
                state = grid,
                contentPadding = PaddingValues(start = SIDE, end = SIDE, top = GRID_TOP, bottom = AHEAD),
                horizontalArrangement = Arrangement.spacedBy(GAP),
                verticalArrangement = Arrangement.spacedBy(GAP),
                // No focus restorer: it would send focus coming in from a popup back to the cell
                // that opened it, over the target. The Quick bar's Down uses [entry] instead.
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(
                    cells,
                    key = { _, cell -> cell.key },
                    span = { _, cell -> if (cell is AppCell) GridItemSpan(1) else GridItemSpan(maxLineSpan) },
                ) { i, cell ->
                    val key = cell.key
                    // The recommendations put these on the card focus goes back to, and the rest on the row.
                    val requesters = Modifier
                        .focusRequester(req(key))
                        .then(if (entry != null && key == entryKey) Modifier.focusRequester(entry) else Modifier)
                    val watch = Modifier
                        .onFocusChanged {
                            if (!it.hasFocus) {
                                if (focusedKey[0] == key) focusedKey[0] = null
                                return@onFocusChanged
                            }
                            focusedKey[0] = key
                            inGrid[0] = true
                            val waiting = pending[0]
                            if (waiting != null) {
                                pending[0] = null
                                if (waiting != key) {
                                    scope.launch { focusKey(waiting) }
                                    return@onFocusChanged
                                }
                            }
                            glideTo(i)
                            lastFocused = key
                            if (cell is AppCell) column[0] = currentNav.colOf.getOrElse(i) { 0 }
                            onFocused(key)
                        }
                        .onPreviewKeyEvent { onKey(it, i) }
                    val focus = requesters.then(watch)
                    val item = Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = placement)
                    when (cell) {
                        is RecsCell -> RecsRow(
                            cards = cell.cards,
                            cardHeight = tileW * 9f / 16f * REC_SCALE,
                            screenWidth = screenW,
                            modifier = item.then(watch).onSizeChanged { recsHeight[0] = it.height },
                            entry = requesters,
                            onClick = onRecClick,
                            onLongClick = onRecLongClick,
                            reset = recsReset,
                            onFocused = onRecFocused,
                            goTo = recsGoTo,
                            onGoneTo = onRecsGoneTo,
                        )
                        is MoreCell -> MoreRow(cell.open, { onClick(cell) }, item, focus)
                        is AppCell -> Tile(
                            app = cell.app,
                            lifted = lifted != null && key == lifted,
                            faded = lifted != null && key != lifted,
                            onClick = { onClick(cell) },
                            onLongClick = { onLongClick(cell.app) },
                            modifier = item.then(focus),
                        )
                    }
                }
            }
        }
    }
}

/**
 * The All apps button under Home's apps. Pressed, it turns into the Hidden apps divider over the
 * apps it shows, and can't be focused until they're hidden again (Back).
 */
@Composable
private fun MoreRow(open: Boolean, onClick: () -> Unit, modifier: Modifier, focus: Modifier) {
    val c = MaterialTheme.colorScheme
    val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val line by animateFloatAsState(if (open) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "line")
    Row(modifier.fillMaxWidth().height(MORE_HEIGHT), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(
            open,
            transitionSpec = { fadeIn(fast) togetherWith fadeOut(fast) using SizeTransform(clip = false) },
            contentAlignment = Alignment.CenterStart,
            label = "more",
        ) { isOpen ->
            if (isOpen) {
                Text("Hidden apps", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleMedium, color = c.onSurfaceVariant)
            } else {
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    focus
                        .focusRing(focused, CircleShape, gap = 3.dp)
                        .clip(CircleShape)
                        .background(if (focused) c.secondaryContainer else c.surfaceContainer)
                        .clickable(interaction, null, onClick = onClick)
                        .padding(start = 16.dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val tint = if (focused) c.onSecondaryContainer else c.onSurfaceVariant
                    Ico(Res.drawable.ic_apps, tint = tint, size = 22.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("All apps", style = MaterialTheme.typography.titleMedium, color = if (focused) c.onSecondaryContainer else c.onSurface)
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Box(Modifier.weight(1f).height(1.dp).graphicsLayer { alpha = line }.background(c.outlineVariant))
    }
}

private val MORE_HEIGHT = 56.dp

/** Turns off scrolling to whatever gets focus, so only [Glide] scrolls the grid. */
private val NoBringIntoView = object : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}

/**
 * Slow, smooth scrolling for a big screen (deck-design motion). A scroll that starts while one is
 * still moving carries on from its speed, so holding Down glides instead of stopping at each row.
 */
class Glide(private val grid: ScrollableState, private val scope: CoroutineScope) {
    /** Total distance glided so far; only differences matter. */
    private val anim = Animatable(0f)

    /** Scrolls by [distance], measured when the scroll starts. */
    fun by(distance: () -> Float) {
        scope.launch {
            val d = distance()
            if (abs(d) < 1f || (d > 0f && !grid.canScrollForward) || (d < 0f && !grid.canScrollBackward)) return@launch
            // From a standstill it eases in; mid-glide it carries on at the speed it had.
            val velocity = anim.velocity
            val spec = if (anim.isRunning && abs(velocity) > 1f) GLIDE_ON else GLIDE_START
            grid.scroll {
                var last = anim.value
                anim.animateTo(anim.value + d, spec, initialVelocity = velocity) {
                    scrollBy(value - last)
                    last = value
                }
            }
        }
    }
}

/** A glide from a standstill: eases in and out over 0.6 s, slow enough to follow on a TV. */
private val GLIDE_START = tween<Float>(600, easing = CubicBezierEasing(0.45f, 0f, 0.25f, 1f))

/** A glide that starts mid-glide, from its speed: no bounce, about half a second to settle. */
private val GLIDE_ON = spring<Float>(dampingRatio = 1f, stiffness = 100f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Tile(
    app: TvApp,
    lifted: Boolean,
    faded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(
        when { lifted -> 1.1f; pressed -> 0.95f; focused -> 1.05f; else -> 1f }, motion.fastSpatialSpec(), label = "scale",
    )
    val alpha by animateFloatAsState(if (faded) 0.4f else 1f, motion.defaultEffectsSpec(), label = "alpha")
    val lift by animateFloatAsState(if (lifted) 1f else 0f, motion.defaultEffectsSpec(), label = "lift")
    Box(
        modifier
            .zIndex(if (lifted) 1f else 0f)
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .graphicsLayer {
                scaleX = scale; scaleY = scale
                shadowElevation = 24.dp.toPx() * lift
                shape = TILE_SHAPE
            }
            .focusRing(focused, TILE_SHAPE, gap = 4.dp, width = 3.5.dp)
            .clip(TILE_SHAPE)
            .onKeyEvent {
                if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onLongClick(); true } else false
            }
            .combinedClickable(interaction, null, onClick = onClick, onLongClick = onLongClick),
    ) {
        Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
            TileArt(app, Modifier.fillMaxSize())
        }
    }
}

/**
 * An app's tile art: its banner, or its icon and name on a tile in the icon's color. Small
 * sizes (the options popup) show just the icon.
 */
@Composable
fun TileArt(app: TvApp, modifier: Modifier) {
    val banner = app.banner
    if (banner != null) {
        Image(banner, null, modifier, contentScale = ContentScale.Crop)
        return
    }
    val (container, content) = tileColors(app.seed)
    BoxWithConstraints(modifier.background(container), contentAlignment = Alignment.Center) {
        val icon = app.icon
        if (maxWidth < 150.dp) {
            if (icon != null) Image(icon, null, Modifier.size(maxHeight * 0.7f))
            return@BoxWithConstraints
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Image(icon, null, Modifier.size(ICON_SIZE))
                Spacer(Modifier.width(12.dp))
            }
            Text(
                app.label, style = MaterialTheme.typography.titleSmall, color = content,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private val ICON_SIZE: Dp = 52.dp

/** A dim container and its content color in the icon's hue. Gray icons stay gray. */
@Composable
fun tileColors(seed: Int): Pair<Color, Color> = remember(seed) {
    val hct = Hct.fromInt(seed)
    val p = TonalPalette.fromHueAndChroma(hct.hue, hct.chroma.coerceAtMost(48.0))
    Color(p.tone(25)) to Color(p.tone(90))
}

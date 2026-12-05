package dev.ryly.deck.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.ui.common.focusRing

/**
 * Home's row of recommendations, over the full width of the screen. Cards are all one height,
 * as wide as their art. The focused card stays at the start of the row, as the grid keeps its
 * focused row in one place, and its app and title show above the row.
 *
 * Left and Right glide the row to the next card right away, even one off screen: every card's
 * width is known from its art, so the row knows where each one is without laying it out. Focus
 * follows once the card is on screen, so holding either key moves at the same speed.
 *
 * [entry] goes on the card focus comes back to (the last one focused), for the grid's moves into it.
 * [goTo] is a card's key: it becomes that one and is focused (back from the Recommendations screen saver),
 * then [onGoneTo].
 */
@Composable
fun RecsRow(
    cards: List<RecCard>,
    cardHeight: Dp,
    screenWidth: Dp,
    modifier: Modifier,
    entry: Modifier,
    onClick: (RecCard) -> Unit,
    onLongClick: (RecCard) -> Unit,
    reset: Int,
    onFocused: (Int) -> Unit,
    goTo: String? = null,
    onGoneTo: () -> Unit = {},
) {
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val glide = remember(list) { Glide(list, scope) }
    val density = LocalDensity.current
    val side = with(density) { SIDE.toPx() }
    var current by remember { mutableStateOf(cards.firstOrNull()?.rec?.key) }
    var lastIndex by remember { mutableStateOf(0) }
    var rowFocused by remember { mutableStateOf(false) }
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun req(key: String) = requesters.getOrPut(key) { FocusRequester() }
    // The card focus comes back to: the one asked for, the last one focused, or the one that took its place.
    // The one asked for counts from the start, so the grid's focus move into the row lands on it.
    val at = cards.indexOfFirst { it.rec.key == (goTo ?: current) }.takeIf { it >= 0 } ?: lastIndex.coerceAtMost(cards.lastIndex)
    val currentCards by rememberUpdatedState(cards)
    // Where each card starts along the row, in px, as the row lays them out (rounded the same way).
    val starts = remember(cards, cardHeight, density) {
        with(density) {
            val gap = CARD_GAP.roundToPx()
            var x = 0
            IntArray(cards.size) { k -> x.also { x += cardWidth(cards[k], cardHeight).roundToPx() + gap } }
        }
    }
    val currentStarts by rememberUpdatedState(starts)
    // The card Left and Right are heading to; focus catches up once it's on screen. -1: none.
    val heading = remember { intArrayOf(-1) }

    /** Glides the row so the card at [i] starts where the first card does. */
    fun glideTo(i: Int) = glide.by {
        val s = currentStarts
        val first = list.firstVisibleItemIndex
        if (i !in s.indices || first !in s.indices) return@by 0f
        (s[i] - (s[first] + list.firstVisibleItemScrollOffset)).toFloat()
    }

    fun focusIfShown(i: Int) {
        val key = currentCards.getOrNull(i)?.rec?.key ?: return
        if (list.layoutInfo.visibleItemsInfo.any { it.index == i }) runCatching { req(key).requestFocus() }
    }

    /** Left or Right from the card at [i] (or further on, if it's still heading there). Always handled. */
    fun step(i: Int, by: Int): Boolean {
        val to = (if (heading[0] >= 0) heading[0] else i) + by
        if (to !in currentCards.indices) return true
        heading[0] = to
        glideTo(to)
        focusIfShown(to)
        return true
    }

    // Back to the first card (new cards, back from an app, the Home button), forgetting where it was.
    LaunchedEffect(reset) {
        current = currentCards.firstOrNull()?.rec?.key
        lastIndex = 0
        heading[0] = -1
        list.scrollToItem(0)
    }

    // To one card: on screen, and focused once it's laid out. The grid's own move into the row
    // (TvState.focus) lands on it too, as it's [at].
    LaunchedEffect(goTo) {
        val key = goTo ?: return@LaunchedEffect
        // Cleared at the end, not first: clearing it restarts this effect.
        try {
            val i = currentCards.indexOfFirst { it.rec.key == key }.takeIf { it >= 0 } ?: return@LaunchedEffect
            current = key
            lastIndex = i
            heading[0] = -1
            list.scrollToItem(i)
            snapshotFlow { list.layoutInfo.visibleItemsInfo.any { it.index == i } }.first { it }
            withFrameNanos { }
            runCatching { req(key).requestFocus() }
        } finally {
            onGoneTo()
        }
    }

    // Changed under focus (the user hid an app's): the row follows the focused card.
    LaunchedEffect(starts) {
        if (rowFocused && heading[0] < 0 && at >= 0) glideTo(at)
    }

    // Focus follows the row to the card it's heading to, once that's on screen.
    LaunchedEffect(list) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.map { it.index } }.collect { shown ->
            val to = heading[0]
            if (to >= 0 && to in shown) focusIfShown(to)
        }
    }

    // Focus comes back to the card it left, which has to be laid out to take it: keep it on screen.
    LaunchedEffect(rowFocused, at) {
        if (rowFocused || at < 0) return@LaunchedEffect
        if (list.layoutInfo.visibleItemsInfo.none { it.index == at }) list.scrollToItem(at)
    }

    Column(
        modifier
            // Up closer to the Quick bar, and further from the apps below than the grid's gap, so
            // the row sits evenly between them.
            .layout { measurable, constraints ->
                val p = measurable.measure(constraints)
                val up = UP.roundToPx()
                layout(p.width, p.height - up + (BOTTOM_GAP - GAP).roundToPx()) { p.place(0, -up) }
            }
            .fillMaxWidth()
            .onFocusChanged {
                rowFocused = it.hasFocus
                if (!it.hasFocus) heading[0] = -1
            }
            .focusGroup(),
    ) {
        RecInfo(cards.getOrNull(at)?.takeIf { rowFocused })
        LazyRow(
            state = list,
            contentPadding = PaddingValues(horizontal = SIDE, vertical = RING_ROOM),
            horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
            // From one edge of the screen to the other, past the grid's margins, and with room for
            // the focus ring above and below that doesn't count in the grid's layout.
            modifier = Modifier.layout { measurable, constraints ->
                val room = RING_ROOM.roundToPx()
                val h = cardHeight.roundToPx()
                val p = measurable.measure(Constraints.fixed(screenWidth.roundToPx(), h + room * 2))
                layout(constraints.maxWidth, h) { p.place(-SIDE.roundToPx(), -room) }
            },
        ) {
            itemsIndexed(cards, key = { _, c -> c.rec.key }) { i, card ->
                RecCardView(
                    card = card,
                    height = cardHeight,
                    onStep = { by -> step(i, by) },
                    modifier = (if (i == at) entry else Modifier).focusRequester(req(card.rec.key)).onFocusChanged {
                        if (!it.isFocused) return@onFocusChanged
                        current = card.rec.key
                        lastIndex = i
                        onFocused(i)
                        // Arriving where Left or Right were heading, the row is already gliding there.
                        if (heading[0] == i) heading[0] = -1 else if (heading[0] < 0) glideTo(i)
                    },
                    onClick = { onClick(card) },
                    onLongClick = { onLongClick(card) },
                )
            }
        }
    }
}

/** The focused card's app, title and episode, above the row. */
@Composable
private fun RecInfo(card: RecCard?) {
    val c = MaterialTheme.colorScheme
    val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    AnimatedContent(
        card,
        // Only a fade, in place: the default size change slid the first title in from the middle.
        transitionSpec = { (fadeIn(fast) togetherWith fadeOut(fast)).using(null) },
        contentAlignment = Alignment.CenterStart,
        contentKey = { it?.rec?.key },
        label = "recInfo",
        modifier = Modifier.fillMaxWidth().padding(bottom = INFO_GAP).height(INFO_HEIGHT),
    ) { shown ->
        if (shown == null) return@AnimatedContent
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            shown.app.icon?.let { Image(it, null, Modifier.size(22.dp)) }
            Spacer(Modifier.width(10.dp))
            // One line of text, so the title and subtitle share the width and only the end is cut,
            // rather than each getting half the row.
            val sub = MaterialTheme.typography.bodyLarge
            Text(
                buildAnnotatedString {
                    append(shown.rec.title)
                    shown.rec.subtitle?.let {
                        withStyle(sub.toSpanStyle().copy(color = c.onSurfaceVariant)) { append("  ·  $it") }
                    }
                },
                style = MaterialTheme.typography.titleMedium, color = c.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecCardView(
    card: RecCard,
    height: Dp,
    onStep: (Int) -> Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when { pressed -> 0.95f; focused -> 1.05f; else -> 1f }, MaterialTheme.motionScheme.fastSpatialSpec(), label = "scale",
    )
    val width = cardWidth(card, height)
    Box(
        modifier
            .size(width, height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(focused, TILE_SHAPE, gap = 4.dp, width = 3.5.dp)
            .clip(TILE_SHAPE)
            .onPreviewKeyEvent {
                if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> onStep(-1)
                    Key.DirectionRight -> onStep(1)
                    else -> false
                }
            }
            .onKeyEvent {
                if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onLongClick(); true } else false
            }
            .combinedClickable(interaction, null, onClick = onClick, onLongClick = onLongClick),
    ) {
        RecArt(card, width, height)
        card.rec.progress?.let { Progress(it, Modifier.align(Alignment.BottomCenter)) }
    }
}

/** The card's art, faded in once it loads. Without art, or if it won't load, its title on the app's color. */
@Composable
private fun RecArt(card: RecCard, width: Dp, height: Dp) {
    val (container, content) = tileColors(card.app.seed)
    val px = with(LocalDensity.current) { width.roundToPx() to height.roundToPx() }
    val image = rememberRecImage(card.rec.image, px.first, px.second)
    val shown by animateFloatAsState(if (image?.getOrNull() != null) 1f else 0f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "art")
    Box(Modifier.fillMaxSize().background(container)) {
        if (card.rec.image == null || image?.isFailure == true) {
            Text(
                card.rec.title, style = MaterialTheme.typography.titleSmall, color = content,
                maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
        image?.getOrNull()?.let {
            Image(it, null, Modifier.fillMaxSize().graphicsLayer { alpha = shown }, contentScale = ContentScale.Crop)
        }
    }
}

/** How far it's been watched, along the bottom of the card. */
@Composable
private fun Progress(progress: Float, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.3f)),
    ) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(c.primary))
    }
}

/** A card's width: its art's shape, within limits. */
private fun cardWidth(card: RecCard, height: Dp) = height * card.rec.aspect.coerceIn(MIN_ASPECT, MAX_ASPECT)

/** How far the row starts above the grid's top, toward the Quick bar. */
private val UP = 12.dp
/** Under the row, to the apps. */
private val BOTTOM_GAP = 26.dp

/** Room for the focus ring and a focused card's scale, above and below the cards. */
private val RING_ROOM = 12.dp
/** Wider than the grid's gap: a bigger card grows more when focused, and its ring would touch the next. */
private val CARD_GAP = 22.dp
/** Past the focus ring, which reaches about 10 dp above a focused card. */
private val INFO_GAP = 16.dp
private val INFO_HEIGHT = 28.dp
/** Narrowest and widest a card gets: a movie poster, and a little wider than 16:9. */
private const val MIN_ASPECT = 0.66f
private const val MAX_ASPECT = 2f

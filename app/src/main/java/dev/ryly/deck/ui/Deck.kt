package dev.ryly.deck.ui

import dev.ryly.deck.data.PageDotsMode

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.util.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.compose.ui.zIndex
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.HoldToEdit
import dev.ryly.deck.Panel
import dev.ryly.deck.SettingsSection
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import kotlin.math.floor
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Plan
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.minH
import dev.ryly.deck.data.minW
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.input.pointer.PointerEventPass
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

// Grid spacing is shared with the desktop editor (DeckSpacing / DeckGrid in shared/ui).
private val SIDE_PAD = DeckSpacing.SIDE_PAD
private val BOTTOM_PAD = DeckSpacing.BOTTOM_PAD
private val BOTTOM_PAD_EDIT = DeckSpacing.BOTTOM_PAD_EDIT

// Page-flip timing, corner radius and cell threshold are shared with the desktop editor (EditSpec).
private val FLIP_EDGE = EditSpec.FLIP_EDGE
private const val FLIP_DELAY_MS = EditSpec.FLIP_DELAY_MS
private const val FLIP_ANIM_MS = EditSpec.FLIP_ANIM_MS
/** Dropping a widget this close to the bottom of the screen removes it. */
private val REMOVE_ZONE = 110.dp

/** Downward swipes needed inside the deck to surface the "Go home" fail-safe button. */
private const val HOME_SWIPE_TRIES = 3
private val HOME_SWIPE_MIN = 64.dp
private const val HOME_SWIPE_WINDOW_MS = 4_000L
private const val GO_HOME_HIDE_MS = 4_000L

private typealias Grid = DeckGrid

/** A widget being moved (or the pending widget in overflow mode). Positions are deck-screen px. */
private class MoveDrag(val widget: Widget, val grab: Offset, start: Offset) {
    var pointer by mutableStateOf(start)
    val topLeft: Offset get() = pointer - grab
}

@Composable
fun DeckScreen(vm: MainViewModel) {
    val layout = vm.layout
    val pager = rememberPagerState(initialPage = vm.deckPage) { vm.layout.pages }
    val fling = PagerDefaults.flingBehavior(pager)
    val scope = rememberCoroutineScope()
    var move by remember { mutableStateOf<MoveDrag?>(null) }
    var resize by remember { mutableStateOf<Widget?>(null) }
    var resizing by remember { mutableStateOf(false) }
    LaunchedEffect(vm.editing) { if (!vm.editing) { resize = null; resizing = false } }
    // Moving a page swaps it with its neighbor; the view jumps along with it instead of scrolling.
    var jump by remember { mutableStateOf(false) }
    // Where a widget was dropped from a drag, so it settles from there into its new spot.
    var dropFrom by remember { mutableStateOf<Pair<Long, Offset>?>(null) }
    val screen = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val toScreen: (LayoutCoordinates, Offset) -> Offset? = remember {
        { c, p -> screen[0]?.takeIf { it.isAttached && c.isAttached }?.localPositionOf(c, p) }
    }

    val pagerDragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(pagerDragged) {
        if (pagerDragged && vm.layout.pages > 1) vm.editingWidget = null
    }
    LaunchedEffect(vm.deckPage) {
        if (vm.deckPage in 0 until pager.pageCount && pager.currentPage != vm.deckPage) {
            if (jump) pager.scrollToPage(vm.deckPage) else pager.animateScrollToPage(vm.deckPage)
        }
        jump = false
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            if (page < vm.layout.pages) {
                vm.deckPage = page
                if (vm.layout.widgets.find { it.id == vm.editingWidget }?.let { it.page != page } == true) {
                    vm.editingWidget = null
                }
            }
        }
    }
    LaunchedEffect(dropFrom) { if (dropFrom != null) { delay(1000); dropFrom = null } }

    // Without Home, Deck mode is the first screen, so Back from it goes to the activity.
    BackHandler(enabled = vm.editingWidget != null || vm.pending != null || vm.editing || vm.settings.useHome) {
        when {
            vm.editingWidget != null -> vm.editingWidget = null
            vm.pending != null -> vm.cancelPending()
            vm.editing -> vm.editing = false
            else -> vm.goHome()
        }
    }

    // Burn-in protection: nudge everything by a few dp once a minute.
    val shift by produceState(IntOffset.Zero, vm.settings.pixelShift) {
        value = IntOffset.Zero
        if (!vm.settings.pixelShift) return@produceState
        while (true) {
            delay(60_000)
            value = IntOffset(Random.nextInt(-3, 4), Random.nextInt(-3, 4))
        }
    }

    // Edit mode makes room for the toolbar by shrinking the grid. The grid snaps to its new size
    // and the switch is animated as a transform of the pages, so no widget is laid out per frame.
    val editT = animateFloatAsState(if (vm.editing) 1f else 0f, tween(220), label = "pad")
    val editingWidget = layout.widgets.find { it.id == vm.editingWidget }
    // Sidebar opens on the side away from the widget so edits stay visible.
    val sidebarLeft = editingWidget != null && editingWidget.x + editingWidget.w / 2f >= layout.cols / 2f
    val d = LocalDensity.current

    // Fail-safe: a few downward swipes in a row (outside edit mode) show a floating Go home button.
    var goHome by remember { mutableStateOf(false) }
    LaunchedEffect(goHome) { if (goHome) { delay(GO_HOME_HIDE_MS); goHome = false } }
    val homeSwipes = remember { ArrayDeque<Long>() }
    /** Set once endMove exists; run after every gesture the deck sees ends (see the fail-safe below). */
    val afterGesture = remember { arrayOfNulls<() -> Unit>(1) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPlaced { screen[0] = it }
            .pointerInput(Unit) {
                // Watches every gesture before the widgets see it (sliders consume drags), and
                // never consumes anything itself.
                val min = HOME_SWIPE_MIN.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var end = down.position
                    while (true) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        end = ch.position
                        if (!ch.pressed) break
                    }
                    afterGesture[0]?.invoke()
                    val dv = end - down.position
                    if (vm.editing || dv.y < min || abs(dv.x) >= dv.y) {
                        homeSwipes.clear()
                        return@awaitEachGesture
                    }
                    val now = SystemClock.uptimeMillis()
                    homeSwipes.addLast(now)
                    while (now - homeSwipes.first() > HOME_SWIPE_WINDOW_MS) homeSwipes.removeFirst()
                    if (homeSwipes.size >= HOME_SWIPE_TRIES) {
                        homeSwipes.clear()
                        if (vm.settings.useHome) goHome = true else vm.notifyHomeDisabled()
                    }
                }
            },
    ) {
        // A camera hole on a phone's short edge: keep the grid clear of it, the same on both sides so it stays centered.
        val cutout = androidx.compose.foundation.layout.WindowInsets.displayCutout
        val cut = maxOf(cutout.getLeft(d, androidx.compose.ui.unit.LayoutDirection.Ltr), cutout.getRight(d, androidx.compose.ui.unit.LayoutDirection.Ltr)).toFloat()
        fun gridFor(pad: Dp) = with(d) {
            DeckGrid.compute(d, maxWidth.toPx() - 2 * cut, maxHeight.toPx(), layout.cols, layout.rows, pad, Offset(shift.x.toFloat(), shift.y.toFloat()))
                .let { if (cut > 0f) it.copy(origin = it.origin + Offset(cut, 0f)) else it }
        }
        val gridNormal = gridFor(BOTTOM_PAD)
        val gridEdit = gridFor(BOTTOM_PAD_EDIT)
        val grid = if (vm.editing) gridEdit else gridNormal
        val widthPx = constraints.maxWidth.toFloat()
        val heightPx = constraints.maxHeight.toFloat()
        val removeZone = with(d) { REMOVE_ZONE.toPx() }

        /** Held over the bottom of the screen: letting go removes the widget. */
        fun overRemove(m: MoveDrag) = m.pointer.y > heightPx - removeZone
        val removing by remember(heightPx, removeZone) { derivedStateOf { move?.let { overRemove(it) } == true } }

        // Where the dragged or resized widget would land, and what that does to the others.
        val proposal by remember(layout, grid) {
            derivedStateOf {
                val m = move
                when {
                    m == null -> resize.takeIf { resizing }
                    overRemove(m) -> null
                    else -> grid.snap(m.widget, m.topLeft).copy(page = pager.targetPage)
                }
            }
        }
        val plan = remember(layout, proposal) { proposal?.let { layout.place(it) } }

        fun startMove(w: Widget, at: Offset) {
            vm.editingWidget = null
            dropFrom = null
            move = MoveDrag(w, at - grid.topLeft(w.x, w.y), at)
        }

        fun endMove() {
            val m = move ?: return
            move = null
            val id = m.widget.id
            val carried = vm.carry?.widget?.id == id
            val pending = vm.pending?.id == id
            if (overRemove(m)) {
                // A carried widget just isn't added (a recently removed one stays there).
                when {
                    carried -> {}
                    pending -> vm.cancelPending()
                    else -> vm.removeWidget(id)
                }
                return
            }
            val target = grid.snap(m.widget, m.topLeft).copy(page = pager.targetPage)
            dropFrom = id to grid.cells(m.topLeft)
            when {
                pending -> vm.placePending(target)
                carried -> vm.placeWidget(target)
                target != m.widget -> vm.layout.place(target)?.let(vm::applyPlan)
            }
        }

        // Fail-safe: every finger is up, yet a drag on the deck is still held (its gesture was cut
        // off somewhere). Give the normal end a moment to run, then end it here. Widgets carried in
        // from the Add widget panel are driven by the panel's gesture, so they're left alone.
        afterGesture[0] = {
            val m = move
            if (m != null && vm.carry == null) {
                scope.launch {
                    delay(120)
                    if (move === m) endMove()
                }
            }
        }

        // A widget dragged out of the Add widget panel: held by its middle, placed when released.
        val carry = vm.carry
        LaunchedEffect(carry) {
            if (carry == null) return@LaunchedEffect
            val local = { w: Offset -> screen[0]?.takeIf { it.isAttached }?.windowToLocal(w) }
            val w = carry.widget
            val m = MoveDrag(w, Offset(grid.span(w.w) / 2f, grid.span(w.h) / 2f), local(carry.window) ?: Offset.Zero)
            move = m
            snapshotFlow { carry.window to carry.released }.collect { (at, released) ->
                local(at)?.let { m.pointer = it }
                if (released) {
                    endMove()
                    vm.endCarry()
                }
            }
        }

        // Holding a dragged widget at a screen edge flips pages; holding on flips again.
        var edge by remember { mutableIntStateOf(0) }
        val isMoving = move != null
        LaunchedEffect(isMoving) {
            edge = 0
            if (!isMoving) return@LaunchedEffect
            val zone = with(d) { FLIP_EDGE.toPx() }
            var dir = 0
            var since = 0L
            var flipping = false
            while (true) {
                val m = move ?: break
                val x = m.pointer.x
                val want = when { overRemove(m) -> 0; x < zone -> -1; x > widthPx - zone -> 1; else -> 0 }
                val to = pager.targetPage + want
                val ok = want != 0 && to in 0 until vm.layout.pages
                edge = if (ok) want else 0
                val now = SystemClock.uptimeMillis()
                when {
                    !ok -> dir = 0
                    want != dir -> { dir = want; since = now }
                    !flipping && now - since >= FLIP_DELAY_MS -> {
                        flipping = true
                        // Its own scope: the flip must finish even if the widget is dropped meanwhile.
                        scope.launch {
                            try {
                                pager.animateScrollToPage(to, animationSpec = tween(FLIP_ANIM_MS, easing = FastOutSlowInEasing))
                            } finally {
                                flipping = false
                                since = SystemClock.uptimeMillis()
                            }
                        }
                    }
                }
                delay(32)
            }
            edge = 0
        }

        val moving = move
        val pendingCard = moving != null && vm.pending?.id == moving.widget.id
        val onDeck = moving != null && layout.widgets.any { it.id == moving.widget.id }
        // A floating copy follows the finger when the widget isn't on the page being shown (it was
        // picked up on another page, or comes from the Add widget panel). The original stays
        // behind, hidden, so its gesture keeps running.
        val ghost = moving != null && !pendingCard && (!onDeck || pager.currentPage != moving.widget.page || pager.isScrollInProgress)

        if (layout.pages == 0) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { vm.requestEdit() }) },
                contentAlignment = Alignment.Center,
            ) {
                val motion = MaterialTheme.motionScheme
                AnimatedVisibility(!vm.editing, enter = fadeIn(motion.defaultEffectsSpec()), exit = fadeOut(motion.fastEffectsSpec())) {
                    EmptyState("This is the deck — it's empty right now", emptyHint(vm))
                }
            }
        } else {
            HorizontalPager(
                state = pager,
                // Pages keep their identity when they move, so nothing on them is rebuilt.
                key = { vm.layout.pageInfo.getOrNull(it)?.id ?: it.toLong() },
                userScrollEnabled = moving == null && !resizing,
                // Keep the page a widget was picked up from alive so its drag survives page flips.
                beyondViewportPageCount = if (moving != null) layout.pages else 1,
                // Touch-only: the gamepad never focuses widgets (B / Select / shoulders still navigate).
                modifier = Modifier
                    .fillMaxSize()
                    .noFocus()
                    .graphicsLayer {
                        // Maps the laid-out grid onto the one in between normal and edit mode.
                        val f = editT.value
                        val pitch = lerp(gridNormal.pitch.toFloat(), gridEdit.pitch.toFloat(), f)
                        val origin = lerp(gridNormal.origin, gridEdit.origin, f)
                        val s = pitch / grid.pitch
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = s
                        scaleY = s
                        translationX = origin.x - grid.origin.x * s
                        translationY = origin.y - grid.origin.y * s
                    },
            ) { page ->
                PageTheme(vm, page) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        DeckPage(
                            vm, page, grid, plan, proposal, moving, ghost, removing, dropFrom, toScreen,
                            onMoveStart = ::startMove,
                            onMove = { p -> move?.pointer = p },
                            onMoveEnd = ::endMove,
                            onResizeStart = { vm.editingWidget = null; resizing = true },
                            onResize = { resize = it },
                            onResizeEnd = {
                                val p = resize
                                resize = null
                                resizing = false
                                if (p != null && p != vm.layout.widgets.find { it.id == p.id }) vm.layout.place(p)?.let(vm::applyPlan)
                            },
                        )
                    }
                }
            }
        }

        // Everything over the pages takes its colors from the page being shown, blending between
        // pages while they scroll.
        BlendedPageTheme(vm, pager) {
            val motion = MaterialTheme.motionScheme
            Box(Modifier.fillMaxSize()) {
                // Page dots: always in edit mode; otherwise as set (always, while swiping, or never).
                var swiping by remember { mutableStateOf(false) }
                LaunchedEffect(pager.isScrollInProgress) {
                    if (pager.isScrollInProgress) swiping = true else { delay(1000); swiping = false }
                }
                val dotsWanted = vm.editing || when (vm.settings.pageDots) {
                    PageDotsMode.SHOW -> true
                    PageDotsMode.SWIPING -> swiping
                    PageDotsMode.HIDE -> false
                }
                AnimatedVisibility(
                    dotsWanted && (layout.pages > 1 || (vm.editing && layout.pages > 0)),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset(shift.x.dp, shift.y.dp)
                        .padding(bottom = if (vm.editing) 96.dp else 18.dp),
                    enter = fadeIn(motion.fastEffectsSpec()),
                    exit = fadeOut(motion.defaultEffectsSpec()),
                ) {
                    PageDots(count = layout.pages, current = pager.currentPage)
                }

                // Brief status note at the bottom of the deck (e.g. locked editing, disabled Home).
                var noteText by remember { mutableStateOf("") }
                var noteVisible by remember { mutableStateOf(false) }
                var noteSeq by remember { mutableIntStateOf(0) }
                LaunchedEffect(vm.editLockedTick) {
                    if (vm.editLockedTick == 0) return@LaunchedEffect
                    noteText = "Editing is locked. Edit from Settings › Deck."
                    noteSeq++
                }
                LaunchedEffect(vm.homeDisabledTick) {
                    if (vm.homeDisabledTick == 0) return@LaunchedEffect
                    noteText = "Home is disabled"
                    noteSeq++
                }
                LaunchedEffect(noteSeq) {
                    if (noteSeq == 0) return@LaunchedEffect
                    noteVisible = true
                    delay(2500)
                    noteVisible = false
                }
                AnimatedVisibility(
                    noteVisible,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp),
                    enter = fadeIn(motion.fastEffectsSpec()),
                    exit = fadeOut(motion.defaultEffectsSpec()),
                ) {
                    Text(
                        noteText,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }

                // The neighboring page a held widget is about to flip to, in that page's colors.
                if (layout.pages > 0) {
                    for (dir in intArrayOf(-1, 1)) {
                        FlipTab(dir, edge == dir, grid, widthPx, pageScheme(vm, (pager.targetPage + dir).coerceIn(0, layout.pages - 1)))
                    }
                }

                if (ghost && moving != null) {
                    PageTheme(vm, pager.targetPage) {
                        WidgetCard(vm, moving.widget, grid, lifted = true, fade = if (removing) 0.5f else 1f) { moving.topLeft }
                    }
                }

                // Overflow mode: the widget waiting for room, centered over the grid until it's dragged.
                vm.pending?.let { p ->
                    val held = moving?.takeIf { it.widget.id == p.id }
                    val center = grid.origin + Offset(
                        (grid.span(grid.cols) - grid.span(p.w)) / 2f,
                        (grid.span(grid.rows) - grid.span(p.h)) / 2f,
                    )
                    key(p.id) {
                        val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
                        val pickUp by rememberUpdatedState<(Offset) -> Unit> { at -> move = MoveDrag(p, at - center, at) }
                        val moveTo by rememberUpdatedState<(Offset) -> Unit> { at -> move?.pointer = at }
                        val drop by rememberUpdatedState(::endMove)
                        PageTheme(vm, pager.targetPage) {
                            WidgetCard(
                                vm, p, grid, lifted = true, fade = if (held != null && removing) 0.5f else 1f,
                                modifier = Modifier
                                    .onPlaced { coords[0] = it }
                                    .pointerInput(Unit) {
                                        detectDragGestures(
                                            onDragStart = { off -> coords[0]?.let { toScreen(it, off) }?.let(pickUp) },
                                            onDragEnd = { drop() },
                                            onDragCancel = { drop() },
                                        ) { ch, _ ->
                                            ch.consume()
                                            coords[0]?.let { toScreen(it, ch.position) }?.let(moveTo)
                                        }
                                    },
                            ) { held?.topLeft ?: center }
                        }
                    }
                }

                // "This page is full" above everything while the viewed page has no room for the pending widget.
                val pending = vm.pending
                val full = pending != null && layout.pages > 0 && pager.targetPage < layout.pages &&
                    layout.firstFree(pager.targetPage, pending.visual.minW, pending.visual.minH, pending) == null
                AnimatedVisibility(
                    full,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp).zIndex(10f),
                    enter = slideInVertically(motion.defaultEffectsSpec()) { -it } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.fastEffectsSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
                ) {
                    Text(
                        "This page is full",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.inverseSurface)
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    )
                }

                // The bars ignore taps that turn into sideways swipes and flip pages instead, so the
                // page can be changed in edit mode without grabbing a widget.
                val swipePages = Modifier.scrollable(pager, Orientation.Horizontal, reverseDirection = true, flingBehavior = fling)
                AnimatedVisibility(
                    vm.editing && editingWidget == null && pending == null && moving == null,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(swipePages)
                        .padding(horizontal = SIDE_PAD, vertical = 20.dp)
                        .noFocus(),
                    enter = slideInVertically(motion.defaultSpatialSpec()) { it * 2 } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.fastEffectsSpec()) { it * 2 } + fadeOut(motion.fastEffectsSpec()),
                ) { EditBar(vm, onMovePage = { dir -> jump = true; vm.movePage(dir) }) }

                AnimatedVisibility(
                    pending != null && moving == null,
                    modifier = Modifier.align(Alignment.BottomCenter).then(swipePages).padding(bottom = 20.dp).noFocus(),
                    enter = slideInVertically(motion.defaultSpatialSpec()) { it * 2 } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.fastEffectsSpec()) { it * 2 } + fadeOut(motion.fastEffectsSpec()),
                ) { OverflowBar(vm) }

                // Drop target for removing, in place of the bars while a widget is held.
                AnimatedVisibility(
                    moving != null && vm.editing,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
                    enter = slideInVertically(motion.defaultSpatialSpec()) { it * 2 } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.fastEffectsSpec()) { it * 2 } + fadeOut(motion.fastEffectsSpec()),
                ) { RemoveTarget(removing) }

                // Pad inside AnimatedVisibility so the alpha layer during fade/slide doesn't clip the drop shadow.
                AnimatedVisibility(
                    goHome && !vm.editing && vm.settings.useHome,
                    modifier = Modifier.align(Alignment.TopCenter).offset(y = (-8).dp).zIndex(10f).noFocus(),
                    enter = slideInVertically(motion.defaultEffectsSpec()) { -it } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutVertically(motion.fastEffectsSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
                ) {
                    Box(Modifier.padding(32.dp)) {
                        AppTheme(vm.settings.home.theme.isDark(), vm.settings.home, vm.settings.roundedText) {
                            val c = MaterialTheme.colorScheme
                            Button(
                                onClick = { goHome = false; vm.goHome() },
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 32.dp, vertical = 18.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = c.primary, contentColor = c.onPrimary),
                                modifier = Modifier.dropShadow(
                                    CircleShape,
                                    Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.7f), spread = 2.dp),
                                ),
                            ) {
                                Ico(Res.drawable.ic_g_arrow_upward, size = 28.dp)
                                Spacer(Modifier.width(12.dp))
                                Text("Go home", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Each side keeps its own last widget, so a panel sliding out keeps showing its own
                // widget while the other side opens for a newly selected one. The active inspector
                // submenu persists across widget switches (even across sides) and resets on close.
                var inspectorPage by remember { mutableStateOf(SidebarPage.ROOT) }
                var inspectorPageOwner by remember { mutableStateOf<Long?>(null) }
                LaunchedEffect(editingWidget?.id) {
                    if (editingWidget == null || (!inspectorPage.sticky && inspectorPageOwner != editingWidget.id)) {
                        inspectorPage = SidebarPage.ROOT
                        inspectorPageOwner = null
                    }
                }
                val lastLeft = remember { mutableStateOf<Widget?>(null) }
                val lastRight = remember { mutableStateOf<Widget?>(null) }
                if (editingWidget != null) (if (sidebarLeft) lastLeft else lastRight).value = editingWidget
                AnimatedVisibility(
                    editingWidget != null && sidebarLeft,
                    modifier = Modifier.align(Alignment.CenterStart),
                    enter = slideInHorizontally(motion.defaultSpatialSpec()) { -it } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutHorizontally(motion.fastEffectsSpec()) { -it } + fadeOut(motion.fastEffectsSpec()),
                ) {
                    lastLeft.value?.let { w ->
                        WidgetSidebar(vm, w, left = true, page = inspectorPage, pageOwner = inspectorPageOwner) { p ->
                            inspectorPage = p
                            inspectorPageOwner = if (p == SidebarPage.ROOT) null else w.id
                        }
                    }
                }
                AnimatedVisibility(
                    editingWidget != null && !sidebarLeft,
                    modifier = Modifier.align(Alignment.CenterEnd),
                    enter = slideInHorizontally(motion.defaultSpatialSpec()) { it } + fadeIn(motion.defaultEffectsSpec()),
                    exit = slideOutHorizontally(motion.fastEffectsSpec()) { it } + fadeOut(motion.fastEffectsSpec()),
                ) {
                    lastRight.value?.let { w ->
                        WidgetSidebar(vm, w, left = false, page = inspectorPage, pageOwner = inspectorPageOwner) { p ->
                            inspectorPage = p
                            inspectorPageOwner = if (p == SidebarPage.ROOT) null else w.id
                        }
                    }
                }
            }
        }
    }
}

/** The theme of the page being shown, blended with its neighbor while the pager is between them. */
@Composable
private fun BlendedPageTheme(vm: MainViewModel, pager: PagerState, content: @Composable () -> Unit) {
    val n = vm.layout.pages
    if (n == 0) {
        content()
    } else {
        val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, (n - 1).toFloat())
        val a = floor(pos).toInt()
        val b = (a + 1).coerceAtMost(n - 1)
        val scheme = lerpScheme(pageScheme(vm, a), pageScheme(vm, b), pos - a)
        SchemeTheme(scheme, vm.settings.roundedText, content)
    }
}

@Composable
private fun RemoveTarget(active: Boolean) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (active) c.errorContainer else c.surfaceContainerHigh, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val fg by animateColorAsState(if (active) c.onErrorContainer else c.onSurface, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fg")
    val scale by animateFloatAsState(if (active) 1.12f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "scale")
    Row(
        Modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 28.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Res.drawable.ic_delete, tint = fg)
        Spacer(Modifier.width(12.dp))
        Text("Remove", style = MaterialTheme.typography.titleMedium, color = fg)
    }
}

/**
 * Edit mode controls: Add widget and deck settings on the left, the current page's actions in
 * the middle, Done on the right.
 */
@Composable
private fun EditBar(vm: MainViewModel, onMovePage: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val pages = vm.layout.pages
    val page = vm.deckPage
    val hasPage = page in 0 until pages
    Box(Modifier.fillMaxWidth()) {
        Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ExtendedFloatingActionButton(
                text = { Text("Add widget") },
                icon = { Ico(Res.drawable.ic_add) },
                onClick = { vm.editingWidget = null; vm.panel = Panel.AddWidget() },
                containerColor = c.secondaryContainer,
                contentColor = c.onSecondaryContainer,
            )
            FloatingActionButton(
                { vm.openSettings(SettingsSection.DECK) },
                containerColor = c.surfaceContainerHigh,
                contentColor = c.onSurface,
            ) { Ico(Res.drawable.ic_settings) }
        }

        // Everything in here acts on the page being shown.
        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.align(Alignment.Center),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
        ) {
            IconButton({ onMovePage(-1) }, IconButtonDefaults.shapes(), enabled = hasPage && page > 0) {
                Ico(Res.drawable.ic_g_chevron_left)
            }
            IconButton({ onMovePage(1) }, IconButtonDefaults.shapes(), enabled = hasPage && page < pages - 1) {
                Ico(Res.drawable.ic_chevron_right)
            }
            ToolbarDivider()
            IconButton({ vm.panel = Panel.PageSettings(page) }, IconButtonDefaults.shapes(), enabled = hasPage) {
                Ico(Res.drawable.ic_g_page_info)
            }
            ToolbarDivider()
            IconButton({ vm.requestRemovePage(page) }, IconButtonDefaults.shapes(), enabled = hasPage) {
                Ico(Res.drawable.ic_delete)
            }
            IconButton({ vm.addPage() }, IconButtonDefaults.shapes()) { Ico(Res.drawable.ic_library_add) }
        }

        Row(
            Modifier.align(Alignment.CenterEnd),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HorizontalFloatingToolbar(
                expanded = true,
                colors = FloatingToolbarDefaults.standardFloatingToolbarColors(),
            ) {
                IconButton({ vm.undo() }, IconButtonDefaults.shapes(), enabled = vm.canUndo) {
                    Ico(Res.drawable.ic_g_undo)
                }
                IconButton({ vm.redo() }, IconButtonDefaults.shapes(), enabled = vm.canRedo) {
                    Ico(Res.drawable.ic_g_redo)
                }
            }
            ExtendedFloatingActionButton(
                text = { Text("Done") },
                icon = { Ico(Res.drawable.ic_check) },
                onClick = { vm.editing = false },
                containerColor = c.primary,
                contentColor = c.onPrimary,
            )
        }
    }
}

@Composable
private fun RowScope.ToolbarDivider() = VerticalDivider(
    Modifier.align(Alignment.CenterVertically).height(28.dp).padding(horizontal = 6.dp),
    color = MaterialTheme.colorScheme.outlineVariant,
)

/** Overflow mode: cancel, or put the pending widget on a new page. */
@Composable
private fun OverflowBar(vm: MainViewModel) {
    HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.standardFloatingToolbarColors()) {
        IconButton({ vm.cancelPending() }, IconButtonDefaults.shapes()) { Ico(Res.drawable.ic_close) }
        Spacer(Modifier.width(8.dp))
        Button({ vm.pendingToNewPage() }, shapes = ButtonDefaults.shapes()) {
            Ico(Res.drawable.ic_library_add, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            Text("Add page")
        }
    }
}

/** A widget drawn outside the grid (being carried across pages, or waiting in overflow mode). */
@Composable
private fun WidgetCard(
    vm: MainViewModel,
    w: Widget,
    grid: Grid,
    lifted: Boolean,
    modifier: Modifier = Modifier,
    fade: Float = 1f,
    topLeft: () -> Offset,
) = LiftedWidget(rememberDeckEnv(vm), w, grid, modifier, lifted, fade, topLeft)

@Composable
private fun DeckPage(
    vm: MainViewModel,
    page: Int,
    grid: Grid,
    plan: Plan?,
    proposal: Widget?,
    moving: MoveDrag?,
    ghost: Boolean,
    removing: Boolean,
    dropFrom: Pair<Long, Offset>?,
    toScreen: (LayoutCoordinates, Offset) -> Offset?,
    onMoveStart: (Widget, Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onMoveEnd: () -> Unit,
    onResizeStart: () -> Unit,
    onResize: (Widget?) -> Unit,
    onResizeEnd: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val editAlpha by animateFloatAsState(if (vm.editing) 1f else 0f, motion.defaultEffectsSpec(), label = "edit")
    val layout = vm.layout
    val shown: DeckLayout = plan?.layout ?: layout
    val pageWidgets = layout.onPage(page)
    val d = LocalDensity.current
    val cellDp = with(d) { grid.cell.toDp() }
    val pitchDp = with(d) { grid.pitch.toDp() }
    fun spanDp(n: Int) = with(d) { grid.span(n).toDp() }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { vm.editingWidget = null },
                    onLongPress = { vm.requestEdit() },
                )
            },
    ) {
        AnimatedVisibility(
            pageWidgets.isEmpty() && !vm.editing,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(motion.defaultEffectsSpec()),
            exit = fadeOut(motion.fastEffectsSpec()),
        ) {
            EmptyState(
                if (vm.layout.pages <= 1) "This is the deck — it's empty right now" else "This page is empty",
                emptyHint(vm),
            )
        }

        Box(Modifier.offset { grid.origin.round() }.size(spanDp(grid.cols), spanDp(grid.rows))) {
            // Empty cells while editing: tap one to add a widget there.
            if (editAlpha > 0f) {
                val taken = remember(shown, page) {
                    buildSet {
                        shown.onPage(page).forEach { w ->
                            for (y in w.y until w.y + w.h) for (x in w.x until w.x + w.w) add(x to y)
                        }
                    }
                }
                for (y in 0 until grid.rows) for (x in 0 until grid.cols) {
                    if ((x to y) in taken) continue
                    key(x, y) {
                        EmptyCell(
                            Modifier
                                .offset(pitchDp * x, pitchDp * y)
                                .size(cellDp, cellDp)
                                .graphicsLayer { alpha = editAlpha },
                            enabled = vm.editing,
                        ) { vm.editingWidget = null; vm.panel = Panel.AddWidget(x to y) }
                    }
                }
            }

            // Where the widget will land.
            proposal?.takeIf { it.page == page }?.let { t ->
                Box(
                    Modifier
                        .offset(pitchDp * t.x, pitchDp * t.y)
                        .size(spanDp(t.w), spanDp(t.h))
                        .border(
                            3.dp,
                            if (plan != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            RoundedCornerShape(CORNER),
                        ),
                )
            }

            pageWidgets.forEach { w ->
                key(w.id) {
                    val held = moving?.widget?.id == w.id
                    val planned = if (plan != null) shown.widgets.find { it.id == w.id } else w
                    // Set aside by the drop being previewed (parked, or swapped onto another page).
                    val leaving = plan != null && !held && proposal?.id != w.id && (planned == null || planned.page != page)
                    val target = if (held || proposal?.id == w.id || planned == null || leaving) w else planned
                    WidgetHost(
                        vm, w, target, grid,
                        faded = leaving || (held && removing),
                        hidden = held && ghost,
                        follow = if (held && moving != null) ({ grid.cells(moving.topLeft) }) else null,
                        initial = dropFrom?.takeIf { it.first == w.id }?.second,
                        toScreen = toScreen,
                        onMoveStart = onMoveStart, onMove = onMove, onMoveEnd = onMoveEnd,
                        onResizeStart = onResizeStart, onResize = onResize, onResizeEnd = onResizeEnd,
                    )
                }
            }

            // Overflow mode: tap anywhere on the grid to drop the pending widget there.
            vm.pending?.let { p ->
                Box(
                    Modifier
                        .matchParentSize()
                        .zIndex(3f)
                        .pointerInput(p, page, grid) {
                            detectTapGestures { pos ->
                                val c = pos / grid.pitch.toFloat()
                                vm.placePending(
                                    p.copy(
                                        page = page,
                                        x = c.x.toInt().coerceIn(0, (grid.cols - p.w).coerceAtLeast(0)),
                                        y = c.y.toInt().coerceIn(0, (grid.rows - p.h).coerceAtLeast(0)),
                                    ),
                                )
                            }
                        },
                )
            }
        }
    }
}

@Composable
private fun EmptyCell(modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(CORNER)
    Box(
        modifier
            .clip(shape)
            .background(c.onSurface.copy(alpha = 0.09f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(Res.drawable.ic_add, tint = c.onSurface.copy(alpha = 0.25f), size = 28.dp) }
}

/**
 * Places one widget on the grid; in edit mode it can be dragged, resized and tapped to customize.
 * Position and size animate in cell units, so they stay put while the grid itself resizes.
 * [target] is where the widget should sit (it differs from [w] while another widget pushes it aside).
 * While it's being moved, [follow] gives its position (cell units) under the finger.
 */
@Composable
private fun BoxScope.WidgetHost(
    vm: MainViewModel,
    w: Widget,
    target: Widget,
    grid: Grid,
    faded: Boolean,
    hidden: Boolean,
    follow: (() -> Offset)?,
    initial: Offset?,
    toScreen: (LayoutCoordinates, Offset) -> Offset?,
    onMoveStart: (Widget, Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onMoveEnd: () -> Unit,
    onResizeStart: () -> Unit,
    onResize: (Widget?) -> Unit,
    onResizeEnd: () -> Unit,
) {
    val d = LocalDensity.current
    val gapPx = grid.gap.toFloat()
    val pitch = grid.pitch.toFloat()
    val scope = rememberCoroutineScope()
    val pos = remember { Animatable(initial ?: Offset(target.x.toFloat(), target.y.toFloat()), Offset.VectorConverter, visibilityThreshold = CELL_THRESHOLD) }
    val span = remember { Animatable(Offset(target.w.toFloat(), target.h.toFloat()), Offset.VectorConverter, visibilityThreshold = CELL_THRESHOLD) }
    var resizing by remember { mutableStateOf(false) }
    val moving = follow != null
    val active = resizing || moving
    // The gesture coroutines outlive recompositions, so read everything through updated state.
    val current by rememberUpdatedState(w)
    val layout by rememberUpdatedState(vm.layout)
    val followNow by rememberUpdatedState(follow)
    val toScreenNow by rememberUpdatedState(toScreen)
    val moveStart by rememberUpdatedState(onMoveStart)
    val moveTo by rememberUpdatedState(onMove)
    val moveEnd by rememberUpdatedState(onMoveEnd)
    val resizeStart by rememberUpdatedState(onResizeStart)
    val propose by rememberUpdatedState(onResize)
    val resizeEnd by rememberUpdatedState(onResizeEnd)
    val last = remember { arrayOfNulls<Widget>(1) }
    // Last position under the finger, so the widget settles from where it was let go.
    val lastFollow = remember { arrayOfNulls<Offset>(1) }
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Offset>()
    val selected = vm.editingWidget == w.id

    LaunchedEffect(target.x, target.y, active) {
        if (active) return@LaunchedEffect
        lastFollow[0]?.let { pos.snapTo(it); lastFollow[0] = null }
        pos.animateTo(Offset(target.x.toFloat(), target.y.toFloat()), spring)
    }
    LaunchedEffect(target.w, target.h, resizing) {
        if (!resizing) span.animateTo(Offset(target.w.toFloat(), target.h.toFloat()), spring)
    }

    /** Grid geometry the current resize would drop at. */
    fun resized(src: Widget, size: Offset): Widget {
        val v = src.visual
        val l = layout
        val tw = size.x.roundToInt().coerceIn(v.minW, l.maxW(v))
        val th = size.y.roundToInt().coerceIn(v.minH, l.maxH(v))
        val tx = pos.value.x.roundToInt().coerceIn(0, (l.cols - tw).coerceAtLeast(0))
        val ty = pos.value.y.roundToInt().coerceIn(0, (l.rows - th).coerceAtLeast(0))
        return src.copy(x = tx, y = ty, w = tw, h = th)
    }

    // The size under the finger while resizing, kept here rather than read back from [span]
    // (which updates a frame later), so no update can land after the resize has ended.
    val grow = remember { arrayOf(Offset.Zero) }

    fun update(size: Offset) {
        val p = resized(current, size)
        if (p != last[0]) { last[0] = p; propose(p) }
    }

    val shape = RoundedCornerShape(CORNER)
    // Edit mode pulls every widget in by the same fixed inset, so edges stay aligned across sizes
    // (a percentage scale shrinks a 3-row slider three times as much as a 1-row button).
    // Only the widget being dragged scales, to lift it.
    // The padding snaps; the animation runs as a scale (draw only, no relayout of the content).
    val editInset = if (vm.editing && !active) EDIT_INSET else 0.dp
    val insetAnim = animateDpAsState(editInset, tween(180), label = "inset")
    val insetLag = { with(d) { (editInset - insetAnim.value).toPx() } }
    val liftScale by animateFloatAsState(if (active) 1.03f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "lift")
    val fade by animateFloatAsState(if (faded) 0.3f else 1f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fade")
    val minWpx = pitch * w.visual.minW - gapPx
    val minHpx = pitch * w.visual.minH - gapPx
    val marginPx = with(d) { HANDLE_MARGIN.toPx() }
    var gripPressed by remember { mutableStateOf(false) }
    // Outer box = widget plus a see-through margin, so the resize handle's touch area can sit
    // centered on the arc, half outside the widget. Touches on the empty margin aren't handled
    // here and fall through to whatever is below.
    Box(
        Modifier
            .offset {
                val anim = pos.value
                val p = followNow?.invoke()?.also { lastFollow[0] = it } ?: lastFollow[0] ?: anim
                IntOffset((p.x * pitch - marginPx).roundToInt(), (p.y * pitch - marginPx).roundToInt())
            }
            // The margin makes full-height/width widgets larger than the grid; don't let the
            // grid's constraints squeeze them.
            .wrapContentSize(Alignment.TopStart, unbounded = true)
            .size(
                with(d) { ((span.value.x * pitch - gapPx).coerceAtLeast(minWpx) + 2 * marginPx).toDp() },
                with(d) { ((span.value.y * pitch - gapPx).coerceAtLeast(minHpx) + 2 * marginPx).toDp() },
            )
            .zIndex(if (active) 1f else 0f)
            .graphicsLayer {
                scaleX = liftScale
                scaleY = liftScale
                alpha = if (hidden) 0f else fade
            },
    ) {
        Box(
            Modifier
                .padding(HANDLE_MARGIN + editInset)
                .fillMaxSize()
                .graphicsLayer {
                    val lag = insetLag()
                    if (size.width > 0f && size.height > 0f) {
                        scaleX = (size.width + 2 * lag) / size.width
                        scaleY = (size.height + 2 * lag) / size.height
                    }
                }
                .ring(if (selected) 1f else 0f, focusBrush(), shape, gap = 6.dp, width = 4.dp)
                // A flat widget has no background of its own; outline it so it can be found and grabbed.
                .then(
                    if (vm.editing && w.isFlat) Modifier.border(2.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                    else Modifier,
                ),
        ) {
            WidgetContent(vm, w, enabled = !vm.editing)

            if (vm.editing) {
                Box(
                    Modifier
                        .matchParentSize()
                        .onPlaced { coords[0] = it }
                        .pointerInput(Unit) {
                            detectTapGestures { vm.editingWidget = current.id }
                        }
                        .pointerInput("drag") {
                            fun screenPos(p: Offset) = coords[0]?.let { toScreenNow(it, p) }
                            // If this gesture is cut off without an end or cancel (the widget left
                            // composition, input was restarted), still end the move: otherwise the
                            // deck keeps a held, hidden widget forever.
                            var started = false
                            try {
                                detectDragGestures(
                                    onDragStart = { off -> screenPos(off)?.let { started = true; moveStart(current, it) } },
                                    onDragEnd = { started = false; moveEnd() },
                                    onDragCancel = { started = false; moveEnd() },
                                ) { ch, _ ->
                                    ch.consume()
                                    screenPos(ch.position)?.let { moveTo(it) }
                                }
                            } finally {
                                if (started) moveEnd()
                            }
                        },
                )
            }
        }

        val v = w.visual
        if (vm.editing && (v.minW != vm.layout.maxW(v) || v.minH != vm.layout.maxH(v))) {
            ResizeHandle(
                lit = active || gripPressed,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    // Center the touch box on the arc's midpoint.
                    .padding(
                        end = HANDLE_MARGIN + editInset + ARC_INSET - HANDLE_TOUCH / 2,
                        bottom = HANDLE_MARGIN + editInset + ARC_INSET - HANDLE_TOUCH / 2,
                    )
                    .size(HANDLE_TOUCH)
                    .graphicsLayer { val lag = insetLag(); translationX = lag; translationY = lag }
                    .pointerInput("press") {
                        // Feedback on touch-down, before the drag slop is crossed. Doesn't consume.
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            gripPressed = true
                            do {
                                val e = awaitPointerEvent()
                            } while (e.changes.any { it.pressed })
                            gripPressed = false
                        }
                    }
                    .pointerInput("grow") {
                        fun finish() {
                            resizing = false
                            last[0] = null
                            resizeEnd()
                        }
                        try {
                            detectDragGestures(
                                onDragStart = {
                                    resizing = true
                                    last[0] = null
                                    grow[0] = span.value
                                    resizeStart()
                                    update(grow[0])
                                },
                                onDragEnd = { finish() },
                                onDragCancel = { finish() },
                            ) { ch, amount ->
                                ch.consume()
                                val size = grow[0] + Offset(amount.x / pitch, amount.y / pitch)
                                grow[0] = size
                                update(size)
                                // A snap that runs after the resize ended would stop the settle animation.
                                scope.launch { if (resizing) span.snapTo(size) }
                            }
                        } finally {
                            if (resizing) finish() // cut off mid-resize, see the drag above
                        }
                    },
            )
        }
    }
}

private val CELL_THRESHOLD = EditSpec.CELL_THRESHOLD
private val CORNER = EditSpec.CORNER
private val ARC_OUT = 7.dp
/** Touch area of the resize handle, centered on the arc. */
private val HANDLE_TOUCH = 64.dp
/** Transparent margin around each widget so the handle's touch area can extend outside it. */
private val HANDLE_MARGIN = HANDLE_TOUCH / 2
/** How far each widget pulls in from its cell edges in edit mode. */
private val EDIT_INSET = 8.dp
/** How far the arc's midpoint sits inside the widget's bounding corner. */
private val ARC_INSET = CORNER - (CORNER + ARC_OUT) * 0.7071f

/**
 * Resize handle: a short arc centered on the widget's bottom-right corner curve, like the iPadOS
 * window corner. Drawn around this box's center, which is the arc's midpoint.
 */
@Composable
private fun ResizeHandle(lit: Boolean, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val color by animateColorAsState(if (lit) c.primary else c.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "grip")
    val stroke by animateDpAsState(if (lit) 8.dp else 6.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "gripW")
    Canvas(modifier) {
        val radius = (CORNER + ARC_OUT).toPx()
        val mid = Offset(size.width / 2, size.height / 2)
        val center = mid - Offset(radius * 0.7071f, radius * 0.7071f)
        val sweep = 50f
        val path = Path().apply { arcTo(Rect(center, radius), 45f - sweep / 2, sweep, forceMoveTo = true) }
        drawPath(path, color, style = Stroke(stroke.toPx(), cap = StrokeCap.Round))
    }
}

/** Under an empty deck or page: how to leave Deck mode, and how to fill it (unless Hold to edit is Locked). */
private fun emptyHint(vm: MainViewModel) = listOfNotNull(
    "Swipe down three times to return home".takeIf { vm.settings.useHome },
    "Hold to edit".takeIf { vm.settings.holdToEdit != HoldToEdit.LOCKED },
).joinToString("\n")

package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import kotlin.math.abs
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.core.spring
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.CpuUsageMode
import dev.ryly.deck.data.SwitcherApp
import dev.ryly.deck.data.SwitcherRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** Room below each card's preview or icon: the stats line and the focus ring's gutter. */
private val CARD_BELOW = 52.dp

/** How much the switcher blurs what's under it, fully open. */
val SWITCHER_BLUR = 40.dp
/** Its background over what's under it, which shows through blurred. */
const val SWITCHER_BACKGROUND_ALPHA = 0.75f
private val SWITCHER_SPRING = spring<Float>(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.0005f)

/**
 * How far the App switcher is open: [progress] 0 hidden, 1 open. It follows [SwitcherModel.open],
 * and a swipe can drive it 1:1 (Home's swipe up, the switcher's own swipe down).
 */
class SwitcherMotion internal constructor(private val model: SwitcherModel, private val scope: CoroutineScope) {
    val progress = Animatable(0f, visibilityThreshold = 0.0005f)
    private var fling = 0f

    /** The next open or close, from [SwitcherModel.open], starts at [v] progress per second: a swipe let go of. */
    fun fling(v: Float) { fling = v }

    /** Finishes a swipe let go of at [v] progress per second (positive = opening). */
    fun release(v: Float) {
        val target = if (v > 1.2f) true else if (v < -1.2f) false else progress.value > 0.6f
        if (target == model.open) settle(target, v)
        else { fling = v; model.open = target }
    }

    /** Animates to open or closed without changing [SwitcherModel.open]: a swipe that didn't change it. */
    fun settle(open: Boolean, v: Float = 0f) {
        scope.launch { progress.animateTo(if (open) 1f else 0f, SWITCHER_SPRING, initialVelocity = v) }
    }

    internal suspend fun follow() = snapshotFlow { model.open }.collect { open ->
        val v = fling
        fling = 0f
        settle(open, v)
    }
}

@Composable
fun rememberSwitcherMotion(model: SwitcherModel): SwitcherMotion {
    val scope = rememberCoroutineScope()
    val motion = remember(model) { SwitcherMotion(model, scope) }
    LaunchedEffect(motion) { motion.follow() }
    return motion
}

/**
 * The App switcher, fading in and out with [motion] over what's under it: Home's (App.kt) and the
 * one over other apps ([SwitcherOverlay]).
 */
@Composable
fun SwitcherLayer(
    model: SwitcherModel,
    motion: SwitcherMotion,
    blocked: Boolean = false,
    backgroundAlpha: Float = SWITCHER_BACKGROUND_ALPHA,
) {
    LaunchedEffect(model.open) { if (!model.open) model.onClosed() }
    val shown by remember(model, motion) { derivedStateOf { motion.progress.value > 0f || model.open } }
    if (!shown) return
    FocusLayer(
        blocked = !model.open || blocked,
        Modifier.fillMaxSize().graphicsLayer { alpha = smooth(motion.progress.value) },
    ) {
        SwitcherScreen(model, motion.progress, motion::release, backgroundAlpha)
    }
}

/**
 * [progress] (0 hidden, 1 open) is owned by App so the Home swipe-up can drive it 1:1.
 * Swiping down anywhere outside a card's own upward drag closes it 1:1; [onRelease] finishes the drag.
 * Tapping the background or B closes it too. Closing the last app goes back Home.
 */
@Composable
fun SwitcherScreen(
    model: SwitcherModel,
    progress: Animatable<Float, AnimationVector1D>,
    onRelease: (velocity: Float) -> Unit,
    /** Below 1 over another app ([SwitcherOverlay]), which shows through, blurred. */
    backgroundAlpha: Float = 1f,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val layer = LocalFocusLayer.current
    val inputMode = LocalInputModeManager.current.inputMode

    val items = model.items
    var armedPkg by remember { mutableStateOf<String?>(null) }
    var focusedPkg by remember { mutableStateOf<String?>(null) }
    /** Last card that held focus, so returning from Close all lands back on it instead of jumping left. */
    var lastFocusedPkg by remember { mutableStateOf<String?>(null) }
    // The card being swiped up with touch; its memory shows in the bar, as for a focused card.
    var draggedPkg by remember { mutableStateOf<String?>(null) }
    /** Only animate card sliding when the user closes a card, never when a fresh scan replaces the list. */
    var animateRemoval by remember { mutableStateOf(false) }

    val windowed by remember { derivedStateOf { model.items.filter { it.taskId != null } } }
    val windowless by remember { derivedStateOf { model.items.filter { it.taskId == null } } }
    val ordered by remember { derivedStateOf { windowed + windowless } }
    val closeAllBg = model.settings.closeAllBackground
    val cpuPerCore = model.settings.switcherCpuMode == CpuUsageMode.PER_CORE
    val hasClosable = if (closeAllBg) ordered.isNotEmpty() else items.any { !it.isBackground }

    BackHandler {
        if (armedPkg != null) armedPkg = null else model.open = false
    }

    val cardFocuses = remember { HashMap<String, FocusRequester>() }
    val rowFocus = remember { FocusRequester() }
    val closeAllFocus = remember { FocusRequester() }
    val bottomFocus = remember { FocusRequester() }

    fun focusVisibleCard(preferPkg: String? = null): String? {
        if (preferPkg != null && ordered.any { it.pkg == preferPkg }) {
            val req = cardFocuses[preferPkg]
            if (req != null && runCatching { req.requestFocus() }.getOrDefault(false)) return preferPkg
        }
        val info = listState.layoutInfo
        val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
        val visiblePkg = info.visibleItemsInfo
            .minByOrNull { abs(it.offset + it.size / 2 - mid) }
            ?.key as? String
        val target = visiblePkg ?: ordered.firstOrNull()?.pkg ?: return null
        runCatching { cardFocuses[target]?.requestFocus() }
        return target
    }
    // The card the switcher focused by itself on opening, until the user moves.
    var autoPkg by remember { mutableStateOf<String?>(null) }
    // Suppress BringIntoView briefly when closing a card with d-pad so transferring focus before
    // removal (and while animateItem slides neighbors into place) doesn't fight the scroll offset.
    val suppressBringIntoView = remember { BooleanArray(1) }
    var suppressJob by remember { mutableStateOf<Job?>(null) }
    fun pauseBringIntoView() {
        suppressBringIntoView[0] = true
        suppressJob?.cancel()
        suppressJob = scope.launch {
            delay(400)
            suppressBringIntoView[0] = false
            // The neighbors have slid into place: center the card that took focus, which may
            // be wider or narrower than the closed one, or on its left when the last one closed.
            val info = listState.layoutInfo
            val item = info.visibleItemsInfo.firstOrNull { it.key == focusedPkg } ?: return@launch
            val mid = (info.viewportStartOffset + info.viewportEndOffset) / 2
            listState.animateScrollBy((item.offset + item.size / 2 - mid).toFloat())
        }
    }
    fun resumeBringIntoView() {
        suppressJob?.cancel()
        suppressBringIntoView[0] = false
    }

    // Re-opening mid-exit starts fresh at the most recent app.
    LaunchedEffect(model.open) {
        if (model.open) {
            armedPkg = null
            lastFocusedPkg = null
            autoPkg = null
            resumeBringIntoView()
        }
    }

    // A fresh scan replaced the list (e.g. Home swipe-up opened before the scan finished): snap
    // back to the most recent app if the user hasn't moved yet, without animating a reorder.
    LaunchedEffect(model.listVersion) {
        animateRemoval = false
        resumeBringIntoView()
        if (focusedPkg == null || focusedPkg == autoPkg) {
            listState.scrollToItem(0)
            if (inputMode != InputMode.Touch) {
                withFrameNanos { }
                autoPkg = focusVisibleCard(ordered.firstOrNull()?.pkg)
            }
        }
    }

    // Recover gamepad focus reliably when opening or switching back from touch to d-pad.
    LaunchedEffect(inputMode) { if (inputMode == InputMode.Touch) armedPkg = null }
    val orderedPkgs = remember(ordered) { ordered.map { it.pkg } }
    LaunchedEffect(inputMode, orderedPkgs) {
        if (inputMode == InputMode.Touch) return@LaunchedEffect
        delay(60)
        if (layer?.hasFocus != true) {
            autoPkg = focusVisibleCard(lastFocusedPkg)
        }
    }

    fun closeOne(app: SwitcherApp) {
        val currentOrder = ordered
        val idx = currentOrder.indexOfFirst { it.pkg == app.pkg }
        val nextPkg = currentOrder.getOrNull(idx + 1)?.pkg ?: currentOrder.getOrNull(idx - 1)?.pkg
        if (armedPkg == app.pkg) armedPkg = null
        animateRemoval = true
        if (inputMode != InputMode.Touch) pauseBringIntoView()
        // Move focus to the neighbor before removing the card so focus never drops or jumps.
        val nextReq = nextPkg?.let(cardFocuses::get)
        val movedNow = nextReq != null && inputMode != InputMode.Touch &&
            runCatching { nextReq.requestFocus() }.getOrDefault(false)
        if (movedNow) {
            focusedPkg = nextPkg
            lastFocusedPkg = nextPkg
        }
        model.removeApps(setOf(app.pkg))
        scope.launch { SwitcherRepository.close(context, listOf(app)) }
        // Nothing left to switch to (or focus): back to Home.
        if (nextPkg == null) model.open = false
        else if (!movedNow && inputMode != InputMode.Touch) {
            scope.launch {
                withFrameNanos { }
                focusVisibleCard(nextPkg)
            }
        }
    }

    fun closeAll() {
        val toClose = if (closeAllBg) ordered else items.filter { !it.isBackground }
        if (toClose.isEmpty()) return
        armedPkg = null
        animateRemoval = true
        if (inputMode != InputMode.Touch) pauseBringIntoView()
        val remaining = if (closeAllBg) emptyList() else items.filter { it.isBackground }
        if (remaining.isNotEmpty() && inputMode != InputMode.Touch) {
            runCatching { cardFocuses[remaining.first().pkg]?.requestFocus() }
        }
        model.removeApps(toClose.map { it.pkg }.toSet())
        scope.launch { SwitcherRepository.close(context, toClose) }
        if (remaining.isEmpty()) model.open = false
        else if (inputMode != InputMode.Touch) {
            scope.launch {
                withFrameNanos { }
                focusVisibleCard(remaining.first().pkg)
            }
        }
    }

    val mem = model.memory
    val totalRamKb = mem.totalKb.coerceAtLeast(1L)
    val currentAppsKb = items.sumOf { it.rssKb }
    val reclaimedKb = (mem.initialAppsKb - currentAppsKb).coerceAtLeast(0L)
    // Everything that isn't free or a listed app: system plus cached processes not shown in the switcher.
    val otherRamKb = (totalRamKb - mem.availKb - mem.initialAppsKb).coerceAtLeast(0L)
    val cachedRamKb = mem.cachedKb.coerceIn(0L, otherRamKb)
    val systemRamKb = (otherRamKb - cachedRamKb).coerceAtLeast(0L)
    val showCached = model.settings.switcherCachedRam
    // Cached apps are freed by Android on demand, so count them as free unless the user asks to show them.
    val freeRamKb = (mem.availKb + (if (showCached) 0L else cachedRamKb) + reclaimedKb).coerceAtMost(totalRamKb)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = backgroundAlpha))
            .pointerInput(Unit) {
                // Runs before the children (Initial pass) but only claims drags that start downward,
                // so the row still scrolls sideways and cards still swipe up to close.
                val travel = size.height * 0.5f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val tracker = VelocityTracker()
                    tracker.addPosition(down.uptimeMillis, down.position)
                    var total = Offset.Zero
                    var claimed = false
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val d = change.positionChange()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (!claimed) {
                            total += d
                            if (total.getDistance() < viewConfiguration.touchSlop) continue
                            if (total.y <= 0f || abs(total.y) < abs(total.x)) return@awaitEachGesture
                            claimed = true
                        }
                        change.consume()
                        scope.launch { progress.snapTo((progress.value - d.y / travel).coerceIn(0f, 1f)) }
                    }
                    if (claimed) onRelease(-tracker.calculateVelocity().y / travel)
                }
            }
            // A tap that no card or button took: like B, disarm first, then close.
            .pointerInput(Unit) {
                detectTapGestures { if (armedPkg != null) armedPkg = null else model.open = false }
            },
    ) {
        val side = maxWidth * 0.06f
        val previews = model.previews
        // Previews take the screen's shape, which is the shape of the apps' snapshots.
        val aspect = (maxWidth / maxHeight).coerceIn(0.3f, 3f)
        val previewWidth = minOf((maxWidth * 0.34f).coerceIn(320.dp, 460.dp), maxWidth * 0.8f, maxHeight * 0.5f * aspect)
        // The size of a Recents tile on Home.
        val tileWidth = (maxHeight - LocalEdge.current.y * 2) * 0.355f
        // Apps without a window (services) have no preview: they show as a big icon, like Recents.
        fun hasPreview(app: SwitcherApp) = previews && app.taskId != null
        fun widthOf(app: SwitcherApp?) = if (app != null && hasPreview(app)) previewWidth else tileWidth
        // Each card has a 12 dp gutter on both sides; padding lets the first (most recent) and last app center.
        fun padFor(w: Dp) = ((maxWidth - w - 24.dp) / 2).coerceAtLeast(8.dp)
        val startPadding = padFor(widthOf(ordered.firstOrNull()))
        val endPadding = padFor(widthOf(ordered.lastOrNull()))
        // Cards sit on one line, so previews and icons line up at the bottom. The tallest kind is
        // centered on the screen, with the room every card keeps below it.
        val tallest = if (ordered.any(::hasPreview)) maxOf(previewWidth / aspect, tileWidth) else tileWidth
        val rowBottom = (maxHeight / 2 - tallest / 2 - CARD_BELOW).coerceAtLeast(0.dp)
        val ramBarWidth = (maxWidth * 0.48f).coerceIn(240.dp, 480.dp)
        val density = LocalDensity.current
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val centered = rememberCentered()
        val bringIntoView = remember(centered) {
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                    if (suppressBringIntoView[0]) 0f else centered.calculateScrollDistance(offset, size, containerSize)
            }
        }

        // Top RAM bar layered beneath the apps.
        RamUsageBar(
            apps = ordered,
            freeRamKb = freeRamKb,
            systemRamKb = if (model.settings.switcherSystemRam) systemRamKb else 0L,
            cachedRamKb = if (showCached) cachedRamKb else 0L,
            highlightedPkg = draggedPkg ?: focusedPkg ?: armedPkg,
            width = ramBarWidth,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 20.dp),
        )

        // Full-screen horizontal list layered above the header; slides in/out with fade simultaneously with the background.
        run {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = (1f - progress.value) * size.height / 2f },
                contentAlignment = Alignment.Center,
            ) {
                if (ordered.isEmpty()) {
                    Ico(Res.drawable.ic_recents, Modifier.alpha(0.28f), size = 72.dp)
                } else {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(start = startPadding, end = endPadding, bottom = rowBottom),
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalAlignment = Alignment.Bottom,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(rowFocus)
                                .focusGroup()
                                .onPreviewKeyEvent {
                                    if (it.type == KeyEventType.KeyDown && (it.key == Key.DirectionLeft || it.key == Key.DirectionRight)) {
                                        resumeBringIntoView()
                                    }
                                    false
                                },
                        ) {
                            fun cards(apps: List<SwitcherApp>) = items(apps, key = { it.pkg }) { app ->
                                val req = cardFocuses.getOrPut(app.pkg) { FocusRequester() }
                                SwitcherCard(
                                    app = app,
                                    width = widthOf(app),
                                    previews = hasPreview(app),
                                    cpuPerCore = cpuPerCore,
                                    aspect = aspect,
                                    offscreenPx = screenHeightPx,
                                    armed = armedPkg == app.pkg,
                                    focusRequester = req,
                                    onArm = { armedPkg = app.pkg },
                                    onDisarm = { if (armedPkg == app.pkg) armedPkg = null },
                                    onDragging = { d ->
                                        if (d) draggedPkg = app.pkg
                                        else if (draggedPkg == app.pkg) draggedPkg = null
                                    },
                                    onFocused = { f ->
                                        if (f) {
                                            focusedPkg = app.pkg
                                            lastFocusedPkg = app.pkg
                                        } else if (focusedPkg == app.pkg) {
                                            focusedPkg = null
                                        }
                                    },
                                    onSwitch = {
                                        armedPkg = null
                                        model.open = false
                                        scope.launch { SwitcherRepository.switchTo(context, app) }
                                    },
                                    onClose = { closeOne(app) },
                                    onDown = { runCatching { bottomFocus.requestFocus() } },
                                    modifier = if (animateRemoval) Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null) else Modifier,
                                )
                            }
                            cards(windowed)
                            cards(windowless)
                        }
                    }
                }
            }
        }

        // Bottom bar floating over the list: Close all. Back is B, a swipe down or a tap outside.
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
                .focusRequester(bottomFocus)
                .focusRestorer(closeAllFocus)
                .focusGroup()
                .pointerInput(Unit) { detectTapGestures { } }, // a tap on a disabled Close all doesn't close
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SwitcherActionButton(
                icon = Res.drawable.ic_close,
                label = "Close all",
                enabled = hasClosable,
                emphasized = true,
                modifier = Modifier
                    .focusRequester(closeAllFocus)
                    .onKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (it.key) {
                            Key.DirectionUp -> { if (ordered.isNotEmpty()) focusVisibleCard(lastFocusedPkg); true }
                            Key.DirectionLeft, Key.DirectionRight, Key.DirectionDown -> true
                            else -> false
                        }
                    },
            ) { closeAll() }
        }
    }
}

@Composable
private fun SwitcherCard(
    app: SwitcherApp,
    width: Dp,
    /** Show the app's last screen at [aspect]; false shows a big square icon, like Recents. */
    previews: Boolean,
    /** True: 100% per core (can exceed 100%); false: 0–100% across all cores. */
    cpuPerCore: Boolean,
    aspect: Float,
    offscreenPx: Float,
    armed: Boolean,
    focusRequester: FocusRequester,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onDragging: (Boolean) -> Unit,
    onFocused: (Boolean) -> Unit,
    onSwitch: () -> Unit,
    onClose: () -> Unit,
    onDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scope = rememberCoroutineScope()
    val dragY = remember(app.pkg) { Animatable(0f) }
    var closing by remember(app.pkg) { mutableStateOf(false) }
    val density = LocalDensity.current
    val dismissPx = with(density) { 104.dp.toPx() }
    val motion = MaterialTheme.motionScheme

    fun triggerClose() {
        if (closing) return
        closing = true
        scope.launch {
            dragY.animateTo(-offscreenPx, motion.fastEffectsSpec())
            onClose()
        }
    }

    val armedRaise by animateDpAsState(
        if (armed) (-64).dp else 0.dp,
        motion.fastSpatialSpec(),
        label = "raise",
    )
    val dragProgress = (-dragY.value / dismissPx).coerceIn(0f, 1f)
    val dragging = dragY.value < 0f && !closing
    LaunchedEffect(dragging) { onDragging(dragging) }
    DisposableEffect(Unit) { onDispose { onDragging(false) } }
    val exitFade = if (closing) (1f - (-dragY.value / offscreenPx.coerceAtLeast(1f))).coerceIn(0f, 1f) else 1f
    val closeHint by animateFloatAsState(
        if (closing) exitFade else if (armed) 1f else dragProgress,
        motion.fastEffectsSpec(),
        label = "closeHint",
    )
    val scale by animateFloatAsState(
        when { pressed -> 0.96f; focused -> 1.03f; else -> 1f },
        motion.fastSpatialSpec(),
        label = "scale",
    )
    val c = MaterialTheme.colorScheme
    val previewShape = if (previews) RoundedCornerShape(24.dp) else RoundedCornerShape(width * 0.1f)
    // A service always shows its CPU use, even when idle.
    val shownCpu = if (cpuPerCore) app.cpuPct else app.cpuPct / SwitcherRepository.cpuCores
    val cpuText = remember(shownCpu, app.isBackground) { formatCpu(shownCpu, always = app.isBackground) }

    Box(
        modifier
            .width(width + 24.dp)
    ) {
        // "Close?" prompt floating above the raised card.
        if (closeHint > 0.05f && !closing) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        translationY = armedRaise.toPx() + dragY.value - with(density) { 44.dp.toPx() }
                        alpha = closeHint
                    }
                    .clip(CircleShape)
                    .background(c.primaryContainer)
                    .border(1.dp, c.primary.copy(alpha = 0.55f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Ico(Res.drawable.ic_g_arrow_upward, tint = c.onPrimaryContainer, size = 16.dp)
                Text(
                    "Close?",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onPrimaryContainer,
                )
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = armedRaise.toPx() + dragY.value
                    alpha = if (closing) exitFade else (1f + dragY.value / (offscreenPx * 0.9f)).coerceIn(0.35f, 1f)
                }
                // Horizontal gutter keeps the focus ring inside this layer's bounds when alpha < 1f.
                .padding(horizontal = 12.dp)
                // A tap on the card's name isn't a tap on the background, which closes the switcher.
                .pointerInput(Unit) { detectTapGestures { } }
                .pointerInput(app.pkg) {
                    detectVerticalDragGestures(
                        onDragEnd = {
                            if (dragY.value < -dismissPx) {
                                triggerClose()
                            } else {
                                scope.launch { dragY.animateTo(0f, motion.fastEffectsSpec()) }
                            }
                        },
                        onDragCancel = {
                            if (!closing) scope.launch { dragY.animateTo(0f, motion.fastEffectsSpec()) }
                        },
                    ) { change, dy ->
                        if (closing) return@detectVerticalDragGestures
                        val next = (dragY.value + dy).coerceAtMost(0f)
                        if (next < 0f || dragY.value < 0f) {
                            change.consume()
                            scope.launch { dragY.snapTo(next) }
                        }
                    }
                },
        ) {
            if (previews) {
                // Inline header: app icon + name (+ Service badge + CPU usage).
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))) {
                        AppIcon(app.icon, Modifier.fillMaxSize())
                    }
                    Spacer(Modifier.width(10.dp))
                    CardName(app.label, focused, armed, Modifier.weight(1f))
                    CardStats(app.isBackground, cpuText, Modifier.padding(start = 8.dp))
                }
            } else {
                // Like Recents with names shown: the name above the tile.
                CardName(
                    app.label, focused, armed,
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
                    center = true,
                )
            }
            Spacer(Modifier.height(6.dp))
            // Main preview card: focusable for gamepad (A switches, Up arms -> 2nd Up closes, Down disarms or goes to bottom bar).
            Box(
                Modifier
                    .focusRequester(focusRequester)
                    .fillMaxWidth()
                    .aspectRatio(if (previews) aspect else 1f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .focusRing(focused || closeHint > 0.05f, previewShape, gap = 5.dp, width = 4.dp)
                    .clip(previewShape)
                    .background(c.surfaceContainerHigh)
                    .onFocusChanged {
                        onFocused(it.isFocused)
                        if (!it.isFocused && armed) onDisarm()
                    }
                    .onKeyEvent {
                        if (closing || it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (it.key) {
                            Key.DirectionUp -> {
                                if (armed) triggerClose() else onArm()
                                true
                            }
                            Key.DirectionDown -> {
                                if (armed) onDisarm() else onDown()
                                true
                            }
                            else -> false
                        }
                    }
                    // Stays enabled while closing: a disabled clickable can't hold focus, and Android
                    // would hand it to another card (scrolling to it) before closeOne moves it on.
                    .clickable(interactionSource = interaction, indication = ripple()) { if (!closing) onSwitch() },
                contentAlignment = Alignment.Center,
            ) {
                if (!previews) {
                    AppIcon(app.icon, Modifier.fillMaxSize())
                } else {
                    // The empty card stands in until the preview loads, then the preview fades in.
                    // Fit, not crop: a snapshot of another shape (a rotated app) is padded, not cut.
                    androidx.compose.animation.Crossfade(
                        app.preview, Modifier.fillMaxSize(), MaterialTheme.motionScheme.fastEffectsSpec(), label = "preview",
                    ) { bmp ->
                        if (bmp != null) {
                            Image(
                                bitmap = remember(bmp) { bmp.asImageBitmap() },
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Box(Modifier.fillMaxSize())
                        }
                    }
                }
            }
            // Every card keeps the stats line (shown on icon cards), so all cards line up at the
            // bottom. Its gutter also keeps the focus ring and scale-up inside this layer when alpha < 1f.
            Box(
                Modifier.fillMaxWidth().padding(top = 12.dp).height(CARD_BELOW - 24.dp),
                contentAlignment = Alignment.Center,
            ) { if (!previews) CardStats(app.isBackground, cpuText) }
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun formatRam(kb: Long): String {
    val mb = kb / 1024.0
    return if (mb >= 1024.0) "%.1f GB".format(mb / 1024.0) else "${mb.roundToInt()} MB"
}

/** CPU use as text; null when it's under 1%, unless [always]. */
private fun formatCpu(cpuPct: Float, always: Boolean = false): String? = when {
    cpuPct >= 1f -> "${cpuPct.roundToInt()}% CPU"
    !always -> null
    cpuPct > 0f -> "<1% CPU"
    else -> "0% CPU"
}

@Composable
private fun CardName(label: String, focused: Boolean, armed: Boolean, modifier: Modifier, center: Boolean = false) {
    val c = MaterialTheme.colorScheme
    Text(
        label,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
        color = if (focused || armed) c.primary else c.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (center) TextAlign.Center else null,
        modifier = modifier,
    )
}

/** The Service badge and CPU use, either of which may be missing. */
@Composable
private fun CardStats(service: Boolean, cpuText: String?, modifier: Modifier = Modifier) {
    if (!service && cpuText == null) return
    val c = MaterialTheme.colorScheme
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (service) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(c.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text("Service", style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer, maxLines = 1)
            }
        }
        if (cpuText != null) {
            Text(
                cpuText,
                style = MaterialTheme.typography.labelMedium,
                color = c.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun SwitcherActionButton(
    icon: DrawableResource,
    label: String,
    enabled: Boolean,
    emphasized: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when {
            !enabled -> c.surfaceContainer.copy(alpha = 0.45f)
            emphasized -> c.secondaryContainer
            else -> c.surfaceContainerHigh
        },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val fg = when {
        !enabled -> c.onSurfaceVariant.copy(alpha = 0.45f)
        emphasized -> c.onSecondaryContainer
        else -> c.onSurface
    }
    Row(
        modifier
            .height(52.dp)
            .focusProperties { canFocus = enabled }
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
            .padding(horizontal = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Ico(icon, tint = fg, size = 20.dp)
        Text(label, style = MaterialTheme.typography.titleSmall, color = fg)
    }
}

@Composable
private fun RamUsageBar(
    apps: List<SwitcherApp>,
    freeRamKb: Long,
    /** Shown as its own segment after the apps; 0 hides it, and the bar then spans apps plus free. */
    systemRamKb: Long,
    /** Shown as its own dimmed segment right after system; 0 hides it (counted in free instead). */
    cachedRamKb: Long,
    highlightedPkg: String?,
    width: Dp,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val density = LocalDensity.current
    val activeApps = remember(apps) { apps.filter { it.rssKb > 0L } }
    val appsTotalKb = remember(activeApps) { activeApps.sumOf { it.rssKb } }
    // The bar spans apps + system (when shown) + cached (when shown) + free, so the segments fill it in proportion.
    val denomKb = maxOf(appsTotalKb + systemRamKb + cachedRamKb + freeRamKb, 1L)
    val gap = 3.dp
    val showSystem = systemRamKb > 0L
    val showCached = cachedRamKb > 0L
    // Segments in order: each app, then system, then cached.
    val segKbs = buildList {
        activeApps.forEach { add(it.rssKb) }
        if (showSystem) add(systemRamKb)
        if (showCached) add(cachedRamKb)
    }
    val segCount = segKbs.size

    val hasFreeSpace = segCount == 0 || freeRamKb > 0L
    val initialGapCount = (segCount - 1).coerceAtLeast(0) +
        if (segCount > 0 && hasFreeSpace) 1 else 0
    val availableWidth = (width - gap * initialGapCount).coerceAtLeast(0.dp)
    val minSeg = if (segCount == 0) 0.dp
        else minOf(6.dp, availableWidth / (segCount + if (hasFreeSpace) 1 else 0))

    val rawWidths = segKbs.map { kb ->
        (availableWidth * (kb.toFloat() / denomKb)).coerceAtLeast(minSeg)
    }
    val rawSum = rawWidths.fold(0.dp) { acc, w -> acc + w }
    val initialFree = (availableWidth - rawSum).coerceAtLeast(0.dp)
    val showFree = segCount == 0 || (hasFreeSpace && initialFree >= 4.dp)

    val finalAvailable = if (showFree) {
        availableWidth
    } else {
        (width - gap * (segCount - 1).coerceAtLeast(0)).coerceAtLeast(0.dp)
    }
    val scale = if (rawSum > 0.dp && (!showFree || rawSum > finalAvailable)) finalAvailable / rawSum else 1f
    val targetWidths = rawWidths.map { it * scale }
    val systemIndex = if (showSystem) activeApps.size else -1
    val cachedIndex = if (showCached) activeApps.size + (if (showSystem) 1 else 0) else -1
    val systemWidth = if (systemIndex >= 0) targetWidths[systemIndex] else 0.dp
    val cachedWidth = if (cachedIndex >= 0) targetWidths[cachedIndex] else 0.dp
    val highlightedIndex = activeApps.indexOfFirst { it.pkg == highlightedPkg }.takeIf { it >= 0 }
    val anyHighlighted = highlightedIndex != null

    val lastHighlight = remember {
        object {
            var center = 0.dp
            var label = ""
        }
    }
    if (highlightedIndex != null) {
        val segLeft = targetWidths.take(highlightedIndex).fold(0.dp) { acc, w -> acc + w } + gap * highlightedIndex
        lastHighlight.center = segLeft + targetWidths[highlightedIndex] / 2f
        lastHighlight.label = formatRam(activeApps[highlightedIndex].rssKb)
    }

    val animatedCenter by animateDpAsState(
        lastHighlight.center,
        motion.fastEffectsSpec(),
        label = "ramLabelX",
    )
    val highlightLabelAlpha by animateFloatAsState(
        if (anyHighlighted) 1f else 0f,
        motion.fastEffectsSpec(),
        label = "ramLabelAlpha",
    )
    var appLabelWidthPx by remember { mutableIntStateOf(0) }
    var sysLabelWidthPx by remember { mutableIntStateOf(0) }
    var cachedLabelWidthPx by remember { mutableIntStateOf(0) }
    var freeLabelWidthPx by remember { mutableIntStateOf(0) }
    val barWidthPx = with(density) { width.toPx() }
    val labelGapPx = with(density) { 12.dp.toPx() }

    val sysTargetCenter = if (systemIndex >= 0) {
        targetWidths.take(systemIndex).fold(0.dp) { acc, w -> acc + w } + gap * systemIndex + systemWidth / 2f
    } else 0.dp
    val cachedTargetCenter = if (cachedIndex >= 0) {
        targetWidths.take(cachedIndex).fold(0.dp) { acc, w -> acc + w } + gap * cachedIndex + cachedWidth / 2f
    } else 0.dp
    val sysCenter by animateDpAsState(sysTargetCenter, motion.fastEffectsSpec(), label = "ramSysX")
    val cachedCenter by animateDpAsState(cachedTargetCenter, motion.fastEffectsSpec(), label = "ramCachedX")

    Column(modifier.width(width)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(18.dp),
        ) {
            if (lastHighlight.label.isNotEmpty() && highlightLabelAlpha > 0.01f) {
                Text(
                    lastHighlight.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = c.primary,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .onSizeChanged { appLabelWidthPx = it.width }
                        .graphicsLayer {
                            val centerPx = animatedCenter.toPx()
                            val maxX = (barWidthPx - freeLabelWidthPx - labelGapPx - appLabelWidthPx).coerceAtLeast(0f)
                            translationX = (centerPx - appLabelWidthPx / 2f).coerceIn(0f, maxX)
                            alpha = highlightLabelAlpha
                        },
                )
            }
            val totalRoom = (barWidthPx - freeLabelWidthPx - labelGapPx).coerceAtLeast(0f)
            val bothLabelsFit = !showSystem || !showCached ||
                sysLabelWidthPx + labelGapPx + cachedLabelWidthPx <= totalRoom
            if (showSystem) {
                Text(
                    "System ${formatRam(systemRamKb)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = c.onSurfaceVariant.copy(alpha = 0.75f),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .onSizeChanged { sysLabelWidthPx = it.width }
                        .graphicsLayer {
                            val sysMax = if (showCached && bothLabelsFit) {
                                val cMax = (totalRoom - cachedLabelWidthPx).coerceAtLeast(0f)
                                val cX = (cachedCenter.toPx() - cachedLabelWidthPx / 2f).coerceIn(0f, cMax)
                                (cX - labelGapPx - sysLabelWidthPx).coerceAtLeast(0f)
                            } else {
                                (totalRoom - sysLabelWidthPx).coerceAtLeast(0f)
                            }
                            translationX = (sysCenter.toPx() - sysLabelWidthPx / 2f).coerceIn(0f, sysMax)
                            // Gives way to a highlighted app's size.
                            alpha = 1f - highlightLabelAlpha
                        },
                )
            }
            if (showCached) {
                Text(
                    "Cached ${formatRam(cachedRamKb)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = c.onSurfaceVariant.copy(alpha = 0.55f),
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .onSizeChanged { cachedLabelWidthPx = it.width }
                        .graphicsLayer {
                            val cMax = (totalRoom - cachedLabelWidthPx).coerceAtLeast(0f)
                            var cX = (cachedCenter.toPx() - cachedLabelWidthPx / 2f).coerceIn(0f, cMax)
                            if (showSystem && bothLabelsFit) {
                                val sysMax = (cX - labelGapPx - sysLabelWidthPx).coerceAtLeast(0f)
                                val sX = (sysCenter.toPx() - sysLabelWidthPx / 2f).coerceIn(0f, sysMax)
                                val minCX = sX + sysLabelWidthPx + labelGapPx
                                if (cX < minCX) cX = minCX.coerceAtMost(cMax)
                            }
                            translationX = cX
                            // Gives way to a highlighted app's size, or hides if too narrow to fit alongside System.
                            alpha = if (bothLabelsFit) 1f - highlightLabelAlpha else 0f
                        },
                )
            }
            Text(
                "${formatRam(freeRamKb)} free",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = c.onSurfaceVariant.copy(alpha = 0.75f),
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .onSizeChanged { freeLabelWidthPx = it.width },
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            activeApps.forEachIndexed { index, app ->
                key(app.pkg) {
                    val isHighlighted = app.pkg == highlightedPkg
                    val segWidth by animateDpAsState(
                        targetWidths[index],
                        motion.fastEffectsSpec(),
                        label = "ramW",
                    )
                    val segHeight by animateDpAsState(
                        if (isHighlighted) 12.dp else 8.dp,
                        motion.fastEffectsSpec(),
                        label = "ramH",
                    )
                    val segColor by animateColorAsState(
                        when {
                            isHighlighted -> c.primary
                            anyHighlighted -> c.secondaryContainer.copy(alpha = 0.6f)
                            else -> c.secondaryContainer
                        },
                        motion.fastEffectsSpec(),
                        label = "ramC",
                    )
                    Box(
                        Modifier
                            .width(segWidth)
                            .height(segHeight)
                            .clip(CircleShape)
                            .background(segColor),
                    )
                }
            }
            if (showSystem) {
                val w by animateDpAsState(systemWidth, motion.fastEffectsSpec(), label = "ramSys")
                Box(
                    Modifier
                        .width(w)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(c.onSurfaceVariant.copy(alpha = if (anyHighlighted) 0.30f else 0.45f)),
                )
            }
            if (showCached) {
                val w by animateDpAsState(cachedWidth, motion.fastEffectsSpec(), label = "ramCached")
                Box(
                    Modifier
                        .width(w)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(c.onSurfaceVariant.copy(alpha = if (anyHighlighted) 0.18f else 0.27f)),
                )
            }
            if (showFree) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(c.surfaceContainerHigh),
                )
            }
        }
    }
}

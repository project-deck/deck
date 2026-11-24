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
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.data.SwitcherApp
import dev.ryly.deck.data.SwitcherRepository
import dev.ryly.deck.sys.Shell
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val SEPARATOR_KEY = "__bg_separator__"

@Composable
/**
 * [progress] (0 hidden, 1 open) is owned by App so the Home swipe-up can drive it 1:1.
 * Swiping down anywhere outside a card's own upward drag closes it 1:1; [onRelease] finishes the drag.
 */
fun SwitcherScreen(vm: MainViewModel, progress: Animatable<Float, AnimationVector1D>, onRelease: (velocity: Float) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val layer = LocalFocusLayer.current
    val inputMode = LocalInputModeManager.current.inputMode

    val items = vm.switcherItems
    var armedPkg by remember { mutableStateOf<String?>(null) }
    var focusedPkg by remember { mutableStateOf<String?>(null) }

    val windowed by remember { derivedStateOf { vm.switcherItems.filter { it.taskId != null } } }
    val windowless by remember { derivedStateOf { vm.switcherItems.filter { it.taskId == null } } }
    val ordered by remember { derivedStateOf { windowed + windowless } }
    val closeAllBg = vm.settings.closeAllBackground
    val hasClosable = if (closeAllBg) ordered.isNotEmpty() else items.any { !it.isBackground }

    BackHandler {
        if (armedPkg != null) armedPkg = null else vm.switcherOpen = false
    }

    val motion = MaterialTheme.motionScheme

    val cardFocuses = remember { HashMap<String, FocusRequester>() }
    val rowFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    val closeAllFocus = remember { FocusRequester() }
    val bottomFocus = remember { FocusRequester() }

    fun focusVisibleCard(preferPkg: String? = null) {
        if (preferPkg != null && ordered.any { it.pkg == preferPkg }) {
            if (runCatching { cardFocuses[preferPkg]?.requestFocus() }.isSuccess) return
        }
        val visiblePkg = listState.layoutInfo.visibleItemsInfo
            .firstOrNull { it.key is String && it.key != SEPARATOR_KEY }
            ?.key as? String
        val target = visiblePkg ?: ordered.firstOrNull()?.pkg
        if (target != null) {
            runCatching { cardFocuses[target]?.requestFocus() }
        } else {
            runCatching { backFocus.requestFocus() }
        }
    }

    // Recover gamepad focus reliably when opening with touch or switching back from touch to d-pad.
    LaunchedEffect(inputMode, ordered.isEmpty()) {
        if (inputMode == InputMode.Touch) {
            armedPkg = null
            return@LaunchedEffect
        }
        delay(60)
        if (layer?.hasFocus != true) focusVisibleCard(focusedPkg)
    }

    fun closeOne(app: SwitcherApp) {
        val currentOrder = ordered
        val idx = currentOrder.indexOfFirst { it.pkg == app.pkg }
        val nextPkg = currentOrder.getOrNull(idx + 1)?.pkg ?: currentOrder.getOrNull(idx - 1)?.pkg
        if (armedPkg == app.pkg) armedPkg = null
        vm.switcherItems = vm.switcherItems.filterNot { it.pkg == app.pkg }
        scope.launch { SwitcherRepository.close(context, listOf(app)) }
        if (inputMode != InputMode.Touch) {
            scope.launch {
                delay(60)
                if (nextPkg != null) focusVisibleCard(nextPkg) else runCatching { backFocus.requestFocus() }
            }
        }
    }

    fun closeAll() {
        val toClose = if (closeAllBg) ordered else items.filter { !it.isBackground }
        if (toClose.isEmpty()) return
        armedPkg = null
        val remaining = if (closeAllBg) emptyList() else items.filter { it.isBackground }
        vm.switcherItems = remaining
        scope.launch { SwitcherRepository.close(context, toClose) }
        if (inputMode != InputMode.Touch) {
            scope.launch {
                delay(60)
                if (remaining.isNotEmpty()) focusVisibleCard(remaining.first().pkg)
                else runCatching { backFocus.requestFocus() }
            }
        }
    }

    val mem = vm.switcherMemory
    val totalRamKb = mem.totalKb.coerceAtLeast(1L)
    val currentAppsKb = items.sumOf { it.rssKb }
    val reclaimedKb = (mem.initialAppsKb - currentAppsKb).coerceAtLeast(0L)
    // Everything that isn't free or a listed app: system plus cached processes not shown in the switcher.
    val otherRamKb = (totalRamKb - mem.availKb - mem.initialAppsKb).coerceAtLeast(0L)
    val cachedRamKb = mem.cachedKb.coerceIn(0L, otherRamKb)
    val systemRamKb = (otherRamKb - cachedRamKb).coerceAtLeast(0L)
    val showCached = vm.settings.switcherCachedRam
    // Cached apps are freed by Android on demand, so count them as free unless the user asks to show them.
    val freeRamKb = (mem.availKb + (if (showCached) 0L else cachedRamKb) + reclaimedKb).coerceAtMost(totalRamKb)

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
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
            },
    ) {
        val side = maxWidth * 0.06f
        val cardWidth = (maxWidth * 0.34f).coerceIn(320.dp, 460.dp)
        val ramBarWidth = (maxWidth * 0.48f).coerceIn(240.dp, 480.dp)
        val density = LocalDensity.current
        val screenHeightPx = with(density) { maxHeight.toPx() }
        val keepMargin = remember(density, side) {
            val m = with(density) { side.toPx() }
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val start = offset - m
                    val end = offset + size + m - containerSize
                    return when { start < 0 -> start; end > 0 -> end; else -> 0f }
                }
            }
        }

        // Top RAM bar layered beneath the apps and abduction glow.
        RamUsageBar(
            apps = ordered,
            freeRamKb = freeRamKb,
            systemRamKb = if (vm.settings.switcherSystemRam) systemRamKb else 0L,
            cachedRamKb = if (showCached) cachedRamKb else 0L,
            highlightedPkg = focusedPkg ?: armedPkg,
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
                    CompositionLocalProvider(LocalBringIntoViewSpec provides keepMargin) {
                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = (side - 12.dp).coerceAtLeast(8.dp)),
                            horizontalArrangement = Arrangement.spacedBy(0.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxSize()
                                .focusRequester(rowFocus)
                                .focusGroup(),
                        ) {
                            items(windowed, key = { it.pkg }) { app ->
                                val req = cardFocuses.getOrPut(app.pkg) { FocusRequester() }
                                SwitcherCard(
                                    app = app,
                                    width = cardWidth,
                                    offscreenPx = screenHeightPx,
                                    armed = armedPkg == app.pkg,
                                    focusRequester = req,
                                    onArm = { armedPkg = app.pkg },
                                    onDisarm = { if (armedPkg == app.pkg) armedPkg = null },
                                    onFocused = { f ->
                                        if (f) focusedPkg = app.pkg
                                        else if (focusedPkg == app.pkg) focusedPkg = null
                                    },
                                    onSwitch = {
                                        armedPkg = null
                                        vm.switcherOpen = false
                                        scope.launch { SwitcherRepository.switchTo(context, app) }
                                    },
                                    onClose = { closeOne(app) },
                                    onDown = { runCatching { bottomFocus.requestFocus() } },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                            if (windowed.isNotEmpty() && windowless.isNotEmpty()) {
                                item(key = SEPARATOR_KEY) {
                                    Box(
                                        Modifier
                                            .padding(horizontal = 12.dp)
                                            .width(2.dp)
                                            .height(172.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                                    )
                                }
                            }
                            items(windowless, key = { it.pkg }) { app ->
                                val req = cardFocuses.getOrPut(app.pkg) { FocusRequester() }
                                SwitcherCard(
                                    app = app,
                                    width = cardWidth,
                                    offscreenPx = screenHeightPx,
                                    armed = armedPkg == app.pkg,
                                    focusRequester = req,
                                    onArm = { armedPkg = app.pkg },
                                    onDisarm = { if (armedPkg == app.pkg) armedPkg = null },
                                    onFocused = { f ->
                                        if (f) focusedPkg = app.pkg
                                        else if (focusedPkg == app.pkg) focusedPkg = null
                                    },
                                    onSwitch = {
                                        armedPkg = null
                                        vm.switcherOpen = false
                                        scope.launch { SwitcherRepository.switchTo(context, app) }
                                    },
                                    onClose = { closeOne(app) },
                                    onDown = { runCatching { bottomFocus.requestFocus() } },
                                    modifier = Modifier.animateItem(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom bar floating over the list: Back and Close all.
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp)
                .focusRequester(bottomFocus)
                .focusRestorer(if (hasClosable) closeAllFocus else backFocus)
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SwitcherActionButton(
                icon = Res.drawable.ic_arrow_back,
                label = "Back",
                enabled = true,
                emphasized = false,
                modifier = Modifier
                    .focusRequester(backFocus)
                    .onKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (it.key) {
                            Key.DirectionUp -> { if (ordered.isNotEmpty()) focusVisibleCard(focusedPkg); true }
                            Key.DirectionRight -> { if (hasClosable) runCatching { closeAllFocus.requestFocus() }; true }
                            Key.DirectionLeft, Key.DirectionDown -> true
                            else -> false
                        }
                    },
            ) { vm.switcherOpen = false }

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
                            Key.DirectionUp -> { if (ordered.isNotEmpty()) focusVisibleCard(focusedPkg); true }
                            Key.DirectionLeft -> { runCatching { backFocus.requestFocus() }; true }
                            Key.DirectionRight, Key.DirectionDown -> true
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
    offscreenPx: Float,
    armed: Boolean,
    focusRequester: FocusRequester,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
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
    val exitFade = if (closing) (1f - (-dragY.value / offscreenPx.coerceAtLeast(1f))).coerceIn(0f, 1f) else 1f
    val abductGlow by animateFloatAsState(
        if (closing) exitFade else if (armed) 1f else dragProgress,
        motion.fastEffectsSpec(),
        label = "abduct",
    )
    val scale by animateFloatAsState(
        when { pressed -> 0.96f; focused -> 1.03f; else -> 1f },
        motion.fastSpatialSpec(),
        label = "scale",
    )
    val c = MaterialTheme.colorScheme
    val previewShape = RoundedCornerShape(24.dp)
    val cpuText = remember(app.cpuPct) { formatCpu(app.cpuPct) }
    val beamColor = c.primary

    Box(
        modifier
            .width(width + 24.dp)
            .drawBehind {
                if (abductGlow <= 0.01f) return@drawBehind
                val liftPx = armedRaise.toPx() + dragY.value
                // UFO tractor-beam cone pouring down from above onto the raised card, in theme colors.
                val beamTopY = -size.height * 0.95f
                val beamBottomY = (size.height * 0.92f + liftPx).coerceAtLeast(beamTopY + 1f)
                val topHalf = size.width * 0.18f
                val bottomHalf = size.width * 0.62f
                val cx = size.width / 2f
                val cone = Path().apply {
                    moveTo(cx - topHalf, beamTopY)
                    lineTo(cx + topHalf, beamTopY)
                    lineTo(cx + bottomHalf, beamBottomY)
                    lineTo(cx - bottomHalf, beamBottomY)
                    close()
                }
                drawPath(
                    cone,
                    brush = Brush.verticalGradient(
                        0.0f to beamColor.copy(alpha = 0.50f * abductGlow),
                        0.45f to beamColor.copy(alpha = 0.24f * abductGlow),
                        0.82f to beamColor.copy(alpha = 0.10f * abductGlow),
                        1.0f to Color.Transparent,
                        startY = beamTopY,
                        endY = beamBottomY,
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        0.0f to beamColor.copy(alpha = 0.30f * abductGlow),
                        1.0f to Color.Transparent,
                        center = Offset(cx, size.height * 0.45f + liftPx),
                        radius = size.width * 0.65f,
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(cx, size.height * 0.45f + liftPx),
                )
            },
    ) {
        // "Close?" abduction prompt floating in the beam above the card, using theme colors.
        if (abductGlow > 0.05f && !closing) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .graphicsLayer {
                        translationY = armedRaise.toPx() + dragY.value - with(density) { 44.dp.toPx() }
                        alpha = abductGlow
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
                Text(
                    app.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (focused) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (focused || armed) c.primary else c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (app.isBackground) {
                    Spacer(Modifier.width(8.dp))
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(c.primaryContainer)
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                    ) {
                        Text("Service", style = MaterialTheme.typography.labelSmall, color = c.onPrimaryContainer)
                    }
                }
                if (cpuText != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        cpuText,
                        style = MaterialTheme.typography.labelMedium,
                        color = c.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            // Main preview card: focusable for gamepad (A switches, Up arms -> 2nd Up closes, Down disarms or goes to bottom bar).
            Box(
                Modifier
                    .focusRequester(focusRequester)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .focusRing(focused || abductGlow > 0.05f, previewShape, gap = 5.dp, width = 4.dp)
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
                    .clickable(interactionSource = interaction, indication = ripple(), enabled = !closing, onClick = onSwitch),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = app.preview
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(18.dp))) {
                        AppIcon(app.icon, Modifier.fillMaxSize())
                    }
                }
            }
            // Bottom gutter keeps the focus ring + scale-up inside this layer's bounds when alpha < 1f.
            Spacer(Modifier.height(12.dp))
        }
    }
}

private fun formatRam(kb: Long): String {
    val mb = kb / 1024.0
    return if (mb >= 1024.0) "%.1f GB".format(mb / 1024.0) else "${mb.roundToInt()} MB"
}

private fun formatCpu(cpuPct: Float): String? =
    if (cpuPct >= 1f) "${cpuPct.roundToInt()}% CPU" else null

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

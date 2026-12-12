package dev.ryly.deck.ui

import androidx.compose.foundation.layout.wrapContentHeight

import dev.ryly.deck.data.IconRef
import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.SettingsSection
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.QuickButton
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.sys.NetType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

// Layout fractions measured from the Switch 2 home screen (relative to screen height/width).
private const val ROW_TOP = 0.275f
private const val TILE = 0.355f
private const val DOCK_CENTER = 0.776f
private const val SIDE = 0.083f

private data class FocusedTile(val key: String, val label: String, val icon: IconRef?)

private sealed interface HomeFocus {
    data object Notifications : HomeFocus
    data class Recent(val key: String) : HomeFocus
    data class Dock(val key: String) : HomeFocus
}

private val WRAP_EASING = CubicBezierEasing(0.2f, 0f, 0f, 1f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val recents = vm.recents
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var focusedKey by remember { mutableStateOf<String?>(null) }
    /** Last focused tile in Recents, so Down from the Notifications icon returns to it. */
    var lastRecentKey by remember { mutableStateOf<String?>(null) }
    /** Last focused element on Home, so opening and closing an overlay (e.g. All apps via X/Y) keeps focus put. */
    var lastHomeFocus by remember { mutableStateOf<HomeFocus?>(null) }
    val notifFocus = remember { FocusRequester() }
    /** Per-tile center X in root coordinates, so outgoing/incoming titles each stay over their own tile. */
    val tileCenters = remember { mutableStateMapOf<String, Float>() }
    val tileFocuses = remember { HashMap<String, FocusRequester>() }
    var focusedButton by remember { mutableStateOf<Pair<String, String>?>(null) }
    val buttonCenters = remember { mutableStateMapOf<String, Float>() }
    var touchedKey by remember { mutableStateOf<String?>(null) }
    var wrapping by remember { mutableStateOf(false) }
    var wrapJob by remember { mutableStateOf<Job?>(null) }
    var ignoreRepeatKey by remember { mutableStateOf<Key?>(null) }
    val inputModes = LocalInputModeManager.current
    val inputMode = inputModes.inputMode
    LaunchedEffect(inputMode, vm.allApps, vm.settingsOpen, vm.panel) {
        if (inputMode != InputMode.Touch || vm.allApps || vm.settingsOpen || vm.panel != null) touchedKey = null
        if (inputMode == InputMode.Touch && vm.onPlainHome) lastHomeFocus = null
    }

    // The most recent app is focused by default: on start, on Home, on returning from an app, and
    // whenever the most recent app changes (lazy lists otherwise keep the old first item in view
    // after a reorder). Under touch, focus can't land on a tile, so autoFocus() retries when the
    // gamepad is first used.
    val firstTile = autoFocus()
    // Quick bar buttons by key, so focus can go back to the one that opened something.
    val buttons = remember { mutableMapOf<String, FocusRequester>() }
    fun focusButton(): Boolean {
        val r = vm.homeButton?.let { buttons[it] } ?: return false
        val ok = runCatching { r.requestFocus() }.getOrDefault(false)
        if (ok) vm.homeButton = null
        return ok
    }
    fun focusRecentAt(targetIndex: Int) {
        // Read live: this also runs from the focus layer's restore callback, which can hold an
        // older composition's helpers (see restoreHomeFocus).
        val recents = vm.recents
        val total = recents.size + 1
        if (targetIndex !in 0 until total) return
        val key = if (targetIndex < recents.size) recents[targetIndex].key else "all"
        val existing = tileFocuses[key]
        if (existing != null && listState.layoutInfo.visibleItemsInfo.any { it.index == targetIndex } &&
            runCatching { existing.requestFocus() }.getOrDefault(false)) return
        wrapJob?.cancel()
        wrapJob = scope.launch {
            listState.scrollToItem(targetIndex)
            repeat(4) {
                withFrameNanos { }
                val r = tileFocuses[key]
                if (r != null && runCatching { r.requestFocus() }.getOrDefault(false)) return@launch
            }
        }
    }
    fun wrapToRecent(targetIndex: Int, direction: Key) {
        val total = recents.size + 1
        if (targetIndex !in 0 until total) return
        val key = if (targetIndex < recents.size) recents[targetIndex].key else "all"
        ignoreRepeatKey = direction
        val info = listState.layoutInfo
        val itemPx = info.visibleItemsInfo.firstOrNull()?.size ?: 0
        val viewport = info.viewportSize.width
        val stride = itemPx + info.mainAxisItemSpacing
        val contentExtent = if (itemPx > 0) total * itemPx + (total - 1) * info.mainAxisItemSpacing else 0
        val maxScroll = (contentExtent + info.beforeContentPadding + info.afterContentPadding - viewport).coerceAtLeast(0)
        val currentScroll = listState.firstVisibleItemIndex * stride + listState.firstVisibleItemScrollOffset
        val delta = if (targetIndex == 0) -currentScroll.toFloat() else (maxScroll - currentScroll).toFloat()
        if (itemPx > 0 && abs(delta) < 1f) {
            tileFocuses[key]?.let { if (runCatching { it.requestFocus() }.getOrDefault(false)) return }
        }
        wrapJob?.cancel()
        wrapJob = scope.launch {
            wrapping = true
            try {
                if (itemPx > 0 && abs(delta) >= 1f) {
                    val durationMs = (160 + (abs(delta) / viewport.coerceAtLeast(1)) * 45f).roundToInt().coerceIn(180, 260)
                    listState.animateScrollBy(delta, tween(durationMs, easing = WRAP_EASING))
                }
                if (targetIndex == 0 && (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0)) {
                    listState.scrollToItem(0)
                } else if (targetIndex == total - 1 && listState.layoutInfo.visibleItemsInfo.none { it.index == targetIndex }) {
                    listState.scrollToItem(targetIndex)
                }
                val direct = tileFocuses[key]
                if (direct != null && runCatching { direct.requestFocus() }.getOrDefault(false)) return@launch
                repeat(4) {
                    withFrameNanos { }
                    val r = tileFocuses[key]
                    if (r != null && runCatching { r.requestFocus() }.getOrDefault(false)) return@launch
                }
            } finally {
                wrapping = false
            }
        }
    }
    fun focusLastRecent() {
        val idx = lastRecentKey?.let { k ->
            if (k == "all") recents.size else recents.indexOfFirst { it.key == k }.takeIf { it >= 0 }
        } ?: 0
        focusRecentAt(idx)
    }
    fun focusNearestRecent(x: Float) {
        val bestKey = listState.layoutInfo.visibleItemsInfo.minByOrNull { info ->
            val k = info.key as? String
            val cx = k?.let(tileCenters::get) ?: Float.MAX_VALUE
            abs(cx - x)
        }?.key as? String
        val bestReq = bestKey?.let(tileFocuses::get)
        if (bestReq != null && runCatching { bestReq.requestFocus() }.getOrDefault(false)) return
        focusRecentAt(0)
    }
    fun restoreHomeFocus(): Boolean {
        // Read live, not the composition's `recents`: rememberUpdatedState(::restoreHomeFocus)
        // below can keep the reference from the first composition, when Recents was still empty,
        // and the last tile then isn't found (focus went to the notifications icon instead).
        val recents = vm.recents
        if (focusButton()) return true
        return when (val target = lastHomeFocus) {
            HomeFocus.Notifications -> runCatching { notifFocus.requestFocus() }.getOrDefault(false)
            is HomeFocus.Dock -> buttons[target.key]?.let { runCatching { it.requestFocus() }.getOrDefault(false) } == true
            is HomeFocus.Recent -> {
                val idx = if (target.key == "all") recents.size
                else recents.indexOfFirst { it.key == target.key }.takeIf { it >= 0 } ?: 0
                val key = if (idx < recents.size) recents[idx].key else "all"
                val req = tileFocuses[key]
                if (req != null && listState.layoutInfo.visibleItemsInfo.any { it.index == idx } &&
                    runCatching { req.requestFocus() }.getOrDefault(false)) {
                    true
                } else {
                    focusRecentAt(idx)
                    true
                }
            }
            null -> false
        }
    }
    LaunchedEffect(vm.resetTick, recents.firstOrNull()?.key) {
        wrapJob?.cancel()
        touchedKey = null
        val firstKey = recents.firstOrNull()?.key
        lastRecentKey = firstKey
        if (vm.homeButton == null) lastHomeFocus = firstKey?.let(HomeFocus::Recent)
        listState.scrollToItem(0)
        if (vm.homeButton == null && vm.onPlainHome && inputMode == InputMode.Keyboard && recents.isNotEmpty()) {
            withFrameNanos { }
            runCatching { firstTile.requestFocus() }
        }
        // Land after FocusLayer's own restore (80 ms) when an overlay just closed.
        delay(120)
        if (focusButton()) return@LaunchedEffect
        if (!vm.onPlainHome || recents.isEmpty()) return@LaunchedEffect
        // Android starts the window in touch mode, where tiles can't take focus. Leave it once,
        // on start, so the first recent app shows as focused.
        if (!vm.startFocused) { vm.startFocused = true; inputModes.requestInputMode(InputMode.Keyboard) }
        runCatching { firstTile.requestFocus() }
    }
    // Back on Home from Gallery, Settings or a panel: the button that opened it, if a button did.
    LaunchedEffect(vm.onPlainHome) {
        if (!vm.onPlainHome || inputMode != InputMode.Keyboard) return@LaunchedEffect
        delay(120)
        focusButton()
    }
    // A d-pad press with nothing focused (MainActivity) lands on the first recent app.
    val layer = LocalFocusLayer.current
    val currentRestore by rememberUpdatedState(::restoreHomeFocus)
    DisposableEffect(layer) {
        val cb = { currentRestore() }
        layer?.restoreFocus = cb
        onDispose { if (layer?.restoreFocus === cb) layer.restoreFocus = null }
    }
    LaunchedEffect(layer?.hasFocus) { vm.homeHasFocus = layer?.hasFocus == true }
    LaunchedEffect(vm.focusFirstTick) {
        if (vm.focusFirstTick == 0 || recents.isEmpty()) return@LaunchedEffect
        wrapJob?.cancel()
        val firstKey = recents.firstOrNull()?.key
        lastRecentKey = firstKey
        lastHomeFocus = firstKey?.let(HomeFocus::Recent)
        listState.scrollToItem(0)
        withFrameNanos { }
        runCatching { firstTile.requestFocus() }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Focus entering Home with nothing to restore goes to the first recent app, not to
            // whatever comes first in the tree (the notifications icon in the status bar).
            .focusRestorer(firstTile)
            .focusGroup()
            .pointerInput(Unit) { detectTapGestures { touchedKey = null } },
    ) {
        // Laid out in the 100% box; Recents scrolls out to the screen's edges.
        val edge = LocalEdge.current
        val h = maxHeight - edge.y * 2
        val w = maxWidth - edge.x * 2
        val tile = h * TILE
        val side = w * SIDE
        val gap = w * 0.019f

        StatusBar(
            vm,
            Modifier
                .fillMaxWidth()
                .padding(top = edge.y + h * 0.107f - 18.dp)
                .padding(horizontal = edge.x + w * 0.045f),
            notifFocus = notifFocus,
            onNotificationsDown = { focusLastRecent() },
            onNotificationsFocus = { if (it) lastHomeFocus = HomeFocus.Notifications },
        )

        // Name of the focused tile, centered over it (unless every tile shows its own).
        val allNames = vm.settings.recentNames == dev.ryly.deck.data.RecentNames.ALWAYS
        val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        val activeTile = if (wrapping) null else when (val k = focusedKey ?: touchedKey) {
            null -> null
            "all" -> FocusedTile("all", "All apps", null)
            else -> recents.find { it.key == k }?.let { FocusedTile(it.key, it.label, it.hostIcon) }
        }
        AnimatedContent(
            activeTile.takeUnless { allNames },
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            contentKey = { it?.key },
            // Sits well clear of the focused tile's ring (the tile scales up on focus).
            modifier = Modifier.fillMaxWidth().offset(y = edge.y + h * ROW_TOP - 50.dp),
            label = "title",
        ) { t ->
            if (t != null) {
                var x by remember(t.key) { mutableStateOf(tileCenters[t.key]) }
                tileCenters[t.key]?.let { x = it }
                x?.let {
                    CenteredAt(
                        t.label,
                        it,
                        MaterialTheme.colorScheme.primary,
                        (tile * 1.6f),
                        icon = t.icon,
                    )
                }
            }
        }

        // Keep ~60% (between 1/2 and 2/3) of the next tile in view ahead of the focused tile.
        val lookahead = maxOf(edge.x + side, edge.x + gap + tile * 0.6f)
        val totalCount = recents.size + 1
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(lookahead)) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = edge.x + side, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(gap),
                modifier = Modifier
                    .fillMaxWidth()
                    // Names sit above the tiles; lift the row so the tiles stay where they were.
                    .offset(y = edge.y + h * ROW_TOP - 16.dp - if (allNames) NAME_SPACE else 0.dp)
                    .onPreviewKeyEvent {
                        if (it.type == KeyEventType.KeyUp && it.key == ignoreRepeatKey) {
                            ignoreRepeatKey = null
                            return@onPreviewKeyEvent false
                        }
                        if (it.type == KeyEventType.KeyDown) {
                            if (wrapping) {
                                when (it.key) {
                                    Key.DirectionLeft, Key.DirectionRight -> return@onPreviewKeyEvent true
                                    Key.DirectionUp, Key.DirectionDown -> wrapJob?.cancel()
                                    else -> {}
                                }
                            }
                            if (it.key == ignoreRepeatKey) {
                                if (it.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                                ignoreRepeatKey = null
                            }
                        }
                        false
                    },
            ) {
                itemsIndexed(recents, key = { _, a -> a.key }) { index, app ->
                    val req = remember(app.key) { FocusRequester() }
                    DisposableEffect(app.key, req) {
                        tileFocuses[app.key] = req
                        onDispose { if (tileFocuses[app.key] === req) tileFocuses.remove(app.key) }
                    }
                    TileName(if (allNames) app.label else null, tile, focusedKey == app.key, app.hostIcon, Modifier.animateItem()) {
                        AppTile(
                            size = tile,
                            selected = touchedKey == app.key,
                            onSelect = { touchedKey = app.key },
                            onClick = { touchedKey = null; vm.homeButton = null; vm.launch(app) },
                            onOptions = { vm.panel = Panel.AppOptions(app) },
                            onCenterX = { x -> tileCenters[app.key] = x },
                            onFocusChange = { isFocused ->
                                if (isFocused) {
                                    focusedKey = app.key
                                    lastRecentKey = app.key
                                    lastHomeFocus = HomeFocus.Recent(app.key)
                                } else if (focusedKey == app.key) {
                                    focusedKey = null
                                }
                            },
                            onDisposeTile = {
                                if (focusedKey == app.key) focusedKey = null
                            },
                            modifier = Modifier
                                .focusRequester(req)
                                .then(if (index == 0) Modifier.focusRequester(firstTile) else Modifier)
                                .then(
                                    if (index == 0) Modifier
                                        .focusProperties { left = FocusRequester.Cancel }
                                        .onPreviewKeyEvent {
                                            if (it.key == Key.DirectionLeft && it.type == KeyEventType.KeyDown) {
                                                // Fresh press wraps to the end; holding Left stops at the start.
                                                if (it.nativeKeyEvent.repeatCount == 0 && totalCount > 1) wrapToRecent(totalCount - 1, Key.DirectionLeft)
                                                true
                                            } else false
                                        } else Modifier,
                                ),
                        ) { AppIcon(app.icon, Modifier.fillMaxSize(), fill = app.fillIcon) }
                    }
                }
                item(key = "all") {
                    val req = remember { FocusRequester() }
                    DisposableEffect(req) {
                        tileFocuses["all"] = req
                        onDispose { if (tileFocuses["all"] === req) tileFocuses.remove("all") }
                    }
                    TileName(if (allNames) "All apps" else null, tile, focusedKey == "all") {
                        AppTile(
                            size = tile,
                            onClick = { touchedKey = null; vm.homeButton = null; vm.allApps = true },
                            onOptions = {},
                            onCenterX = { x -> tileCenters["all"] = x },
                            onFocusChange = { isFocused ->
                                if (isFocused) {
                                    focusedKey = "all"
                                    lastRecentKey = "all"
                                    lastHomeFocus = HomeFocus.Recent("all")
                                } else if (focusedKey == "all") {
                                    focusedKey = null
                                }
                            },
                            onDisposeTile = {
                                if (focusedKey == "all") focusedKey = null
                            },
                            modifier = Modifier
                                .focusRequester(req)
                                .then(if (recents.isEmpty()) Modifier.focusRequester(firstTile) else Modifier)
                                .focusProperties {
                                    right = FocusRequester.Cancel
                                    if (recents.isEmpty()) left = FocusRequester.Cancel
                                }
                                .onPreviewKeyEvent {
                                    if (it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) {
                                        // Fresh press wraps to the start; holding Right stops at the end.
                                        if (it.nativeKeyEvent.repeatCount == 0 && totalCount > 1) wrapToRecent(0, Key.DirectionRight)
                                        true
                                    } else false
                                },
                        ) { AllAppsArt(tile) }
                    }
                }
            }
        }

        val dockH = 88.dp
        SystemDock(
            vm, context,
            buttons = buttons,
            onCenterX = { key, x -> buttonCenters[key] = x },
            onFocus = { key, label ->
                focusedButton = key to label
                lastHomeFocus = HomeFocus.Dock(key)
            },
            onBlur = { key -> if (focusedButton?.first == key) focusedButton = null },
            onUp = { x -> focusNearestRecent(x) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = edge.y + h * DOCK_CENTER - dockH / 2)
                .height(dockH),
        )
        AnimatedContent(
            focusedButton,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            contentKey = { it?.first },
            modifier = Modifier.fillMaxWidth().offset(y = edge.y + h * DOCK_CENTER + dockH / 2 + 10.dp),
            label = "btn",
        ) { b ->
            if (b != null) {
                var x by remember(b.first) { mutableStateOf(buttonCenters[b.first]) }
                buttonCenters[b.first]?.let { x = it }
                x?.let { CenteredAt(b.second, it, MaterialTheme.colorScheme.primary, 220.dp, small = true) }
            }
        }
    }
}

/**
 * Home as a still picture, laid out exactly like [LauncherScreen]: the real status bar and Quick
 * bar with nothing live in them, and blank tiles for Recents. The wizard's Size step shows it
 * full screen. Nothing in it takes focus or touches.
 */
@Composable
fun HomePreview(vm: MainViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxSize().background(c.background)) {
        val edge = LocalEdge.current
        val h = maxHeight - edge.y * 2
        val w = maxWidth - edge.x * 2
        val tile = h * TILE
        val gap = w * 0.019f
        StatusBar(
            vm,
            Modifier.fillMaxWidth().padding(top = edge.y + h * 0.107f - 18.dp).padding(horizontal = edge.x + w * 0.045f),
            still = true,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = edge.x + w * SIDE, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(gap),
            userScrollEnabled = false,
            modifier = Modifier.fillMaxWidth().offset(y = edge.y + h * ROW_TOP - 16.dp),
        ) {
            items(((maxWidth - edge.x - w * SIDE) / (tile + gap)).toInt() + 1) {
                Box(Modifier.size(tile).clip(RoundedCornerShape(tile * 0.1f)).background(c.surfaceContainerHigh))
            }
        }
        val dockH = 88.dp
        SystemDock(
            vm, context, onCenterX = { _, _ -> }, onFocus = { _, _ -> }, onBlur = {}, onUp = {}, still = true,
            modifier = Modifier.align(Alignment.TopCenter).offset(y = edge.y + h * DOCK_CENTER - dockH / 2).height(dockH),
        )
    }
}

@Composable
private fun CenteredAt(
    text: String,
    x: Float,
    color: Color,
    maxWidth: Dp,
    small: Boolean = false,
    icon: IconRef? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, maxWidth = maxWidth.roundToPx()))
            layout(c.maxWidth, p.height) {
                val px = (x - p.width / 2f).roundToInt().coerceIn(16, (c.maxWidth - p.width - 16).coerceAtLeast(16))
                p.place(px, 0)
            }
        },
    ) { TileLabelContent(text, color, small, icon) }
}

/** A tile's name: the host app's icon (for shortcuts) and the name. Shared by the focused name and all names. */
@Composable
private fun androidx.compose.foundation.layout.RowScope.TileLabelContent(text: String, color: Color, small: Boolean, icon: IconRef?) {
    if (icon != null) Box(Modifier.size(if (small) 18.dp else 28.dp).clip(RoundedCornerShape(8.dp))) { AppIcon(icon, Modifier.fillMaxSize()) }
    Text(
        text,
        style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f, fill = false),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    size: Dp,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    onCenterX: (Float) -> Unit,
    onFocusChange: (Boolean) -> Unit,
    onDisposeTile: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || selected
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(
        when {
            pressed -> 0.95f; active -> 1.04f; else -> 1f
        }, motion.fastSpatialSpec(), label = "scale",
    )
    val shape = RoundedCornerShape(size * 0.1f)

    DisposableEffect(Unit) { onDispose { onDisposeTile() } }

    Box(
        modifier
            .size(size)
            .onGloballyPositioned { onCenterX(it.positionInRoot().x + it.size.width / 2f) }
            .onFocusChanged { onFocusChange(it.isFocused) }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(active, shape, gap = 5.dp, width = 4.dp)
            .clip(shape)
            .onKeyEvent {
                if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) {
                    onOptions(); true
                } else false
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { if (onSelect != null && !active) onSelect() else onClick() },
                onLongClick = onOptions,
            ),
    ) { content() }
}

@Composable
private fun AllAppsArt(tile: Dp) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(tile * 0.5f)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Ico(Res.drawable.ic_apps, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = tile * 0.18f) }
    }
}

/** Fixed icon hues for the dock, toned for the current light/dark scheme. */
private enum class Hue(val dark: Long, val light: Long) {
    PURPLE(0xFFC58AF9, 0xFF8430CE),
    ORANGE(0xFFFFB86B, 0xFFE8710A),
    CYAN(0xFF5ED4E6, 0xFF00838F),
    BLUE(0xFF8AB4F8, 0xFF1A73E8),
    AMBER(0xFFFDD663, 0xFFC26401),
    GREEN(0xFF81C995, 0xFF1E8E3E),
    PINK(0xFFFF8BCB, 0xFFC2185B),
}

@Composable
private fun SystemDock(
    vm: MainViewModel,
    context: Context,
    onCenterX: (key: String, Float) -> Unit,
    onFocus: (key: String, label: String) -> Unit,
    onBlur: (key: String) -> Unit,
    onUp: (centerX: Float) -> Unit,
    modifier: Modifier,
    still: Boolean = false,
    buttons: MutableMap<String, FocusRequester>? = null,
) {
    fun start(i: Intent) = runCatching { context.startActivity(i) }
    val c = MaterialTheme.colorScheme
    val colorful = vm.settings.colorfulButtons
    val dark = c.isDark
    fun tint(h: Hue?) = when {
        h == null || !colorful -> c.onSurfaceVariant
        else -> Color(if (dark) h.dark else h.light)
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(if (dark) c.surfaceContainer else c.surfaceContainerLowest)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun B(
            key: String, icon: DrawableResource, label: String, hue: Hue?, filled: Boolean = false, dim: Boolean = false,
            onLong: (() -> Unit)? = null, glyph: (@Composable (Color) -> Unit)? = null, onClick: () -> Unit,
        ) {
            val t = tint(hue).let { if (dim) c.onSurfaceVariant.copy(alpha = 0.5f) else it }
            val r = remember { FocusRequester() }
            if (buttons != null) DisposableEffect(key) { buttons[key] = r; onDispose { buttons.remove(key) } }
            DockButton(
                icon, label, t, filled,
                { onCenterX(key, it) },
                { onFocus(key, label) },
                { onBlur(key) },
                onUp,
                onLong, glyph, still,
                Modifier.focusRequester(r),
            ) { vm.homeButton = key; onClick() }
        }

        val scope = rememberCoroutineScope()
        val liveNet by vm.device.net.collectAsState()
        val liveWifiOn by vm.device.wifiOn.collectAsState()
        val liveBtOn by vm.device.btOn.collectAsState()
        val liveBtConnected by vm.device.btConnected.collectAsState()
        val liveBtCount by vm.device.btCount.collectAsState()
        val liveVolume by vm.device.volume.collectAsState()
        val brightness by vm.device.brightness.collectAsState()
        // Still: full Wi-Fi, Bluetooth on with nothing connected, volume up.
        val net = if (still) liveNet.copy(type = NetType.WIFI, level = 4) else liveNet
        val wifiOn = still || liveWifiOn
        val btOn = still || liveBtOn
        val btConnected = !still && liveBtConnected
        val btCount = if (still) 0 else liveBtCount
        val volume = if (still) 1f else liveVolume

        val hidden = vm.settings.hiddenQuickButtons
        // With Accessibility, Brightness and Volume open the Quick sidebar, as holding Home does;
        // with the gamepad its slider has focus, by touch nothing does.
        val modes = LocalInputModeManager.current
        fun quickSidebar(slider: QuickSidebar.Slider) =
            dev.ryly.deck.sys.DeckAccessibility.quickSidebar(slider, gamepad = modes.inputMode == InputMode.Keyboard)
        val access = vm.access
        // Buttons this device can't do at all are hidden too (see sys/Access.kt).
        fun shown(q: QuickButton) = q !in hidden && (q != QuickButton.SWITCHER || access.hasSwitcher)
        // The first button left can't move focus further left.
        val first = QuickButton.entries.firstOrNull(::shown)
        @Composable
        fun Leftmost(q: QuickButton, content: @Composable () -> Unit) =
            if (q == first) Box(Modifier.focusProperties { left = FocusRequester.Cancel }) { content() } else content()

        if (shown(QuickButton.DECK)) Leftmost(QuickButton.DECK) {
            B("DECK", Res.drawable.ic_dashboard, "Deck", null, filled = true) { vm.openDeck() }
        }
        if (shown(QuickButton.SWITCHER)) Leftmost(QuickButton.SWITCHER) {
            B("SWITCHER", Res.drawable.ic_recents, "App switcher", Hue.PURPLE) { vm.openSwitcher(fromQuickBar = true) }
        }
        if (shown(QuickButton.GALLERY)) Leftmost(QuickButton.GALLERY) {
            B("GALLERY", Res.drawable.ic_g_image, "Gallery", Hue.GREEN) { vm.openGallery() }
        }
        if (shown(QuickButton.FILES)) Leftmost(QuickButton.FILES) {
            B("FILES", Res.drawable.ic_folder, "Files", Hue.ORANGE) { start(AppRepository.FILES) }
        }
        // Wi-Fi, Bluetooth and Volume show live status; long-press toggles the radios.
        if (shown(QuickButton.WIFI)) Leftmost(QuickButton.WIFI) { when {
            net.type == NetType.ETHERNET -> B(
                "WIFI",
                Res.drawable.ic_lan,
                "Ethernet",
                Hue.CYAN,
                onLong = { scope.launch { vm.device.setWifi(!wifiOn) } }) {
                start(AppRepository.WIFI)
            }

            net.type == NetType.WIFI -> B(
                "WIFI",
                Res.drawable.ic_wifi,
                net.ssid ?: "Wi-Fi",
                Hue.CYAN,
                onLong = { scope.launch { vm.device.setWifi(false) } },
                glyph = { WifiGlyph(net.level, it) }) {
                start(AppRepository.WIFI)
            }

            else -> B(
                "WIFI",
                if (wifiOn) Res.drawable.ic_wifi else Res.drawable.ic_wifi_off,
                if (wifiOn) "Wi-Fi" else "Wi-Fi off",
                Hue.CYAN,
                dim = true,
                onLong = { scope.launch { vm.device.setWifi(!wifiOn) } }) { start(AppRepository.WIFI) }
        } }
        if (shown(QuickButton.BLUETOOTH)) Leftmost(QuickButton.BLUETOOTH) { B(
            "BLUETOOTH",
            when {
                !btOn -> Res.drawable.ic_bluetooth_disabled; btConnected -> Res.drawable.ic_bluetooth_connected; else -> Res.drawable.ic_bluetooth
            },
            when {
                !btOn -> "Bluetooth off"
                btCount > 0 -> "Bluetooth · $btCount ${if (btCount == 1) "device" else "devices"}"
                else -> "Bluetooth"
            },
            Hue.BLUE, dim = !btOn,
            onLong = { scope.launch { vm.device.setBluetooth(!btOn) } },
        ) { start(AppRepository.BLUETOOTH) } }
        if (shown(QuickButton.BRIGHTNESS)) Leftmost(QuickButton.BRIGHTNESS) {
            // Without Modify system settings, it opens Setup, where Deck can be allowed to.
            B("BRIGHTNESS", Res.drawable.ic_brightness_6, "Brightness ${(brightness * 100).roundToInt()}%", Hue.AMBER) {
                if (!access.canSetBrightness) vm.openSettings(SettingsSection.SETUP)
                else if (!quickSidebar(QuickSidebar.Slider.BRIGHTNESS)) vm.panel = Panel.Brightness
            }
        }
        if (shown(QuickButton.VOLUME)) Leftmost(QuickButton.VOLUME) { B(
            "VOLUME",
            when {
                volume <= 0f -> Res.drawable.ic_volume_off; volume < 0.5f -> Res.drawable.ic_g_volume_down; else -> Res.drawable.ic_volume_up
            },
            "Volume ${(volume * 100).roundToInt()}%", Hue.PINK, dim = volume <= 0f,
        ) { if (!quickSidebar(QuickSidebar.Slider.VOLUME)) vm.panel = Panel.Volume } }
        // Settings and Power always show. Long-press Settings opens Android's settings.
        Box(if (first == null) Modifier.focusProperties { left = FocusRequester.Cancel } else Modifier) { B("SETTINGS", Res.drawable.ic_settings, "Settings", null, onLong = { start(AppRepository.SETTINGS) }) {
            vm.openSettings(SettingsSection.APPEARANCE)
        } }
        B("POWER", Res.drawable.ic_power_settings_new, "Power", null) { vm.panel = Panel.Power }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockButton(
    icon: DrawableResource,
    label: String,
    tint: Color,
    filled: Boolean,
    onCenterX: (Float) -> Unit,
    onFocus: () -> Unit,
    onBlur: () -> Unit,
    onUp: (Float) -> Unit,
    onLongClick: (() -> Unit)?,
    glyph: (@Composable (Color) -> Unit)?,
    still: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(
        when {
            pressed -> 0.88f; focused -> 1.08f; else -> 1f
        }, motion.fastSpatialSpec(), label = "s"
    )
    var cx by remember { mutableFloatStateOf(0f) }
    // Keyed on the label too, so a live tooltip (e.g. brightness) updates while focused.
    LaunchedEffect(focused, label) { if (focused) onFocus() else onBlur() }
    DisposableEffect(Unit) { onDispose { onBlur() } }
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .size(62.dp)
            .onGloballyPositioned {
                cx = it.positionInRoot().x + it.size.width / 2f
                onCenterX(cx)
            }
            .onFocusChanged { if (it.isFocused) onFocus() else onBlur() }
            .onPreviewKeyEvent {
                if (!still && it.type == KeyEventType.KeyDown && it.key == Key.DirectionUp) {
                    onUp(cx)
                    true
                } else false
            }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(if (filled) c.primary else Color.Transparent)
            .then(
                if (still) Modifier else Modifier.combinedClickable(
                    interactionSource = interaction,
                    indication = ripple(),
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        val t = if (filled) c.onPrimary else tint
        // Cross-fade when the status icon changes (e.g. Bluetooth connects).
        AnimatedContent(
            icon to (glyph != null),
            transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "ico"
        ) { (res, custom) ->
            if (custom && glyph != null) glyph(t) else Ico(res, tint = t, size = 30.dp)
        }
    }
}

// --- status bar ---------------------------------------------------------------

@Composable
fun clockText(format: ClockFormat): Pair<String, String> {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    val h24 = when (format) {
        ClockFormat.AUTO -> DateFormat.is24HourFormat(context)
        ClockFormat.H12 -> false
        ClockFormat.H24 -> true
    }
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val m = cal.get(Calendar.MINUTE)
    return if (h24) {
        "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), m) to ""
    } else {
        val hr = cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        "%d:%02d".format(hr, m) to if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
    }
}

@Composable
private fun StatusBar(
    vm: MainViewModel,
    modifier: Modifier,
    still: Boolean = false,
    notifFocus: FocusRequester? = null,
    onNotificationsDown: (() -> Unit)? = null,
    onNotificationsFocus: ((Boolean) -> Unit)? = null,
) {
    val (time, ampm) = clockText(vm.settings.clock)
    val battery by vm.device.battery.collectAsState()
    val c = MaterialTheme.colorScheme
    val big = 24.sp
    val small = 15.sp
    val updates by dev.ryly.deck.sys.Updates.state.collectAsState()
    val update = !still && updates.updates.isNotEmpty()
    val updateFocus = remember { FocusRequester() }
    // Up from Home lands on the notifications button, not on whatever is nearest (the update
    // notice); after that, on the one last focused here.
    val entry = if (notifFocus != null) Modifier.focusRestorer(notifFocus).focusGroup() else Modifier
    Row(modifier.height(36.dp).then(entry), verticalAlignment = Alignment.CenterVertically) {
        NotificationsButton(
            vm,
            still,
            onDown = onNotificationsDown,
            onFocusChange = onNotificationsFocus,
            right = if (update) updateFocus else null,
            modifier = if (notifFocus != null) Modifier.focusRequester(notifFocus) else Modifier,
        )
        if (update) {
            Spacer(Modifier.width(12.dp))
            UpdateButton(vm, left = notifFocus, onDown = onNotificationsDown, modifier = Modifier.focusRequester(updateFocus))
        }
        Spacer(Modifier.weight(1f))
        Text(
            buildAnnotatedString {
                append(time)
                if (ampm.isNotEmpty()) withStyle(SpanStyle(fontSize = small)) { append(ampm) }
            },
            fontSize = big, fontWeight = FontWeight.Medium, color = c.onSurface,
        )
        Spacer(Modifier.width(22.dp))
        if (vm.settings.batteryPercent) {
            Text(
                buildAnnotatedString {
                    append("${battery.level}")
                    withStyle(SpanStyle(fontSize = small)) { append("%") }
                },
                fontSize = big, fontWeight = FontWeight.Medium, color = c.onSurface,
            )
            Spacer(Modifier.width(10.dp))
        }
        BatteryGlyph(battery.level / 100f, battery.plugged)
    }
}

/** Wi-Fi fan: a dot and three arcs, lit by signal level (1..4). */
@Composable
private fun WifiGlyph(level: Int, on: Color) {
    val off = on.copy(alpha = on.alpha * 0.25f)
    // Same 30dp box as the other dock icons, with the fan's drawn extent centered in it.
    Canvas(Modifier.size(30.dp)) {
        val stroke = 2.6.dp.toPx()
        // Even gaps: dot to inner arc ~ arc to arc.
        val inner = 7.5.dp.toPx()
        val step = 5.5.dp.toPx()
        val outer = inner + step * 2
        val cx = size.width / 2
        // Fan spans from the outer arc's top (by - outer - stroke/2) to the dot's bottom (by + 0.7 stroke).
        val by = size.height / 2 + (outer + stroke / 2 - stroke * 0.7f) / 2
        drawCircle(if (level >= 1) on else off, radius = stroke * 0.9f, center = Offset(cx, by - stroke * 0.2f))
        for (i in 1..3) {
            val r = inner + step * (i - 1)
            drawArc(
                color = if (level >= i + 1) on else off,
                startAngle = 225f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(cx - r, by - r), size = Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}


/** Room above each Recents tile for its name: the name's line plus a gap clear of the focus ring. */
private val NAME_SPACE = 60.dp

/** A Recents tile with its [name] above it (where the focused name shows otherwise), when names always show. */
@Composable
private fun TileName(
    name: String?,
    width: Dp,
    focused: Boolean,
    icon: IconRef? = null,
    modifier: Modifier = Modifier,
    tile: @Composable () -> Unit,
) {
    if (name == null) return Box(modifier) { tile() }
    val c = MaterialTheme.colorScheme
    val color by androidx.compose.animation.animateColorAsState(
        if (focused) c.primary else c.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "name",
    )
    androidx.compose.foundation.layout.Column(modifier.width(width), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            Modifier.height(NAME_SPACE).wrapContentHeight(Alignment.Top),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) { TileLabelContent(name, color, small = false, icon = icon) }
        tile()
    }
}

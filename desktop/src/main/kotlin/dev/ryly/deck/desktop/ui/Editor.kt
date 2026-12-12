package dev.ryly.deck.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.Plan
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.minH
import dev.ryly.deck.data.minW
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.toLiveState
import dev.ryly.deck.web.withPlugin
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.DeckLive
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.toDto
import dev.ryly.deck.protocol.toLayout
import dev.ryly.deck.protocol.toLook
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.DeckGrid
import dev.ryly.deck.ui.common.EditSpec
import dev.ryly.deck.ui.common.EmptyState
import dev.ryly.deck.ui.common.FlipTab
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.LiftedWidget
import dev.ryly.deck.ui.common.PageDots
import dev.ryly.deck.ui.common.WidgetContent
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.focusBrush
import dev.ryly.deck.ui.common.isDark
import dev.ryly.deck.ui.common.isFlat
import dev.ryly.deck.ui.common.rememberScheme
import dev.ryly.deck.ui.common.ring
import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.delay
import java.awt.Cursor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/** True in offscreen test renders (`--snapshot-input`): edits are logged, never sent to the deck. */
val LocalDryRun = androidx.compose.runtime.staticCompositionLocalOf { false }

/** Where a carried widget comes from. */
enum class CarryOrigin { DECK, PARKED, NEW }

/** Pending entity-pick metadata when an HA template is dropped/added. */
data class PendingHaPick(val domainFilter: String? = null, val autoPickVisual: Boolean = false)

/** Id of a new widget while it's carried; the deck gives it a real one when it adds it. */
const val NEW_ID = -1L

/**
 * A widget being dragged: off the deck, out of Recently removed, or a new one from Add widget.
 * [grab] is where it's held, as a fraction of its size, so it stays under the pointer as grabbed.
 */
class Carry(val widget: Widget, val origin: CarryOrigin, val grab: Offset, val haPick: PendingHaPick? = null) {
    /** The pointer, in window px. */
    var pointer by mutableStateOf(Offset.Unspecified)
}

/** A resize in progress: [delta] is how far the handle has moved, in deck screen px. */
class Resize(val widget: Widget) {
    var delta by mutableStateOf(Offset.Zero)
}

class EditorState {
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<Long?>(null)
    /** Active inspector submenu; persists while switching between widgets and resets on close. */
    var inspectorPage by mutableStateOf(InspectorPage.ROOT)
    /** Empty cell clicked last; Add widget puts new widgets there. */
    var cell by mutableStateOf<Pair<Int, Int>?>(null)
    /** Inside the Add widget shelf: showing every recently removed widget. */
    var allRemoved by mutableStateOf(false)
    /** Geometry asked of the deck but not yet seen in a layout, so drops don't snap back meanwhile. */
    val pending = mutableStateMapOf<Long, Widget>()

    var carry by mutableStateOf<Carry?>(null)
    var resize by mutableStateOf<Resize?>(null)

    /** The deck screen as drawn (coordinates, grid, scaled density), set by the canvas. */
    var screen: LayoutCoordinates? = null
    var grid by mutableStateOf<DeckGrid?>(null)
    var deckDensity by mutableStateOf<Density?>(null)

    /** Where a dropped widget was let go (cell units), so it settles from there instead of jumping. */
    val settle = HashMap<Long, Offset>()

    /** Page to show once the deck's next layout arrives (a page just added). */
    var nextPage: Int? = null

    /** An HA widget was just added: once it shows up, select it and open its entity picker ([pickEntity]). */
    var awaitHa: PendingHaPick? = null
    var pickEntity by mutableStateOf<Pair<Long, PendingHaPick>?>(null)

    /** Applies the carry or resize being let go; set by the editor. */
    var release: () -> Unit = {}

    /** Moves keyboard focus back to the editor (out of a text field); set by the editor. */
    var focusEditor: () -> Unit = {}

    fun goTo(p: Int, pages: Int) {
        val n = p.coerceIn(0, (pages - 1).coerceAtLeast(0))
        if (n != page) { page = n; selected = null; cell = null }
    }

    /** The carried widget's top-left corner in deck screen px (may be off the screen). */
    fun carriedTopLeft(): Offset? {
        val c = carry ?: return null
        val s = screen?.takeIf { it.isAttached } ?: return null
        val g = grid ?: return null
        if (!c.pointer.isSpecified) return null
        return s.windowToLocal(c.pointer) - Offset(c.grab.x * g.span(c.widget.w), c.grab.y * g.span(c.widget.h))
    }

    /** Where the carried or resized widget would land now, or null if it would go nowhere. */
    fun proposal(current: DeckLayout): Widget? {
        val g = grid ?: return null
        resize?.let { r ->
            val w = r.widget
            val v = w.visual
            return w.copy(
                w = ((g.span(w.w) + r.delta.x + g.gap) / g.pitch).roundToInt().coerceIn(v.minW, min(current.maxW(v), current.cols - w.x)),
                h = ((g.span(w.h) + r.delta.y + g.gap) / g.pitch).roundToInt().coerceIn(v.minH, min(current.maxH(v), current.rows - w.y)),
            )
        }
        val c = carry ?: return null
        val s = screen?.takeIf { it.isAttached } ?: return null
        if (!c.pointer.isSpecified) return null
        val local = s.windowToLocal(c.pointer)
        // Only over the deck screen; let go anywhere else and nothing changes.
        if (local.x !in 0f..s.size.width.toFloat() || local.y !in 0f..s.size.height.toFloat()) return null
        val tl = carriedTopLeft() ?: return null
        return g.snap(c.widget.copy(page = page), tl)
    }
}

/** The deck as this editor shows it: the deck's last layout with optimistic drops applied. */
private fun DeckLayout.withPending(pending: Map<Long, Widget>): DeckLayout =
    if (pending.isEmpty()) this
    else copy(widgets = widgets.map { pending[it.id] ?: it } + pending.values.filter { p -> widgets.none { it.id == p.id } })

@Composable
fun EditorScreen(hub: Hub, deck: DeckConn, st: EditorState) {
    if (deck.incompatibleVersion) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyState("Update the deck app to edit this layout")
        }
        return
    }
    val info = deck.info
    val msg = deck.layout
    if (info == null || msg == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Ico(Res.drawable.ic_g_sync, Modifier.alpha(0.4f), size = 48.dp) }
        return
    }
    val layout = remember(msg) { msg.layout.toLayout() }
    LaunchedEffect(msg) { st.pending.clear() }
    // Stay on the same page (by identity) when pages move, or go to the page just asked for.
    val lastLayout = remember { arrayOfNulls<DeckLayout>(1) }
    LaunchedEffect(layout) {
        val old = lastLayout[0]
        lastLayout[0] = layout
        val next = st.nextPage
        st.nextPage = null
        val id = old?.pageInfo?.getOrNull(st.page)?.id
        val i = if (next != null) next else layout.pageInfo.indexOfFirst { it.id == id }
        if (i >= 0) st.goTo(i, layout.pages)
    }
    // If the deck didn't change anything (a refused or no-op drop), no new layout comes back; don't
    // keep showing the guessed positions.
    LaunchedEffect(st.pending.toMap()) { if (st.pending.isNotEmpty()) { delay(1500); st.pending.clear() } }
    // Follow the deck when it shows another page (swipes, Show on deck); not when pages just move.
    val deckShows = layout.pageInfo.getOrNull(msg.page)?.id
    LaunchedEffect(deckShows) { if (deckShows != null) st.goTo(msg.page, layout.pages) }
    LaunchedEffect(layout.pages) { st.page = st.page.coerceIn(0, (layout.pages - 1).coerceAtLeast(0)) }
    // A new HA widget asks for its entity right away.
    val ids = layout.widgets.map { it.id }.toSet()
    val seenIds = remember { arrayOfNulls<Set<Long>>(1) }
    LaunchedEffect(ids) {
        val before = seenIds[0]
        seenIds[0] = ids
        val pendingHa = st.awaitHa ?: return@LaunchedEffect
        if (before == null) return@LaunchedEffect
        layout.widgets.firstOrNull { w ->
            w.id !in before && (w.visual.primarySource is Source.Ha || w.visual is Visual.Panel || w.visual is Visual.Meters)
        }?.let {
            st.awaitHa = null
            st.selected = it.id
            st.pickEntity = it.id to pendingHa
        }
    }
    val selected = layout.widgets.find { it.id == st.selected }
    LaunchedEffect(selected == null) {
        if (selected == null) st.inspectorPage = InspectorPage.ROOT
    }
    val dryRun = LocalDryRun.current
    fun op(o: EditOp) = if (dryRun) println("dry run, not sent: $o") else hub.edit(deck, o)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val current = layout.withPending(st.pending)
    val env = rememberPreviewEnv(hub, deck, info)
    val homeLook = remember(msg.home) { msg.home.toLook() }
    val lookOf: (Int) -> Look = { p -> layout.pageInfo.getOrNull(p)?.look ?: homeLook }

    SideEffect {
        st.release = { release(st, current, ::op) }
        st.focusEditor = { runCatching { focus.requestFocus() } }
    }

    var overlay by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { overlay = it }) {
        Column(
            // onKeyEvent, not preview: a focused text field (search, labels) gets Ctrl+Z and PgUp first.
            Modifier.fillMaxSize().focusRequester(focus).focusable().onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when {
                    e.key == Key.Escape && st.carry != null -> { st.carry = null; true }
                    e.key == Key.Escape && st.allRemoved -> { st.allRemoved = false; true }
                    e.key == Key.Escape && (st.selected != null || st.cell != null) -> { st.selected = null; st.cell = null; true }
                    e.isCtrlPressed && e.key == Key.Z && e.isShiftPressed -> { op(EditOp.Redo); true }
                    e.isCtrlPressed && e.key == Key.Z -> { op(EditOp.Undo); true }
                    e.isCtrlPressed && e.key == Key.Y -> { op(EditOp.Redo); true }
                    e.key == Key.PageDown -> { st.goTo(st.page + 1, layout.pages); true }
                    e.key == Key.PageUp -> { st.goTo(st.page - 1, layout.pages); true }
                    else -> false
                }
            },
        ) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.weight(1f).fillMaxHeight().padding(start = 24.dp, end = 16.dp, top = 8.dp, bottom = 12.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        DeckCanvas(env, info, layout, current, lookOf, st)
                    }
                    Spacer(Modifier.size(8.dp))
                    PageBar(layout, msg.canUndo, msg.canRedo, st, ::op)
                }
                Surface(
                    Modifier.width(380.dp).fillMaxHeight().padding(top = 8.dp, end = 16.dp, bottom = 12.dp),
                    shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                ) {
                    if (selected != null) Inspector(hub, deck, layout, selected, st, ::op)
                    else PagePanel(info, layout, msg.home, st, ::op)
                }
            }
            AddWidgetShelf(hub, deck, info, layout, env, lookOf(st.page), st, ::op)
        }

        // The carried widget follows the pointer over the whole window (so it can come from the
        // Add widget panel), at the deck's scale and in the colors of the page shown.
        val c = st.carry
        val dd = st.deckDensity
        val g = st.grid
        val o = overlay
        if (c != null && dd != null && g != null && o != null && c.pointer.isSpecified) {
            CompositionLocalProvider(LocalDensity provides dd) {
                DeckTheme(lookOf(st.page), info.systemSeed, info.roundedText) {
                    LiftedWidget(env, c.widget, g) {
                        if (!o.isAttached) Offset.Zero
                        else o.windowToLocal(c.pointer) - Offset(c.grab.x * g.span(c.widget.w), c.grab.y * g.span(c.widget.h))
                    }
                }
            }
        }
    }
}

/** Lets go of the carried or resized widget: asks the deck to put it where it was dropped. */
private fun release(st: EditorState, current: DeckLayout, op: (EditOp) -> Unit) {
    val c = st.carry
    val r = st.resize
    val t = st.proposal(current)
    val from = st.carriedTopLeft()
    val g = st.grid
    st.carry = null
    st.resize = null
    val w = c?.widget ?: r?.widget ?: return
    // Settle from where it was let go: onto its new spot, or back to where it came from.
    if (c != null && from != null && g != null) st.settle[w.id] = g.cells(from)
    if (t == null || t == w) return
    val plan = current.place(t)
    // Show the deck's result right away; its layout echo replaces it.
    plan?.layout?.widgets?.forEach { st.pending[it.id] = it }
    if (c?.origin == CarryOrigin.NEW && c.haPick != null) st.awaitHa = c.haPick
    when (c?.origin) {
        CarryOrigin.NEW -> op(EditOp.Add(t, t.page, t.x, t.y))
        else -> if (plan != null) op(EditOp.Place(t))
    }
}

/**
 * Lets this element be dragged onto the deck: [make] gives the widget to carry (held by its
 * center); dropping it on the deck screen puts it there.
 */
@Composable
fun Modifier.dragToDeck(st: EditorState, haPick: PendingHaPick? = null, make: () -> Pair<Widget, CarryOrigin>): Modifier {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val makeNow by rememberUpdatedState(make)
    val haPickNow by rememberUpdatedState(haPick)
    return onGloballyPositioned { coords[0] = it }.pointerInput(Unit) {
        detectDragGestures(
            onDragStart = { at ->
                val lc = coords[0]
                if (lc != null && lc.isAttached) {
                    val (w, origin) = makeNow()
                    st.selected = null
                    st.settle.clear()
                    st.carry = Carry(w, origin, Offset(0.5f, 0.5f), haPickNow).also { it.pointer = lc.localToWindow(at) }
                }
            },
            onDragEnd = { st.release() },
            onDragCancel = { st.carry = null },
        ) { ch, _ ->
            ch.consume()
            val lc = coords[0]
            if (lc != null && lc.isAttached) st.carry?.pointer = lc.localToWindow(ch.position)
        }
    }
}

@Composable
private fun PageBar(layout: DeckLayout, canUndo: Boolean, canRedo: Boolean, st: EditorState, op: (EditOp) -> Unit) {
    val n = layout.pages
    // Like the deck: a page with widgets asks first (they go to Recently removed).
    var deleting by remember { mutableStateOf<Int?>(null) }
    deleting?.let { page ->
        val count = layout.widgets.count { it.page == page }
        ConfirmDialog(if (count == 1) "Delete page and its widget?" else "Delete page and its $count widgets?", "Delete", { deleting = null }) { op(EditOp.RemovePage(page)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        IconAction(Res.drawable.ic_g_undo, "Undo", enabled = canUndo) { op(EditOp.Undo) }
        IconAction(Res.drawable.ic_g_redo, "Redo", enabled = canRedo) { op(EditOp.Redo) }
        Spacer(Modifier.width(24.dp))
        IconAction(Res.drawable.ic_g_chevron_left, "Previous page", enabled = st.page > 0) { st.goTo(st.page - 1, n) }
        PageDots(n, st.page, Modifier.padding(horizontal = 16.dp)) { st.goTo(it, n) }
        IconAction(Res.drawable.ic_chevron_right, "Next page", enabled = st.page < n - 1) { st.goTo(st.page + 1, n) }
        Spacer(Modifier.width(24.dp))
        // The editor stays on the moved page when the deck's new layout comes back.
        IconAction(Res.drawable.ic_g_chevron_left, "Move page left", enabled = st.page > 0) { op(EditOp.MovePage(st.page, -1)) }
        IconAction(Res.drawable.ic_chevron_right, "Move page right", enabled = st.page < n - 1) { op(EditOp.MovePage(st.page, 1)) }
        IconAction(Res.drawable.ic_library_add, "Add page") { st.nextPage = if (n == 0) 0 else st.page + 1; op(EditOp.AddPage(st.page)) }
        IconAction(Res.drawable.ic_delete, "Delete page", enabled = n > 0) {
            if (layout.widgets.any { it.page == st.page }) deleting = st.page else op(EditOp.RemovePage(st.page))
        }
        IconAction(Res.drawable.ic_open_in_new, "Show on deck", enabled = n > 0) { op(EditOp.ShowPage(st.page)) }
    }
}

@Composable
private fun rememberPreviewEnv(hub: Hub, deck: DeckConn, info: DeckInfo): WidgetEnv {
    val sink by hub.audio.sink.collectAsState()
    val source by hub.audio.source.collectAsState()
    val media by hub.media.state.collectAsState()
    val obs by hub.obs.state.collectAsState()
    // Read only while drawing meters, so levels don't recompose the editor.
    val obsLevels = hub.obs.levels.collectAsState()
    val ai by hub.ai.state.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    return PreviewEnv(
        hub.config.pcId, deck.live ?: DeckLive(), sink?.let { it.volume to it.muted }, source?.let { it.volume to it.muted },
        media, hub.config.commands.associate { it.id to it.name }, info.clock24, now, deck.web, deck.images,
        obs, obsLevels, ai, deck.plugins,
    )
}

/**
 * Live values for drawing the deck here: the deck's own state as it reported it, and this
 * desktop's audio. Nothing reacts to clicks (the editor handles those).
 */
private class PreviewEnv(
    val pcId: String,
    val deck: DeckLive,
    val sink: Pair<Float, Boolean>?,
    val source: Pair<Float, Boolean>?,
    val media: dev.ryly.deck.desktop.sys.MediaState,
    val commands: Map<String, String>,
    override val clock24: Boolean,
    val now: Long,
    val web: dev.ryly.deck.protocol.DeckMsg.Web,
    val images: Map<String, String>,
    val obs: dev.ryly.deck.protocol.ObsState,
    val obsLevels: androidx.compose.runtime.State<Map<String, List<Float>>>,
    val ai: dev.ryly.deck.protocol.AiState,
    val plugins: List<dev.ryly.deck.web.PluginDto>,
) : WidgetEnv {
    override val editing = false

    override fun resolve(w: Widget): Widget = w.withPlugin(plugins)

    @Composable
    override fun clockLive(): LiveState {
        val d = Date(now)
        return LiveState(
            online = true,
            time = SimpleDateFormat(if (clock24) "H:mm" else "h:mm", Locale.getDefault()).format(d),
            ampm = if (clock24) "" else SimpleDateFormat("a", Locale.US).format(d),
            date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(d),
        )
    }

    @Composable
    override fun live(source: Source): LiveState {
        val key = source.stateKey()
        return when (source) {
            is Source.Web, is Source.Ha -> {
                val vs = web.states[key]
                val online = key !in web.offline
                val problem = !web.problems[key].isNullOrEmpty()
                vs?.toLiveState(source, online = online, problem = problem) ?: LiveState(online = online, problem = problem)
            }
            is Source.Obs -> {
                val mine = source.desk == pcId
                dev.ryly.deck.ui.common.obsLiveFor(source, if (mine) obs else null, online = true)
            }
            is Source.Ai -> {
                val mine = source.desk == pcId
                dev.ryly.deck.ui.common.aiLiveFor(source, if (mine) ai else null, online = true)
            }
            is Source.Deck -> when (source.what) {
                DeckControl.BRIGHTNESS -> LiveState(level = deck.brightness, levelCurve = dev.ryly.deck.data.LevelCurve.BACKLIGHT_255)
                DeckControl.VOLUME -> LiveState(level = deck.volume, levelCurve = dev.ryly.deck.data.LevelCurve.VOLUME_STEPS, curveScale = deck.volumeMax.toLong())
                DeckControl.WIFI -> LiveState(on = deck.wifi)
                DeckControl.BLUETOOTH -> LiveState(on = deck.bluetooth)
                DeckControl.DND -> LiveState(on = deck.dnd)
                DeckControl.TAP_SOUND -> LiveState(on = deck.tapSounds)
                DeckControl.MEDIA -> LiveState(
                    level = deck.mediaProgress,
                    on = deck.playing,
                    levelCurve = if (deck.mediaDurationMs > 0L) dev.ryly.deck.data.LevelCurve.DURATION_MS else dev.ryly.deck.data.LevelCurve.LINEAR,
                    curveScale = deck.mediaDurationMs,
                )
                DeckControl.BATTERY -> LiveState(level = deck.battery / 100f, battery = deck.battery, plugged = deck.plugged)
                else -> LiveState()
            }
            is Source.App -> LiveState(label = deck.apps[source.component]?.label)
            is Source.Desktop -> {
                val mine = source.desk == pcId
                when (source.what) {
                    DesktopControl.VOLUME -> LiveState(level = sink?.first ?: 0.5f, on = mine && sink?.second == true, muted = mine && sink?.second == true)
                    DesktopControl.MIC -> LiveState(level = this.source?.first ?: 0.5f, on = mine && this.source?.second == true, muted = mine && this.source?.second == true)
                    DesktopControl.COMMAND -> LiveState(label = if (mine) commands[source.arg] else null)
                    DesktopControl.MEDIA -> LiveState(
                        level = if (mine) media.progress else 0f,
                        on = mine && media.playing,
                        levelCurve = if (mine && media.durationMs > 0L) dev.ryly.deck.data.LevelCurve.DURATION_MS else dev.ryly.deck.data.LevelCurve.LINEAR,
                        curveScale = if (mine) media.durationMs else 0L,
                    )
                    else -> LiveState()
                }
            }
            is Source.Picture -> LiveState(online = key !in web.offline, problem = !web.problems[key].isNullOrEmpty())
        }
    }

    override fun meter(source: Source): (() -> List<Float>?)? {
        if (source is Source.Obs && source.desk == pcId && source.what == ObsControl.INPUT) {
            val input = source.name ?: return null
            return { obsLevels.value[input] }
        }
        return null
    }

    @Composable
    override fun image(source: Source.Picture): ImageBitmap? {
        val data = images[source.stateKey()] ?: return null
        return remember(data) {
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(data)).toComposeImageBitmap() }.getOrNull()
        }
    }

    @Composable
    override fun appIcon(source: Source.App): (@Composable (Modifier) -> Unit)? {
        val png = deck.apps[source.component]?.icon ?: return null
        val bmp = remember(png) {
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(png)).toComposeImageBitmap() }.getOrNull()
        } ?: return null
        return { m -> Image(bmp, null, m, contentScale = ContentScale.Crop) }
    }

    override fun act(widgetId: Long, source: Source?, action: SourceAction) {}
}

/** The deck screen at its real proportions, scaled to fit, drawn with the deck's own code. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DeckCanvas(env: WidgetEnv, info: DeckInfo, layout: DeckLayout, current: DeckLayout, lookOf: (Int) -> Look, st: EditorState) {
    // Mouse wheel flips pages (one flip per scroll burst).
    var lastFlip by remember { mutableLongStateOf(0L) }
    val pagesNow by rememberUpdatedState(layout.pages)

    BoxWithConstraints(
        Modifier.fillMaxSize().onPointerEvent(PointerEventType.Scroll) { e ->
            val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
            val v = if (abs(d.x) > abs(d.y)) d.x else d.y
            val t = System.currentTimeMillis()
            if (abs(v) > 0.5f && t - lastFlip > 350) { lastFlip = t; st.goTo(st.page + if (v > 0) 1 else -1, pagesNow) }
        },
        contentAlignment = Alignment.Center,
    ) {
        val scale = min(maxWidth.value / info.screenW, maxHeight.value / info.screenH)
        val outer = LocalDensity.current
        val deckDensity = remember(outer, scale) { Density(outer.density * scale, outer.fontScale) }
        Box(
            Modifier.size((info.screenW * scale).dp, (info.screenH * scale).dp)
                .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                .padding(2.dp).clip(RoundedCornerShape(18.dp)),
        ) {
            // Lay the page out in the deck's own dp, then scale it down.
            CompositionLocalProvider(LocalDensity provides deckDensity) {
                DeckTheme(lookOf(st.page), info.systemSeed, info.roundedText) {
                    Box(Modifier.size(info.screenW.dp, info.screenH.dp).background(MaterialTheme.colorScheme.background)) {
                        DeckScreen(env, info, layout, current, lookOf, st, deckDensity)
                    }
                }
            }
        }
    }
}

@Composable
private fun DeckScreen(env: WidgetEnv, info: DeckInfo, layout: DeckLayout, current: DeckLayout, lookOf: (Int) -> Look, st: EditorState, deckDensity: Density) {
    val d = LocalDensity.current
    val widthPx = with(d) { info.screenW.dp.toPx() }
    val grid = DeckGrid.compute(d, widthPx, with(d) { info.screenH.dp.toPx() }, layout.cols, layout.rows)
    SideEffect { st.grid = grid; st.deckDensity = deckDensity }

    // While dragging or resizing, preview what the deck will do: the same DeckLayout.place it runs on drop.
    val proposal = st.proposal(current)
    val moving = st.carry?.widget ?: st.resize?.widget
    val unchanged = proposal != null && proposal == current.widgets.find { it.id == proposal.id }
    val plan = proposal?.takeIf { !unchanged }?.let { current.place(it) }
    val shown = plan?.layout ?: current

    val pager = rememberPagerState(initialPage = st.page) { layout.pages }
    // The pager shows st.page, which is also the page clicks go to. If the pager ever comes to rest
    // anywhere else (it keeps its page by key when pages are reordered), bring it back.
    var resync by remember { mutableIntStateOf(0) }
    LaunchedEffect(pager) {
        snapshotFlow { !pager.isScrollInProgress && pager.currentPage != st.page }.collect { if (it) resync++ }
    }
    LaunchedEffect(st.page, layout.pages, resync) {
        if (st.page in 0 until layout.pages && pager.currentPage != st.page) {
            if (st.carry != null) pager.animateScrollToPage(st.page, animationSpec = tween(EditSpec.FLIP_ANIM_MS, easing = FastOutSlowInEasing))
            else pager.animateScrollToPage(st.page)
        }
    }

    // Holding a carried widget at a screen edge flips pages; holding on flips again.
    var edge by remember { mutableIntStateOf(0) }
    val carrying = st.carry != null
    val pagesNow by rememberUpdatedState(layout.pages)
    LaunchedEffect(carrying) {
        edge = 0
        if (!carrying) return@LaunchedEffect
        val zone = with(d) { EditSpec.FLIP_EDGE.toPx() }
        var dir = 0
        var since = 0L
        while (true) {
            val c = st.carry ?: break
            val s = st.screen
            val want = if (s == null || !s.isAttached || !c.pointer.isSpecified) 0 else {
                val p = s.windowToLocal(c.pointer)
                // A mouse overshoots, so the zone reaches a little past the screen edge too.
                when {
                    p.y !in 0f..s.size.height.toFloat() -> 0
                    p.x in -zone..zone -> -1
                    p.x in (s.size.width - zone)..(s.size.width + zone) -> 1
                    else -> 0
                }
            }
            val to = st.page + want
            val ok = want != 0 && to in 0 until pagesNow
            edge = if (ok) want else 0
            val now = System.currentTimeMillis()
            when {
                !ok -> dir = 0
                want != dir -> { dir = want; since = now }
                now - since >= EditSpec.FLIP_DELAY_MS -> { st.goTo(to, pagesNow); since = now + EditSpec.FLIP_ANIM_MS }
            }
            delay(32)
        }
        edge = 0
    }

    // Input for the whole screen: click selects (or picks an empty cell), drag carries, the handle resizes.
    val currentNow by rememberUpdatedState(current)
    val handleR = with(d) { HANDLE.toPx() }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned { st.screen = it }
            .pointerInput(Unit) {
                // The Initial pass, before the widgets: their own click handling (still there, though
                // disabled, in buttons and toggles) would otherwise take the press first.
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    st.focusEditor()
                    val g = st.grid ?: return@awaitEachGesture
                    val onPage = currentNow.widgets.filter { it.page == st.page }
                    val onHandle = onPage.find { it.id == st.selected }?.takeIf { w ->
                        val corner = g.topLeft(w.x, w.y) + Offset(g.span(w.w).toFloat(), g.span(w.h).toFloat())
                        (down.position - corner).getDistance() < handleR * 1.6f
                    }
                    val w = onHandle ?: onPage.lastOrNull { w ->
                        val tl = g.topLeft(w.x, w.y)
                        down.position.x in tl.x..(tl.x + g.span(w.w)) && down.position.y in tl.y..(tl.y + g.span(w.h))
                    }
                    if (w == null) {
                        st.selected = null
                        st.cell = g.cellAt(down.position)
                        return@awaitEachGesture
                    }
                    st.selected = w.id
                    st.cell = null
                    var started = false
                    var dropped = false
                    try {
                        while (true) {
                            val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            // A cancelled gesture (node removed, window closed) ends with a fake,
                            // already-consumed release: that's not a drop.
                            if (!ch.pressed) { dropped = !ch.isConsumed; break }
                            val total = ch.position - down.position
                            if (!started && total.getDistance() > viewConfiguration.touchSlop) {
                                started = true
                                if (onHandle != null) st.resize = Resize(w)
                                else {
                                    val tl = g.topLeft(w.x, w.y)
                                    st.settle.clear()
                                    st.carry = Carry(w, CarryOrigin.DECK, Offset((down.position.x - tl.x) / g.span(w.w), (down.position.y - tl.y) / g.span(w.h)))
                                }
                            }
                            if (started) {
                                ch.consume()
                                st.resize?.delta = total
                                val s = st.screen
                                if (s != null && s.isAttached) st.carry?.pointer = s.localToWindow(ch.position)
                            }
                        }
                        if (started && dropped) st.release()
                    } finally {
                        // Interrupted (focus lost, window hidden): nothing stays lifted.
                        if (st.carry?.widget?.id == w.id && st.carry?.origin == CarryOrigin.DECK) st.carry = null
                        if (st.resize?.widget?.id == w.id) st.resize = null
                    }
                }
            },
    ) {
        if (layout.pages == 0) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("The deck is empty") }
        } else {
            HorizontalPager(
                state = pager,
                // Pages keep their identity when they move, so nothing on them is rebuilt.
                key = { layout.pageInfo.getOrNull(it)?.id ?: it.toLong() },
                userScrollEnabled = false,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                DeckTheme(lookOf(page), info.systemSeed, info.roundedText) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        PageArea(env, shown, plan, proposal, moving, page, grid, st)
                    }
                }
            }
            for (dir in intArrayOf(-1, 1)) {
                val look = lookOf((st.page + dir).coerceIn(0, layout.pages - 1))
                FlipTab(dir, edge == dir, grid, widthPx, rememberScheme(look.theme.isDark(), look))
            }
        }
    }
}

/** Radius of the resize handle on the selected widget. */
private val HANDLE = 22.dp

@Composable
private fun PageArea(
    env: WidgetEnv, shown: DeckLayout, plan: Plan?, proposal: Widget?, moving: Widget?,
    page: Int, grid: DeckGrid, st: EditorState,
) {
    val d = LocalDensity.current
    val c = MaterialTheme.colorScheme
    val carriedId = st.carry?.widget?.id
    // The carried widget is drawn floating under the pointer instead.
    val onPage = shown.widgets.filter { it.page == page && it.id != carriedId }

    if (onPage.isEmpty() && proposal?.page != page) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("This page is empty") }
    }
    // The empty cell new widgets go to when picked from Add widget.
    st.cell?.takeIf { page == st.page && st.carry == null }?.let { (x, y) ->
        Box(Modifier.fillMaxSize().drawBehind {
            drawRoundRect(
                c.primary, grid.topLeft(x, y), Size(grid.cell.toFloat(), grid.cell.toFloat()), CornerRadius(EditSpec.CORNER.toPx()),
                style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
        })
    }
    // Where the carried widget will land, like the deck's drop outline.
    if (st.carry != null) proposal?.takeIf { it.page == page }?.let { t ->
        Box(
            Modifier.offset { grid.topLeft(t.x, t.y).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
                .size(with(d) { grid.span(t.w).toDp() }, with(d) { grid.span(t.h).toDp() })
                .border(3.dp, if (plan != null || moving == t) c.primary else c.error, RoundedCornerShape(EditSpec.CORNER)),
        )
    }
    val parked = plan?.parked.orEmpty().map { it.id }.toSet()
    for (w in onPage) key(w.id) {
        Slot(env, w, grid, st, selected = w.id == st.selected, leaving = w.id in parked, resizing = st.resize?.takeIf { it.widget.id == w.id })
    }
}

/**
 * One widget on the grid. Position and size animate in cell units, like the deck's WidgetHost, so
 * widgets glide aside when a drop pushes them and a dropped widget settles from where it was let go.
 */
@Composable
private fun Slot(env: WidgetEnv, w: Widget, grid: DeckGrid, st: EditorState, selected: Boolean, leaving: Boolean, resizing: Resize?) {
    val d = LocalDensity.current
    val spring = MaterialTheme.motionScheme.defaultSpatialSpec<Offset>()
    val target = Offset(w.x.toFloat(), w.y.toFloat())
    val pos = remember { Animatable(st.settle.remove(w.id) ?: target, Offset.VectorConverter, EditSpec.CELL_THRESHOLD) }
    val span = remember { Animatable(Offset(w.w.toFloat(), w.h.toFloat()), Offset.VectorConverter, EditSpec.CELL_THRESHOLD) }
    LaunchedEffect(w.x, w.y) {
        st.settle.remove(w.id)?.let { pos.snapTo(it) }
        pos.animateTo(target, spring)
    }
    // While resizing, the size follows the handle; otherwise it springs to whole cells.
    val pitch = grid.pitch.toFloat()
    // Grown from the size it had when the resize started ([w] is already the previewed size).
    val live = resizing?.let {
        val from = it.widget
        Offset(
            ((grid.span(from.w) + it.delta.x + grid.gap) / pitch).coerceAtLeast(w.visual.minW.toFloat()),
            ((grid.span(from.h) + it.delta.y + grid.gap) / pitch).coerceAtLeast(w.visual.minH.toFloat()),
        )
    }
    LaunchedEffect(w.w, w.h, live == null) {
        if (live == null) span.animateTo(Offset(w.w.toFloat(), w.h.toFloat()), spring)
    }
    LaunchedEffect(live) { live?.let { span.snapTo(it) } }
    val sz = live ?: span.value
    val fade by animateFloatAsState(if (leaving) 0.3f else 1f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fade")
    val shape = RoundedCornerShape(EditSpec.CORNER)
    Box(
        Modifier
            .offset { (grid.origin + pos.value * pitch).let { IntOffset(it.x.roundToInt(), it.y.roundToInt()) } }
            .size(with(d) { (sz.x * pitch - grid.gap).toDp() }, with(d) { (sz.y * pitch - grid.gap).toDp() })
            .zIndex(if (selected) 1f else 0f)
            .graphicsLayer { alpha = fade },
    ) {
        Box(
            Modifier.fillMaxSize()
                .ring(if (selected) 1f else 0f, focusBrush(), shape, gap = 6.dp, width = 4.dp)
                // A flat widget has no background of its own; outline it so it can be found and grabbed.
                .then(if (w.isFlat) Modifier.border(2.dp, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier)
                .pointerHoverIcon(PointerIcon(Cursor(Cursor.MOVE_CURSOR))),
        ) { WidgetContent(env, w, enabled = false) }
        if (selected) {
            val c = MaterialTheme.colorScheme
            Box(
                Modifier.align(Alignment.BottomEnd).offset(HANDLE, HANDLE).size(HANDLE * 2)
                    .pointerHoverIcon(PointerIcon(Cursor(Cursor.SE_RESIZE_CURSOR))),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(HANDLE * 1.1f).clip(CircleShape).background(c.primary).border(3.dp, c.onPrimary, CircleShape)) }
        }
    }
}

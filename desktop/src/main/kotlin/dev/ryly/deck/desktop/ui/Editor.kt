package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.DeckLive
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.toDto
import dev.ryly.deck.protocol.toLayout
import dev.ryly.deck.protocol.toLook
import kotlin.math.roundToInt
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.DeckGrid
import dev.ryly.deck.ui.common.EmptyState
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.PageDots
import dev.ryly.deck.ui.common.WidgetAction
import dev.ryly.deck.ui.common.WidgetContent
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.WidgetLive
import dev.ryly.deck.ui.common.focusBrush
import dev.ryly.deck.ui.common.ring
import kotlinx.coroutines.delay
import java.awt.Cursor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min

/** Which side panel is open next to the page. */
enum class Side { PAGE, WIDGET, ADD }

class EditorState {
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<Long?>(null)
    /** Empty cell clicked last; Add widget puts new widgets there. */
    var cell by mutableStateOf<Pair<Int, Int>?>(null)
    var side by mutableStateOf(Side.PAGE)
    /** Geometry asked of the deck but not yet seen in a layout, so drops don't snap back meanwhile. */
    val pending = mutableStateMapOf<Long, Widget>()

    fun goTo(p: Int, pages: Int) {
        val n = p.coerceIn(0, (pages - 1).coerceAtLeast(0))
        if (n != page) { page = n; selected = null; cell = null; if (side == Side.WIDGET) side = Side.PAGE }
    }
}

@Composable
fun EditorScreen(hub: Hub, deck: DeckConn, st: EditorState) {
    val info = deck.info
    val msg = deck.layout
    if (info == null || msg == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Ico(Res.drawable.ic_g_sync, Modifier.alpha(0.4f), size = 48.dp) }
        return
    }
    val layout = remember(msg) { msg.layout.toLayout() }
    LaunchedEffect(msg) { st.pending.clear() }
    // If the deck didn't change anything (a refused or no-op drop), no new layout comes back; don't
    // keep showing the guessed positions.
    LaunchedEffect(st.pending.toMap()) { if (st.pending.isNotEmpty()) { delay(1500); st.pending.clear() } }
    // Follow the deck when it changes page itself (swipes, Show on deck).
    LaunchedEffect(msg.page) { st.goTo(msg.page, layout.pages) }
    LaunchedEffect(layout.pages) { st.page = st.page.coerceIn(0, (layout.pages - 1).coerceAtLeast(0)) }
    val selected = layout.widgets.find { it.id == st.selected }
    LaunchedEffect(selected == null) { if (selected == null && st.side == Side.WIDGET) st.side = Side.PAGE }
    fun op(o: EditOp) = hub.edit(deck, o)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Row(
        Modifier.fillMaxSize().focusRequester(focus).focusable().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when {
                e.isCtrlPressed && e.key == Key.Z && e.isShiftPressed -> { op(EditOp.Redo); true }
                e.isCtrlPressed && e.key == Key.Z -> { op(EditOp.Undo); true }
                e.isCtrlPressed && e.key == Key.Y -> { op(EditOp.Redo); true }
                e.key == Key.PageDown -> { st.goTo(st.page + 1, layout.pages); true }
                e.key == Key.PageUp -> { st.goTo(st.page - 1, layout.pages); true }
                else -> false
            }
        },
    ) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp)) {
            // Toolbar: history on the left, Add widget on the right.
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Res.drawable.ic_g_undo, "Undo", enabled = msg.canUndo) { op(EditOp.Undo) }
                IconAction(Res.drawable.ic_g_redo, "Redo", enabled = msg.canRedo) { op(EditOp.Redo) }
                Spacer(Modifier.weight(1f))
                Button({ st.side = Side.ADD; st.selected = null }, shapes = ButtonDefaults.shapes()) {
                    Ico(Res.drawable.ic_add, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Add widget")
                }
            }
            Spacer(Modifier.size(16.dp))
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                DeckCanvas(hub, deck, info, layout, msg.home, st, ::op, roundedText = info.roundedText)
            }
            Spacer(Modifier.size(16.dp))
            PageBar(layout, st, ::op)
        }
        Surface(
            Modifier.width(380.dp).fillMaxHeight().padding(top = 16.dp, end = 16.dp, bottom = 16.dp),
            shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainer,
        ) {
            when {
                st.side == Side.ADD -> AddWidgetPanel(hub, deck, layout, st, ::op)
                st.side == Side.WIDGET && selected != null -> Inspector(hub, selected, st, ::op)
                else -> PagePanel(info, layout, msg.home, st, ::op)
            }
        }
    }
}

@Composable
private fun PageBar(layout: DeckLayout, st: EditorState, op: (EditOp) -> Unit) {
    val n = layout.pages
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        IconAction(Res.drawable.ic_g_chevron_left, "Previous page", enabled = st.page > 0) { st.goTo(st.page - 1, n) }
        PageDots(n, st.page, Modifier.padding(horizontal = 16.dp)) { st.goTo(it, n) }
        IconAction(Res.drawable.ic_chevron_right, "Next page", enabled = st.page < n - 1) { st.goTo(st.page + 1, n) }
        Spacer(Modifier.width(32.dp))
        IconAction(Res.drawable.ic_g_chevron_left, "Move page left", enabled = st.page > 0) { op(EditOp.MovePage(st.page, -1)); st.page-- }
        IconAction(Res.drawable.ic_chevron_right, "Move page right", enabled = st.page < n - 1) { op(EditOp.MovePage(st.page, 1)); st.page++ }
        IconAction(Res.drawable.ic_library_add, "Add page") { op(EditOp.AddPage(st.page)); st.page = if (n == 0) 0 else st.page + 1 }
        IconAction(Res.drawable.ic_delete, "Delete page", enabled = n > 0) { op(EditOp.RemovePage(st.page)) }
        IconAction(Res.drawable.ic_open_in_new, "Show on deck", enabled = n > 0) { op(EditOp.ShowPage(st.page)) }
    }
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
    val commands: Map<String, String>,
    val clock24: Boolean,
    val now: Long,
) : WidgetEnv {
    override val editing = false

    @Composable
    override fun live(w: Widget): WidgetLive {
        val mine = w.src == pcId
        return when (w.type) {
            WidgetType.BRIGHTNESS -> WidgetLive(level = deck.brightness, absolute = { (it * it * 255).roundToInt().coerceIn(1, 255) })
            WidgetType.VOLUME -> WidgetLive(level = deck.volume, absolute = { (it * deck.volumeMax).roundToInt() })
            WidgetType.WIFI -> WidgetLive(on = deck.wifi)
            WidgetType.BLUETOOTH -> WidgetLive(on = deck.bluetooth)
            WidgetType.DND -> WidgetLive(on = deck.dnd)
            WidgetType.TAP_SOUND -> WidgetLive(on = deck.tapSounds)
            WidgetType.MEDIA -> WidgetLive(on = deck.playing)
            WidgetType.BATTERY -> WidgetLive(battery = deck.battery, plugged = deck.plugged)
            WidgetType.CLOCK -> {
                val d = Date(now)
                WidgetLive(
                    time = SimpleDateFormat(if (clock24) "H:mm" else "h:mm", Locale.getDefault()).format(d),
                    ampm = if (clock24) "" else SimpleDateFormat("a", Locale.US).format(d),
                    date = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(d),
                )
            }
            WidgetType.APP -> WidgetLive(label = deck.apps[w.opt("app")]?.label)
            WidgetType.PC_VOLUME, WidgetType.PC_MUTE -> WidgetLive(level = sink?.first ?: 0.5f, on = mine && sink?.second == true, muted = mine && sink?.second == true)
            WidgetType.PC_MIC, WidgetType.PC_MIC_MUTE -> WidgetLive(level = source?.first ?: 0.5f, on = mine && source?.second == true, muted = mine && source?.second == true)
            WidgetType.PC_COMMAND -> WidgetLive(label = if (mine) commands[w.opt("cmd")] else null)
            else -> WidgetLive()
        }
    }

    @Composable
    override fun appIcon(w: Widget): (@Composable (Modifier) -> Unit)? {
        val png = deck.apps[w.opt("app")]?.icon ?: return null
        val bmp = remember(png) {
            runCatching { org.jetbrains.skia.Image.makeFromEncoded(java.util.Base64.getDecoder().decode(png)).toComposeImageBitmap() }.getOrNull()
        } ?: return null
        return { m -> Image(bmp, null, m, contentScale = ContentScale.Crop) }
    }

    override fun act(w: Widget, a: WidgetAction) {}
}

private enum class Drag { NONE, MOVE, RESIZE }

/** The deck screen at its real proportions, scaled to fit, drawn with the deck's own code. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DeckCanvas(hub: Hub, deck: DeckConn, info: DeckInfo, layout: DeckLayout, home: dev.ryly.deck.protocol.LookDto, st: EditorState, op: (EditOp) -> Unit, roundedText: Boolean) {
    val homeLook = remember(home) { home.toLook() }
    val page = st.page.coerceIn(0, (layout.pages - 1).coerceAtLeast(0))
    val look = layout.pageInfo.getOrNull(page)?.look ?: homeLook
    val sink by hub.audio.sink.collectAsState()
    val source by hub.audio.source.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val env = PreviewEnv(
        hub.config.pcId, deck.live ?: DeckLive(), sink?.let { it.volume to it.muted }, source?.let { it.volume to it.muted },
        hub.config.commands.associate { it.id to it.name }, info.clock24, now,
    )
    // Mouse wheel flips pages (one flip per scroll burst).
    var lastFlip by remember { mutableLongStateOf(0L) }
    val pages by rememberUpdatedState(layout.pages)

    BoxWithConstraints(
        Modifier.fillMaxSize().onPointerEvent(PointerEventType.Scroll) { e ->
            val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
            val v = if (abs(d.x) > abs(d.y)) d.x else d.y
            val t = System.currentTimeMillis()
            if (abs(v) > 0.5f && t - lastFlip > 350) { lastFlip = t; st.goTo(st.page + if (v > 0) 1 else -1, pages) }
        },
        contentAlignment = Alignment.Center,
    ) {
        val scale = min(maxWidth.value / info.screenW, maxHeight.value / info.screenH)
        val outer = LocalDensity.current
        Box(
            Modifier.size((info.screenW * scale).dp, (info.screenH * scale).dp)
                .border(2.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp))
                .padding(2.dp).clip(RoundedCornerShape(18.dp)),
        ) {
            // Lay the page out in the deck's own dp, then scale it down.
            CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, outer.fontScale)) {
                DeckTheme(look, info.systemSeed, roundedText) {
                    Box(Modifier.size(info.screenW.dp, info.screenH.dp).background(MaterialTheme.colorScheme.background)) {
                        if (layout.pages == 0) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("The deck is empty", null) }
                        } else {
                            PageArea(env, info, layout, page, st, op)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PageArea(env: WidgetEnv, info: DeckInfo, layout: DeckLayout, page: Int, st: EditorState, op: (EditOp) -> Unit) {
    val d = LocalDensity.current
    val grid = with(d) { DeckGrid.compute(d, info.screenW.dp.toPx(), info.screenH.dp.toPx(), layout.cols, layout.rows) }
    val current = layout.copy(widgets = layout.widgets.map { st.pending[it.id] ?: it })
    var drag by remember { mutableStateOf(Drag.NONE) }
    var dragId by remember { mutableStateOf<Long?>(null) }
    var delta by remember { mutableStateOf(Offset.Zero) }

    /** Where the dragged widget would land. */
    fun target(w: Widget): Widget = when (drag) {
        Drag.MOVE -> grid.snap(w, grid.topLeft(w.x, w.y) + delta)
        Drag.RESIZE -> {
            val t = w.type
            w.copy(
                w = ((grid.span(w.w) + delta.x + grid.gap) / grid.pitch).roundToInt().coerceIn(t.minW, min(current.maxW(t), layout.cols - w.x)),
                h = ((grid.span(w.h) + delta.y + grid.gap) / grid.pitch).roundToInt().coerceIn(t.minH, min(current.maxH(t), layout.rows - w.y)),
            )
        }
        Drag.NONE -> w
    }
    val dragged = current.widgets.find { it.id == dragId }
    // While dragging, preview what the deck will do: the same DeckLayout.place it runs on drop.
    val proposal = dragged?.takeIf { drag != Drag.NONE }?.let(::target)
    val plan = proposal?.let { if (it == dragged) null else current.place(it) }
    val shown = plan?.layout ?: current
    val onPage = shown.widgets.filter { it.page == page }
    val widgetsNow by rememberUpdatedState(current.widgets.filter { it.page == page })
    val handleR = with(d) { 22.dp.toPx() }

    fun hit(p: Offset): Widget? = widgetsNow.lastOrNull { w ->
        val tl = grid.topLeft(w.x, w.y)
        p.x in tl.x..(tl.x + grid.span(w.w)) && p.y in tl.y..(tl.y + grid.span(w.h))
    }
    fun onHandle(p: Offset): Widget? = widgetsNow.find { it.id == st.selected }?.takeIf { w ->
        val corner = grid.topLeft(w.x, w.y) + Offset(grid.span(w.w).toFloat(), grid.span(w.h).toFloat())
        (p - corner).getDistance() < handleR * 1.6f
    }

    if (onPage.isEmpty() && drag == Drag.NONE) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { EmptyState("This page is empty", null) }
    }
    val c = MaterialTheme.colorScheme
    // The empty cell new widgets go to, while Add widget is open.
    st.cell?.takeIf { st.side == Side.ADD }?.let { (x, y) ->
        Box(Modifier.fillMaxSize().drawBehind {
            drawRoundRect(
                c.primary, grid.topLeft(x, y), Size(grid.cell.toFloat(), grid.cell.toFloat()), CornerRadius(28.dp.toPx()),
                style = Stroke(3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
            )
        })
    }
    for (w in onPage) {
        val isDragged = w.id == dragId && drag != Drag.NONE
        val geo = if (isDragged) proposal ?: w else w
        val tl = if (isDragged && drag == Drag.MOVE) grid.topLeft(w.x, w.y) + delta else grid.topLeft(geo.x, geo.y)
        val selected = w.id == st.selected
        val leaving = plan != null && plan.parked.any { it.id == w.id }
        Box(
            Modifier.offset { IntOffset(tl.x.toInt(), tl.y.toInt()) }
                .size(with(d) { grid.span(geo.w).toDp() }, with(d) { grid.span(geo.h).toDp() })
                .ring(if (selected) 1f else 0f, focusBrush(), RoundedCornerShape(28.dp), gap = 6.dp, width = 4.dp)
                .alpha(if (leaving) 0.3f else if (isDragged && drag == Drag.MOVE) 0.9f else 1f)
                .pointerHoverIcon(PointerIcon(Cursor(Cursor.MOVE_CURSOR))),
        ) { WidgetContent(env, w, enabled = false) }
    }
    // Landing spot while moving, like the deck's drop outline.
    if (drag == Drag.MOVE && proposal != null) {
        Box(
            Modifier.offset { grid.topLeft(proposal.x, proposal.y).let { IntOffset(it.x.toInt(), it.y.toInt()) } }
                .size(with(d) { grid.span(proposal.w).toDp() }, with(d) { grid.span(proposal.h).toDp() })
                .border(3.dp, if (plan != null || proposal == dragged) c.primary else c.error, RoundedCornerShape(28.dp)),
        )
    }
    // Resize handle on the selected widget.
    widgetsNow.find { it.id == st.selected }?.let { w ->
        val geo = if (w.id == dragId && drag == Drag.RESIZE) proposal ?: w else w
        if (!(w.id == dragId && drag == Drag.MOVE)) {
            val corner = grid.topLeft(geo.x, geo.y) + Offset(grid.span(geo.w).toFloat(), grid.span(geo.h).toFloat())
            Box(
                Modifier.offset { IntOffset((corner.x - handleR).toInt(), (corner.y - handleR).toInt()) }
                    .size(with(d) { (handleR * 2).toDp() })
                    .pointerHoverIcon(PointerIcon(Cursor(Cursor.SE_RESIZE_CURSOR))),
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(with(d) { (handleR * 1.1f).toDp() }).clip(CircleShape).background(c.primary).border(3.dp, c.onPrimary, CircleShape)) }
        }
    }
    // Input on top: click selects (or picks an empty cell), drag moves, the handle resizes.
    Box(
        Modifier.fillMaxSize().pointerInput(layout, page) {
            awaitEachGesture {
                val down = awaitFirstDown()
                val handleWidget = onHandle(down.position)
                val w = handleWidget ?: hit(down.position)
                if (w == null) {
                    st.selected = null
                    st.cell = grid.cellAt(down.position)
                    if (st.side == Side.WIDGET) st.side = Side.PAGE
                    return@awaitEachGesture
                }
                st.selected = w.id
                st.cell = null
                st.side = Side.WIDGET
                dragId = w.id
                delta = Offset.Zero
                var moved = false
                try {
                    while (true) {
                        val ch = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val total = ch.position - down.position
                        if (!moved && total.getDistance() > viewConfiguration.touchSlop) {
                            moved = true
                            drag = if (handleWidget != null) Drag.RESIZE else Drag.MOVE
                        }
                        if (moved) { delta = total; ch.consume() }
                    }
                    if (moved) {
                        val t = target(w)
                        if (t != w) {
                            // Show the deck's result right away; its layout echo replaces it.
                            current.place(t)?.let { p -> p.layout.widgets.forEach { st.pending[it.id] = it } }
                            op(EditOp.Place(t.toDto()))
                        }
                    }
                } finally {
                    drag = Drag.NONE
                    dragId = null
                    delta = Offset.Zero
                }
            }
        },
    )
}

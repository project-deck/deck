package dev.ryly.deck.ui

import dev.ryly.deck.web.where
import dev.ryly.deck.ui.common.*

import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.ui.common.SetupNotice
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.LOCAL_SOURCE
import dev.ryly.deck.data.Packing
import dev.ryly.deck.data.PackedCard
import dev.ryly.deck.data.Source as WidgetSource
import dev.ryly.deck.data.TemplateGroup
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetCatalog
import dev.ryly.deck.data.WidgetTemplate
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.isRemote
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.PreviewEnv
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.WidgetPreview
import dev.ryly.deck.ui.common.asPreviewWidget
import dev.ryly.deck.web.pluginWidget
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.floor

// Add widget: every widget a source offers, as small previews drawn by the deck's own widget code,
// packed into cards of related widgets (Packing.kt). Touch only, like Deck mode under it.

/** A preview cell and the gap between cells. */
private val CELL = 64.dp
private val GAP = 8.dp
private val CARD_PAD = 12.dp

/** Previews draw as if each cell were this much bigger, so icons and labels stay readable. */
private const val PREVIEW_SCALE = 0.6f

/** Narrowest card, in cells: room for its title and description. */
private const val MIN_CARD_COLS = 3

/** A card's title and description, in cells (for comparing layouts). */
private const val HEADER_CELLS = 1.1f

/** A Recently removed preview's box. */
private val REMOVED_W = 88.dp
private val REMOVED_H = 64.dp

/** Add widget's Home Assistant source key (desktops use their ids). */
private const val HA_SOURCE = "ha"
private const val REMOVED = "\u0000removed"
private const val BASICS = "\u0000basics"
private const val WEB = "\u0000web"
private const val PLUGINS = "\u0000plugins"

/** Separates a source's key from a group's name in scroll anchors. */
private const val SEP = '\n'

/** One source of widgets: Basics, this deck, a Home Assistant server, a desktop, Web. */
private class Source(
    val key: String,
    val title: String,
    val icon: DrawableResource,
    val groups: List<TemplateGroup>,
    val src: String = key,
    val connect: Boolean = false,
    val plugins: Boolean = false,
)

/** One preview in a card, and the widget it adds. */
private class Item(
    val key: String,
    val size: Pair<Int, Int>,
    val preview: Widget,
    val template: WidgetTemplate? = null,
    val make: () -> Widget,
)

/** A card of related widgets: a group of a source's types, or one plugin's widgets. */
private class Card(val name: String, val description: String, val items: List<Item>)

private fun span(cells: Int): Dp = CELL * cells + GAP * (cells - 1)
private fun cardWidth(cols: Int): Dp = span(cols) + CARD_PAD * 2

@Composable
fun AddWidgetPanel(vm: MainViewModel, p: Panel.AddWidget) {
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val haInstances = vm.web.ha.status.allInstances
    val sources = buildList {
        add(Source(BASICS, "Basics", Res.drawable.ic_dashboard, listOf(WidgetCatalog.basics), src = ""))
        add(Source("", LOCAL_SOURCE, Res.drawable.ic_sports_esports, WidgetCatalog.device))
        when (haInstances.size) {
            0 -> add(Source(HA_SOURCE, "Home Assistant", Res.drawable.ic_home, WidgetCatalog.homeAssistant, connect = true))
            1 -> add(Source("$HA_SOURCE:${haInstances[0].id}", "Home Assistant", Res.drawable.ic_home, WidgetCatalog.homeAssistant))
            else -> haInstances.forEach { add(Source("$HA_SOURCE:${it.id}", it.displayName, Res.drawable.ic_home, WidgetCatalog.homeAssistant)) }
        }
        vm.link.pcs.forEach { add(Source(it.pc.id, it.pc.name, Res.drawable.ic_g_computer, WidgetCatalog.desktop)) }
        add(Source(WEB, "Web", Res.drawable.ic_g_link, listOf(WidgetCatalog.web), src = ""))
        add(Source(PLUGINS, "Plugins", Res.drawable.ic_g_extension, emptyList(), src = "", plugins = true))
    }
    fun matches(vararg names: String) = q.isEmpty() || names.any { it.contains(q, ignoreCase = true) }

    fun haSourceId(key: String): String? = key.removePrefix("$HA_SOURCE:").takeIf { key.startsWith("$HA_SOURCE:") }
    fun makeFromTemplate(t: WidgetTemplate, src: String): Widget {
        val desk = if (src.isEmpty() || src.startsWith(HA_SOURCE)) null else src
        var w = t.build(System.nanoTime(), vm.deckPage, desk)
        haSourceId(src)?.let { inst ->
            val primary = w.visual.primarySource
            if (primary is WidgetSource.Ha) w = w.copy(visual = w.visual.withPrimarySource(primary.copy(instance = inst)))
        }
        // Populate AI templates with live limits immediately so every item is concrete & editable.
        if (t.id == "ai.limit" && desk != null) {
            val a = vm.link.pc(desk)?.ai?.accounts?.firstOrNull { it.windows.isNotEmpty() }
            val first = a?.windows?.firstOrNull()
            if (a != null && first != null) {
                w = w.copy(visual = Visual.Meter(WidgetSource.Ai(desk, a.provider, first.id, a.email, first.title)))
            }
        } else if (t.id == "ai.overview" && desk != null) {
            val limits = vm.link.pc(desk)?.ai?.accounts.orEmpty()
                .flatMap { acct -> acct.windows.map { acct to it } }
                .take(4)
                .mapIndexed { idx, (acct, win) ->
                    StackItem.Meter(
                        id = "ai:$idx:${acct.provider}:${win.id}",
                        source = WidgetSource.Ai(desk, acct.provider, win.id, acct.email, win.title),
                        label = win.title,
                        glyph = acct.provider,
                    )
                }
            if (limits.isNotEmpty()) {
                w = w.copy(visual = Visual.Stack(axis = StackAxis.COLUMN, items = limits))
            }
        }
        return w
    }

    val shown = sources.mapNotNull { s ->
        val cards = if (s.plugins) {
            vm.plugins.all.mapNotNull { p ->
                val m = p.manifest ?: return@mapNotNull null
                val items = m.widgets.mapIndexedNotNull { i, pw ->
                    val built = pluginWidget(p.url, pw, -1000L - i, 0) ?: return@mapIndexedNotNull null
                    if (!matches(pw.title, pluginName(p), s.title)) return@mapIndexedNotNull null
                    val pwSize = (pw.w ?: built.w).coerceAtMost(2) to (pw.h ?: built.h).coerceAtMost(2)
                    val prev = built.copy(
                        w = pwSize.first,
                        h = pwSize.second,
                        look = built.look.copy(label = pw.title, showLabel = true, color = "primary"),
                    )
                    Item("${p.url}\n${pw.id}", pwSize, prev) {
                        pluginWidget(p.url, pw, System.nanoTime(), vm.deckPage) ?: built
                    }
                }
                items.takeIf { it.isNotEmpty() }?.let { Card(pluginName(p), p.where { id -> vm.link.pc(id)?.pc?.name }, it) }
            }
        } else {
            s.groups.mapNotNull { g ->
                g.templates.filter { matches(it.name, g.name, s.title) }.takeIf { it.isNotEmpty() }?.let { tpls ->
                    Card(g.name, g.description, tpls.map { t ->
                        val desk = if (s.src.isEmpty() || s.src.startsWith(HA_SOURCE)) null else s.src
                        Item(t.id, t.previewW to t.previewH, t.asPreviewWidget(desk), template = t) { makeFromTemplate(t, s.src) }
                    })
                }
            }
        }
        when {
            s.connect -> s.takeIf { matches(s.title) }?.let { it to emptyList<Card>() }
            s.plugins -> s.takeIf { cards.isNotEmpty() || matches(s.title, "plugin") }?.let { it to cards }
            cards.isEmpty() -> null
            else -> s to cards
        }
    }
    val removed = vm.layout.pruned().parked.filter { matches(parkedName(vm, it), it.visual.defaultTitle()) }

    fun added(w: Widget?, template: WidgetTemplate? = null) {
        vm.panel = if (w != null && template?.pickHaEntity == true) {
            Panel.PickEntity(
                widget = w.id,
                domainFilter = template.haDomainFilter,
                autoPickVisual = template.autoPickVisual,
            )
        } else null
        if (w != null) vm.editingWidget = w.id
    }

    val deckEnv = rememberDeckEnv(vm)
    val previewEnv = remember(deckEnv) { PreviewEnv(deckEnv) }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Where each source and card sits in the scrolling content, for the rail.
    val anchors = remember { mutableMapOf<String, LayoutCoordinates>() }
    val content = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun yOf(key: String): Float? {
        val c = content[0]?.takeIf { it.isAttached } ?: return null
        val a = anchors[key]?.takeIf { it.isAttached } ?: return null
        return c.localPositionOf(a, Offset.Zero).y
    }
    // A source picked in the rail stays the current one until the list is dragged. Near the end,
    // the list can't scroll its top up to the top, and the rail would show the last source instead.
    var picked by remember { mutableStateOf<String?>(null) }
    // The group picked with it, if one was.
    var pickedGroup by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(scroll) {
        scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) { picked = null; pickedGroup = null } }
    }
    fun jump(key: String) {
        picked = key.substringBefore(SEP)
        pickedGroup = key.takeIf { SEP in it }
        yOf(key)?.let { y -> scope.launch { scroll.animateScrollTo(y.toInt()) } }
    }
    val railKeys = (if (removed.isNotEmpty()) listOf(REMOVED) else emptyList()) + shown.map { it.first.key }
    val keys by rememberUpdatedState(railKeys)
    val threshold = with(LocalDensity.current) { 120.dp.toPx() }
    // The source being read: the last one whose top has scrolled past the top of the list.
    val current by remember {
        derivedStateOf {
            picked?.takeIf { it in keys }?.let { return@derivedStateOf it }
            val top = scroll.value + threshold
            if (scroll.value >= scroll.maxValue && scroll.maxValue > 0) keys.lastOrNull()
            else keys.lastOrNull { (yOf(it) ?: Float.MAX_VALUE) <= top } ?: keys.firstOrNull()
        }
    }

    // The group being read in that source, the same way.
    val groupKeys by rememberUpdatedState(shown.associate { (s, groups) -> s.key to groups.map { "${s.key}$SEP${it.name}" } })
    val currentGroup by remember {
        derivedStateOf {
            val src = current ?: return@derivedStateOf null
            val gs = groupKeys[src].orEmpty()
            pickedGroup?.takeIf { picked == src && it in gs }?.let { return@derivedStateOf it }
            val top = scroll.value + threshold
            if (scroll.value >= scroll.maxValue && scroll.maxValue > 0) gs.lastOrNull()
            else gs.lastOrNull { (yOf(it) ?: Float.MAX_VALUE) <= top } ?: gs.firstOrNull()
        }
    }

    // The rail keeps the source being read, and its groups, in view.
    val railShown = remember { BringIntoViewRequester() }
    LaunchedEffect(current, p.allRemoved) { railShown.bringIntoView() }

    // A sheet; its close button floats at the top right, over the cards.
    val edge = LocalEdge.current
    val railState = rememberRailState(edge.v(28.dp))
    Row(Modifier.fillMaxSize()) {
        // Rail: search, then a link to each source; the one being read lists its groups.
        Column(
            Modifier.width(240.dp).fillMaxHeight().rail(railState).padding(vertical = edge.v(28.dp)),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SearchField(query, { query = it; picked = null }, Modifier.fillMaxWidth().padding(bottom = 12.dp))
            if (removed.isNotEmpty()) {
                val here = p.allRemoved || current == REMOVED
                NavItem(Res.drawable.ic_g_undo, "Recently removed", here, if (here) Modifier.bringIntoViewRequester(railShown) else Modifier, selectOnFocus = false) {
                    if (p.allRemoved) vm.panel = p.copy(allRemoved = false)
                    jump(REMOVED)
                }
            }
            shown.forEach { (s, groups) ->
                val here = current == s.key && !p.allRemoved
                // The source being read opens to list its groups, as a settings tab does.
                RailEntry(
                    railState, s.icon, s.title, here,
                    open = here,
                    links = groups.map { it.name },
                    current = currentGroup?.substringAfter(SEP),
                    modifier = if (here) Modifier.bringIntoViewRequester(railShown) else Modifier,
                    selectOnFocus = false,
                    onLink = { jump("${s.key}$SEP$it") },
                ) {
                    if (p.allRemoved) vm.panel = p.copy(allRemoved = false)
                    jump(s.key)
                }
            }
        }
        Spacer(Modifier.width(24.dp))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
            // Columns that fit even when two cards share a row (each card has its own padding).
            val cols = maxOf(MIN_CARD_COLS, floor(((maxWidth - CARD_PAD * 4 + GAP) / (CELL + GAP))).toInt())
            when {
                p.allRemoved -> RemovedOverview(vm, deckEnv, removed, back = { vm.panel = p.copy(allRemoved = false) }) { added(vm.addParked(it, p.cell)) }
                shown.isEmpty() && removed.isEmpty() ->
                    Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 56.dp)
                else -> Column(
                    Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = edge.v(28.dp)).onPlaced { content[0] = it },
                    verticalArrangement = Arrangement.spacedBy(GAP),
                ) {
                    if (removed.isNotEmpty()) {
                        RemovedRow(
                            vm, deckEnv, removed, Modifier.onPlaced { anchors[REMOVED] = it },
                            more = { vm.panel = p.copy(allRemoved = true) },
                        ) { added(vm.addParked(it, p.cell)) }
                    }
                    shown.forEach { (s, groups) ->
                        key(s.key) {
                            // A source that is just one group of the same name (Basics) needs no header of its own.
                            val single = groups.size == 1 && groups[0].name == s.title
                            if (!single) SourceHeader(s.icon, s.title, Modifier.onPlaced { anchors[s.key] = it })
                            // A desktop whose widgets won't all work yet: set that up there first.
                            vm.link.pc(s.src)?.takeIf { it.status == LinkStatus.ONLINE }?.let { conn ->
                                conn.setup.forEach { n -> SetupNotice(n, conn.pc.name) { vm.link.openSetup(conn.pc.id, n.id) } }
                            }
                            if (s.connect) {
                                ShapeAction(
                                    Res.drawable.ic_home, "Connect", RoundedCornerShape(20.dp),
                                    MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                                    Modifier.padding(start = CARD_PAD), size = CELL,
                                ) { vm.panel = Panel.HaSetup(returnToAddWidget = true) }
                            } else {
                                val rows = remember(groups.map { g -> g.items.map { it.key } }, cols) {
                                    Packing.rows(groups.map { g -> g.items.map { it.size } }, cols, MIN_CARD_COLS, HEADER_CELLS)
                                }
                                rows.forEach { row ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(GAP)) {
                                        row.cards.forEachIndexed { i, card ->
                                            val g = groups[card.group]
                                            val anchor = "${s.key}$SEP${g.name}"
                                            // The last card in a row takes what's left of it.
                                            val width = if (i == row.cards.lastIndex) Modifier.weight(1f) else Modifier.width(cardWidth(card.cols))
                                            GroupCard(
                                                g, card, row.rows, previewEnv,
                                                width.onPlaced {
                                                    anchors[anchor] = it
                                                    if (single) anchors[s.key] = it
                                                },
                                                carry = { item -> carryOut(vm) { item.make() } },
                                            ) { item -> added(vm.addWidget(item.make(), p.cell), item.template) }
                                        }
                                    }
                                }
                                if (s.plugins) {
                                    ShapeAction(
                                        Res.drawable.ic_add, "Add plugin", RoundedCornerShape(20.dp),
                                        MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer,
                                        Modifier.padding(start = CARD_PAD).then(if (groups.isEmpty()) Modifier.onPlaced { anchors[s.key] = it } else Modifier), size = CELL,
                                    ) { vm.panel = Panel.AddPlugin(returnToAddWidget = true) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceHeader(icon: DrawableResource, title: String, modifier: Modifier) = Row(
    modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Ico(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp)
    Spacer(Modifier.width(10.dp))
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** A card's title and its one line of description. */
@Composable
private fun CardHeader(title: String, description: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(
        description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
    Spacer(Modifier.height(10.dp))
}

/** Cards are drawn like a small piece of a deck page. */
@Composable
private fun cardModifier() = Modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.background).padding(CARD_PAD)

/** One card's widgets, packed into [rows] rows of cells as [card] places them. */
@Composable
private fun GroupCard(
    g: Card,
    card: PackedCard,
    rows: Int,
    env: WidgetEnv,
    modifier: Modifier,
    carry: @Composable (Item) -> Modifier,
    onAdd: (Item) -> Unit,
) {
    Column(modifier.then(cardModifier())) {
        CardHeader(g.name, g.description)
        Box(Modifier.size(span(card.block.cols), span(rows))) {
            g.items.forEachIndexed { i, item ->
                key(item.key) {
                    val (w, h) = item.size
                    PreviewTile(
                        env, item.preview, PREVIEW_SCALE,
                        Modifier.offset((CELL + GAP) * card.block.x[i], (CELL + GAP) * card.block.y[i]).size(span(w), span(h)),
                        carry(item),
                    ) { onAdd(item) }
                }
            }
        }
    }
}

/** A widget preview that adds on tap, or is carried out onto the deck with a long press. */
@Composable
private fun PreviewTile(env: WidgetEnv, w: Widget, scale: Float, modifier: Modifier, carry: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.92f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    Box(modifier.graphicsLayer { scaleX = s; scaleY = s }) {
        WidgetPreview(env, w, scale, Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().then(carry).clickable(interaction, null, onClick = onClick))
    }
}

/** One row of recently removed widgets, ending in a button for the rest when they don't all fit. */
@Composable
private fun RemovedRow(vm: MainViewModel, env: WidgetEnv, removed: List<Widget>, modifier: Modifier, more: () -> Unit, onAdd: (Widget) -> Unit) {
    Column(modifier.fillMaxWidth().then(cardModifier())) {
        CardHeader("Recently removed", "Kept for 24 hours")
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val fit = maxOf(1, floor(((maxWidth + GAP) / (REMOVED_W + GAP))).toInt())
            val all = removed.size <= fit
            val first = if (all) removed else removed.take(fit - 1)
            Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                first.forEach { w -> key(w.id) { RemovedTile(vm, env, w) { onAdd(w) } } }
                if (!all) MoreTile(removed.size - first.size, more)
            }
        }
    }
}

/** Every recently removed widget, opened from the end of [RemovedRow]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemovedOverview(vm: MainViewModel, env: WidgetEnv, removed: List<Widget>, back: () -> Unit, onAdd: (Widget) -> Unit) {
    Column(Modifier.fillMaxSize().padding(top = LocalEdge.current.v(28.dp))) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
            IconButton(back, Modifier.noFocus()) { Ico(Res.drawable.ic_arrow_back) }
            Spacer(Modifier.width(8.dp))
            Text("Recently removed", style = MaterialTheme.typography.titleLarge)
        }
        FlowRow(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = CARD_PAD, end = CARD_PAD, bottom = LocalEdge.current.v(28.dp)),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            removed.forEach { w -> key(w.id) { RemovedTile(vm, env, w) { onAdd(w) } } }
        }
    }
}

/** A removed widget with its own size, look and state, scaled down to fit, and its name under it. */
@Composable
private fun RemovedTile(vm: MainViewModel, env: WidgetEnv, w: Widget, onClick: () -> Unit) {
    // Its size at the preview scale, then shrunk further until it fits the box.
    val cell = CELL / PREVIEW_SCALE
    val gap = GAP / PREVIEW_SCALE
    val fullW = cell * w.w + gap * (w.w - 1)
    val fullH = cell * w.h + gap * (w.h - 1)
    val scale = minOf(REMOVED_W / fullW, REMOVED_H / fullH)
    Column(Modifier.width(REMOVED_W), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(REMOVED_W, REMOVED_H), contentAlignment = Alignment.Center) {
            PreviewTile(env, w, scale, Modifier.size(fullW * scale, fullH * scale), carryOut(vm) { w }, onClick)
        }
        Spacer(Modifier.height(6.dp))
        // Where it came from, then its name.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(sourceIcon(w), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
            Spacer(Modifier.width(4.dp))
            Text(
                parkedName(vm, w), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The icon of the source a widget comes from, as the rail shows it. */
private fun sourceIcon(w: Widget): DrawableResource = when (val src = w.visual.primarySource) {
    null -> Res.drawable.ic_dashboard
    is WidgetSource.Ha -> Res.drawable.ic_home
    is WidgetSource.Web -> Res.drawable.ic_g_link
    is WidgetSource.Picture -> Res.drawable.ic_dashboard
    else -> if (src.isRemote) Res.drawable.ic_g_computer else Res.drawable.ic_sports_esports
}

@Composable
private fun MoreTile(count: Int, onClick: () -> Unit) {
    Column(Modifier.width(REMOVED_W).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(REMOVED_H).clip(RoundedCornerShape(20.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("+$count", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface) }
        Spacer(Modifier.height(6.dp))
        Text("See all", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

/**
 * Long-press a tile (long enough that a scroll gets in first) and drag it out of the panel onto
 * the deck. The panel hides while the widget is carried, but stays alive so this gesture keeps
 * running; the deck screen follows [MainViewModel.carry] and places the widget on release.
 */
@Composable
private fun carryOut(vm: MainViewModel, make: () -> Widget): Modifier {
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val makeNow by rememberUpdatedState(make)
    val haptics = LocalHapticFeedback.current
    return Modifier
        .onPlaced { coords[0] = it }
        .pointerInput(Unit) {
            val timeout = viewConfiguration.longPressTimeoutMillis + 100
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                // Null = held still long enough; false = let go or moved first (a tap or a scroll).
                val early = withTimeoutOrNull(timeout) {
                    var r: Boolean? = null
                    while (r == null) {
                        val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                        if (ch == null || !ch.pressed || (ch.position - down.position).getDistance() > slop) r = false
                    }
                    r
                }
                if (early != null) return@awaitEachGesture
                val start = coords[0]?.takeIf { it.isAttached } ?: return@awaitEachGesture
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.startCarry(makeNow(), start.localToWindow(down.position))
                // From here on everything is ours, so the tile's click and the scroll never fire.
                while (true) {
                    val ch = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    ch.consume()
                    coords[0]?.takeIf { it.isAttached }?.let { vm.carry?.window = it.localToWindow(ch.position) }
                    if (!ch.pressed) break
                }
                vm.carry?.released = true
            }
        }
}

private fun parkedName(vm: MainViewModel, w: Widget): String =
    w.look.label.ifBlank {
        val src = w.visual.primarySource
        if (src is WidgetSource.App) widgetApp(vm, w)?.label ?: "App" else w.visual.defaultTitle()
    }

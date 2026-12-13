package dev.ryly.deck.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.LOCAL_SOURCE
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PackedBlock
import dev.ryly.deck.data.Packing
import dev.ryly.deck.data.Source as WidgetSource
import dev.ryly.deck.data.TemplateGroup
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetCatalog
import dev.ryly.deck.data.WidgetTemplate
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.isRemote
import dev.ryly.deck.data.minH
import dev.ryly.deck.data.minW
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.PairedDesktop
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.PreviewEnv
import dev.ryly.deck.ui.common.WidgetEnv
import dev.ryly.deck.ui.common.WidgetPreview
import dev.ryly.deck.ui.common.asPreviewWidget
import dev.ryly.deck.web.PluginDto
import dev.ryly.deck.web.PluginWidget
import dev.ryly.deck.web.pluginWidget
import dev.ryly.deck.web.title
import dev.ryly.deck.web.where
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.abs

// Add widget shelf: a full-width two-row shelf under the deck preview. Each group packs into
// exactly two rows of real widget previews drawn by shared/ui, scrolling sideways with the mouse
// wheel. Integration setup lives on the Integrations tab, linked from here instead of inlined.

private val CELL = 82.dp
private val GAP = 8.dp
private val CARD_PAD = 12.dp
private val CARD_H = 246.dp
private val SOURCE_H = 24.dp
private const val PREVIEW_SCALE = 0.78f
private const val MIN_CARD_COLS = 3
private val REMOVED_W = 92.dp
private val REMOVED_H = 74.dp
private const val MAX_REMOVED_INLINE = 4

private const val REMOVED_KEY = "\u0000removed"
private const val BASICS_KEY = "\u0000basics"
private const val HA_KEY = "ha"
private const val WEB_KEY = "\u0000web"
private const val PLUGINS_KEY = "\u0000plugins"

private sealed interface ShelfSource {
    val key: String
    val title: String
    val icon: DrawableResource
}

private class CatalogSource(
    override val key: String,
    override val title: String,
    override val icon: DrawableResource,
    val groups: List<TemplateGroup>,
    val src: String = key,
    val showHeader: Boolean = true,
) : ShelfSource

private class SetupSource(
    override val key: String,
    override val title: String,
    override val icon: DrawableResource,
    val description: String,
    val actionLabel: String,
    val target: Integration,
) : ShelfSource

private class PluginsSource(
    val plugins: List<Pair<PluginDto, List<Pair<PluginWidget, Widget>>>>,
    val showAddCard: Boolean,
) : ShelfSource {
    override val key = PLUGINS_KEY
    override val title = "Plugins"
    override val icon = Res.drawable.ic_g_extension
}

private fun span(cells: Int): Dp = CELL * cells + GAP * (cells - 1)
private fun cardWidth(cols: Int): Dp = span(cols) + CARD_PAD * 2

internal fun pluginName(p: PluginDto) = p.title()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AddWidgetShelf(
    hub: Hub,
    deck: DeckConn,
    info: DeckInfo,
    layout: DeckLayout,
    deckEnv: WidgetEnv,
    pageLook: Look,
    st: EditorState,
    op: (EditOp) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val nav = LocalAppNav.current
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    fun matches(vararg names: String) = q.isEmpty() || names.any { it.contains(q, ignoreCase = true) }
    fun spot(w: Int, h: Int, probe: Widget) = st.cell ?: layout.firstFree(st.page, w, h, probe)
    fun haSourceId(key: String): String? = key.removePrefix("$HA_KEY:").takeIf { key.startsWith("$HA_KEY:") }

    // Every desktop paired with the deck, with this desktop first (falling back to just this one for older decks).
    val desktops = remember(info.desktops, hub.config.pcId, hub.config.name) {
        val self = PairedDesktop(hub.config.pcId, hub.config.name)
        val others = info.desktops.filter { it.id != self.id }
        listOf(self) + others
    }
    val haInstances = deck.ha.allInstances
    val webGroup = remember { WidgetCatalog.web.copy(description = "From any URL that returns state") }

    val allSources: List<ShelfSource> = buildList {
        add(CatalogSource(BASICS_KEY, "Basics", Res.drawable.ic_dashboard, listOf(WidgetCatalog.basics), src = "", showHeader = false))
        add(CatalogSource("", LOCAL_SOURCE, Res.drawable.ic_sports_esports, WidgetCatalog.device))
        desktops.forEach { d ->
            add(CatalogSource(d.id, d.name, Res.drawable.ic_g_computer, WidgetCatalog.desktop))
        }
        when (haInstances.size) {
            0 -> add(SetupSource(HA_KEY, "Home Assistant", Res.drawable.ic_home, "Not connected", "Set up in Integrations", Integration.HA))
            1 -> add(CatalogSource("$HA_KEY:${haInstances[0].id}", "Home Assistant", Res.drawable.ic_home, WidgetCatalog.homeAssistant))
            else -> haInstances.forEach { add(CatalogSource("$HA_KEY:${it.id}", it.displayName, Res.drawable.ic_home, WidgetCatalog.homeAssistant)) }
        }
        add(CatalogSource(WEB_KEY, "Web", Res.drawable.ic_g_link, listOf(webGroup), src = "", showHeader = false))
        val loadedPlugins = deck.plugins.mapNotNull { p ->
            val m = p.manifest ?: return@mapNotNull null
            val items = m.widgets.mapIndexedNotNull { i, pw ->
                pluginWidget(p.url, pw, -1000L - i, 0)?.let { pw to it }
            }
            if (items.isEmpty()) null else p to items
        }
        add(PluginsSource(loadedPlugins, showAddCard = true))
    }

    // Apply search across sources and removed widgets.
    val shown: List<ShelfSource> = allSources.mapNotNull { s ->
        when (s) {
            is CatalogSource -> {
                val groups = s.groups.mapNotNull { g ->
                    g.templates.filter { matches(it.name, g.name, s.title) }.takeIf { it.isNotEmpty() }?.let { g.copy(templates = it) }
                }
                if (groups.isEmpty()) null else CatalogSource(s.key, s.title, s.icon, groups, s.src, s.showHeader)
            }
            is SetupSource -> s.takeIf { matches(s.title) }
            is PluginsSource -> {
                val matchingPlugins = s.plugins.mapNotNull { (p, items) ->
                    val name = pluginName(p)
                    val filtered = items.filter { (pw, built) -> matches(pw.title, built.visual.defaultTitle(), name, s.title) }
                    if (filtered.isEmpty()) null else p to filtered
                }
                val showAdd = q.isEmpty() || matches("Add plugin", "Plugins")
                if (matchingPlugins.isEmpty() && !showAdd) null else PluginsSource(matchingPlugins, showAdd)
            }
        }
    }
    val removed = layout.pruned().parked.filter { matches(removedName(deck, it), it.visual.defaultTitle()) }
    LaunchedEffect(removed.isEmpty()) { if (removed.isEmpty()) st.allRemoved = false }

    fun makeWidget(t: WidgetTemplate, src: String): Widget {
        val haId = haSourceId(src)
        val desk = if (src.isEmpty() || haId != null) null else src
        var w = t.build(NEW_ID, st.page, desk)
        if (haId != null) {
            val primary = w.visual.primarySource
            if (primary is WidgetSource.Ha) {
                w = w.copy(visual = w.visual.withPrimarySource(primary.copy(instance = haId)))
            }
        }
        if (t.id == "ai.limit" && desk == hub.config.pcId) {
            val ai = hub.ai.state.value
            val a = ai.accounts.firstOrNull { it.windows.isNotEmpty() }
            val first = a?.windows?.firstOrNull()
            if (a != null && first != null) {
                val multi = ai.accounts.count { it.provider == a.provider } > 1
                w = w.copy(
                    visual = w.visual.withPrimarySource(
                        WidgetSource.Ai(desk, a.provider, first.id, if (multi) a.email else null, fallbackTitle = first.title),
                    ),
                )
            }
        }
        if (t.id == "ai.overview" && desk == hub.config.pcId) {
            val ai = hub.ai.state.value
            val counts = ai.accounts.groupingBy { it.provider }.eachCount()
            val limits = ai.accounts.flatMap { a ->
                val multi = (counts[a.provider] ?: 0) > 1
                a.windows.map { win -> Triple(a, win, multi) }
            }.take(4).mapIndexed { idx, (a, win, multi) ->
                StackItem.Meter(
                    id = "ai:${idx}:${a.provider}:${win.id}",
                    source = WidgetSource.Ai(desk, a.provider, win.id, if (multi) a.email else null, fallbackTitle = win.title),
                    label = win.title,
                    glyph = a.provider,
                )
            }
            if (limits.isNotEmpty()) w = w.copy(visual = Visual.Stack(axis = StackAxis.COLUMN, items = limits))
        }
        return w.copy(
            w = w.w.coerceIn(w.visual.minW, layout.maxW(w.visual)),
            h = w.h.coerceIn(w.visual.minH, layout.maxH(w.visual)),
        )
    }

    fun addCatalogWidget(t: WidgetTemplate, src: String) {
        val w = makeWidget(t, src)
        val at = spot(w.w, w.h, w)
        if (t.pickHaEntity) st.awaitHa = PendingHaPick(t.haDomainFilter, t.autoPickVisual)
        op(EditOp.Add(w, st.page, at?.first, at?.second))
        st.cell = null
    }

    fun addPluginWidget(p: PluginDto, pw: PluginWidget, built: Widget) {
        val fresh = pluginWidget(p.url, pw, NEW_ID, st.page) ?: built
        val pw0 = (pw.w ?: fresh.w).coerceIn(fresh.visual.minW, layout.maxW(fresh.visual))
        val ph0 = (pw.h ?: fresh.h).coerceIn(fresh.visual.minH, layout.maxH(fresh.visual))
        val w = fresh.copy(w = pw0, h = ph0)
        val at = spot(pw0, ph0, w)
        op(EditOp.Add(w, st.page, at?.first, at?.second))
        st.cell = null
    }

    fun restoreParked(w: Widget) {
        val (x, y) = spot(w.w, w.h, w) ?: (0 to 0)
        op(EditOp.Place(w.copy(page = st.page, x = x.coerceIn(0, (layout.cols - w.w).coerceAtLeast(0)), y = y.coerceIn(0, (layout.rows - w.h).coerceAtLeast(0)))))
        st.cell = null
    }

    val previewEnv = remember(deckEnv) { PreviewEnv(deckEnv) }
    val stripScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val anchors = remember { mutableMapOf<String, LayoutCoordinates>() }
    val stripCoords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun xOf(key: String): Float? {
        val s = stripCoords[0]?.takeIf { it.isAttached } ?: return null
        val a = anchors[key]?.takeIf { it.isAttached } ?: return null
        return s.localPositionOf(a, Offset.Zero).x
    }
    var pendingJump by remember { mutableStateOf<String?>(null) }
    fun jump(key: String) {
        if (st.allRemoved) {
            st.allRemoved = false
            pendingJump = key
        } else {
            xOf(key)?.let { x -> scope.launch { stripScroll.animateScrollTo(x.toInt()) } }
        }
    }
    LaunchedEffect(st.allRemoved, pendingJump) {
        val target = pendingJump ?: return@LaunchedEffect
        if (!st.allRemoved) {
            pendingJump = null
            xOf(target)?.let { x -> stripScroll.animateScrollTo(x.toInt()) }
        }
    }

    val railKeys = (if (removed.isNotEmpty()) listOf(REMOVED_KEY) else emptyList()) + shown.map { it.key }
    val keysNow by rememberUpdatedState(railKeys)
    val threshold = with(LocalDensity.current) { 100.dp.toPx() }
    val current by remember {
        derivedStateOf {
            val left = stripScroll.value + threshold
            if (stripScroll.value >= stripScroll.maxValue && stripScroll.maxValue > 0) keysNow.lastOrNull()
            else keysNow.lastOrNull { (xOf(it) ?: Float.MAX_VALUE) <= left } ?: keysNow.firstOrNull()
        }
    }
    val railShown = remember { BringIntoViewRequester() }
    LaunchedEffect(current, st.allRemoved) { railShown.bringIntoView() }

    Surface(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp).height(300.dp),
        shape = RoundedCornerShape(28.dp),
        color = c.surfaceContainer,
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(Modifier.fillMaxSize()) {
                // Left rail: search field + source jump list.
                Column(Modifier.width(204.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ShelfSearch(query) { query = it.take(32) }
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (removed.isNotEmpty()) {
                            val active = st.allRemoved || current == REMOVED_KEY
                            ShelfNavItem(Res.drawable.ic_g_undo, "Recently removed", active, if (active) Modifier.bringIntoViewRequester(railShown) else Modifier) {
                                jump(REMOVED_KEY)
                            }
                        }
                        shown.forEach { s ->
                            val active = !st.allRemoved && current == s.key
                            ShelfNavItem(s.icon, s.title, active, if (active) Modifier.bringIntoViewRequester(railShown) else Modifier) {
                                jump(s.key)
                            }
                        }
                    }
                }
                Spacer(Modifier.width(16.dp))
                // Right strip: either See all removed, empty search state, or the horizontal card strip.
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    when {
                        st.allRemoved -> RemovedOverviewCard(
                            removed, deck, deckEnv, info, pageLook, st,
                            onBack = { st.allRemoved = false },
                            onAdd = ::restoreParked,
                        )
                        shown.isEmpty() && removed.isEmpty() ->
                            Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 48.dp)
                        else -> {
                            Row(
                                Modifier.fillMaxSize()
                                    .onPointerEvent(PointerEventType.Scroll) { e ->
                                        val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                                        val delta = if (abs(d.x) > abs(d.y)) d.x else d.y
                                        if (delta != 0f) {
                                            stripScroll.dispatchRawDelta(delta * 84f)
                                            e.changes.forEach { it.consume() }
                                        }
                                    }
                                    .horizontalScroll(stripScroll)
                                    .onPlaced { stripCoords[0] = it },
                                horizontalArrangement = Arrangement.spacedBy(GAP),
                                verticalAlignment = Alignment.Top,
                            ) {
                                if (removed.isNotEmpty()) {
                                    SourceColumn(null, null, Modifier.onPlaced { anchors[REMOVED_KEY] = it }) {
                                        RemovedCard(
                                            removed, deck, deckEnv, info, pageLook, st,
                                            onMore = { st.allRemoved = true },
                                            onAdd = ::restoreParked,
                                        )
                                    }
                                }
                                shown.forEach { s ->
                                    key(s.key) {
                                        when (s) {
                                            is CatalogSource -> SourceColumn(
                                                if (s.showHeader) s.icon else null,
                                                if (s.showHeader) s.title else null,
                                                Modifier.onPlaced { anchors[s.key] = it },
                                            ) {
                                                // This desktop's widgets that won't work yet: set that up first.
                                                if (s.src == hub.config.pcId) hub.setupNeeds.forEach { n ->
                                                    ActionCard(n.title, "Not set up on this desktop", Res.drawable.ic_g_warning, "Set up") { hub.openSetup(n.id) }
                                                }
                                                s.groups.forEach { g ->
                                                    val block = remember(g.templates) {
                                                        val sizes = g.templates.map { it.previewW to it.previewH }
                                                        Packing.narrowest(sizes, 2, sizes.sumOf { it.first }.coerceAtLeast(1))!!
                                                    }
                                                    val desk = if (s.src.isEmpty() || haSourceId(s.src) != null) null else s.src
                                                    GroupCard(
                                                        g.name, g.description, block, g.templates, desk,
                                                        previewEnv, info, pageLook,
                                                        drag = { t ->
                                                            Modifier.dragToDeck(
                                                                st,
                                                                haPick = if (t.pickHaEntity) PendingHaPick(t.haDomainFilter, t.autoPickVisual) else null,
                                                            ) { makeWidget(t, s.src) to CarryOrigin.NEW }
                                                        },
                                                        onAdd = { t -> addCatalogWidget(t, s.src) },
                                                    )
                                                }
                                            }
                                            is SetupSource -> SourceColumn(s.icon, s.title, Modifier.onPlaced { anchors[s.key] = it }) {
                                                ActionCard(s.title, s.description, s.icon, s.actionLabel) { nav.open(s.target) }
                                            }
                                            is PluginsSource -> SourceColumn(s.icon, s.title, Modifier.onPlaced { anchors[s.key] = it }) {
                                                s.plugins.forEach { (p, items) ->
                                                    val sizes = remember(items) {
                                                        items.map { (pw, built) ->
                                                            val w = (pw.w ?: built.w).coerceIn(1, 2)
                                                            val h = (pw.h ?: built.h).coerceIn(1, 2)
                                                            w to h
                                                        }
                                                    }
                                                    val block = remember(sizes) {
                                                        Packing.narrowest(sizes, 2, sizes.sumOf { it.first }.coerceAtLeast(1))!!
                                                    }
                                                    PluginGroupCard(
                                                        p, p.where { id -> desktops.find { it.id == id }?.name }, items, sizes, block,
                                                        previewEnv, info, pageLook, layout, st,
                                                        onAdd = { pw, built -> addPluginWidget(p, pw, built) },
                                                    )
                                                }
                                                if (s.showAddCard) {
                                                    ActionCard("Add plugin", "Install one, or add a server you run", Res.drawable.ic_g_extension, "Add") {
                                                        nav.addPlugin()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (stripScroll.value > 0) {
                                Box(
                                    Modifier.align(Alignment.CenterStart).width(44.dp).fillMaxHeight()
                                        .background(Brush.horizontalGradient(listOf(c.surfaceContainer, Color.Transparent))),
                                )
                            }
                            if (stripScroll.value < stripScroll.maxValue) {
                                Box(
                                    Modifier.align(Alignment.CenterEnd).width(72.dp).fillMaxHeight()
                                        .background(Brush.horizontalGradient(listOf(Color.Transparent, c.surfaceContainer))),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfSearch(value: String, onChange: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(36.dp).clip(CircleShape)
            .background(c.surfaceContainerHigh)
            .border(1.dp, if (value.isNotEmpty()) c.primary else c.outlineVariant, CircleShape)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Res.drawable.ic_search, tint = c.onSurfaceVariant, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("Search", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (value.isNotEmpty()) {
            Box(
                Modifier.size(30.dp).clip(CircleShape).clickable { onChange("") },
                contentAlignment = Alignment.Center,
            ) { Ico(Res.drawable.ic_close, tint = c.onSurfaceVariant, size = 16.dp) }
        }
    }
}

@Composable
private fun ShelfNavItem(icon: DrawableResource, label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.secondaryContainer else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "shelfNav")
    val fg = if (selected) c.onSecondaryContainer else c.onSurfaceVariant
    Row(
        modifier.fillMaxWidth().height(30.dp).clip(CircleShape).background(bg).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = fg, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A source's header row (always the same height so every card sits on one baseline) and its cards. */
@Composable
private fun SourceColumn(icon: DrawableResource?, title: String?, modifier: Modifier = Modifier, cards: @Composable () -> Unit) {
    Column(modifier) {
        Row(Modifier.height(SOURCE_H).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null && title != null) {
                Ico(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(GAP)) { cards() }
    }
}

@Composable
private fun CardHeader(title: String, description: String) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Spacer(Modifier.height(10.dp))
}

@Composable
private fun GroupCard(
    title: String,
    description: String,
    block: PackedBlock,
    templates: List<WidgetTemplate>,
    desk: String?,
    env: WidgetEnv,
    info: DeckInfo,
    pageLook: Look,
    drag: @Composable (WidgetTemplate) -> Modifier,
    onAdd: (WidgetTemplate) -> Unit,
) {
    val cols = maxOf(block.cols, MIN_CARD_COLS)
    DeckTheme(pageLook, info.systemSeed, info.roundedText) {
        Column(
            Modifier.width(cardWidth(cols)).height(CARD_H)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(CARD_PAD),
        ) {
            CardHeader(title, description)
            Box(Modifier.size(span(block.cols), span(2))) {
                templates.forEachIndexed { i, t ->
                    key(t.id) {
                        val preview = remember(t.id, desk) { t.asPreviewWidget(desk) }
                        ShelfPreviewTile(
                            env, preview, PREVIEW_SCALE,
                            Modifier.offset((CELL + GAP) * block.x[i], (CELL + GAP) * block.y[i]).size(span(t.previewW), span(t.previewH)),
                            drag(t),
                        ) { onAdd(t) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginGroupCard(
    p: PluginDto,
    where: String,
    items: List<Pair<PluginWidget, Widget>>,
    sizes: List<Pair<Int, Int>>,
    block: PackedBlock,
    env: WidgetEnv,
    info: DeckInfo,
    pageLook: Look,
    layout: DeckLayout,
    st: EditorState,
    onAdd: (PluginWidget, Widget) -> Unit,
) {
    val cols = maxOf(block.cols, MIN_CARD_COLS)
    DeckTheme(pageLook, info.systemSeed, info.roundedText) {
        Column(
            Modifier.width(cardWidth(cols)).height(CARD_H)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(CARD_PAD),
        ) {
            CardHeader(pluginName(p), where)
            Box(Modifier.size(span(block.cols), span(2))) {
                items.forEachIndexed { i, (pw, built) ->
                    key(pw.id) {
                        val (w, h) = sizes[i]
                        val preview = remember(p.url, pw, w, h) {
                            built.copy(
                                w = w,
                                h = h,
                                look = built.look.copy(label = pw.title, showLabel = true, color = "primary"),
                            )
                        }
                        val pw0 = (pw.w ?: built.w).coerceIn(built.visual.minW, layout.maxW(built.visual))
                        val ph0 = (pw.h ?: built.h).coerceIn(built.visual.minH, layout.maxH(built.visual))
                        ShelfPreviewTile(
                            env, preview, PREVIEW_SCALE,
                            Modifier.offset((CELL + GAP) * block.x[i], (CELL + GAP) * block.y[i]).size(span(w), span(h)),
                            Modifier.dragToDeck(st) {
                                (pluginWidget(p.url, pw, NEW_ID, st.page) ?: built).copy(w = pw0, h = ph0) to CarryOrigin.NEW
                            },
                        ) { onAdd(pw, built) }
                    }
                }
            }
        }
    }
}

/** A dashed link card when an integration needs setup (Home Assistant not connected, Add plugin). */
@Composable
private fun ActionCard(title: String, description: String, icon: DrawableResource, button: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.width(248.dp).height(CARD_H)
            .clip(RoundedCornerShape(24.dp))
            .background(c.background)
            .padding(CARD_PAD),
    ) {
        CardHeader(title, description)
        Box(
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(18.dp))
                .clickable(onClick = onClick)
                .drawBehind {
                    drawRoundRect(
                        c.outlineVariant,
                        cornerRadius = CornerRadius(18.dp.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(icon, tint = c.onSurfaceVariant, size = 28.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(button, style = MaterialTheme.typography.labelLarge, color = c.primary)
                    Ico(Res.drawable.ic_g_arrow_forward, tint = c.primary, size = 16.dp)
                }
            }
        }
    }
}

@Composable
private fun ShelfPreviewTile(env: WidgetEnv, w: Widget, scale: Float, modifier: Modifier, drag: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.93f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "press")
    Box(modifier.graphicsLayer { scaleX = s; scaleY = s }) {
        WidgetPreview(env, w, scale, Modifier.fillMaxSize())
        Box(Modifier.matchParentSize().then(drag).clickable(interaction, null, onClick = onClick))
    }
}

/** One row of recently removed widgets, ending in a See all button when more than [MAX_REMOVED_INLINE]. */
@Composable
private fun RemovedCard(
    removed: List<Widget>,
    deck: DeckConn,
    env: WidgetEnv,
    info: DeckInfo,
    pageLook: Look,
    st: EditorState,
    onMore: () -> Unit,
    onAdd: (Widget) -> Unit,
) {
    val all = removed.size <= MAX_REMOVED_INLINE
    val shown = if (all) removed else removed.take(MAX_REMOVED_INLINE - 1)
    DeckTheme(pageLook, info.systemSeed, info.roundedText) {
        Column(
            Modifier.widthIn(min = cardWidth(MIN_CARD_COLS)).height(CARD_H)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(CARD_PAD),
        ) {
            CardHeader("Recently removed", "Kept for 24 hours")
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    shown.forEach { w -> key(w.id) { RemovedTile(deck, env, w, st) { onAdd(w) } } }
                    if (!all) MoreTile(removed.size - shown.size, onMore)
                }
            }
        }
    }
}

/** Every recently removed widget, two rows deep, scrolling sideways inside the shelf. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RemovedOverviewCard(
    removed: List<Widget>,
    deck: DeckConn,
    env: WidgetEnv,
    info: DeckInfo,
    pageLook: Look,
    st: EditorState,
    onBack: () -> Unit,
    onAdd: (Widget) -> Unit,
) {
    val scroll = rememberScrollState()
    DeckTheme(pageLook, info.systemSeed, info.roundedText) {
        Column(
            Modifier.fillMaxSize()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.background)
                .padding(CARD_PAD),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconAction(Res.drawable.ic_arrow_back, "Back", onClick = onBack)
                Spacer(Modifier.width(4.dp))
                Column {
                    Text("Recently removed", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text("${removed.size} widgets, kept for 24 hours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.weight(1f).fillMaxWidth()
                    .onPointerEvent(PointerEventType.Scroll) { e ->
                        val d = e.changes.firstOrNull()?.scrollDelta ?: return@onPointerEvent
                        val delta = if (abs(d.x) > abs(d.y)) d.x else d.y
                        if (delta != 0f) {
                            scroll.dispatchRawDelta(delta * 84f)
                            e.changes.forEach { it.consume() }
                        }
                    }
                    .horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(GAP),
            ) {
                removed.chunked(2).forEach { col ->
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        col.forEach { w -> key(w.id) { RemovedTile(deck, env, w, st) { onAdd(w) } } }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemovedTile(deck: DeckConn, env: WidgetEnv, w: Widget, st: EditorState, onClick: () -> Unit) {
    val cell = CELL / PREVIEW_SCALE
    val gap = GAP / PREVIEW_SCALE
    val fullW = cell * w.w + gap * (w.w - 1)
    val fullH = cell * w.h + gap * (w.h - 1)
    val scale = minOf(REMOVED_W / fullW, REMOVED_H / fullH)
    val name = removedName(deck, w)
    Column(Modifier.width(REMOVED_W), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(REMOVED_W, REMOVED_H), contentAlignment = Alignment.Center) {
            ShelfPreviewTile(env, w, scale, Modifier.size(fullW * scale, fullH * scale), Modifier.dragToDeck(st) { w to CarryOrigin.PARKED }, onClick)
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(sourceIcon(w), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 14.dp)
            Spacer(Modifier.width(4.dp))
            Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A removed widget's name: its label, else its app's name or its visual's default title. */
private fun removedName(deck: DeckConn, w: Widget): String =
    w.look.label.ifBlank {
        val src = w.visual.primarySource
        if (src is WidgetSource.App) deck.live?.apps?.get(src.component)?.label ?: w.visual.defaultTitle()
        else w.visual.defaultTitle()
    }

private fun sourceIcon(w: Widget): DrawableResource = when (val src = w.visual.primarySource) {
    null -> Res.drawable.ic_dashboard
    is WidgetSource.Ha -> Res.drawable.ic_home
    is WidgetSource.Web -> Res.drawable.ic_g_link
    else -> if (src.isRemote) Res.drawable.ic_g_computer else Res.drawable.ic_sports_esports
}

@Composable
private fun MoreTile(count: Int, onClick: () -> Unit) {
    Column(Modifier.width(REMOVED_W).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(REMOVED_H).clip(RoundedCornerShape(18.dp))
                .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("+$count", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface) }
        Spacer(Modifier.height(6.dp))
        Text("See all", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
    }
}

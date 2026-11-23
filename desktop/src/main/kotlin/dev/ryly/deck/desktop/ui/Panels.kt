package dev.ryly.deck.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.AUTO_COLOR
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.web.pluginOpts
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.web.viewType
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.ui.common.obsName
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.data.newWidget
import dev.ryly.deck.data.src
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.LookDto
import dev.ryly.deck.protocol.toDto
import dev.ryly.deck.protocol.toLook
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.GLYPHS
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.aiProviderIcon
import dev.ryly.deck.ui.common.badgeGlyph
import dev.ryly.deck.ui.common.defaultBadgeGlyph
import dev.ryly.deck.ui.common.defaultGlyph
import dev.ryly.deck.ui.common.glyphName
import dev.ryly.deck.ui.common.hex
import dev.ryly.deck.ui.common.iconOr
import dev.ryly.deck.ui.common.iconRes
import dev.ryly.deck.ui.common.widgetColors
import dev.ryly.deck.ui.common.widgetShape
import kotlin.math.roundToInt
import java.awt.event.KeyEvent
import java.util.UUID

private val TILE_SHAPES = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
    MaterialShapes.Cookie6Sided, MaterialShapes.Pill, MaterialShapes.Sunny,
)

@Composable
private fun PanelColumn(title: String, onClose: (() -> Unit)? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (onClose != null) IconAction(Res.drawable.ic_close, "Close", onClick = onClose)
        }
        content()
    }
}

// --- Add widget ----------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddWidgetPanel(hub: Hub, deck: DeckConn, layout: DeckLayout, st: EditorState, op: (EditOp) -> Unit) {
    val c = MaterialTheme.colorScheme
    fun spot(w: Int, h: Int, probe: Widget) = st.cell ?: layout.firstFree(st.page, w, h, probe)
    // Search matches what the deck's own Add widget search does: the shown name or the type.
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    fun shown(t: WidgetType, name: String) = q.isEmpty() || name.contains(q, ignoreCase = true) || t.title.contains(q, ignoreCase = true)
    fun parkedName(w: Widget) = w.label.ifBlank { if (w.type == WidgetType.APP) deck.live?.apps?.get(w.opt("app"))?.label ?: w.type.title else w.type.title }
    PanelColumn("Add widget", onClose = { st.side = Side.PAGE }) {
        OutlinedTextField(
            query, { query = it.take(32) }, Modifier.fillMaxWidth(),
            placeholder = { Text("Search") },
            leadingIcon = { Ico(Res.drawable.ic_search) },
            trailingIcon = if (query.isNotEmpty()) { { IconAction(Res.drawable.ic_close, "Clear") { query = "" } } } else null,
            singleLine = true, shape = CircleShape,
        )
        val parked = layout.pruned().parked.filter { shown(it.type, parkedName(it)) }
        val groups = listOf(deck.name to WidgetType.entries.filter { !it.remote && !it.web }, "Web" to WEB_TYPES, hub.config.name to WidgetType.entries.filter { it.remote && !it.obs && !it.ai }, "OBS" to WidgetType.entries.filter { it.obs })
            .map { (title, types) -> title to types.filter { shown(it, it.title) } }
            .filter { it.second.isNotEmpty() }
        // Home Assistant is a source of its own, like a desktop: its widget types, or Connect.
        val haTypes = WidgetType.entries.filter { it.ha && shown(it, it.title) }
        val haShown = haTypes.isNotEmpty() || q.isEmpty() || "home assistant".contains(q, ignoreCase = true)
        var haSetup by remember { mutableStateOf(false) }
        if (parked.isEmpty() && groups.isEmpty() && !haShown) {
            Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                Ico(Res.drawable.ic_search, Modifier.alpha(0.3f), size = 56.dp)
            }
        }
        if (parked.isNotEmpty()) {
            Column {
                SectionHeader("Recently removed")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    parked.forEach { w ->
                        ShapeTile(
                            w.iconOr(defaultGlyph(w)), parkedName(w), widgetShape(2, preview = true), c.tertiaryContainer, c.onTertiaryContainer,
                            Modifier.dragToDeck(st) { w to Source.PARKED },
                        ) {
                            val (x, y) = spot(w.w, w.h, w) ?: (0 to 0)
                            op(EditOp.Place(w.copy(page = st.page, x = x.coerceAtMost(layout.cols - w.w), y = y.coerceAtMost(layout.rows - w.h)).toDto()))
                            st.cell = null
                        }
                    }
                }
            }
        }
        for ((title, types) in groups) {
            Column {
                SectionHeader(title)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    types.forEachIndexed { i, t ->
                        val opts = if (t.remote) mapOf("src" to hub.config.pcId) else emptyMap()
                        ShapeTile(
                            t.iconRes, t.title, TILE_SHAPES[i % TILE_SHAPES.size].toShape(), c.secondaryContainer, c.onSecondaryContainer,
                            // Dragged, it's shown at the size the deck will give it.
                            Modifier.dragToDeck(st) {
                                newWidget(t, NEW_ID, st.page).let { n -> n.copy(w = n.w.coerceAtMost(layout.maxW(t)), h = n.h.coerceAtMost(layout.maxH(t)), opts = n.opts + opts) } to Source.NEW
                            },
                        ) {
                            val probe = Widget(0, t, st.page, 0, 0, t.defW, t.defH)
                            val at = spot(t.defW, t.defH, probe)
                            op(EditOp.Add(t.name, st.page, at?.first, at?.second, opts))
                            st.cell = null
                        }
                    }
                }
            }
        }
        // AI usage: one tile per limit the hub reports (or the plain widget until it has read some).
        val ai by hub.ai.state.collectAsState()
        val aiType = WidgetType.AI_USAGE
        val aiItems = ai.accounts.flatMap { a ->
            val multi = ai.accounts.count { it.provider == a.provider } > 1
            a.windows.map { win ->
                Triple(
                    aiProviderIcon(a.provider),
                    win.title,
                    mapOf("src" to hub.config.pcId, "ai" to a.provider, "win" to win.id, "title" to win.title) +
                        (if (multi) mapOf("acct" to a.email.orEmpty()) else emptyMap()),
                )
            }
        }.ifEmpty { listOf(Triple(aiType.iconRes, aiType.title, mapOf("src" to hub.config.pcId))) }
            .filter { (_, title, _) -> shown(aiType, title) }
        if (aiItems.isNotEmpty()) Column {
            SectionHeader("AI usage")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                aiItems.forEachIndexed { i, (icon, title, opts) ->
                    ShapeTile(
                        icon, title, TILE_SHAPES[i % TILE_SHAPES.size].toShape(), c.secondaryContainer, c.onSecondaryContainer,
                        Modifier.dragToDeck(st) {
                            newWidget(aiType, NEW_ID, st.page).let { n -> n.copy(w = n.w.coerceAtMost(layout.maxW(aiType)), h = n.h.coerceAtMost(layout.maxH(aiType)), opts = n.opts + opts) } to Source.NEW
                        },
                    ) {
                        val probe = Widget(0, aiType, st.page, 0, 0, aiType.defW, aiType.defH)
                        val at = spot(aiType.defW, aiType.defH, probe)
                        op(EditOp.Add(aiType.name, st.page, at?.first, at?.second, opts))
                        st.cell = null
                    }
                }
            }
        }
        // Each plugin's widgets: ordinary web widgets with the plugin's endpoints in their opts.
        for (p in deck.plugins) {
            val m = p.manifest ?: continue
            val items = m.widgets.mapNotNull { pw -> viewType(pw.view)?.let { pw to it } }.filter { (pw, t) -> shown(t, pw.title) }
            if (items.isEmpty()) continue
            Column {
                SectionHeader(m.name.ifBlank { p.url.substringAfter("://").substringBefore('/') })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEachIndexed { i, (pw, t) ->
                        val opts = pluginOpts(p.url, pw)
                        val pw0 = (pw.w ?: t.defW).coerceIn(t.minW, layout.maxW(t))
                        val ph0 = (pw.h ?: t.defH).coerceIn(t.minH, layout.maxH(t))
                        ShapeTile(
                            pw.icon?.let { GLYPHS[it] } ?: t.iconRes, pw.title, TILE_SHAPES[i % TILE_SHAPES.size].toShape(), c.tertiaryContainer, c.onTertiaryContainer,
                            Modifier.dragToDeck(st) { newWidget(t, NEW_ID, st.page).let { n -> n.copy(w = pw0, h = ph0, opts = n.opts + opts) } to Source.NEW },
                        ) {
                            val probe = Widget(0, t, st.page, 0, 0, pw0, ph0)
                            val at = spot(pw0, ph0, probe)
                            op(EditOp.Add(t.name, st.page, at?.first, at?.second, opts, w = pw0, h = ph0))
                            st.cell = null
                        }
                    }
                }
            }
        }
        if (haShown) {
            val haInstances = deck.ha.allInstances
            if (haInstances.isEmpty()) {
                Column {
                    SectionHeader("Home Assistant")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        ShapeTile(Res.drawable.ic_home, "Connect", TILE_SHAPES[0].toShape(), c.tertiaryContainer, c.onTertiaryContainer, Modifier) { haSetup = true }
                    }
                }
            } else {
                haInstances.forEachIndexed { idx, inst ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SectionHeader(if (haInstances.size == 1) "Home Assistant" else inst.displayName)
                            Spacer(Modifier.weight(1f))
                            if (idx == 0) IconAction(Res.drawable.ic_settings, "Home Assistant") { haSetup = true }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val opts = mapOf("ha" to inst.id)
                            haTypes.forEachIndexed { i, t ->
                                ShapeTile(
                                    t.iconRes, t.title, TILE_SHAPES[i % TILE_SHAPES.size].toShape(), c.tertiaryContainer, c.onTertiaryContainer,
                                    Modifier.dragToDeck(st) {
                                        newWidget(t, NEW_ID, st.page).let { n ->
                                            n.copy(w = n.w.coerceAtMost(layout.maxW(t)), h = n.h.coerceAtMost(layout.maxH(t)), opts = n.opts + opts)
                                        } to Source.NEW
                                    },
                                ) {
                                    val probe = Widget(0, t, st.page, 0, 0, t.defW, t.defH)
                                    val at = spot(t.defW, t.defH, probe)
                                    st.awaitHa = true
                                    op(EditOp.Add(t.name, st.page, at?.first, at?.second, opts))
                                    st.cell = null
                                }
                            }
                        }
                    }
                }
            }
        }
        if (q.isEmpty()) PluginsSection(hub, deck)
        if (haSetup) HaSetupDialog(hub, deck) { haSetup = false }
    }
}

// --- Page settings -------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PagePanel(info: DeckInfo, layout: DeckLayout, home: LookDto, st: EditorState, op: (EditOp) -> Unit) {
    val page = st.page.coerceIn(0, (layout.pages - 1).coerceAtLeast(0))
    val own = layout.pageInfo.getOrNull(page)?.look
    val homeLook = home.toLook()
    PanelColumn("Page ${page + 1}") {
        if (layout.pages > 0) {
            Field("Colors") {
                Choice(listOf(false to "Inherit Home", true to "Own"), own != null) { op(EditOp.PageLook(page, if (it) (own ?: homeLook).toDto() else null)) }
            }
        }
        if (own != null) {
            fun set(l: Look) = op(EditOp.PageLook(page, l.toDto()))
            Field("Color") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (listOf(SEED_SYSTEM, SEED_WHITE) + COLOR_PRESETS).forEach { seed ->
                        val color = androidx.compose.ui.graphics.Color(if (seed == SEED_SYSTEM) info.systemSeed else seed)
                        Swatch(color, own.seed == seed, size = 36.dp) { set(own.copy(seed = seed)) }
                    }
                }
            }
            if (own.seed != SEED_WHITE) {
                Field("Style") { Choice(PALETTE_STYLES.map { it to it.replace("TonalSpot", "Tonal") }, own.style) { set(own.copy(style = it)) } }
            }
            Field("Theme") { Choice(listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.AUTO to "Auto"), own.theme) { set(own.copy(theme = it)) } }
            SwitchLine("Pure black", own.pureBlack, enabled = own.theme != ThemeMode.LIGHT) { set(own.copy(pureBlack = it)) }
        }
        Field("Grid") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Stepper("Columns", layout.cols, 3, 8) { op(EditOp.Grid(it, layout.rows)) }
                Stepper("Rows", layout.rows, 2, 5) { op(EditOp.Grid(layout.cols, it)) }
            }
        }
    }
}

// --- Widget inspector ----------------------------------------------------------------------------

/** The deck's widget sidebar, for the desktop. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Inspector(hub: Hub, deck: DeckConn, w: Widget, st: EditorState, op: (EditOp) -> Unit) {
    val t = w.type
    val c = MaterialTheme.colorScheme
    fun set(n: Widget) = op(EditOp.Update(n.toDto()))
    var picking by remember(w.id) { mutableStateOf(false) }
    var pickingBadge by remember(w.id) { mutableStateOf(false) }

    PanelColumn(t.title, onClose = { st.selected = null; st.side = Side.PAGE }) {
        if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT) {
            LocalText("Text", w.id, w.label, 40, placeholder = if (t.web) "From the endpoint" else null) { set(w.copy(label = it)) }
        }
        // What it acts on: this desktop, an endpoint, Home Assistant.
        when (t) {
            WidgetType.PC_COMMAND -> CommandField(hub, w, ::set)
            WidgetType.PC_KEYS -> KeysFields(w, ::set)
            WidgetType.PICTURE -> PictureFields(hub, deck, w, ::set)
            else -> if (t.obs) ObsFields(hub, w, ::set) else if (t.ai) AiFields(hub, w, ::set) else if (t.ha) HaFields(hub, deck, w, st, ::set) else if (t.web) WebFields(hub, deck, w, ::set)
        }
        if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT || t == WidgetType.HA_VALUE) {
            Field("Size") { Choice(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), w.opt("size") ?: "m") { set(w.withOpt("size", if (it == "m") null else it)) } }
            Field("Align") { Choice(listOf(false to "Start", true to "Center"), w.opt("align") == "center") { set(w.withOpt("align", if (it) "center" else null)) } }
        }
        if (t.hasIcon) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (t != WidgetType.ICON) SwitchLine("Icon", w.showIcon) { set(w.withShowIcon(it)) }
                if (w.showIcon || t == WidgetType.ICON) {
                    val glyph = w.opt("glyph")?.takeIf { it in GLYPHS }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { picking = true }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(w.iconOr(defaultGlyph(w)), tint = c.onSurface)
                        Spacer(Modifier.width(12.dp))
                        Text(glyph?.let { glyphName(it) } ?: "Default", modifier = Modifier.weight(1f))
                        if (glyph != null) IconAction(Res.drawable.ic_close, "Reset") { set(w.withOpt("glyph", null)) }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SwitchLine("Badge", w.showBadge) { set(w.withShowBadge(it)) }
                if (w.showBadge) {
                    val badge = w.opt("badgeGlyph")?.takeIf { it in GLYPHS }
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { pickingBadge = true }.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Ico(w.badgeGlyph ?: defaultBadgeGlyph(w), tint = c.onSurface)
                        Spacer(Modifier.width(12.dp))
                        Text(badge?.let { glyphName(it) } ?: "Default", modifier = Modifier.weight(1f))
                        if (badge != null) IconAction(Res.drawable.ic_close, "Reset") { set(w.withOpt("badgeGlyph", null)) }
                    }
                }
            }
        }
        if (t.isSlider) {
            SwitchLine("Always show value", w.alwaysShowValue) { set(w.withOpt("value", if (it) "1" else null)) }
            if (t.hasAbsoluteFormat) Field("Value") { Choice(listOf(false to "Percent", true to "Absolute"), w.absoluteValue) { set(w.withOpt("fmt", if (it) "abs" else null)) } }
        }
        if (t.hasLabel) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SwitchLine("Label", w.showLabel) { set(w.copy(showLabel = it)) }
                if (w.showLabel) {
                    val fallback = when {
                        t == WidgetType.PC_COMMAND -> hub.config.commands.find { it.id == w.opt("cmd") }?.name
                        t.ai -> hub.ai.state.value.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
                            ?: w.opt("title")
                            ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))
                        else -> null
                    }
                    LocalText(null, w.id, w.label, 24, placeholder = fallback ?: obsName(w) ?: if (t.ha) "From Home Assistant" else if (t.web) "From the endpoint" else t.title) { set(w.copy(label = it)) }
                }
            }
        }
        if (t.ai) Field("Shows") {
            Choice(listOf(true to "Left", false to "Used"), w.opt("show") != "used") { set(w.withOpt("show", if (it) null else "used")) }
        }
        if (t.hasGraph) Field("Look") {
            Choice(listOf(false to "Bar", true to "Graph"), w.opt("look") == "graph") { set(w.withOpt("look", if (it) "graph" else null)) }
        }
        if (t.ai) {
            SwitchLine("Pace", w.opt("pace") == "1") { set(w.withOpt("pace", if (it) "1" else null)) }
        }
        if (t.hasColor) Field("Color") {
            Column {
                // Web widgets can leave their colors to the endpoint.
                if (t.web) {
                    Choice(listOf(true to if (t.ha) "Auto" else "Endpoint", false to "Own"), w.color == AUTO_COLOR) { set(w.copy(color = if (it) AUTO_COLOR else "primary")) }
                    Spacer(Modifier.height(14.dp))
                }
                if (t.toned && t.web) {
                    Choice(listOf(null to if (t.ha) "Auto" else "Endpoint", "bright" to "Bright", "dim" to "Dim", "flat" to "Flat"), w.opt("tone")) { set(w.withOpt("tone", it)) }
                    Spacer(Modifier.height(14.dp))
                } else if (t.toned) {
                    Choice(listOf(Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.tone) { set(w.withTone(it)) }
                    Spacer(Modifier.height(14.dp))
                }
                if (w.color != AUTO_COLOR || !t.web) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    (ROLE_COLORS + COLOR_PRESETS.map { hex(it) }).forEach { key ->
                        val ac = widgetColors(key)
                        val dim = t.toned && w.tone == Tone.DIM
                        Swatch(if (dim) ac.container else ac.fill, key == w.color, if (dim) ac.onContainer else ac.onFill, dot = dim) { set(w.copy(color = key)) }
                    }
                }
            }
        }
        if (t.hasShape) {
            val toggle = t.kind == Kind.TOGGLE
            Field(if (toggle) "Shape when off" else "Shape") { ShapePicker(SHAPE_COUNT, w.shape, widgetColors(w.color).container) { set(w.copy(shape = it)) } }
            if (toggle) Field("Shape when on") {
                ShapePicker(SHAPE_COUNT, w.shapeOn, widgetColors(w.color).fill) { set(w.withOpt("shapeOn", if (it == w.shape) null else "$it")) }
            }
        }
        when (t) {
            WidgetType.POWER -> Field("Action") { Choice(listOf("off" to "Power off", "restart" to "Restart", "sleep" to "Sleep"), w.opt("action") ?: "off") { set(w.withOpt("action", it)) } }
            WidgetType.CLOCK -> {
                SwitchLine("Date", w.opt("date") != "0") { set(w.withOpt("date", if (it) null else "0")) }
                SwitchLine("AM/PM", w.opt("ampm") != "0") { set(w.withOpt("ampm", if (it) null else "0")) }
            }
            WidgetType.BATTERY -> {
                Field("Fill direction") { Choice(listOf("up" to "Up", "down" to "Down", "right" to "Right", "left" to "Left"), w.opt("dir") ?: "up") { set(w.withOpt("dir", if (it == "up") null else it)) } }
                Field("Fill edge") { Choice(listOf(false to "Flat", true to "Wave"), w.opt("wave") == "1") { set(w.withOpt("wave", if (it) "1" else null)) } }
            }
            WidgetType.APP -> Field("App") { Text(w.opt("app")?.substringBefore('/') ?: "Pick on the deck", color = c.onSurfaceVariant) }
            else -> {}
        }
        FilledTonalButton(
            { op(EditOp.Remove(w.id)); st.selected = null; st.side = Side.PAGE },
            shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer),
        ) { Ico(Res.drawable.ic_delete, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Remove") }
    }
    if (picking) GlyphPicker(onDismiss = { picking = false }) { set(w.withOpt("glyph", it)); picking = false }
    if (pickingBadge) GlyphPicker(onDismiss = { pickingBadge = false }) { set(w.withOpt("badgeGlyph", it)); pickingBadge = false }
}

/** A text field that keeps its own value while typing (the deck's echo would otherwise move the cursor). */
@Composable
internal fun LocalText(title: String?, key: Long, initial: String, max: Int, placeholder: String? = null, singleLine: Boolean = true, onChange: (String) -> Unit) {
    var text by remember(key) { mutableStateOf(initial) }
    val field = @Composable {
        OutlinedTextField(
            text, { text = it.take(max); onChange(text) }, Modifier.fillMaxWidth(), singleLine = singleLine,
            placeholder = placeholder?.let { { Text(it) } }, shape = RoundedCornerShape(20.dp),
        )
    }
    if (title != null) Field(title) { field() } else field()
}

/** What an OBS widget acts on, picked from this desktop's OBS. */
@Composable
private fun ObsFields(hub: Hub, w: Widget, set: (Widget) -> Unit) {
    val obs by hub.obs.state.collectAsState()
    val problem by hub.obs.problem.collectAsState()
    val scene = w.opt("scene")
    when (w.type) {
        WidgetType.OBS_SCENE -> Field("Scene") {
            PickMenu(Res.drawable.ic_g_slideshow, scene, obs.scenes.map { it.name }) { set(w.withOpt("scene", it)) }
        }
        WidgetType.OBS_SOURCE -> {
            Field("Scene") {
                PickMenu(Res.drawable.ic_g_slideshow, scene, obs.scenes.map { it.name }) { n ->
                    val keep = obs.source(n, w.opt("source")) != null
                    set(w.withOpt("scene", n).withOpt("source", if (keep) w.opt("source") else null))
                }
            }
            if (scene != null) Field("Source") {
                PickMenu(Res.drawable.ic_g_layers, w.opt("source"), obs.scenes.find { it.name == scene }?.sources?.map { it.name }.orEmpty()) {
                    set(w.withOpt("source", it))
                }
            }
        }
        WidgetType.OBS_VOLUME -> {
            Field("Input") {
                PickMenu(Res.drawable.ic_g_graphic_eq, w.opt("input"), obs.inputs.map { it.name }) { set(w.withOpt("input", it)) }
            }
            SwitchLine("Levels", w.opt("meter") == "1") { set(w.withOpt("meter", if (it) "1" else null)) }
        }
        WidgetType.OBS_TIMER -> Field("Shows") {
            Choice(dev.ryly.deck.protocol.ObsTimer.entries.map { it to it.title }, dev.ryly.deck.protocol.ObsTimer.of(w.opt("of"))) { set(w.withOpt("of", it.key)) }
        }
        else -> {}
    }
    if (!obs.connected) Text(if (!hub.config.obs.enabled) "OBS is off in Settings" else problem ?: "Connecting to OBS", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Which limit an AI usage widget shows, picked from this desktop's hub in a popup. */
@Composable
private fun AiFields(hub: Hub, w: Widget, set: (Widget) -> Unit) {
    val ai by hub.ai.state.collectAsState()
    val c = MaterialTheme.colorScheme
    var picking by remember(w.id) { mutableStateOf(false) }
    val current = ai.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
        ?: w.opt("title")
        ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))
    Field("Limit") {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                .clickable { picking = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(aiProviderIcon(w.opt("ai")), tint = c.onSurface)
            Spacer(Modifier.width(12.dp))
            Text(current ?: "Choose", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant)
        }
    }
    val problem = when {
        !hub.config.ai.enabled -> "AI usage is off in Settings"
        else -> ai.error ?: ai.accounts.firstNotNullOfOrNull { a -> a.error?.let { "${dev.ryly.deck.protocol.aiProviderName(a.provider)}: $it" } }
    }
    if (problem != null) Text(problem, color = c.onSurfaceVariant)
    if (picking) AiLimitPickerDialog(ai, w, problem, onDismiss = { picking = false }) { provider, winId, acct, title ->
        set(w.withOpt("ai", provider).withOpt("win", winId).withOpt("acct", acct).withOpt("title", title))
        picking = false
    }
}

@Composable
private fun AiLimitPickerDialog(
    ai: dev.ryly.deck.protocol.AiState,
    w: Widget,
    problem: String?,
    onDismiss: () -> Unit,
    onPick: (provider: String, winId: String, acct: String?, title: String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val q = query.trim()
    val providers = ai.accounts.groupingBy { it.provider }.eachCount()
    val all = ai.accounts.flatMap { a ->
        val multi = (providers[a.provider] ?: 0) > 1
        a.windows.map { win -> Triple(a, win, multi) }
    }
    val results = all.filter { (a, win, _) ->
        val hay = "${win.title} ${dev.ryly.deck.protocol.aiProviderName(a.provider)} ${a.email.orEmpty()} ${win.id}"
        q.isEmpty() || q.split(' ').filter { it.isNotEmpty() }.all { hay.contains(it, ignoreCase = true) }
    }
    val grouped = results.groupBy { it.first.provider }
    val left = w.opt("show") != "used"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            OutlinedTextField(
                query, { query = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search") }, leadingIcon = { Ico(Res.drawable.ic_search) }, shape = CircleShape,
            )
        },
        text = {
            Box(Modifier.width(440.dp).height(380.dp)) {
                when {
                    results.isEmpty() && problem != null -> Text(problem, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
                    results.isEmpty() -> Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center), tint = c.onSurfaceVariant, size = 48.dp)
                    else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        grouped.forEach { (provider, items) ->
                            item(key = "provider:$provider") {
                                Text(
                                    dev.ryly.deck.protocol.aiProviderName(provider),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.primary,
                                    modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp),
                                )
                            }
                            items.forEach { (a, win, multi) ->
                                val sel = w.opt("ai") == a.provider && w.opt("win") == win.id && (w.opt("acct") == null || w.opt("acct") == a.email)
                                val pct = (if (left) 100f - win.used else win.used).roundToInt().coerceIn(0, 100)
                                item(key = "${a.provider}|${a.email}|${win.id}") {
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                            .background(if (sel) c.secondaryContainer else c.surfaceContainerHigh)
                                            .clickable { onPick(a.provider, win.id, if (multi) a.email else null, win.title) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(aiProviderIcon(a.provider), tint = if (sel) c.onSecondaryContainer else c.onSurfaceVariant)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                win.title,
                                                color = if (sel) c.onSecondaryContainer else c.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (multi && !a.email.isNullOrBlank()) {
                                                Text(
                                                    a.email!!,
                                                    color = if (sel) c.onSecondaryContainer.copy(alpha = 0.75f) else c.onSurfaceVariant,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Text(
                                            "$pct% ${if (left) "left" else "used"}",
                                            color = if (sel) c.onSecondaryContainer else c.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

/** A row showing [current] that opens a menu of [options]. */
@Composable
private fun PickMenu(icon: DrawableResource, current: String?, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .clickable(enabled = options.isNotEmpty()) { open = true }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(icon)
            Spacer(Modifier.width(12.dp))
            Text(current ?: "Choose", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Ico(Res.drawable.ic_g_expand_more)
        }
        androidx.compose.material3.DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp)) {
            options.forEach { o ->
                DropdownMenuItem(
                    { Text(o, maxLines = 1, overflow = TextOverflow.Ellipsis) }, { onPick(o); open = false },
                    leadingIcon = { Ico(if (o == current) Res.drawable.ic_check else icon) },
                )
            }
        }
    }
}

@Composable
private fun CommandField(hub: Hub, w: Widget, set: (Widget) -> Unit) {
    val commands = hub.config.commands
    val current = commands.find { it.id == w.opt("cmd") }
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CommandDto?>(null) }
    Field("Command") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Box {
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { open = true }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Ico(Res.drawable.ic_g_terminal)
                    Spacer(Modifier.width(12.dp))
                    Text(current?.name ?: "Choose", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Ico(Res.drawable.ic_g_expand_more)
                }
                androidx.compose.material3.DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp)) {
                    commands.forEach { cmd ->
                        DropdownMenuItem({ Text(cmd.name) }, { set(w.withOpt("cmd", cmd.id)); open = false }, leadingIcon = { Ico(Res.drawable.ic_g_terminal) })
                    }
                    DropdownMenuItem({ Text("New command") }, { editing = CommandDto(UUID.randomUUID().toString(), "", ""); open = false }, leadingIcon = { Ico(Res.drawable.ic_add) })
                }
            }
            if (current != null) {
                Text(current.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconAction(Res.drawable.ic_play_arrow, "Run now", tonal = true) { hub.testCommand(current) }
                    IconAction(Res.drawable.ic_g_edit, "Edit", tonal = true) { editing = current }
                }
            }
        }
    }
    editing?.let { e ->
        CommandDialog(e, onDismiss = { editing = null }) { saved ->
            hub.saveCommand(saved)
            set(w.withOpt("cmd", saved.id))
            editing = null
        }
    }
}

@Composable
fun CommandDialog(initial: CommandDto, onDismiss: () -> Unit, onSave: (CommandDto) -> Unit) {
    var name by remember { mutableStateOf(initial.name) }
    var command by remember { mutableStateOf(initial.command) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Ico(Res.drawable.ic_g_terminal) },
        title = { Text(if (initial.command.isEmpty()) "New command" else "Edit command") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(16.dp))
                OutlinedTextField(
                    command, { command = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp), label = { Text("Command") },
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        confirmButton = {
            TextButton({ onSave(initial.copy(name = name.ifBlank { command.take(24) }, command = command)) }, enabled = command.isNotBlank()) { Text("Save") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun KeysFields(w: Widget, set: (Widget) -> Unit) {
    val text = w.opt("mode") == "text"
    Field("Sends") { Choice(listOf(false to "Shortcut", true to "Text"), text) { set(w.withOpt("mode", if (it) "text" else null)) } }
    if (text) {
        LocalText("Text", w.id, w.opt("text").orEmpty(), 2000, singleLine = false) { set(w.withOpt("text", it.ifEmpty { null })) }
    } else {
        Field("Shortcut") { KeyRecorder(w.opt("keys")) { set(w.withOpt("keys", it)) } }
        SwitchLine("Hold while pressed", w.opt("hold") == "1") { set(w.withOpt("hold", if (it) "1" else null)) }
    }
}

/** Click, then press the shortcut. Click outside to cancel, or use the search button to pick/type a combo. */
@Composable
fun KeyRecorder(combo: String?, onSet: (String) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.primaryContainer else c.surfaceContainerHigh)
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    var live by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(64.dp).clip(RoundedCornerShape(20.dp)).background(bg)
                .then(if (focused) Modifier.border(2.dp, c.primary, RoundedCornerShape(20.dp)) else Modifier)
                .focusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (!focused) return@onPreviewKeyEvent false
                    val vk = e.key.nativeKeyCode
                    val mod = modName(vk)
                    val mods = buildList {
                        if (e.isCtrlPressed || mod == "ctrl") add("ctrl")
                        if (e.isShiftPressed || mod == "shift") add("shift")
                        if (e.isAltPressed || mod == "alt") add("alt")
                        if (e.isMetaPressed || mod == "super") add("super")
                    }
                    val name = keyName(vk)
                    when (e.type) {
                        KeyEventType.KeyDown -> {
                            if (name == null) {
                                live = mods.joinToString("+").ifEmpty { null }
                            } else {
                                onSet((mods + name).joinToString("+"))
                                live = null
                                focusManager.clearFocus()
                            }
                        }
                        KeyEventType.KeyUp -> {
                            live?.let {
                                onSet(it)
                                live = null
                                focusManager.clearFocus()
                            }
                        }
                    }
                    true
                }
                .focusable(interactionSource = interaction)
                .clickable(interaction, null) { focus.requestFocus() },
            contentAlignment = Alignment.Center,
        ) {
            val shown = if (focused) live ?: "" else combo.orEmpty()
            if (shown.isEmpty()) {
                Ico(Res.drawable.ic_g_keyboard, tint = if (focused) c.onPrimaryContainer else c.onSurfaceVariant)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    shown.split('+').forEach { k ->
                        Box(Modifier.clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Text(k.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        Box(
            Modifier.size(56.dp, 64.dp).clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                .clickable { live = null; focusManager.clearFocus(); picking = true },
            contentAlignment = Alignment.Center,
        ) { Ico(Res.drawable.ic_search, tint = c.onSurfaceVariant) }
    }
    if (picking) {
        KeyPicker(
            current = combo,
            onDismiss = { picking = false },
            onPick = { onSet(it); picking = false },
        )
    }
}

private data class KeyEntry(
    val combo: String,
    val label: String = combo.replaceFirstChar { it.uppercase() },
    val icon: org.jetbrains.compose.resources.DrawableResource? = null,
)

private val PRESET_KEYS: List<KeyEntry> = listOf(
    // System & shell
    KeyEntry("super", "Activities / Super"),
    KeyEntry("super+a", "App grid"),
    KeyEntry("super+l", "Lock screen"),
    KeyEntry("super+d", "Show desktop"),
    KeyEntry("super+v", "Notifications"),
    KeyEntry("printscreen", "Screenshot"),
    KeyEntry("esc", "Escape"),
    // Workspaces
    KeyEntry("ctrl+alt+left", "Previous workspace"),
    KeyEntry("ctrl+alt+right", "Next workspace"),
    KeyEntry("ctrl+alt+shift+left", "Move window to previous workspace"),
    KeyEntry("ctrl+alt+shift+right", "Move window to next workspace"),
    KeyEntry("super+pageup", "Workspace up"),
    KeyEntry("super+pagedown", "Workspace down"),
    KeyEntry("shift+super+pageup", "Move window workspace up"),
    KeyEntry("shift+super+pagedown", "Move window workspace down"),
    // Window management
    KeyEntry("super+left", "Tile window left"),
    KeyEntry("super+right", "Tile window right"),
    KeyEntry("super+up", "Maximize window"),
    KeyEntry("super+down", "Restore / unmaximize window"),
    KeyEntry("super+h", "Minimize window"),
    KeyEntry("alt+tab", "Switch window"),
    KeyEntry("alt+f4", "Close window"),
    KeyEntry("alt+f10", "Toggle maximize"),
    KeyEntry("f11", "Fullscreen"),
    // Media & brightness
    KeyEntry("brightnessdown", "Brightness down", Res.drawable.ic_g_brightness_low),
    KeyEntry("brightnessup", "Brightness up", Res.drawable.ic_brightness_high),
    KeyEntry("volumedown", "Volume down", Res.drawable.ic_g_volume_down),
    KeyEntry("volumeup", "Volume up", Res.drawable.ic_volume_up),
    KeyEntry("mute", "Mute", Res.drawable.ic_volume_off),
    KeyEntry("micmute", "Mute microphone", Res.drawable.ic_g_mic_off),
    KeyEntry("previoussong", "Previous track", Res.drawable.ic_skip_previous),
    KeyEntry("playpause", "Play / pause", Res.drawable.ic_play_arrow),
    KeyEntry("nextsong", "Next track", Res.drawable.ic_skip_next),
    KeyEntry("stopcd", "Stop media", Res.drawable.ic_g_stop),
)

private val PICKER_KEYS: List<KeyEntry> = buildList {
    addAll(PRESET_KEYS)
    val seen = PRESET_KEYS.mapTo(mutableSetOf()) { it.combo }
    (KeyNames.MODIFIERS + KeyNames.KEYS).forEach { if (seen.add(it)) add(KeyEntry(it)) }
}

/** Searchable list of system shortcuts & all protocol keys, plus direct entry of any custom combo. */
@Composable
private fun KeyPicker(current: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    val normalized = remember(q) { KeyNames.normalize(q) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            OutlinedTextField(
                q, { q = it.take(64) }, Modifier.fillMaxWidth(),
                placeholder = { Text("Search or type combo") },
                leadingIcon = { Ico(Res.drawable.ic_search) },
                singleLine = true, shape = CircleShape,
            )
        },
        text = {
            val term = q.trim()
            val list = PICKER_KEYS.filter {
                term.isEmpty() || it.label.contains(term, ignoreCase = true) || it.combo.contains(term, ignoreCase = true)
            }
            LazyColumn(Modifier.width(440.dp).height(380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(list, key = { it.combo }) { entry ->
                    val active = current == entry.combo
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(if (active) c.primaryContainer else c.surfaceContainerHigh)
                            .clickable { onPick(entry.combo) }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        entry.icon?.let { icon ->
                            Ico(icon, size = 20.dp, tint = if (active) c.onPrimaryContainer else c.onSurfaceVariant)
                        }
                        Text(
                            entry.label,
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (active) c.onPrimaryContainer else c.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (!entry.label.equals(entry.combo, ignoreCase = true)) {
                            Text(
                                entry.combo,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) c.onPrimaryContainer else c.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (normalized != null) {
                    TextButton({ onPick(normalized) }) { Text("Use") }
                }
                TextButton(onDismiss) { Text("Close") }
            }
        },
    )
}

private fun modName(vk: Int): String? = when (vk) {
    KeyEvent.VK_CONTROL -> "ctrl"
    KeyEvent.VK_SHIFT -> "shift"
    KeyEvent.VK_ALT, KeyEvent.VK_ALT_GRAPH -> "alt"
    KeyEvent.VK_META, KeyEvent.VK_WINDOWS -> "super"
    else -> null
}

/** AWT key code -> protocol KeyNames name; null for modifiers and keys the deck can't send. */
private fun keyName(vk: Int): String? = when (vk) {
    in KeyEvent.VK_A..KeyEvent.VK_Z -> ('a' + (vk - KeyEvent.VK_A)).toString()
    in KeyEvent.VK_0..KeyEvent.VK_9 -> ('0' + (vk - KeyEvent.VK_0)).toString()
    in KeyEvent.VK_NUMPAD0..KeyEvent.VK_NUMPAD9 -> ('0' + (vk - KeyEvent.VK_NUMPAD0)).toString()
    in KeyEvent.VK_F1..KeyEvent.VK_F12 -> "f${vk - KeyEvent.VK_F1 + 1}"
    in KeyEvent.VK_F13..KeyEvent.VK_F24 -> "f${vk - KeyEvent.VK_F13 + 13}"
    KeyEvent.VK_ENTER -> "enter"; KeyEvent.VK_ESCAPE -> "esc"; KeyEvent.VK_TAB -> "tab"; KeyEvent.VK_SPACE -> "space"
    KeyEvent.VK_BACK_SPACE -> "backspace"; KeyEvent.VK_DELETE -> "delete"; KeyEvent.VK_INSERT -> "insert"
    KeyEvent.VK_HOME -> "home"; KeyEvent.VK_END -> "end"; KeyEvent.VK_PAGE_UP -> "pageup"; KeyEvent.VK_PAGE_DOWN -> "pagedown"
    KeyEvent.VK_UP -> "up"; KeyEvent.VK_DOWN -> "down"; KeyEvent.VK_LEFT -> "left"; KeyEvent.VK_RIGHT -> "right"
    KeyEvent.VK_MINUS -> "minus"; KeyEvent.VK_EQUALS -> "equal"; KeyEvent.VK_OPEN_BRACKET -> "leftbrace"; KeyEvent.VK_CLOSE_BRACKET -> "rightbrace"
    KeyEvent.VK_BACK_SLASH -> "backslash"; KeyEvent.VK_SEMICOLON -> "semicolon"; KeyEvent.VK_QUOTE -> "apostrophe"
    KeyEvent.VK_BACK_QUOTE -> "grave"; KeyEvent.VK_COMMA -> "comma"; KeyEvent.VK_PERIOD -> "dot"; KeyEvent.VK_SLASH -> "slash"
    KeyEvent.VK_CAPS_LOCK -> "capslock"; KeyEvent.VK_PRINTSCREEN -> "printscreen"; KeyEvent.VK_PAUSE -> "pause"; KeyEvent.VK_CONTEXT_MENU -> "menu"
    else -> null
}

/** Searchable grid of the deck's glyphs (the same list the deck's picker shows). */
@Composable
fun GlyphPicker(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            OutlinedTextField(q, { q = it.take(32) }, Modifier.fillMaxWidth(), placeholder = { Text("Search") }, leadingIcon = { Ico(Res.drawable.ic_search) }, singleLine = true, shape = CircleShape)
        },
        text = {
            val list = GLYPHS.entries.filter { q.isBlank() || glyphName(it.key).contains(q.trim(), ignoreCase = true) }
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.width(520.dp).height(380.dp)) {
                items(list, key = { it.key }) { (name, drawable) ->
                    Box(
                        Modifier.padding(4.dp).size(52.dp).clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).clickable { onPick(name) },
                        contentAlignment = Alignment.Center,
                    ) { Ico(drawable, tint = c.onSurface) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

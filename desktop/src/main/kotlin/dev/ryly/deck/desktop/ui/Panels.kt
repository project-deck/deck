package dev.ryly.deck.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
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
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.FieldNote
import dev.ryly.deck.web.configuredAction
import dev.ryly.deck.web.withPlugin
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.ui.common.obsName
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.AiLimitRef
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.LookDto
import dev.ryly.deck.protocol.encodeAiLimits
import dev.ryly.deck.protocol.parseAiLimits
import dev.ryly.deck.protocol.toDto
import dev.ryly.deck.protocol.toLook
import dev.ryly.deck.web.haEntity
import dev.ryly.deck.web.haIcon
import dev.ryly.deck.web.haInstance
import dev.ryly.deck.web.haView
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.GLYPHS
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.SetupNotice
import dev.ryly.deck.protocol.forType
import dev.ryly.deck.ui.common.aiProviderIcon
import dev.ryly.deck.ui.common.badgeGlyph
import dev.ryly.deck.ui.common.defaultBadgeGlyph
import dev.ryly.deck.ui.common.defaultGlyph
import dev.ryly.deck.ui.common.canConfirm
import dev.ryly.deck.ui.common.confirms
import dev.ryly.deck.ui.common.glyphName
import dev.ryly.deck.ui.common.hex
import dev.ryly.deck.ui.common.iconOr
import dev.ryly.deck.ui.common.widgetColors
import kotlin.math.roundToInt
import java.awt.event.KeyEvent
import java.util.UUID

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
                Stepper("Columns", layout.cols, DeckLayout.COLS.first, DeckLayout.COLS.last) { op(EditOp.Grid(it, layout.rows)) }
                Stepper("Rows", layout.rows, DeckLayout.ROWS.first, DeckLayout.ROWS.last) { op(EditOp.Grid(layout.cols, it)) }
            }
        }
    }
}

// --- Widget inspector ----------------------------------------------------------------------------

private enum class InspectorPage(val title: String) {
    ROOT(""),
    CONTENT("Content"),
    APPEARANCE("Appearance"),
    BEHAVIOR("Behavior"),
}

/** The deck's widget inspector, for the desktop. Visual settings drill down in-place; actions live in ⋮. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Inspector(hub: Hub, deck: DeckConn, layout: DeckLayout, w: Widget, st: EditorState, op: (EditOp) -> Unit) {
    val t = w.type
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    fun set(n: Widget) = op(EditOp.Update(n.toDto()))
    fun switchView(target: WidgetType) {
        if (target == t) return
        var switched = w.switchView(target, layout.cols, layout.rows)
        val haView = target.haView
        val entity = switched.opt("entity")
        if (haView != null && !entity.isNullOrBlank()) {
            switched = switched.withOpt("defIcon", haIcon(entity, haView))
        }
        op(EditOp.Place(switched.toDto()))
    }
    var page by remember(w.id) { mutableStateOf(InspectorPage.ROOT) }
    var menuOpen by remember(w.id) { mutableStateOf(false) }
    var picking by remember(w.id) { mutableStateOf(false) }
    var pickingBadge by remember(w.id) { mutableStateOf(false) }
    val ai by hub.ai.state.collectAsState()
    val view = deck.web.states[w.id].takeIf { t.web }
    val canReload = (t.web && !t.ha && w.opt("url") != null) ||
        (t == WidgetType.PICTURE && w.opt("src")?.startsWith("http", true) == true)

    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(start = if (page == InspectorPage.ROOT) 24.dp else 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (page == InspectorPage.ROOT) {
                Text(t.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Box {
                    IconAction(Res.drawable.ic_more_vert, "More") { menuOpen = true }
                    androidx.compose.material3.DropdownMenu(
                        menuOpen,
                        { menuOpen = false },
                        shape = RoundedCornerShape(20.dp),
                        containerColor = c.surfaceContainerHighest,
                        shadowElevation = 8.dp,
                    ) {
                        DropdownMenuItem(
                            text = { Text("Duplicate") },
                            leadingIcon = { Ico(Res.drawable.ic_g_content_copy) },
                            onClick = { menuOpen = false; op(EditOp.Duplicate(w.id)) },
                        )
                        if (canReload) {
                            DropdownMenuItem(
                                text = { Text("Reload") },
                                leadingIcon = { Ico(Res.drawable.ic_g_refresh) },
                                onClick = { menuOpen = false; hub.send(deck, dev.ryly.deck.protocol.PcMsg.RefreshWidget(w.id)) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Reset") },
                            leadingIcon = { Ico(Res.drawable.ic_restart_alt) },
                            onClick = { menuOpen = false; set(w.resetAppearance()) },
                        )
                        DropdownMenuItem(
                            text = { Text("Remove", color = c.error) },
                            leadingIcon = { Ico(Res.drawable.ic_delete, tint = c.error) },
                            onClick = { menuOpen = false; op(EditOp.Remove(w.id)); st.selected = null },
                        )
                    }
                }
            } else {
                IconAction(Res.drawable.ic_arrow_back, "Back") { page = InspectorPage.ROOT }
                Spacer(Modifier.width(4.dp))
                Text(page.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconAction(Res.drawable.ic_close, "Close") { st.selected = null }
        }

        AnimatedContent(
            targetState = page,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            transitionSpec = {
                val forward = targetState != InspectorPage.ROOT
                val slideIn = slideInHorizontally(motion.defaultEffectsSpec()) { if (forward) it / 3 else -it / 3 }
                val slideOut = slideOutHorizontally(motion.fastEffectsSpec()) { if (forward) -it / 3 else it / 3 }
                (slideIn + fadeIn(motion.defaultEffectsSpec())) togetherWith (slideOut + fadeOut(motion.fastEffectsSpec()))
            },
            label = "desktopInspectorPage",
        ) { currentPage ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                when (currentPage) {
                    InspectorPage.ROOT -> {
                        if (w.src == hub.config.pcId) hub.setupNeeds.forType(t.name)?.let { n ->
                            SetupNotice(n, "this desktop") { hub.openSetup(n.id) }
                        }
                        when (t) {
                            WidgetType.PC_COMMAND -> CommandField(hub, deck, w, ::set)
                            WidgetType.PC_KEYS -> KeysFields(w, ::set)
                            WidgetType.PICTURE -> PictureFields(hub, deck, w, ::set)
                            WidgetType.POWER -> Field("Action") {
                                Choice(listOf("off" to "Power off", "restart" to "Restart", "sleep" to "Sleep"), w.opt("action") ?: "off") { set(w.withOpt("action", it)) }
                            }
                            WidgetType.APP -> Field("App") { Text(w.opt("app")?.substringBefore('/') ?: "Pick on the deck", color = c.onSurfaceVariant) }
                            else -> when {
                                t.obs -> ObsFields(hub, deck, w, ::set)
                                t.ai -> AiFields(hub, deck, w, ::set)
                                t.ha -> HaFields(hub, deck, w, st, ::set)
                                t.web -> WebFields(hub, deck, w, ::set)
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (desktopHasContent(w)) {
                                InspectorNavRow("Content", desktopContentSummary(w)) { page = InspectorPage.CONTENT }
                            }
                            if (desktopHasAppearance(w)) {
                                InspectorNavRow("Appearance", desktopAppearanceSummary(w, view)) { page = InspectorPage.APPEARANCE }
                            }
                            if (desktopHasBehavior(w, view)) {
                                InspectorNavRow("Behavior", desktopBehaviorSummary(deck, w, view)) { page = InspectorPage.BEHAVIOR }
                            }
                        }
                    }

                    InspectorPage.CONTENT -> {
                        if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT) {
                            LocalText("Text", w.id, w.label, 40, default = if (t.web) "From the endpoint" else null) { set(w.copy(label = it)) }
                        }
                        if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT || t == WidgetType.HA_VALUE) {
                            Field("Size") { Choice(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), w.opt("size") ?: "m") { set(w.withOpt("size", if (it == "m") null else it)) } }
                            Field("Align") { Choice(listOf(false to "Start", true to "Center"), w.opt("align") == "center") { set(w.withOpt("align", if (it) "center" else null)) } }
                        }
                        if (t.hasLabel) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SwitchLine("Label", w.showLabel) { set(w.copy(showLabel = it)) }
                                if (w.showLabel) {
                                    val fallback = when {
                                        t == WidgetType.PC_COMMAND -> hub.config.commands.find { it.id == w.opt("cmd") }?.name
                                        t.ai -> ai.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
                                            ?: w.opt("title")
                                            ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))
                                        else -> null
                                    }
                                    LocalText(null, w.id, w.label, 24, default = fallback ?: obsName(w) ?: if (t.ha) "From Home Assistant" else if (t.web) "From the endpoint" else t.title) { set(w.copy(label = it)) }
                                }
                            }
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
                                        Ico(w.iconOr(defaultGlyph(w.withPlugin(deck.plugins))), tint = c.onSurface)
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
                            if (t == WidgetType.OBS_VOLUME) {
                                SwitchLine("Levels", w.opt("meter") == "1") { set(w.withOpt("meter", if (it) "1" else null)) }
                            }
                        }
                        if (t.ai) {
                            SwitchLine("Pace", w.opt("pace") == "1") { set(w.withOpt("pace", if (it) "1" else null)) }
                        }
                        if (t == WidgetType.CLOCK) {
                            SwitchLine("Date", w.opt("date") != "0") { set(w.withOpt("date", if (it) null else "0")) }
                            SwitchLine("AM/PM", w.opt("ampm") != "0") { set(w.withOpt("ampm", if (it) null else "0")) }
                        }
                        if (t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS || t == WidgetType.HA_METER) {
                            fun opt(key: String, v: String?) = set(w.withOpt(key, v?.takeIf { it.isNotBlank() }))
                            val fields = if (t == WidgetType.HA_METER) {
                                listOf(Triple("min", "Min", null), Triple("max", "Max", null), Triple("unit", "Unit", null))
                            } else {
                                listOf(Triple("min", "Min", "0"), Triple("max", "Max", "100"), Triple("step", "Step", null), Triple("unit", "Unit", null))
                            }
                            Field("Range") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    for ((key, title, def) in fields) {
                                        Column(Modifier.weight(1f)) { LocalText(title, w.id, w.opt(key).orEmpty(), 8, default = def, small = true) { opt(key, it) } }
                                    }
                                }
                            }
                        }
                    }

                    InspectorPage.APPEARANCE -> {
                        val viewLook = view?.look
                        val compatible = remember(t, w.haEntity, w.haInstance, deck.ha) {
                            val base = t.compatibleViews()
                            if (t.ha && w.haEntity != null) {
                                val inst = deck.ha.instance(w.haInstance)
                                val known = deck.haEntitiesFor(inst?.id).entities.find { it.id == w.haEntity }
                                if (known != null) base.filter { it == t || (it.haView?.key in known.views) } else base
                            } else base
                        }
                        if (compatible.size > 1) {
                            Field("Display as") {
                                DesktopStyleChips(compatible.map { it to it.viewTitle() }, t) { picked ->
                                    switchView(picked)
                                }
                            }
                        }
                        if (t.isSlider) {
                            Field("Style") {
                                Choice(SliderLook.entries.map { it to it.title }, w.sliderLook) {
                                    set(w.withOpt("look", it.key))
                                }
                            }
                        }
                        if (t.kind == Kind.PROGRESS) {
                            val currentLook = w.progressLook(viewLook)
                            val styles = if (t.isMultiProgress) {
                                listOf(ProgressLook.BAR to "Bars", ProgressLook.GRAPH to "Graph")
                            } else {
                                ProgressLook.entries.filter { it != ProgressLook.GRAPH || t.hasGraph }.map { it to it.title }
                            }
                            Field("Style") {
                                DesktopStyleChips(styles, currentLook) { picked ->
                                    val stored = when {
                                        t.isMultiProgress -> if (picked == ProgressLook.BAR) null else picked.key
                                        picked == ProgressLook.FILL && !t.web -> null
                                        else -> picked.key
                                    }
                                    set(w.withOpt("look", stored))
                                }
                            }
                            if (currentLook == ProgressLook.FILL && !t.isMultiProgress) {
                                val defDir = t.defaultFillDir
                                Field("Fill direction") {
                                    Choice(listOf("up" to "Up", "down" to "Down", "right" to "Right", "left" to "Left"), w.opt("dir") ?: defDir) {
                                        set(w.withOpt("dir", if (it == defDir && !t.web) null else it))
                                    }
                                }
                                Field("Fill edge") {
                                    Choice(listOf(false to "Flat", true to "Wave"), w.opt("wave") == "1") {
                                        set(w.withOpt("wave", if (it) "1" else null))
                                    }
                                }
                            }
                        }
                        if (t.hasColor) {
                            Field("Color") {
                                Column {
                                    if (t.web) {
                                        Choice(listOf(true to if (t.ha) "Auto" else "Endpoint", false to "Own"), w.color == AUTO_COLOR) {
                                            set(w.copy(color = if (it) AUTO_COLOR else "primary"))
                                        }
                                        Spacer(Modifier.height(14.dp))
                                    }
                                    if (w.color != AUTO_COLOR || !t.web) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        val toned = w.supportsTone(viewLook)
                                        (ROLE_COLORS + COLOR_PRESETS.map { hex(it) }).forEach { key ->
                                            val ac = widgetColors(key)
                                            val dim = toned && w.tone == Tone.DIM
                                            Swatch(if (dim) ac.container else ac.fill, key == w.color, if (dim) ac.onContainer else ac.onFill, dot = dim) { set(w.copy(color = key)) }
                                        }
                                    }
                                }
                            }
                        }
                        if (w.supportsTone(viewLook)) {
                            Field("Tone") {
                                if (t.web) {
                                    Choice(listOf(null to if (t.ha) "Auto" else "Endpoint", "bright" to "Bright", "dim" to "Dim", "flat" to "Flat"), w.opt("tone")) {
                                        set(w.withOpt("tone", it))
                                    }
                                } else {
                                    Choice(listOf(Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.tone) {
                                        set(w.withTone(it))
                                    }
                                }
                            }
                        }
                        if (t.hasShape) {
                            val toggle = t.kind == Kind.TOGGLE
                            Field("Shape") { ShapePicker(SHAPE_COUNT, w.shape, widgetColors(w.color).container) { set(w.copy(shape = it)) } }
                            if (toggle) {
                                val different = w.opt("shapeOn") != null && w.shapeOn != w.shape
                                SwitchLine("Different shape when on", different) { on ->
                                    set(w.withOpt("shapeOn", if (on) "${(w.shape + 1) % SHAPE_COUNT}" else null))
                                }
                                if (different) {
                                    Field("Shape when on") {
                                        ShapePicker(SHAPE_COUNT, w.shapeOn, widgetColors(w.color).fill) {
                                            set(w.withOpt("shapeOn", if (it == w.shape) null else "$it"))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    InspectorPage.BEHAVIOR -> {
                        val supportsIconTap = t.hasDefaultIconTap ||
                            ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
                        if (supportsIconTap) {
                            SwitchLine("Tap icon", w.iconTapEnabled, description = t.iconTapDescription) { set(w.withIconTap(it)) }
                        }
                        if (t.canConfirm) {
                            val resolved = w.withPlugin(deck.plugins)
                            val source = resolved.copy(opts = resolved.opts - "confirm").confirms(view)
                            SwitchLine("Confirm taps", resolved.confirms(view)) { set(w.withOpt("confirm", if (it == source) null else if (it) "1" else "0")) }
                        }
                        if (t == WidgetType.PC_KEYS && w.opt("mode") != "text") {
                            SwitchLine("Hold while pressed", w.opt("hold") == "1") { set(w.withOpt("hold", if (it) "1" else null)) }
                        }
                        if (t.ha) {
                            HaAdvancedRow(w, ::set)
                        }
                    }
                }
            }
        }
    }
    if (picking) GlyphPicker(w.opt("glyph"), onDismiss = { picking = false }) { set(w.withOpt("glyph", it)); picking = false }
    if (pickingBadge) GlyphPicker(w.opt("badgeGlyph"), onDismiss = { pickingBadge = false }) { set(w.withOpt("badgeGlyph", it)); pickingBadge = false }
}

private fun desktopHasContent(w: Widget): Boolean {
    val t = w.type
    return t == WidgetType.TEXT || t == WidgetType.WEB_TEXT || t == WidgetType.HA_VALUE ||
        t.hasLabel || t.hasIcon || t.isSlider || t == WidgetType.CLOCK || t.ai || t == WidgetType.HA_METER || t == WidgetType.WEB_PROGRESS
}

private fun desktopHasAppearance(w: Widget): Boolean {
    val t = w.type
    return t.hasColor || t.hasShape || t.isSlider || t.kind == Kind.PROGRESS || t.compatibleViews().size > 1
}

private fun desktopHasBehavior(w: Widget, view: dev.ryly.deck.web.ViewState?): Boolean {
    val t = w.type
    val iconTap = t.hasDefaultIconTap ||
        ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
    return iconTap || t.canConfirm || (t == WidgetType.PC_KEYS && w.opt("mode") != "text") || t.ha
}

private fun desktopContentSummary(w: Widget): String {
    val t = w.type
    val parts = mutableListOf<String>()
    if (t == WidgetType.CLOCK) {
        if (w.opt("date") != "0") parts += "Date"
        if (w.opt("ampm") != "0") parts += "AM/PM"
        return parts.ifEmpty { listOf("Time only") }.joinToString(" · ")
    }
    if (t.hasLabel && w.showLabel) parts += "Label"
    if (t.hasIcon && w.showIcon) parts += "Icon"
    if (t.hasIcon && w.showBadge) parts += "Badge"
    if (t.isSlider && w.alwaysShowValue) parts += "Value"
    if (t == WidgetType.OBS_VOLUME && w.opt("meter") == "1") parts += "Levels"
    if (t.ai && w.opt("pace") == "1") parts += "Pace"
    return parts.ifEmpty { listOf("Minimal") }.joinToString(" · ")
}

private fun desktopAppearanceSummary(w: Widget, view: dev.ryly.deck.web.ViewState?): String {
    val t = w.type
    val parts = mutableListOf<String>()
    if (t.isSlider) parts += w.sliderLook.title
    if (t.kind == Kind.PROGRESS) parts += w.progressLook(view?.look).title
    if (w.supportsTone(view?.look)) {
        val toneLabel = if (t.web && w.opt("tone") == null) (if (t.ha) "Auto" else "Endpoint") else w.tone.name.lowercase().replaceFirstChar { it.uppercase() }
        parts += toneLabel
    }
    if (t.hasColor) {
        parts += when {
            t.web && w.color == AUTO_COLOR -> if (t.ha) "Auto" else "Endpoint"
            w.color.startsWith("#") -> "Custom"
            else -> w.color.replaceFirstChar { it.uppercase() }
        }
    }
    return parts.joinToString(" · ")
}

private fun desktopBehaviorSummary(deck: DeckConn, w: Widget, view: dev.ryly.deck.web.ViewState?): String {
    val t = w.type
    val parts = mutableListOf<String>()
    val supportsIconTap = t.hasDefaultIconTap ||
        ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
    if (supportsIconTap && w.iconTapEnabled) parts += "Tap icon"
    if (t.canConfirm && w.withPlugin(deck.plugins).confirms(view)) parts += "Confirm taps"
    if (t == WidgetType.PC_KEYS && w.opt("mode") != "text" && w.opt("hold") == "1") parts += "Hold"
    if (t.ha && (w.opt("service") != null || w.opt("template") != null)) parts += "Advanced"
    return parts.ifEmpty { listOf("Default") }.joinToString(" · ")
}

/** A clean navigation or summary row inside the desktop inspector (no leading icon). */
@Composable
internal fun InspectorNavRow(title: String, summary: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (summary.isNotEmpty()) {
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant, size = 20.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> DesktopStyleChips(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    val c = MaterialTheme.colorScheme
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            val sel = value == selected
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (sel) c.primary else c.surfaceContainerHigh)
                    .clickable { onPick(value) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (sel) c.onPrimary else c.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * A text field that keeps its own value while typing (the deck's echo would otherwise move the cursor).
 * [default] shows in the empty field, only when empty means that value; examples go in [note], below it.
 */
@Composable
internal fun LocalText(
    title: String?, key: Long, initial: String, max: Int, default: String? = null, note: String? = null,
    small: Boolean = false, singleLine: Boolean = true, onChange: (String) -> Unit,
) {
    var text by remember(key) { mutableStateOf(initial) }
    var focused by remember { mutableStateOf(false) }
    // Undo, Redo or an edit on the deck: show the new text, unless the user is typing here.
    LaunchedEffect(initial, focused) { if (!focused) text = initial }
    val field = @Composable {
        OutlinedTextField(
            text, { text = it.take(max); onChange(text) }, Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }, singleLine = singleLine,
            placeholder = default?.let { { Text(it) } }, shape = RoundedCornerShape(20.dp),
        )
    }
    if (title != null) Field(title, note = note, small = small) { field() } else Column { field(); note?.let { FieldNote(it) } }
}

/** The widget acts on another desktop paired with the deck: only that desktop (or the deck) can set it up. */
private fun otherDesktop(hub: Hub, w: Widget) = w.src != null && w.src != hub.config.pcId

@Composable
private fun OtherDesktopNote(deck: DeckConn, w: Widget) {
    val other = deck.info?.desktops?.find { it.id == w.src }?.name
    Text("Set up on ${other ?: "that desktop"} or the deck", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What an OBS widget acts on, picked from this desktop's OBS. */
@Composable
private fun ObsFields(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { OtherDesktopNote(deck, w); return }
    val nav = LocalAppNav.current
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
        }
        WidgetType.OBS_TIMER -> Field("Shows") {
            Choice(dev.ryly.deck.protocol.ObsTimer.entries.map { it to it.title }, dev.ryly.deck.protocol.ObsTimer.of(w.opt("of"))) { set(w.withOpt("of", it.key)) }
        }
        else -> {}
    }
    if (!hub.config.obs.enabled) {
        FilledTonalButton({ nav.open(Integration.OBS) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Ico(Res.drawable.ic_g_videocam, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Turn on OBS in Integrations")
        }
    } else if (!obs.connected) {
        Text(problem ?: "Connecting to OBS", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Which limit(s) an AI usage widget shows, picked from this desktop's hub in a popup. */
@Composable
private fun AiFields(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { OtherDesktopNote(deck, w); return }
    val nav = LocalAppNav.current
    val ai by hub.ai.state.collectAsState()
    val c = MaterialTheme.colorScheme
    var picking by remember(w.id) { mutableStateOf(false) }
    val isMulti = w.type == WidgetType.AI_MULTI
    val pickedLimits = remember(w.opt("items")) { parseAiLimits(w.opt("items")) }
    val current = if (isMulti) {
        if (pickedLimits.isEmpty()) "Auto" else if (pickedLimits.size == 1) (pickedLimits[0].title ?: "1 limit") else "${pickedLimits.size} limits"
    } else {
        ai.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
            ?: w.opt("title")
            ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))
    }
    Field(if (isMulti) "Limits" else "Limit") {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                .clickable { picking = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(if (isMulti) Res.drawable.ic_g_auto_awesome else aiProviderIcon(w.opt("ai")), tint = c.onSurface)
            Spacer(Modifier.width(12.dp))
            Text(current ?: "Choose", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (isMulti && pickedLimits.isNotEmpty()) {
                IconAction(Res.drawable.ic_close, "Auto") { set(w.withOpt("items", null)) }
            } else {
                Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant)
            }
        }
    }
    Field("Shows") {
        Choice(listOf(true to "Left", false to "Used"), w.opt("show") != "used") { set(w.withOpt("show", if (it) null else "used")) }
    }
    val problem = when {
        !hub.config.ai.enabled -> "AI usage is off in Integrations"
        else -> ai.error ?: ai.accounts.firstNotNullOfOrNull { a -> a.error?.let { "${dev.ryly.deck.protocol.aiProviderName(a.provider)}: $it" } }
    }
    if (!hub.config.ai.enabled) {
        FilledTonalButton({ nav.open(Integration.AI) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Ico(Res.drawable.ic_g_auto_awesome, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Turn on AI usage in Integrations")
        }
    } else if (problem != null) {
        Text(problem, color = c.onSurfaceVariant)
    }
    if (picking) {
        if (isMulti) {
            AiMultiLimitPickerDialog(ai, w, problem, onDismiss = { picking = false }) { next ->
                set(w.withOpt("items", encodeAiLimits(next)))
            }
        } else {
            AiLimitPickerDialog(ai, w, problem, onDismiss = { picking = false }) { provider, winId, acct, title ->
                set(w.withOpt("ai", provider).withOpt("win", winId).withOpt("acct", acct).withOpt("title", title))
                picking = false
            }
        }
    }
}

@Composable
private fun AiMultiLimitPickerDialog(
    ai: dev.ryly.deck.protocol.AiState,
    w: Widget,
    problem: String?,
    onDismiss: () -> Unit,
    onChange: (List<AiLimitRef>) -> Unit,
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
    val selected = parseAiLimits(w.opt("items"))
    val left = w.opt("show") != "used"
    fun isSel(provider: String, winId: String, email: String?) = selected.any { it.matches(provider, winId, email) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            OutlinedTextField(
                query, { query = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search limits") }, leadingIcon = { Ico(Res.drawable.ic_search) }, shape = CircleShape,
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
                                val sel = isSel(a.provider, win.id, a.email)
                                val pct = (if (left) 100f - win.used else win.used).roundToInt().coerceIn(0, 100)
                                item(key = "${a.provider}|${a.email}|${win.id}") {
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                            .background(if (sel) c.secondaryContainer else c.surfaceContainerHigh)
                                            .clickable {
                                                val next = if (sel) {
                                                    selected.filterNot { it.matches(a.provider, win.id, a.email) }
                                                } else {
                                                    selected + AiLimitRef(a.provider, win.id, if (multi) a.email else null, win.title)
                                                }
                                                onChange(next)
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(if (sel) Res.drawable.ic_check else aiProviderIcon(a.provider), tint = if (sel) c.onSecondaryContainer else c.onSurfaceVariant)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(win.title, color = if (sel) c.onSecondaryContainer else c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            if (multi && !a.email.isNullOrBlank()) {
                                                Text(a.email!!, color = if (sel) c.onSecondaryContainer.copy(alpha = 0.75f) else c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                        Text("$pct% ${if (left) "left" else "used"}", color = if (sel) c.onSecondaryContainer else c.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected.isNotEmpty()) TextButton({ onChange(emptyList()) }) { Text("Use auto") }
                TextButton(onDismiss) { Text("Done") }
            }
        },
    )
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
private fun CommandField(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { Field("Command") { OtherDesktopNote(deck, w) }; return }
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
    val adding = initial.command.isEmpty()
    // Enter adds a line to the command, so it doesn't save.
    FormDialog(
        if (adding) "New command" else "Edit command", onDismiss,
        action = if (adding) "Add" else "Save", enabled = command.isNotBlank(), enterSubmits = false,
        onAction = { onSave(initial.copy(name = name.ifBlank { command.take(24) }, command = command)) },
    ) {
        Field("Name") { OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, shape = RoundedCornerShape(20.dp)) }
        Field("Command") {
            OutlinedTextField(
                command, { command = it }, Modifier.fillMaxWidth().heightIn(min = 120.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                shape = RoundedCornerShape(20.dp),
            )
        }
    }
}

@Composable
private fun KeysFields(w: Widget, set: (Widget) -> Unit) {
    val text = w.opt("mode") == "text"
    Field("Sends") { Choice(listOf(false to "Shortcut", true to "Text"), text) { set(w.withOpt("mode", if (it) "text" else null)) } }
    if (text) {
        LocalText("Text", w.id, w.opt("text").orEmpty(), 2000, singleLine = false) { set(w.withOpt("text", it.ifEmpty { null })) }
    } else {
        Field("Shortcut") { KeyRecorder(w.opt("keys")) { set(w.withOpt("keys", it)) } }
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

/** Searchable grid of the deck's glyphs (the same list the deck's picker shows), opened at [current], which is marked. */
@Composable
fun GlyphPicker(current: String?, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var q by remember { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            OutlinedTextField(q, { q = it.take(32) }, Modifier.fillMaxWidth(), placeholder = { Text("Search") }, leadingIcon = { Ico(Res.drawable.ic_search) }, singleLine = true, shape = CircleShape)
        },
        text = {
            val list = GLYPHS.entries.filter { q.isBlank() || glyphName(it.key).contains(q.trim(), ignoreCase = true) }
            val grid = rememberLazyGridState(initialFirstVisibleItemIndex = list.indexOfFirst { it.key == current }.coerceAtLeast(0))
            LazyVerticalGrid(GridCells.Adaptive(56.dp), Modifier.width(520.dp).height(380.dp), state = grid) {
                items(list, key = { it.key }) { (name, drawable) ->
                    val sel = name == current
                    Box(
                        Modifier.padding(4.dp).size(52.dp).clip(RoundedCornerShape(16.dp))
                            .background(if (sel) c.secondaryContainer else c.surfaceContainerHigh).clickable { onPick(name) },
                        contentAlignment = Alignment.Center,
                    ) { Ico(drawable, tint = if (sel) c.onSecondaryContainer else c.onSurface) }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

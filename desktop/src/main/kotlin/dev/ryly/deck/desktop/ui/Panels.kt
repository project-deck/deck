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
import dev.ryly.deck.data.Caps
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.FillDir
import dev.ryly.deck.data.IconTapMode
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.TextAlignMode
import dev.ryly.deck.data.TextSize
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.VisualKind
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.addStackItem
import dev.ryly.deck.data.canConfirm
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.displayTitle
import dev.ryly.deck.data.effectiveFillDir
import dev.ryly.deck.data.effectiveStyle
import dev.ryly.deck.data.hasColor
import dev.ryly.deck.data.hasIcon
import dev.ryly.deck.data.hasLabel
import dev.ryly.deck.data.hasShape
import dev.ryly.deck.data.isWebLike
import dev.ryly.deck.data.kelvinToHex
import dev.ryly.deck.data.kind
import dev.ryly.deck.data.moveStackItem
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.removeStackItem
import dev.ryly.deck.data.setupNeedKey
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.data.supportsTone
import dev.ryly.deck.data.toLiveState
import dev.ryly.deck.data.updateStackItem
import dev.ryly.deck.data.viewSwitchTitle
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.ui.common.BalancedSwatchGrid
import dev.ryly.deck.ui.common.DragHandle
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.FieldNote
import dev.ryly.deck.ui.common.OptionChips
import dev.ryly.deck.ui.common.ReorderableColumn
import dev.ryly.deck.ui.common.sourceGlyph
import dev.ryly.deck.web.buildLightCardStack
import dev.ryly.deck.web.haEntityCaps
import dev.ryly.deck.web.suggestItems
import dev.ryly.deck.web.withPlugin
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
import dev.ryly.deck.ui.common.SetupNotice
import dev.ryly.deck.protocol.forType
import dev.ryly.deck.ui.common.aiProviderIcon
import dev.ryly.deck.ui.common.badgeGlyph
import dev.ryly.deck.ui.common.defaultBadgeGlyph
import dev.ryly.deck.ui.common.defaultGlyph
import dev.ryly.deck.ui.common.glyph
import dev.ryly.deck.ui.common.glyphName
import dev.ryly.deck.ui.common.hex
import dev.ryly.deck.ui.common.iconOr
import dev.ryly.deck.ui.common.parseHex
import dev.ryly.deck.ui.common.widgetColors
import org.jetbrains.compose.resources.DrawableResource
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
                val seeds = remember { listOf(SEED_SYSTEM, SEED_WHITE) + COLOR_PRESETS }
                BalancedSwatchGrid(seeds, preferredSize = 38.dp, minSize = 36.dp, gap = 8.dp) { seed, swatchSize ->
                    val color = androidx.compose.ui.graphics.Color(if (seed == SEED_SYSTEM) info.systemSeed else seed)
                    Swatch(color, own.seed == seed, size = swatchSize) { set(own.copy(seed = seed)) }
                }
            }
            if (own.seed != SEED_WHITE) {
                Field("Style") { OptionChips(PALETTE_STYLES.map { it to it.replace("TonalSpot", "Tonal") }, own.style) { set(own.copy(style = it)) } }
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

enum class InspectorPage(val title: String) {
    ROOT(""),
    CONTENT("Content"),
    APPEARANCE("Appearance"),
    BEHAVIOR("Behavior"),
}

/** The deck's widget inspector, for the desktop. Visual settings drill down in-place; actions live in ⋮. */
@Composable
fun Inspector(hub: Hub, deck: DeckConn, layout: DeckLayout, w: Widget, st: EditorState, op: (EditOp) -> Unit) {
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val primary = w.visual.primarySource
    fun set(n: Widget) = op(EditOp.Update(n))
    fun place(n: Widget) = op(EditOp.Place(n))
    fun switchView(target: VisualKind) {
        if (target == w.visual.kind) return
        val switched = w.switchVisual(target, layout.cols, layout.rows)
        place(switched)
    }

    var menuOpen by remember(w.id) { mutableStateOf(false) }
    var picking by remember(w.id) { mutableStateOf(false) }
    var pickingBadge by remember(w.id) { mutableStateOf(false) }
    var editingPreset by remember(w.id) { mutableStateOf<Pair<StackItem.Preset, String?>?>(null) }
    var editingItem by remember(w.id) { mutableStateOf<StackItem?>(null) }
    var addingToGroup by remember(w.id) { mutableStateOf<Pair<Boolean, String?>>(false to null) }
    var stackPickHa by remember(w.id) { mutableStateOf<PendingHaPick?>(null) }
    LaunchedEffect(st.pickEntity) {
        val req = st.pickEntity
        if (w.visual is Visual.Stack && req != null && req.first == w.id) {
            st.pickEntity = null
            stackPickHa = req.second
        }
    }

    val ai by hub.ai.state.collectAsState()
    val view = primary?.let { deck.web.states[it.stateKey()] }
    val haCaps: Caps? = (primary as? Source.Ha)?.let { ha ->
        val inst = deck.ha.instance(ha.instance)
        val known = deck.haEntitiesFor(inst?.id).entities.find { it.id == ha.entity }
        if (known != null) haEntityCaps(known) else null
    }
    val shownPage = when (st.inspectorPage) {
        InspectorPage.CONTENT -> if (desktopHasContent(w)) InspectorPage.CONTENT else InspectorPage.ROOT
        InspectorPage.APPEARANCE -> if (desktopHasAppearance(w, haCaps)) InspectorPage.APPEARANCE else InspectorPage.ROOT
        InspectorPage.BEHAVIOR -> if (desktopHasBehavior(w, view, haCaps)) InspectorPage.BEHAVIOR else InspectorPage.ROOT
        InspectorPage.ROOT -> InspectorPage.ROOT
    }
    val canReload = (primary is Source.Web && primary.url.isNotBlank()) ||
        (w.visual is Visual.Picture && (w.visual as Visual.Picture).source.src.startsWith("http", true))

    Column(Modifier.fillMaxSize()) {
        // Header
        Row(
            Modifier.fillMaxWidth().padding(start = if (shownPage == InspectorPage.ROOT) 24.dp else 12.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (shownPage == InspectorPage.ROOT) {
                Text(w.visual.defaultTitle(), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                IconAction(Res.drawable.ic_arrow_back, "Back") { st.inspectorPage = InspectorPage.ROOT }
                Spacer(Modifier.width(4.dp))
                Text(shownPage.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconAction(Res.drawable.ic_close, "Close") { st.selected = null }
        }

        AnimatedContent(
            targetState = shownPage,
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
                        if (w.desktopId == hub.config.pcId) {
                            primary?.setupNeedKey()?.let { key ->
                                hub.setupNeeds.forType(key)?.let { n -> SetupNotice(n, "this desktop") { hub.openSetup(n.id) } }
                            }
                        }
                        if (w.visual !is Visual.Stack) when {
                            w.visual is Visual.Picture -> PictureFields(hub, deck, w, ::set)
                            primary is Source.Desktop && primary.what == DesktopControl.COMMAND -> CommandField(hub, deck, w, primary, ::set)
                            primary is Source.Desktop && primary.what == DesktopControl.KEYS -> KeysFields(w, primary, ::set)
                            primary is Source.Deck && primary.what == DeckControl.POWER -> Field("Action") {
                                Choice(listOf("shutdown" to "Power off", "restart" to "Restart", "sleep" to "Sleep"), primary.arg ?: "shutdown") {
                                    set(w.copy(visual = w.visual.withPrimarySource(primary.copy(arg = it))))
                                }
                            }
                            primary is Source.App -> Field("App") { Text(primary.component.substringBefore('/').ifBlank { "Pick on the deck" }, color = c.onSurfaceVariant) }
                            primary is Source.Obs -> ObsFields(hub, deck, w, primary, ::set)
                            primary is Source.Ai -> AiFields(hub, deck, w, primary, ::set)
                            primary is Source.Ha -> HaFields(hub, deck, layout, w, st, ::set, ::place)
                            primary is Source.Web -> WebFields(hub, deck, w, ::set)
                        }

                        // Unified Stack items editor (drag-to-reorder + 1-level Group support)
                        if (w.visual is Visual.Stack) {
                            val stack = w.visual as Visual.Stack
                            if (!stack.isPureMeters) {
                                Field("Layout") {
                                    Choice(StackAxis.entries.map { it to it.title }, stack.axis) {
                                        set(w.copy(visual = stack.copy(axis = it)))
                                    }
                                }
                            }
                            var expandedGroupId by remember(w.id) { mutableStateOf<String?>(null) }
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text("Items (${stack.items.size})", style = MaterialTheme.typography.titleSmall, color = c.onSurfaceVariant, modifier = Modifier.weight(1f))
                                    stack.primaryTarget?.let { target ->
                                        val catalog = if (target is Source.Ha) deck.haEntitiesFor(deck.ha.instance(target.instance)?.id).entities else emptyList()
                                        val suggested = suggestItems(target, stack.items, catalog, null)
                                        if (suggested.isNotEmpty()) {
                                            TextButton({
                                                val existingGroup = stack.items.filterIsInstance<StackItem.Group>().firstOrNull()
                                                val nextItems = if (existingGroup != null) {
                                                    stack.items.updateStackItem(existingGroup.id) { g ->
                                                        (g as StackItem.Group).copy(items = g.items + suggested)
                                                    }
                                                } else if (stack.items.size == 1 && stack.items.first() is StackItem.Slider) {
                                                    stack.items + StackItem.Group("g:${System.nanoTime()}", StackAxis.COLUMN, suggested)
                                                } else {
                                                    stack.items + suggested
                                                }
                                                set(w.copy(visual = stack.copy(items = nextItems)))
                                            }) { Text("Suggest") }
                                        }
                                    }
                                }
                                ReorderableColumn(
                                    items = stack.items,
                                    itemKey = { it.id },
                                    onMove = { from, to -> set(w.copy(visual = stack.copy(items = stack.items.moveStackItem(from, to)))) },
                                ) { _, item, isDragging, handleMod ->
                                    if (item is StackItem.Group) {
                                        val expanded = expandedGroupId == item.id
                                        DesktopStackGroupCard(
                                            group = item,
                                            expanded = expanded,
                                            isDragging = isDragging,
                                            handleMod = handleMod,
                                            canReorder = stack.items.size > 1,
                                            onToggleExpand = { expandedGroupId = if (expanded) null else item.id },
                                            onAxis = { ax -> set(w.copy(visual = stack.copy(items = stack.items.updateStackItem(item.id) { item.copy(axis = ax) }))) },
                                            onDeleteGroup = { set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(item.id)))) },
                                            onMoveChild = { from, to -> set(w.copy(visual = stack.copy(items = stack.items.moveStackItem(from, to, groupId = item.id)))) },
                                            onEditChild = { child ->
                                                when (child) {
                                                    is StackItem.Preset -> editingPreset = child to item.id
                                                    else -> editingItem = child
                                                }
                                            },
                                            onDeleteChild = { child -> set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(child.id)))) },
                                            onAddChild = { addingToGroup = true to item.id },
                                        )
                                    } else {
                                        DesktopStackItemRow(
                                            item = item,
                                            isDragging = isDragging,
                                            handleMod = handleMod,
                                            canReorder = stack.items.size > 1,
                                            onEdit = {
                                                when (item) {
                                                    is StackItem.Preset -> editingPreset = item to null
                                                    else -> editingItem = item
                                                }
                                            },
                                            onDelete = { set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(item.id)))) },
                                        )
                                    }
                                }
                                FilledTonalButton({ addingToGroup = true to null }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                                    Ico(Res.drawable.ic_add, size = 18.dp); Spacer(Modifier.width(6.dp)); Text("Add item")
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (desktopHasContent(w)) {
                                InspectorNavRow("Content", desktopContentSummary(w)) { st.inspectorPage = InspectorPage.CONTENT }
                            }
                            if (desktopHasAppearance(w, haCaps)) {
                                InspectorNavRow("Appearance", desktopAppearanceSummary(w, view)) { st.inspectorPage = InspectorPage.APPEARANCE }
                            }
                            if (desktopHasBehavior(w, view, haCaps)) {
                                InspectorNavRow("Behavior", desktopBehaviorSummary(deck, w, view, haCaps)) { st.inspectorPage = InspectorPage.BEHAVIOR }
                            }
                        }
                    }

                    InspectorPage.CONTENT -> {
                        when (val v = w.visual) {
                            is Visual.Text -> {
                                LocalText("Text", w.id, v.text, 40) { set(w.copy(visual = v.copy(text = it))) }
                                Field("Size") { Choice(TextSize.entries.map { it to it.title }, v.size) { set(w.copy(visual = v.copy(size = it))) } }
                                Field("Align") { Choice(TextAlignMode.entries.map { it to it.title }, v.align) { set(w.copy(visual = v.copy(align = it))) } }
                            }
                            is Visual.Value -> {
                                if (v.source is Source.Web) {
                                    LocalText("Text", w.id, w.look.label, 40, default = "From the endpoint") { set(w.copy(look = w.look.copy(label = it))) }
                                }
                                Field("Size") { Choice(TextSize.entries.map { it to it.title }, v.size) { set(w.copy(visual = v.copy(size = it))) } }
                                Field("Align") { Choice(TextAlignMode.entries.map { it to it.title }, v.align) { set(w.copy(visual = v.copy(align = it))) } }
                            }
                            is Visual.Clock -> {
                                SwitchLine("Date", v.showDate) { set(w.copy(visual = v.copy(showDate = it))) }
                                SwitchLine("AM/PM", v.showAmPm) { set(w.copy(visual = v.copy(showAmPm = it))) }
                            }
                            else -> {}
                        }

                        if (w.visual.hasLabel) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                SwitchLine("Label", w.look.showLabel) { set(w.copy(look = w.look.copy(showLabel = it))) }
                                if (w.look.showLabel) {
                                    val fallback = if (w.visual is Visual.Stack) null else when (primary) {
                                        is Source.Desktop -> if (primary.what == DesktopControl.COMMAND) hub.config.commands.find { it.id == primary.arg }?.name else null
                                        is Source.Ai -> ai.find(primary.provider, primary.window, primary.account)?.second?.title
                                            ?: primary.fallbackTitle
                                            ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(primary.provider, primary.window)
                                        is Source.Obs -> primary.name ?: primary.scene
                                        is Source.Ha -> "From Home Assistant"
                                        is Source.Web -> "From the endpoint"
                                        else -> null
                                    }
                                    LocalText(null, w.id, w.look.label, 24, default = fallback ?: w.visual.defaultTitle()) {
                                        set(w.copy(look = w.look.copy(label = it)))
                                    }
                                }
                            }
                        }

                        if (w.visual.hasIcon) {
                            val isIconOnly = w.visual is Visual.Icon
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (!isIconOnly) SwitchLine("Icon", w.look.showIcon) { set(w.copy(look = w.look.copy(showIcon = it))) }
                                if (w.look.showIcon || isIconOnly) {
                                    val glyph = w.look.glyph?.takeIf { it in GLYPHS }
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { picking = true }.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(w.iconOr(defaultGlyph(w.withPlugin(deck.plugins))), tint = c.onSurface)
                                        Spacer(Modifier.width(12.dp))
                                        Text(glyph?.let { glyphName(it) } ?: "Default", modifier = Modifier.weight(1f))
                                        if (glyph != null) IconAction(Res.drawable.ic_close, "Reset") { set(w.copy(look = w.look.copy(glyph = null))) }
                                    }
                                }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                SwitchLine("Badge", w.look.showBadge) { set(w.copy(look = w.look.copy(showBadge = it))) }
                                if (w.look.showBadge) {
                                    val badge = w.look.badgeGlyph?.takeIf { it in GLYPHS }
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { pickingBadge = true }.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(w.badgeGlyph ?: defaultBadgeGlyph(w), tint = c.onSurface)
                                        Spacer(Modifier.width(12.dp))
                                        Text(badge?.let { glyphName(it) } ?: "Default", modifier = Modifier.weight(1f))
                                        if (badge != null) IconAction(Res.drawable.ic_close, "Reset") { set(w.copy(look = w.look.copy(badgeGlyph = null))) }
                                    }
                                }
                            }
                        }

                        when (val v = w.visual) {
                            is Visual.Slider -> {
                                val src = v.source
                                SwitchLine("Show value", v.showValue) { set(w.copy(visual = v.copy(showValue = it))) }
                                if (v.showValue && src is Source.Deck && (src.what == DeckControl.BRIGHTNESS || src.what == DeckControl.VOLUME)) {
                                    Field("Value") { Choice(listOf(false to "Percent", true to "Absolute"), v.absoluteValue) { set(w.copy(visual = v.copy(absoluteValue = it))) } }
                                }
                                if (src is Source.Obs && src.what == ObsControl.INPUT) {
                                    SwitchLine("Levels", v.showMeter) { set(w.copy(visual = v.copy(showMeter = it))) }
                                }
                            }
                            is Visual.Meter -> {
                                if (v.source is Source.Ai) {
                                    SwitchLine("Pace", v.showPace) { set(w.copy(visual = v.copy(showPace = it))) }
                                }
                            }
                            is Visual.Stack -> {
                                if (v.hasAiMeters || v.isPureMeters) {
                                    SwitchLine("Pace", v.showPace) { set(w.copy(visual = v.copy(showPace = it))) }
                                }
                            }
                            else -> {}
                        }

                        // Range fields for Web Slider/Meter and HA Meter
                        if ((w.visual is Visual.Slider || w.visual is Visual.Meter) && primary is Source.Web) {
                            Field("Range") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Min", w.id, primary.min?.toString().orEmpty(), 8, default = "0", small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(min = it.toDoubleOrNull()))))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Max", w.id, primary.max?.toString().orEmpty(), 8, default = "100", small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(max = it.toDoubleOrNull()))))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Step", w.id, primary.step?.toString().orEmpty(), 8, small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(step = it.toDoubleOrNull()))))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Unit", w.id, primary.unit.orEmpty(), 8, small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(unit = it.takeIf { s -> s.isNotBlank() }))))
                                        }
                                    }
                                }
                            }
                        } else if (w.visual is Visual.Meter && primary is Source.Ha) {
                            Field("Range") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Min", w.id, primary.min?.toString().orEmpty(), 8, small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(min = it.toDoubleOrNull()))))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Max", w.id, primary.max?.toString().orEmpty(), 8, small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(max = it.toDoubleOrNull()))))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        LocalText("Unit", w.id, primary.unit.orEmpty(), 8, small = true) {
                                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(unit = it.takeIf { s -> s.isNotBlank() }))))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    InspectorPage.APPEARANCE -> {
                        val viewLook = view?.look?.let { ProgressLook.of(it) }
                        val compatible = w.compatibleVisuals(haCaps)
                        if (compatible.size > 1) {
                            Field("Display as") {
                                OptionChips(compatible.map { it to viewSwitchTitle(primary, it) }, w.visual.kind) { picked ->
                                    switchView(picked)
                                }
                            }
                        }
                        when (val v = w.visual) {
                            is Visual.Slider -> {
                                Field("Style") {
                                    OptionChips(SliderLook.entries.map { it to it.title }, v.style) {
                                        set(w.copy(visual = v.copy(style = it)))
                                    }
                                }
                            }
                            is Visual.Stack -> {
                                if (v.isPureMeters) {
                                    Field("Style") {
                                        OptionChips(MetersStyle.entries.map { it to it.title }, v.metersStyle) {
                                            set(w.copy(visual = v.copy(metersStyle = it)))
                                        }
                                    }
                                }
                            }
                            is Visual.Meter -> {
                                val currentLook = v.effectiveStyle(viewLook)
                                val hasGraph = v.source.staticCaps().history
                                val styles = ProgressLook.entries.filter { it != ProgressLook.GRAPH || hasGraph }.map { it to it.title }
                                Field("Style") {
                                    OptionChips(styles, currentLook) { picked ->
                                        set(w.copy(visual = v.copy(style = picked)))
                                    }
                                }
                                if (currentLook == ProgressLook.FILL) {
                                    Field("Fill direction") {
                                        Choice(listOf(FillDir.UP to "Up", FillDir.DOWN to "Down", FillDir.RIGHT to "Right", FillDir.LEFT to "Left"), v.effectiveFillDir()) {
                                            set(w.copy(visual = v.copy(fillDir = it)))
                                        }
                                    }
                                    Field("Fill edge") {
                                        Choice(listOf(false to "Flat", true to "Wave"), v.wave) {
                                            set(w.copy(visual = v.copy(wave = it)))
                                        }
                                    }
                                }
                            }
                            else -> {}
                        }
                        if (w.visual.hasColor) {
                            val isWebLike = primary?.isWebLike == true
                            val isHa = primary is Source.Ha
                            Field("Color") {
                                Column {
                                    if (isWebLike) {
                                        Choice(listOf(true to if (isHa) "Auto" else "Endpoint", false to "Own"), w.look.color == AUTO_COLOR) {
                                            set(w.copy(look = w.look.copy(color = if (it) AUTO_COLOR else "primary")))
                                        }
                                        Spacer(Modifier.height(14.dp))
                                    }
                                    if (w.look.color != AUTO_COLOR || !isWebLike) {
                                        val toned = w.visual.supportsTone(viewLook)
                                        val colors = remember { ROLE_COLORS + COLOR_PRESETS.map { hex(it) } }
                                        BalancedSwatchGrid(colors, preferredSize = 38.dp, minSize = 36.dp, gap = 8.dp) { key, swatchSize ->
                                            val ac = widgetColors(key)
                                            val dim = toned && w.tone == Tone.DIM
                                            Swatch(if (dim) ac.container else ac.fill, key == w.look.color, if (dim) ac.onContainer else ac.onFill, size = swatchSize, dot = dim) {
                                                set(w.copy(look = w.look.copy(color = key)))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (w.visual.supportsTone(viewLook)) {
                            val isWebLike = primary?.isWebLike == true
                            val isHa = primary is Source.Ha
                            Field("Tone") {
                                if (isWebLike) {
                                    Choice(listOf(null to if (isHa) "Auto" else "Endpoint", Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.look.tone) {
                                        set(w.copy(look = w.look.copy(tone = it)))
                                    }
                                } else {
                                    Choice(listOf(Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.tone) {
                                        set(w.copy(look = w.look.copy(tone = it)))
                                    }
                                }
                            }
                        }
                        if (w.visual.hasShape) {
                            val toggle = w.visual as? Visual.Toggle
                            Field("Shape") { ShapePicker(SHAPE_COUNT, w.look.shape, widgetColors(w.look.color).container) { set(w.copy(look = w.look.copy(shape = it))) } }
                            if (toggle != null) {
                                val different = toggle.shapeOn != null && toggle.shapeOn != w.look.shape
                                SwitchLine("Different shape when on", different) { on ->
                                    set(w.copy(visual = toggle.copy(shapeOn = if (on) (w.look.shape + 1) % SHAPE_COUNT else null)))
                                }
                                if (different) {
                                    Field("Shape when on") {
                                        ShapePicker(SHAPE_COUNT, toggle.shapeOn ?: w.look.shape, widgetColors(w.look.color).fill) {
                                            set(w.copy(visual = toggle.copy(shapeOn = if (it == w.look.shape) null else it)))
                                        }
                                    }
                                }
                            }
                        }
                    }

                    InspectorPage.BEHAVIOR -> {
                        val slider = w.visual as? Visual.Slider
                        val caps = haCaps ?: primary?.staticCaps()
                        val supportsIconTap = slider != null && (caps?.toggle != null || (primary is Source.Web && (primary.onIconPress != null || view?.onIconPress != null)))
                        if (supportsIconTap && slider != null) {
                            SwitchLine("Tap icon", slider.iconTap != IconTapMode.OFF) { on ->
                                set(w.copy(visual = slider.copy(iconTap = if (on) IconTapMode.AUTO else IconTapMode.OFF)))
                            }
                        }
                        if (w.visual.canConfirm) {
                            val resolved = w.withPlugin(deck.plugins)
                            val defConfirm = (resolved.visual.primarySource as? Source.Web)?.defaultConfirm == true || view?.confirm == true
                            val currentConfirm = w.confirms(defConfirm)
                            SwitchLine("Confirm taps", currentConfirm) { on ->
                                val nextVal = if (on == defConfirm) null else on
                                val nextVisual = when (val v = w.visual) {
                                    is Visual.Button -> v.copy(confirm = nextVal)
                                    is Visual.Toggle -> v.copy(confirm = nextVal)
                                    else -> v
                                }
                                set(w.copy(visual = nextVisual))
                            }
                        }
                        if (primary is Source.Desktop && primary.what == DesktopControl.KEYS && primary.mode != "text") {
                            SwitchLine("Hold while pressed", primary.hold) {
                                set(w.copy(visual = w.visual.withPrimarySource(primary.copy(hold = it))))
                            }
                        }
                        if (primary is Source.Ha && w.visual !is Visual.Stack) {
                            HaAdvancedRow(w, ::set)
                        }
                    }
                }
            }
        }
    }

    if (picking) GlyphPicker(w.look.glyph, onDismiss = { picking = false }) { set(w.copy(look = w.look.copy(glyph = it))); picking = false }
    if (pickingBadge) GlyphPicker(w.look.badgeGlyph, onDismiss = { pickingBadge = false }) { set(w.copy(look = w.look.copy(badgeGlyph = it))); pickingBadge = false }

    editingPreset?.let { (preset, groupId) ->
        val stack = w.visual as? Visual.Stack
        if (stack != null) {
            val target = preset.target ?: stack.primaryTarget
            val currentLive = target?.let { t -> deck.web.states[t.stateKey()]?.toLiveState(t, online = true) }
            val isExisting = stack.leafItems.any { it.id == preset.id }
            PresetEditorDialog(
                initial = preset,
                target = target,
                currentLive = currentLive,
                onDismiss = { editingPreset = null },
                onSave = { updated ->
                    val nextItems = if (isExisting) stack.items.updateStackItem(updated.id) { updated }
                    else stack.items.addStackItem(updated, groupId)
                    set(w.copy(visual = stack.copy(items = nextItems)))
                    editingPreset = null
                },
                onDelete = if (isExisting) {
                    {
                        set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(preset.id))))
                        editingPreset = null
                    }
                } else null,
            )
        }
    }

    editingItem?.let { item ->
        val stack = w.visual as? Visual.Stack
        if (stack != null) {
            StackItemEditorDialog(
                item = item,
                onDismiss = { editingItem = null },
                onSave = { updated ->
                    set(w.copy(visual = stack.copy(items = stack.items.updateStackItem(item.id) { updated })))
                    editingItem = null
                },
                onDelete = {
                    set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(item.id))))
                    editingItem = null
                },
            )
        }
    }

    if (addingToGroup.first) {
        val groupId = addingToGroup.second
        val stack = w.visual as? Visual.Stack
        AddCompositeItemDialog(
            hub = hub,
            deck = deck,
            w = w,
            groupId = groupId,
            onDismiss = { addingToGroup = false to null },
            onAddItem = { item ->
                if (stack != null) set(w.copy(visual = stack.copy(items = stack.items.addStackItem(item, groupId))))
            },
            onNewPreset = if (stack?.primaryTarget != null) {
                { editingPreset = StackItem.Preset(id = "p:${System.nanoTime()}") to groupId }
            } else null,
        )
    }

    stackPickHa?.let { req ->
        if (w.visual is Visual.Stack) {
            HaEntityPickerDialog(
                hub = hub,
                deck = deck,
                domainFilter = req.domainFilter,
                onDismiss = { stackPickHa = null },
            ) { instanceId, e ->
                val src = Source.Ha(instance = instanceId, entity = e.id)
                val catalog = deck.haEntitiesFor(instanceId).entities
                set(w.copy(visual = buildLightCardStack(src, catalog, null), look = w.look.copy(showLabel = false)))
                stackPickHa = null
            }
        }
    }
}

@Composable
private fun DesktopStackItemRow(
    item: StackItem,
    isDragging: Boolean,
    handleMod: Modifier,
    canReorder: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val title = item.displayTitle()
    val sub = when (item) {
        is StackItem.Slider -> "Slider · ${item.style.title}"
        is StackItem.Button -> "Button · ${item.op.title}"
        is StackItem.Meter -> "Meter"
        is StackItem.Preset -> listOfNotNull(
            if (item.off) "Off" else null,
            item.level?.let { "${(it * 100f).roundToInt()}%" },
            item.kelvin?.let { "${it}K" },
            item.rgb,
        ).joinToString(" · ")
        is StackItem.Group -> "${item.items.size} items"
    }
    val dotColor = (item as? StackItem.Preset)?.let { p ->
        val h = p.rgb ?: p.kelvin?.let { kelvinToHex(it) }
        h?.let { parseHex(it) }?.let { androidx.compose.ui.graphics.Color(it) }
    }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(if (isDragging) c.secondaryContainer else c.surfaceContainerHigh)
            .clickable(onClick = onEdit).padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DragHandle(handleMod, enabled = canReorder)
        if (dotColor != null) {
            Box(Modifier.size(16.dp).clip(CircleShape).background(dotColor).border(1.dp, c.outlineVariant, CircleShape))
            Spacer(Modifier.width(10.dp))
        } else {
            val icon = when (item) {
                is StackItem.Slider -> sourceGlyph(item.source)
                is StackItem.Button -> sourceGlyph(item.source)
                is StackItem.Meter -> sourceGlyph(item.source)
                is StackItem.Preset -> Res.drawable.ic_g_lightbulb.glyph
                is StackItem.Group -> Res.drawable.ic_grid_view.glyph
            }
            Ico(icon, tint = c.onSurfaceVariant, size = 18.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty() && sub != title) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        IconAction(Res.drawable.ic_delete, "Remove", onClick = onDelete)
    }
}

@Composable
private fun DesktopStackGroupCard(
    group: StackItem.Group,
    expanded: Boolean,
    isDragging: Boolean,
    handleMod: Modifier,
    canReorder: Boolean,
    onToggleExpand: () -> Unit,
    onAxis: (StackAxis) -> Unit,
    onDeleteGroup: () -> Unit,
    onMoveChild: (Int, Int) -> Unit,
    onEditChild: (StackItem) -> Unit,
    onDeleteChild: (StackItem) -> Unit,
    onAddChild: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(if (isDragging) c.secondaryContainer else c.surfaceContainerHigh)
            .padding(bottom = if (expanded) 10.dp else 0.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onToggleExpand).padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DragHandle(handleMod, enabled = canReorder)
            Ico(Res.drawable.ic_grid_view, tint = c.primary, size = 18.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Group · ${group.axis.title}", style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Text(
                    if (group.items.isEmpty()) "Empty group" else group.items.joinToString(" · ") { it.displayTitle() },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Ico(if (expanded) Res.drawable.ic_g_expand_less else Res.drawable.ic_g_expand_more, tint = c.onSurfaceVariant, size = 18.dp)
            IconAction(Res.drawable.ic_delete, "Remove", onClick = onDeleteGroup)
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(StackAxis.entries.map { it to it.title }, group.axis, onAxis)
                ReorderableColumn(
                    items = group.items,
                    itemKey = { it.id },
                    onMove = onMoveChild,
                    spacing = 6.dp,
                ) { _, child, childDrag, childHandle ->
                    DesktopStackItemRow(
                        item = child,
                        isDragging = childDrag,
                        handleMod = childHandle,
                        canReorder = group.items.size > 1,
                        onEdit = { onEditChild(child) },
                        onDelete = { onDeleteChild(child) },
                    )
                }
                FilledTonalButton(onAddChild, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Ico(Res.drawable.ic_add, size = 16.dp); Spacer(Modifier.width(6.dp)); Text("Add to group")
                }
            }
        }
    }
}

private fun desktopHasContent(w: Widget): Boolean {
    val v = w.visual
    val primary = v.primarySource
    return v is Visual.Text || v is Visual.Value || v is Visual.Clock ||
        v.hasLabel || v.hasIcon || v is Visual.Slider || v is Visual.Meter || v is Visual.Stack ||
        primary is Source.Ai
}

private fun desktopHasAppearance(w: Widget, haCaps: Caps?): Boolean {
    val v = w.visual
    return v.hasColor || v.hasShape || v is Visual.Slider || v is Visual.Meter || v is Visual.Stack ||
        w.compatibleVisuals(haCaps).size > 1
}

private fun desktopHasBehavior(w: Widget, view: dev.ryly.deck.web.ViewState?, haCaps: Caps?): Boolean {
    val primary = w.visual.primarySource
    val caps = haCaps ?: primary?.staticCaps()
    val iconTap = w.visual is Visual.Slider && (caps?.toggle != null || (primary is Source.Web && (primary.onIconPress != null || view?.onIconPress != null)))
    val keysHold = primary is Source.Desktop && primary.what == DesktopControl.KEYS && primary.mode != "text"
    return iconTap || w.visual.canConfirm || keysHold || (primary is Source.Ha && w.visual !is Visual.Stack)
}

private fun desktopContentSummary(w: Widget): String {
    val v = w.visual
    val parts = mutableListOf<String>()
    if (v is Visual.Clock) {
        if (v.showDate) parts += "Date"
        if (v.showAmPm) parts += "AM/PM"
        return parts.ifEmpty { listOf("Time only") }.joinToString(" · ")
    }
    if (v.hasLabel && w.look.showLabel) parts += "Label"
    if (v.hasIcon && w.look.showIcon) parts += "Icon"
    if (v.hasIcon && w.look.showBadge) parts += "Badge"
    if (v is Visual.Slider && v.showValue) parts += "Value"
    if (v is Visual.Slider && v.source is Source.Obs && v.showMeter) parts += "Levels"
    if (v is Visual.Meter && v.source is Source.Ai && v.showPace) parts += "Pace"
    if (v is Visual.Stack && (v.hasAiMeters || v.isPureMeters) && v.showPace) parts += "Pace"
    return parts.ifEmpty { listOf("Minimal") }.joinToString(" · ")
}

private fun desktopAppearanceSummary(w: Widget, view: dev.ryly.deck.web.ViewState?): String {
    val v = w.visual
    val viewLook = view?.look?.let { ProgressLook.of(it) }
    val parts = mutableListOf<String>()
    when (v) {
        is Visual.Slider -> parts += v.style.title
        is Visual.Meter -> parts += v.effectiveStyle(viewLook).title
        is Visual.Stack -> parts += if (v.isPureMeters) v.metersStyle.title else v.axis.title
        else -> {}
    }
    val primary = v.primarySource
    val isWebLike = primary?.isWebLike == true
    val isHa = primary is Source.Ha
    if (v.supportsTone(viewLook)) {
        val toneLabel = if (isWebLike && w.look.tone == null) (if (isHa) "Auto" else "Endpoint") else w.tone.title
        parts += toneLabel
    }
    if (v.hasColor) {
        parts += when {
            isWebLike && w.look.color == AUTO_COLOR -> if (isHa) "Auto" else "Endpoint"
            w.look.color.startsWith("#") -> "Custom"
            else -> w.look.color.replaceFirstChar { it.uppercase() }
        }
    }
    return parts.joinToString(" · ")
}

private fun desktopBehaviorSummary(deck: DeckConn, w: Widget, view: dev.ryly.deck.web.ViewState?, haCaps: Caps?): String {
    val primary = w.visual.primarySource
    val caps = haCaps ?: primary?.staticCaps()
    val parts = mutableListOf<String>()
    val slider = w.visual as? Visual.Slider
    val supportsIconTap = slider != null && (caps?.toggle != null || (primary is Source.Web && (primary.onIconPress != null || view?.onIconPress != null)))
    if (supportsIconTap && slider?.iconTap != IconTapMode.OFF) parts += "Tap icon"
    if (w.visual.canConfirm) {
        val resolved = w.withPlugin(deck.plugins)
        val defConfirm = (resolved.visual.primarySource as? Source.Web)?.defaultConfirm == true || view?.confirm == true
        if (w.confirms(defConfirm)) parts += "Confirm taps"
    }
    if (primary is Source.Desktop && primary.what == DesktopControl.KEYS && primary.mode != "text" && primary.hold) parts += "Hold"
    if (primary is Source.Ha && (primary.service != null || primary.template != null)) parts += "Advanced"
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
private fun otherDesktop(hub: Hub, w: Widget) = w.desktopId != null && w.desktopId != hub.config.pcId

@Composable
private fun OtherDesktopNote(deck: DeckConn, w: Widget) {
    val other = deck.info?.desktops?.find { it.id == w.desktopId }?.name
    Text("Set up on ${other ?: "that desktop"} or the deck", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** What an OBS widget acts on, picked from this desktop's OBS. */
@Composable
private fun ObsFields(hub: Hub, deck: DeckConn, w: Widget, src: Source.Obs, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { OtherDesktopNote(deck, w); return }
    val nav = LocalAppNav.current
    val obs by hub.obs.state.collectAsState()
    val problem by hub.obs.problem.collectAsState()
    fun updateSrc(next: Source.Obs) = set(w.copy(visual = w.visual.withPrimarySource(next)))
    when (src.what) {
        ObsControl.SCENE -> Field("Scene") {
            PickMenu(Res.drawable.ic_g_slideshow, src.scene, obs.scenes.map { it.name }) { updateSrc(src.copy(scene = it)) }
        }
        ObsControl.SOURCE -> {
            Field("Scene") {
                PickMenu(Res.drawable.ic_g_slideshow, src.scene, obs.scenes.map { it.name }) { n ->
                    val keep = obs.source(n, src.name) != null
                    updateSrc(src.copy(scene = n, name = if (keep) src.name else null))
                }
            }
            src.scene?.let { sc ->
                Field("Source") {
                    PickMenu(Res.drawable.ic_g_layers, src.name, obs.scenes.find { it.name == sc }?.sources?.map { it.name }.orEmpty()) {
                        updateSrc(src.copy(name = it))
                    }
                }
            }
        }
        ObsControl.INPUT -> {
            Field("Input") {
                PickMenu(Res.drawable.ic_g_graphic_eq, src.name, obs.inputs.map { it.name }) { updateSrc(src.copy(name = it)) }
            }
        }
        ObsControl.TIMER -> Field("Shows") {
            Choice(dev.ryly.deck.protocol.ObsTimer.entries.map { it to it.title }, dev.ryly.deck.protocol.ObsTimer.of(src.of)) {
                updateSrc(src.copy(of = it.key))
            }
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

/** Which limit a single AI usage widget shows, picked from this desktop's hub in a popup. */
@Composable
private fun AiFields(hub: Hub, deck: DeckConn, w: Widget, src: Source.Ai, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { OtherDesktopNote(deck, w); return }
    val nav = LocalAppNav.current
    val ai by hub.ai.state.collectAsState()
    val c = MaterialTheme.colorScheme
    var picking by remember(w.id) { mutableStateOf(false) }
    fun updateSrc(next: Source.Ai) = set(w.copy(visual = w.visual.withPrimarySource(next)))
    val current = ai.find(src.provider, src.window, src.account)?.second?.title
        ?: src.fallbackTitle
        ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(src.provider, src.window)
    Field("Limit") {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                .clickable { picking = true }.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Ico(aiProviderIcon(src.provider), tint = c.onSurface)
            Spacer(Modifier.width(12.dp))
            Text(current ?: "Choose", modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant)
        }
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
        AiLimitPickerDialog(ai, src, problem, onDismiss = { picking = false }) { provider, winId, acct, title ->
            updateSrc(src.copy(provider = provider, window = winId, account = acct, fallbackTitle = title))
            picking = false
        }
    }
}

@Composable
private fun AiLimitPickerDialog(
    ai: dev.ryly.deck.protocol.AiState,
    src: Source.Ai,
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
    val left = true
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
                                val sel = src.provider == a.provider && src.window == win.id && (src.account == null || src.account == a.email)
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
private fun CommandField(hub: Hub, deck: DeckConn, w: Widget, src: Source.Desktop, set: (Widget) -> Unit) {
    if (otherDesktop(hub, w)) { Field("Command") { OtherDesktopNote(deck, w) }; return }
    val commands = hub.config.commands
    val current = commands.find { it.id == src.arg }
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<CommandDto?>(null) }
    fun setCmd(id: String) = set(w.copy(visual = w.visual.withPrimarySource(src.copy(arg = id))))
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
                        DropdownMenuItem({ Text(cmd.name) }, { setCmd(cmd.id); open = false }, leadingIcon = { Ico(Res.drawable.ic_g_terminal) })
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
            setCmd(saved.id)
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
private fun KeysFields(w: Widget, src: Source.Desktop, set: (Widget) -> Unit) {
    val text = src.mode == "text"
    fun updateSrc(next: Source.Desktop) = set(w.copy(visual = w.visual.withPrimarySource(next)))
    Field("Sends") { Choice(listOf(false to "Shortcut", true to "Text"), text) { updateSrc(src.copy(mode = if (it) "text" else null)) } }
    if (text) {
        LocalText("Text", w.id, src.arg.orEmpty(), 2000, singleLine = false) { updateSrc(src.copy(arg = it.ifEmpty { null })) }
    } else {
        Field("Shortcut") { KeyRecorder(src.arg) { updateSrc(src.copy(arg = it)) } }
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

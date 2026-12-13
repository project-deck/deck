package dev.ryly.deck.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.AUTO_COLOR
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.FillDir
import dev.ryly.deck.data.IconTapMode
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.PictureFit
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.TextAlignMode
import dev.ryly.deck.data.TextSize
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.canConfirm
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.displayTitle
import dev.ryly.deck.data.effectiveFillDir
import dev.ryly.deck.data.effectiveStyle
import dev.ryly.deck.data.hasColor
import dev.ryly.deck.data.hasIcon
import dev.ryly.deck.data.hasLabel
import dev.ryly.deck.data.hasShape
import dev.ryly.deck.data.isRemote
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
import dev.ryly.deck.data.updateStackItem
import dev.ryly.deck.data.viewSwitchTitle
import dev.ryly.deck.data.withDesktop
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.ObsTimer
import dev.ryly.deck.protocol.forType
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import dev.ryly.deck.web.ImageStore
import dev.ryly.deck.web.suggestItems
import dev.ryly.deck.web.withPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.roundToInt

internal enum class SidebarPage(val title: String, val sticky: Boolean = false) {
    ROOT(""),
    CONTENT("Content", sticky = true),
    APPEARANCE("Appearance", sticky = true),
    BEHAVIOR("Behavior", sticky = true),
    COMMAND("Command"),
    OBS_SCENE("Scene"),
    OBS_SOURCE("Source"),
    OBS_INPUT("Input"),
}

@Composable
internal fun WidgetSidebar(
    vm: MainViewModel,
    initial: Widget,
    left: Boolean,
    page: SidebarPage,
    pageOwner: Long?,
    onPageChange: (SidebarPage) -> Unit,
) {
    val w = vm.layout.widgets.find { it.id == initial.id } ?: initial
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    fun set(n: Widget) = vm.updateWidget(n)

    var menuOpen by remember(w.id) { mutableStateOf(false) }

    val primary = w.visual.primarySource
    val view = primary?.let { vm.web.views[it.stateKey()] }
    val haCaps = (primary as? Source.Ha)?.let { vm.web.ha.capsOf(it) }
    val selected = vm.editingWidget == w.id
    val requestedPage = when (page) {
        SidebarPage.CONTENT -> if (hasContentSection(w)) SidebarPage.CONTENT else SidebarPage.ROOT
        SidebarPage.APPEARANCE -> if (hasAppearanceSection(w, haCaps)) SidebarPage.APPEARANCE else SidebarPage.ROOT
        SidebarPage.BEHAVIOR -> if (hasBehaviorSection(w, view, haCaps)) SidebarPage.BEHAVIOR else SidebarPage.ROOT
        SidebarPage.ROOT -> SidebarPage.ROOT
        else -> if (pageOwner == w.id) page else SidebarPage.ROOT
    }
    var frozenPage by remember { mutableStateOf(requestedPage) }
    val shownPage = if (selected) requestedPage else frozenPage
    if (selected) SideEffect { frozenPage = requestedPage }

    BackHandler(enabled = selected && shownPage != SidebarPage.ROOT) { onPageChange(SidebarPage.ROOT) }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissPx = with(density) { 110.dp.toPx() }
    val drag = remember(w.id) { Animatable(0f) }
    LaunchedEffect(selected) { if (selected && drag.value != 0f) drag.animateTo(0f, spring(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.5f)) }
    fun clamp(x: Float) = if (left) x.coerceAtMost(0f) else x.coerceAtLeast(0f)
    val outward = if (left) -1f else 1f
    val shape = RoundedCornerShape(32.dp)

    val canReload = w.sources().any { (it is Source.Web && it.url.isNotBlank()) || (it is Source.Picture && it.src.startsWith("http", true)) }

    Box(
        Modifier
            .fillMaxHeight()
            .width(400.dp)
            .padding(16.dp)
            .offset { IntOffset(drag.value.roundToInt(), 0) }
            .draggable(
                rememberDraggableState { dx -> scope.launch { drag.snapTo(clamp(drag.value + dx)) } },
                Orientation.Horizontal,
                onDragStopped = { velocity ->
                    if (drag.value * outward > dismissPx || velocity * outward > 1200f) {
                        vm.editingWidget = null
                    } else {
                        drag.animateTo(0f, spring(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.5f), initialVelocity = velocity)
                    }
                },
            )
            .dropShadow(shape, Shadow(radius = 28.dp, color = Color.Black.copy(alpha = 0.7f), spread = 2.dp))
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Surface(Modifier.fillMaxSize(), shape = shape, color = c.surfaceContainer) {
            Column(Modifier.fillMaxSize()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (shownPage == SidebarPage.ROOT) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Ico(defaultGlyph(w), tint = c.onSecondaryContainer, size = 22.dp) }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            w.visual.defaultTitle(),
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            IconButton({ menuOpen = true }, IconButtonDefaults.shapes(), modifier = Modifier.noFocus()) {
                                Ico(Res.drawable.ic_more_vert)
                            }
                            DropdownMenu(
                                menuOpen,
                                { menuOpen = false },
                                shape = RoundedCornerShape(20.dp),
                                containerColor = c.surfaceContainerHighest,
                                shadowElevation = 8.dp,
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Duplicate") },
                                    leadingIcon = { Ico(Res.drawable.ic_g_content_copy) },
                                    onClick = { menuOpen = false; vm.duplicateWidget(w.id) },
                                )
                                if (canReload) {
                                    DropdownMenuItem(
                                        text = { Text("Reload") },
                                        leadingIcon = { Ico(Res.drawable.ic_g_refresh) },
                                        onClick = { menuOpen = false; vm.web.refresh(w) },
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
                                    onClick = { menuOpen = false; vm.removeWidget(w.id) },
                                )
                            }
                        }
                    } else {
                        IconButton({ onPageChange(SidebarPage.ROOT) }, IconButtonDefaults.shapes(), modifier = Modifier.noFocus()) {
                            Ico(Res.drawable.ic_arrow_back)
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            shownPage.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    IconButton({ vm.editingWidget = null }, IconButtonDefaults.shapes(), modifier = Modifier.noFocus()) {
                        Ico(Res.drawable.ic_close)
                    }
                }

                AnimatedContent(
                    targetState = shownPage,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val forward = targetState != SidebarPage.ROOT
                        val slideIn = slideInHorizontally(motion.defaultEffectsSpec()) { if (forward) it / 3 else -it / 3 }
                        val slideOut = slideOutHorizontally(motion.fastEffectsSpec()) { if (forward) -it / 3 else it / 3 }
                        (slideIn + fadeIn(motion.defaultEffectsSpec())) togetherWith (slideOut + fadeOut(motion.fastEffectsSpec()))
                    },
                    label = "inspectorPage",
                ) { current ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        when (current) {
                            SidebarPage.ROOT -> RootPage(vm, w, view, haCaps, ::set, onPageChange)
                            SidebarPage.CONTENT -> ContentPage(vm, w, ::set)
                            SidebarPage.APPEARANCE -> AppearancePage(vm, w, view, haCaps, ::set)
                            SidebarPage.BEHAVIOR -> BehaviorPage(w, view, haCaps, ::set)
                            SidebarPage.COMMAND -> CommandPickerPage(vm, w, ::set) { onPageChange(SidebarPage.ROOT) }
                            SidebarPage.OBS_SCENE -> ObsScenePickerPage(vm, w, ::set) { onPageChange(SidebarPage.ROOT) }
                            SidebarPage.OBS_SOURCE -> ObsSourcePickerPage(vm, w, ::set) { onPageChange(SidebarPage.ROOT) }
                            SidebarPage.OBS_INPUT -> ObsInputPickerPage(vm, w, ::set) { onPageChange(SidebarPage.ROOT) }
                        }
                    }
                }
            }
        }
    }
}

private fun hasContentSection(w: Widget): Boolean =
    w.visual.hasLabel || w.visual.hasIcon || w.visual is Visual.Text || w.visual is Visual.Clock

private fun hasAppearanceSection(w: Widget, haCaps: dev.ryly.deck.data.Caps?): Boolean =
    w.visual.hasColor || w.visual.hasShape || w.visual is Visual.Slider || w.visual is Visual.Meter ||
        w.visual is Visual.Stack || w.visual is Visual.Text ||
        w.visual is Visual.Value || w.compatibleVisuals(haCaps).isNotEmpty()

private fun hasBehaviorSection(w: Widget, view: dev.ryly.deck.web.ViewState?, haCaps: dev.ryly.deck.data.Caps?): Boolean {
    val v = w.visual
    val primary = v.primarySource
    val caps = haCaps ?: primary?.staticCaps()
    return when (v) {
        is Visual.Slider -> caps?.hasIconTap == true || view?.onIconPress != null || caps?.audioMeter == true
        is Visual.Meter -> caps?.history == true
        is Visual.Stack -> v.hasAiMeters || v.isPureMeters
        else -> v.canConfirm || (view?.onIconPress != null)
    }
}

@Composable
private fun RootPage(
    vm: MainViewModel,
    w: Widget,
    view: dev.ryly.deck.web.ViewState?,
    haCaps: dev.ryly.deck.data.Caps?,
    set: (Widget) -> Unit,
    navigate: (SidebarPage) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val primary = w.visual.primarySource

    // Setup notice if desktop needs permission/tool.
    primary?.setupNeedKey()?.let { needKey ->
        vm.link.pc(w.desktopId)?.takeIf { it.status == LinkStatus.ONLINE }?.let { conn ->
            conn.setup.forType(needKey)?.let { need ->
                SetupNotice(need, conn.pc.name) { vm.link.openSetup(conn.pc.id, need.id) }
            }
        }
    }

    // Desktop selector for remote widgets when multiple desktops are paired.
    if (primary?.isRemote == true && vm.link.pcs.size > 1) {
        FieldLabel("Desktop")
        OptionChips(
            options = vm.link.pcs.map { it.pc.id to it.pc.name },
            selected = w.desktopId ?: vm.link.pcs.first().pc.id,
            onPick = { set(w.copy(visual = w.visual.withDesktop(it))) },
        )
    }

    // Source / Target specific controls (skipped for Visual.Stack, whose items list IS its sources).
    if (w.visual !is Visual.Stack) when (primary) {
        is Source.Deck -> if (primary.what == DeckControl.POWER) {
            FieldLabel("Action")
            Choice(
                options = listOf("shutdown" to "Power off", "restart" to "Restart", "sleep" to "Sleep"),
                selected = primary.arg ?: "shutdown",
                onSelect = { set(w.copy(visual = w.visual.withPrimarySource(primary.copy(arg = it)))) },
            )
        }
        is Source.App -> {
            FieldLabel("App")
            val app = widgetApp(vm, w)
            PickerButton(
                title = app?.label ?: "Choose app",
                isDefault = false,
                onClick = { vm.panel = Panel.PickApp(w.id) },
            ) {
                if (app != null) Box(Modifier.size(30.dp).clip(RoundedCornerShape(8.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                else Ico(Res.drawable.ic_add, tint = c.onSurface)
            }
        }
        is Source.Desktop -> when (primary.what) {
            DesktopControl.COMMAND -> {
                FieldLabel("Command")
                val cmdName = vm.link.pc(primary.desk)?.commands?.find { it.id == primary.arg }?.name
                NavRow(Res.drawable.ic_g_terminal, "Command", cmdName ?: "Choose command") { navigate(SidebarPage.COMMAND) }
            }
            DesktopControl.KEYS -> {
                FieldLabel("Mode")
                val textMode = primary.mode == "text"
                Choice(
                    options = listOf(false to "Shortcut", true to "Type text"),
                    selected = textMode,
                    onSelect = { set(w.copy(visual = w.visual.withPrimarySource(primary.copy(mode = if (it) "text" else null)))) },
                )
                FieldLabel(if (textMode) "Text" else "Keys")
                var input by remember(w.id, textMode) { mutableStateOf(primary.arg.orEmpty()) }
                KeyboardField(if (textMode) "Text" else "Keys") {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            val trimmed = it.take(if (textMode) 200 else 60)
                            input = trimmed
                            val value = if (textMode) trimmed else KeyNames.normalize(trimmed) ?: trimmed
                            set(w.copy(visual = w.visual.withPrimarySource(primary.copy(arg = value))))
                        },
                        placeholder = { Text(if (textMode) "Hello world" else "ctrl+shift+m") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (!textMode) {
                    SidebarToggle("Hold while pressed", primary.hold) {
                        set(w.copy(visual = w.visual.withPrimarySource(primary.copy(hold = it))))
                    }
                }
            }
            else -> {}
        }
        is Source.Obs -> {
            val obs = vm.link.pc(primary.desk)?.obs ?: ObsState()
            when (primary.what) {
                ObsControl.SCENE -> {
                    FieldLabel("Scene")
                    NavRow(Res.drawable.ic_g_slideshow, "Scene", primary.scene ?: "Choose scene") { navigate(SidebarPage.OBS_SCENE) }
                }
                ObsControl.SOURCE -> {
                    FieldLabel("Source")
                    NavRow(Res.drawable.ic_visibility, "Source", primary.name?.let { "${primary.scene.orEmpty()} · $it" } ?: "Choose source") { navigate(SidebarPage.OBS_SOURCE) }
                }
                ObsControl.INPUT -> {
                    FieldLabel("Audio input")
                    NavRow(Res.drawable.ic_g_graphic_eq, "Input", primary.name ?: "Choose input") { navigate(SidebarPage.OBS_INPUT) }
                }
                ObsControl.TIMER -> {
                    FieldLabel("Show")
                    Choice(
                        options = ObsTimer.entries.map { it.key to it.title },
                        selected = ObsTimer.of(primary.of).key,
                        onSelect = { set(w.copy(visual = w.visual.withPrimarySource(primary.copy(of = it)))) },
                    )
                }
                else -> {}
            }
            if (!obs.connected) {
                Text("OBS isn't connected on this desktop.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
        is Source.Ai -> {
            FieldLabel("Limit")
            PickerButton(
                title = primary.defaultTitle(),
                isDefault = false,
                onClick = { vm.panel = Panel.PickAiLimit(w.id) },
            ) { Ico(aiProviderIcon(primary.provider), tint = c.onSurface) }
        }
        is Source.Ha -> {
            FieldLabel("Entity")
            HaEntityField(vm, w, primary)
        }
        is Source.Picture -> {
            val ctx = LocalContext.current
            val scope = rememberCoroutineScope()
            val pickMedia = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                if (uri != null) {
                    scope.launch(Dispatchers.IO) {
                        val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
                        if (bytes != null && bytes.size <= ImageStore.MAX_IMAGE_BYTES) vm.setPicture(w.id, bytes)
                    }
                }
            }
            FieldLabel("Image")
            PickerButton(
                title = if (primary.src.isBlank()) "Choose photo" else "Change photo",
                isDefault = false,
                onClick = { pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            ) { Ico(Res.drawable.ic_g_image, tint = c.onSurface) }
            val pic = w.visual as? Visual.Picture
            if (pic != null) {
                FieldLabel("Fit")
                Choice(
                    options = PictureFit.entries.map { it to it.title },
                    selected = pic.fit,
                    onSelect = { set(w.copy(visual = pic.copy(fit = it))) },
                )
            }
        }
        is Source.Web -> {
            val pw = dev.ryly.deck.web.pluginEntry(primary, vm.plugins.all)
            if (pw != null && pw.options.isNotEmpty()) {
                FieldLabel("Plugin options")
                pw.options.forEach { opt ->
                    var cur by remember(w.id, opt.key) { mutableStateOf(primary.options[opt.key] ?: opt.default.orEmpty()) }
                    KeyboardField(opt.title) {
                        OutlinedTextField(
                            value = cur,
                            onValueChange = {
                                cur = it
                                set(w.copy(visual = w.visual.withPrimarySource(primary.copy(options = primary.options + (opt.key to it)))))
                            },
                            label = { Text(opt.title) },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else if (primary.url.isBlank()) {
                Text("Configure this web widget's URL and actions from a desktop's editor.", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
        }
        null -> {}
    }

    // Unified Stack items editor (drag-to-reorder with 1-level Group support)
    if (w.visual is Visual.Stack) {
        val stack = w.visual as Visual.Stack
        if (!stack.isPureMeters) {
            FieldLabel("Layout")
            Choice(
                options = StackAxis.entries.map { it to it.title },
                selected = stack.axis,
                onSelect = { set(w.copy(visual = stack.copy(axis = it))) },
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FieldLabel("Items (${stack.items.size})", Modifier.weight(1f))
            stack.primaryTarget?.let { target ->
                val catalog = if (target is Source.Ha) vm.web.ha.catalogFor(target.instance) else emptyList()
                val haState = if (target is Source.Ha) vm.web.ha.stateOf(target.instance, target.entity) else null
                val suggested = suggestItems(target, stack.items, catalog, haState)
                if (suggested.isNotEmpty()) {
                    FilledTonalButton(
                        onClick = {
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
                        },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text("Suggest") }
                }
            }
        }
        var expandedGroupId by remember(w.id) { mutableStateOf<String?>(null) }
        ReorderableColumn(
            items = stack.items,
            itemKey = { it.id },
            onMove = { from, to -> set(w.copy(visual = stack.copy(items = stack.items.moveStackItem(from, to)))) },
            onHaptic = { if (vm.settings.haptics) vm.haptic() },
        ) { _, item, isDragging, handleMod ->
            if (item is StackItem.Group) {
                val expanded = expandedGroupId == item.id
                StackGroupCard(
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
                            is StackItem.Preset -> vm.panel = Panel.EditPreset(w.id, child.id, groupId = item.id)
                            else -> vm.panel = Panel.EditStackItem(w.id, child.id)
                        }
                    },
                    onDeleteChild = { child -> set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(child.id)))) },
                    onAddChild = { vm.panel = Panel.AddCompositeItem(w.id, groupId = item.id) },
                    onHaptic = { if (vm.settings.haptics) vm.haptic() },
                )
            } else {
                StackItemRow(
                    item = item,
                    isDragging = isDragging,
                    handleMod = handleMod,
                    canReorder = stack.items.size > 1,
                    onEdit = {
                        when (item) {
                            is StackItem.Preset -> vm.panel = Panel.EditPreset(w.id, item.id)
                            else -> vm.panel = Panel.EditStackItem(w.id, item.id)
                        }
                    },
                    onDelete = { set(w.copy(visual = stack.copy(items = stack.items.removeStackItem(item.id)))) },
                )
            }
        }
        FilledTonalButton(
            onClick = { vm.panel = Panel.AddCompositeItem(w.id) },
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Ico(Res.drawable.ic_add, size = 18.dp)
            Spacer(Modifier.width(6.dp))
            Text("Add item")
        }
    }

    // Submenu navigation rows
    if (hasContentSection(w)) {
        val sub = buildList {
            if (w.look.showLabel && w.look.label.isNotBlank()) add(w.look.label)
            if (w.look.glyph != null) add("Custom icon")
            if (w.look.showBadge) add("Badge")
            if (w.visual is Visual.Slider && (w.visual as Visual.Slider).showValue) add("Value")
        }.joinToString(" · ").ifEmpty { "Label, icon" }
        NavRow(Res.drawable.ic_g_text_fields, "Content", sub) { navigate(SidebarPage.CONTENT) }
    }
    if (hasAppearanceSection(w, haCaps)) {
        val sub = buildList {
            when (val v = w.visual) {
                is Visual.Slider -> add(v.style.title)
                is Visual.Meter -> add(v.effectiveStyle().title)
                is Visual.Stack -> add(if (v.isPureMeters) v.metersStyle.title else v.axis.title)
                else -> {}
            }
            if (w.visual.hasColor) add(if (w.look.color == AUTO_COLOR) "Auto" else w.look.color.replaceFirstChar { it.uppercase() })
            if (w.visual.supportsTone()) add(w.tone.title)
        }.joinToString(" · ")
        NavRow(Res.drawable.ic_palette, "Appearance", sub) { navigate(SidebarPage.APPEARANCE) }
    }
    if (hasBehaviorSection(w, view, haCaps)) {
        NavRow(Res.drawable.ic_tune, "Behavior", "Taps & options") { navigate(SidebarPage.BEHAVIOR) }
    }
}

@Composable
private fun StackItemRow(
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
        is StackItem.Preset -> buildList {
            if (item.off) add("Turn off")
            item.level?.let { add("${(it * 100f).roundToInt()}%") }
            item.kelvin?.let { add("${it}K") }
            item.rgb?.let { add(it) }
            item.mode?.let { add(it) }
        }.joinToString(" · ")
        is StackItem.Group -> "${item.items.size} items"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (isDragging) c.secondaryContainer else c.surfaceContainerHighest)
            .clickable(onClick = onEdit)
            .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DragHandle(handleMod, enabled = canReorder)
        when (item) {
            is StackItem.Preset -> {
                val hex = item.rgb ?: item.kelvin?.let(::kelvinToHex)
                if (hex != null) {
                    Box(Modifier.size(22.dp).clip(CircleShape).background(Color(parseHex(hex) ?: 0xFFFFF1E0.toInt())).border(1.dp, c.outlineVariant, CircleShape))
                } else {
                    Ico(Res.drawable.ic_g_lightbulb, tint = c.onSurfaceVariant, size = 20.dp)
                }
            }
            is StackItem.Slider -> Ico(sourceGlyph(item.source), tint = c.onSurfaceVariant, size = 20.dp)
            is StackItem.Button -> Ico(sourceGlyph(item.source), tint = c.onSurfaceVariant, size = 20.dp)
            is StackItem.Meter -> Ico(sourceGlyph(item.source), tint = c.onSurfaceVariant, size = 20.dp)
            is StackItem.Group -> Ico(Res.drawable.ic_grid_view, tint = c.onSurfaceVariant, size = 20.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onDelete) { Ico(Res.drawable.ic_delete, tint = c.error, size = 18.dp) }
    }
}

@Composable
private fun StackGroupCard(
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
    onHaptic: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(if (isDragging) c.secondaryContainer else c.surfaceContainerHighest)
            .padding(bottom = if (expanded) 10.dp else 0.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggleExpand)
                .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DragHandle(handleMod, enabled = canReorder)
            Ico(Res.drawable.ic_grid_view, tint = c.primary, size = 20.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Group · ${group.axis.title}", style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                Text(
                    if (group.items.isEmpty()) "Empty group" else group.items.joinToString(" · ") { it.displayTitle() },
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Ico(if (expanded) Res.drawable.ic_g_expand_less else Res.drawable.ic_g_expand_more, tint = c.onSurfaceVariant, size = 20.dp)
            IconButton(onDeleteGroup) { Ico(Res.drawable.ic_delete, tint = c.error, size = 18.dp) }
        }
        if (expanded) {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice(
                    options = StackAxis.entries.map { it to it.title },
                    selected = group.axis,
                    onSelect = onAxis,
                )
                ReorderableColumn(
                    items = group.items,
                    itemKey = { it.id },
                    onMove = onMoveChild,
                    spacing = 6.dp,
                    onHaptic = onHaptic,
                ) { _, child, childDrag, childHandle ->
                    StackItemRow(
                        item = child,
                        isDragging = childDrag,
                        handleMod = childHandle,
                        canReorder = group.items.size > 1,
                        onEdit = { onEditChild(child) },
                        onDelete = { onDeleteChild(child) },
                    )
                }
                FilledTonalButton(onClick = onAddChild, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
                    Ico(Res.drawable.ic_add, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Add to group")
                }
            }
        }
    }
}

@Composable
private fun ContentPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit) {
    val c = MaterialTheme.colorScheme
    if (w.visual is Visual.Text) {
        val tv = w.visual as Visual.Text
        FieldLabel("Text")
        var text by remember(w.id) { mutableStateOf(tv.text) }
        KeyboardField("Text") {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(40); set(w.copy(visual = tv.copy(text = text))) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    } else if (w.visual.hasLabel) {
        SidebarToggle("Show label", w.look.showLabel) { set(w.copy(look = w.look.copy(showLabel = it))) }
        if (w.look.showLabel) {
            var label by remember(w.id) { mutableStateOf(w.look.label) }
            KeyboardField("Label") {
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it.take(24); set(w.copy(look = w.look.copy(label = label))) },
                    placeholder = { Text(w.visual.defaultTitle()) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (w.visual.hasIcon) {
        SidebarToggle("Show icon", w.look.showIcon) { set(w.copy(look = w.look.copy(showIcon = it))) }
        if (w.look.showIcon) {
            PickerButton(
                title = w.look.glyph?.let(::glyphName) ?: "Default",
                isDefault = w.look.glyph == null,
                onClick = { vm.panel = Panel.PickIcon(w.id, badge = false) },
                onReset = { set(w.copy(look = w.look.copy(glyph = null))) },
            ) { Ico(w.iconOr(defaultGlyph(w.withPlugin(vm.plugins.all))), tint = c.onSurface) }
        }
        SidebarToggle("Source badge", w.look.showBadge) { set(w.copy(look = w.look.copy(showBadge = it))) }
        if (w.look.showBadge) {
            PickerButton(
                title = w.look.badgeGlyph?.let(::glyphName) ?: "Default",
                isDefault = w.look.badgeGlyph == null,
                onClick = { vm.panel = Panel.PickIcon(w.id, badge = true) },
                onReset = { set(w.copy(look = w.look.copy(badgeGlyph = null))) },
            ) { Ico(w.badgeGlyph ?: defaultBadgeGlyph(w), tint = c.onSurface) }
        }
    }

    if (w.visual is Visual.Clock) {
        val clk = w.visual as Visual.Clock
        SidebarToggle("Show date", clk.showDate) { set(w.copy(visual = clk.copy(showDate = it))) }
        SidebarToggle("Show AM / PM", clk.showAmPm) { set(w.copy(visual = clk.copy(showAmPm = it))) }
    }

    when (val v = w.visual) {
        is Visual.Slider -> {
            SidebarToggle("Show value", v.showValue) { set(w.copy(visual = v.copy(showValue = it))) }
            if (v.showValue && v.source.staticCaps().absoluteFormat) {
                SidebarToggle("Raw value", v.absoluteValue) { set(w.copy(visual = v.copy(absoluteValue = it))) }
            }
        }
        else -> {}
    }
}

@Composable
private fun AppearancePage(
    vm: MainViewModel,
    w: Widget,
    view: dev.ryly.deck.web.ViewState?,
    haCaps: dev.ryly.deck.data.Caps?,
    set: (Widget) -> Unit,
) {
    val compat = w.compatibleVisuals(haCaps)
    if (compat.isNotEmpty()) {
        FieldLabel("Display as")
        OptionChips(
            options = compat.map { it to viewSwitchTitle(w.visual.primarySource, it) },
            selected = w.visual.kind,
            onPick = { vm.switchWidgetVisual(w, it) },
        )
    }

    when (val v = w.visual) {
        is Visual.Slider -> {
            FieldLabel("Style")
            OptionChips(
                options = SliderLook.entries.map { it to it.title },
                selected = v.style,
                onPick = { set(w.copy(visual = v.copy(style = it))) },
            )
        }
        is Visual.Stack -> {
            if (v.isPureMeters) {
                FieldLabel("Style")
                OptionChips(
                    options = MetersStyle.entries.map { it to it.title },
                    selected = v.metersStyle,
                    onPick = { set(w.copy(visual = v.copy(metersStyle = it))) },
                )
            }
        }
        is Visual.Meter -> {
            val hasGraph = v.source.staticCaps().history
            val styles = ProgressLook.entries.filter { it != ProgressLook.GRAPH || hasGraph }
            FieldLabel("Style")
            OptionChips(
                options = styles.map { it to it.title },
                selected = v.effectiveStyle(),
                onPick = { set(w.copy(visual = v.copy(style = it))) },
            )
            if (v.effectiveStyle() == ProgressLook.FILL) {
                FieldLabel("Fill direction")
                val curDir = v.effectiveFillDir()
                Choice(
                    options = listOf(FillDir.UP to "Up", FillDir.DOWN to "Down", FillDir.RIGHT to "Right", FillDir.LEFT to "Left"),
                    selected = curDir,
                    onSelect = { set(w.copy(visual = v.copy(fillDir = it))) },
                )
                FieldLabel("Fill edge")
                Choice(
                    options = listOf(false to "Flat", true to "Wave"),
                    selected = v.wave,
                    onSelect = { set(w.copy(visual = v.copy(wave = it))) },
                )
            }
        }
        is Visual.Text -> {
            FieldLabel("Size")
            Choice(
                options = TextSize.entries.map { it to it.title },
                selected = v.size,
                onSelect = { set(w.copy(visual = v.copy(size = it))) },
            )
            FieldLabel("Align")
            Choice(
                options = TextAlignMode.entries.map { it to it.title },
                selected = v.align,
                onSelect = { set(w.copy(visual = v.copy(align = it))) },
            )
        }
        is Visual.Value -> {
            FieldLabel("Size")
            Choice(
                options = TextSize.entries.map { it to it.title },
                selected = v.size,
                onSelect = { set(w.copy(visual = v.copy(size = it))) },
            )
            FieldLabel("Align")
            Choice(
                options = TextAlignMode.entries.map { it to it.title },
                selected = v.align,
                onSelect = { set(w.copy(visual = v.copy(align = it))) },
            )
        }
        else -> {}
    }

    if (w.visual.hasColor) {
        val isWeb = w.visual.primarySource?.isWebLike == true
        FieldLabel("Color")
        if (isWeb) {
            val auto = w.look.color == AUTO_COLOR
            Choice(
                options = listOf(true to "Auto", false to "Own"),
                selected = auto,
                onSelect = { set(w.copy(look = w.look.copy(color = if (it) AUTO_COLOR else "primary"))) },
            )
        }
        if (!isWeb || w.look.color != AUTO_COLOR) {
            val palette = ROLE_COLORS + COLOR_PRESETS.map { hex(it) }
            BalancedSwatchGrid(items = palette, preferredSize = 38.dp, minSize = 36.dp, gap = 8.dp) { key, sz ->
                val colors = widgetColors(key)
                val sel = w.look.color == key
                Box(
                    Modifier
                        .size(sz)
                        .clip(CircleShape)
                        .background(colors.fill)
                        .then(if (sel) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                        .clickable { set(w.copy(look = w.look.copy(color = key))) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (sel) Ico(Res.drawable.ic_check, tint = colors.onFill, size = 18.dp)
                }
            }
        }
    }

    val viewLook = view?.look?.let { ProgressLook.of(it) }
    if (w.visual.supportsTone(viewLook)) {
        FieldLabel("Tone")
        Choice(
            options = Tone.entries.map { it to it.title },
            selected = w.tone,
            onSelect = { set(w.copy(look = w.look.copy(tone = it))) },
        )
    }

    if (w.visual.hasShape) {
        FieldLabel("Shape")
        ShapePicker(w.look.shape) { s -> set(w.copy(look = w.look.copy(shape = s))) }
        if (w.visual is Visual.Toggle) {
            val tv = w.visual as Visual.Toggle
            val diff = tv.shapeOn != null && tv.shapeOn != w.look.shape
            SidebarToggle("Different shape when on", diff) { on ->
                set(w.copy(visual = tv.copy(shapeOn = if (on) ((w.look.shape + 1) % SHAPE_COUNT) else null)))
            }
            if (diff) {
                ShapePicker(tv.shapeOn ?: w.look.shape) { s -> set(w.copy(visual = tv.copy(shapeOn = s))) }
            }
        }
    }
}

@Composable
private fun BehaviorPage(
    w: Widget,
    view: dev.ryly.deck.web.ViewState?,
    haCaps: dev.ryly.deck.data.Caps?,
    set: (Widget) -> Unit,
) {
    val caps = haCaps ?: w.visual.primarySource?.staticCaps()
    when (val v = w.visual) {
        is Visual.Slider -> {
            if (caps?.hasIconTap == true || view?.onIconPress != null) {
                SidebarToggle(
                    "Tap icon (${caps?.iconTapDescription ?: "action"})",
                    v.iconTap != IconTapMode.OFF,
                ) { set(w.copy(visual = v.copy(iconTap = if (it) IconTapMode.AUTO else IconTapMode.OFF))) }
            }
            if (caps?.audioMeter == true) {
                SidebarToggle("Show audio meter", v.showMeter) { set(w.copy(visual = v.copy(showMeter = it))) }
            }
        }
        is Visual.Meter -> {
            if (caps?.history == true) {
                SidebarToggle("Show pace line", v.showPace) { set(w.copy(visual = v.copy(showPace = it))) }
            }
        }
        is Visual.Stack -> {
            if (v.hasAiMeters || v.isPureMeters) {
                SidebarToggle("Show pace line", v.showPace) { set(w.copy(visual = v.copy(showPace = it))) }
            }
        }
        is Visual.Button -> if (v.canConfirm) {
            val confirmed = w.confirms(view?.confirm)
            SidebarToggle("Confirm before running", confirmed) { set(w.copy(visual = v.copy(confirm = it))) }
        }
        is Visual.Toggle -> if (v.canConfirm) {
            val confirmed = w.confirms(view?.confirm)
            SidebarToggle("Confirm before toggling", confirmed) { set(w.copy(visual = v.copy(confirm = it))) }
        }
        else -> {}
    }
}

@Composable
private fun CommandPickerPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit, back: () -> Unit) {
    val src = w.visual.primarySource as? Source.Desktop ?: return
    val cmds = vm.link.pc(src.desk)?.commands.orEmpty()
    cmds.forEach { cmd ->
        val sel = cmd.id == src.arg
        NavRow(Res.drawable.ic_g_terminal, cmd.name, if (sel) "Selected" else cmd.command.take(36)) {
            set(w.copy(visual = w.visual.withPrimarySource(src.copy(arg = cmd.id))))
            back()
        }
    }
    FilledTonalButton({ vm.panel = Panel.NewCommand(w.id) }, ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
        Ico(Res.drawable.ic_add, size = 18.dp)
        Spacer(Modifier.width(6.dp))
        Text("New command")
    }
}

@Composable
private fun ObsScenePickerPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit, back: () -> Unit) {
    val src = w.visual.primarySource as? Source.Obs ?: return
    val obs = vm.link.pc(src.desk)?.obs ?: ObsState()
    obs.scenes.forEach { sc ->
        NavRow(Res.drawable.ic_g_slideshow, sc.name, if (sc.name == src.scene) "Selected" else "") {
            set(w.copy(visual = w.visual.withPrimarySource(src.copy(scene = sc.name))))
            back()
        }
    }
}

@Composable
private fun ObsSourcePickerPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit, back: () -> Unit) {
    val src = w.visual.primarySource as? Source.Obs ?: return
    val obs = vm.link.pc(src.desk)?.obs ?: ObsState()
    obs.scenes.forEach { sc ->
        if (sc.sources.isNotEmpty()) {
            FieldLabel(sc.name)
            sc.sources.forEach { item ->
                val sel = sc.name == src.scene && item.name == src.name
                NavRow(Res.drawable.ic_visibility, item.name, if (sel) "Selected" else "") {
                    set(w.copy(visual = w.visual.withPrimarySource(src.copy(scene = sc.name, name = item.name))))
                    back()
                }
            }
        }
    }
}

@Composable
private fun ObsInputPickerPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit, back: () -> Unit) {
    val src = w.visual.primarySource as? Source.Obs ?: return
    val obs = vm.link.pc(src.desk)?.obs ?: ObsState()
    obs.inputs.forEach { inp ->
        NavRow(if (inp.mic) Res.drawable.ic_g_mic else Res.drawable.ic_volume_up, inp.name, if (inp.name == src.name) "Selected" else "") {
            set(w.copy(visual = w.visual.withPrimarySource(src.copy(name = inp.name))))
            back()
        }
    }
}

@Composable
private fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = modifier.padding(top = 4.dp))
}

@Composable
private fun SidebarToggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun NavRow(icon: DrawableResource, title: String, subtitle: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = c.onSurfaceVariant, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant, size = 20.dp)
    }
}

@Composable
private fun ShapePicker(selected: Int, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        for (i in 0 until SHAPE_COUNT) {
            val sel = i == selected
            Box(
                Modifier
                    .size(48.dp)
                    .clip(widgetShape(i, preview = true))
                    .background(if (sel) c.primary else c.surfaceContainerHighest)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                if (sel) Ico(Res.drawable.ic_check, tint = c.onPrimary, size = 20.dp)
            }
        }
    }
}

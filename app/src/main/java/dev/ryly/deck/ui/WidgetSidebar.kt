package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.ObsTimer
import dev.ryly.deck.protocol.forType
import dev.ryly.deck.protocol.parseAiLimits
import dev.ryly.deck.web.ImageStore
import dev.ryly.deck.web.configuredAction
import dev.ryly.deck.web.haEntity
import dev.ryly.deck.web.haInstance
import dev.ryly.deck.web.haView
import dev.ryly.deck.web.parseQuickChips
import dev.ryly.deck.web.withPlugin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.roundToInt

private enum class SidebarPage(val title: String) {
    ROOT(""),
    CONTENT("Content"),
    APPEARANCE("Appearance"),
    BEHAVIOR("Behavior"),
    COMMAND("Command"),
    OBS_SCENE("Scene"),
    OBS_SOURCE("Source"),
    OBS_INPUT("Input"),
}

/**
 * Side panel (Inspector) for customizing one widget; edits apply live to the widget on the grid.
 * Visual settings drill down in-place so the widget stays visible. Swipe toward the screen edge to close.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetSidebar(vm: MainViewModel, initial: Widget, left: Boolean) {
    val w = vm.layout.widgets.find { it.id == initial.id } ?: initial
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    fun set(n: Widget) = vm.updateWidget(n)

    var page by remember(w.id) { mutableStateOf(SidebarPage.ROOT) }
    var menuOpen by remember(w.id) { mutableStateOf(false) }

    BackHandler(enabled = page != SidebarPage.ROOT) { page = SidebarPage.ROOT }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissPx = with(density) { 110.dp.toPx() }
    val drag = remember(w.id) { Animatable(0f) }
    val selected = vm.editingWidget == w.id
    LaunchedEffect(selected) { if (selected && drag.value != 0f) drag.animateTo(0f, spring(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.5f)) }
    fun clamp(x: Float) = if (left) x.coerceAtMost(0f) else x.coerceAtLeast(0f)
    val outward = if (left) -1f else 1f
    val shape = RoundedCornerShape(32.dp)

    val view = vm.web.views[w.id].takeIf { w.type.web }
    val canReload = (w.type.web && !w.type.ha && w.opt("url") != null) ||
        (w.type == WidgetType.PICTURE && w.opt("src")?.startsWith("http", true) == true)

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
            .pointerInput(Unit) { detectTapGestures { } }, // keep taps from reaching the grid
    ) {
        Surface(Modifier.fillMaxSize(), shape = shape, color = c.surfaceContainer) {
            Column(Modifier.fillMaxSize()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (page == SidebarPage.ROOT) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(c.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) { Ico(w.type.iconRes, tint = c.onSecondaryContainer, size = 22.dp) }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            w.type.title,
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
                                        onClick = { menuOpen = false; vm.web.refresh(w.id) },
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
                        IconButton({ page = SidebarPage.ROOT }, IconButtonDefaults.shapes(), modifier = Modifier.noFocus()) {
                            Ico(Res.drawable.ic_arrow_back)
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            page.title,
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

                // Body with smooth horizontal slide between root and sub-pages.
                AnimatedContent(
                    targetState = page,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        val forward = targetState != SidebarPage.ROOT
                        val slideIn = slideInHorizontally(motion.defaultEffectsSpec()) { if (forward) it / 3 else -it / 3 }
                        val slideOut = slideOutHorizontally(motion.fastEffectsSpec()) { if (forward) -it / 3 else it / 3 }
                        (slideIn + fadeIn(motion.defaultEffectsSpec())) togetherWith (slideOut + fadeOut(motion.fastEffectsSpec()))
                    },
                    label = "inspectorPage",
                ) { currentPage ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        when (currentPage) {
                            SidebarPage.ROOT -> RootPage(vm, w, view, { set(it) }, { page = it })
                            SidebarPage.CONTENT -> ContentPage(vm, w) { set(it) }
                            SidebarPage.APPEARANCE -> AppearancePage(vm, w, view) { set(it) }
                            SidebarPage.BEHAVIOR -> BehaviorPage(vm, w, view) { set(it) }
                            SidebarPage.COMMAND -> CommandPickerPage(vm, w, { set(it); page = SidebarPage.ROOT })
                            SidebarPage.OBS_SCENE -> ObsPickerPage(
                                title = "Scene",
                                icon = Res.drawable.ic_g_slideshow,
                                options = vm.link.pc(w.src)?.obs?.scenes?.map { it.name }.orEmpty(),
                                current = w.opt("scene"),
                                connected = vm.link.pc(w.src)?.obs?.connected == true,
                            ) { n ->
                                val obs = vm.link.pc(w.src)?.obs
                                val updated = if (w.type == WidgetType.OBS_SOURCE) {
                                    w.withOpt("scene", n).withOpt("source", w.opt("source")?.takeIf { obs?.source(n, it) != null })
                                } else w.withOpt("scene", n)
                                set(updated)
                                page = SidebarPage.ROOT
                            }
                            SidebarPage.OBS_SOURCE -> {
                                val obs = vm.link.pc(w.src)?.obs
                                val sources = obs?.scenes?.find { it.name == w.opt("scene") }?.sources?.map { it.name }.orEmpty()
                                ObsPickerPage(
                                    title = "Source",
                                    icon = Res.drawable.ic_g_layers,
                                    options = sources,
                                    current = w.opt("source"),
                                    connected = obs?.connected == true,
                                ) { set(w.withOpt("source", it)); page = SidebarPage.ROOT }
                            }
                            SidebarPage.OBS_INPUT -> {
                                val obs = vm.link.pc(w.src)?.obs
                                ObsPickerPage(
                                    title = "Input",
                                    icon = Res.drawable.ic_g_graphic_eq,
                                    options = obs?.inputs?.map { it.name }.orEmpty(),
                                    current = w.opt("input"),
                                    connected = obs?.connected == true,
                                ) { set(w.withOpt("input", it)); page = SidebarPage.ROOT }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RootPage(
    vm: MainViewModel,
    w: Widget,
    view: dev.ryly.deck.web.ViewState?,
    set: (Widget) -> Unit,
    go: (SidebarPage) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    vm.web.problems[w.id]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
    if (w.opt("plugin") != null) PluginFields(vm, w, set)
    if (w.type.remote) RemoteTargetFields(vm, w, set, go)
    if (w.type.ha) {
        Field("Entity") { HaEntityField(vm, w) }
        if (w.type == WidgetType.HA_CONTROL) {
            val chips = parseQuickChips(w.opt("chips"))
            val summary = if (chips.isEmpty()) "Auto" else if (chips.size == 1) "1 action" else "${chips.size} actions"
            NavRow("Quick actions", summary) { vm.panel = Panel.EditQuickChips(w.id) }
        }
    }

    when (w.type) {
        WidgetType.POWER -> Field("Action") {
            Choice(
                listOf("off" to "Power off", "restart" to "Restart", "sleep" to "Sleep"),
                w.opt("action") ?: "off",
            ) { set(w.withOpt("action", it)) }
        }
        WidgetType.APP -> Field("App") {
            val app = widgetApp(vm, w)
            PickerButton(
                title = app?.label ?: "Choose app",
                isDefault = false,
                onClick = { vm.panel = Panel.PickApp(w.id) },
            ) {
                if (app != null) Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                else Ico(Res.drawable.ic_add, tint = c.onSurface)
            }
        }
        WidgetType.PICTURE -> {
            val context = LocalContext.current
            val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
                uri ?: return@rememberLauncherForActivityResult
                scope.launch(Dispatchers.IO) {
                    val bytes = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { it.readNBytes(ImageStore.MAX_IMAGE_BYTES + 1) }
                    }.getOrNull()?.takeIf { it.size <= ImageStore.MAX_IMAGE_BYTES }
                    vm.setPicture(w.id, bytes)
                }
            }
            Field("Image") {
                PickerButton(
                    title = if (w.opt("src").isNullOrBlank()) "Choose image" else if (w.opt("src")!!.startsWith("file:")) "Image" else w.opt("src")!!.substringAfter("://").substringBefore('/'),
                    isDefault = false,
                    onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) { Ico(Res.drawable.ic_g_image, tint = c.onSurface) }
            }
            Field("Fit") {
                Choice(listOf("cover" to "Cover", "contain" to "Contain", "fill" to "Fill"), w.opt("fit") ?: "cover") {
                    set(w.withOpt("fit", if (it == "cover") null else it))
                }
            }
        }
        else -> {}
    }

    // Group navigation rows
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hasContentSection(w)) {
            NavRow("Content", contentSummary(w)) { go(SidebarPage.CONTENT) }
        }
        if (hasAppearanceSection(w)) {
            NavRow("Appearance", appearanceSummary(w, view)) { go(SidebarPage.APPEARANCE) }
        }
        if (hasBehaviorSection(w, view)) {
            NavRow("Behavior", behaviorSummary(vm, w, view)) { go(SidebarPage.BEHAVIOR) }
        }
    }
}

@Composable
private fun ContentPage(vm: MainViewModel, w: Widget, set: (Widget) -> Unit) {
    val c = MaterialTheme.colorScheme
    val t = w.type
    if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT) {
        Field("Text") {
            val hint = if (t.web) "From the endpoint" else t.title
            KeyboardField(hint) {
                OutlinedTextField(
                    value = w.label,
                    onValueChange = { set(w.copy(label = it.take(40))) },
                    placeholder = { Text(hint) },
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
    if (t == WidgetType.TEXT || t == WidgetType.WEB_TEXT || t == WidgetType.HA_VALUE) {
        Field("Size") {
            Choice(listOf("s" to "Small", "m" to "Medium", "l" to "Large"), w.opt("size") ?: "m") {
                set(w.withOpt("size", if (it == "m") null else it))
            }
        }
        Field("Align") {
            Choice(listOf(false to "Start", true to "Center"), w.opt("align") == "center") {
                set(w.withOpt("align", if (it) "center" else null))
            }
        }
    }
    if (t.hasLabel) {
        Column {
            SwitchLine("Label", w.showLabel) { set(w.copy(showLabel = it)) }
            AnimatedVisibility(w.showLabel) {
                val labelHint = if (t.ha) "From Home Assistant" else if (t.web) "From the endpoint" else obsName(w) ?: aiName(vm, w) ?: t.title
                KeyboardField(labelHint) {
                    OutlinedTextField(
                        value = w.label,
                        onValueChange = { set(w.copy(label = it.take(24))) },
                        placeholder = { Text(labelHint) },
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        }
    }
    if (t.hasIcon) {
        Column {
            if (t != WidgetType.ICON) SwitchLine("Icon", w.showIcon) { set(w.withShowIcon(it)) }
            AnimatedVisibility(w.showIcon || t == WidgetType.ICON) {
                val glyph = w.opt("glyph")?.takeIf { it in GLYPHS }
                Box(Modifier.padding(top = if (t == WidgetType.ICON) 0.dp else 10.dp)) {
                    PickerButton(
                        title = glyph?.let { glyphName(it) } ?: "Default",
                        isDefault = glyph == null,
                        onClick = { vm.panel = Panel.PickIcon(w.id) },
                        onReset = { set(w.withOpt("glyph", null)) },
                    ) {
                        val app = if (t == WidgetType.APP) widgetApp(vm, w) else null
                        when {
                            glyph != null -> Ico(GLYPHS.getValue(glyph), tint = c.onSurface)
                            app != null -> Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                            else -> Ico(defaultGlyph(w.withPlugin(vm.plugins.all)), tint = c.onSurface)
                        }
                    }
                }
            }
        }
        Column {
            SwitchLine("Badge", w.showBadge) { set(w.withShowBadge(it)) }
            AnimatedVisibility(w.showBadge) {
                val badgeGlyph = w.opt("badgeGlyph")?.takeIf { it in GLYPHS }
                Box(Modifier.padding(top = 10.dp)) {
                    PickerButton(
                        title = badgeGlyph?.let { glyphName(it) } ?: "Default",
                        isDefault = badgeGlyph == null,
                        onClick = { vm.panel = Panel.PickIcon(w.id, badge = true) },
                        onReset = { set(w.withOpt("badgeGlyph", null)) },
                    ) {
                        Ico(badgeGlyph?.let { GLYPHS.getValue(it) } ?: defaultBadgeGlyph(w), tint = c.onSurface)
                    }
                }
            }
        }
    }
    if (t.isSlider) {
        SwitchLine("Always show value", w.alwaysShowValue) { set(w.withOpt("value", if (it) "1" else null)) }
        if (t.hasAbsoluteFormat) {
            Field("Value") {
                Choice(listOf(false to "Percent", true to "Absolute"), w.absoluteValue) {
                    set(w.withOpt("fmt", if (it) "abs" else null))
                }
            }
        }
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearancePage(vm: MainViewModel, w: Widget, view: dev.ryly.deck.web.ViewState?, set: (Widget) -> Unit) {
    val t = w.type
    val viewLook = view?.look

    val compatible = remember(t, w.haEntity, w.haInstance, vm.web.ha.catalogs) {
        val base = t.compatibleViews()
        if (t.ha && w.haEntity != null) {
            val known = vm.web.ha.catalogFor(w.haInstance).find { it.id == w.haEntity }
            if (known != null) base.filter { it == t || (it.haView?.key in known.views) } else base
        } else base
    }
    if (compatible.size > 1) {
        Field("Display as") {
            StyleChips(compatible.map { it to it.viewTitle() }, t) { picked ->
                if (picked != t) vm.switchWidgetView(w, picked)
            }
        }
    }

    if (t.isSlider) {
        Field("Style") {
            Choice(
                SliderLook.entries.map { it to it.title },
                w.sliderLook,
            ) { set(w.withOpt("look", it.key)) }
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
            StyleChips(styles, currentLook) { picked ->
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
                Choice(
                    listOf("up" to "Up", "down" to "Down", "right" to "Right", "left" to "Left"),
                    w.opt("dir") ?: defDir,
                ) { set(w.withOpt("dir", if (it == defDir && !t.web) null else it)) }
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
            if (t.web) {
                Choice(listOf(true to if (t.ha) "Auto" else "Endpoint", false to "Own"), w.color == AUTO_COLOR) {
                    set(w.copy(color = if (it) AUTO_COLOR else "primary"))
                }
                Spacer(Modifier.height(14.dp))
            }
            if (w.color != AUTO_COLOR || !t.web) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val toned = w.supportsTone(viewLook)
                    (ROLE_COLORS + COLOR_PRESETS.map { hex(it) }).forEach { key ->
                        val ac = widgetColors(key)
                        val dim = toned && w.tone == Tone.DIM
                        val bg = if (dim) ac.container else ac.fill
                        val fg = if (dim) ac.onContainer else ac.onFill
                        Swatch(bg, key == w.color, fg, size = 40.dp, dot = dim) { set(w.copy(color = key)) }
                    }
                }
            }
        }
    }

    if (w.supportsTone(viewLook)) {
        Field("Tone") {
            if (t.web) {
                Choice(
                    listOf(null to if (t.ha) "Auto" else "Endpoint", "bright" to "Bright", "dim" to "Dim", "flat" to "Flat"),
                    w.opt("tone"),
                ) { set(w.withOpt("tone", it)) }
            } else {
                Choice(listOf(Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.tone) {
                    set(w.withTone(it))
                }
            }
        }
    }

    if (t.hasShape) {
        val toggle = t.kind == Kind.TOGGLE
        Field("Shape") {
            ShapePicker(w.shape, widgetColors(w.color).container) { set(w.copy(shape = it)) }
        }
        if (toggle) {
            val different = w.opt("shapeOn") != null && w.shapeOn != w.shape
            SwitchLine("Different shape when on", different) { on ->
                set(w.withOpt("shapeOn", if (on) "${(w.shape + 1) % SHAPE_COUNT}" else null))
            }
            AnimatedVisibility(different) {
                Field("Shape when on") {
                    ShapePicker(w.shapeOn, widgetColors(w.color).fill) {
                        set(w.withOpt("shapeOn", if (it == w.shape) null else "$it"))
                    }
                }
            }
        }
    }
}

@Composable
private fun BehaviorPage(
    vm: MainViewModel,
    w: Widget,
    view: dev.ryly.deck.web.ViewState?,
    set: (Widget) -> Unit,
) {
    val t = w.type
    val supportsIconTap = t.hasDefaultIconTap ||
        ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
    if (supportsIconTap) {
        SwitchLine("Tap icon", w.iconTapEnabled, description = t.iconTapDescription) { set(w.withIconTap(it)) }
    }
    if (t.canConfirm) {
        val resolved = w.withPlugin(vm.plugins.all)
        val source = resolved.copy(opts = resolved.opts - "confirm").confirms(view)
        SwitchLine("Confirm taps", resolved.confirms(view)) {
            set(w.withOpt("confirm", if (it == source) null else if (it) "1" else "0"))
        }
    }
    if (t == WidgetType.PC_KEYS && w.opt("mode") != "text") {
        SwitchLine("Hold while pressed", w.opt("hold") == "1") { set(w.withOpt("hold", if (it) "1" else null)) }
    }
}

/** Which desktop a remote widget acts on, and what it targets there. */
@Composable
private fun RemoteTargetFields(vm: MainViewModel, w: Widget, set: (Widget) -> Unit, go: (SidebarPage) -> Unit) {
    val pcs = vm.link.pcs
    val conn = vm.link.pc(w.src)
    val c = MaterialTheme.colorScheme
    if (pcs.size > 1 || conn == null) {
        Field("Desktop") {
            if (pcs.isEmpty()) Text("Pair a desktop in Settings", color = c.onSurfaceVariant)
            else Choice(pcs.map { it.pc.id to it.pc.name }, w.src.orEmpty()) { set(w.withOpt("src", it)) }
        }
    }
    if (conn != null && conn.status == LinkStatus.ONLINE) conn.setup.forType(w.type.name)?.let { n ->
        SetupNotice(n, conn.pc.name) { vm.link.openSetup(conn.pc.id, n.id) }
    }
    when (w.type) {
        WidgetType.PC_COMMAND -> {
            val current = conn?.commands?.find { it.id == w.opt("cmd") }?.name
            NavRow("Command", current ?: "Choose command") { go(SidebarPage.COMMAND) }
        }
        WidgetType.PC_KEYS -> {
            val text = w.opt("mode") == "text"
            Field("Sends") { Choice(listOf(false to "Shortcut", true to "Text"), text) { set(w.withOpt("mode", if (it) "text" else null)) } }
            if (text) {
                var value by remember(w.id) { mutableStateOf(w.opt("text").orEmpty()) }
                Field("Text") {
                    KeyboardField("Text") {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { value = it.take(2000); set(w.withOpt("text", value.ifEmpty { null })) },
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                var value by remember(w.id) { mutableStateOf(w.opt("keys").orEmpty()) }
                val valid = value.isBlank() || KeyNames.normalize(value) != null
                Field("Keys", note = "Like ctrl+shift+m") {
                    KeyboardField("Keys") {
                        OutlinedTextField(
                            value = value,
                            onValueChange = { value = it.take(60); KeyNames.normalize(value)?.let { k -> set(w.withOpt("keys", k)) } },
                            isError = !valid,
                            singleLine = true,
                            shape = RoundedCornerShape(20.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        else -> when {
            w.type.obs && conn != null -> ObsTargetFields(conn.obs, w, set, go)
            w.type.ai -> AiFields(vm, conn?.ai, w, set)
        }
    }
}

@Composable
private fun ObsTargetFields(obs: ObsState, w: Widget, set: (Widget) -> Unit, go: (SidebarPage) -> Unit) {
    if (!obs.connected) Text("OBS isn't connected", color = MaterialTheme.colorScheme.onSurfaceVariant)
    when (w.type) {
        WidgetType.OBS_SCENE -> NavRow("Scene", w.opt("scene") ?: "Choose scene") { go(SidebarPage.OBS_SCENE) }
        WidgetType.OBS_SOURCE -> {
            NavRow("Scene", w.opt("scene") ?: "Choose scene") { go(SidebarPage.OBS_SCENE) }
            if (w.opt("scene") != null) {
                NavRow("Source", w.opt("source") ?: "Choose source") { go(SidebarPage.OBS_SOURCE) }
            }
        }
        WidgetType.OBS_VOLUME -> NavRow("Input", w.opt("input") ?: "Choose input") { go(SidebarPage.OBS_INPUT) }
        WidgetType.OBS_TIMER -> Field("Shows") {
            Choice(ObsTimer.entries.map { it to it.title }, ObsTimer.of(w.opt("of"))) { set(w.withOpt("of", it.key)) }
        }
        else -> {}
    }
}

@Composable
private fun CommandPickerPage(vm: MainViewModel, w: Widget, onPick: (Widget) -> Unit) {
    val conn = vm.link.pc(w.src)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        conn?.commands?.forEach { cmd ->
            MenuItem(Res.drawable.ic_g_terminal, cmd.name, selected = cmd.id == w.opt("cmd")) {
                onPick(w.withOpt("cmd", cmd.id))
            }
        }
        if (conn != null) {
            MenuItem(Res.drawable.ic_add, "New command") { vm.panel = Panel.NewCommand(w.id) }
        }
    }
}

@Composable
private fun ObsPickerPage(
    title: String,
    icon: DrawableResource,
    options: List<String>,
    current: String?,
    connected: Boolean,
    onPick: (String) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    if (!connected) Text("OBS isn't connected", color = c.onSurfaceVariant)
    val list = if (current != null && current !in options) listOf(current) + options else options
    if (list.isEmpty()) {
        Text("No ${title.lowercase()}s available", color = c.onSurfaceVariant)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            list.forEach { o ->
                MenuItem(icon, o, selected = o == current) { onPick(o) }
            }
        }
    }
}

/** An AI usage widget's limit, as named by its desktop ("Claude 5h"), falling back to saved opts. */
private fun aiName(vm: MainViewModel, w: Widget): String? =
    if (!w.type.ai) null
    else vm.link.pc(w.src)?.ai?.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
        ?: w.opt("title")
        ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))

/** Which limit(s) an AI usage widget shows, picked from its desktop's hub in a popup. */
@Composable
private fun AiFields(vm: MainViewModel, ai: dev.ryly.deck.protocol.AiState?, w: Widget, set: (Widget) -> Unit) {
    val c = MaterialTheme.colorScheme
    if (w.type == WidgetType.AI_MULTI) {
        val picked = parseAiLimits(w.opt("items"))
        Field("Limits") {
            PickerButton(
                title = if (picked.isEmpty()) "Auto" else if (picked.size == 1) (picked[0].title ?: "1 limit") else "${picked.size} limits",
                isDefault = picked.isEmpty(),
                onClick = { vm.panel = Panel.PickAiLimits(w.id) },
                onReset = if (picked.isNotEmpty()) ({ set(w.withOpt("items", null)) }) else null,
            ) { Ico(Res.drawable.ic_g_auto_awesome, tint = c.onSurface) }
        }
    } else {
        Field("Limit") {
            PickerButton(
                title = aiName(vm, w) ?: "Choose limit",
                isDefault = false,
                onClick = { vm.panel = Panel.PickAiLimit(w.id) },
            ) { Ico(aiProviderIcon(w.opt("ai")), tint = c.onSurface) }
        }
    }
    Field("Shows") {
        Choice(listOf(true to "Left", false to "Used"), w.opt("show") != "used") { set(w.withOpt("show", if (it) null else "used")) }
    }
    if (ai != null && !ai.configured) {
        Text(ai.error ?: "AI usage isn't set up on this desktop", color = c.onSurfaceVariant)
    }
}

// --- Section helpers & summaries -----------------------------------------------------------------

private fun hasContentSection(w: Widget): Boolean {
    val t = w.type
    return t == WidgetType.TEXT || t == WidgetType.WEB_TEXT || t == WidgetType.HA_VALUE ||
        t.hasLabel || t.hasIcon || t.isSlider || t == WidgetType.CLOCK || t.ai
}

private fun hasAppearanceSection(w: Widget): Boolean {
    val t = w.type
    return t.hasColor || t.hasShape || t.isSlider || t.kind == Kind.PROGRESS || t.compatibleViews().size > 1
}

private fun hasBehaviorSection(w: Widget, view: dev.ryly.deck.web.ViewState?): Boolean {
    val t = w.type
    val iconTap = t.hasDefaultIconTap ||
        ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
    return iconTap || t.canConfirm || (t == WidgetType.PC_KEYS && w.opt("mode") != "text")
}

private fun contentSummary(w: Widget): String {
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

private fun appearanceSummary(w: Widget, view: dev.ryly.deck.web.ViewState?): String {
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

private fun behaviorSummary(vm: MainViewModel, w: Widget, view: dev.ryly.deck.web.ViewState?): String {
    val t = w.type
    val parts = mutableListOf<String>()
    val supportsIconTap = t.hasDefaultIconTap ||
        ((t == WidgetType.WEB_SLIDER || t == WidgetType.WEB_PROGRESS) && (view?.onIconPress != null || w.configuredAction("icon") != null))
    if (supportsIconTap && w.iconTapEnabled) parts += "Tap icon"
    if (t.canConfirm && w.withPlugin(vm.plugins.all).confirms(view)) parts += "Confirm taps"
    if (t == WidgetType.PC_KEYS && w.opt("mode") != "text" && w.opt("hold") == "1") parts += "Hold"
    return parts.ifEmpty { listOf("Default") }.joinToString(" · ")
}

/** A clean drill-down row inside the inspector (no leading icon, per settings design rules). */
@Composable
private fun NavRow(title: String, summary: String, onClick: () -> Unit) {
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
private fun <T> StyleChips(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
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

@Composable
private fun ShapePicker(selected: Int, fill: Color, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(SHAPE_COUNT) { i ->
            val sel = i == selected
            val shape = widgetShape(i, preview = true)
            Box(
                Modifier
                    .size(46.dp)
                    .ring(if (sel) 1f else 0f, focusBrush(), shape, gap = 3.dp)
                    .clip(shape)
                    .background(if (sel) fill else c.surfaceContainerHighest)
                    .clickable { onPick(i) },
            )
        }
    }
}

/** A titled on/off line; the whole row toggles. */
@Composable
private fun SwitchLine(title: String, checked: Boolean, description: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked, null)
    }
}

/** A source's problems, one per line, in the error color. */
@Composable
private fun ProblemList(problems: List<String>) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Ico(Res.drawable.ic_g_warning, tint = c.error, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            problems.take(6).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.error) }
            if (problems.size > 6) Text("${problems.size - 6} more", style = MaterialTheme.typography.bodyMedium, color = c.error)
        }
    }
}

/** A plugin widget's options, as its manifest describes them. */
@Composable
private fun PluginFields(vm: MainViewModel, w: Widget, set: (Widget) -> Unit) {
    val entry = dev.ryly.deck.web.pluginEntry(w, vm.plugins.all)
    if (entry == null) {
        if (vm.plugins.all.find { it.url == w.opt("plugin") }?.manifest != null) {
            Text("The plugin no longer has this widget", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val c = MaterialTheme.colorScheme
    for (o in entry.options) {
        val value = w.opt("o.${o.key}") ?: o.default.orEmpty()
        fun put(v: String?) = set(w.withOpt("o.${o.key}", v?.takeIf { it.isNotEmpty() }))
        when (o.type) {
            "bool" -> SwitchLine(o.title, value == "true" || value == "1") { put(if (it) "true" else "false") }
            "choice", "secret" -> Field(o.title) {
                val options = if (o.type == "secret") vm.secrets.names.map { "secret:$it" to it } else o.choices.map { it.value to it.title }
                PickerButton(
                    title = options.find { it.first == value }?.second ?: if (o.type == "secret") "Choose a secret" else value.ifEmpty { "Choose" },
                    isDefault = false,
                    onClick = {
                        if (options.isNotEmpty()) openChoice = ChoicePopup(o.title, options.map { ChoiceOption(it.second) }, options.indexOfFirst { it.first == value }) { i -> put(options[i].first) }
                    },
                ) { Ico(if (o.type == "secret") Res.drawable.ic_g_lock else Res.drawable.ic_g_expand_more, tint = c.onSurface) }
            }
            else -> Field(o.title) {
                KeyboardField(o.title) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { put(it.take(500)) },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = if (o.type == "number") androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Text,
                        ),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

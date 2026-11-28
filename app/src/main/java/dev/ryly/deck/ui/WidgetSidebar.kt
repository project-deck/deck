package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import dev.ryly.deck.data.Kind
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.AUTO_COLOR
import dev.ryly.deck.web.ImageStore
import dev.ryly.deck.web.withPlugin
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SHAPE_COUNT
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.forType
import dev.ryly.deck.ui.common.SetupNotice
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.ObsTimer
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Side panel for customizing one widget; edits apply live to the widget on the grid.
 * Swipe it toward its screen edge to close it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WidgetSidebar(vm: MainViewModel, initial: Widget, left: Boolean) {
    val w = vm.layout.widgets.find { it.id == initial.id } ?: initial
    val c = MaterialTheme.colorScheme
    fun set(n: Widget) = vm.updateWidget(n)

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissPx = with(density) { 110.dp.toPx() }
    val drag = remember(w.id) { Animatable(0f) }
    // Selected again while it's still sliding away after a swipe: come back fully on screen.
    val selected = vm.editingWidget == w.id
    LaunchedEffect(selected) { if (selected && drag.value != 0f) drag.animateTo(0f, spring(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.5f)) }
    // Only toward the edge it came from.
    fun clamp(x: Float) = if (left) x.coerceAtMost(0f) else x.coerceAtLeast(0f)
    val outward = if (left) -1f else 1f
    val shape = RoundedCornerShape(32.dp)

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
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).clip(CircleShape).background(c.secondaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Ico(w.type.iconRes, tint = c.onSecondaryContainer) }
                    Spacer(Modifier.width(14.dp))
                    Text(w.type.title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton({ vm.editingWidget = null }, IconButtonDefaults.shapes()) { Ico(Res.drawable.ic_close) }
                }

                // What was wrong with the source's last answer, so whoever set it up can fix it.
                vm.web.problems[w.id]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
                if (w.opt("plugin") != null) PluginFields(vm, w, ::set)
                if (w.type.remote) RemoteFields(vm, w, ::set)
                if (w.type.ha) Field("Entity") { HaEntityField(vm, w) }
                if (w.type == WidgetType.TEXT) {
                    Field("Text") {
                        KeyboardField(w.type.title) {
                            OutlinedTextField(
                                value = w.label,
                                onValueChange = { set(w.copy(label = it.take(40))) },
                                placeholder = { Text(w.type.title) },
                                singleLine = true,
                                shape = RoundedCornerShape(20.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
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
                if (w.type.hasIcon) {
                    Column {
                        // The Icon widget is its icon, so it can't be switched off.
                        if (w.type != WidgetType.ICON) SwitchLine("Icon", w.showIcon) { set(w.withShowIcon(it)) }
                        AnimatedVisibility(w.showIcon || w.type == WidgetType.ICON) {
                            val glyph = w.opt("glyph")?.takeIf { it in GLYPHS }
                            Box(Modifier.padding(top = if (w.type == WidgetType.ICON) 0.dp else 10.dp)) {
                                PickerButton(
                                    title = glyph?.let { glyphName(it) } ?: "Default",
                                    isDefault = glyph == null,
                                    onClick = { vm.panel = Panel.PickIcon(w.id) },
                                    onReset = { set(w.withOpt("glyph", null)) },
                                ) {
                                    val app = if (w.type == WidgetType.APP) widgetApp(vm, w) else null
                                    when {
                                        glyph != null -> Ico(GLYPHS.getValue(glyph), tint = c.onSurface)
                                        app != null -> Box(Modifier.size(32.dp).clip(RoundedCornerShape(9.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                                        else -> Ico(defaultGlyph(w.withPlugin(vm.plugins.plugins)), tint = c.onSurface)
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
                if (w.type.isSlider) {
                    SwitchLine("Always show value", w.alwaysShowValue) { set(w.withOpt("value", if (it) "1" else null)) }
                    if (w.type.hasAbsoluteFormat) {
                        Field("Value") {
                            Choice(listOf(false to "Percent", true to "Absolute"), w.absoluteValue) {
                                set(w.withOpt("fmt", if (it) "abs" else null))
                            }
                        }
                    }
                }
                if (w.type.hasLabel) {
                    Column {
                        SwitchLine("Label", w.showLabel) { set(w.copy(showLabel = it)) }
                        AnimatedVisibility(w.showLabel) {
                            val labelHint = if (w.type.ha) "From Home Assistant" else if (w.type.web) "From the endpoint" else obsName(w) ?: aiName(vm, w) ?: w.type.title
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

                if (w.type.ai) Field("Shows") {
                    Choice(listOf(true to "Left", false to "Used"), w.opt("show") != "used") { set(w.withOpt("show", if (it) null else "used")) }
                }
                if (w.type.hasGraph) Field("Look") {
                    // A web widget's endpoint can ask for a graph; picking either look here wins over it.
                    val graph = (w.opt("look") ?: vm.web.views[w.id]?.look.takeIf { w.type.web }) == "graph"
                    Choice(listOf(false to "Bar", true to "Graph"), graph) { set(w.withOpt("look", if (it) "graph" else if (w.type.web) "bar" else null)) }
                }
                if (w.type.ai) {
                    SwitchLine("Pace", w.opt("pace") == "1") { set(w.withOpt("pace", if (it) "1" else null)) }
                }
                if (w.type.canConfirm) {
                    // Stored only when it differs from what the source (or plugin) asks for.
                    val resolved = w.withPlugin(vm.plugins.plugins)
                    val source = resolved.copy(opts = resolved.opts - "confirm").confirms(vm.web.views[w.id].takeIf { w.type.web })
                    SwitchLine("Confirm taps", resolved.confirms(vm.web.views[w.id].takeIf { w.type.web })) {
                        set(w.withOpt("confirm", if (it == source) null else if (it) "1" else "0"))
                    }
                }

                if (w.type.hasColor) Field("Color") {
                    // Web widgets can leave their colors to the endpoint.
                    if (w.type.web) {
                        Choice(listOf(true to if (w.type.ha) "Auto" else "Endpoint", false to "Own"), w.color == AUTO_COLOR) { set(w.copy(color = if (it) AUTO_COLOR else "primary")) }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (w.type.toned && w.type.web) {
                        Choice(listOf(null to if (w.type.ha) "Auto" else "Endpoint", "bright" to "Bright", "dim" to "Dim", "flat" to "Flat"), w.opt("tone")) { set(w.withOpt("tone", it)) }
                        Spacer(Modifier.height(14.dp))
                    } else if (w.type.toned) {
                        Choice(listOf(Tone.BRIGHT to "Bright", Tone.DIM to "Dim", Tone.FLAT to "Flat"), w.tone) {
                            set(w.withTone(it))
                        }
                        Spacer(Modifier.height(14.dp))
                    }
                    if (w.color != AUTO_COLOR || !w.type.web) FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        (ROLE_COLORS + COLOR_PRESETS.map { hex(it) }).forEach { key ->
                            val ac = widgetColors(key)
                            // Preview what the widget will show: dim shows its container with a dot in
                            // the content color; bright and flat show the vivid fill.
                            val dim = w.type.toned && w.tone == Tone.DIM
                            val bg = if (dim) ac.container else ac.fill
                            val fg = if (dim) ac.onContainer else ac.onFill
                            Swatch(bg, key == w.color, fg, size = 40.dp, dot = dim) { set(w.copy(color = key)) }
                        }
                    }
                }

                if (w.type.hasShape) {
                    val toggle = w.type.kind == Kind.TOGGLE
                    Field(if (toggle) "Shape when off" else "Shape") {
                        // Without its own pick, the on-shape follows this one.
                        ShapePicker(w.shape, widgetColors(w.color).container) { set(w.copy(shape = it)) }
                    }
                    if (toggle) {
                        Field("Shape when on") {
                            ShapePicker(w.shapeOn, widgetColors(w.color).fill) {
                                set(w.withOpt("shapeOn", if (it == w.shape) null else "$it"))
                            }
                        }
                    }
                }

                when (w.type) {
                    WidgetType.POWER -> Field("Action") {
                        Choice(
                            listOf("off" to "Power off", "restart" to "Restart", "sleep" to "Sleep"),
                            w.opt("action") ?: "off",
                        ) { set(w.withOpt("action", it)) }
                    }
                    WidgetType.CLOCK -> {
                        SwitchLine("Date", w.opt("date") != "0") { set(w.withOpt("date", if (it) null else "0")) }
                        SwitchLine("AM/PM", w.opt("ampm") != "0") { set(w.withOpt("ampm", if (it) null else "0")) }
                    }
                    WidgetType.BATTERY -> {
                        Field("Fill direction") {
                            Choice(
                                listOf("up" to "Up", "down" to "Down", "right" to "Right", "left" to "Left"),
                                w.opt("dir") ?: "up",
                            ) { set(w.withOpt("dir", if (it == "up") null else it)) }
                        }
                        Field("Fill edge") {
                            Choice(listOf(false to "Flat", true to "Wave"), w.opt("wave") == "1") {
                                set(w.withOpt("wave", if (it) "1" else null))
                            }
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
                    else -> {}
                }

                FilledTonalButton(
                    { vm.removeWidget(w.id) },
                    ButtonDefaults.shapes(),
                    Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer),
                ) {
                    Ico(Res.drawable.ic_delete, size = 20.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Remove")
                }
            }
        }
    }
}

/** Which desktop a remote widget acts on, and what it does there. */
@Composable
private fun RemoteFields(vm: MainViewModel, w: Widget, set: (Widget) -> Unit) {
    val pcs = vm.link.pcs
    val conn = vm.link.pc(w.src)
    if (pcs.size > 1 || conn == null) {
        Field("Desktop") {
            if (pcs.isEmpty()) Text("Pair a desktop in Settings", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Choice(pcs.map { it.pc.id to it.pc.name }, w.src.orEmpty()) { set(w.withOpt("src", it)) }
        }
    }
    // Won't work until something is set up on that desktop: the button opens it there.
    if (conn != null && conn.status == LinkStatus.ONLINE) conn.setup.forType(w.type.name)?.let { n ->
        SetupNotice(n, conn.pc.name) { vm.link.openSetup(conn.pc.id, n.id) }
    }
    when (w.type) {
        WidgetType.PC_COMMAND -> Field("Command") {
            Column {
                conn?.commands?.forEach { cmd ->
                    MenuItem(Res.drawable.ic_g_terminal, cmd.name, selected = cmd.id == w.opt("cmd")) { set(w.withOpt("cmd", cmd.id)) }
                }
                if (conn != null) MenuItem(Res.drawable.ic_add, "New command") { vm.panel = Panel.NewCommand(w.id) }
            }
        }
        WidgetType.PC_KEYS -> {
            val text = w.opt("mode") == "text"
            Field("Sends") { Choice(listOf(false to "Shortcut", true to "Text"), text) { set(w.withOpt("mode", if (it) "text" else null)) } }
            if (text) {
                var value by remember(w.id) { mutableStateOf(w.opt("text").orEmpty()) }
                KeyboardField("Text") {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it.take(2000); set(w.withOpt("text", value.ifEmpty { null })) },
                        placeholder = { Text("Text") },
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                var value by remember(w.id) { mutableStateOf(w.opt("keys").orEmpty()) }
                val valid = value.isBlank() || KeyNames.normalize(value) != null
                KeyboardField("ctrl+shift+m") {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it.take(60); KeyNames.normalize(value)?.let { k -> set(w.withOpt("keys", k)) } },
                        placeholder = { Text("ctrl+shift+m") },
                        isError = !valid,
                        singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SwitchLine("Hold while pressed", w.opt("hold") == "1") { set(w.withOpt("hold", if (it) "1" else null)) }
            }
        }
        else -> if (w.type.obs && conn != null) ObsFields(conn.obs, w, set) else if (w.type.ai) AiFields(vm, conn?.ai, w)
    }
}

/** An AI usage widget's limit, as named by its desktop ("Claude 5h"), falling back to saved opts. */
private fun aiName(vm: MainViewModel, w: Widget): String? =
    if (!w.type.ai) null
    else vm.link.pc(w.src)?.ai?.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second?.title
        ?: w.opt("title")
        ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(w.opt("ai"), w.opt("win"))

/** Which limit an AI usage widget shows, picked from its desktop's hub in a popup. */
@Composable
private fun AiFields(vm: MainViewModel, ai: dev.ryly.deck.protocol.AiState?, w: Widget) {
    val c = MaterialTheme.colorScheme
    Field("Limit") {
        PickerButton(
            title = aiName(vm, w) ?: "Choose limit",
            isDefault = false,
            onClick = { vm.panel = Panel.PickAiLimit(w.id) },
        ) { Ico(aiProviderIcon(w.opt("ai")), tint = c.onSurface) }
    }
    if (ai != null && !ai.configured) {
        Text(ai.error ?: "AI usage isn't set up on this desktop", color = c.onSurfaceVariant)
    }
}

/** What an OBS widget acts on, from its desktop's OBS. */
@Composable
private fun ObsFields(obs: ObsState, w: Widget, set: (Widget) -> Unit) {
    val scene = w.opt("scene")
    @Composable
    fun Pick(title: String, icon: DrawableResource, options: List<String>, current: String?, onPick: (String) -> Unit) = Field(title) {
        Column {
            // Keep a choice that OBS doesn't have (right now) visible.
            (if (current != null && current !in options) listOf(current) + options else options).forEach { o ->
                MenuItem(icon, o, selected = o == current) { onPick(o) }
            }
        }
    }
    if (!obs.connected) Text("OBS isn't connected", color = MaterialTheme.colorScheme.onSurfaceVariant)
    when (w.type) {
        WidgetType.OBS_SCENE -> Pick("Scene", Res.drawable.ic_g_slideshow, obs.scenes.map { it.name }, scene) { set(w.withOpt("scene", it)) }
        WidgetType.OBS_SOURCE -> {
            Pick("Scene", Res.drawable.ic_g_slideshow, obs.scenes.map { it.name }, scene) { n ->
                set(w.withOpt("scene", n).withOpt("source", w.opt("source")?.takeIf { obs.source(n, it) != null }))
            }
            if (scene != null) {
                Pick("Source", Res.drawable.ic_g_layers, obs.scenes.find { it.name == scene }?.sources?.map { it.name }.orEmpty(), w.opt("source")) {
                    set(w.withOpt("source", it))
                }
            }
        }
        WidgetType.OBS_VOLUME -> {
            Pick("Input", Res.drawable.ic_g_graphic_eq, obs.inputs.map { it.name }, w.opt("input")) { set(w.withOpt("input", it)) }
            SwitchLine("Levels", w.opt("meter") == "1") { set(w.withOpt("meter", if (it) "1" else null)) }
        }
        WidgetType.OBS_TIMER -> Field("Shows") {
            Choice(ObsTimer.entries.map { it to it.title }, ObsTimer.of(w.opt("of"))) { set(w.withOpt("of", it.key)) }
        }
        else -> {}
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
private fun SwitchLine(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
private fun Field(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        content()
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
    val entry = dev.ryly.deck.web.pluginEntry(w, vm.plugins.plugins)
    if (entry == null) {
        // The manifest hasn't loaded, or no longer has this widget: it keeps running as it was added.
        if (vm.plugins.plugins.find { it.url == w.opt("plugin") }?.manifest != null) {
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
                        placeholder = { Text(o.default ?: o.title) },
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

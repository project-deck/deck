package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.WidgetType
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalHapticFeedback
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.LOCAL_SOURCE
import dev.ryly.deck.protocol.CommandDto
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.ryly.deck.data.src
import dev.ryly.deck.sys.Root
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the last non-null value so a panel's content survives its exit animation. */
private class Last<T> { var value: T? = null }

@Composable
fun BoxScope.Panels(vm: MainViewModel) {
    val last = remember { Last<Panel>() }
    vm.panel?.let { last.value = it }
    // Hidden while a widget is carried out of it, and through its exit once that's dropped.
    var carried by remember { mutableStateOf(false) }
    LaunchedEffect(vm.carry) { if (vm.carry != null) carried = true }
    LaunchedEffect(vm.panel) { if (vm.panel != null && vm.carry == null) carried = false }
    val bare = last.value is Panel.Brightness || last.value is Panel.Volume
    Overlay(
        vm.panel != null,
        onDismiss = { vm.panel = null },
        hidden = vm.carry != null || (vm.panel == null && carried),
        bare = bare,
    ) {
        when (val p = last.value) {
            Panel.Brightness -> {
                val v by vm.device.brightness.collectAsState()
                SliderPanel(v, vm.device::setBrightness, Res.drawable.ic_brightness_high)
            }
            Panel.Volume -> {
                val v by vm.device.volume.collectAsState()
                SliderPanel(v, vm.device::setVolume, if (v <= 0f) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up)
            }
            Panel.Power -> PowerPanel(vm)
            is Panel.AppOptions -> AppOptionsPanel(vm, p)
            is Panel.HideApp -> HideAppPanel(vm, p)
            is Panel.AddWidget -> AddWidgetPanel(vm, p)
            is Panel.PickIcon -> vm.layout.widgets.find { it.id == p.widget }?.let { IconPickerPanel(vm, it, badge = p.badge) }
            is Panel.PickApp -> vm.layout.widgets.find { it.id == p.widget }?.let { AppPickerPanel(vm, it) }
            is Panel.NewCommand -> vm.layout.widgets.find { it.id == p.widget }?.let { NewCommandPanel(vm, it) }
            is Panel.PageSettings -> PageSettingsPanel(vm, p.page)
            is Panel.DeletePage -> DeletePagePanel(vm, p.page)
            null -> {}
        }
    }
}

@Composable
private fun SliderPanel(value: Float, onChange: (Float) -> Unit, icon: DrawableResource) {
    BigSlider(
        value, onChange, icon, AccentColors(
            MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
        ),
        Modifier.size(width = 560.dp, height = 112.dp).focusRequester(autoFocus()),
        vertical = false,
        corner = 32.dp,
        handle = true,
    )
}

/** Big shaped action used by the power and add-widget panels. */
@Composable
fun ShapeAction(
    icon: DrawableResource,
    label: String,
    shape: Shape,
    container: Color,
    content: Color,
    modifier: Modifier = Modifier,
    size: Dp = 116.dp,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused by interaction.collectIsFocusedAsState()
    val p by animateFloatAsState(if (pressed) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "p")
    Column(
        modifier.width(size + 24.dp).clickable(interaction, null, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(size)
                .graphicsLayer { rotationZ = 25f * p; scaleX = 1f - 0.08f * p; scaleY = 1f - 0.08f * p }
                .focusRing(focused, shape)
                .clip(shape)
                .background(container),
            contentAlignment = Alignment.Center,
        ) { Ico(icon, Modifier.graphicsLayer { rotationZ = -25f * p }, tint = content, size = size * 0.34f) }
        Spacer(Modifier.height(12.dp))
        Text(
            label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun PowerPanel(vm: MainViewModel) {
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    fun act(block: suspend () -> Unit) { vm.panel = null; scope.launch { block() } }
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(8.dp)) {
        ShapeAction(Res.drawable.ic_bedtime, "Sleep", MaterialShapes.Cookie9Sided.toShape(), c.secondaryContainer, c.onSecondaryContainer,
            Modifier.focusRequester(autoFocus())) { act { Root.sleep() } }
        ShapeAction(Res.drawable.ic_restart_alt, "Restart", MaterialShapes.Clover4Leaf.toShape(), c.tertiaryContainer, c.onTertiaryContainer) {
            act { Root.reboot() }
        }
        ShapeAction(Res.drawable.ic_power_settings_new, "Power off", MaterialShapes.SoftBurst.toShape(), c.errorContainer, c.onErrorContainer) {
            act { Root.shutdown() }
        }
    }
}

@Composable
private fun AppHeader(app: dev.ryly.deck.data.AppEntry) {
    Row(Modifier.padding(start = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape())) { AppIcon(app.icon, Modifier.size(64.dp)) }
        Spacer(Modifier.width(16.dp))
        Text(app.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppOptionsPanel(vm: MainViewModel, p: Panel.AppOptions) {
    val app = p.app
    val hidden = app.pkg in vm.appPrefs.hideRecent || app.pkg in vm.appPrefs.hideAll
    val game = vm.isGame(app)
    fun close(block: () -> Unit) { vm.panel = null; block() }
    Column(Modifier.width(400.dp)) {
        AppHeader(app)
        MenuItem(Res.drawable.ic_open_in_new, "Open", Modifier.focusRequester(autoFocus())) { vm.launch(app) }
        MenuItem(Res.drawable.ic_info, "App info") { close { vm.apps.openInfo(app) } }
        if (hidden) {
            MenuItem(Res.drawable.ic_visibility, "Unhide") { close { vm.unhide(app) } }
        } else {
            MenuItem(Res.drawable.ic_visibility_off, "Hide") { vm.panel = Panel.HideApp(app) }
        }
        MenuItem(
            if (game) Res.drawable.ic_apps else Res.drawable.ic_sports_esports,
            if (game) "Move to Software" else "Move to Games",
        ) { close { vm.moveTab(app) } }
        MenuItem(Res.drawable.ic_delete, "Uninstall", danger = true) { close { vm.apps.uninstall(app) } }
    }
}

@Composable
private fun HideAppPanel(vm: MainViewModel, p: Panel.HideApp) {
    val app = p.app
    fun close(block: () -> Unit) { vm.panel = null; block() }
    Column(Modifier.width(400.dp)) {
        AppHeader(app)
        MenuItem(Res.drawable.ic_schedule, "Hide from recents", Modifier.focusRequester(autoFocus())) { close { vm.hideRecent(app) } }
        MenuItem(Res.drawable.ic_visibility_off, "Hide everywhere") { close { vm.hideEverywhere(app) } }
        MenuItem(Res.drawable.ic_close, "Cancel") { vm.panel = Panel.AppOptions(app) }
    }
}

/** Colors of one deck page: inherit Home's, or its own. */
@Composable
private fun PageSettingsPanel(vm: MainViewModel, page: Int) {
    val info = vm.layout.pageInfo.getOrNull(page) ?: return
    val own = info.look
    Column(Modifier.width(760.dp)) {
        Text(
            "Page ${page + 1}", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
        )
        ChoiceRow("Theme", listOf(false to "Inherit from Home", true to "Override"), own != null) { override ->
            vm.setPageLook(page, if (override) own ?: vm.settings.home else null)
        }
        AnimatedVisibility(own != null) {
            Column {
                val look = own ?: vm.settings.home
                LookRows(look) { vm.setPageLook(page, it) }
            }
        }
    }
}

/** Name and command line for a new desktop command; it's stored on the desktop and picked for [w]. */
@Composable
private fun NewCommandPanel(vm: MainViewModel, w: Widget) {
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    Column(Modifier.width(560.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("New command", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp))
        OutlinedTextField(
            name, { name = it.take(40) }, Modifier.fillMaxWidth().focusRequester(autoFocus()),
            placeholder = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(20.dp),
        )
        OutlinedTextField(
            command, { command = it.take(2000) }, Modifier.fillMaxWidth(),
            placeholder = { Text("Command") }, minLines = 3, shape = RoundedCornerShape(20.dp),
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
        )
        MenuItem(Res.drawable.ic_check, "Save") {
            val src = w.src ?: return@MenuItem
            if (command.isBlank()) return@MenuItem
            val cmd = CommandDto(java.util.UUID.randomUUID().toString(), name.ifBlank { command.take(24) }, command)
            vm.link.saveCommand(src, cmd)
            vm.updateWidget(w.withOpt("cmd", cmd.id))
            vm.panel = null
        }
    }
}

@Composable
private fun DeletePagePanel(vm: MainViewModel, page: Int) {
    val n = vm.layout.onPage(page).size
    Column(Modifier.width(420.dp)) {
        Text(
            if (n == 1) "Delete page and its widget?" else "Delete page and its $n widgets?",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 8.dp, bottom = 16.dp),
        )
        MenuItem(Res.drawable.ic_close, "Cancel", Modifier.focusRequester(autoFocus())) { vm.panel = null }
        MenuItem(Res.drawable.ic_delete, "Delete", danger = true) {
            vm.panel = null
            vm.removePage(page)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddWidgetPanel(vm: MainViewModel, p: Panel.AddWidget) {
    var query by remember { mutableStateOf("") }
    // Widget sources: this device ("" key), then each paired desktop (its id). Web widgets need
    // URLs, so they're added from a desktop's editor (docs/widgets.md).
    val sources = listOf("" to LOCAL_SOURCE) + vm.link.pcs.map { it.pc.id to it.pc.name }
    var source by remember { mutableStateOf<String?>(null) } // null = all
    val c = MaterialTheme.colorScheme
    val q = query.trim()
    fun shown(t: WidgetType, name: String, src: String) =
        (source == null || src == source) && (q.isEmpty() || name.contains(q, ignoreCase = true) || t.title.contains(q, ignoreCase = true))
    // Removed widgets keep their settings for a day; they come first.
    val removed = vm.layout.pruned().parked.filter { shown(it.type, parkedName(vm, it), it.src.orEmpty()) }
    val groups = sources.map { (key, title) ->
        Triple(key, title, WidgetType.entries.filter { it.remote == key.isNotEmpty() && !it.web && shown(it, it.title, key) })
    }.filter { it.third.isNotEmpty() }
    fun make(t: WidgetType, src: String) = vm.newWidget(t).let { if (src.isEmpty()) it else it.withOpt("src", src) }
    /** Close the panel; if the page was full, overflow mode has taken over. */
    fun added(w: Widget?) {
        vm.panel = null
        if (w != null) vm.editingWidget = w.id
    }
    var first = true
    /** Gamepad focus starts on the first tile. */
    @Composable
    fun firstFocus(): Modifier = if (first) { first = false; Modifier.focusRequester(autoFocus()) } else Modifier

    Row(Modifier.height(420.dp)) {
        // Sidebar: search, then filters.
        Column(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(32) },
                placeholder = { Text("Search") },
                leadingIcon = { Ico(Res.drawable.ic_search) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton({ query = "" }) { Ico(Res.drawable.ic_close) } }
                } else null,
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            NavItem(Res.drawable.ic_widgets, "All", source == null, Modifier) { source = null }
            sources.forEach { (key, title) ->
                NavItem(if (key.isEmpty()) Res.drawable.ic_sports_esports else Res.drawable.ic_g_computer, title, source == key, Modifier) { source = key }
            }
        }
        Spacer(Modifier.width(24.dp))
        Box(Modifier.width(600.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (groups.isEmpty() && removed.isEmpty()) {
                Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 56.dp)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (removed.isNotEmpty()) {
                        SectionHeader("Recently removed")
                        TileFlow {
                            removed.forEach { w ->
                                key(w.id) {
                                    ShapeAction(
                                        parkedIcon(w), parkedName(vm, w), tileShape(w.type),
                                        c.tertiaryContainer, c.onTertiaryContainer,
                                        firstFocus().then(carryOut(vm) { w }),
                                        size = 84.dp,
                                    ) { added(vm.addParked(w, p.cell)) }
                                }
                            }
                        }
                    }
                    groups.forEach { (src, title, types) ->
                        SectionHeader(title)
                        TileFlow {
                            types.forEach { t ->
                                key(t) {
                                    ShapeAction(
                                        t.iconRes, t.title, tileShape(t), c.secondaryContainer, c.onSecondaryContainer,
                                        firstFocus().then(carryOut(vm) { make(t, src) }),
                                        size = 84.dp,
                                    ) { added(vm.addWidget(make(t, src), p.cell)) }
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
private fun SectionHeader(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 12.dp),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileFlow(content: @Composable () -> Unit) {
    FlowRow(
        Modifier.padding(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        maxItemsInEachRow = 5,
    ) { content() }
}

private val TILE_SHAPES = listOf(
    MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
    MaterialShapes.Cookie6Sided, MaterialShapes.Pill, MaterialShapes.Sunny,
)

@Composable
private fun tileShape(t: WidgetType) = TILE_SHAPES[t.ordinal % TILE_SHAPES.size].toShape()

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
    w.label.ifBlank { if (w.type == WidgetType.APP) widgetApp(vm, w)?.label ?: w.type.title else w.type.title }

private fun parkedIcon(w: Widget): DrawableResource = w.glyph ?: defaultGlyph(w)

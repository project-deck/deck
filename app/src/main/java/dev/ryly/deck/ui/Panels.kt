package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.border
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.platform.LocalContext
import dev.ryly.deck.web.ImageStore
import kotlinx.coroutines.Dispatchers
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Switch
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
        closeButton = last.value !is Panel.AppOptions && last.value !is Panel.HideApp && last.value !is Panel.EditApp &&
            last.value !is Panel.DeletePhotos,
        blocked = openChoice != null,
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
            Panel.GalleryAlbums -> GalleryAlbumsPanel(vm)
            Panel.QuickButtons -> QuickButtonsPanel(vm)
            is Panel.DeletePhotos -> DeletePhotosPanel(vm, p.ids)
            is Panel.AppOptions -> AppOptionsPanel(vm, p)
            is Panel.HideApp -> HideAppPanel(vm, p)
            is Panel.EditApp -> EditAppPanel(vm, p)
            is Panel.AddWidget -> AddWidgetPanel(vm, p)
            is Panel.PickIcon -> vm.layout.widgets.find { it.id == p.widget }?.let { IconPickerPanel(vm, it, badge = p.badge) }
            is Panel.PickApp -> vm.layout.widgets.find { it.id == p.widget }?.let { AppPickerPanel(vm, it) }
            is Panel.PickEntity -> vm.layout.widgets.find { it.id == p.widget }?.let { EntityPickerPanel(vm, it) }
            is Panel.PickAiLimit -> vm.layout.widgets.find { it.id == p.widget }?.let { AiLimitPickerPanel(vm, it) }
            Panel.AddDesktop -> AddDesktopPanel(vm)
            is Panel.HaSetup -> HaSetupPanel(vm, p)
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
private fun AppHeader(app: dev.ryly.deck.data.AppEntry, title: (@Composable () -> Unit)? = null) {
    Row(Modifier.padding(start = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        // Same rounded square as the launcher tiles.
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(10))) { AppIcon(app.icon, Modifier.size(64.dp), fill = app.fillIcon) }
        Spacer(Modifier.width(16.dp))
        Column {
            title?.invoke() ?: Text(app.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (app.isShortcut && (app.hostIcon != null || app.hostLabel != null)) Row(
                Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                app.hostIcon?.let { Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))) { AppIcon(it, Modifier.fillMaxSize()) } }
                app.hostLabel?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun AppOptionsPanel(vm: MainViewModel, p: Panel.AppOptions) {
    val app = p.app
    val hidden = app.prefKey in vm.appPrefs.hideRecent || app.prefKey in vm.appPrefs.hideAll
    val game = vm.isGame(app)
    fun close(block: () -> Unit) { vm.panel = null; block() }
    Column(Modifier.width(400.dp)) {
        AppHeader(app)
        MenuItem(Res.drawable.ic_g_edit, "Edit", Modifier.focusRequester(autoFocus())) { vm.panel = Panel.EditApp(app) }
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
        if (app.isShortcut) {
            MenuItem(Res.drawable.ic_delete, "Remove", danger = true) { close { vm.apps.unpin(app) } }
        } else {
            MenuItem(Res.drawable.ic_delete, "Uninstall", danger = true) { close { vm.apps.uninstall(app) } }
        }
    }
}

/** Name and icon overrides for an app or shortcut. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditAppPanel(vm: MainViewModel, p: Panel.EditApp) {
    val app = vm.appList.find { it.key == p.app.key } ?: p.app
    var field by remember(p.app.key) { mutableStateOf(TextFieldValue(app.label)) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            val bytes = runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readNBytes(ImageStore.MAX_IMAGE_BYTES + 1) }
            }.getOrNull()?.takeIf { it.size <= ImageStore.MAX_IMAGE_BYTES }
            vm.setAppIcon(app, bytes)
        }
    }
    // Focus never gets lost: the title is only focusable while renaming, and focus goes back
    // to "Edit name" when the keyboard closes (Done, Back or tapping elsewhere) or after Reset.
    var editing by remember { mutableStateOf(false) }
    var imeSeen by remember { mutableStateOf(false) }
    val editBtn = remember { FocusRequester() }
    val titleFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.isImeVisible
    fun finish(refocus: Boolean = true) {
        if (!editing) return
        editing = false
        imeSeen = false
        if (field.text.isBlank()) field = TextFieldValue(app.originalLabel)
        vm.renameApp(app, field.text.trim())
        keyboard?.hide()
        if (refocus) runCatching { editBtn.requestFocus() }
    }
    LaunchedEffect(editing) {
        if (editing) {
            field = field.copy(selection = TextRange(field.text.length))
            runCatching { titleFocus.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(imeVisible, editing) {
        if (!editing) return@LaunchedEffect
        if (imeVisible) imeSeen = true else if (imeSeen) finish()
    }
    val c = MaterialTheme.colorScheme
    Column(Modifier.width(400.dp)) {
        AppHeader(app) {
            BasicTextField(
                field, { field = it.copy(text = it.text.take(60).replace("\n", "")) },
                Modifier
                    .fillMaxWidth()
                    .focusRequester(titleFocus)
                    .focusProperties { canFocus = editing }
                    .onFocusChanged { if (!it.isFocused && editing) finish(refocus = false) }
                    // Gamepad B arrives as Back through the activity, not the keyboard; it would close
                    // the whole panel. Here it confirms the name and returns to the rows instead.
                    .onPreviewKeyEvent {
                        if (editing && it.key == Key.Back) { if (it.type == KeyEventType.KeyUp) finish(); true } else false
                    },
                enabled = editing,
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = c.onSurface),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { finish() }),
                decorationBox = { inner ->
                    Box(
                        Modifier
                            .then(if (editing) Modifier.border(2.dp, c.primary, RoundedCornerShape(10.dp)) else Modifier)
                            .padding(horizontal = if (editing) 8.dp else 0.dp, vertical = if (editing) 4.dp else 0.dp),
                    ) { inner() }
                },
            )
        }
        MenuItem(Res.drawable.ic_g_edit, "Edit name", Modifier.focusRequester(editBtn).focusRequester(autoFocus())) { editing = true }
        MenuItem(Res.drawable.ic_g_image, "Choose icon") {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        if (app.label != app.originalLabel || app.customIcon) {
            MenuItem(Res.drawable.ic_restart_alt, "Reset") {
                vm.resetApp(app)
                field = TextFieldValue(app.originalLabel)
                // This row disappears; move focus before it does.
                runCatching { editBtn.requestFocus() }
            }
        }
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
        ChoiceRow("Colors", listOf(false to "Same as Home", true to "Custom"), own != null) { override ->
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
    // Widget sources: this device ("" key), Home Assistant instance(s), then each paired desktop (its id). Web
    // widgets need URLs, so they're added from a desktop's editor (docs/widgets.md).
    val haInstances = vm.web.ha.status.allInstances
    val haSources = when (haInstances.size) {
        0 -> listOf(HA_SOURCE to "Home Assistant")
        1 -> listOf("$HA_SOURCE:${haInstances[0].id}" to "Home Assistant")
        else -> haInstances.map { "$HA_SOURCE:${it.id}" to it.displayName }
    }
    val sources = listOf("" to LOCAL_SOURCE) + haSources + vm.link.pcs.map { it.pc.id to it.pc.name }
    var source by remember { mutableStateOf<String?>(null) } // null = all
    val c = MaterialTheme.colorScheme
    val q = query.trim()
    fun isHaSource(key: String) = key == HA_SOURCE || key.startsWith("$HA_SOURCE:")
    fun haSourceId(key: String): String? = key.removePrefix("$HA_SOURCE:").takeIf { key.startsWith("$HA_SOURCE:") }
    fun widgetSourceKey(w: Widget): String = when {
        w.type.ha -> {
            val id = w.opt("ha")?.takeIf { it.isNotBlank() } ?: haInstances.firstOrNull()?.id
            if (id != null) "$HA_SOURCE:$id" else HA_SOURCE
        }
        else -> w.src.orEmpty()
    }
    fun shown(t: WidgetType, name: String, src: String) =
        (source == null || src == source) && (q.isEmpty() || name.contains(q, ignoreCase = true) || t.title.contains(q, ignoreCase = true))
    // Removed widgets keep their settings for a day; they come first.
    val removed = vm.layout.pruned().parked.filter { shown(it.type, parkedName(vm, it), widgetSourceKey(it)) }
    val groups = sources.map { (key, title) ->
        val types = when {
            isHaSource(key) -> WidgetType.entries.filter { it.ha }
            else -> WidgetType.entries.filter { it.remote == key.isNotEmpty() && !it.web }
        }
        Triple(key, title, types.filter { shown(it, it.title, key) })
    }.filter { it.third.isNotEmpty() }
    val haReady = haInstances.isNotEmpty()
    fun make(t: WidgetType, src: String) = vm.newWidget(t).let {
        when {
            src.isEmpty() -> it
            t.ha -> haSourceId(src)?.let { id -> it.withOpt("ha", id) } ?: it
            else -> it.withOpt("src", src)
        }
    }.let { w ->
        // AI usage starts on the desktop's first limit (the sidebar picks another).
        val a = if (t.ai) vm.link.pc(src)?.ai?.accounts?.firstOrNull { it.windows.isNotEmpty() } else null
        val first = a?.windows?.firstOrNull()
        if (a == null || first == null) w else w.withOpt("ai", a.provider).withOpt("win", first.id).withOpt("title", first.title)
    }
    /** Close the panel; if the page was full, overflow mode has taken over. An HA widget asks for its entity next. */
    fun added(w: Widget?) {
        vm.panel = if (w != null && w.type.ha) Panel.PickEntity(w.id) else null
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
                val icon = when {
                    key.isEmpty() -> Res.drawable.ic_sports_esports
                    isHaSource(key) -> Res.drawable.ic_home
                    else -> Res.drawable.ic_g_computer
                }
                NavItem(icon, title, source == key, Modifier) { source = key }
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
                        // Home Assistant offers to connect first.
                        if (src == HA_SOURCE && !haReady) {
                            TileFlow {
                                ShapeAction(
                                    Res.drawable.ic_home, "Connect", tileShape(WidgetType.HA_BUTTON), c.tertiaryContainer, c.onTertiaryContainer,
                                    firstFocus(), size = 84.dp,
                                ) { vm.panel = Panel.HaSetup(returnToAddWidget = true) }
                            }
                            return@forEach
                        }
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

/** Add widget's Home Assistant source key (desktops use their ids). */
private const val HA_SOURCE = "ha"

/** Settings -> Quick bar -> Buttons: one switch per button that can be hidden. */
@Composable
private fun QuickButtonsPanel(vm: MainViewModel) {
    Column(Modifier.width(560.dp)) {
        Text("Quick bar buttons", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp))
        Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
            QUICK_BUTTONS.forEachIndexed { i, (q, label) ->
                val s = vm.settings
                val shown = q !in s.hiddenQuickButtons
                SettingRow(
                    label,
                    modifier = if (i == 0) Modifier.focusRequester(autoFocus()) else Modifier,
                    onClick = {
                        vm.updateSettings(s.copy(hiddenQuickButtons = if (shown) s.hiddenQuickButtons + q else s.hiddenQuickButtons - q))
                    },
                ) { Switch(shown, null) }
            }
        }
    }
}

/** Settings -> Screenshot albums: one switch per album Gallery can show. */
@Composable
private fun GalleryAlbumsPanel(vm: MainViewModel) {
    LaunchedEffect(Unit) { vm.refreshPhotos() }
    val albums = remember(vm.photoList) { dev.ryly.deck.data.PhotoRepository.albums(vm.photoList) }
    Column(Modifier.width(560.dp)) {
        Text("Screenshot albums", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp))
        if (albums.isEmpty()) {
            Text(
                "No albums yet.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        } else {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                albums.forEachIndexed { i, a ->
                    val shown = vm.albumShown(a.key)
                    SettingRow(
                        a.name,
                        modifier = if (i == 0) Modifier.focusRequester(autoFocus()) else Modifier,
                        description = "${a.count} · ${a.key.trimEnd('/')}",
                        onClick = { vm.setAlbumShown(a.key, !shown) },
                    ) { Switch(shown, null) }
                }
            }
        }
    }
}

@Composable
private fun DeletePhotosPanel(vm: MainViewModel, ids: List<Long>) {
    Column(Modifier.width(420.dp)) {
        Text(
            if (ids.size == 1) "Delete photo?" else "Delete ${ids.size} photos?",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 8.dp, bottom = 16.dp),
        )
        MenuItem(Res.drawable.ic_close, "Cancel", Modifier.focusRequester(autoFocus())) { vm.panel = null }
        MenuItem(Res.drawable.ic_delete, "Delete", danger = true) {
            vm.panel = null
            vm.deletePhotos(ids)
        }
    }
}

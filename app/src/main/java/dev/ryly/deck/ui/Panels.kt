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
import dev.ryly.deck.ui.common.glyph
import dev.ryly.deck.ui.common.*
import dev.ryly.deck.data.primarySource

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Switch
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.OutlinedTextField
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
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.protocol.CommandDto
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.ryly.deck.sys.SystemActions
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
        // Back goes up one level: from Add widget's list of every removed widget to the rest of the
        // list, and from Edit or Hide to the app's options.
        onBack = {
            vm.panel = when (val p = vm.panel) {
                is Panel.AddWidget -> p.takeIf { it.allRemoved }?.copy(allRemoved = false)
                is Panel.EditApp -> Panel.AppOptions(vm.appList.find { it.key == p.app.key } ?: p.app)
                is Panel.HideApp -> Panel.AppOptions(p.app)
                else -> null
            }
        },
        hidden = vm.carry != null || (vm.panel == null && carried),
        bare = bare,
        sheet = last.value is Panel.AddWidget,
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
            is Panel.PickEntity -> vm.layout.widgets.find { it.id == p.widget }?.let { EntityPickerPanel(vm, it, p) }
            is Panel.PickAiLimit -> vm.layout.widgets.find { it.id == p.widget }?.let { AiLimitPickerPanel(vm, it, addToComposite = p.addToComposite) }
            is Panel.EditPreset -> vm.layout.widgets.find { it.id == p.widget }?.let { PresetEditorPanel(vm, it, p.itemId, p.groupId) }
            is Panel.EditStackItem -> vm.layout.widgets.find { it.id == p.widget }?.let { StackItemEditorPanel(vm, it, p.itemId) }
            is Panel.AddCompositeItem -> vm.layout.widgets.find { it.id == p.widget }?.let { AddCompositeItemPanel(vm, it, p.groupId) }
            Panel.AddDesktop -> AddDesktopPanel(vm)
            is Panel.HaSetup -> HaSetupPanel(vm, p)
            is Panel.AddPlugin -> AddPluginPanel(vm, p)
            is Panel.NewCommand -> vm.layout.widgets.find { it.id == p.widget }?.let { NewCommandPanel(vm, it) }
            is Panel.PageSettings -> PageSettingsPanel(vm, p.page)
            is Panel.DeletePage -> DeletePagePanel(vm, p.page)
            Panel.Update -> UpdatePanel()
            is Panel.WhatsNew -> WhatsNewPanel(p.releases)
            null -> {}
        }
    }
}

@Composable
private fun SliderPanel(value: Float, onChange: (Float) -> Unit, icon: DrawableResource) {
    BigSlider(
        value, onChange, icon.glyph, AccentColors(
            MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
        ),
        Modifier.size(width = 560.dp, height = 112.dp).focusRequester(autoFocus()),
        vertical = false,
        corner = 32.dp,
        showValueOnTouch = true,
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
            // Without a way to lock, Sleep blanks the screen.
            Modifier.focusRequester(autoFocus())) { act { if (!SystemActions.lock()) vm.idle = dev.ryly.deck.Idle.OFF } }
        // Without a shell these open Android's power menu, and without accessibility they can't work.
        if (vm.access.canPowerMenu) {
            ShapeAction(Res.drawable.ic_restart_alt, "Restart", MaterialShapes.Clover4Leaf.toShape(), c.tertiaryContainer, c.onTertiaryContainer) {
                act { SystemActions.reboot() }
            }
            ShapeAction(Res.drawable.ic_power_settings_new, "Power off", MaterialShapes.SoftBurst.toShape(), c.errorContainer, c.onErrorContainer) {
                act { SystemActions.shutdown() }
            }
        }
    }
}

@Composable
private fun AppHeader(app: dev.ryly.deck.data.AppEntry, title: (@Composable () -> Unit)? = null) {
    Row(Modifier.padding(start = 18.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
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
            KeyboardField(app.originalLabel) {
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

/** Colors of one deck page: Home's, or its own custom theme. */
@Composable
private fun PageSettingsPanel(vm: MainViewModel, page: Int) {
    val info = vm.layout.pageInfo.getOrNull(page) ?: return
    val own = info.look
    Column(Modifier.width(520.dp)) {
        Text(
            "Page ${page + 1}", style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
        )
        // Off, the page follows Home's colors (Settings → Appearance).
        SwitchRow("Use custom theme", own != null) { custom ->
            vm.setPageLook(page, if (custom) vm.settings.home else null)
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
        Text("New command", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp))
        Field("Name") {
            KeyboardField("Name") {
                OutlinedTextField(
                    name, { name = it.take(40) }, Modifier.fillMaxWidth().focusRequester(autoFocus()),
                    singleLine = true, shape = RoundedCornerShape(20.dp),
                )
            }
        }
        Field("Command") {
            KeyboardField("Command") {
                OutlinedTextField(
                    command, { command = it.take(2000) }, Modifier.fillMaxWidth(),
                    minLines = 3, shape = RoundedCornerShape(20.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                )
            }
        }
        MenuItem(Res.drawable.ic_check, "Save") {
            val desk = w.desktopId ?: return@MenuItem
            if (command.isBlank()) return@MenuItem
            val cmd = CommandDto(java.util.UUID.randomUUID().toString(), name.ifBlank { command.take(24) }, command)
            vm.link.saveCommand(desk, cmd)
            val src = w.visual.primarySource as? Source.Desktop
            if (src != null) vm.updateWidget(w.copy(visual = w.visual.withPrimarySource(src.copy(arg = cmd.id))))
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
            modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
        )
        MenuItem(Res.drawable.ic_close, "Cancel", Modifier.focusRequester(autoFocus())) { vm.panel = null }
        MenuItem(Res.drawable.ic_delete, "Delete", danger = true) {
            vm.panel = null
            vm.removePage(page)
        }
    }
}

/** Settings -> Quick bar -> Buttons: one switch per button that can be hidden. */
@Composable
private fun QuickButtonsPanel(vm: MainViewModel) {
    Column(Modifier.width(440.dp)) {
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
            modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
        )
        MenuItem(Res.drawable.ic_close, "Cancel", Modifier.focusRequester(autoFocus())) { vm.panel = null }
        MenuItem(Res.drawable.ic_delete, "Delete", danger = true) {
            vm.panel = null
            vm.deletePhotos(ids)
        }
    }
}

package dev.ryly.deck.ui

import dev.ryly.deck.data.HoldToEdit

import dev.ryly.deck.data.PageDotsMode

import dev.ryly.deck.data.StartScreen

import dev.ryly.deck.data.RecentNames

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.ui.common.WizardSteps
import dev.ryly.deck.Panel
import dev.ryly.deck.SettingsSection
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.data.CpuUsageMode
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.QuickButton
import dev.ryly.deck.data.SwipeDown
import dev.ryly.deck.data.SwipeUp
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.UI_SCALE_MAX
import dev.ryly.deck.data.UI_SCALE_MIN
import dev.ryly.deck.data.UI_SCALE_STEP
import dev.ryly.deck.link.FoundPc
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.protocol.DEFAULT_PORT
import dev.ryly.deck.protocol.PLUGIN_SETUP_PREFIX
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The settings tabs, in [SettingsSection] order: everyday ones first, Setup and About last. */
private val SECTIONS = listOf(
    SettingsTab(SettingsSection.APPEARANCE, Res.drawable.ic_palette, "Appearance"),
    SettingsTab(SettingsSection.HOME, Res.drawable.ic_home, "Home"),
    SettingsTab(SettingsSection.DECK, Res.drawable.ic_dashboard, "Deck"),
    SettingsTab(SettingsSection.INTEGRATIONS, Res.drawable.ic_g_extension, "Integrations"),
    SettingsTab(SettingsSection.SETUP, Res.drawable.ic_g_check_circle, "Setup"),
    SettingsTab(SettingsSection.ABOUT, Res.drawable.ic_info, "About"),
)

/** Deck's Settings: the shared settings tabs and pages ([SettingsShell]), and Hidden apps over them. */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current

    BackHandler {
        if (vm.hiddenAppsOpen) vm.hiddenAppsOpen = false else vm.settingsOpen = false
    }

    SettingsShell(
        SECTIONS,
        selected = { vm.settingsSection },
        onSelect = { vm.settingsSection = it },
        onClose = { vm.settingsOpen = false },
        links = listOf(SettingsLink(Res.drawable.ic_android, "Android") { runCatching { context.startActivity(AppRepository.SETTINGS) } }),
        blocked = vm.hiddenAppsOpen,
        covered = vm.panel != null || openChoice != null || vm.hiddenAppsOpen,
        over = {
            val motion = MaterialTheme.motionScheme
            AnimatedVisibility(
                vm.hiddenAppsOpen,
                enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
            ) {
                FocusLayer(blocked = !vm.hiddenAppsOpen, Modifier.fillMaxSize()) {
                    HiddenAppsScreen(vm) { vm.hiddenAppsOpen = false }
                }
            }
        },
    ) { sec ->
        when (sec) {
            SettingsSection.SETUP -> SetupSection(vm)
            SettingsSection.APPEARANCE -> AppearanceSection(vm)
            SettingsSection.HOME -> HomeSection(vm, onOpenHiddenApps = { recents -> vm.hiddenAppsRecents = recents; vm.hiddenAppsOpen = true })
            SettingsSection.DECK -> DeckSection(vm)
            SettingsSection.INTEGRATIONS -> IntegrationsSection(vm)
            SettingsSection.ABOUT -> AboutSection(vm)
        }
    }
}

@Composable
private fun HiddenAppsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val recents = vm.hiddenAppsRecents
    val hiddenPkgs = if (recents) vm.appPrefs.hideRecent else vm.appPrefs.hideAll
    val c = MaterialTheme.colorScheme
    AppBrowserScreen(
        vm = vm,
        includeHidden = true,
        twoTapTouch = false,
        isDim = { it.prefKey in hiddenPkgs },
        onAppClick = { vm.toggleHiddenIn(it, recents) },
        onBack = onBack,
        badge = { app ->
            if (app.prefKey in hiddenPkgs) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(c.surfaceContainerHighest.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center,
                ) { Ico(Res.drawable.ic_visibility_off, tint = c.onSurface, size = 16.dp) }
            }
        },
        headerAction = if (hiddenPkgs.isNotEmpty()) {
            { focusReq, onRight, onDown ->
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    Modifier
                        .height(44.dp)
                        .focusRequester(focusReq)
                        .focusRing(focused, CircleShape, gap = 3.dp)
                        .clip(CircleShape)
                        .background(c.secondaryContainer)
                        .onKeyEvent {
                            if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                            when (it.key) {
                                Key.DirectionRight -> { onRight(); true }
                                Key.DirectionDown -> { onDown(); true }
                                Key.DirectionLeft, Key.DirectionUp -> true
                                else -> false
                            }
                        }
                        .clickable(interaction, ripple()) { vm.unhideAllIn(recents) }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Ico(Res.drawable.ic_visibility, tint = c.onSecondaryContainer, size = 18.dp)
                    Text("Unhide all (${hiddenPkgs.size})", style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer)
                }
            }
        } else null,
    )
}


/** Connected single-select button group. [compact] sizes it to its content (for the end of a row). */
@Composable
fun <T> Choice(
    options: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean = true,
    compact: Boolean = false,
    highlightSelected: Boolean = false,
    onSelect: (T) -> Unit,
) {
    Row(
        if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, (value, label) ->
            val checked = value == selected
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            val activeShape = if (checked) shapes.checkedShape else shapes.shape
            ToggleButton(
                checked = checked,
                onCheckedChange = { onSelect(value) },
                enabled = enabled,
                modifier = (if (compact) Modifier.widthIn(min = 76.dp) else Modifier.weight(1f))
                    .focusRing(highlightSelected && checked, activeShape, gap = 3.dp, width = 3.dp),
                contentPadding = if (!compact && options.size >= 4) PaddingValues(horizontal = 8.dp, vertical = 8.dp) else ButtonDefaults.ContentPadding,
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shapes = shapes,
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun StepperRow(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    SettingRow(title, onStep = { d -> (value + d).takeIf { it in min..max }?.let(onChange) }) { editing ->
        JoinedStepper(value > min, value < max, ring = editing, label = { StepperValue("$value", 56.dp) }) { d ->
            (value + d).takeIf { it in min..max }?.let(onChange)
        }
    }
}

/** UI scale, in [UI_SCALE_STEP] steps. Each step applies at once, so the screen itself is the preview. */
@Composable
internal fun ScaleRow(scale: Float, onChange: (Float) -> Unit) {
    val context = LocalContext.current
    val range = remember(context) { UiScale.range(context) }
    val value = scale.coerceIn(range)
    // A lambda, not a reference to a local fun: Compose can keep a local fun reference from an
    // earlier composition, still holding the scale it saw then.
    val step = { d: Int -> UiScale.step(value, d, range)?.let(onChange); Unit }
    SettingRow("UI scale", onStep = { d -> step(d) }) { editing ->
        JoinedStepper(value > range.start, value < range.endInclusive, ring = editing, label = { StepperValue(UiScale.label(value), 80.dp) }) {
            step(it)
        }
    }
}

/** A stepper's value, a fixed width so the buttons don't move as it changes. */
@Composable
private fun StepperValue(text: String, width: androidx.compose.ui.unit.Dp) = Text(
    text, style = MaterialTheme.typography.titleMedium,
    textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(width),
)

@Composable
private fun ActionRow(
    icon: DrawableResource?,
    title: String,
    description: String? = null,
    detail: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = SettingRow(title, description = description, icon = icon, enabled = enabled, onClick = onClick) {
    if (detail != null) Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}


// --- sections ----------------------------------------------------------------

@Composable
private fun AppearanceSection(vm: MainViewModel) {
    val s = vm.settings
    // Home's colors are also the default for every deck page.
    Group("Colors") {
        LookRows(s.home) { vm.updateSettings(s.copy(home = it)) }
    }
    Group("Size and text") {
        ScaleRow(s.uiScale) { vm.updateSettings(vm.settings.copy(uiScale = it)) }
        SwitchRow("Rounded text", s.roundedText) { vm.updateSettings(s.copy(roundedText = it)) }
    }
}

/** Quick bar buttons in bar order; Settings and Power always show. */
internal val QUICK_BUTTONS = listOf(
    QuickButton.DECK to "Deck mode",
    QuickButton.SWITCHER to "App switcher",
    QuickButton.GALLERY to "Gallery",
    QuickButton.FILES to "Files",
    QuickButton.WIFI to "Wi-Fi",
    QuickButton.BLUETOOTH to "Bluetooth",
    QuickButton.BRIGHTNESS to "Brightness",
    QuickButton.VOLUME to "Volume",
)

@Composable
private fun HomeSection(vm: MainViewModel, onOpenHiddenApps: (recents: Boolean) -> Unit) {
    val s = vm.settings
    // Home screen comes first: with it off, only what works outside Home is left.
    Group("") {
        SwitchRow(
            "Home screen", s.useHome,
            description = if (s.useHome) null else "Deck opens straight to Deck mode.",
        ) { vm.setUseHome(it) }
    }
    if (s.useHome) Group("Recents") {
        ChoiceRow("Recent apps", listOf(8, 12, 16, 24).map { it to "$it" }, s.recentCount) {
            vm.updateSettings(s.copy(recentCount = it))
        }
        ChoiceRow(
            "App names",
            listOf(RecentNames.FOCUSED to "Focused app", RecentNames.ALWAYS to "All apps"),
            s.recentNames,
        ) { vm.updateSettings(s.copy(recentNames = it)) }
    }
    if (s.useHome) {
        Group("Quick bar") {
            SwitchRow("Colorful Quick bar", s.colorfulButtons) { vm.updateSettings(s.copy(colorfulButtons = it)) }
            // Counts only the buttons that can be hidden; Settings and Power always show.
            val total = QUICK_BUTTONS.size
            ActionRow(
                null,
                "Buttons",
                description = "Choose which buttons the Quick bar shows. Settings and Power always show.",
                detail = "${total - s.hiddenQuickButtons.size}/$total",
            ) { vm.panel = Panel.QuickButtons }
        }
        Group("Status bar") {
            ChoiceRow("Clock", listOf(ClockFormat.AUTO to "Auto", ClockFormat.H12 to "12h", ClockFormat.H24 to "24h"), s.clock) {
                vm.updateSettings(s.copy(clock = it))
            }
            SwitchRow("Battery percentage", s.batteryPercent) { vm.updateSettings(s.copy(batteryPercent = it)) }
        }
        Group("Hidden apps") {
            fun count(n: Int) = if (n > 0) "$n hidden" else "None"
            ActionRow(
                null,
                "Hidden from Recents",
                description = "Choose which apps never show in Recents. They stay in All apps.",
                detail = count(vm.appPrefs.hideRecent.size),
                onClick = { onOpenHiddenApps(true) },
            )
            ActionRow(
                null,
                "Hidden everywhere",
                description = "Choose which apps are hidden from both Recents and All apps.",
                detail = count(vm.appPrefs.hideAll.size),
                onClick = { onOpenHiddenApps(false) },
            )
        }
        Group("Gallery") {
            ActionRow(
                null,
                "Screenshot albums",
                description = "Choose which albums Gallery shows. Camera photos are never shown.",
                detail = s.galleryAlbums?.size?.let { if (it > 0) "$it shown" else "None" } ?: "Default",
            ) { vm.panel = Panel.GalleryAlbums }
        }
    }
    Group("Gestures") {
        if (s.useHome) {
            // App switcher only where this device has one (see sys/Access.kt).
            ChoiceRow(
                "Swipe up",
                listOfNotNull(SwipeUp.NONE to "None", SwipeUp.DECK to "Deck mode", (SwipeUp.SWITCHER to "App switcher").takeIf { vm.access.hasSwitcher }),
                if (s.swipeUp == SwipeUp.SWITCHER && !vm.access.hasSwitcher) SwipeUp.NONE else s.swipeUp,
            ) { vm.updateSettings(s.copy(swipeUp = it)) }
            ChoiceRow(
                "Swipe down",
                listOf(SwipeDown.NONE to "None", SwipeDown.NOTIFICATIONS to "Notifications", SwipeDown.QUICK_SETTINGS to "Quick Settings"),
                s.swipeDown,
            ) { vm.updateSettings(s.copy(swipeDown = it)) }
        }
        // Works in every app, so it shows with Home off too. Needs Accessibility (sys/HomeButton.kt).
        val can = vm.access.accessibility
        SettingRow(
            "Home button",
            description = if (can) "Press twice for the App switcher. Hold for brightness and volume."
            else "Needs Accessibility, under Setup.",
            enabled = can,
            onClick = { vm.updateSettings(s.copy(homeButtonShortcuts = !s.homeButtonShortcuts)) },
        ) { Switch(can && s.homeButtonShortcuts, null, enabled = can) }
    }
    if (!s.useHome) return
    // Android's recents, used without root or Shizuku, has no settings here.
    if (vm.access.ownSwitcher) Group("App switcher") {
        // Previews need root; without it the switcher shows big icons, like Recents.
        if (vm.access.switcherPreviews) SwitchRow(
            "App previews",
            s.switcherPreviews,
            description = if (s.switcherPreviews) null else "Show big app icons, like Recents.",
        ) { vm.updateSettings(s.copy(switcherPreviews = it)) }
        ChoiceRow(
            "Close all closes",
            listOf(false to "Apps", true to "Apps and services"),
            s.closeAllBackground,
            description = if (s.closeAllBackground) "Also stops apps running in the background, like music." else null,
        ) { vm.updateSettings(s.copy(closeAllBackground = it)) }
        ChoiceRow(
            "CPU usage",
            listOf(CpuUsageMode.OVERALL to "Overall", CpuUsageMode.PER_CORE to "Per core"),
            s.switcherCpuMode,
            description = if (s.switcherCpuMode == CpuUsageMode.PER_CORE) "100% per core; apps using multiple cores can go over 100%."
            else "0–100% across all cores.",
        ) { vm.updateSettings(s.copy(switcherCpuMode = it)) }
        SwitchRow(
            "Show system memory",
            s.switcherSystemRam,
            description = "Also show the memory Android and other processes use, out of all memory.",
        ) { vm.updateSettings(s.copy(switcherSystemRam = it)) }
        SwitchRow(
            "Show cached memory",
            s.switcherCachedRam,
            description = "Show paused apps Android keeps in memory instead of counting them as free.",
        ) { vm.updateSettings(s.copy(switcherCachedRam = it)) }
    }
    // When idle, then the rarely changed screen Deck starts on.
    Group("When idle") {
        ScreenOffRows(
            offOptions = listOf(0 to "System", 1 to "1m", 2 to "2m", 5 to "5m", 10 to "10m", 30 to "30m"),
            offMin = s.homeOffAfterMin,
            offDescription = if (s.homeOffAfterMin == 0) "Follows Android's screen timeout."
            else "Turn the screen off when it hasn't been touched for this long.",
            method = s.homeScreenOffMethod,
            lockOptions = listOf(0 to "Never", 5 to "5m", 15 to "15m", 30 to "30m", 60 to "1h"),
            lockMin = s.homeSleepAfterMin,
            onOff = { vm.updateSettings(s.copy(homeOffAfterMin = it)) },
            onMethod = { vm.updateSettings(s.copy(homeScreenOffMethod = it)) },
            onLock = { vm.updateSettings(s.copy(homeSleepAfterMin = it)) },
            canLock = vm.access.canLock,
        )
    }
    Group("Startup") {
        ChoiceRow(
            "Start on",
            listOf(StartScreen.HOME to "Home", StartScreen.DECK to "Deck mode"),
            s.startScreen,
            description = "The screen Deck opens to when the device starts.",
        ) { vm.updateSettings(s.copy(startScreen = it)) }
    }
}

@Composable
private fun DeckSection(vm: MainViewModel) {
    val s = vm.settings
    DisposableEffect(Unit) { onDispose { vm.brightnessPreview = null } }
    Group("Layout") {
        ActionRow(Res.drawable.ic_g_edit, "Edit layout") { vm.editLayout() }
        StepperRow("Columns", vm.layout.cols, DeckLayout.COLS.first, DeckLayout.COLS.last) { vm.setGrid(it, vm.layout.rows) }
        StepperRow("Rows", vm.layout.rows, DeckLayout.ROWS.first, DeckLayout.ROWS.last) { vm.setGrid(vm.layout.cols, it) }
        ChoiceRow(
            "Page dots",
            listOf(PageDotsMode.SHOW to "Show", PageDotsMode.SWIPING to "While swiping", PageDotsMode.HIDE to "Hide"),
            s.pageDots,
        ) { vm.updateSettings(s.copy(pageDots = it)) }
        ChoiceRow(
            "Hold to edit",
            listOf(HoldToEdit.SHORT to "Short", HoldToEdit.LONG to "Long", HoldToEdit.LOCKED to "Locked"),
            s.holdToEdit,
            description = when (s.holdToEdit) {
                HoldToEdit.SHORT -> null
                HoldToEdit.LONG -> "Hold for longer to avoid editing by accident."
                HoldToEdit.LOCKED -> "Holding a widget does nothing. Use Edit layout above."
            },
        ) { vm.updateSettings(s.copy(holdToEdit = it)) }
    }
    Group("Sound and vibration") {
        SwitchRow("Tap sounds", s.tapSounds) { vm.setTapSounds(it) }
        ChoiceRow(
            "Sound style",
            listOf(true to "Deck sounds", false to "System taps"),
            s.deckSounds,
            enabled = s.tapSounds,
        ) { vm.updateSettings(s.copy(deckSounds = it)) }
        if (s.tapSounds && s.deckSounds) {
            // Preview on release; the row also reports a finish when it first shows, so skip unchanged values.
            var previewed by remember { mutableFloatStateOf(s.deckSoundVolume) }
            SliderRow(
                "Sound volume", s.deckSoundVolume, 0f..1f,
                onChangeFinished = {
                    val v = vm.settings.deckSoundVolume
                    if (v != previewed) { previewed = v; vm.sounds.play(dev.ryly.deck.sys.DeckSounds.Kind.PRESS, v, vm.settings.deckSoundsAsAlarm) }
                },
            ) { vm.updateSettings(vm.settings.copy(deckSoundVolume = it)) }
            ChoiceRow(
                "Play sounds using",
                listOf(true to "Alarm volume", false to "System volume"),
                s.deckSoundsAsAlarm,
                description = "Alarm volume plays even in Do not disturb.",
            ) { vm.updateSettings(s.copy(deckSoundsAsAlarm = it)) }
        }
        SwitchRow("Vibrate on tap", s.haptics) { vm.updateSettings(s.copy(haptics = it)) }
        if (s.haptics) {
            // Preview on release; skip the finish the row reports when it first shows.
            var felt by remember { mutableFloatStateOf(s.hapticStrength) }
            SliderRow(
                "Strength", s.hapticStrength, 0f..1f,
                onChangeFinished = {
                    val v = vm.settings.hapticStrength
                    if (v != felt) { felt = v; vm.haptic(v) }
                },
            ) { vm.updateSettings(vm.settings.copy(hapticStrength = it)) }
        }
    }
    Group("Screen") {
        SwitchRow(
            "Separate brightness",
            s.deckBrightnessOn,
            description = "Use a different brightness in Deck mode than in the rest of the device.",
        ) { vm.updateSettings(s.copy(deckBrightnessOn = it)) }
        if (s.deckBrightnessOn) {
            SliderRow("Brightness", s.deckBrightness, 0.02f..1f, onChangeFinished = { vm.brightnessPreview = null }) {
                vm.brightnessPreview = it
                vm.updateSettings(s.copy(deckBrightness = it))
            }
        }
        SwitchRow(
            "Pixel shift",
            s.pixelShift,
            description = "Move widgets slightly every minute to prevent OLED burn-in.",
        ) { vm.updateSettings(s.copy(pixelShift = it)) }
    }
    Group("Docking") {
        SwitchRow("Open Deck mode when docked", s.autoDeck) { vm.updateSettings(s.copy(autoDeck = it)) }
        if (s.useHome) SwitchRow("Go Home when undocked", s.autoHome) { vm.updateSettings(s.copy(autoHome = it)) }
        SwitchRow(
            "Wake when docked",
            s.wakeOnDock,
            description = "Turn the screen on when the deck is docked while asleep.",
        ) { vm.updateSettings(s.copy(wakeOnDock = it)) }
    }
    Group("Night") {
        val context = LocalContext.current
        val h24 = when (s.clock) {
            ClockFormat.H24 -> true
            ClockFormat.H12 -> false
            ClockFormat.AUTO -> android.text.format.DateFormat.is24HourFormat(context)
        }
        fun hour(h: Int) = if (h24) "%02d:00".format(h) else "${(h + 11) % 12 + 1} ${if (h < 12) "AM" else "PM"}"
        val evenings = (18..23).map { it to hour(it) }
        val mornings = (5..9).map { it to hour(it) }
        SwitchRow(
            "Night brightness",
            s.nightOn,
            description = "Use a lower brightness in Deck mode at night.",
        ) { vm.updateSettings(s.copy(nightOn = it)) }
        if (s.nightOn) {
            SliderRow("Brightness at night", s.nightBrightness, 0.02f..1f, onChangeFinished = { vm.brightnessPreview = null }) {
                vm.brightnessPreview = it
                vm.updateSettings(vm.settings.copy(nightBrightness = it))
            }
            ChoiceRow("From", evenings, s.nightFrom) { vm.updateSettings(s.copy(nightFrom = it)) }
            ChoiceRow("Until", mornings, s.nightUntil) { vm.updateSettings(s.copy(nightUntil = it)) }
        }
        SwitchRow(
            "Screen off at night",
            s.offScheduleOn,
            description = "Turn the screen off after a minute untouched, using Turn off by and Lock after below.",
        ) { vm.updateSettings(s.copy(offScheduleOn = it)) }
        if (s.offScheduleOn) {
            ChoiceRow("From", evenings, s.offFrom) { vm.updateSettings(s.copy(offFrom = it)) }
            ChoiceRow("Until", mornings, s.offUntil) { vm.updateSettings(s.copy(offUntil = it)) }
        }
    }
    Group("When idle") {
        ChoiceRow(
            "Dim after",
            listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "1m", 300 to "5m"),
            s.dimAfterSec,
            description = "Lower the brightness when the screen hasn't been touched for this long.",
        ) { vm.updateSettings(s.copy(dimAfterSec = it)) }
        if (s.dimAfterSec > 0) {
            SliderRow("Dim brightness", s.dimFactor, 0.05f..0.8f, onChangeFinished = { vm.brightnessPreview = null }) {
                val base = if (s.deckBrightnessOn) s.deckBrightness else vm.device.brightness.value
                vm.brightnessPreview = base * it
                vm.updateSettings(s.copy(dimFactor = it))
            }
        }
        ScreenOffRows(
            offOptions = listOf(0 to "Off", 5 to "5m", 10 to "10m", 30 to "30m", 60 to "1h"),
            offMin = s.offAfterMin,
            offDescription = "Turn the screen off when it hasn't been touched for this long.",
            method = s.screenOffMethod,
            lockOptions = listOf(0 to "Never", 15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h"),
            lockMin = s.sleepAfterMin,
            onOff = { vm.updateSettings(s.copy(offAfterMin = it)) },
            onMethod = { vm.updateSettings(s.copy(screenOffMethod = it)) },
            onLock = { vm.updateSettings(s.copy(sleepAfterMin = it)) },
            keepMethod = s.offScheduleOn,
            canLock = vm.access.canLock,
        )
    }
}

/** Screen off after, how it turns off, and when a blank screen locks. Shared by Home and Deck mode. */
@Composable
private fun ScreenOffRows(
    offOptions: List<Pair<Int, String>>,
    offMin: Int,
    offDescription: String,
    method: ScreenOffMethod,
    lockOptions: List<Pair<Int, String>>,
    lockMin: Int,
    onOff: (Int) -> Unit,
    onMethod: (ScreenOffMethod) -> Unit,
    onLock: (Int) -> Unit,
    /** Show how it turns off even when [offMin] is Off (a schedule still uses it). */
    keepMethod: Boolean = false,
    /** Deck can lock the device. Without it, the screen only blanks, and the lock rows are grayed out. */
    canLock: Boolean = true,
) {
    ChoiceRow("Screen off after", offOptions, offMin, description = offDescription, onSelect = onOff)
    if (offMin <= 0 && !keepMethod) return
    ChoiceRow(
        "Turn off by",
        listOf(ScreenOffMethod.BLANK to "Blank", ScreenOffMethod.LOCK to "Lock"),
        if (canLock) method else ScreenOffMethod.BLANK,
        description = if (canLock) "Blank turns the screen black, and a tap wakes it. Lock locks the device."
        else "Locking needs Accessibility, under Setup.",
        enabled = canLock,
        onSelect = onMethod,
    )
    if (method == ScreenOffMethod.BLANK || !canLock) {
        ChoiceRow(
            "Lock after",
            lockOptions,
            if (canLock) lockMin else 0,
            description = "Lock the device once the screen has been blank this long.",
            enabled = canLock,
            onSelect = onLock,
        )
    }
}

/** Connected desktops, Home Assistant instances and plugins, with ways to add more. */
@Composable
private fun IntegrationsSection(vm: MainViewModel) {
    val link = vm.link
    val ha = vm.web.ha
    val instances = ha.status.allInstances

    Group("Desktops") {
        link.pcs.forEach { c ->
            // Unpairing takes a second press within 3 s.
            var armed by remember(c.pc.id) { mutableStateOf(false) }
            LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
            ActionRow(
                if (armed) Res.drawable.ic_delete else Res.drawable.ic_g_computer,
                c.pc.name,
                description = if (armed) "Press again to unpair" else c.pc.host,
                detail = when (c.status) {
                    LinkStatus.ONLINE -> if (c.viaUsb) "USB" else "Online"
                    LinkStatus.CONNECTING -> "Connecting"
                    LinkStatus.OFFLINE -> "Offline"
                },
            ) { if (armed) link.unpair(c.pc.id) else armed = true }
        }
        ActionRow(
            Res.drawable.ic_add,
            "Add desktop",
            description = if (link.pcs.isEmpty()) "Pair a desktop running Deck" else null,
        ) { vm.panel = Panel.AddDesktop }
    }

    Group("Home Assistant") {
        instances.forEach { inst ->
            // Signing out takes a second press within 3 s.
            var armed by remember(inst.id) { mutableStateOf(false) }
            LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
            ActionRow(
                if (armed) Res.drawable.ic_delete else Res.drawable.ic_home,
                inst.displayName,
                description = when {
                    armed -> "Press again to sign out"
                    inst.state == "error" -> inst.error ?: "Not connected"
                    else -> inst.url.substringAfter("://")
                },
                detail = when (inst.state) {
                    "connected" -> "Connected"
                    "connecting" -> "Connecting"
                    else -> "Error"
                },
            ) { if (armed) ha.signOut(inst.id) else armed = true }
            if (inst.state == "error") {
                ActionRow(
                    Res.drawable.ic_g_sync,
                    "Sign in again",
                    description = inst.displayName,
                ) { vm.panel = Panel.HaSetup(instanceId = inst.id, url = inst.url) }
            }
        }
        ActionRow(
            Res.drawable.ic_add,
            "Add Home Assistant",
            description = if (instances.isEmpty()) "Connect a Home Assistant server" else null,
        ) { vm.panel = Panel.HaSetup() }
    }

    Group("Plugins") {
        val reg = vm.plugins
        // Installed on a desktop: managed there, so a tap opens its page on that desktop.
        reg.all.filter { it.desktop != null }.forEach { p ->
            val pc = vm.link.pc(p.desktop)
            val online = pc?.status == dev.ryly.deck.link.LinkStatus.ONLINE
            ActionRow(
                Res.drawable.ic_g_extension,
                pluginName(p),
                // While its desktop is away, that's the whole story; otherwise why the plugin isn't running.
                description = listOfNotNull(pc?.pc?.name?.let { "On $it" }, p.error.takeIf { online }).joinToString(" · "),
                detail = when {
                    !online -> "Offline"
                    p.error != null -> "Error"
                    else -> p.manifest?.widgets?.size?.let { if (it == 1) "1 widget" else "$it widgets" }
                },
                enabled = online,
            ) { vm.link.openSetup(p.desktop!!, PLUGIN_SETUP_PREFIX + p.url.substringAfter("://").substringBefore('.')) }
        }
        reg.plugins.forEach { p ->
            // Removing takes a second press within 3 s; its widgets keep running as they were added.
            var armed by remember(p.url) { mutableStateOf(false) }
            LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
            ActionRow(
                if (armed) Res.drawable.ic_delete else Res.drawable.ic_g_extension,
                pluginName(p),
                description = when {
                    armed -> "Press again to remove"
                    p.error != null -> p.error
                    else -> pluginHost(p)
                },
                detail = when {
                    p.url in reg.loading -> "Loading"
                    p.error != null -> "Error"
                    else -> p.manifest?.widgets?.size?.let { if (it == 1) "1 widget" else "$it widgets" }
                },
            ) { if (armed) reg.remove(p.url) else armed = true }
        }
        if (reg.plugins.isNotEmpty()) ActionRow(Res.drawable.ic_g_refresh, "Reload plugins") { reg.refresh() }
        ActionRow(
            Res.drawable.ic_add,
            "Add plugin by address",
            description = if (reg.all.isEmpty()) "Widgets from a server on your network. Install plugins from a desktop's Integrations tab" else null,
        ) { vm.panel = Panel.AddPlugin() }
    }
}

private sealed interface DesktopWizardStep {
    data object Find : DesktopWizardStep
    data class Confirm(val target: FoundPc) : DesktopWizardStep
    data class Done(val name: String) : DesktopWizardStep
}

/** Step-by-step wizard for pairing a new desktop companion (USB, Wi-Fi mDNS, or manual address). */
@Composable
fun AddDesktopPanel(vm: MainViewModel) {
    val link = vm.link
    val c = MaterialTheme.colorScheme
    var step by remember { mutableStateOf<DesktopWizardStep>(DesktopWizardStep.Find) }
    var address by remember { mutableStateOf("") }
    var addressError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose { if (link.pairing?.done != true) link.cancelPairing() }
    }

    val pairing = link.pairing
    LaunchedEffect(pairing?.done) {
        if (pairing?.done == true && step is DesktopWizardStep.Confirm) {
            step = DesktopWizardStep.Done(pairing.pcName)
        }
    }

    fun startPair(target: FoundPc) {
        addressError = null
        link.pair(target)
        step = DesktopWizardStep.Confirm(target)
    }

    fun connectAddress() {
        val raw = address.trim().removePrefix("wss://").removePrefix("https://").removePrefix("http://").substringBefore('/')
        if (raw.isBlank() || ' ' in raw) { addressError = "Enter a host or IP address"; return }
        val (host, port) = if (':' in raw && !raw.startsWith("[")) {
            val h = raw.substringBeforeLast(':')
            val p = raw.substringAfterLast(':').toIntOrNull()
            if (p == null || p !in 1..65535) { addressError = "Invalid port"; return }
            h to p
        } else {
            raw.removePrefix("[").removeSuffix("]") to DEFAULT_PORT
        }
        if (host.isBlank()) { addressError = "Enter a host or IP address"; return }
        startPair(FoundPc(null, host, host, port, usb = false))
    }

    val stepIndex = when (step) {
        DesktopWizardStep.Find -> 0
        is DesktopWizardStep.Confirm -> 1
        is DesktopWizardStep.Done -> 2
    }

    Column(Modifier.width(720.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Ico(Res.drawable.ic_g_computer, tint = c.primary, size = 28.dp)
            Text("Add desktop", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            WizardSteps(listOf("Find", "Confirm", "Done"), stepIndex)
        }

        when (val st = step) {
            DesktopWizardStep.Find -> {
                val pairedIds = link.pcs.map { it.pc.id }.toSet()
                val usbBusy = link.pcs.any { it.status == LinkStatus.ONLINE && it.viaUsb }
                val found = link.found.filter { if (it.usb) !usbBusy else it.id !in pairedIds }

                Column(
                    Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Group("Nearby") {
                        if (found.isEmpty()) {
                            SettingRow(
                                "Searching",
                                icon = Res.drawable.ic_search,
                                description = "Open Deck on your desktop (same Wi-Fi or USB)",
                            ) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            }
                        } else {
                            found.forEachIndexed { i, f ->
                                SettingRow(
                                    f.name,
                                    icon = if (f.usb) Res.drawable.ic_g_cable else Res.drawable.ic_wifi,
                                    description = if (f.usb) "Connected over USB" else f.host,
                                    modifier = if (i == 0) Modifier.focusRequester(autoFocus()) else Modifier,
                                    onClick = { startPair(f) },
                                ) {
                                    Ico(Res.drawable.ic_g_arrow_forward, tint = c.onSurfaceVariant, size = 20.dp)
                                }
                            }
                        }
                    }

                    Group("Connect by address") {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            InlineKeyboard {
                                KeyboardField("Address") {
                                    OutlinedTextField(
                                        address,
                                        { address = it.take(120).trim(); addressError = null },
                                        Modifier.weight(1f),
                                        singleLine = true,
                                        shape = RoundedCornerShape(20.dp),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                        keyboardActions = KeyboardActions(onGo = { connectAddress() }),
                                    )
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            FilledTonalButton(
                                { connectAddress() },
                                ButtonDefaults.shapes(),
                                enabled = address.isNotBlank(),
                            ) { Text("Connect") }
                        }
                        addressError?.let {
                            Text(it, color = c.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                        }
                    }
                }
            }

            is DesktopWizardStep.Confirm -> {
                BackHandler {
                    link.cancelPairing()
                    step = DesktopWizardStep.Find
                }
                val p = pairing
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(c.surfaceContainer)
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    when {
                        p?.error != null -> {
                            Box(
                                Modifier.size(56.dp).clip(CircleShape).background(c.errorContainer),
                                contentAlignment = Alignment.Center,
                            ) { Ico(Res.drawable.ic_g_warning, tint = c.onErrorContainer, size = 28.dp) }
                            Text(p.pcName, style = MaterialTheme.typography.titleLarge)
                            Text(p.error ?: "Pairing failed", color = c.error, style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(4.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                TextButton({ link.cancelPairing(); step = DesktopWizardStep.Find }) { Text("Back") }
                                FilledTonalButton(
                                    { startPair(st.target) },
                                    ButtonDefaults.shapes(),
                                    modifier = Modifier.focusRequester(autoFocus()),
                                ) { Text("Try again") }
                            }
                        }
                        p?.code == null -> {
                            CircularProgressIndicator(Modifier.size(40.dp))
                            Text("Connecting to ${p?.pcName ?: st.target.name}", style = MaterialTheme.typography.titleLarge)
                            Text("Make sure Deck is running on the desktop", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                { link.cancelPairing(); step = DesktopWizardStep.Find },
                                modifier = Modifier.focusRequester(autoFocus()),
                            ) { Text("Cancel") }
                        }
                        else -> {
                            Text("Confirm this code on ${p.pcName}", style = MaterialTheme.typography.titleMedium, color = c.onSurfaceVariant)
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(c.primaryContainer)
                                    .padding(horizontal = 36.dp, vertical = 20.dp),
                            ) {
                                Text(
                                    p.code!!.chunked(3).joinToString(" "),
                                    style = MaterialTheme.typography.displayMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.onPrimaryContainer,
                                )
                            }
                            Text("Accept the pairing request in Deck on your desktop", color = c.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(4.dp))
                            TextButton(
                                { link.cancelPairing(); step = DesktopWizardStep.Find },
                                modifier = Modifier.focusRequester(autoFocus()),
                            ) { Text("Cancel") }
                        }
                    }
                }
            }

            is DesktopWizardStep.Done -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(28.dp))
                        .background(c.surfaceContainer)
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(c.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) { Ico(Res.drawable.ic_check, tint = c.onPrimaryContainer, size = 34.dp) }
                    Text("${st.name} connected", style = MaterialTheme.typography.headlineSmall)
                    Spacer(Modifier.height(4.dp))
                    FilledTonalButton(
                        { vm.panel = null },
                        ButtonDefaults.shapes(),
                        modifier = Modifier.focusRequester(autoFocus()),
                    ) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun AboutSection(vm: MainViewModel) {
    val context = LocalContext.current
    val env = remember(vm.settings.uiScale) { dev.ryly.deck.sys.EnvInfo.read(context, vm.settings.uiScale) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { kotlinx.coroutines.delay(2000); copied = false } }
    UpdatesGroup(vm)
    Group("Deck") {
        env.deck.forEach { InfoRow(it.label, it.value) }
        SettingRow("Copy for bug report", onClick = {
            context.getSystemService(android.content.ClipboardManager::class.java)
                .setPrimaryClip(android.content.ClipData.newPlainText("Deck info", env.asText()))
            copied = true
        }) { Ico(if (copied) Res.drawable.ic_check else Res.drawable.ic_g_content_copy, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        ActionRow(Res.drawable.ic_restart_alt, "Run setup again") { vm.startOnboarding() }
    }
    Group("Device") {
        env.device.forEach { InfoRow(it.label, it.value) }
    }
    Group("Debug") {
        val st = vm.settings
        SwitchRow("Show resource usage", st.showResourceUsage) { vm.setShowResourceUsage(it) }
        SwitchRow("Unload right away", st.unloadNow, description = "In the background, Deck lets go of its screen and images at once instead of after a minute.") {
            vm.updateSettings(st.copy(unloadNow = it))
        }
        SwitchRow("Unload icons right away", st.unloadIconsNow, description = "App icons are freed as soon as Deck leaves the screen, and load again on return.") {
            vm.updateSettings(st.copy(unloadIconsNow = it))
        }
        SwitchRow("Slow icon loading", st.slowIcons, description = "Icons take 300 ms longer to load, to check how they fade in.") {
            vm.updateSettings(st.copy(slowIcons = it))
        }
    }
}

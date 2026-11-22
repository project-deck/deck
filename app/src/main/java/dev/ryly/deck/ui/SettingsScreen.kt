package dev.ryly.deck.ui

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.SettingsSection
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.UI_SCALES
import dev.ryly.deck.link.LinkStatus
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SECTIONS = listOf(
    Triple(SettingsSection.APPEARANCE, Res.drawable.ic_palette, "Appearance"),
    Triple(SettingsSection.HOME, Res.drawable.ic_home, "Home"),
    Triple(SettingsSection.DECK, Res.drawable.ic_dashboard, "Deck"),
    Triple(SettingsSection.COMPUTERS, Res.drawable.ic_g_computer, "Computers"),
    Triple(SettingsSection.HOME_ASSISTANT, Res.drawable.ic_g_lightbulb, "Home Assistant"),
    Triple(SettingsSection.SETUP, Res.drawable.ic_tune, "Setup"),
    Triple(SettingsSection.ABOUT, Res.drawable.ic_info, "About"),
)

/** Lets the first [SettingRow] in a section claim focus when moving Right from the sidebar. */
private class FirstSettingSlot(val requester: FocusRequester) {
    var claimed = false
}

private val LocalFirstSetting = compositionLocalOf<FirstSettingSlot?> { null }

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val inputMode = LocalInputModeManager.current.inputMode
    val scope = rememberCoroutineScope()

    BackHandler {
        if (vm.hiddenAppsOpen) vm.hiddenAppsOpen = false else vm.settingsOpen = false
    }

    val railFocus = remember { FocusRequester() }
    val sectionFirst = remember { SettingsSection.entries.associateWith { FocusRequester() } }
    val sectionScrolls = remember { SettingsSection.entries.associateWith { androidx.compose.foundation.ScrollState(0) } }

    fun focusSectionTop() {
        val sec = vm.settingsSection
        sectionScrolls[sec]?.let { sc -> scope.launch { sc.animateScrollTo(0) } }
        sectionFirst[sec]?.let { r -> runCatching { r.requestFocus() } }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        FocusLayer(blocked = vm.hiddenAppsOpen, Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(300.dp).fillMaxHeight().padding(start = 28.dp, top = 28.dp, end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
                        val back = remember { MutableInteractionSource() }
                        val backFocused by back.collectIsFocusedAsState()
                        IconButton(
                            { vm.settingsOpen = false }, IconButtonDefaults.shapes(),
                            Modifier.focusRing(backFocused, CircleShape, gap = 2.dp),
                            interactionSource = back,
                        ) { Ico(Res.drawable.ic_arrow_back) }
                        Spacer(Modifier.width(8.dp))
                        Text("Settings", style = MaterialTheme.typography.headlineSmall)
                    }
                    // Left from the content lands back on the selected section, not the nearest one.
                    // Right from the sidebar always jumps to the first item of the current section.
                    Column(
                        Modifier
                            .focusRequester(railFocus)
                            .focusRestorer()
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SECTIONS.forEach { (sec, icon, label) ->
                            NavItem(
                                icon = icon,
                                label = label,
                                selected = vm.settingsSection == sec,
                                modifier = (if (sec == vm.settingsSection) Modifier.focusRequester(autoFocus()) else Modifier)
                                    .onKeyEvent {
                                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                            focusSectionTop()
                                            true
                                        } else false
                                    },
                            ) {
                                vm.settingsSection = sec
                                if (inputMode != InputMode.Touch) focusSectionTop()
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        NavItem(
                            icon = Res.drawable.ic_android,
                            label = "Android",
                            selected = false,
                            selectOnFocus = false,
                            modifier = Modifier.onKeyEvent {
                                if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                    focusSectionTop()
                                    true
                                } else false
                            },
                        ) { runCatching { context.startActivity(AppRepository.SETTINGS) } }
                    }
                }
                val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    vm.settingsSection,
                    transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                    modifier = Modifier.weight(1f),
                    label = "section",
                ) { sec ->
                    val slot = remember(sec) { FirstSettingSlot(sectionFirst.getValue(sec)) }
                    val scroll = sectionScrolls.getValue(sec)
                    CompositionLocalProvider(LocalFirstSetting provides slot) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .focusProperties { left = railFocus }
                                .focusGroup()
                                .verticalScroll(scroll)
                                .padding(start = 24.dp, end = 56.dp, top = 40.dp, bottom = 48.dp)
                                .widthIn(max = 820.dp),
                            verticalArrangement = Arrangement.spacedBy(28.dp),
                        ) {
                            when (sec) {
                                SettingsSection.APPEARANCE -> AppearanceSection(vm)
                                SettingsSection.HOME -> HomeSection(vm, onOpenHiddenApps = { vm.hiddenAppsOpen = true })
                                SettingsSection.DECK -> DeckSection(vm)
                                SettingsSection.COMPUTERS -> ComputersSection(vm)
                                SettingsSection.HOME_ASSISTANT -> HomeAssistantSection(vm)
                                SettingsSection.SETUP -> SetupSection()
                                SettingsSection.ABOUT -> AboutSection()
                            }
                        }
                    }
                }
            }
        }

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
    }
}

@Composable
private fun HiddenAppsScreen(vm: MainViewModel, onBack: () -> Unit) {
    val hiddenPkgs = vm.appPrefs.hideAll + vm.appPrefs.hideRecent
    val c = MaterialTheme.colorScheme
    AppBrowserScreen(
        vm = vm,
        includeHidden = true,
        twoTapTouch = false,
        isDim = { it.prefKey in hiddenPkgs },
        onAppClick = { vm.toggleHidden(it) },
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
                        .clickable(interaction, ripple()) { vm.unhideAll() }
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

/** A section (or action, when [selectOnFocus] is false) in the rail. */
@Composable
internal fun NavItem(
    icon: DrawableResource,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    selectOnFocus: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when { selected -> c.secondaryContainer; focused -> c.surfaceContainerHigh; else -> Color.Transparent },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val select by rememberUpdatedState(onClick)
    LaunchedEffect(focused) { if (selectOnFocus && focused && !selected) select() }
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(CircleShape)
            .background(bg)
            .innerFocusRing(focused, CircleShape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(
            label, style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) c.onSecondaryContainer else c.onSurface,
        )
    }
}

// --- building blocks -------------------------------------------------------

@Composable
fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, bottom = 10.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

private val ROW_SHAPE = RoundedCornerShape(20.dp)

/**
 * One setting: label (and optional short [description]) on the left, its control on the right.
 *
 * Gamepad navigation: the whole row is a single focus stop. Left/Right never edits a setting
 * directly—Left returns to the sidebar. For adjustable settings ([onStep] != null), pressing A
 * enters edit mode (passing `editing = true` to [trailing] so the active control/chip highlights
 * itself), after which Left/Right steps the value and A or B returns to row navigation.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: DrawableResource? = null,
    enabled: Boolean = true,
    wide: Boolean = false,
    onStep: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (editing: Boolean) -> Unit = {},
) {
    val slot = LocalFirstSetting.current
    val firstModifier = remember(slot) {
        if (slot != null && !slot.claimed) {
            slot.claimed = true
            Modifier.focusRequester(slot.requester)
        } else Modifier
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(focused, enabled) { if (!focused || !enabled) editing = false }
    BackHandler(enabled = editing) { editing = false }

    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (focused) c.surfaceContainerHighest else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val step by rememberUpdatedState(onStep)
    val activate = when {
        onStep != null -> { { editing = !editing } }
        onClick != null -> onClick
        else -> null
    }

    Row(
        modifier
            .then(firstModifier)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(ROW_SHAPE)
            .background(bg)
            .innerFocusRing(focused && !editing, ROW_SHAPE)
            .onKeyEvent { e ->
                if (!editing || !enabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { step?.invoke(-1); true }
                    Key.DirectionRight -> { step?.invoke(1); true }
                    // Stay inside the control while editing; A or B exits.
                    Key.DirectionUp, Key.DirectionDown -> true
                    else -> false
                }
            }
            .then(
                if (activate != null) Modifier.clickable(interaction, ripple(), enabled = enabled, onClick = activate)
                else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Ico(icon, tint = c.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Column(
            modifier = (if (wide) Modifier else Modifier.weight(1f)).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant,
                )
            }
        }
        Box(
            (if (wide) Modifier.weight(1f) else Modifier).noFocus(),
            contentAlignment = Alignment.CenterEnd,
        ) { trailing(editing) }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, description: String? = null, onChange: (Boolean) -> Unit) =
    SettingRow(title, description = description, onClick = { onChange(!checked) }) { Switch(checked, null) }

/** Press A to focus the active chip, then Left/Right steps through options; A or B exits. */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    description: String? = null,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val i = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    SettingRow(
        title,
        description = description,
        enabled = enabled,
        onStep = { d -> options.getOrNull(i + d)?.let { onSelect(it.first) } },
    ) { editing -> Choice(options, selected, enabled, compact = true, highlightSelected = editing, onSelect = onSelect) }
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
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shapes = shapes,
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun SliderRow(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChangeFinished: () -> Unit = {},
    onChange: (Float) -> Unit,
) {
    val step = (range.endInclusive - range.start) / 20f
    SettingRow(title, onStep = { d -> onChange((value + d * step).coerceIn(range)) }) { editing ->
        LaunchedEffect(editing) { if (!editing) onChangeFinished() }
        Slider(
            value, onChange, valueRange = range,
            onValueChangeFinished = onChangeFinished,
            modifier = Modifier
                .width(360.dp)
                .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp),
        )
    }
}

@Composable
private fun StepperRow(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    SettingRow(title, onStep = { d -> (value + d).takeIf { it in min..max }?.let(onChange) }) { editing ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ onChange(value - 1) }, IconButtonDefaults.shapes(), enabled = value > min) { Ico(Res.drawable.ic_remove) }
            Box(
                Modifier
                    .width(56.dp)
                    .height(36.dp)
                    .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "$value", style = MaterialTheme.typography.titleLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
            FilledTonalIconButton({ onChange(value + 1) }, IconButtonDefaults.shapes(), enabled = value < max) { Ico(Res.drawable.ic_add) }
        }
    }
}

@Composable
private fun ActionRow(
    icon: DrawableResource,
    title: String,
    description: String? = null,
    detail: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = SettingRow(title, description = description, icon = icon, enabled = enabled, onClick = onClick) {
    if (detail != null) Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * Color swatch: a circle that turns into a rounded square with a check when selected.
 * With [dot], unselected swatches show a dot in the content color (for light-on-dark variants).
 */
@Composable
fun Swatch(
    color: Color, selected: Boolean, check: Color, size: androidx.compose.ui.unit.Dp = 48.dp,
    dot: Boolean = false, focused: Boolean = false, onClick: () -> Unit,
) {
    val corner by animateFloatAsState(if (selected) 28f else 50f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    val shape = RoundedCornerShape(percent = corner.roundToInt())
    Box(
        Modifier
            .size(size)
            .focusRing(focused, shape, gap = 3.dp, width = 3.dp)
            .clip(shape)
            .background(color)
            .then(if (color.luminance() < 0.06f) Modifier.border(1.dp, check.copy(alpha = 0.25f), shape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            selected -> Ico(Res.drawable.ic_check, tint = check, size = size * 0.45f)
            dot -> Box(Modifier.size(size * 0.3f).clip(CircleShape).background(check))
        }
    }
}

// --- sections ----------------------------------------------------------------

private val THEME_OPTIONS = listOf(ThemeMode.DARK to "Dark", ThemeMode.LIGHT to "Light", ThemeMode.AUTO to "Auto")

@Composable
private fun AppearanceSection(vm: MainViewModel) {
    val s = vm.settings
    Group("Display") {
        ChoiceRow("UI scale", UI_SCALES.map { it to "${(it * 100).roundToInt()}%" }, s.uiScale) {
            vm.updateSettings(s.copy(uiScale = it))
        }
        SwitchRow("Rounded text", s.roundedText) { vm.updateSettings(s.copy(roundedText = it)) }
    }
    Group("Home") {
        LookRows(s.home) { vm.updateSettings(s.copy(home = it)) }
        SwitchRow("Colorful buttons", s.colorfulButtons, description = "Tint the bottom row of home icons.") {
            vm.updateSettings(s.copy(colorfulButtons = it))
        }
    }
}

/** Color, palette style, theme and pure black for Home or one deck page. */
@Composable
internal fun ColumnScope.LookRows(look: Look, onChange: (Look) -> Unit) {
    val dark = MaterialTheme.colorScheme.isDark
    val c = MaterialTheme.colorScheme
    val seeds = remember { listOf(SEED_SYSTEM, SEED_WHITE) + COLOR_PRESETS }
    val idx = seeds.indexOf(look.seed).coerceAtLeast(0)
    val list = rememberLazyListState()
    // Keep the selected swatch in view while the d-pad steps through them.
    LaunchedEffect(idx) {
        val info = list.layoutInfo
        val item = info.visibleItemsInfo.find { it.index == idx }
        if (item == null || item.offset < info.viewportStartOffset || item.offset + item.size > info.viewportEndOffset) {
            list.animateScrollToItem(idx)
        }
    }
    SettingRow(
        "Color",
        wide = true,
        onStep = { d -> seeds.getOrNull(idx + d)?.let { onChange(look.copy(seed = it)) } },
    ) { editing ->
        LazyRow(
            state = list,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            items(seeds) { seed ->
                val isSelected = look.seed == seed
                if (seed == SEED_SYSTEM) {
                    // System (Material You from the wallpaper / system theme).
                    Box(contentAlignment = Alignment.Center) {
                        Swatch(c.surfaceContainerHighest, isSelected, c.onSurface, size = 40.dp, focused = editing && isSelected) {
                            onChange(look.copy(seed = SEED_SYSTEM))
                        }
                        if (!isSelected) Ico(Res.drawable.ic_android, tint = c.onSurfaceVariant, size = 20.dp)
                    }
                } else {
                    val preview = remember(seed, look.style, dark) { seedScheme(seed, look.style, dark).let { it.primary to it.onPrimary } }
                    Swatch(preview.first, isSelected, preview.second, size = 40.dp, focused = editing && isSelected) { onChange(look.copy(seed = seed)) }
                }
            }
        }
    }
    // Palette styles only apply to preset colors, not the system colors or monochrome.
    if (look.seed != SEED_SYSTEM && look.seed != SEED_WHITE) {
        ChoiceRow(
            "Style",
            PALETTE_STYLES.map { it to it.replace("TonalSpot", "Tonal") },
            look.style,
        ) { onChange(look.copy(style = it)) }
    }
    ChoiceRow("Theme", THEME_OPTIONS, look.theme) { onChange(look.copy(theme = it)) }
    SwitchRow("Pure black", look.pureBlack, description = "Use true black backgrounds for OLED.") {
        onChange(look.copy(pureBlack = it))
    }
}

@Composable
private fun HomeSection(vm: MainViewModel, onOpenHiddenApps: () -> Unit) {
    val s = vm.settings
    Group("Home") {
        ChoiceRow("Recent apps", listOf(8, 12, 16, 24).map { it to "$it" }, s.recentCount) {
            vm.updateSettings(s.copy(recentCount = it))
        }
        ChoiceRow("Clock", listOf(ClockFormat.AUTO to "Auto", ClockFormat.H12 to "12h", ClockFormat.H24 to "24h"), s.clock) {
            vm.updateSettings(s.copy(clock = it))
        }
        SwitchRow("Battery percentage", s.batteryPercent) { vm.updateSettings(s.copy(batteryPercent = it)) }
    }
    val hidden = (vm.appPrefs.hideAll + vm.appPrefs.hideRecent).size
    Group("Apps") {
        ChoiceRow(
            "Close all",
            listOf(false to "Foreground", true to "All"),
            s.closeAllBackground,
            description = if (s.closeAllBackground) {
                "Closes open apps and stops background services too."
            } else {
                "Only closes open apps, keeping background services running."
            },
        ) { vm.updateSettings(s.copy(closeAllBackground = it)) }
        ActionRow(
            Res.drawable.ic_visibility_off,
            "Hidden apps",
            description = "Choose which apps are hidden from Home and All apps.",
            detail = if (hidden > 0) "$hidden hidden" else "None",
            onClick = onOpenHiddenApps,
        )
    }
}

@Composable
private fun DeckSection(vm: MainViewModel) {
    val s = vm.settings
    DisposableEffect(Unit) { onDispose { vm.brightnessPreview = null } }
    Group("Brightness") {
        SwitchRow(
            "Custom deck brightness",
            s.deckBrightnessOn,
            description = "Use a separate brightness level while on the deck.",
        ) { vm.updateSettings(s.copy(deckBrightnessOn = it)) }
        if (s.deckBrightnessOn) {
            SliderRow("Level", s.deckBrightness, 0.02f..1f, onChangeFinished = { vm.brightnessPreview = null }) {
                vm.brightnessPreview = it
                vm.updateSettings(s.copy(deckBrightness = it))
            }
        }
        ChoiceRow("Dim after", listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "1m", 300 to "5m"), s.dimAfterSec) {
            vm.updateSettings(s.copy(dimAfterSec = it))
        }
        SliderRow("Dim level", s.dimFactor, 0.05f..0.8f, onChangeFinished = { vm.brightnessPreview = null }) {
            val base = if (s.deckBrightnessOn) s.deckBrightness else vm.device.brightness.value
            vm.brightnessPreview = base * it
            vm.updateSettings(s.copy(dimFactor = it))
        }
        ChoiceRow("Screen off after", listOf(0 to "Off", 5 to "5m", 10 to "10m", 30 to "30m", 60 to "1h"), s.offAfterMin) {
            vm.updateSettings(s.copy(offAfterMin = it))
        }
        ChoiceRow(
            "Screen off method",
            listOf(ScreenOffMethod.BLANK to "Blank screen", ScreenOffMethod.LOCK to "Lock screen"),
            s.screenOffMethod,
            description = when (s.screenOffMethod) {
                ScreenOffMethod.BLANK -> "Turns the screen black without locking so a tap wakes it."
                ScreenOffMethod.LOCK -> "Locks the device and puts it to sleep."
            },
        ) { vm.updateSettings(s.copy(screenOffMethod = it)) }
        if (s.screenOffMethod == ScreenOffMethod.BLANK) {
            ChoiceRow(
                "Sleep after",
                listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h"),
                s.sleepAfterMin,
                description = "Lock the device after the screen has been blank this long.",
            ) { vm.updateSettings(s.copy(sleepAfterMin = it)) }
        }
        SwitchRow(
            "Pixel shift",
            s.pixelShift,
            description = "Slightly shifts widgets every minute to reduce OLED burn-in.",
        ) { vm.updateSettings(s.copy(pixelShift = it)) }
    }
    Group("Sound") {
        SwitchRow("Tap sounds", s.tapSounds, description = "Play click sounds when tapping deck widgets.") {
            vm.setTapSounds(it)
        }
    }
    Group("Docking") {
        SwitchRow("Open deck when docked", s.autoDeck) { vm.updateSettings(s.copy(autoDeck = it)) }
        SwitchRow("Return home when undocked", s.autoHome) { vm.updateSettings(s.copy(autoHome = it)) }
    }
    Group("Grid") {
        StepperRow("Columns", vm.layout.cols, 3, 8) { vm.setGrid(it, vm.layout.rows) }
        StepperRow("Rows", vm.layout.rows, 2, 5) { vm.setGrid(vm.layout.cols, it) }
    }
}

/** Paired desktops (companion app), pairing, and desktops found on the network or over USB. */
@Composable
private fun ComputersSection(vm: MainViewModel) {
    val link = vm.link
    link.pairing?.let { p ->
        Group("Pairing") {
            SettingRow(
                p.pcName,
                icon = Res.drawable.ic_g_link,
                description = when {
                    p.error != null -> p.error
                    p.done -> "Paired"
                    p.code == null -> "Connecting"
                    else -> "Confirm the code on the computer"
                },
            ) {
                p.code?.takeIf { p.error == null }?.let { code ->
                    Text(code.chunked(3).joinToString(" "), style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
            ActionRow(Res.drawable.ic_close, if (p.done || p.error != null) "Close" else "Cancel") { link.cancelPairing() }
        }
    }
    if (link.pcs.isNotEmpty()) {
        Group("Paired") {
            link.pcs.forEach { c ->
                // Unpairing takes a second press within 3 s.
                var armed by remember(c.pc.id) { mutableStateOf(false) }
                LaunchedEffect(armed) { if (armed) { kotlinx.coroutines.delay(3000); armed = false } }
                ActionRow(
                    if (armed) Res.drawable.ic_delete else Res.drawable.ic_g_computer,
                    c.pc.name,
                    description = if (armed) "Press again to unpair" else null,
                    detail = when (c.status) {
                        LinkStatus.ONLINE -> if (c.viaUsb) "USB" else "Online"
                        LinkStatus.CONNECTING -> "Connecting"
                        LinkStatus.OFFLINE -> "Offline"
                    },
                ) { if (armed) link.unpair(c.pc.id) else armed = true }
            }
        }
    }
    val paired = link.pcs.map { it.pc.id }.toSet()
    val usbBusy = link.pcs.any { it.status == LinkStatus.ONLINE && it.viaUsb }
    val found = link.found.filter { if (it.usb) !usbBusy else it.id !in paired }
    // While nothing new is around and something is paired, there's nothing to show here.
    if (found.isNotEmpty() || link.pcs.isEmpty()) Group("Found") {
        if (found.isEmpty()) {
            SettingRow("Searching", icon = Res.drawable.ic_search, description = "Open Deck on your computer")
        }
        found.forEach { f ->
            ActionRow(if (f.usb) Res.drawable.ic_g_link else Res.drawable.ic_g_computer, f.name, detail = if (f.usb) null else f.host) { link.pair(f) }
        }
    }
}

@Composable
private fun SetupSection() {
    val context = LocalContext.current
    Group("Setup") {
        ActionRow(
            Res.drawable.ic_home_app_logo,
            "Default home app",
            description = "Set Deck as your default launcher.",
        ) { runCatching { context.startActivity(AppRepository.HOME_SETTINGS) } }
    }
}

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    Group("Deck") {
        ActionRow(Res.drawable.ic_info, "Version", detail = version) {}
    }
}

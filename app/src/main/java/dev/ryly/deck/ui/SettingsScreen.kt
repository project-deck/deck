package dev.ryly.deck.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.R
import dev.ryly.deck.SettingsSection
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.data.PALETTE_STYLES
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.SEED_SYSTEM
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.UI_SCALES
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.luminance
import kotlin.math.roundToInt

private val SECTIONS = listOf(
    Triple(SettingsSection.APPEARANCE, R.drawable.ic_palette, "Appearance"),
    Triple(SettingsSection.HOME, R.drawable.ic_home, "Home"),
    Triple(SettingsSection.DECK, R.drawable.ic_dashboard, "Deck"),
    Triple(SettingsSection.SYSTEM, R.drawable.ic_settings, "System"),
    Triple(SettingsSection.ABOUT, R.drawable.ic_info, "About"),
)

@Composable
fun SettingsScreen(vm: MainViewModel) {
    BackHandler { vm.settingsOpen = false }
    Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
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
                ) { Ico(R.drawable.ic_arrow_back) }
                Spacer(Modifier.width(8.dp))
                Text("Settings", style = MaterialTheme.typography.headlineSmall)
            }
            // Left from the content lands back on the selected section, not the nearest one.
            Column(Modifier.focusRestorer().focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SECTIONS.forEach { (sec, icon, label) ->
                    NavItem(icon, label, vm.settingsSection == sec, if (sec == vm.settingsSection) Modifier.focusRequester(autoFocus()) else Modifier) {
                        vm.settingsSection = sec
                    }
                }
            }
        }
        val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(
            vm.settingsSection,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            modifier = Modifier.weight(1f),
            label = "section",
        ) { sec ->
            Column(
                Modifier
                    .fillMaxSize()
                    .focusRestorer()
                    .focusGroup()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 56.dp, top = 40.dp, bottom = 48.dp)
                    .widthIn(max = 820.dp),
                verticalArrangement = Arrangement.spacedBy(28.dp),
            ) {
                when (sec) {
                    SettingsSection.APPEARANCE -> AppearanceSection(vm)
                    SettingsSection.HOME -> HomeSection(vm)
                    SettingsSection.DECK -> DeckSection(vm)
                    SettingsSection.SYSTEM -> SystemSection()
                    SettingsSection.ABOUT -> AboutSection()
                }
            }
        }
    }
}

/** A section in the rail. Moving focus onto it opens it, so up/down on the rail flips sections. */
@Composable
internal fun NavItem(@DrawableRes icon: Int, label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when { selected -> c.secondaryContainer; focused -> c.surfaceContainerHigh; else -> Color.Transparent },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val select by rememberUpdatedState(onClick)
    LaunchedEffect(focused) { if (focused && !selected) select() }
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
 * One setting: label on the left, its control on the right. The whole row is a single gamepad
 * stop with a focus ring; A runs [onClick] and left/right runs [onStep] (-1 / +1). The control
 * itself is touch-only, so the d-pad never stops inside a row. [wide] gives the control the
 * remaining width instead of the label.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    enabled: Boolean = true,
    wide: Boolean = false,
    onStep: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.surfaceContainerHighest else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val step by rememberUpdatedState(onStep)
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(ROW_SHAPE)
            .background(bg)
            .innerFocusRing(focused, ROW_SHAPE)
            .onKeyEvent { e ->
                val s = step
                if (s == null || !enabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { s(-1); true }
                    Key.DirectionRight -> { s(1); true }
                    else -> false
                }
            }
            .then(
                if (onClick != null) Modifier.clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
                else Modifier.focusable(enabled, interaction),
            )
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Ico(icon, tint = c.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Text(
            title, style = MaterialTheme.typography.titleMedium,
            modifier = (if (wide) Modifier else Modifier.weight(1f)).padding(end = 16.dp),
        )
        Box((if (wide) Modifier.weight(1f) else Modifier).noFocus(), contentAlignment = Alignment.CenterEnd) { trailing() }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) =
    SettingRow(title, onClick = { onChange(!checked) }) { Switch(checked, null) }

/** Left/right steps through the options; A cycles. */
@Composable
fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, onSelect: (T) -> Unit) {
    val i = options.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    SettingRow(
        title,
        enabled = enabled,
        onStep = { d -> options.getOrNull(i + d)?.let { onSelect(it.first) } },
        onClick = { onSelect(options[(i + 1) % options.size].first) },
    ) { Choice(options, selected, enabled, compact = true, onSelect = onSelect) }
}

/** Connected single-select button group. [compact] sizes it to its content (for the end of a row). */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, enabled: Boolean = true, compact: Boolean = false, onSelect: (T) -> Unit) {
    Row(
        if (compact) Modifier else Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, (value, label) ->
            ToggleButton(
                checked = value == selected,
                onCheckedChange = { onSelect(value) },
                enabled = enabled,
                modifier = if (compact) Modifier.widthIn(min = 76.dp) else Modifier.weight(1f),
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
            ) { Text(label, maxLines = 1) }
        }
    }
}

@Composable
private fun SliderRow(title: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val step = (range.endInclusive - range.start) / 20f
    SettingRow(title, onStep = { d -> onChange((value + d * step).coerceIn(range)) }) {
        Slider(value, onChange, valueRange = range, modifier = Modifier.width(360.dp))
    }
}

@Composable
private fun StepperRow(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    SettingRow(title, onStep = { d -> (value + d).takeIf { it in min..max }?.let(onChange) }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ onChange(value - 1) }, IconButtonDefaults.shapes(), enabled = value > min) { Ico(R.drawable.ic_remove) }
            Text(
                "$value", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.width(56.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            FilledTonalIconButton({ onChange(value + 1) }, IconButtonDefaults.shapes(), enabled = value < max) { Ico(R.drawable.ic_add) }
        }
    }
}

@Composable
private fun ActionRow(@DrawableRes icon: Int, title: String, detail: String? = null, enabled: Boolean = true, onClick: () -> Unit) =
    SettingRow(title, icon = icon, enabled = enabled, onClick = onClick) {
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

/**
 * Color swatch: a circle that turns into a rounded square with a check when selected.
 * With [dot], unselected swatches show a dot in the content color (for light-on-dark variants).
 */
@Composable
fun Swatch(
    color: Color, selected: Boolean, check: Color, size: androidx.compose.ui.unit.Dp = 48.dp,
    dot: Boolean = false, onClick: () -> Unit,
) {
    val corner by animateFloatAsState(if (selected) 28f else 50f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    val shape = RoundedCornerShape(percent = corner.roundToInt())
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(color)
            .then(if (color.luminance() < 0.06f) Modifier.border(1.dp, check.copy(alpha = 0.25f), shape) else Modifier)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when {
            selected -> Ico(R.drawable.ic_check, tint = check, size = size * 0.45f)
            dot -> Box(Modifier.size(size * 0.3f).clip(CircleShape).background(check))
        }
    }
}

@Composable
private fun LinkRow(@DrawableRes icon: Int, title: String, onClick: () -> Unit) =
    SettingRow(title, icon = icon, onClick = onClick) {
        Ico(R.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Group("Colors") {
        LinkRow(R.drawable.ic_home, "Home") { vm.settingsSection = SettingsSection.HOME }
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
    ) {
        LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            items(seeds) { seed ->
                if (seed == SEED_SYSTEM) {
                    // System (Material You from the wallpaper / system theme).
                    Box(contentAlignment = Alignment.Center) {
                        Swatch(c.surfaceContainerHighest, look.seed == SEED_SYSTEM, c.onSurface, size = 40.dp) {
                            onChange(look.copy(seed = SEED_SYSTEM))
                        }
                        if (look.seed != SEED_SYSTEM) Ico(R.drawable.ic_android, tint = c.onSurfaceVariant, size = 20.dp)
                    }
                } else {
                    val preview = remember(seed, look.style, dark) { seedScheme(seed, look.style, dark).let { it.primary to it.onPrimary } }
                    Swatch(preview.first, look.seed == seed, preview.second, size = 40.dp) { onChange(look.copy(seed = seed)) }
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
    SwitchRow("Pure black", look.pureBlack) { onChange(look.copy(pureBlack = it)) }
}

@Composable
private fun HomeSection(vm: MainViewModel) {
    val s = vm.settings
    Group("Appearance") {
        LookRows(s.home) { vm.updateSettings(s.copy(home = it)) }
        SwitchRow("Colorful buttons", s.colorfulButtons) { vm.updateSettings(s.copy(colorfulButtons = it)) }
    }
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
        ) { vm.updateSettings(s.copy(closeAllBackground = it)) }
        ActionRow(R.drawable.ic_visibility, "Unhide all apps", detail = if (hidden > 0) "$hidden" else null, enabled = hidden > 0) {
            vm.unhideAll()
        }
    }
}

@Composable
private fun DeckSection(vm: MainViewModel) {
    val s = vm.settings
    Group("Brightness") {
        SwitchRow("Deck brightness", s.deckBrightnessOn) { vm.updateSettings(s.copy(deckBrightnessOn = it)) }
        if (s.deckBrightnessOn) {
            SliderRow("Level", s.deckBrightness, 0.02f..1f) { vm.updateSettings(s.copy(deckBrightness = it)) }
        }
        ChoiceRow("Dim after", listOf(0 to "Off", 15 to "15s", 30 to "30s", 60 to "1m", 300 to "5m"), s.dimAfterSec) {
            vm.updateSettings(s.copy(dimAfterSec = it))
        }
        SliderRow("Dim level", s.dimFactor, 0.05f..0.8f) { vm.updateSettings(s.copy(dimFactor = it)) }
        ChoiceRow("Screen off after", listOf(0 to "Off", 5 to "5m", 10 to "10m", 30 to "30m", 60 to "1h"), s.offAfterMin) {
            vm.updateSettings(s.copy(offAfterMin = it))
        }
        ChoiceRow(
            "Screen off method",
            listOf(ScreenOffMethod.BLANK to "Blank screen", ScreenOffMethod.LOCK to "Lock screen"),
            s.screenOffMethod,
        ) { vm.updateSettings(s.copy(screenOffMethod = it)) }
        if (s.screenOffMethod == ScreenOffMethod.BLANK) {
            ChoiceRow("Sleep after", listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h"), s.sleepAfterMin) {
                vm.updateSettings(s.copy(sleepAfterMin = it))
            }
        }
        SwitchRow("Pixel shift", s.pixelShift) { vm.updateSettings(s.copy(pixelShift = it)) }
    }
    Group("Sound") {
        SwitchRow("Tap sounds", s.tapSounds) { vm.setTapSounds(it) }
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

@Composable
private fun SystemSection() {
    val context = LocalContext.current
    Group("System") {
        ActionRow(R.drawable.ic_settings, "Android settings") { runCatching { context.startActivity(AppRepository.SETTINGS) } }
        ActionRow(R.drawable.ic_home_app_logo, "Default home app") { runCatching { context.startActivity(AppRepository.HOME_SETTINGS) } }
    }
}

@Composable
private fun AboutSection() {
    val context = LocalContext.current
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
    }
    Group("Deck") {
        ActionRow(R.drawable.ic_info, "Version", detail = version) {}
    }
}

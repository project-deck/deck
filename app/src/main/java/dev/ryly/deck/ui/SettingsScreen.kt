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
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** The settings tabs, in [SettingsSection] order: everyday ones first, Setup and About last. */
private val SECTIONS = listOf(
    Triple(SettingsSection.APPEARANCE, Res.drawable.ic_palette, "Appearance"),
    Triple(SettingsSection.HOME, Res.drawable.ic_home, "Home"),
    Triple(SettingsSection.DECK, Res.drawable.ic_dashboard, "Deck"),
    Triple(SettingsSection.INTEGRATIONS, Res.drawable.ic_g_extension, "Integrations"),
    Triple(SettingsSection.SETUP, Res.drawable.ic_g_check_circle, "Setup"),
    Triple(SettingsSection.ABOUT, Res.drawable.ic_info, "About"),
)

/**
 * A settings page's table of contents: the groups its [Group]s register, listed under the
 * selected tab like Add widget's rail lists a source's groups.
 */
private class SettingsToc(val scroll: androidx.compose.foundation.ScrollState) {
    /** Each group's top in the page's content, by title. */
    val tops = mutableStateMapOf<String, Float>()
    /** Each group's first row, for Right from its link. */
    val first = mutableMapOf<String, FocusRequester>()
    /** Each group's first row, to scroll it into view as focus would. */
    val firstBring = mutableMapOf<String, BringIntoViewRequester>()
    private val links = mutableMapOf<String, FocusRequester>()
    fun link(title: String) = links.getOrPut(title) { FocusRequester() }
    /** The page's content, which [tops] are measured in. */
    var content: LayoutCoordinates? = null
    /** A link picked in the rail stays current until the page is dragged or a row is focused. */
    var picked by mutableStateOf<String?>(null)
    /** The group of the focused row, while the page has focus. */
    var focused by mutableStateOf<String?>(null)
    val titles: List<String> get() = tops.entries.sortedBy { it.value }.map { it.key }
    /** How far below the page's top a group's top counts as being read. */
    var threshold = 0f

    /**
     * The group being read: a picked link, the focused row's group, or the last group whose top
     * has scrolled past the top of the page (the last one at the bottom, which can't reach it).
     */
    fun current(): String? {
        val all = titles
        return picked?.takeIf { it in tops } ?: focused?.takeIf { it in tops } ?: when {
            scroll.maxValue > 0 && scroll.value >= scroll.maxValue -> all.lastOrNull()
            else -> all.lastOrNull { (tops[it] ?: Float.MAX_VALUE) <= scroll.value + threshold } ?: all.firstOrNull()
        }
    }

    fun place(title: String, coords: LayoutCoordinates) {
        val c = content?.takeIf { it.isAttached } ?: return
        if (!coords.isAttached) return
        val y = c.localPositionOf(coords, Offset.Zero).y
        if (tops[title]?.let { kotlin.math.abs(it - y) < 0.5f } != true) tops[title] = y
    }
}

/** A [Group] in a settings page: its title, and its first row's focus. */
private class GroupSlot(val title: String, val requester: FocusRequester, val bring: BringIntoViewRequester) {
    var claimed = false
}

private val LocalToc = compositionLocalOf<SettingsToc?> { null }

private val LocalGroup = compositionLocalOf<GroupSlot?> { null }

/** Lets the first [SettingRow] in a section claim focus when moving Right from the settings tabs. */
private class FirstSettingSlot(val requester: FocusRequester) {
    var claimed = false
}

/** Where a section's rows record themselves when focused. */
private class LastSetting {
    var section: SettingsSection? = null
    var row: FocusRequester? = null
    var group: String? = null
    var bring: BringIntoViewRequester? = null
    fun forSection(sec: SettingsSection, toc: SettingsToc): (FocusRequester, BringIntoViewRequester, String?) -> Unit = { r, b, g ->
        section = sec; row = r; bring = b; group = g
        toc.focused = g
        toc.picked = null
    }
}

private val LocalLastSetting = compositionLocalOf<((FocusRequester, BringIntoViewRequester, String?) -> Unit)?> { null }

private val LocalFirstSetting = compositionLocalOf<FirstSettingSlot?> { null }

@Composable
fun SettingsScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val inputMode = LocalInputModeManager.current.inputMode
    val scope = rememberCoroutineScope()
    val edge = LocalEdge.current

    BackHandler {
        if (vm.hiddenAppsOpen) vm.hiddenAppsOpen = false else vm.settingsOpen = false
    }

    val railFocus = remember { FocusRequester() }
    // On a narrow screen, one level at a time: the tabs, or one tab's page (SettingsPanes).
    val panes = rememberSettingsPanes()
    val selectedTab = remember { FocusRequester() }
    fun leavePage() {
        if (!panes.back()) return
        // Back on the tab that opened the page (gamepad rule 3).
        if (inputMode == InputMode.Keyboard) scope.launch { kotlinx.coroutines.delay(60); runCatching { selectedTab.requestFocus() } }
    }
    BackHandler(enabled = panes.showingPage && !vm.hiddenAppsOpen) { leavePage() }
    val sectionFirst = remember { SettingsSection.entries.associateWith { FocusRequester() } }
    val sectionScrolls = remember { SettingsSection.entries.associateWith { androidx.compose.foundation.ScrollState(0) } }
    val tocs = remember { SettingsSection.entries.associateWith { SettingsToc(sectionScrolls.getValue(it)) } }
    val readAt = with(LocalDensity.current) { 120.dp.toPx() }
    tocs.values.forEach { it.threshold = readAt }
    // The tab whose group links are open. Tapping a tab opens them, and so does going into its
    // page with A or Right. Moving between tabs with the d-pad keeps them closed.
    var openFor by remember { mutableStateOf(if (inputMode == InputMode.Keyboard) null else vm.settingsSection) }
    val railState = rememberRailState(edge.v(28.dp))

    /** The setting last focused in the current section; Right from the tabs returns to it. */
    val lastSetting = remember { LastSetting() }

    // Changing tabs starts the new section at the top.
    LaunchedEffect(vm.settingsSection) {
        tocs.forEach { (sec, toc) -> if (sec != vm.settingsSection) toc.picked = null }
        if (lastSetting.section != vm.settingsSection) {
            lastSetting.section = null
            lastSetting.row = null
            sectionScrolls[vm.settingsSection]?.scrollTo(0)
        }
    }

    fun focusSectionTop() {
        val sec = vm.settingsSection
        sectionScrolls[sec]?.let { sc -> scope.launch { sc.animateScrollTo(0) } }
        sectionFirst[sec]?.let { r -> runCatching { r.requestFocus() } }
    }

    // Coming back from anything opened over Settings (a popup, Hidden apps) refocuses the row that
    // opened it. Without this, the layer's own restore lands on the first item.
    val covered = vm.panel != null || openChoice != null || vm.hiddenAppsOpen
    LaunchedEffect(covered) {
        if (covered || inputMode != InputMode.Keyboard) return@LaunchedEffect
        val row = lastSetting.row.takeIf { lastSetting.section == vm.settingsSection } ?: return@LaunchedEffect
        kotlinx.coroutines.delay(50)
        runCatching { row.requestFocus() }
    }

    /** Right from the settings tabs: back to the last focused setting, or the top after a tab change. */
    fun focusSection() {
        openFor = vm.settingsSection
        val row = lastSetting.row.takeIf { lastSetting.section == vm.settingsSection }
        if (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) return
        focusSectionTop()
    }

    /**
     * A group's link was picked. A tap scrolls its group to the top of the page. Focus scrolls the
     * row that Right would focus into view the way focus itself would, so going in doesn't scroll
     * again; it skips this when the link is already picked (coming back with Left).
     */
    fun pick(sec: SettingsSection, title: String, tapped: Boolean) {
        val toc = tocs.getValue(sec)
        if (toc.picked == title && !tapped) return
        toc.picked = title
        if (tapped) {
            val y = toc.tops[title] ?: return
            scope.launch { sectionScrolls.getValue(sec).animateScrollTo(y.roundToInt()) }
        } else {
            val bring = lastSetting.bring.takeIf { lastSetting.section == sec && lastSetting.group == title } ?: toc.firstBring[title]
            scope.launch { runCatching { bring?.bringIntoView() } }
        }
    }

    /** Left from a page: the link of the group being read, opening the links if they're closed. */
    fun focusCurrentLink(sec: SettingsSection): Boolean {
        val toc = tocs.getValue(sec)
        val g = (toc.focused ?: toc.current())?.takeIf { toc.titles.size > 1 } ?: return false
        openFor = sec
        toc.picked = g
        if (runCatching { toc.link(g).requestFocus() }.getOrDefault(false)) return true
        scope.launch {
            repeat(20) {
                kotlinx.coroutines.delay(16)
                if (runCatching { toc.link(g).requestFocus() }.getOrDefault(false)) return@launch
            }
            runCatching { selectedTab.requestFocus() }
        }
        return true
    }

    /** Right from a group's link: the setting last focused in that group, or its first one. */
    fun focusGroup(sec: SettingsSection, title: String) {
        val row = lastSetting.row.takeIf { lastSetting.section == sec && lastSetting.group == title }
        if (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) return
        val first = tocs.getValue(sec).first[title]
        if (first != null && runCatching { first.requestFocus() }.getOrDefault(false)) return
        focusSection()
    }

    // Opening Settings focuses the selected tab. After a tab change (L1/R1, a tap) focus goes to
    // the selected tab too, since the page it was in may be gone.
    val openFocus = autoFocus()
    LaunchedEffect(vm.settingsSection) {
        kotlinx.coroutines.delay(50)
        runCatching { selectedTab.requestFocus() }
    }

    // Never lose focus (gamepad rule 4): if the d-pad is in use and nothing in Settings has focus
    // while nothing covers it, the selected tab takes it back.
    var anyFocus by remember { mutableStateOf(false) }
    LaunchedEffect(anyFocus, covered, inputMode) {
        if (anyFocus || covered || inputMode != InputMode.Keyboard) return@LaunchedEffect
        kotlinx.coroutines.delay(150)
        runCatching { selectedTab.requestFocus() }
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).onFocusChanged { anyFocus = it.hasFocus }) {
        FocusLayer(blocked = vm.hiddenAppsOpen, Modifier.fillMaxSize()) {
            SettingsPanes(panes, tabsWidth = 272.dp + edge.h(28.dp), Modifier.fillMaxSize(), tabs = { narrow ->
                // Scrolls when the tabs don't fit (a high UI scale).
                Column(
                    Modifier
                        .padding(start = edge.h(if (narrow) 16.dp else 28.dp))
                        .fillMaxSize()
                        .rail(railState)
                        .padding(top = edge.v(28.dp), end = if (narrow) edge.h(16.dp) else 12.dp, bottom = edge.v(28.dp)),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 20.dp)) {
                        // Touch only; the gamepad goes back with B.
                        IconButton(
                            { vm.settingsOpen = false }, IconButtonDefaults.shapes(),
                            Modifier.noFocus(),
                        ) { Ico(Res.drawable.ic_arrow_back) }
                        Spacer(Modifier.width(8.dp))
                        Text("Settings", style = MaterialTheme.typography.headlineSmall)
                    }
                    // Left from the content lands on the highlighted group link, or the selected tab (the page handles it).
                    // Right from the tabs returns to the setting last focused in this section (reversible).
                    Column(
                        Modifier
                            .focusRequester(railFocus)
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SECTIONS.forEach { (sec, icon, label) ->
                            val toc = tocs.getValue(sec)
                            val selected = vm.settingsSection == sec
                            val current by remember(toc) { derivedStateOf { toc.current() } }
                            RailEntry(
                                railState,
                                icon = icon,
                                label = label,
                                // One level at a time: no tab looks picked, and focus never opens one (gamepad rule 1).
                                selected = !narrow && selected,
                                open = !narrow && selected && openFor == sec,
                                links = if (!narrow && selected) toc.titles else emptyList(),
                                current = current,
                                selectOnFocus = !narrow,
                                modifier = (if (selected) Modifier.focusRequester(openFocus).focusRequester(selectedTab) else Modifier)
                                    .onKeyEvent {
                                        if (!narrow && it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                            focusSection()
                                            true
                                        } else false
                                    },
                                trailing = if (narrow) { { Ico(Res.drawable.ic_chevron_right, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 20.dp) } } else null,
                                // Moving onto a tab shows its page, with its links closed.
                                onFocusSelect = { vm.settingsSection = sec; openFor = null },
                                linkModifier = { title ->
                                    Modifier.focusRequester(toc.link(title)).onKeyEvent {
                                        if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) { focusGroup(sec, title); true } else false
                                    }
                                },
                                // Like the tabs, focusing a link shows its group; A or Right goes into it.
                                onLinkFocus = { pick(sec, it, tapped = false) },
                                onLink = { if (inputMode == InputMode.Keyboard) focusGroup(sec, it) else pick(sec, it, tapped = true) },
                            ) {
                                // A tap opens the tab's links; A also goes into its page.
                                vm.settingsSection = sec
                                openFor = sec
                                if (narrow) panes.pageOpen = true
                                if (inputMode != InputMode.Touch) {
                                    if (narrow) scope.launch { kotlinx.coroutines.delay(60); focusSectionTop() } else focusSectionTop()
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        NavItem(
                            icon = Res.drawable.ic_android,
                            label = "Android",
                            selected = false,
                            selectOnFocus = false,
                            modifier = Modifier.onKeyEvent {
                                if (!narrow && it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                    focusSection()
                                    true
                                } else false
                            },
                        ) { runCatching { context.startActivity(AppRepository.SETTINGS) } }
                    }
                }
            }, page = { narrow ->
                val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    vm.settingsSection,
                    transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                    modifier = Modifier.fillMaxSize(),
                    label = "section",
                ) { sec ->
                    val slot = remember(sec) { FirstSettingSlot(sectionFirst.getValue(sec)) }
                    val scroll = sectionScrolls.getValue(sec)
                    val toc = tocs.getValue(sec)
                    // Dragging the page lets the table of contents follow the scroll again.
                    LaunchedEffect(scroll) {
                        scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) toc.picked = null }
                    }
                    // A row and a half ahead: the next row, or the next group's header and first row.
                    CompositionLocalProvider(
                        LocalFirstSetting provides slot,
                        LocalLastSetting provides lastSetting.forSection(sec, toc),
                        LocalToc provides toc,
                        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberShowAhead(140.dp),
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            if (narrow) NarrowPageHeader(
                                SECTIONS.first { it.first == sec }.third, onBack = ::leavePage,
                                Modifier.padding(start = edge.h(0.dp), top = edge.v(16.dp)),
                            )
                            Column(
                                Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .focusProperties {
                                        if (!narrow) left = railFocus
                                        // Up from the first setting and Down from the last stay put.
                                        // Narrow, there's nothing beside the page either.
                                        onExit = {
                                            val d = requestedFocusDirection
                                            if (d == FocusDirection.Up || d == FocusDirection.Down || (narrow && (d == FocusDirection.Left || d == FocusDirection.Right))) {
                                                cancelFocusChange()
                                            }
                                        }
                                    }
                                    .onFocusChanged { if (!it.hasFocus) toc.focused = null }
                                    // Left goes to the link of the group being read, or to the tab.
                                    .onKeyEvent {
                                        if (narrow || it.type != KeyEventType.KeyDown || it.key != Key.DirectionLeft) return@onKeyEvent false
                                        focusCurrentLink(sec) || runCatching { selectedTab.requestFocus() }.getOrDefault(false)
                                    }
                                    .focusGroup()
                                    .verticalScroll(scroll)
                                    .padding(
                                        start = if (narrow) edge.h(16.dp) else 24.dp,
                                        end = edge.h(if (narrow) 16.dp else 56.dp),
                                        top = edge.v(if (narrow) 20.dp else 40.dp),
                                        bottom = edge.v(48.dp),
                                    )
                                    .onPlaced { toc.content = it },
                                verticalArrangement = Arrangement.spacedBy(28.dp),
                            ) {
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
                    }
                }
            })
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

/** A section (or action, when [selectOnFocus] is false) in the settings tabs. */
@Composable
internal fun NavItem(
    icon: DrawableResource,
    label: String,
    selected: Boolean,
    modifier: Modifier,
    selectOnFocus: Boolean = true,
    trailing: (@Composable () -> Unit)? = null,
    /** What focus selecting it does, when that differs from a tap or A. */
    onFocusSelect: (() -> Unit)? = null,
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
    val select by rememberUpdatedState(onFocusSelect ?: onClick)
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
            modifier = if (trailing != null) Modifier.weight(1f) else Modifier,
        )
        trailing?.invoke()
    }
}

// --- building blocks -------------------------------------------------------

@Composable
fun Group(title: String, header: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    // In a settings page, each group is listed under its tab. An untitled group (a page's main
    // switch, above the rest) has no header and no link.
    val toc = LocalToc.current?.takeIf { title.isNotEmpty() }
    val slot = remember(toc, title) { toc?.let { GroupSlot(title, FocusRequester(), BringIntoViewRequester()) } }
    if (toc != null && slot != null) DisposableEffect(toc, title) {
        toc.first[title] = slot.requester
        toc.firstBring[title] = slot.bring
        onDispose {
            toc.tops.remove(title)
            toc.first.remove(title)
            toc.firstBring.remove(title)
        }
    }
    Column(if (toc != null) Modifier.onGloballyPositioned { toc.place(title, it) } else Modifier) {
        if (title.isNotEmpty() || header != null) Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f),
            )
            // Shown, not focusable: a status for the whole group (Setup's access level).
            header?.invoke()
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) { CompositionLocalProvider(LocalGroup provides slot) { content() } }
    }
}

private val ROW_SHAPE = RoundedCornerShape(20.dp)

/**
 * One setting: label (and optional short [description]) on the left, its control on the right.
 *
 * Gamepad navigation: the whole row is a single focus stop. Left/Right never edits a setting
 * directly—Left returns to the settings tabs. For adjustable settings ([onStep] != null), pressing A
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
    stackable: Boolean = false,
    onStep: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable SettingControlScope.(editing: Boolean) -> Unit = {},
) {
    val slot = LocalFirstSetting.current
    val firstModifier = remember(slot) {
        if (slot != null && !slot.claimed) {
            slot.claimed = true
            Modifier.focusRequester(slot.requester)
        } else Modifier
    }
    // The first row of its group too, for Right from the group's link.
    val group = LocalGroup.current
    val groupFirst = remember(group) {
        if (group != null && !group.claimed) {
            group.claimed = true
            Modifier.focusRequester(group.requester).bringIntoViewRequester(group.bring)
        } else Modifier
    }
    val bring = remember { BringIntoViewRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val record = LocalLastSetting.current
    LaunchedEffect(focused) { if (focused) record?.invoke(self, bring, group?.title) }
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

    SettingRowLayout(
        modifier
            .then(firstModifier)
            .then(groupFirst)
            .bringIntoViewRequester(bring)
            .focusRequester(self)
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
        stackable = stackable,
        wide = wide,
        controlModifier = Modifier.noFocus(),
        leading = icon?.let { { Ico(it, tint = c.onSurfaceVariant) } },
        label = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (description != null) {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.onSurfaceVariant,
                    )
                }
            }
        },
    ) { stacked -> SettingControlScope.of(stacked).trailing(editing) }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, description: String? = null, onChange: (Boolean) -> Unit) =
    SettingRow(title, description = description, onClick = { onChange(!checked) }) { Switch(checked, null) }

/** One of several options: the row shows the current value; A or tap opens a popup listing them. */
@Composable
fun <T> ChoiceRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    description: String? = null,
    enabled: Boolean = true,
    onSelect: (T) -> Unit,
) {
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    val select by rememberUpdatedState(onSelect)
    val opener = rememberChoiceOpener()
    SettingRow(
        title,
        modifier = Modifier.focusRequester(opener.row),
        description = description,
        enabled = enabled,
        onClick = {
            opener.open(ChoicePopup(
                title,
                options.map { ChoiceOption(it.second) },
                options.indexOfFirst { it.first == selected },
            ) { i -> select(options[i].first) })
        },
    ) { ValueText(current) }
}

@Composable
private fun ValueText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)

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
    SettingRow(title, stackable = true, onStep = { d -> onChange((value + d * step).coerceIn(range)) }) { editing ->
        LaunchedEffect(editing) { if (!editing) onChangeFinished() }
        Slider(
            value, onChange, valueRange = range,
            onValueChangeFinished = onChangeFinished,
            modifier = Modifier
                // Below the title on a narrow row, the full width. Beside it, half the row, up to
                // 360 dp: every slider lines up, and at a high UI scale none squeezes its title.
                .layout { m, c ->
                    val w = if (stacked) c.maxWidth else minOf(c.maxWidth / 2, 360.dp.roundToPx())
                    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
                    layout(p.width, p.height) { p.place(0, 0) }
                }
                .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp),
        )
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

/** A read-only value. Still one focus stop, so the gamepad can scroll through it. */
@Composable
private fun InfoRow(title: String, value: String) = SettingRow(title, onClick = {}) {
    Text(
        value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 480.dp),
    )
}

/**
 * Color swatch: a circle that turns into a rounded square with a check when selected.
 * With [dot], unselected swatches show a dot in the content color (for light-on-dark variants).
 */
@Composable
fun Swatch(
    color: Color, selected: Boolean, check: Color, size: androidx.compose.ui.unit.Dp = 48.dp,
    dot: Boolean = false, focused: Boolean = false,
    modifier: Modifier = Modifier, interaction: MutableInteractionSource? = null,
    /** Paints the swatch instead of [color], for swatches that stand for several colors. */
    brush: androidx.compose.ui.graphics.Brush? = null,
    onClick: () -> Unit,
) {
    val corner by animateFloatAsState(if (selected) 28f else 50f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "corner")
    val shape = RoundedCornerShape(percent = corner.roundToInt())
    Box(
        modifier
            .size(size)
            .focusRing(focused, shape, gap = 3.dp, width = 3.dp)
            .clip(shape)
            .then(if (brush != null) Modifier.background(brush) else Modifier.background(color))
            .then(if (brush == null && color.luminance() < 0.06f) Modifier.border(1.dp, check.copy(alpha = 0.25f), shape) else Modifier)
            .then(
                if (interaction != null) Modifier.clickable(interaction, ripple(), onClick = onClick)
                else Modifier.clickable(onClick = onClick),
            ),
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
    // Home's colors are also the default for every deck page.
    Group("Colors") {
        LookRows(s.home) { vm.updateSettings(s.copy(home = it)) }
    }
    Group("Size and text") {
        ScaleRow(s.uiScale) { vm.updateSettings(vm.settings.copy(uiScale = it)) }
        SwitchRow("Rounded text", s.roundedText) { vm.updateSettings(s.copy(roundedText = it)) }
    }
}

/** Style, hue, theme and pure black for Home or one deck page. */
@Composable
internal fun ColumnScope.LookRows(look: Look, onChange: (Look) -> Unit) {
    HueRows(look, onChange)
    ChoiceRow("Theme", THEME_OPTIONS, look.theme) { onChange(look.copy(theme = it)) }
    SwitchRow("Pure black", look.pureBlack, description = "Use black backgrounds to save power on OLED screens.") {
        onChange(look.copy(pureBlack = it))
    }
}

/**
 * Palette styles by their Android 17 names, from least to most colorful. Bold is Fidelity, not
 * Expressive: Expressive turns the main color to another hue, so it wouldn't match the slider.
 */
private val HUE_STYLES = listOf("Neutral" to "Neutral", "TonalSpot" to "Soft", "Vibrant" to "Bright", "Fidelity" to "Bold")

/** Style (System, Monochrome or one of [HUE_STYLES]), then the hue slider for those four. */
@Composable
private fun ColumnScope.HueRows(look: Look, onChange: (Look) -> Unit) {
    val c = MaterialTheme.colorScheme
    val dark = c.isDark
    val current by rememberUpdatedState(look)
    val change by rememberUpdatedState(onChange)
    val custom = look.seed != SEED_SYSTEM && look.seed != SEED_WHITE
    // Styles preview in the chosen hue, or in the hue on screen until one is chosen, which is
    // also where picking a style from System or Monochrome starts.
    val seed = if (custom) look.seed else hueSeed(seedHue(c.primary.toArgb()))
    val white = seedScheme(SEED_WHITE, look.style, dark)
    val options = listOf(
        ChoiceOption("System", c.surfaceContainerHighest to c.onSurface, Res.drawable.ic_android),
        ChoiceOption("Monochrome", white.primary to white.onPrimary),
    ) + HUE_STYLES.map { (style, name) ->
        val s = seedScheme(seed, style, dark)
        ChoiceOption(
            name, s.primary to s.onPrimary,
            brush = androidx.compose.ui.graphics.Brush.linearGradient(listOf(s.primary, s.tertiary)),
        )
    }
    val styleIndex = HUE_STYLES.indexOfFirst { it.first == look.style }
    val selected = when {
        look.seed == SEED_SYSTEM -> 0
        look.seed == SEED_WHITE -> 1
        styleIndex >= 0 -> styleIndex + 2
        else -> -1 // A style from before these four (Expressive).
    }
    val opener = rememberChoiceOpener()
    SettingRow(
        "Style",
        modifier = Modifier.focusRequester(opener.row),
        onClick = {
            opener.open(ChoicePopup("Style", options, selected, swatches = true, labeled = true) { i ->
                val l = current
                when (i) {
                    0 -> change(l.copy(seed = SEED_SYSTEM))
                    1 -> change(l.copy(seed = SEED_WHITE))
                    else -> change(l.copy(seed = seed, style = HUE_STYLES[i - 2].first))
                }
            })
        },
    ) { ValueText(options.getOrNull(selected)?.label ?: look.style) }
    if (!custom) return
    // Keep the hue the slider set: turning it into a color and back drifts a little, and near
    // 0° it comes back as 359°, which threw the handle to the other end.
    val lastHue = remember { floatArrayOf(-1f) }
    val hue = remember(look.seed) {
        lastHue[0].takeIf { it >= 0f && hueSeed(it) == look.seed }
            ?: seedHue(look.seed).let { if (it >= HUE_MAX) 0f else it }
    }
    HueRow(hue) { lastHue[0] = it; change(current.copy(seed = hueSeed(it))) }
}

/** The hue slider's end: 360° is 0° again. */
private const val HUE_MAX = 359f

/** A slider over every hue; the theme follows it while it moves. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun HueRow(hue: Float, onChange: (Float) -> Unit) {
    val range = 0f..HUE_MAX
    SettingRow("Hue", stackable = true, onStep = { d -> onChange((hue + d * 10f).coerceIn(range)) }) { editing ->
        val state = remember { androidx.compose.material3.SliderState(hue, trackRange = range) }
        // The stored hue is the source of truth; the slider only reports moves.
        androidx.compose.runtime.SideEffect { if (state.value != hue) state.value = hue }
        Slider(
            state, onChange,
            modifier = (if (stacked) Modifier.fillMaxWidth() else Modifier.width(360.dp))
                .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp)
                // Its own layer, so the handle's outline can cut through the track to whatever
                // is behind the row, focused or not.
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
            thumb = { HueThumb() },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .clip(CircleShape)
                        .background(androidx.compose.ui.graphics.Brush.horizontalGradient(HUE_STOPS)),
                )
            },
        )
    }
}

/** The hue slider's handle: a bar with a see-through outline cut out of the track around it. */
@Composable
private fun HueThumb() {
    val bar = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .size(width = HUE_THUMB_WIDTH + HUE_THUMB_CUT * 2, height = 44.dp)
            .drawBehind {
                val cut = HUE_THUMB_CUT.toPx()
                drawRoundRect(
                    Color.Black, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width / 2),
                    blendMode = androidx.compose.ui.graphics.BlendMode.Clear,
                )
                drawRoundRect(
                    bar,
                    topLeft = androidx.compose.ui.geometry.Offset(cut, 0f),
                    size = androidx.compose.ui.geometry.Size(size.width - cut * 2, size.height),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius((size.width - cut * 2) / 2),
                )
            },
    )
}

private val HUE_THUMB_WIDTH = 4.dp
private val HUE_THUMB_CUT = 4.dp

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

/** Connected desktops and Home Assistant instances, with wizards to add more. */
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
                                KeyboardField("192.168.1.10") {
                                    OutlinedTextField(
                                        address,
                                        { address = it.take(120).trim(); addressError = null },
                                        Modifier.weight(1f),
                                        placeholder = { Text("192.168.1.10") },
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

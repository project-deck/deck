package dev.ryly.deck.ui.common

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// Moved from app/ (SettingsScreen.kt, Setup.kt, Focus.kt), so Deck and DeckTV share Settings: the tabs with
// their group links, groups, rows and the choice popup (ChoicePopup.kt).

/**
 * Scrolls focus into view with [ahead] of room past it, so the next item (and a group header
 * before it) shows too (gamepad guide, rule 6). Capped so the focused item stays fully visible.
 */
@Composable
fun rememberShowAhead(ahead: Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density, ahead) {
        val m = with(density) { ahead.toPx() }
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val margin = m.coerceAtMost((containerSize - size) / 2f).coerceAtLeast(0f)
                val start = offset - margin
                val end = offset + size + margin - containerSize
                return when { start < 0f -> start; end > 0f -> end; else -> 0f }
            }
        }
    }
}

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
    var section: Any? = null
    var row: FocusRequester? = null
    var group: String? = null
    var bring: BringIntoViewRequester? = null

    /**
     * Focus came into the page from its tab and hasn't moved to another row since, so Left goes
     * back to the tab (gamepad rule 3). Moving Up or Down hands Left to the group's link instead.
     */
    var fromTab = false
        private set
    private var entering = false
    private var entryRow: FocusRequester? = null

    /** Focus is going into the page: from its tab, or from elsewhere (a group's link). */
    fun enter(fromTab: Boolean) {
        this.fromTab = fromTab
        entering = fromTab
        entryRow = null
    }

    fun forSection(sec: Any, toc: SettingsToc): (FocusRequester, BringIntoViewRequester, String?) -> Unit = { r, b, g ->
        // The first row focused after going in from the tab is where focus landed; any other row
        // means it moved. The same row again (back from a popup) isn't a move.
        if (entering) { entering = false; entryRow = r } else if (r != entryRow) fromTab = false
        section = sec; row = r; bring = b; group = g
        toc.focused = g
        toc.picked = null
    }
}

private val LocalLastSetting = compositionLocalOf<((FocusRequester, BringIntoViewRequester, String?) -> Unit)?> { null }

private val LocalFirstSetting = compositionLocalOf<FirstSettingSlot?> { null }

/** One of the settings tabs: a page of [Group]s. */
class SettingsTab<S>(val key: S, val icon: DrawableResource, val label: String)

/** An entry under the settings tabs that leaves Settings (Android's own settings). */
class SettingsLink(val icon: DrawableResource, val label: String, val onClick: () -> Unit)

/**
 * Settings: the [tabs] on the left, each opening to list its page's groups as links, and the
 * selected tab's [page] on the right; one level at a time on a narrow screen ([SettingsPanes]).
 * The page is made of [Group]s of [SettingRow]s. Moved from Deck's SettingsScreen, so Deck and
 * DeckTV share it.
 *
 * [selected] is read when needed, not once per composition, so a tab picked and entered in one
 * press shows the right page. [onClose] is the touch-only back button; Back itself is the
 * caller's. [blocked]: a screen over Settings has focus. [covered]: anything over Settings (a
 * popup, a screen); when it goes, focus returns to the row that opened it. [over] is drawn over
 * the tabs and page, in the same box.
 */
@Composable
fun <S : Any> SettingsShell(
    tabs: List<SettingsTab<S>>,
    selected: () -> S,
    onSelect: (S) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    links: List<SettingsLink> = emptyList(),
    blocked: Boolean = false,
    covered: Boolean = false,
    /** Drawn over Settings, in the same box (Deck's Hidden apps). */
    over: @Composable BoxScope.() -> Unit = {},
    page: @Composable ColumnScope.(S) -> Unit,
) {
    val inputMode = LocalInputModeManager.current.inputMode
    val scope = rememberCoroutineScope()
    val edge = LocalEdge.current

    val railFocus = remember { FocusRequester() }
    // On a narrow screen, one level at a time: the tabs, or one tab's page (SettingsPanes).
    val panes = rememberSettingsPanes()
    val selectedTab = remember { FocusRequester() }
    fun leavePage() {
        if (!panes.back()) return
        // Back on the tab that opened the page (gamepad rule 3).
        if (inputMode == InputMode.Keyboard) scope.launch { kotlinx.coroutines.delay(60); runCatching { selectedTab.requestFocus() } }
    }
    BackHandler(enabled = panes.showingPage && !blocked) { leavePage() }
    val keys = remember(tabs) { tabs.map { it.key } }
    val sectionFirst = remember(keys) { keys.associateWith { FocusRequester() } }
    val sectionScrolls = remember(keys) { keys.associateWith { androidx.compose.foundation.ScrollState(0) } }
    val tocs = remember(keys) { keys.associateWith { SettingsToc(sectionScrolls.getValue(it)) } }
    val readAt = with(LocalDensity.current) { 120.dp.toPx() }
    tocs.values.forEach { it.threshold = readAt }
    // The tab whose group links are open. Tapping a tab opens them, and so does going into its
    // page with A or Right. Moving between tabs with the d-pad keeps them closed.
    var openFor by remember { mutableStateOf(if (inputMode == InputMode.Keyboard) null else selected()) }
    val railState = rememberRailState(edge.v(28.dp))

    /** The setting last focused in the current section; Right from the tabs returns to it. */
    val lastSetting = remember { LastSetting() }

    // Changing tabs starts the new section at the top.
    val shown = selected()
    LaunchedEffect(shown) {
        tocs.forEach { (sec, toc) -> if (sec != shown) toc.picked = null }
        if (lastSetting.section != shown) {
            lastSetting.section = null
            lastSetting.row = null
            sectionScrolls[shown]?.scrollTo(0)
        }
    }

    fun focusSectionTop() {
        val sec = selected()
        sectionScrolls[sec]?.let { sc -> scope.launch { sc.animateScrollTo(0) } }
        sectionFirst[sec]?.let { r -> runCatching { r.requestFocus() } }
    }

    // Coming back from anything opened over Settings (a popup, Hidden apps) refocuses the row that
    // opened it. Without this, the layer's own restore lands on the first item.
    LaunchedEffect(covered) {
        if (covered || inputMode != InputMode.Keyboard) return@LaunchedEffect
        val row = lastSetting.row.takeIf { lastSetting.section == selected() } ?: return@LaunchedEffect
        kotlinx.coroutines.delay(50)
        runCatching { row.requestFocus() }
    }

    /** Right from the settings tabs: back to the last focused setting, or the top after a tab change. */
    fun focusSection(fromTab: Boolean = true) {
        lastSetting.enter(fromTab)
        openFor = selected()
        val row = lastSetting.row.takeIf { lastSetting.section == selected() }
        if (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) return
        focusSectionTop()
    }

    /**
     * A group's link was picked. A tap scrolls its group to the top of the page. Focus scrolls the
     * row that Right would focus into view the way focus itself would, so going in doesn't scroll
     * again; it skips this when the link is already picked (coming back with Left).
     */
    fun pick(sec: S, title: String, tapped: Boolean) {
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
    fun focusCurrentLink(sec: S): Boolean {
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
    fun focusGroup(sec: S, title: String) {
        lastSetting.enter(fromTab = false)
        val row = lastSetting.row.takeIf { lastSetting.section == sec && lastSetting.group == title }
        if (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) return
        val first = tocs.getValue(sec).first[title]
        if (first != null && runCatching { first.requestFocus() }.getOrDefault(false)) return
        focusSection(fromTab = false)
    }

    // Opening Settings focuses the selected tab. After a tab change (L1/R1, a tap) focus goes to
    // the selected tab too, since the page it was in may be gone.
    val openFocus = autoFocus()
    LaunchedEffect(shown) {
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
    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).onFocusChanged { anyFocus = it.hasFocus }) {
        FocusLayer(blocked = blocked, Modifier.fillMaxSize()) {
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
                            onClose, IconButtonDefaults.shapes(),
                            Modifier.noFocus(),
                        ) { Ico(Res.drawable.ic_arrow_back) }
                        Spacer(Modifier.width(8.dp))
                        Text("Settings", style = MaterialTheme.typography.headlineSmall)
                    }
                    // Left from the content lands back on the tab, or on the highlighted group link once focus has moved (the page handles it).
                    // Right from the tabs returns to the setting last focused in this section (reversible).
                    Column(
                        Modifier
                            .focusRequester(railFocus)
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tabs.forEach { tab ->
                            val sec = tab.key
                            val toc = tocs.getValue(sec)
                            val selected = shown == sec
                            val current by remember(toc) { derivedStateOf { toc.current() } }
                            RailEntry(
                                railState,
                                icon = tab.icon,
                                label = tab.label,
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
                                onFocusSelect = { onSelect(sec); openFor = null },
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
                                onSelect(sec)
                                openFor = sec
                                if (narrow) panes.pageOpen = true
                                if (inputMode != InputMode.Touch) {
                                    lastSetting.enter(fromTab = !narrow)
                                    if (narrow) scope.launch { kotlinx.coroutines.delay(60); focusSectionTop() } else focusSectionTop()
                                }
                            }
                        }
                        if (links.isNotEmpty()) Spacer(Modifier.height(6.dp))
                        links.forEach { link -> NavItem(
                            icon = link.icon,
                            label = link.label,
                            selected = false,
                            selectOnFocus = false,
                            modifier = Modifier.onKeyEvent {
                                if (!narrow && it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                    focusSection(fromTab = false)
                                    true
                                } else false
                            },
                        ) { link.onClick() } }
                    }
                }
            }, page = { narrow ->
                val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    shown,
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
                                tabs.first { it.key == sec }.label, onBack = ::leavePage,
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
                                    // Left goes back to the tab if focus hasn't moved since coming
                                    // from it, else to the link of the group being read.
                                    .onKeyEvent {
                                        if (narrow || it.type != KeyEventType.KeyDown || it.key != Key.DirectionLeft) return@onKeyEvent false
                                        val tab = { runCatching { selectedTab.requestFocus() }.getOrDefault(false) }
                                        (lastSetting.fromTab && tab()) || focusCurrentLink(sec) || tab()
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
                                page(sec)
                            }
                        }
                    }
                }
            })
        }
        over()
    }
}

/** A section (or action, when [selectOnFocus] is false) in the settings tabs. */
@Composable
fun NavItem(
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
fun ValueText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)

/** A read-only value. Still one focus stop, so the gamepad can scroll through it. */
@Composable
fun InfoRow(title: String, value: String) = SettingRow(title, onClick = {}) {
    Text(
        value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = 480.dp),
    )
}

/**
 * One kind of access. [on] null: a link with no status of its own. [icon] marks rows that open
 * Android settings (links); Root has none, since a tap asks su in Deck.
 */
@Composable
fun SetupRow(
    icon: DrawableResource?,
    title: String,
    on: Boolean?,
    description: String? = null,
    missing: String = "Allow",
    missingMuted: Boolean = false,
    onClick: () -> Unit,
) = SettingRow(title, description = description, icon = icon, onClick = onClick) {
    val c = MaterialTheme.colorScheme
    when (on) {
        true -> Ico(Res.drawable.ic_check, tint = c.primary)
        false -> Text(missing, style = MaterialTheme.typography.bodyLarge, color = if (missingMuted) c.onSurfaceVariant else c.primary)
        null -> {}
    }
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

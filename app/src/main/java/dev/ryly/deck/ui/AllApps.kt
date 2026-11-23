package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.AppEntry
import dev.ryly.deck.data.AppFilter
import dev.ryly.deck.data.AppSort
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val SORT_LABELS = mapOf(
    AppSort.RECENT to "Recently used",
    AppSort.MOST_USED to "Most used",
    AppSort.LEAST_USED to "Least used",
    AppSort.NAME to "Name",
    AppSort.NEWEST to "Newest",
)
private val FILTER_LABELS = mapOf(
    AppFilter.ALL to "All",
    AppFilter.INSTALLED to "User",
    AppFilter.SYSTEM to "System",
    AppFilter.HIDDEN to "Hidden",
)

private const val COLUMNS = 6
private val GRID_SPACING = 18.dp
internal val APP_GRID_SIDE_PADDING = 56.dp
private val MENU_WIDTH = 260.dp
private val MENU_PADDING = 8.dp

private enum class HeaderMenu { FILTER, SORT }

@Composable
fun AllAppsScreen(vm: MainViewModel) {
    AppBrowserScreen(
        vm = vm,
        includeHidden = false,
        twoTapTouch = true,
        isDim = { it.prefKey in vm.appPrefs.hideAll },
        onAppClick = { vm.launch(it) },
        onAppOptions = { vm.panel = Panel.AppOptions(it) },
        onBack = { vm.allApps = false },
    )
}

/**
 * Reusable tabbed app browser with Games / Software tabs, Filter and Sort header dropdowns,
 * and a 6-column icon grid. Shared by All apps and Settings -> Hidden apps.
 */
@Composable
fun AppBrowserScreen(
    vm: MainViewModel,
    includeHidden: Boolean,
    twoTapTouch: Boolean,
    isDim: (AppEntry) -> Boolean,
    onAppClick: (AppEntry) -> Unit,
    onBack: () -> Unit,
    onAppOptions: ((AppEntry) -> Unit)? = null,
    badge: (@Composable BoxScope.(AppEntry) -> Unit)? = null,
    headerAction: (@Composable (focusRequester: FocusRequester, onRight: () -> Unit, onDown: () -> Unit) -> Unit)? = null,
) {
    val pager = rememberPagerState(initialPage = vm.allAppsTab) { 2 }
    var openMenu by remember { mutableStateOf<HeaderMenu?>(null) }
    var lastMenu by remember { mutableStateOf(HeaderMenu.FILTER) }
    openMenu?.let { lastMenu = it }

    BackHandler {
        if (openMenu != null) openMenu = null else onBack()
    }
    LaunchedEffect(vm.allAppsTab) {
        openMenu = null
        if (pager.currentPage != vm.allAppsTab) pager.animateScrollToPage(vm.allAppsTab)
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { vm.allAppsTab = it } }

    // The d-pad moves between the header controls and the visible grid only; tabs change with L/R or a tap.
    val headerFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val filterFocus = remember { FocusRequester() }
    val sortFocus = remember { FocusRequester() }
    val gridFocus = remember { List(2) { FocusRequester() } }

    // Root-relative anchors (right, bottom) for each header dropdown trigger.
    var rootPos by remember { mutableStateOf(Offset.Zero) }
    var filterAnchor by remember { mutableStateOf(IntOffset.Zero) }
    var sortAnchor by remember { mutableStateOf(IntOffset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onGloballyPositioned { rootPos = it.positionInRoot() },
    ) {
        FocusLayer(blocked = openMenu != null, Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // Header: Material 3 tonal back button + connected tab group on the left, optional action + filter and sort pills on the right.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = APP_GRID_SIDE_PADDING, end = APP_GRID_SIDE_PADDING, top = 24.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val c = MaterialTheme.colorScheme
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        Row(
                            Modifier.noFocus(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalIconButton(
                                onClick = onBack,
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier
                                    .size(44.dp)
                                    .focusProperties { canFocus = false },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = c.surfaceContainer,
                                    contentColor = c.onSurface,
                                ),
                            ) { Ico(Res.drawable.ic_arrow_back, size = 20.dp) }
                            Spacer(Modifier.width(14.dp))
                            TabGroup(pager.currentPage) { vm.allAppsTab = it }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier
                            .focusRequester(headerFocus)
                            .focusRestorer(filterFocus)
                            .focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        headerAction?.invoke(
                            actionFocus,
                            { runCatching { filterFocus.requestFocus() } },
                            { runCatching { gridFocus[pager.currentPage].requestFocus() } },
                        )
                        DropdownTrigger(
                            icon = if (vm.settings.filter == AppFilter.HIDDEN) Res.drawable.ic_visibility_off else Res.drawable.ic_filter_list,
                            label = FILTER_LABELS.getValue(vm.settings.filter),
                            active = vm.settings.filter != AppFilter.ALL,
                            expanded = openMenu == HeaderMenu.FILTER,
                            modifier = Modifier
                                .focusRequester(filterFocus)
                                .onGloballyPositioned { c ->
                                    val p = c.positionInRoot() - rootPos
                                    filterAnchor = IntOffset((p.x + c.size.width).roundToInt(), (p.y + c.size.height).roundToInt())
                                }
                                .onKeyEvent {
                                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                                    when (it.key) {
                                        Key.DirectionLeft -> {
                                            if (headerAction != null) runCatching { actionFocus.requestFocus() }
                                            true
                                        }
                                        Key.DirectionUp -> true
                                        Key.DirectionRight -> { runCatching { sortFocus.requestFocus() }; true }
                                        Key.DirectionDown -> { runCatching { gridFocus[pager.currentPage].requestFocus() }; true }
                                        else -> false
                                    }
                                },
                        ) { openMenu = if (openMenu == HeaderMenu.FILTER) null else HeaderMenu.FILTER }

                        DropdownTrigger(
                            icon = Res.drawable.ic_sort,
                            label = SORT_LABELS.getValue(vm.settings.sort),
                            active = false,
                            expanded = openMenu == HeaderMenu.SORT,
                            modifier = Modifier
                                .focusRequester(sortFocus)
                                .onGloballyPositioned { c ->
                                    val p = c.positionInRoot() - rootPos
                                    sortAnchor = IntOffset((p.x + c.size.width).roundToInt(), (p.y + c.size.height).roundToInt())
                                }
                                .onKeyEvent {
                                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                                    when (it.key) {
                                        Key.DirectionRight, Key.DirectionUp -> true
                                        Key.DirectionLeft -> { runCatching { filterFocus.requestFocus() }; true }
                                        Key.DirectionDown -> { runCatching { gridFocus[pager.currentPage].requestFocus() }; true }
                                        else -> false
                                    }
                                },
                        ) { openMenu = if (openMenu == HeaderMenu.SORT) null else HeaderMenu.SORT }
                    }
                }

                HorizontalPager(pager, Modifier.weight(1f)) { page ->
                    val games = page == 0
                    val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = Pair(vm.settings.filter, vm.settings.sort),
                        transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                        modifier = Modifier.fillMaxSize(),
                        label = "gridFade",
                    ) { (filter, sort) ->
                        AppIconGrid(
                            apps = vm.tabApps(games, includeHidden = includeHidden),
                            active = page == pager.currentPage,
                            focus = gridFocus[page],
                            isDim = isDim,
                            onClick = onAppClick,
                            twoTapTouch = twoTapTouch,
                            onOptions = onAppOptions,
                            badge = badge,
                            emptyIcon = if (games) Res.drawable.ic_sports_esports else Res.drawable.ic_apps,
                            resetKey = Triple(filter, sort, vm.panel != null),
                            onTopEdge = { runCatching { headerFocus.requestFocus() } },
                            onEmptyActive = { runCatching { filterFocus.requestFocus() } },
                        )
                    }
                }
            }
        }

        // In-window dropdown menu so MainActivity's gamepad remapping (A/B) and immersive bars stay intact.
        if (openMenu != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { openMenu = null } },
            )
        }
        val density = LocalDensity.current
        val menuPx = with(density) { (MENU_WIDTH + MENU_PADDING * 2).roundToPx() }
        val gapPx = with(density) { 8.dp.roundToPx() }
        val edgePx = with(density) { 16.dp.roundToPx() }
        val anchor = if (lastMenu == HeaderMenu.FILTER) filterAnchor else sortAnchor
        val motion = MaterialTheme.motionScheme
        AnimatedVisibility(
            visible = openMenu != null,
            modifier = Modifier.offset {
                IntOffset((anchor.x - menuPx).coerceAtLeast(edgePx), anchor.y + gapPx)
            },
            enter = scaleIn(motion.fastEffectsSpec(), initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)) +
                fadeIn(motion.fastEffectsSpec()),
            exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.95f, transformOrigin = TransformOrigin(1f, 0f)) +
                fadeOut(motion.fastEffectsSpec()),
        ) {
            val shape = RoundedCornerShape(24.dp)
            val c = MaterialTheme.colorScheme
            Surface(
                shape = shape,
                color = c.surfaceContainerHigh,
                shadowElevation = 10.dp,
                modifier = Modifier
                    .border(1.dp, c.outlineVariant.copy(alpha = 0.35f), shape)
                    .pointerInput(Unit) { detectTapGestures { } },
            ) {
                FocusLayer(blocked = openMenu == null, Modifier.padding(MENU_PADDING)) {
                    Column(Modifier.width(MENU_WIDTH)) {
                        when (lastMenu) {
                            HeaderMenu.FILTER -> AppFilter.entries.forEach { f ->
                                val selected = f == vm.settings.filter
                                MenuItem(
                                    if (f == AppFilter.HIDDEN) Res.drawable.ic_visibility_off else Res.drawable.ic_filter_list,
                                    FILTER_LABELS.getValue(f),
                                    modifier = if (selected) Modifier.focusRequester(autoFocus(openMenu == HeaderMenu.FILTER, openMenu)) else Modifier,
                                    selected = selected,
                                ) {
                                    vm.updateSettings(vm.settings.copy(filter = f))
                                    openMenu = null
                                }
                            }
                            HeaderMenu.SORT -> AppSort.entries.forEach { s ->
                                val selected = s == vm.settings.sort
                                MenuItem(
                                    Res.drawable.ic_sort,
                                    SORT_LABELS.getValue(s),
                                    modifier = if (selected) Modifier.focusRequester(autoFocus(openMenu == HeaderMenu.SORT, openMenu)) else Modifier,
                                    selected = selected,
                                ) {
                                    vm.updateSettings(vm.settings.copy(sort = s))
                                    openMenu = null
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
internal fun DropdownTrigger(
    icon: DrawableResource,
    label: String,
    active: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val highlighted = active || expanded
    val bg by animateColorAsState(
        if (highlighted) c.primaryContainer else c.surfaceContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val fg by animateColorAsState(
        if (highlighted) c.onPrimaryContainer else c.onSurface,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "fg",
    )
    val iconTint by animateColorAsState(
        if (highlighted) c.onPrimaryContainer else c.onSurfaceVariant,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "ico",
    )
    val chevronRot by animateFloatAsState(
        if (expanded) 180f else 0f,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "chev",
    )
    Row(
        modifier
            .height(44.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ico(icon, tint = iconTint, size = 18.dp)
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Ico(
            Res.drawable.ic_g_expand_more,
            modifier = Modifier.graphicsLayer { rotationZ = chevronRot },
            tint = iconTint,
            size = 18.dp,
        )
    }
}

@Composable
private fun TabGroup(selected: Int, onSelect: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    val colors = ToggleButtonDefaults.colors(
        containerColor = c.surfaceContainer,
        contentColor = c.onSurfaceVariant,
        checkedContainerColor = c.secondaryContainer,
        checkedContentColor = c.onSecondaryContainer,
    )
    val tabs = listOf(
        Res.drawable.ic_sports_esports to "Games",
        Res.drawable.ic_apps to "Software",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        tabs.forEachIndexed { i, (icon, label) ->
            ToggleButton(
                checked = selected == i,
                onCheckedChange = { onSelect(i) },
                modifier = Modifier
                    .height(44.dp)
                    .focusProperties { canFocus = false },
                colors = colors,
                shapes = if (i == 0) ButtonGroupDefaults.connectedLeadingButtonShapes()
                else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                contentPadding = PaddingValues(horizontal = 16.dp),
            ) {
                Ico(icon, size = 18.dp)
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

private data class GridLabelAnchor(val key: String, val label: String, val cx: Float, val topY: Float, val icon: android.graphics.drawable.Drawable? = null)

/**
 * Shared 6-column app grid with uniform X/Y spacing, a floating label pill above the focused/selected
 * tile, generous bottom scroll padding, and exact-column D-pad Up/Down navigation.
 */
@Composable
fun AppIconGrid(
    apps: List<AppEntry>,
    active: Boolean,
    focus: FocusRequester,
    isDim: (AppEntry) -> Boolean,
    onClick: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
    twoTapTouch: Boolean = true,
    onOptions: ((AppEntry) -> Unit)? = null,
    badge: (@Composable BoxScope.(AppEntry) -> Unit)? = null,
    emptyIcon: DrawableResource = Res.drawable.ic_apps,
    resetKey: Any? = null,
    onTopEdge: () -> Unit = {},
    onEmptyActive: () -> Unit = {},
) {
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val tileFocuses = remember { HashMap<Int, FocusRequester>() }
    var touchedKey by remember { mutableStateOf<String?>(null) }
    var activeLabel by remember { mutableStateOf<GridLabelAnchor?>(null) }
    var boxPos by remember { mutableStateOf(Offset.Zero) }
    val inputMode = LocalInputModeManager.current.inputMode

    LaunchedEffect(active, inputMode, resetKey) {
        if (!active || inputMode != InputMode.Touch) touchedKey = null
        if (!active) activeLabel = null
    }

    // Top-left app, whenever this grid becomes active or its first app changes.
    val first = autoFocus(active && apps.isNotEmpty(), apps.firstOrNull()?.key)
    LaunchedEffect(active, apps.isEmpty()) {
        if (active && apps.isEmpty()) onEmptyActive()
    }

    fun moveVertical(target: Int) {
        val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == target }
        if (visible && runCatching { tileFocuses[target]?.requestFocus() }.isSuccess) return
        scope.launch {
            gridState.scrollToItem((target - target % COLUMNS).coerceAtLeast(0))
            delay(16)
            runCatching { tileFocuses[target]?.requestFocus() }
        }
    }

    if (apps.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Ico(emptyIcon, Modifier.alpha(0.3f), size = 64.dp)
        }
        return
    }

    val keepMargin = remember {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                // Keep ~half of the adjacent row in view above/below the focused row (and keep edge rows clear).
                val margin = (size * 0.55f).coerceAtMost((containerSize - size) / 2f).coerceAtLeast(0f)
                val start = offset - margin
                val end = offset + size + margin - containerSize
                return when {
                    start < 0f -> start
                    end > 0f -> end
                    else -> 0f
                }
            }
        }
    }

    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { boxPos = it.positionInRoot() },
    ) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides keepMargin) {
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(COLUMNS),
                contentPadding = PaddingValues(
                    start = APP_GRID_SIDE_PADDING,
                    end = APP_GRID_SIDE_PADDING,
                    top = 48.dp,
                    bottom = APP_GRID_SIDE_PADDING,
                ),
                horizontalArrangement = Arrangement.spacedBy(GRID_SPACING),
                verticalArrangement = Arrangement.spacedBy(GRID_SPACING),
                // Inactive neighbouring grids stay composed while swiping; keep the gamepad out of them.
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (twoTapTouch) Modifier.pointerInput(Unit) { detectTapGestures { touchedKey = null } } else Modifier)
                    .focusRequester(focus)
                    .focusRestorer(first)
                    .then(if (active) Modifier else Modifier.noFocus()),
            ) {
                itemsIndexed(apps, key = { _, a -> a.key }) { i, app ->
                    val col = i % COLUMNS
                    val req = if (i == 0) first else tileFocuses.getOrPut(i) { FocusRequester() }
                    tileFocuses[i] = req
                    GridApp(
                        dim = isDim(app),
                        selected = twoTapTouch && touchedKey == app.key,
                        requireSecondTap = twoTapTouch,
                        onSelect = { touchedKey = app.key },
                        onClick = { touchedKey = null; onClick(app) },
                        onOptions = onOptions?.let { cb -> { cb(app) } },
                        onActiveBounds = { cx, topY ->
                            activeLabel = GridLabelAnchor(app.key, app.label, cx - boxPos.x, topY - boxPos.y, app.hostIcon)
                        },
                        onInactive = {
                            if (activeLabel?.key == app.key) activeLabel = null
                        },
                        modifier = Modifier
                            .focusRequester(req)
                            // Explicit vertical/edge navigation so Up/Down always stays in the exact same column.
                            .onKeyEvent {
                                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                                when (it.key) {
                                    Key.DirectionUp -> {
                                        if (i < COLUMNS) onTopEdge() else moveVertical(i - COLUMNS)
                                        true
                                    }
                                    Key.DirectionDown -> {
                                        val lastRow = apps.lastIndex / COLUMNS
                                        if (i / COLUMNS < lastRow) {
                                            moveVertical((i + COLUMNS).coerceAtMost(apps.lastIndex))
                                        }
                                        true
                                    }
                                    Key.DirectionLeft -> col == 0
                                    Key.DirectionRight -> col == COLUMNS - 1 || i == apps.lastIndex
                                    else -> false
                                }
                            },
                        badge = badge?.let { b -> { b(app) } },
                    ) { AppIcon(app.icon, Modifier.fillMaxSize(), fill = app.fillIcon) }
                }
            }
        }

        // Floating pill label above the focused/selected app so icons keep tight, uniform X/Y spacing.
        val lbl = activeLabel
        if (lbl != null) {
            val c = MaterialTheme.colorScheme
            val density = LocalDensity.current
            val gapPx = with(density) { 14.dp.roundToPx() }
            val sidePx = with(density) { 16.dp.roundToPx() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .layout { m, constraints ->
                        val p = m.measure(constraints.copy(minWidth = 0, minHeight = 0, maxWidth = with(density) { 300.dp.roundToPx() }))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            val x = (lbl.cx - p.width / 2f).roundToInt().coerceIn(sidePx, (constraints.maxWidth - p.width - sidePx).coerceAtLeast(sidePx))
                            val y = (lbl.topY - p.height - gapPx).roundToInt().coerceAtLeast(4)
                            p.place(x, y)
                        }
                    },
            ) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(c.surfaceContainerHighest.copy(alpha = 0.94f))
                        .border(1.dp, c.outlineVariant.copy(alpha = 0.35f), CircleShape)
                        .padding(horizontal = 14.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    lbl.icon?.let { Box(Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))) { AppIcon(it, Modifier.fillMaxSize()) } }
                    Text(
                        lbl.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = c.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridApp(
    dim: Boolean,
    selected: Boolean,
    requireSecondTap: Boolean,
    onSelect: () -> Unit,
    onClick: () -> Unit,
    onOptions: (() -> Unit)?,
    onActiveBounds: (cx: Float, topY: Float) -> Unit,
    onInactive: () -> Unit,
    modifier: Modifier = Modifier,
    badge: (@Composable BoxScope.() -> Unit)? = null,
    icon: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || selected
    val scale by animateFloatAsState(
        when { pressed -> 0.92f; active -> 1.05f; else -> 1f }, MaterialTheme.motionScheme.fastSpatialSpec(), label = "s",
    )
    val shape = RoundedCornerShape(22.dp)
    var bounds by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(active, bounds) {
        if (active && bounds != Offset.Zero) onActiveBounds(bounds.x, bounds.y) else if (!active) onInactive()
    }
    DisposableEffect(Unit) { onDispose { onInactive() } }

    Box(
        modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .onGloballyPositioned { c ->
                val p = c.positionInRoot()
                bounds = Offset(p.x + c.size.width / 2f, p.y)
            }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(active, shape, gap = 4.dp, width = 3.5.dp)
            .clip(shape)
            .onKeyEvent { if (onOptions != null && it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onOptions(); true } else false }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { if (requireSecondTap && !active) onSelect() else onClick() },
                onLongClick = onOptions,
            ),
    ) {
        Box(Modifier.fillMaxSize().alpha(if (dim) 0.4f else 1f)) { icon() }
        badge?.invoke(this)
    }
}

package dev.ryly.deck.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.R
import dev.ryly.deck.data.AppFilter
import dev.ryly.deck.data.AppSort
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
private val SIDE_PADDING = 56.dp
private val MENU_WIDTH = 260.dp
private val MENU_PADDING = 8.dp

private enum class HeaderMenu { FILTER, SORT }

@Composable
fun AllAppsScreen(vm: MainViewModel) {
    val pager = rememberPagerState(initialPage = vm.allAppsTab) { 2 }
    var openMenu by remember { mutableStateOf<HeaderMenu?>(null) }
    var lastMenu by remember { mutableStateOf(HeaderMenu.FILTER) }
    openMenu?.let { lastMenu = it }

    BackHandler {
        if (openMenu != null) openMenu = null else vm.allApps = false
    }
    LaunchedEffect(vm.allAppsTab) {
        openMenu = null
        if (pager.currentPage != vm.allAppsTab) pager.animateScrollToPage(vm.allAppsTab)
    }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { vm.allAppsTab = it } }

    // The d-pad moves between the header dropdowns and the visible grid only; tabs change with L/R or a tap.
    val headerFocus = remember { FocusRequester() }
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
                // Header: Material 3 tonal back button + connected tab group on the left, filter and sort pills on the right.
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = SIDE_PADDING, end = SIDE_PADDING, top = 24.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val c = MaterialTheme.colorScheme
                    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                        Row(
                            Modifier.noFocus(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilledTonalIconButton(
                                onClick = { vm.allApps = false },
                                shapes = IconButtonDefaults.shapes(),
                                modifier = Modifier
                                    .size(44.dp)
                                    .focusProperties { canFocus = false },
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = c.surfaceContainer,
                                    contentColor = c.onSurface,
                                ),
                            ) { Ico(R.drawable.ic_arrow_back, size = 20.dp) }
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
                        DropdownTrigger(
                            icon = if (vm.settings.filter == AppFilter.HIDDEN) R.drawable.ic_visibility_off else R.drawable.ic_filter_list,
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
                                        Key.DirectionLeft, Key.DirectionUp -> true
                                        Key.DirectionRight -> { runCatching { sortFocus.requestFocus() }; true }
                                        Key.DirectionDown -> { runCatching { gridFocus[pager.currentPage].requestFocus() }; true }
                                        else -> false
                                    }
                                },
                        ) { openMenu = if (openMenu == HeaderMenu.FILTER) null else HeaderMenu.FILTER }

                        DropdownTrigger(
                            icon = R.drawable.ic_sort,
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
                    AppGrid(
                        vm = vm,
                        games = page == 0,
                        active = page == pager.currentPage,
                        focus = gridFocus[page],
                        onTopEdge = { runCatching { headerFocus.requestFocus() } },
                        onEmptyActive = { runCatching { filterFocus.requestFocus() } },
                    )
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
                                    if (f == AppFilter.HIDDEN) R.drawable.ic_visibility_off else R.drawable.ic_filter_list,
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
                                    R.drawable.ic_sort,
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
private fun DropdownTrigger(
    @DrawableRes icon: Int,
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
            R.drawable.ic_g_expand_more,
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
        R.drawable.ic_sports_esports to "Games",
        R.drawable.ic_apps to "Software",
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

@Composable
private fun AppGrid(
    vm: MainViewModel,
    games: Boolean,
    active: Boolean,
    focus: FocusRequester,
    onTopEdge: () -> Unit,
    onEmptyActive: () -> Unit,
) {
    val apps = vm.tabApps(games)
    var touchedKey by remember { mutableStateOf<String?>(null) }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(active, inputMode, vm.settings.filter, vm.settings.sort, vm.panel) {
        if (!active || inputMode != InputMode.Touch || vm.panel != null) touchedKey = null
    }
    // Top-left app, whenever this tab becomes the visible one or its first app changes.
    val first = autoFocus(active && apps.isNotEmpty(), apps.firstOrNull()?.key)
    LaunchedEffect(active, apps.isEmpty()) {
        if (active && apps.isEmpty()) onEmptyActive()
    }

    if (apps.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Ico(if (games) R.drawable.ic_sports_esports else R.drawable.ic_apps, Modifier.alpha(0.3f), size = 64.dp)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        contentPadding = PaddingValues(start = SIDE_PADDING, end = SIDE_PADDING, top = 6.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        // The neighbouring tab stays composed while swiping; keep the gamepad out of it.
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) { detectTapGestures { touchedKey = null } }
            .focusRequester(focus)
            .focusRestorer(first)
            .then(if (active) Modifier else Modifier.noFocus()),
    ) {
        itemsIndexed(apps, key = { _, a -> a.key }) { i, app ->
            val hidden = app.pkg in vm.appPrefs.hideAll
            val col = i % COLUMNS
            GridApp(
                label = app.label,
                dim = hidden,
                selected = touchedKey == app.key,
                onSelect = { touchedKey = app.key },
                onClick = { touchedKey = null; vm.launch(app) },
                onOptions = { vm.panel = Panel.AppOptions(app) },
                modifier = Modifier
                    .animateItem()
                    .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                    // At the grid's edges the pager would otherwise pull focus into the other tab.
                    // Up from the top row goes to the header dropdowns; left/right stop at the edges.
                    .onKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when {
                            it.key == Key.DirectionUp && i < COLUMNS -> { onTopEdge(); true }
                            it.key == Key.DirectionLeft && col == 0 -> true
                            it.key == Key.DirectionRight && (col == COLUMNS - 1 || i == apps.lastIndex) -> true
                            else -> false
                        }
                    },
            ) { AppIcon(app.icon, Modifier.fillMaxSize()) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridApp(
    label: String,
    dim: Boolean,
    selected: Boolean,
    onSelect: () -> Unit,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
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
    Column(
        modifier
            .onKeyEvent { if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onOptions(); true } else false }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { if (!active) onSelect() else onClick() },
                onLongClick = onOptions,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Only the focused app shows its name, above the icon and clear of its focus ring.
        // The space is reserved so the grid doesn't shift.
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.BottomCenter) {
            if (active) {
                Text(
                    label,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (dim) 0.4f else 1f }
                .focusRing(active, shape, gap = 4.dp, width = 3.5.dp)
                .clip(shape),
        ) { icon() }
    }
}

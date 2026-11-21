package dev.ryly.deck.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.R
import dev.ryly.deck.data.AppFilter
import dev.ryly.deck.data.AppSort

val SORT_LABELS = mapOf(
    AppSort.RECENT to "Recently used",
    AppSort.MOST_USED to "Most used",
    AppSort.LEAST_USED to "Least used",
    AppSort.NAME to "Name",
    AppSort.NEWEST to "Newest",
)
val FILTER_LABELS = mapOf(
    AppFilter.ALL to "All",
    AppFilter.INSTALLED to "Installed",
    AppFilter.SYSTEM to "System",
    AppFilter.HIDDEN to "Hidden",
)

private const val COLUMNS = 6

@Composable
fun AllAppsScreen(vm: MainViewModel) {
    val pager = rememberPagerState(initialPage = vm.allAppsTab) { 2 }
    BackHandler { vm.allApps = false }
    LaunchedEffect(vm.allAppsTab) { if (pager.currentPage != vm.allAppsTab) pager.animateScrollToPage(vm.allAppsTab) }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { vm.allAppsTab = it } }
    // The d-pad moves between the rail and the visible grid only; tabs change with L/R or a tap.
    val railFocus = remember { FocusRequester() }
    val gridFocus = remember { List(2) { FocusRequester() } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Tabs: L  Games  Software  R
        Row(
            Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ShoulderHint("L")
            Spacer(Modifier.width(36.dp))
            Tab("Games", pager.currentPage == 0) { vm.allAppsTab = 0 }
            Spacer(Modifier.width(48.dp))
            Tab("Software", pager.currentPage == 1) { vm.allAppsTab = 1 }
            Spacer(Modifier.width(36.dp))
            ShoulderHint("R")
        }
        Row(Modifier.weight(1f)) {
            Column(
                Modifier
                    .width(104.dp)
                    .padding(top = 40.dp)
                    .focusProperties { right = gridFocus[pager.currentPage] },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RailButton(
                    R.drawable.ic_filter_list, active = vm.settings.filter != AppFilter.ALL, Modifier.focusRequester(railFocus),
                ) { vm.panel = Panel.Filter }
                RailButton(R.drawable.ic_sort, active = false) { vm.panel = Panel.Sort }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    buildString {
                        append(SORT_LABELS[vm.settings.sort])
                        if (vm.settings.filter != AppFilter.ALL) append("  ·  ").append(FILTER_LABELS[vm.settings.filter])
                    },
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End,
                    modifier = Modifier.fillMaxWidth().padding(end = 64.dp, bottom = 8.dp),
                )
                HorizontalPager(pager, Modifier.weight(1f)) { page ->
                    AppGrid(
                        vm, games = page == 0, active = page == pager.currentPage, gridFocus[page],
                        onLeftEdge = { runCatching { railFocus.requestFocus() } },
                    )
                }
            }
        }
    }
}

@Composable
private fun ShoulderHint(text: String) {
    Box(
        Modifier
            .size(width = 34.dp, height = 24.dp)
            .border(1.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.outline) }
}

@Composable
private fun Tab(text: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val w by animateDpAsState(if (selected) 56.dp else 0.dp, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tab")
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier
            .ring(if (focused) 1f else 0f, focusBrush(), shape, gap = 2.dp)
            .clip(shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) c.primary else c.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box(Modifier.size(w, 4.dp).clip(CircleShape).background(c.primary))
    }
}

@Composable
private fun RailButton(@DrawableRes icon: Int, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .size(52.dp)
            .ring(if (focused) 1f else 0f, focusBrush(), CircleShape, gap = 3.dp)
            .clip(CircleShape)
            .background(if (active) c.primaryContainer else c.surfaceContainer)
            .clickable(interaction, ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (active) c.onPrimaryContainer else c.onSurfaceVariant) }
}

@Composable
private fun AppGrid(vm: MainViewModel, games: Boolean, active: Boolean, focus: FocusRequester, onLeftEdge: () -> Unit) {
    val apps = vm.tabApps(games)
    // Top-left app, whenever this tab becomes the visible one or its first app changes.
    val first = autoFocus(active, apps.firstOrNull()?.key)

    if (apps.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Ico(if (games) R.drawable.ic_sports_esports else R.drawable.ic_apps, Modifier.alpha(0.3f), size = 64.dp)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(COLUMNS),
        contentPadding = PaddingValues(start = 16.dp, end = 64.dp, top = 6.dp, bottom = 32.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        // The neighbouring tab stays composed while swiping; keep the gamepad out of it.
        modifier = Modifier
            .fillMaxSize()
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
                onClick = { vm.launch(app) },
                onOptions = { vm.panel = Panel.AppOptions(app) },
                modifier = Modifier
                    .animateItem()
                    .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                    // At the grid's side edges the pager would otherwise pull focus into the other
                    // tab. Left goes to the rail; right stops.
                    .onKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when {
                            it.key == Key.DirectionLeft && col == 0 -> { onLeftEdge(); true }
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
    onClick: () -> Unit,
    onOptions: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when { pressed -> 0.92f; focused -> 1.05f; else -> 1f }, MaterialTheme.motionScheme.fastSpatialSpec(), label = "s",
    )
    val ringAlpha by animateFloatAsState(if (focused) 1f else 0f, label = "ring")
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .onKeyEvent { if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onOptions(); true } else false }
            .combinedClickable(interactionSource = interaction, indication = null, onClick = onClick, onLongClick = onOptions),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Only the focused app shows its name, above the icon and clear of its focus ring.
        // The space is reserved so the grid doesn't shift.
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.BottomCenter) {
            if (focused) {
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
                .ring(ringAlpha, focusBrush(), shape, gap = 4.dp, width = 3.5.dp)
                .clip(shape),
        ) { icon() }
    }
}

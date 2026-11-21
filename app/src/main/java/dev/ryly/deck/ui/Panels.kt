package dev.ryly.deck.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import dev.ryly.deck.R
import dev.ryly.deck.data.AppFilter
import dev.ryly.deck.data.AppSort
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.sys.Root
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Keeps the last non-null value so a panel's content survives its exit animation. */
private class Last<T> { var value: T? = null }

@Composable
fun BoxScope.Panels(vm: MainViewModel) {
    val last = remember { Last<Panel>() }
    vm.panel?.let { last.value = it }
    Overlay(vm.panel != null, onDismiss = { vm.panel = null }) {
        when (val p = last.value) {
            Panel.Brightness -> {
                val v by vm.device.brightness.collectAsState()
                SliderPanel(v, vm.device::setBrightness, R.drawable.ic_brightness_high)
            }
            Panel.Volume -> {
                val v by vm.device.volume.collectAsState()
                SliderPanel(v, vm.device::setVolume, if (v <= 0f) R.drawable.ic_volume_off else R.drawable.ic_volume_up)
            }
            Panel.Power -> PowerPanel(vm)
            is Panel.AppOptions -> AppOptionsPanel(vm, p)
            is Panel.HideApp -> HideAppPanel(vm, p)
            is Panel.AddWidget -> AddWidgetPanel(vm, p)
            Panel.Sort -> Column(Modifier.width(360.dp)) {
                AppSort.entries.forEachIndexed { i, s ->
                    MenuItem(
                        R.drawable.ic_sort, SORT_LABELS.getValue(s),
                        modifier = if (s == vm.settings.sort) Modifier.focusRequester(autoFocus()) else Modifier,
                        selected = s == vm.settings.sort,
                    ) { vm.updateSettings(vm.settings.copy(sort = s)); vm.panel = null }
                }
            }
            Panel.Filter -> Column(Modifier.width(360.dp)) {
                AppFilter.entries.forEach { f ->
                    MenuItem(
                        if (f == AppFilter.HIDDEN) R.drawable.ic_visibility_off else R.drawable.ic_filter_list,
                        FILTER_LABELS.getValue(f),
                        modifier = if (f == vm.settings.filter) Modifier.focusRequester(autoFocus()) else Modifier,
                        selected = f == vm.settings.filter,
                    ) { vm.updateSettings(vm.settings.copy(filter = f)); vm.panel = null }
                }
            }
            is Panel.PickIcon -> vm.layout.widgets.find { it.id == p.widget }?.let { IconPickerPanel(vm, it) }
            is Panel.PickApp -> vm.layout.widgets.find { it.id == p.widget }?.let { AppPickerPanel(vm, it) }
            is Panel.PageSettings -> PageSettingsPanel(vm, p.page)
            is Panel.DeletePage -> DeletePagePanel(vm, p.page)
            null -> {}
        }
    }
}

@Composable
private fun SliderPanel(value: Float, onChange: (Float) -> Unit, @DrawableRes icon: Int) {
    BigSlider(
        value, onChange, icon, AccentColors(
            MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface,
            MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onPrimary,
        ),
        Modifier.size(width = 560.dp, height = 88.dp).focusRequester(autoFocus()),
        vertical = false,
        corner = 44.dp,
    )
}

/** Big shaped action used by the power and add-widget panels. */
@Composable
fun ShapeAction(
    @DrawableRes icon: Int,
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
                .ring(if (focused) 1f else 0f, focusBrush(), shape)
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
        ShapeAction(R.drawable.ic_bedtime, "Sleep", MaterialShapes.Cookie9Sided.toShape(), c.secondaryContainer, c.onSecondaryContainer,
            Modifier.focusRequester(autoFocus())) { act { Root.sleep() } }
        ShapeAction(R.drawable.ic_restart_alt, "Restart", MaterialShapes.Clover4Leaf.toShape(), c.tertiaryContainer, c.onTertiaryContainer) {
            act { Root.reboot() }
        }
        ShapeAction(R.drawable.ic_power_settings_new, "Power off", MaterialShapes.SoftBurst.toShape(), c.errorContainer, c.onErrorContainer) {
            act { Root.shutdown() }
        }
    }
}

@Composable
private fun AppHeader(app: dev.ryly.deck.data.AppEntry) {
    Row(Modifier.padding(start = 8.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape())) { AppIcon(app.icon, Modifier.size(64.dp)) }
        Spacer(Modifier.width(16.dp))
        Text(app.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun AppOptionsPanel(vm: MainViewModel, p: Panel.AppOptions) {
    val app = p.app
    val hidden = app.pkg in vm.appPrefs.hideRecent || app.pkg in vm.appPrefs.hideAll
    val game = vm.isGame(app)
    fun close(block: () -> Unit) { vm.panel = null; block() }
    Column(Modifier.width(400.dp)) {
        AppHeader(app)
        MenuItem(R.drawable.ic_open_in_new, "Open", Modifier.focusRequester(autoFocus())) { vm.launch(app) }
        MenuItem(R.drawable.ic_info, "App info") { close { vm.apps.openInfo(app) } }
        if (hidden) {
            MenuItem(R.drawable.ic_visibility, "Unhide") { close { vm.unhide(app) } }
        } else {
            MenuItem(R.drawable.ic_visibility_off, "Hide") { vm.panel = Panel.HideApp(app) }
        }
        MenuItem(
            if (game) R.drawable.ic_apps else R.drawable.ic_sports_esports,
            if (game) "Move to Software" else "Move to Games",
        ) { close { vm.moveTab(app) } }
        MenuItem(R.drawable.ic_delete, "Uninstall", danger = true) { close { vm.apps.uninstall(app) } }
    }
}

@Composable
private fun HideAppPanel(vm: MainViewModel, p: Panel.HideApp) {
    val app = p.app
    fun close(block: () -> Unit) { vm.panel = null; block() }
    Column(Modifier.width(400.dp)) {
        AppHeader(app)
        MenuItem(R.drawable.ic_schedule, "Hide from recents", Modifier.focusRequester(autoFocus())) { close { vm.hideRecent(app) } }
        MenuItem(R.drawable.ic_visibility_off, "Hide everywhere") { close { vm.hideEverywhere(app) } }
        MenuItem(R.drawable.ic_close, "Cancel") { vm.panel = Panel.AppOptions(app) }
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
        ChoiceRow("Theme", listOf(false to "Inherit from Home", true to "Override"), own != null) { override ->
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

@Composable
private fun DeletePagePanel(vm: MainViewModel, page: Int) {
    val n = vm.layout.onPage(page).size
    Column(Modifier.width(420.dp)) {
        Text(
            if (n == 1) "Delete page and its widget?" else "Delete page and its $n widgets?",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = 8.dp, bottom = 16.dp),
        )
        MenuItem(R.drawable.ic_close, "Cancel", Modifier.focusRequester(autoFocus())) { vm.panel = null }
        MenuItem(R.drawable.ic_delete, "Delete", danger = true) {
            vm.panel = null
            vm.removePage(page)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddWidgetPanel(vm: MainViewModel, p: Panel.AddWidget) {
    var query by remember { mutableStateOf("") }
    val sources = remember { WidgetType.entries.map { it.source }.distinct() }
    var source by remember { mutableStateOf<String?>(null) } // null = all
    val c = MaterialTheme.colorScheme
    val shapes = listOf(
        MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst,
        MaterialShapes.Cookie6Sided, MaterialShapes.Pill, MaterialShapes.Sunny,
    )
    val q = query.trim()
    fun shown(t: WidgetType, name: String) =
        (source == null || t.source == source) && (q.isEmpty() || name.contains(q, ignoreCase = true) || t.title.contains(q, ignoreCase = true))
    val types = WidgetType.entries.filter { shown(it, it.title) }
    // Widgets set aside to make room for others, with their settings; they come first.
    val parked = vm.layout.parked.filter { shown(it.type, parkedName(vm, it)) }
    /** Close the panel; if the page was full, overflow mode has taken over. */
    fun added(w: dev.ryly.deck.data.Widget?) {
        vm.panel = null
        if (w != null) vm.editingWidget = w.id
    }
    Row(Modifier.height(420.dp)) {
        // Sidebar: search, then filters.
        Column(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it.take(32) },
                placeholder = { Text("Search") },
                leadingIcon = { Ico(R.drawable.ic_search) },
                trailingIcon = if (query.isNotEmpty()) {
                    { IconButton({ query = "" }) { Ico(R.drawable.ic_close) } }
                } else null,
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            )
            NavItem(R.drawable.ic_widgets, "All", source == null, Modifier) { source = null }
            sources.forEach { src ->
                NavItem(R.drawable.ic_sports_esports, src, source == src, Modifier) { source = src }
            }
        }
        Spacer(Modifier.width(24.dp))
        Box(Modifier.width(600.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            if (types.isEmpty() && parked.isEmpty()) {
                Ico(R.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 56.dp)
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (parked.isNotEmpty()) {
                        Text(
                            "Set aside", style = MaterialTheme.typography.labelLarge, color = c.primary,
                            modifier = Modifier.padding(start = 12.dp, bottom = 12.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            maxItemsInEachRow = 5,
                        ) {
                            parked.forEachIndexed { i, w ->
                                Box {
                                    ShapeAction(
                                        parkedIcon(w), parkedName(vm, w), shapes[w.type.ordinal % shapes.size].toShape(),
                                        c.tertiaryContainer, c.onTertiaryContainer,
                                        if (i == 0) Modifier.focusRequester(autoFocus()) else Modifier,
                                        size = 84.dp,
                                    ) { added(vm.addParked(w, p.cell)) }
                                    // Discard it for good.
                                    IconButton(
                                        { vm.removeParked(w.id) },
                                        Modifier.align(Alignment.TopEnd).size(36.dp).noFocus(),
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = c.surfaceContainerHighest, contentColor = c.onSurface),
                                    ) { Ico(R.drawable.ic_close, size = 18.dp) }
                                }
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        maxItemsInEachRow = 5,
                    ) {
                        types.forEachIndexed { i, t ->
                            ShapeAction(
                                t.icon, t.title, shapes[t.ordinal % shapes.size].toShape(), c.secondaryContainer, c.onSecondaryContainer,
                                if (i == 0 && parked.isEmpty()) Modifier.focusRequester(autoFocus()) else Modifier,
                                size = 84.dp,
                            ) { added(vm.addWidget(t, p.cell)) }
                        }
                    }
                }
            }
        }
    }
}

private fun parkedName(vm: MainViewModel, w: dev.ryly.deck.data.Widget): String =
    w.label.ifBlank { if (w.type == WidgetType.APP) widgetApp(vm, w)?.label ?: w.type.title else w.type.title }

@DrawableRes
private fun parkedIcon(w: dev.ryly.deck.data.Widget): Int = w.glyph ?: defaultGlyph(w)

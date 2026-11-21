package dev.ryly.deck.ui

import android.content.ComponentName
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.R
import dev.ryly.deck.data.AppEntry
import dev.ryly.deck.data.GLYPHS
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType

/** Readable name for a glyph key: "power_settings_new" -> "Power settings new". */
fun glyphName(key: String) = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Extra search words for glyphs whose names don't say what people look for. */
private val GLYPH_KEYWORDS = mapOf(
    "mode_off_on" to "power button shutdown",
    "power_settings_new" to "power button shutdown",
    "power" to "plug charge",
    "restart_alt" to "reboot",
    "bedtime" to "sleep moon night",
    "nightlight" to "sleep moon night",
    "bolt" to "lightning flash power",
    "battery_charging_full" to "power charge",
    "stadia_controller" to "gamepad controller game",
    "sports_esports" to "gamepad controller game",
    "videogame_asset" to "gamepad controller game",
    "do_not_disturb_on" to "dnd silent",
    "do_not_disturb_off" to "dnd",
    "volume_off" to "mute silent",
    "volume_mute" to "quiet",
    "ac_unit" to "snow cold",
    "local_fire_department" to "fire flame hot",
    "trophy" to "award cup win",
    "auto_awesome" to "sparkle magic",
    "mood" to "smile face emoji",
    "public" to "globe world internet",
    "language" to "globe world internet",
    "push_pin" to "pin",
    "screenshot_monitor" to "screenshot capture",
    "stream" to "live broadcast",
    "record_voice_over" to "speak talk voice",
    "lan" to "ethernet network",
    "router" to "network internet",
    "cast" to "chromecast screen",
    "keyboard_command_key" to "shortcut macro",
    "desktop_windows" to "pc computer",
    "desktop_mac" to "pc computer",
    "laptop_chromebook" to "pc computer laptop",
    "terminal" to "shell console command",
)

/** True if every word of [query] appears in [haystack]. */
private fun matches(query: String, haystack: String): Boolean {
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val h = haystack.lowercase()
    return words.all { it in h }
}

/** The icon a widget shows when no custom glyph is set. */
@DrawableRes
fun defaultGlyph(w: Widget): Int = when (w.type) {
    WidgetType.POWER -> when (w.opt("action")) {
        "restart" -> R.drawable.ic_restart_alt
        "sleep" -> R.drawable.ic_bedtime
        else -> R.drawable.ic_power_settings_new
    }
    else -> w.type.icon
}

/** The app an App widget launches, if it's still installed. */
fun widgetApp(vm: MainViewModel, w: Widget): AppEntry? {
    val cn = w.opt("app")?.let { ComponentName.unflattenFromString(it) } ?: return null
    return vm.appList.find { it.component == cn }
}

@Composable
fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = { onChange(it.take(32)) },
        placeholder = { Text("Search") },
        leadingIcon = { Ico(R.drawable.ic_search) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton({ onChange("") }) { Ico(R.drawable.ic_close) } }
        } else null,
        singleLine = true,
        shape = CircleShape,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
        modifier = modifier,
    )
}

/** Search on top, results below; a fixed size so the panel doesn't jump while filtering. */
@Composable
private fun PickerFrame(
    query: String,
    onQuery: (String) -> Unit,
    empty: Boolean,
    trailing: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(Modifier.width(860.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchField(query, onQuery, Modifier.weight(1f))
            trailing()
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(400.dp)) {
            if (empty) Ico(R.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 56.dp)
            else content()
        }
    }
}

/** A grid cell: highlighted when selected, ringed when focused by the gamepad. */
@Composable
private fun PickTile(selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val ring by animateFloatAsState(if (focused) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "ring")
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
            .innerRing(ring, focusBrush(), shape)
            .clickable(interaction, ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun IconPickerPanel(vm: MainViewModel, w: Widget) {
    var query by remember { mutableStateOf("") }
    val default = defaultGlyph(w)
    val selected = w.opt("glyph")?.takeIf { it in GLYPHS }
    val results = GLYPHS.entries.filter { (k, _) -> query.isBlank() || matches(query, "${glyphName(k)} ${GLYPH_KEYWORDS[k].orEmpty()}") }
    val c = MaterialTheme.colorScheme
    fun pick(key: String?) {
        vm.updateWidget(w.withOpt("glyph", key))
        vm.panel = null
    }
    PickerFrame(
        query, { query = it }, empty = results.isEmpty(),
        trailing = {
            Spacer(Modifier.width(16.dp))
            // The widget's own icon. Filled while it's in use, so it's obvious nothing custom is set.
            ToggleButton(checked = selected == null, onCheckedChange = { pick(null) }, modifier = Modifier.height(56.dp)) {
                if (w.type == WidgetType.APP) {
                    val app = widgetApp(vm, w)
                    if (app != null) Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                    else Ico(R.drawable.ic_apps)
                } else {
                    Ico(default)
                }
                Spacer(Modifier.width(10.dp))
                Text("Default")
            }
        },
    ) {
        val start = results.indexOfFirst { it.key == selected }.coerceAtLeast(0)
        val grid = rememberLazyGridState(initialFirstVisibleItemIndex = if (query.isBlank()) start else 0)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(76.dp),
            state = grid,
            contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(results, key = { _, e -> e.key }) { i, (key, icon) ->
                val sel = key == selected
                PickTile(
                    sel,
                    Modifier.aspectRatio(1f).then(if (i == start) Modifier.focusRequester(autoFocus(key = query)) else Modifier),
                    onClick = { pick(key) },
                ) { Ico(icon, tint = if (sel) c.onSecondaryContainer else c.onSurface, size = 32.dp) }
            }
        }
    }
}

@Composable
fun AppPickerPanel(vm: MainViewModel, w: Widget) {
    var query by remember { mutableStateOf("") }
    val selected = w.opt("app")
    val apps = remember(vm.appList) { vm.appList.sortedBy { it.label.lowercase() } }
    val results = apps.filter { query.isBlank() || matches(query, "${it.label} ${it.pkg}") }
    val c = MaterialTheme.colorScheme
    PickerFrame(query, { query = it }, empty = results.isEmpty()) {
        val start = results.indexOfFirst { it.component.flattenToString() == selected }.coerceAtLeast(0)
        val grid = rememberLazyGridState(initialFirstVisibleItemIndex = if (query.isBlank()) start else 0)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(112.dp),
            state = grid,
            contentPadding = PaddingValues(4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(results, key = { _, a -> a.key }) { i, app ->
                val sel = app.component.flattenToString() == selected
                PickTile(
                    sel,
                    if (i == start) Modifier.focusRequester(autoFocus(key = query)) else Modifier,
                    onClick = {
                        vm.updateWidget(w.withOpt("app", app.component.flattenToString()))
                        vm.panel = null
                    },
                ) {
                    Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(64.dp).clip(RoundedCornerShape(18.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            app.label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center, color = if (sel) c.onSecondaryContainer else c.onSurface,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Sidebar row that opens a picker: a preview of the current choice, its name, and a chevron.
 * [isDefault] shows the name as a "Default" pill so it's clear nothing custom is set;
 * otherwise [onReset] (if given) adds a button back to the default.
 */
@Composable
fun PickerButton(
    title: String,
    isDefault: Boolean,
    onClick: () -> Unit,
    onReset: (() -> Unit)? = null,
    preview: @Composable () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(c.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(c.surfaceContainer),
            contentAlignment = Alignment.Center,
        ) { preview() }
        Spacer(Modifier.width(14.dp))
        Box(Modifier.weight(1f)) {
            if (isDefault) {
                Text(
                    title, style = MaterialTheme.typography.labelLarge, color = c.onSecondaryContainer,
                    modifier = Modifier.clip(CircleShape).background(c.secondaryContainer).padding(horizontal = 12.dp, vertical = 5.dp),
                )
            } else {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!isDefault && onReset != null) {
            IconButton(onReset) { Ico(R.drawable.ic_close, tint = c.onSurfaceVariant) }
        } else {
            Ico(R.drawable.ic_chevron_right, Modifier.padding(horizontal = 12.dp), tint = c.onSurfaceVariant)
        }
    }
}

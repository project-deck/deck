package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import dev.ryly.deck.web.withPlugin

import android.content.ComponentName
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
import androidx.compose.foundation.lazy.LazyColumn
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
import dev.ryly.deck.data.AppEntry
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.src
import dev.ryly.deck.protocol.AiAccount
import dev.ryly.deck.protocol.AiLimitRef
import dev.ryly.deck.protocol.AiWindow
import dev.ryly.deck.protocol.aiProviderName
import dev.ryly.deck.protocol.encodeAiLimits
import dev.ryly.deck.protocol.parseAiLimits
import kotlin.math.roundToInt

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
internal fun matches(query: String, haystack: String): Boolean {
    val words = query.trim().lowercase().split(' ').filter { it.isNotEmpty() }
    val h = haystack.lowercase()
    return words.all { it in h }
}

/** The app an App widget launches, if it's still installed. */
fun widgetApp(vm: MainViewModel, w: Widget): AppEntry? {
    val cn = w.opt("app")?.let { ComponentName.unflattenFromString(it) } ?: return null
    return vm.appList.find { it.component == cn && !it.isShortcut }
}

@Composable
fun SearchField(query: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    KeyboardField("Search") {
        OutlinedTextField(
            value = query,
            onValueChange = { onChange(it.take(32)) },
            placeholder = { Text("Search") },
            leadingIcon = { Ico(Res.drawable.ic_search) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton({ onChange("") }) { Ico(Res.drawable.ic_close) } }
            } else null,
            singleLine = true,
            shape = CircleShape,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, showKeyboardOnFocus = false),
            modifier = modifier,
        )
    }
}

/** Search on top, results below; a fixed size so the panel doesn't jump while filtering. */
@Composable
internal fun PickerFrame(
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
            if (empty) Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center).alpha(0.3f), size = 56.dp)
            else content()
        }
    }
}

/** A grid cell: highlighted when selected, ringed when focused by the gamepad. */
@Composable
private fun PickTile(selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
fun IconPickerPanel(vm: MainViewModel, w: Widget, badge: Boolean = false) {
    var query by remember { mutableStateOf("") }
    val optKey = if (badge) "badgeGlyph" else "glyph"
    val default = if (badge) defaultBadgeGlyph(w).glyph else defaultGlyph(w.withPlugin(vm.plugins.all))
    val selected = w.opt(optKey)?.takeIf { it in GLYPHS }
    val results = GLYPHS.entries.filter { (k, _) -> query.isBlank() || matches(query, "${glyphName(k)} ${GLYPH_KEYWORDS[k].orEmpty()}") }
    val c = MaterialTheme.colorScheme
    fun pick(key: String?) {
        vm.updateWidget(w.withOpt(optKey, key))
        vm.panel = null
    }
    PickerFrame(
        query, { query = it }, empty = results.isEmpty(),
        trailing = {
            Spacer(Modifier.width(16.dp))
            // The widget's own icon. Filled while it's in use, so it's obvious nothing custom is set.
            ToggleButton(checked = selected == null, onCheckedChange = { pick(null) }, modifier = Modifier.height(56.dp)) {
                if (!badge && w.type == WidgetType.APP) {
                    val app = widgetApp(vm, w)
                    if (app != null) Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                    else Ico(Res.drawable.ic_apps)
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
    val apps = remember(vm.appList) { vm.appList.filter { !it.isShortcut }.sortedBy { it.label.lowercase() } }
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
            IconButton(onReset) { Ico(Res.drawable.ic_close, tint = c.onSurfaceVariant) }
        } else {
            Ico(Res.drawable.ic_chevron_right, Modifier.padding(horizontal = 12.dp), tint = c.onSurfaceVariant)
        }
    }
}

private data class AiLimitOption(
    val account: AiAccount,
    val window: AiWindow,
    val multi: Boolean,
)

/** Panel.PickAiLimit: AI usage limits from the widget's desktop, sectioned by provider, with search. */
@Composable
fun AiLimitPickerPanel(vm: MainViewModel, w: Widget) {
    val conn = vm.link.pc(w.src)
    val ai = conn?.ai
    var query by remember { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    val providers = ai?.accounts?.groupingBy { it.provider }?.eachCount().orEmpty()
    val all = ai?.accounts.orEmpty().flatMap { a ->
        val multi = (providers[a.provider] ?: 0) > 1
        a.windows.map { win -> AiLimitOption(a, win, multi) }
    }
    val results = all.filter { o ->
        query.isBlank() || matches(query, "${o.window.title} ${aiProviderName(o.account.provider)} ${o.account.email.orEmpty()} ${o.window.id}")
    }
    val grouped = results.groupBy { it.account.provider }
    val problem = when {
        conn == null -> "Desktop isn't paired"
        ai == null || (!ai.configured && all.isEmpty()) -> ai?.error ?: "AI usage isn't set up on this desktop"
        all.isEmpty() -> ai.error ?: "No limits reported"
        else -> null
    }
    val left = w.opt("show") != "used"
    fun isSelected(o: AiLimitOption) =
        w.opt("ai") == o.account.provider && w.opt("win") == o.window.id && (w.opt("acct") == null || w.opt("acct") == o.account.email)
    fun pick(o: AiLimitOption) {
        vm.updateWidget(
            w.withOpt("ai", o.account.provider)
                .withOpt("win", o.window.id)
                .withOpt("acct", if (o.multi) o.account.email else null)
                .withOpt("title", o.window.title),
        )
        vm.panel = null
    }
    PickerFrame(query, { query = it }, empty = results.isEmpty() && problem == null) {
        Box(Modifier.fillMaxSize()) {
            if (results.isEmpty() && problem != null) {
                Text(problem, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
            } else {
                val flat = grouped.values.flatten()
                val startKey = flat.firstOrNull { isSelected(it) } ?: flat.firstOrNull()
                LazyColumn(contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    grouped.forEach { (provider, items) ->
                        item(key = "provider:$provider") {
                            Text(
                                aiProviderName(provider),
                                style = MaterialTheme.typography.labelLarge,
                                color = c.primary,
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                            )
                        }
                        items.forEach { o ->
                            val sel = isSelected(o)
                            val key = "${o.account.provider}|${o.account.email}|${o.window.id}"
                            item(key = key) {
                                AiLimitRow(
                                    o, left, sel,
                                    if (o == startKey) Modifier.focusRequester(autoFocus(key = query)) else Modifier,
                                ) { pick(o) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiLimitRow(o: AiLimitOption, left: Boolean, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val pct = (if (left) 100f - o.window.used else o.window.used).roundToInt().coerceIn(0, 100)
    Row(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(aiProviderIcon(o.account.provider), tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(
                o.window.title,
                style = MaterialTheme.typography.titleMedium,
                color = if (selected) c.onSecondaryContainer else c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (o.multi && !o.account.email.isNullOrBlank()) {
                Text(
                    o.account.email!!,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) c.onSecondaryContainer.copy(alpha = 0.75f) else c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            "$pct% ${if (left) "left" else "used"}",
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

/** Panel.PickAiLimits: multi-select AI usage limits for an AI overview card (empty = Auto). */
@Composable
fun AiMultiLimitPickerPanel(vm: MainViewModel, w: Widget) {
    val conn = vm.link.pc(w.src)
    val ai = conn?.ai
    var query by remember { mutableStateOf("") }
    val c = MaterialTheme.colorScheme
    val providers = ai?.accounts?.groupingBy { it.provider }?.eachCount().orEmpty()
    val all = ai?.accounts.orEmpty().flatMap { a ->
        val multi = (providers[a.provider] ?: 0) > 1
        a.windows.map { win -> AiLimitOption(a, win, multi) }
    }
    val results = all.filter { o ->
        query.isBlank() || matches(query, "${o.window.title} ${aiProviderName(o.account.provider)} ${o.account.email.orEmpty()} ${o.window.id}")
    }
    val grouped = results.groupBy { it.account.provider }
    val selected = parseAiLimits(w.opt("items"))
    val left = w.opt("show") != "used"
    val problem = when {
        conn == null -> "Desktop isn't paired"
        ai == null || (!ai.configured && all.isEmpty()) -> ai?.error ?: "AI usage isn't set up on this desktop"
        all.isEmpty() -> ai.error ?: "No limits reported"
        else -> null
    }
    fun isSelected(o: AiLimitOption) = selected.any { it.matches(o.account.provider, o.window.id, o.account.email) }
    fun toggle(o: AiLimitOption) {
        val next = if (isSelected(o)) {
            selected.filterNot { it.matches(o.account.provider, o.window.id, o.account.email) }
        } else {
            selected + AiLimitRef(o.account.provider, o.window.id, if (o.multi) o.account.email else null, o.window.title)
        }
        vm.updateWidget(w.withOpt("items", encodeAiLimits(next)))
    }
    PickerFrame(
        query, { query = it }, empty = results.isEmpty() && problem == null,
        trailing = {
            Spacer(Modifier.width(12.dp))
            ToggleButton(checked = selected.isEmpty(), onCheckedChange = { vm.updateWidget(w.withOpt("items", null)) }, modifier = Modifier.height(56.dp)) {
                Text("Auto")
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            if (results.isEmpty() && problem != null) {
                Text(problem, color = c.onSurfaceVariant, modifier = Modifier.align(Alignment.Center))
            } else {
                val flat = grouped.values.flatten()
                val startKey = flat.firstOrNull { isSelected(it) } ?: flat.firstOrNull()
                LazyColumn(contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    grouped.forEach { (provider, items) ->
                        item(key = "provider:$provider") {
                            Text(
                                aiProviderName(provider),
                                style = MaterialTheme.typography.labelLarge,
                                color = c.primary,
                                modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                            )
                        }
                        items.forEach { o ->
                            val sel = isSelected(o)
                            val key = "${o.account.provider}|${o.account.email}|${o.window.id}"
                            item(key = key) {
                                AiLimitRow(
                                    o, left, sel,
                                    if (o == startKey) Modifier.focusRequester(autoFocus(key = query)) else Modifier,
                                ) { toggle(o) }
                            }
                        }
                    }
                }
            }
        }
    }
}

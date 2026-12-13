package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.IconTapMode
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.ROLE_COLORS
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.protocol.AiState
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.res.*
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.HaView
import dev.ryly.deck.web.haDomain
import dev.ryly.deck.web.haIcon
import org.jetbrains.compose.resources.DrawableResource

// Shared, organized Source Picker for adding items to a Visual.Stack (used by both Deck and Desktop),
// plus the shared StackItem editor for Slider / Button / Meter items.

data class PickerDesktop(
    val id: String,
    val name: String,
    val commands: List<CommandDto> = emptyList(),
    val obs: ObsState = ObsState(),
    val ai: AiState = AiState(),
)

data class PickerHaInstance(
    val id: String,
    val name: String,
    val entities: List<HaEntity> = emptyList(),
)

data class SourcePickerData(
    val desktops: List<PickerDesktop> = emptyList(),
    val haInstances: List<PickerHaInstance> = emptyList(),
    val defaultPresetTarget: Source? = null,
    val allowGroup: Boolean = true,
    val initialSource: Source? = null,
)

private enum class PickerTab(val title: String) {
    DECK("This deck"),
    DESKTOP("Desktop"),
    OBS("OBS"),
    HA("Home Assistant"),
    AI("AI"),
}

private enum class HaDomainFilter(val title: String) {
    ALL("All"),
    LIGHTS("Lights"),
    SWITCHES("Switches"),
    SCENES("Scenes"),
    SENSORS("Sensors"),
}

private data class PickerEntry(
    val id: String,
    val section: String,
    val title: String,
    val subtitle: String = "",
    val icon: Glyph,
    val primaryTag: String,
    val onPickPrimary: () -> StackItem,
    val secondaryTag: String? = null,
    val onPickSecondary: (() -> StackItem)? = null,
    val searchText: String = "$title $subtitle $section",
)

private var pickerUid = 0L
private fun nextItemId(prefix: String): String {
    pickerUid = maxOf(pickerUid + 1L, nowMs())
    return "$prefix:$pickerUid"
}

/**
 * Polished, categorized Source Picker for adding sliders, buttons, meters, presets, or groups
 * into a [dev.ryly.deck.data.Visual.Stack]. Shared identically by Deck and Desktop.
 */
@Composable
fun SourcePickerContent(
    data: SourcePickerData,
    title: String = "Add to stack",
    onPick: (StackItem) -> Unit,
    onNewPreset: (() -> Unit)? = null,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val hasDesktop = data.desktops.isNotEmpty()
    val hasObs = data.desktops.any { it.obs.connected || it.obs.scenes.isNotEmpty() || it.obs.inputs.isNotEmpty() }
    val hasHa = data.haInstances.isNotEmpty()
    val hasAi = data.desktops.any { it.ai.accounts.any { a -> a.windows.isNotEmpty() } }

    val availableTabs = remember(hasDesktop, hasObs, hasHa, hasAi) {
        buildList {
            if (hasHa) add(PickerTab.HA)
            add(PickerTab.DECK)
            if (hasDesktop) add(PickerTab.DESKTOP)
            if (hasObs) add(PickerTab.OBS)
            if (hasAi) add(PickerTab.AI)
        }
    }
    val defaultTab = remember(data.initialSource, availableTabs) {
        when (data.initialSource) {
            is Source.Ha -> if (PickerTab.HA in availableTabs) PickerTab.HA else availableTabs.first()
            is Source.Obs -> if (PickerTab.OBS in availableTabs) PickerTab.OBS else availableTabs.first()
            is Source.Ai -> if (PickerTab.AI in availableTabs) PickerTab.AI else availableTabs.first()
            is Source.Desktop -> if (PickerTab.DESKTOP in availableTabs) PickerTab.DESKTOP else availableTabs.first()
            is Source.Deck -> PickerTab.DECK
            else -> availableTabs.first()
        }
    }

    var tab by remember(defaultTab) { mutableStateOf(defaultTab) }
    var query by remember { mutableStateOf("") }
    var selectedDeskId by remember(data.desktops) { mutableStateOf(data.desktops.firstOrNull()?.id) }
    var selectedHaId by remember(data.haInstances) { mutableStateOf(data.haInstances.firstOrNull()?.id) }
    var haFilter by remember { mutableStateOf(HaDomainFilter.ALL) }

    val activeDesk = data.desktops.find { it.id == selectedDeskId } ?: data.desktops.firstOrNull()
    val activeHa = data.haInstances.find { it.id == selectedHaId } ?: data.haInstances.firstOrNull()

    fun buildDeckEntries(): List<PickerEntry> = listOf(
        PickerEntry("d:vol", "Sliders", "Volume", "Deck media volume", Res.drawable.ic_volume_up.glyph, "Slider", { StackItem.Slider(nextItemId("s"), Source.Deck(DeckControl.VOLUME), label = "Volume") }, "Mute", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.VOLUME), SlotOp.TOGGLE, "Mute") }),
        PickerEntry("d:bri", "Sliders", "Brightness", "Screen backlight", Res.drawable.ic_brightness_high.glyph, "Slider", { StackItem.Slider(nextItemId("s"), Source.Deck(DeckControl.BRIGHTNESS), label = "Brightness") }),
        PickerEntry("d:med", "Sliders", "Media playback", "Seek & play/pause", Res.drawable.ic_play_arrow.glyph, "Slider", { StackItem.Slider(nextItemId("s"), Source.Deck(DeckControl.MEDIA), label = "Playback") }, "Play", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.MEDIA), SlotOp.TOGGLE, "Play") }),
        PickerEntry("d:wifi", "Toggles", "Wi-Fi", "Toggle Wi-Fi", Res.drawable.ic_wifi.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.WIFI), SlotOp.TOGGLE, "Wi-Fi") }),
        PickerEntry("d:bt", "Toggles", "Bluetooth", "Toggle Bluetooth", Res.drawable.ic_bluetooth.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.BLUETOOTH), SlotOp.TOGGLE, "Bluetooth") }),
        PickerEntry("d:dnd", "Toggles", "Do not disturb", "Silence notifications", Res.drawable.ic_do_not_disturb_on.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.DND), SlotOp.TOGGLE, "DND") }),
        PickerEntry("d:tap", "Toggles", "Tap sounds", "Deck click audio", Res.drawable.ic_touch_app.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.TAP_SOUND), SlotOp.TOGGLE, "Sounds") }),
        PickerEntry("d:prev", "Actions", "Previous track", "Deck media", Res.drawable.ic_skip_previous.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.MEDIA_PREV), label = "Prev") }),
        PickerEntry("d:next", "Actions", "Next track", "Deck media", Res.drawable.ic_skip_next.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.MEDIA_NEXT), label = "Next") }),
        PickerEntry("d:home", "Actions", "Home", "Open launcher", Res.drawable.ic_home.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.LAUNCHER), label = "Home") }),
        PickerEntry("d:off", "Actions", "Screen off", "Blank or lock deck", Res.drawable.ic_bedtime.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Deck(DeckControl.SCREEN_OFF), label = "Screen off") }),
        PickerEntry("d:bat", "Meters", "Battery", "Deck charge level", Res.drawable.ic_battery_full.glyph, "Meter", { StackItem.Meter(nextItemId("m"), Source.Deck(DeckControl.BATTERY), label = "Battery", glyph = "battery_full") }),
    )

    fun buildDesktopEntries(desk: PickerDesktop): List<PickerEntry> = buildList {
        add(PickerEntry("pc:${desk.id}:vol", "Audio", "Speaker volume", desk.name, Res.drawable.ic_volume_up.glyph, "Slider", { StackItem.Slider(nextItemId("s"), Source.Desktop(desk.id, DesktopControl.VOLUME), label = "Master") }, "Mute", { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.VOLUME), SlotOp.TOGGLE, "Mute") }))
        add(PickerEntry("pc:${desk.id}:mic", "Audio", "Microphone", desk.name, Res.drawable.ic_g_mic.glyph, "Slider", { StackItem.Slider(nextItemId("s"), Source.Desktop(desk.id, DesktopControl.MIC), label = "Mic") }, "Mute", { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.MIC), SlotOp.TOGGLE, "Mic") }))
        add(PickerEntry("pc:${desk.id}:med", "Playback", "Play / pause", desk.name, Res.drawable.ic_play_arrow.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.MEDIA), SlotOp.TOGGLE, "Play") }, "Slider", { StackItem.Slider(nextItemId("s"), Source.Desktop(desk.id, DesktopControl.MEDIA), label = "Playback") }))
        add(PickerEntry("pc:${desk.id}:prev", "Playback", "Previous", desk.name, Res.drawable.ic_skip_previous.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.MEDIA_PREV), label = "Prev") }))
        add(PickerEntry("pc:${desk.id}:next", "Playback", "Next", desk.name, Res.drawable.ic_skip_next.glyph, "Button", { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.MEDIA_NEXT), label = "Next") }))
        desk.commands.forEach { cmd ->
            add(
                PickerEntry(
                    id = "pc:${desk.id}:cmd:${cmd.id}",
                    section = "Commands",
                    title = cmd.name,
                    subtitle = cmd.command.take(40),
                    icon = Res.drawable.ic_g_terminal.glyph,
                    primaryTag = "Run",
                    onPickPrimary = { StackItem.Button(nextItemId("b"), Source.Desktop(desk.id, DesktopControl.COMMAND, arg = cmd.id), label = cmd.name) },
                ),
            )
        }
    }

    fun buildObsEntries(desk: PickerDesktop): List<PickerEntry> = buildList {
        desk.obs.inputs.forEach { inp ->
            add(
                PickerEntry(
                    id = "obs:${desk.id}:in:${inp.name}",
                    section = "Audio mixer",
                    title = inp.name,
                    subtitle = if (inp.mic) "OBS microphone" else "OBS audio input",
                    icon = (if (inp.mic) Res.drawable.ic_g_mic else Res.drawable.ic_volume_up).glyph,
                    primaryTag = "Slider",
                    onPickPrimary = { StackItem.Slider(nextItemId("s"), Source.Obs(desk.id, ObsControl.INPUT, name = inp.name), label = inp.name) },
                    secondaryTag = "Mute",
                    onPickSecondary = { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.INPUT, name = inp.name), SlotOp.TOGGLE, inp.name) },
                ),
            )
        }
        desk.obs.scenes.forEach { sc ->
            add(
                PickerEntry(
                    id = "obs:${desk.id}:sc:${sc.name}",
                    section = "Scenes",
                    title = sc.name,
                    subtitle = if (sc.name == desk.obs.scene) "Current scene" else "OBS scene",
                    icon = Res.drawable.ic_g_slideshow.glyph,
                    primaryTag = "Scene",
                    onPickPrimary = { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.SCENE, scene = sc.name), label = sc.name) },
                ),
            )
        }
        add(PickerEntry("obs:${desk.id}:stream", "Controls", "Stream", "Start / stop stream", Res.drawable.ic_g_sensors.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.STREAM), SlotOp.TOGGLE, "Stream") }))
        add(PickerEntry("obs:${desk.id}:rec", "Controls", "Record", "Start / stop recording", Res.drawable.ic_g_radio_button_checked.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.RECORD), SlotOp.TOGGLE, "Record", color = "error") }))
        add(PickerEntry("obs:${desk.id}:vcam", "Controls", "Virtual camera", "Toggle OBS camera", Res.drawable.ic_g_videocam.glyph, "Toggle", { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.VCAM), SlotOp.TOGGLE, "Cam") }))
        desk.obs.scenes.forEach { sc ->
            sc.sources.forEach { src ->
                add(
                    PickerEntry(
                        id = "obs:${desk.id}:src:${sc.name}:${src.name}",
                        section = "Sources · ${sc.name}",
                        title = src.name,
                        subtitle = sc.name,
                        icon = Res.drawable.ic_visibility.glyph,
                        primaryTag = "Toggle",
                        onPickPrimary = { StackItem.Button(nextItemId("b"), Source.Obs(desk.id, ObsControl.SOURCE, scene = sc.name, name = src.name), SlotOp.TOGGLE, src.name) },
                    ),
                )
            }
        }
    }

    fun buildHaEntries(inst: PickerHaInstance, filter: HaDomainFilter): List<PickerEntry> = inst.entities
        .filter { e ->
            val d = haDomain(e.id)
            when (filter) {
                HaDomainFilter.ALL -> true
                HaDomainFilter.LIGHTS -> d == "light"
                HaDomainFilter.SWITCHES -> d in setOf("switch", "input_boolean", "fan", "cover", "lock", "climate", "media_player", "automation")
                HaDomainFilter.SCENES -> d in setOf("scene", "script", "button", "input_button")
                HaDomainFilter.SENSORS -> d in setOf("sensor", "binary_sensor") || HaView.METER.key in e.views
            }
        }
        .map { e ->
            val d = haDomain(e.id)
            val src = Source.Ha(instance = inst.id, entity = e.id)
            val iconRes = GLYPHS[haIcon(e.id)] ?: Res.drawable.ic_home
            val title = e.name.ifBlank { e.id.substringAfter('.') }
            val sub = listOfNotNull(e.area?.takeIf { it.isNotBlank() }, e.state.takeIf { it.isNotBlank() }?.let { s -> if (e.unit != null) "$s ${e.unit}" else s }).joinToString(" · ")
            val isSlider = HaView.SLIDER.key in e.views
            val isBtn = HaView.BUTTON.key in e.views
            val isMeter = HaView.METER.key in e.views
            val section = e.area?.takeIf { it.isNotBlank() } ?: d.replace('_', ' ').replaceFirstChar { it.uppercase() }
            when {
                isSlider && isBtn -> PickerEntry(
                    id = "ha:${inst.id}:${e.id}",
                    section = section,
                    title = title,
                    subtitle = sub,
                    icon = iconRes.glyph,
                    primaryTag = "Slider",
                    onPickPrimary = { StackItem.Slider(nextItemId("s"), src, label = title.take(16)) },
                    secondaryTag = "Toggle",
                    onPickSecondary = { StackItem.Button(nextItemId("b"), src, SlotOp.TOGGLE, title.take(18), haIcon(e.id)) },
                    searchText = "$title ${e.id} ${e.area.orEmpty()} $d",
                )
                isSlider -> PickerEntry(
                    id = "ha:${inst.id}:${e.id}",
                    section = section,
                    title = title,
                    subtitle = sub,
                    icon = iconRes.glyph,
                    primaryTag = "Slider",
                    onPickPrimary = { StackItem.Slider(nextItemId("s"), src, label = title.take(16)) },
                    secondaryTag = if (isMeter) "Meter" else null,
                    onPickSecondary = if (isMeter) { { StackItem.Meter(nextItemId("m"), src, label = title.take(18), glyph = haIcon(e.id)) } } else null,
                    searchText = "$title ${e.id} ${e.area.orEmpty()} $d",
                )
                isBtn -> PickerEntry(
                    id = "ha:${inst.id}:${e.id}",
                    section = section,
                    title = title,
                    subtitle = sub,
                    icon = iconRes.glyph,
                    primaryTag = if (d in setOf("scene", "script", "button", "input_button")) "Run" else "Toggle",
                    onPickPrimary = { StackItem.Button(nextItemId("b"), src, SlotOp.DEFAULT, title.take(18), haIcon(e.id)) },
                    searchText = "$title ${e.id} ${e.area.orEmpty()} $d",
                )
                else -> PickerEntry(
                    id = "ha:${inst.id}:${e.id}",
                    section = section,
                    title = title,
                    subtitle = sub,
                    icon = iconRes.glyph,
                    primaryTag = "Meter",
                    onPickPrimary = { StackItem.Meter(nextItemId("m"), src, label = title.take(18), glyph = haIcon(e.id)) },
                    searchText = "$title ${e.id} ${e.area.orEmpty()} $d",
                )
            }
        }

    fun buildAiEntries(): List<PickerEntry> = data.desktops.flatMap { desk ->
        val providers = desk.ai.accounts.groupingBy { it.provider }.eachCount()
        desk.ai.accounts.flatMap { acct ->
            val multi = (providers[acct.provider] ?: 0) > 1
            acct.windows.map { win ->
                val pctLeft = (100f - win.used).toInt().coerceIn(0, 100)
                val provTitle = acct.provider.replaceFirstChar { it.uppercase() }
                PickerEntry(
                    id = "ai:${desk.id}:${acct.provider}:${acct.email}:${win.id}",
                    section = provTitle,
                    title = win.title,
                    subtitle = listOfNotNull(if (multi) acct.email else null, "$pctLeft% left").joinToString(" · "),
                    icon = aiProviderIcon(acct.provider).glyph,
                    primaryTag = "Meter",
                    onPickPrimary = {
                        val src = Source.Ai(desk.id, acct.provider, win.id, if (multi) acct.email else null, fallbackTitle = win.title)
                        StackItem.Meter(nextItemId("m"), src, label = win.title.take(18), glyph = acct.provider)
                    },
                    searchText = "${win.title} ${acct.provider} ${acct.email}",
                )
            }
        }
    }

    val q = query.trim().lowercase()
    val entries = remember(q, tab, activeDesk, activeHa, haFilter, data) {
        val raw = if (q.isNotEmpty()) {
            buildList {
                addAll(buildDeckEntries())
                data.desktops.forEach { d ->
                    addAll(buildDesktopEntries(d))
                    if (d.obs.connected || d.obs.scenes.isNotEmpty() || d.obs.inputs.isNotEmpty()) addAll(buildObsEntries(d))
                }
                data.haInstances.forEach { addAll(buildHaEntries(it, HaDomainFilter.ALL)) }
                addAll(buildAiEntries())
            }.filter { it.searchText.lowercase().contains(q) }
        } else {
            when (tab) {
                PickerTab.DECK -> buildDeckEntries()
                PickerTab.DESKTOP -> activeDesk?.let(::buildDesktopEntries).orEmpty()
                PickerTab.OBS -> activeDesk?.let(::buildObsEntries).orEmpty()
                PickerTab.HA -> activeHa?.let { buildHaEntries(it, haFilter) }.orEmpty()
                PickerTab.AI -> buildAiEntries()
            }
        }
        raw
    }

    val grouped = remember(entries) { entries.groupBy { it.section } }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Header row
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) { Ico(Res.drawable.ic_close) }
        }

        // Search box
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(40) },
            placeholder = { Text("Search controls, entities, scenes…") },
            leadingIcon = { Ico(Res.drawable.ic_search, tint = c.onSurfaceVariant, size = 20.dp) },
            trailingIcon = if (query.isNotEmpty()) {
                { IconButton({ query = "" }) { Ico(Res.drawable.ic_close, size = 18.dp) } }
            } else null,
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        // Quick layout & preset bar (always 1 tap away when not searching)
        if (q.isEmpty() && (onNewPreset != null || data.allowGroup)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onNewPreset != null) {
                    QuickActionTile(
                        icon = Res.drawable.ic_g_lightbulb,
                        title = "Preset",
                        subtitle = "Color / level",
                        modifier = Modifier.weight(1f),
                        onClick = onNewPreset,
                    )
                }
                if (data.allowGroup) {
                    QuickActionTile(
                        icon = Res.drawable.ic_grid_view,
                        title = "Group",
                        subtitle = "Split section",
                        modifier = Modifier.weight(1f),
                        onClick = { onPick(StackItem.Group(nextItemId("g"), axis = StackAxis.COLUMN)) },
                    )
                }
            }
        }

        // Source category tabs (hidden while searching globally)
        if (q.isEmpty() && availableTabs.size > 1) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                availableTabs.forEach { t ->
                    val sel = t == tab
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) c.primary else c.surfaceContainerHighest)
                            .clickable { tab = t }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(
                            t.title,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium),
                            color = if (sel) c.onPrimary else c.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        // Context sub-filters (multi-desktop selector, HA instance / domain chips)
        if (q.isEmpty()) {
            if ((tab == PickerTab.DESKTOP || tab == PickerTab.OBS) && data.desktops.size > 1) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    data.desktops.forEach { d ->
                        val sel = d.id == activeDesk?.id
                        FilterChipPill(d.name, sel) { selectedDeskId = d.id }
                    }
                }
            }
            if (tab == PickerTab.HA) {
                if (data.haInstances.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        data.haInstances.forEach { inst ->
                            FilterChipPill(inst.name, inst.id == activeHa?.id) { selectedHaId = inst.id }
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    HaDomainFilter.entries.forEach { f ->
                        FilterChipPill(f.title, f == haFilter) { haFilter = f }
                    }
                }
            }
        }

        // Categorized results list
        if (entries.isEmpty()) {
            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (q.isNotEmpty()) "No matches for \"$query\"" else "Nothing available here yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 340.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                grouped.forEach { (section, list) ->
                    item(key = "sec:$section") {
                        Text(
                            section,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = c.primary,
                            modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
                        )
                    }
                    items(list, key = { it.id }) { entry ->
                        PickerEntryRow(
                            entry = entry,
                            onPrimary = { onPick(entry.onPickPrimary()) },
                            onSecondary = entry.onPickSecondary?.let { fn -> { onPick(fn()) } },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: DrawableResource,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = c.onSecondaryContainer, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold), color = c.onSecondaryContainer, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = c.onSecondaryContainer.copy(alpha = 0.75f), maxLines = 1)
        }
    }
}

@Composable
private fun FilterChipPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium),
            color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun PickerEntryRow(
    entry: PickerEntry,
    onPrimary: () -> Unit,
    onSecondary: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceContainerHigh)
            .clickable(onClick = onPrimary)
            .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(34.dp).clip(CircleShape).background(c.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            Ico(entry.icon, tint = c.onSurfaceVariant, size = 18.dp)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.subtitle.isNotBlank()) {
                Text(entry.subtitle, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        if (entry.secondaryTag != null && onSecondary != null) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(c.surfaceContainerHighest)
                    .clickable(onClick = onSecondary)
                    .padding(horizontal = 9.dp, vertical = 5.dp),
            ) {
                Text(entry.secondaryTag, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium), color = c.onSurface)
            }
            Spacer(Modifier.width(6.dp))
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(c.primaryContainer)
                .clickable(onClick = onPrimary)
                .padding(horizontal = 9.dp, vertical = 5.dp),
        ) {
            Text(entry.primaryTag, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = c.onPrimaryContainer)
        }
    }
}

// --- Shared editor for Slider / Button / Meter items inside a Stack ------------------------------

/**
 * Shared item settings editor for [StackItem.Slider], [StackItem.Button], and [StackItem.Meter].
 * Lets the user rename an item, pick a custom accent color, or tweak slider/button behavior.
 */
@Composable
fun StackItemEditorContent(
    item: StackItem,
    onSave: (StackItem) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    var label by remember(item) {
        mutableStateOf(
            when (item) {
                is StackItem.Slider -> item.label
                is StackItem.Button -> item.label
                is StackItem.Meter -> item.label
                else -> ""
            },
        )
    }
    var color by remember(item) {
        mutableStateOf(
            when (item) {
                is StackItem.Slider -> item.color
                is StackItem.Button -> item.color
                is StackItem.Meter -> item.color
                else -> null
            },
        )
    }
    var sliderStyle by remember(item) { mutableStateOf((item as? StackItem.Slider)?.style ?: SliderLook.TRACK) }
    var showValue by remember(item) { mutableStateOf((item as? StackItem.Slider)?.showValue ?: false) }
    var iconTap by remember(item) { mutableStateOf((item as? StackItem.Slider)?.iconTap ?: IconTapMode.AUTO) }
    var showMeter by remember(item) { mutableStateOf((item as? StackItem.Slider)?.showMeter ?: true) }
    var buttonOp by remember(item) { mutableStateOf((item as? StackItem.Button)?.op ?: SlotOp.DEFAULT) }

    val src = when (item) {
        is StackItem.Slider -> item.source
        is StackItem.Button -> item.source
        is StackItem.Meter -> item.source
        else -> null
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = label,
            onValueChange = { if (it.length <= 24) label = it },
            label = { Text("Label") },
            placeholder = { Text(src?.defaultTitle() ?: "Default") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        when (item) {
            is StackItem.Slider -> {
                val caps = item.source.staticCaps()
                OptionChips(SliderLook.entries.map { it to it.title }, sliderStyle) { sliderStyle = it }
                EditorSwitch("Show value", showValue) { showValue = it }
                if (caps.hasIconTap) {
                    EditorSwitch("Tap icon (${caps.iconTapDescription})", iconTap != IconTapMode.OFF) {
                        iconTap = if (it) IconTapMode.AUTO else IconTapMode.OFF
                    }
                }
                if (caps.audioMeter) {
                    EditorSwitch("Show audio meter", showMeter) { showMeter = it }
                }
            }
            is StackItem.Button -> {
                Text("On tap", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
                OptionChips(SlotOp.entries.map { it to it.title }, buttonOp) { buttonOp = it }
            }
            else -> {}
        }

        // Optional per-item accent color (Auto = inherit card accent)
        Text("Color", style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant)
        val palette = listOf<String?>(null) + ROLE_COLORS + COLOR_PRESETS.map { hex(it) }
        BalancedSwatchGrid(items = palette, preferredSize = 34.dp, minSize = 30.dp, gap = 7.dp) { key, sz ->
            val sel = color == key
            if (key == null) {
                Box(
                    Modifier
                        .size(sz)
                        .clip(CircleShape)
                        .background(c.surfaceContainerHighest)
                        .then(if (sel) Modifier.border(2.5.dp, c.primary, CircleShape) else Modifier)
                        .clickable { color = null },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("A", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = c.onSurface)
                }
            } else {
                val ac = widgetColors(key)
                Box(
                    Modifier
                        .size(sz)
                        .clip(CircleShape)
                        .background(ac.fill)
                        .then(if (sel) Modifier.border(2.5.dp, c.onSurface, CircleShape) else Modifier)
                        .clickable { color = key },
                    contentAlignment = Alignment.Center,
                ) {
                    if (sel) Ico(Res.drawable.ic_check, tint = ac.onFill, size = 16.dp)
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalButton(
                onClick = onDelete,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer),
                shapes = ButtonDefaults.shapes(),
            ) { Ico(Res.drawable.ic_delete, size = 18.dp) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
            Button(
                onClick = {
                    val updated = when (item) {
                        is StackItem.Slider -> item.copy(label = label.trim(), color = color, style = sliderStyle, showValue = showValue, iconTap = iconTap, showMeter = showMeter)
                        is StackItem.Button -> item.copy(label = label.trim(), color = color, op = buttonOp)
                        is StackItem.Meter -> item.copy(label = label.trim(), color = color)
                        else -> item
                    }
                    onSave(updated)
                },
                shapes = ButtonDefaults.shapes(),
            ) { Text("Save") }
        }
    }
}

@Composable
private fun EditorSwitch(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable { onChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

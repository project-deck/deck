package dev.ryly.deck.data

import dev.ryly.deck.web.haDomain
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Typed data & action sources, capabilities, composite items, and unified source actions.

@Serializable
enum class DeckControl {
    BRIGHTNESS,
    VOLUME,
    SCREEN_OFF,
    LAUNCHER,
    POWER,
    MEDIA,
    MEDIA_NEXT,
    MEDIA_PREV,
    WIFI,
    BLUETOOTH,
    DND,
    TAP_SOUND,
    BATTERY,
}

@Serializable
enum class DesktopControl {
    VOLUME,
    MIC,
    MEDIA,
    MEDIA_NEXT,
    MEDIA_PREV,
    COMMAND,
    KEYS,
}

@Serializable
enum class ObsControl {
    SCENE,
    SOURCE,
    INPUT,
    STREAM,
    RECORD,
    VCAM,
    TIMER,
}

/** A user-configured HTTP action on a web/plugin source. */
@Serializable
data class WebAction(
    val method: String = "POST",
    val url: String = "",
    val body: String? = null,
)

/**
 * Where a widget (or composite item) gets its live data and sends its actions.
 * Pure value type: safe as a map key for [Recorder] history and live-state caches.
 */
@Serializable
sealed interface Source {
    @Serializable
    @SerialName("deck")
    data class Deck(
        val what: DeckControl,
        /** Extra selector (e.g. POWER action: "shutdown", "restart", "sleep"). */
        val arg: String? = null,
    ) : Source

    @Serializable
    @SerialName("app")
    data class App(
        /** Flattened ComponentName ("pkg/cls"). */
        val component: String = "",
    ) : Source

    @Serializable
    @SerialName("desktop")
    data class Desktop(
        /** Paired desktop id. */
        val desk: String? = null,
        val what: DesktopControl,
        /** Command id, keystroke combo, or text payload. */
        val arg: String? = null,
        /** Keystroke: hold-to-press while finger is down. */
        val hold: Boolean = false,
        /** Keystroke: "text" to type text, null for shortcut combo. */
        val mode: String? = null,
    ) : Source

    @Serializable
    @SerialName("obs")
    data class Obs(
        val desk: String? = null,
        val what: ObsControl,
        val scene: String? = null,
        /** Source name (for SOURCE) or input name (for INPUT). */
        val name: String? = null,
        /** Timer filter: null = auto, "record", "stream". */
        val of: String? = null,
    ) : Source

    @Serializable
    @SerialName("ai")
    data class Ai(
        val desk: String? = null,
        val provider: String = "",
        val window: String = "",
        val account: String? = null,
        val fallbackTitle: String? = null,
    ) : Source

    @Serializable
    @SerialName("ha")
    data class Ha(
        val instance: String? = null,
        val entity: String = "",
        val service: String? = null,
        val data: String? = null,
        val template: String? = null,
        val min: Double? = null,
        val max: Double? = null,
        val unit: String? = null,
    ) : Source

    @Serializable
    @SerialName("web")
    data class Web(
        val url: String = "",
        val key: String? = null,
        val poll: String? = null,
        val headers: String? = null,
        val onPress: WebAction? = null,
        val onRelease: WebAction? = null,
        val onValue: WebAction? = null,
        val onIconPress: WebAction? = null,
        val min: Double? = null,
        val max: Double? = null,
        val step: Double? = null,
        val unit: String? = null,
        val plugin: String? = null,
        val pluginWidget: String? = null,
        val options: Map<String, String> = emptyMap(),
        val defaultIcon: String? = null,
        val defaultConfirm: Boolean = false,
    ) : Source

    @Serializable
    @SerialName("picture")
    data class Picture(
        /** Image URL, or "file:<name>" stored on the deck. */
        val src: String = "",
        val poll: String? = null,
        val headers: String? = null,
        val plugin: String? = null,
        val pluginWidget: String? = null,
        val options: Map<String, String> = emptyMap(),
    ) : Source
}

/** The paired desktop id this source talks to, if any. */
val Source.desktopId: String?
    get() = when (this) {
        is Source.Desktop -> desk
        is Source.Obs -> desk
        is Source.Ai -> desk
        else -> null
    }

/** Returns a copy of this source bound to [desk], if it is a desktop-backed source. */
fun Source.withDesktop(desk: String?): Source = when (this) {
    is Source.Desktop -> copy(desk = desk)
    is Source.Obs -> copy(desk = desk)
    is Source.Ai -> copy(desk = desk)
    else -> this
}

/** True if this source talks to a paired desktop. */
val Source.isRemote: Boolean
    get() = this is Source.Desktop || this is Source.Obs || this is Source.Ai

/** True if this source is web- or Home-Assistant-backed (endpoint/entity driven). */
val Source.isWebLike: Boolean
    get() = this is Source.Web || this is Source.Ha

/**
 * Stable canonical key for caching live state and recorded history for [this] source across
 * widget copies, composite items, and deck↔desktop snapshots.
 */
fun Source.stateKey(): String = when (this) {
    is Source.Deck -> "deck:${what.name}:${arg.orEmpty()}"
    is Source.App -> "app:$component"
    is Source.Desktop -> "pc:${desk.orEmpty()}:${what.name}:${arg.orEmpty()}:${mode.orEmpty()}"
    is Source.Obs -> "obs:${desk.orEmpty()}:${what.name}:${scene.orEmpty()}:${name.orEmpty()}:${of.orEmpty()}"
    is Source.Ai -> "ai:${desk.orEmpty()}:$provider:$window:${account.orEmpty()}"
    is Source.Ha -> buildString {
        append("ha:").append(instance.orEmpty()).append(':').append(entity)
        if (!template.isNullOrBlank()) append(":tpl:").append(template.hashCode())
        if (min != null || max != null || unit != null) append(":r:").append(min).append(':').append(max).append(':').append(unit.orEmpty())
    }
    is Source.Web -> buildString {
        append("web:").append(url).append('|').append(key.orEmpty()).append('|').append(headers.orEmpty())
        if (plugin != null) append("|p:").append(plugin).append(':').append(pluginWidget.orEmpty())
        if (options.isNotEmpty()) append("|o:").append(options.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" })
    }
    is Source.Picture -> buildString {
        append("pic:").append(src).append('|').append(headers.orEmpty())
        if (plugin != null) append("|p:").append(plugin).append(':').append(pluginWidget.orEmpty())
        if (options.isNotEmpty()) append("|o:").append(options.entries.sortedBy { it.key }.joinToString(",") { "${it.key}=${it.value}" })
    }
}

/** Short human-readable fallback title for a [Source]. */
fun Source.defaultTitle(): String = when (this) {
    is Source.Deck -> when (what) {
        DeckControl.BRIGHTNESS -> "Brightness"
        DeckControl.VOLUME -> "Volume"
        DeckControl.SCREEN_OFF -> "Screen off"
        DeckControl.LAUNCHER -> "Home"
        DeckControl.POWER -> "Power"
        DeckControl.MEDIA -> "Media"
        DeckControl.MEDIA_NEXT -> "Skip"
        DeckControl.MEDIA_PREV -> "Previous"
        DeckControl.WIFI -> "Wi-Fi"
        DeckControl.BLUETOOTH -> "Bluetooth"
        DeckControl.DND -> "Do not disturb"
        DeckControl.TAP_SOUND -> "Tap sounds"
        DeckControl.BATTERY -> "Battery"
    }
    is Source.App -> "App"
    is Source.Desktop -> when (what) {
        DesktopControl.VOLUME -> "Volume"
        DesktopControl.MIC -> "Mic volume"
        DesktopControl.MEDIA -> "Media"
        DesktopControl.MEDIA_NEXT -> "Skip"
        DesktopControl.MEDIA_PREV -> "Previous"
        DesktopControl.COMMAND -> "Command"
        DesktopControl.KEYS -> "Keystroke"
    }
    is Source.Obs -> when (what) {
        ObsControl.SCENE -> scene?.takeIf { it.isNotBlank() } ?: "Scene"
        ObsControl.SOURCE -> name?.takeIf { it.isNotBlank() } ?: "Source"
        ObsControl.INPUT -> name?.takeIf { it.isNotBlank() } ?: "Mixer"
        ObsControl.STREAM -> "Stream"
        ObsControl.RECORD -> "Record"
        ObsControl.VCAM -> "Virtual camera"
        ObsControl.TIMER -> "Duration"
    }
    is Source.Ai -> fallbackTitle?.takeIf { it.isNotBlank() }
        ?: dev.ryly.deck.protocol.aiWindowFallbackTitle(provider, window)
        ?: "AI usage"
    is Source.Ha -> entity.substringAfter('.').replace('_', ' ')
        .replaceFirstChar { it.uppercase() }
        .ifBlank { "Home Assistant" }
    is Source.Web -> "Web"
    is Source.Picture -> "Picture"
}

/** Default icon resource key (matching `shared/ui` drawables / glyph names) for a [Source]. */
fun Source.defaultIconKey(): String = when (this) {
    is Source.Deck -> when (what) {
        DeckControl.BRIGHTNESS -> "ic_brightness_high"
        DeckControl.VOLUME -> "ic_volume_up"
        DeckControl.SCREEN_OFF -> "ic_bedtime"
        DeckControl.LAUNCHER -> "ic_home"
        DeckControl.POWER -> "ic_power_settings_new"
        DeckControl.MEDIA -> "ic_play_arrow"
        DeckControl.MEDIA_NEXT -> "ic_skip_next"
        DeckControl.MEDIA_PREV -> "ic_skip_previous"
        DeckControl.WIFI -> "ic_wifi"
        DeckControl.BLUETOOTH -> "ic_bluetooth"
        DeckControl.DND -> "ic_do_not_disturb_on"
        DeckControl.TAP_SOUND -> "ic_touch_app"
        DeckControl.BATTERY -> "ic_battery_full"
    }
    is Source.App -> "ic_apps"
    is Source.Desktop -> when (what) {
        DesktopControl.VOLUME -> "ic_volume_up"
        DesktopControl.MIC -> "ic_g_mic"
        DesktopControl.MEDIA -> "ic_play_arrow"
        DesktopControl.MEDIA_NEXT -> "ic_skip_next"
        DesktopControl.MEDIA_PREV -> "ic_skip_previous"
        DesktopControl.COMMAND -> "ic_g_terminal"
        DesktopControl.KEYS -> "ic_g_keyboard"
    }
    is Source.Obs -> when (what) {
        ObsControl.SCENE -> "ic_g_slideshow"
        ObsControl.SOURCE -> "ic_visibility"
        ObsControl.INPUT -> "ic_g_graphic_eq"
        ObsControl.STREAM -> "ic_g_sensors"
        ObsControl.RECORD -> "ic_g_radio_button_checked"
        ObsControl.VCAM -> "ic_g_videocam"
        ObsControl.TIMER -> "ic_g_timer"
    }
    is Source.Ai -> "ic_g_auto_awesome"
    is Source.Ha -> when (haDomain(entity)) {
        "light" -> "ic_g_lightbulb"
        "switch", "input_boolean", "automation" -> "ic_g_mode_off_on"
        "fan", "climate" -> "ic_g_thermostat"
        "media_player" -> "ic_volume_up"
        "scene" -> "ic_g_celebration"
        "script" -> "ic_g_terminal"
        "button", "input_button" -> "ic_touch_app"
        "lock" -> "ic_lock"
        "cover", "valve" -> "ic_tune"
        "sensor", "binary_sensor" -> "ic_g_sensors"
        "weather" -> "ic_g_cloud"
        "person", "device_tracker" -> "ic_g_person"
        else -> "ic_g_mode_off_on"
    }
    is Source.Web -> defaultIcon?.let { if (it.startsWith("ic_")) it else "g:$it" } ?: "ic_g_link"
    is Source.Picture -> "ic_g_image"
}

/** Legacy SetupNeed type key(s) matched by a [Source] on a desktop (e.g. "PC_KEYS", "PC_MEDIA"). */
fun Source.setupNeedKey(): String? = when (this) {
    is Source.Desktop -> when (what) {
        DesktopControl.KEYS -> "PC_KEYS"
        DesktopControl.MEDIA -> "PC_MEDIA"
        DesktopControl.MEDIA_NEXT -> "PC_NEXT"
        DesktopControl.MEDIA_PREV -> "PC_PREV"
        else -> null
    }
    else -> null
}

// --- Capabilities --------------------------------------------------------------------------------

enum class ToggleKind { ON_OFF, MUTE, PLAY }

/**
 * Declares what a [Source] can do and report, driving automatic two-function sliders,
 * `Display as` view compatibility, and Inspector options with zero lookup tables.
 */
data class Caps(
    val press: Boolean = false,
    val toggle: ToggleKind? = null,
    val level: Boolean = false,
    val meter: Boolean = false,
    val value: Boolean = false,
    val history: Boolean = false,
    val media: Boolean = false,
    val audioMeter: Boolean = false,
    val absoluteFormat: Boolean = false,
    val color: Boolean = false,
    val kelvin: Boolean = false,
    val image: Boolean = false,
    val drawing: Boolean = false,
    val horizontalSlider: Boolean = false,
    val canConfirm: Boolean = true,
) {
    /** Sliders whose source also has a toggle automatically support Icon Tap. */
    val hasIconTap: Boolean get() = level && toggle != null

    /** Short description of what tapping the slider's icon does. */
    val iconTapDescription: String
        get() = when (toggle) {
            ToggleKind.MUTE -> "Mute or unmute"
            ToggleKind.PLAY -> "Play or pause"
            ToggleKind.ON_OFF -> "Toggle on or off"
            null -> "Run icon action"
        }
}

/** Static capabilities known from [Source] alone (refined at runtime by HA entity / Web ViewState). */
fun Source.staticCaps(): Caps = when (this) {
    is Source.Deck -> when (what) {
        DeckControl.BRIGHTNESS -> Caps(level = true, absoluteFormat = true)
        DeckControl.VOLUME -> Caps(level = true, toggle = ToggleKind.MUTE, absoluteFormat = true)
        DeckControl.SCREEN_OFF -> Caps(press = true)
        DeckControl.LAUNCHER -> Caps(press = true, canConfirm = false)
        DeckControl.POWER -> Caps(press = true, canConfirm = false)
        DeckControl.MEDIA -> Caps(media = true, toggle = ToggleKind.PLAY, level = true, horizontalSlider = true, canConfirm = false)
        DeckControl.MEDIA_NEXT, DeckControl.MEDIA_PREV -> Caps(press = true)
        DeckControl.WIFI, DeckControl.BLUETOOTH, DeckControl.DND, DeckControl.TAP_SOUND -> Caps(toggle = ToggleKind.ON_OFF)
        DeckControl.BATTERY -> Caps(meter = true, value = true)
    }
    is Source.App -> Caps(press = true, canConfirm = false)
    is Source.Desktop -> when (what) {
        DesktopControl.VOLUME, DesktopControl.MIC -> Caps(level = true, toggle = ToggleKind.MUTE)
        DesktopControl.MEDIA -> Caps(media = true, toggle = ToggleKind.PLAY, level = true, horizontalSlider = true, canConfirm = false)
        DesktopControl.MEDIA_NEXT, DesktopControl.MEDIA_PREV -> Caps(press = true)
        DesktopControl.COMMAND, DesktopControl.KEYS -> Caps(press = true)
    }
    is Source.Obs -> when (what) {
        ObsControl.SCENE, ObsControl.SOURCE, ObsControl.STREAM, ObsControl.RECORD, ObsControl.VCAM -> Caps(toggle = ToggleKind.ON_OFF)
        ObsControl.INPUT -> Caps(level = true, toggle = ToggleKind.MUTE, audioMeter = true)
        ObsControl.TIMER -> Caps(value = true)
    }
    is Source.Ai -> Caps(meter = true, history = true, value = true)
    is Source.Ha -> when (haDomain(entity)) {
        "light" -> Caps(press = true, toggle = ToggleKind.ON_OFF, level = true, meter = true, value = true, history = true, color = true, kelvin = true)
        "fan", "cover", "valve", "media_player" -> Caps(press = true, toggle = ToggleKind.ON_OFF, level = true, meter = true, value = true, history = true)
        "climate" -> Caps(press = true, toggle = ToggleKind.ON_OFF, level = true, meter = true, value = true, history = true)
        "number", "input_number" -> Caps(level = true, meter = true, value = true, history = true)
        "scene", "script", "button", "input_button" -> Caps(press = true, value = true)
        "switch", "input_boolean", "lock", "automation", "siren", "humidifier", "vacuum", "lawn_mower" ->
            Caps(press = true, toggle = ToggleKind.ON_OFF, value = true)
        "sensor" -> Caps(meter = true, value = true, history = true)
        "binary_sensor", "person", "device_tracker" -> Caps(toggle = ToggleKind.ON_OFF, value = true)
        "" -> Caps(press = true, toggle = ToggleKind.ON_OFF, level = true, meter = true, value = true, history = true)
        else -> Caps(press = true, toggle = ToggleKind.ON_OFF, meter = true, value = true, history = true)
    }
    is Source.Web -> Caps(
        press = true,
        toggle = if (onIconPress != null) ToggleKind.ON_OFF else ToggleKind.ON_OFF,
        level = true,
        meter = true,
        value = true,
        history = true,
        drawing = true,
    )
    is Source.Picture -> Caps(image = true)
}

// --- Stack items ---------------------------------------------------------------------------------

/** Layout direction for a [Visual.Stack] or a 1-level [StackItem.Group]. */
@Serializable
enum class StackAxis(val title: String) {
    @SerialName("row") ROW("Row"),
    @SerialName("column") COLUMN("Column"),
    @SerialName("grid") GRID("Grid"),
}

/** How tapping a [StackItem.Button] acts on its [Source]. */
@Serializable
enum class SlotOp(val title: String) {
    @SerialName("default") DEFAULT("Default"),
    @SerialName("on") ON("Turn on"),
    @SerialName("off") OFF("Turn off"),
    @SerialName("toggle") TOGGLE("Toggle"),
}

/**
 * One item inside a unified [Visual.Stack] card.
 * All items are concrete, editable, drag-reorderable entries stored in the layout.
 * [Group] allows at most 1 level of nesting (a [Group] only holds leaf items).
 */
@Serializable
sealed interface StackItem {
    val id: String

    /** Slider control inside a Stack (vertical in Row stacks, horizontal in Column stacks). */
    @Serializable
    @SerialName("slider")
    data class Slider(
        override val id: String,
        val source: Source,
        val style: SliderLook = SliderLook.TRACK,
        val showValue: Boolean = false,
        val absoluteValue: Boolean = false,
        val iconTap: IconTapMode = IconTapMode.AUTO,
        val showMeter: Boolean = true,
        val label: String = "",
        val glyph: String? = null,
        val color: String? = null,
    ) : StackItem

    /** Button or live toggle bound to any [Source] (HA entity/scene, OBS scene, PC command/mute, Deck). */
    @Serializable
    @SerialName("button")
    data class Button(
        override val id: String,
        val source: Source,
        val op: SlotOp = SlotOp.DEFAULT,
        val label: String = "",
        val glyph: String? = null,
        val color: String? = null,
    ) : StackItem

    /**
     * Target state applied to [target] (or the Stack's primary controllable source when null):
     * brightness/level, color temperature (Kelvin), RGB color, off, or domain mode.
     */
    @Serializable
    @SerialName("preset")
    data class Preset(
        override val id: String,
        val target: Source? = null,
        val label: String = "",
        val glyph: String? = null,
        /** Target normalized level 0..1 (e.g. light brightness 0.8 = 80%, PC volume 0.3 = 30%). */
        val level: Float? = null,
        /** Light color temperature in Kelvin (e.g. 2700, 4000, 5500). */
        val kelvin: Int? = null,
        /** Light RGB hex color ("#FF9933"). */
        val rgb: String? = null,
        /** Explicit turn-off preset. */
        val off: Boolean = false,
        /** Domain mode (e.g. climate hvac_mode: "heat", "cool", "heat_cool", "off"). */
        val mode: String? = null,
    ) : StackItem {
        /**
         * Content-driven visual rule: a preset that only sets a color or kelvin (no label, level,
         * mode, or off flag) renders as a circular swatch dot; consecutive swatches pack into a row.
         */
        val isSwatch: Boolean
            get() = label.isBlank() && level == null && mode == null && !off && (kelvin != null || rgb != null)
    }

    /** Readable meter bar/ring/series bound to any [Source] (AI limit, HA sensor, Battery, Web). */
    @Serializable
    @SerialName("meter")
    data class Meter(
        override val id: String,
        val source: Source,
        val label: String = "",
        val glyph: String? = null,
        val color: String? = null,
    ) : StackItem

    /** 1-level sub-container (Row, Column, or Grid) holding leaf items beside another item (e.g. controls beside a slider). */
    @Serializable
    @SerialName("group")
    data class Group(
        override val id: String,
        val axis: StackAxis = StackAxis.COLUMN,
        val items: List<StackItem> = emptyList(),
    ) : StackItem
}

/** Flattens 1-level [StackItem.Group]s into leaf items in visual order. */
fun List<StackItem>.flattenStackItems(): List<StackItem> = buildList {
    for (item in this@flattenStackItems) {
        if (item is StackItem.Group) addAll(item.items.filterNot { it is StackItem.Group })
        else add(item)
    }
}

/** The [Source] directly referenced by a leaf [StackItem], or null for [StackItem.Group] / untargeted preset. */
fun StackItem.itemSource(): Source? = when (this) {
    is StackItem.Slider -> source
    is StackItem.Button -> source
    is StackItem.Meter -> source
    is StackItem.Preset -> target
    is StackItem.Group -> null
}

/** Human-readable fallback title for any [StackItem]. */
fun StackItem.displayTitle(): String = when (this) {
    is StackItem.Slider -> label.ifBlank { source.defaultTitle() }
    is StackItem.Button -> label.ifBlank { source.defaultTitle() }
    is StackItem.Meter -> label.ifBlank { source.defaultTitle() }
    is StackItem.Preset -> label.ifBlank {
        when {
            off -> "Off"
            mode != null -> mode.replace('_', ' ').replaceFirstChar { it.uppercase() }
            level != null -> "${(level * 100f).toInt()}%"
            kelvin != null -> "${kelvin}K"
            rgb != null -> rgb
            else -> "Preset"
        }
    }
    is StackItem.Group -> "Group · ${axis.title}"
}

/** Rebinds any desktop-backed source(s) inside a [StackItem] to [desk]. */
fun StackItem.withDesktop(desk: String?): StackItem = when (this) {
    is StackItem.Slider -> copy(source = source.withDesktop(desk))
    is StackItem.Button -> copy(source = source.withDesktop(desk))
    is StackItem.Meter -> copy(source = source.withDesktop(desk))
    is StackItem.Preset -> copy(target = target?.withDesktop(desk))
    is StackItem.Group -> copy(items = items.map { it.withDesktop(desk) })
}

/** Finds an item by [id] at top level or inside a 1-level [StackItem.Group]. */
fun List<StackItem>.findStackItem(id: String): StackItem? {
    for (item in this) {
        if (item.id == id) return item
        if (item is StackItem.Group) item.items.find { it.id == id }?.let { return it }
    }
    return null
}

/** Updates an item by [id] at top level or inside a 1-level [StackItem.Group]. */
fun List<StackItem>.updateStackItem(id: String, transform: (StackItem) -> StackItem): List<StackItem> = map { item ->
    when {
        item.id == id -> transform(item)
        item is StackItem.Group -> item.copy(items = item.items.map { if (it.id == id) transform(it) else it })
        else -> item
    }
}

/** Removes an item by [id] at top level or inside a 1-level [StackItem.Group]. */
fun List<StackItem>.removeStackItem(id: String): List<StackItem> = mapNotNull { item ->
    when {
        item.id == id -> null
        item is StackItem.Group -> item.copy(items = item.items.filterNot { it.id == id })
        else -> item
    }
}

/** Adds [item] to top level (if [groupId] is null) or to a specific [StackItem.Group] (enforcing 1-level max depth). */
fun List<StackItem>.addStackItem(item: StackItem, groupId: String? = null): List<StackItem> {
    if (groupId == null) return this + item
    if (item is StackItem.Group) return this // max 1 level deep
    return map { cur ->
        if (cur is StackItem.Group && cur.id == groupId) cur.copy(items = cur.items + item) else cur
    }
}

/** Moves an item from index [from] to index [to] at top level or inside [groupId]. */
fun List<StackItem>.moveStackItem(from: Int, to: Int, groupId: String? = null): List<StackItem> {
    fun List<StackItem>.reorder(): List<StackItem> {
        if (from !in indices || to !in indices || from == to) return this
        val out = toMutableList()
        val moved = out.removeAt(from)
        out.add(to, moved)
        return out
    }
    return if (groupId == null) reorder()
    else map { cur -> if (cur is StackItem.Group && cur.id == groupId) cur.copy(items = cur.items.reorder()) else cur }
}

// --- Unified Actions -----------------------------------------------------------------------------

enum class MediaKey { PREVIOUS, PLAY_PAUSE, NEXT }

/** Unified actions dispatched through `WidgetEnv.act(widgetId, source, action)`. */
sealed interface SourceAction {
    data object Press : SourceAction
    data object Release : SourceAction
    data object Toggle : SourceAction
    data class SetOn(val on: Boolean) : SourceAction
    data class SetLevel(val fraction: Float) : SourceAction
    data class SetPreset(val preset: StackItem.Preset) : SourceAction
    data object IconTap : SourceAction
    data class Media(val key: MediaKey) : SourceAction
    data class Hold(val down: Boolean) : SourceAction
    data class Touch(val phase: Phase, val x: Float, val y: Float, val hit: String? = null) : SourceAction {
        enum class Phase { DOWN, MOVE, UP }
    }
    data class WebChip(val id: String) : SourceAction
    data object Edit : SourceAction
    data object ClearFailed : SourceAction
}

/** Approximates a display hex color "#RRGGBB" for a Kelvin color temperature (1800K..7000K). */
fun kelvinToHex(kelvin: Int): String {
    val k = kelvin.coerceIn(1800, 7000)
    // Smooth perceptual tint anchors for OLED dark cards (warm amber -> daylight white -> cool sky).
    val anchors = listOf(
        1800 to Triple(255, 138, 60),
        2200 to Triple(255, 166, 92),
        2700 to Triple(255, 198, 138),
        3400 to Triple(255, 224, 186),
        4000 to Triple(255, 241, 224),
        5000 to Triple(240, 245, 255),
        6000 to Triple(206, 228, 255),
        7000 to Triple(178, 212, 255),
    )
    for (i in 0 until anchors.lastIndex) {
        val (k0, c0) = anchors[i]
        val (k1, c1) = anchors[i + 1]
        if (k in k0..k1) {
            val t = (k - k0).toFloat() / (k1 - k0).toFloat()
            val r = (c0.first + (c1.first - c0.first) * t).toInt().coerceIn(0, 255)
            val g = (c0.second + (c1.second - c0.second) * t).toInt().coerceIn(0, 255)
            val b = (c0.third + (c1.third - c0.third) * t).toInt().coerceIn(0, 255)
            return "#" + listOf(r, g, b).joinToString("") { it.toString(16).padStart(2, '0').uppercase() }
        }
    }
    return "#FFF1E0"
}

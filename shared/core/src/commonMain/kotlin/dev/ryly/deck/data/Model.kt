package dev.ryly.deck.data

import kotlin.math.min

// The deck's model and layout rules, shared by the deck (app/) and the desktop editor (desktop/).
// The deck owns the layout; the desktop uses these to draw it and preview edits exactly as the deck
// will apply them. Storage stays on each side (the deck's DeckStore, shared prefs).

/** Wall-clock milliseconds. */
fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

enum class ThemeMode { DARK, LIGHT, AUTO }

/** Palette styles offered for preset colors (names match com.materialkolor.PaletteStyle). */
val PALETTE_STYLES = listOf("TonalSpot", "Vibrant", "Expressive", "Neutral")

/** Every style a look can store: [PALETTE_STYLES] plus Fidelity (Home's Bold, which keeps the chosen hue). */
val LOOK_STYLES = PALETTE_STYLES + "Fidelity"

/** Seed 0 follows the system (Material You); [SEED_WHITE] is the monochrome palette. */
const val SEED_SYSTEM = 0
const val SEED_WHITE = -1 // 0xFFFFFFFF

/** Seed colors used for both the app theme presets and widget colors. */
val COLOR_PRESETS: List<Int> = listOf(
    0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF7CB342, 0xFF43A047, 0xFF00897B, 0xFF00ACC1,
    0xFF1E88E5, 0xFF3949AB, 0xFF8E24AA, 0xFFD81B60, 0xFF6D4C41, 0xFF78909C,
).map { it.toInt() }

/** Colors of Home, or of a deck page that overrides them. */
data class Look(
    val seed: Int = SEED_SYSTEM,
    val style: String = "TonalSpot",
    val theme: ThemeMode = ThemeMode.DARK,
    val pureBlack: Boolean = false,
)


enum class Kind {
    SLIDER, BUTTON, TOGGLE, DISPLAY, MEDIA, LABEL,
    /** A fill bar with a value (read-only, or seekable when it has a value action). */
    PROGRESS,
    /** An image filling the widget. */
    PICTURE,
    /** Shapes and text its source draws (web/Drawing.kt), with tap areas. */
    DRAWING,
    /** A card combining a primary control (header toggle + optional slider) with quick action chips. */
    CONTROL,
}

internal const val ANY = 99

enum class WidgetType(
    /** Drawable name in shared/ui's resources (see ui.common.iconRes). */
    val icon: String,
    val title: String,
    val kind: Kind,
    val minW: Int, val minH: Int,
    val maxW: Int, val maxH: Int,
    val defW: Int, val defH: Int,
    /** Acts on a paired desktop (opts["src"] = its id) instead of this device. */
    val remote: Boolean = false,
    /**
     * State comes from an HTTP endpoint and actions are HTTP requests (opts, see web/WebConfig.kt;
     * what they show, web/ViewState.kt). Plugin widgets are these too, created from a plugin's manifest.
     */
    val web: Boolean = false,
    /** Home Assistant widgets: web widgets whose state and actions come from an HA entity (opts "entity"). */
    val ha: Boolean = false,
) {
    BRIGHTNESS("ic_brightness_high", "Brightness", Kind.SLIDER, 1, 2, 2, ANY, 1, 3),
    VOLUME("ic_volume_up", "Volume", Kind.SLIDER, 1, 2, 2, ANY, 1, 3),
    SCREEN_OFF("ic_bedtime", "Screen off", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    LAUNCHER("ic_home", "Home", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    POWER("ic_power_settings_new", "Power", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    APP("ic_apps", "App", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    MEDIA("ic_play_arrow", "Media", Kind.MEDIA, 1, 1, ANY, ANY, 2, 1),
    PLAY_PAUSE("ic_play_arrow", "Play / pause", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    MEDIA_NEXT("ic_skip_next", "Skip", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    MEDIA_PREV("ic_skip_previous", "Previous", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1),
    MEDIA_SCRUBBER("ic_play_arrow", "Playback", Kind.SLIDER, 2, 1, ANY, 2, 3, 1),
    CLOCK("ic_schedule", "Clock", Kind.DISPLAY, 1, 1, ANY, ANY, 2, 1),
    BATTERY("ic_battery_full", "Battery", Kind.PROGRESS, 1, 1, ANY, ANY, 1, 1),
    WIFI("ic_wifi", "Wi-Fi", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    BLUETOOTH("ic_bluetooth", "Bluetooth", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    DND("ic_do_not_disturb_on", "Do not disturb", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    /** The deck's own tap sounds (Settings.tapSounds), e.g. off while streaming. */
    TAP_SOUND("ic_touch_app", "Tap sounds", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1),
    /** Icon (optional) and text in one line, e.g. a page title. */
    TEXT("ic_g_title", "Text", Kind.LABEL, 1, 1, ANY, ANY, 3, 1),
    /** A big icon with optional text underneath. */
    ICON("ic_g_emoji_symbols", "Icon", Kind.LABEL, 1, 1, ANY, ANY, 1, 1),

    // Desktop actions (see link/DeckLink.kt and docs/desktop.md).
    PC_VOLUME("ic_volume_up", "Volume", Kind.SLIDER, 1, 2, 2, ANY, 1, 3, remote = true),
    PC_MIC("ic_g_mic", "Mic volume", Kind.SLIDER, 1, 2, 2, ANY, 1, 3, remote = true),
    PC_MUTE("ic_volume_off", "Mute", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_MIC_MUTE("ic_g_mic_off", "Mic mute", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_COMMAND("ic_g_terminal", "Command", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_KEYS("ic_g_keyboard", "Keystroke", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_MEDIA("ic_play_arrow", "Media", Kind.MEDIA, 1, 1, ANY, ANY, 2, 1, remote = true),
    PC_PLAY_PAUSE("ic_play_arrow", "Play / pause", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_NEXT("ic_skip_next", "Skip", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_PREV("ic_skip_previous", "Previous", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1, remote = true),
    PC_SCRUBBER("ic_play_arrow", "Playback", Kind.SLIDER, 2, 1, ANY, 2, 3, 1, remote = true),

    // OBS on a desktop (protocol/Obs.kt). opts: scene, source, input, meter, of.
    OBS_SCENE("ic_g_slideshow", "Scene", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    OBS_SOURCE("ic_visibility", "Source", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    OBS_VOLUME("ic_g_graphic_eq", "Mixer", Kind.SLIDER, 1, 2, 2, ANY, 1, 3, remote = true),
    OBS_STREAM("ic_g_sensors", "Stream", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    OBS_RECORD("ic_g_radio_button_checked", "Record", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),
    OBS_TIMER("ic_g_timer", "Duration", Kind.LABEL, 1, 1, ANY, ANY, 2, 1, remote = true),
    OBS_VCAM("ic_g_videocam", "Virtual camera", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, remote = true),

    /** AI subscription usage from a desktop's CLIProxyAPI hub (protocol/Ai.kt). opts: ai, win, acct, look. */
    AI_USAGE("ic_g_auto_awesome", "AI usage", Kind.PROGRESS, 1, 1, ANY, ANY, 2, 1, remote = true),
    /** Multiple AI usage limits in one card (stacked bars or multi-line graph). opts: items, show, look. */
    AI_MULTI("ic_g_auto_awesome", "AI overview", Kind.PROGRESS, 2, 1, ANY, ANY, 2, 2, remote = true),

    /** An image (uploaded, picked on the deck, or a URL such as a camera snapshot). opts: src, fit, poll. */
    PICTURE("ic_g_image", "Picture", Kind.PICTURE, 1, 1, ANY, ANY, 2, 2),

    // Web widgets: the view is fixed per type, everything else comes from the endpoint and opts.
    WEB_BUTTON("ic_g_link", "Button", Kind.BUTTON, 1, 1, ANY, ANY, 1, 1, web = true),
    WEB_TOGGLE("ic_g_mode_off_on", "Toggle", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, web = true),
    WEB_SLIDER("ic_tune", "Slider", Kind.SLIDER, 1, 1, ANY, ANY, 1, 3, web = true),
    WEB_PROGRESS("ic_g_hourglass_empty", "Progress", Kind.PROGRESS, 1, 1, ANY, ANY, 2, 1, web = true),
    WEB_TEXT("ic_g_text_fields", "Text", Kind.LABEL, 1, 1, ANY, ANY, 2, 1, web = true),
    WEB_DRAWING("ic_g_brush", "Drawing", Kind.DRAWING, 1, 1, ANY, ANY, 2, 2, web = true),

    // Home Assistant (web/HomeAssistant.kt): the deck knows what each entity's state means and how to act on it.
    HA_BUTTON("ic_g_mode_off_on", "Button", Kind.TOGGLE, 1, 1, ANY, ANY, 1, 1, web = true, ha = true),
    HA_SLIDER("ic_brightness_6", "Slider", Kind.SLIDER, 1, 1, ANY, ANY, 1, 3, web = true, ha = true),
    HA_METER("ic_g_thermostat", "Meter", Kind.PROGRESS, 1, 1, ANY, ANY, 2, 1, web = true, ha = true),
    HA_VALUE("ic_g_sensors", "Value", Kind.LABEL, 1, 1, ANY, ANY, 2, 1, web = true, ha = true),
    /** Control + quick action chips card for a Home Assistant entity (slider/toggle + presets/scenes). */
    HA_CONTROL("ic_tune", "Control", Kind.CONTROL, 2, 2, ANY, ANY, 3, 2, web = true, ha = true),
    ;

    val obs get() = name.startsWith("OBS_")
    val ai get() = this == AI_USAGE || this == AI_MULTI
    /** Multi-series progress card (stacked bars or multi-line graph). */
    val isMultiProgress get() = this == AI_MULTI
    /** Progress widgets that can be drawn as a graph of their value over time (opts "look" = "graph"). */
    val hasGraph get() = this == AI_USAGE || this == AI_MULTI || this == WEB_PROGRESS || this == HA_METER
    val isSlider get() = kind == Kind.SLIDER
    val isHorizontalSlider get() = this == MEDIA_SCRUBBER || this == PC_SCRUBBER
    /** Sliders that run along their longer side (web sliders can be either way). */
    fun horizontal(w: Int, h: Int) = isHorizontalSlider || ((this == WEB_SLIDER || this == HA_SLIDER) && w > h)
    val hasAbsoluteFormat get() = this == BRIGHTNESS || this == VOLUME
    val hasShape get() = kind == Kind.BUTTON || kind == Kind.TOGGLE
    val hasLabel get() = kind == Kind.BUTTON || kind == Kind.TOGGLE || kind == Kind.PROGRESS || kind == Kind.SLIDER || kind == Kind.CONTROL || this == ICON

    /** Widgets with an icon that can be hidden or swapped for another glyph. */
    val hasIcon get() = kind == Kind.BUTTON || kind == Kind.TOGGLE || kind == Kind.SLIDER || kind == Kind.LABEL || kind == Kind.PROGRESS || kind == Kind.CONTROL

    /** Sliders that have a built-in action when their icon is tapped (mute, play/pause, toggle). */
    val hasDefaultIconTap get() = this == VOLUME || this == PC_VOLUME || this == PC_MIC || this == OBS_VOLUME ||
        this == MEDIA_SCRUBBER || this == PC_SCRUBBER || this == HA_SLIDER

    /** Short description of what tapping the icon does, for the inspector. */
    val iconTapDescription: String get() = when (this) {
        VOLUME, PC_VOLUME, PC_MIC, OBS_VOLUME -> "Mute or unmute"
        MEDIA_SCRUBBER, PC_SCRUBBER -> "Play or pause"
        HA_SLIDER -> "Toggle on or off"
        else -> "Run icon action"
    }

    /** Default fill direction for Fill-style progress widgets. */
    val defaultFillDir: String get() = if (this == BATTERY) "up" else "right"

    /** Widgets with a color (pictures draw only their image). */
    val hasColor get() = kind != Kind.PICTURE

    /**
     * Single-color widgets offer a bright (dark on light), dim (light on dark) or flat (colored
     * content, no background) variant of each color.
     */
    val toned get() = kind == Kind.BUTTON || kind == Kind.LABEL || kind == Kind.DRAWING || kind == Kind.CONTROL || this == CLOCK

    /**
     * Compatible views that share the same underlying source/target, so the user can switch how a
     * widget is displayed in-place from the Inspector without deleting and re-adding it.
     */
    fun compatibleViews(): List<WidgetType> = when (this) {
        MEDIA, PLAY_PAUSE, MEDIA_SCRUBBER -> listOf(MEDIA, PLAY_PAUSE, MEDIA_SCRUBBER)
        PC_VOLUME, PC_MUTE -> listOf(PC_VOLUME, PC_MUTE)
        PC_MIC, PC_MIC_MUTE -> listOf(PC_MIC, PC_MIC_MUTE)
        PC_MEDIA, PC_PLAY_PAUSE, PC_SCRUBBER -> listOf(PC_MEDIA, PC_PLAY_PAUSE, PC_SCRUBBER)
        HA_BUTTON, HA_SLIDER, HA_METER, HA_VALUE, HA_CONTROL -> listOf(HA_BUTTON, HA_SLIDER, HA_METER, HA_VALUE, HA_CONTROL)
        WEB_BUTTON, WEB_TOGGLE, WEB_SLIDER, WEB_PROGRESS, WEB_TEXT -> listOf(WEB_BUTTON, WEB_TOGGLE, WEB_SLIDER, WEB_PROGRESS, WEB_TEXT)
        AI_USAGE, AI_MULTI -> listOf(AI_USAGE, AI_MULTI)
        else -> emptyList()
    }

    /** Short name used inside the Inspector's "Display as" view switcher. */
    fun viewTitle(): String = when (this) {
        MEDIA, PC_MEDIA -> "Controls"
        PLAY_PAUSE, PC_PLAY_PAUSE -> "Play / pause"
        MEDIA_SCRUBBER, PC_SCRUBBER -> "Scrubber"
        PC_VOLUME, PC_MIC -> "Slider"
        PC_MUTE, PC_MIC_MUTE -> "Mute"
        AI_USAGE -> "Single"
        AI_MULTI -> "Overview"
        else -> title
    }

}

/** Visual styles for progress widgets (stored in opts["look"]). */
enum class ProgressLook(val key: String, val title: String) {
    FILL("fill", "Fill"),
    BAR("bar", "Bar"),
    RING("ring", "Ring"),
    ARC("arc", "Arc"),
    GRAPH("graph", "Graph");

    /** Card-framed progress styles that support widget Tone (Bright, Dim, Flat). */
    val framed: Boolean get() = this == BAR || this == RING || this == ARC

    companion object {
        fun of(key: String?): ProgressLook = entries.firstOrNull { it.key == key?.lowercase() } ?: FILL
    }
}

/** Visual styles for slider widgets (stored in opts["look"]). */
enum class SliderLook(val key: String?, val title: String) {
    FILL(null, "Fill"),
    TRACK("track", "Track");

    companion object {
        fun of(key: String?): SliderLook = entries.firstOrNull { it.key == key?.lowercase() } ?: FILL
    }
}

const val LOCAL_SOURCE = "This deck"

/** Remote widgets: the paired desktop they act on. */
val Widget.src: String? get() = opts["src"]

/** Shapes offered for button widgets (index into ui.widgetShape). */
const val SHAPE_COUNT = 6

/** Material You roles a widget can use, plus plain white; anything else is a "#RRGGBB" preset seed. */
val ROLE_COLORS = listOf("primary", "secondary", "tertiary", "neutral", "white", "error")

/** Toned widgets' variants, stored in opts["tone"] (dim is the default, stored as no value). */
enum class Tone(val key: String?) {
    BRIGHT("bright"), DIM(null), FLAT("flat");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key } ?: DIM
    }
}

/** Recently removed widgets are forgotten after this long. */
const val PARKED_TTL_MS = 24L * 60 * 60 * 1000

/** Web widgets: no color of the widget's own, so the endpoint's (or primary) is used. */
const val AUTO_COLOR = ""

/** A new widget of [type] with the defaults both the deck and the desktop editor start from. */
fun newWidget(type: WidgetType, id: Long, page: Int) = Widget(
    id = id, type = type, page = page, x = 0, y = 0, w = type.defW, h = type.defH,
    color = when {
        type.web -> AUTO_COLOR
        type.kind == Kind.LABEL -> "white"
        type == WidgetType.OBS_RECORD -> "error"
        else -> "primary"
    },
    // Web widgets show the endpoint's label when it sends one; scenes and sources their name.
    showLabel = (type.web && type.kind != Kind.LABEL && type.kind != Kind.DRAWING) || type == WidgetType.OBS_SCENE || type == WidgetType.OBS_SOURCE || type.ai,
    opts = if (type.kind == Kind.LABEL && !type.web) mapOf("tone" to Tone.FLAT.key!!) else emptyMap(),
)

data class Widget(
    val id: Long,
    val type: WidgetType,
    val page: Int,
    val x: Int, val y: Int,
    val w: Int, val h: Int,
    val label: String = "",
    val color: String = "primary",
    val shape: Int = 0,
    val showLabel: Boolean = false,
    val opts: Map<String, String> = emptyMap(),
) {
    fun overlaps(o: Widget) =
        page == o.page && x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    val displayLabel: String get() = label.ifBlank { type.title }

    /** Toned widgets only: bright fill with dark content, dim container with light content, or flat. */
    val tone: Tone get() = Tone.of(opts["tone"])

    /**
     * Sets the tone. Web widgets store dim explicitly: no value there means "the endpoint's style",
     * and the user's choice must win over it.
     */
    fun withTone(t: Tone) = withOpt("tone", t.key ?: if (type.web) "dim" else null)

    /** Toggles only: shape while on (defaults to the off [shape]). */
    val shapeOn: Int get() = opts["shapeOn"]?.toIntOrNull()?.coerceIn(0, SHAPE_COUNT - 1) ?: shape

    private val iconOptIn get() = type == WidgetType.TEXT

    /** Icon visibility. Text's icon is opt-in ("icon" = "1"); everyone else's is opt-out ("icon" = "0"). */
    val showIcon: Boolean get() = if (iconOptIn) opts["icon"] == "1" else opts["icon"] != "0"
    fun withShowIcon(on: Boolean) = withOpt(
        "icon",
        when {
            iconOptIn -> if (on) "1" else null
            on -> null
            else -> "0"
        },
    )

    /** Small secondary icon in the bottom-right corner to distinguish sources (off by default). */
    val showBadge: Boolean get() = opts["badge"] == "1"
    fun withShowBadge(on: Boolean) = withOpt("badge", if (on) "1" else null)

    /** Sliders: show the value all the time, not just while touched. */
    val alwaysShowValue: Boolean get() = opts["value"] == "1"

    /** Sliders: show the raw value (backlight level, volume step) instead of a percentage. */
    val absoluteValue: Boolean get() = opts["fmt"] == "abs"

    /** Progress widgets: chosen visual style, clamped to Fill when Graph isn't supported. */
    fun progressLook(viewLook: String? = null): ProgressLook {
        if (type.isMultiProgress) {
            val look = ProgressLook.of(opt("look") ?: viewLook?.takeIf { type.web })
            return if (look == ProgressLook.GRAPH) ProgressLook.GRAPH else ProgressLook.BAR
        }
        val look = ProgressLook.of(opt("look") ?: viewLook?.takeIf { type.web })
        return if (look == ProgressLook.GRAPH && !type.hasGraph) ProgressLook.FILL else look
    }

    /** Sliders: Fill (chunky boxed slider) or Track (frameless expressive track slider). */
    val sliderLook: SliderLook get() = SliderLook.of(opt("look"))

    /** Whether this widget currently supports Tone (Bright, Dim, Flat). */
    fun supportsTone(viewLook: String? = null): Boolean =
        type.toned || type.isMultiProgress || (type.kind == Kind.PROGRESS && progressLook(viewLook).framed)

    /** Sliders: whether tapping the icon triggers its built-in or configured icon action. */
    val iconTapEnabled: Boolean get() = opts["iconTap"] != "0"
    fun withIconTap(on: Boolean) = withOpt("iconTap", if (on) null else "0")

    /**
     * Switches this widget to a compatible [target] view while preserving its source/target
     * bindings, color and label, and clamping size/position into the grid.
     */
    fun switchView(target: WidgetType, cols: Int, rows: Int): Widget {
        if (target == type) return this
        var nextOpts = opts
        if (target.kind != type.kind || target.isMultiProgress != type.isMultiProgress) {
            nextOpts = nextOpts - "look"
        }
        // Carry over AI limit selection between single and overview views.
        if (type == WidgetType.AI_USAGE && target == WidgetType.AI_MULTI) {
            if (nextOpts["items"].isNullOrBlank()) {
                val p = nextOpts["ai"]
                val win = nextOpts["win"]
                if (!p.isNullOrBlank() && !win.isNullOrBlank()) {
                    val acct = nextOpts["acct"].orEmpty()
                    val title = nextOpts["title"].orEmpty()
                    nextOpts = nextOpts + ("items" to "$p|$win|$acct|$title")
                }
            }
        } else if (type == WidgetType.AI_MULTI && target == WidgetType.AI_USAGE) {
            if (nextOpts["ai"].isNullOrBlank()) {
                val first = nextOpts["items"]?.lines()?.firstOrNull { it.isNotBlank() }?.split('|')
                if (first != null && first.size >= 2) {
                    nextOpts = nextOpts + mapOf("ai" to first[0], "win" to first[1]) +
                        (first.getOrNull(2)?.takeIf { it.isNotBlank() }?.let { mapOf("acct" to it) } ?: emptyMap()) +
                        (first.getOrNull(3)?.takeIf { it.isNotBlank() }?.let { mapOf("title" to it) } ?: emptyMap())
                }
            }
        }
        val newW = w.coerceIn(target.minW, min(target.maxW, cols))
        val newH = h.coerceIn(target.minH, min(target.maxH, rows))
        val newX = x.coerceIn(0, (cols - newW).coerceAtLeast(0))
        val newY = y.coerceIn(0, (rows - newH).coerceAtLeast(0))
        return copy(
            type = target,
            x = newX,
            y = newY,
            w = newW,
            h = newH,
            opts = nextOpts,
        )
    }

    /**
     * Resets appearance and content customizations back to the type's defaults while keeping
     * position, size, and source/target/action bindings intact.
     */
    fun resetAppearance(): Widget {
        val def = newWidget(type, id, page)
        val drop = setOf(
            "tone", "look", "dir", "wave", "glyph", "icon", "badge", "badgeGlyph",
            "shapeOn", "value", "fmt", "size", "align", "date", "ampm", "pace",
            "meter", "iconTap", "confirm",
        )
        return copy(
            label = if (type == WidgetType.TEXT) label else "",
            color = def.color,
            shape = def.shape,
            showLabel = def.showLabel,
            opts = (opts - drop) + def.opts,
        )
    }

    fun opt(key: String) = opts[key]
    fun withOpt(key: String, value: String?) = copy(opts = if (value == null) opts - key else opts + (key to value))
}

/** Per-page settings. [id] keeps a page's identity when pages move; [look] null = inherit the Home colors. */
data class PageInfo(val id: Long = newPageId(), val look: Look? = null)

private var lastPageId = 0L

/** Unique, increasing page ids (time based, so they stay unique across restarts). */
fun newPageId(): Long {
    lastPageId = maxOf(lastPageId + 1, nowMs())
    return lastPageId
}

/** The result of dropping a widget somewhere: the new layout and any widgets it had to set aside. */
data class Plan(val layout: DeckLayout, val parked: List<Widget>)

/**
 * The deck: its pages, grid size and widgets. [parked] holds widgets that were removed or set
 * aside to make room for another ("Recently removed"); they wait at the top of the Add widget
 * panel with their settings intact. [parkedAt] is when each was parked, so they can expire.
 */
data class DeckLayout(
    val pageInfo: List<PageInfo>,
    val cols: Int,
    val rows: Int,
    val widgets: List<Widget>,
    val parked: List<Widget> = emptyList(),
    val parkedAt: Map<Long, Long> = emptyMap(),
) {
    val pages: Int get() = pageInfo.size

    fun maxW(t: WidgetType) = min(t.maxW, cols)
    fun maxH(t: WidgetType) = min(t.maxH, rows)

    fun onPage(page: Int) = widgets.filter { it.page == page }

    /** True if [c] is inside the grid, respects its type limits, and overlaps nothing else. */
    fun fits(c: Widget): Boolean =
        c.inGrid() && c.sizeOk() && widgets.none { it.id != c.id && it.overlaps(c) }

    fun firstFree(page: Int, w: Int, h: Int, probe: Widget): Pair<Int, Int>? {
        for (y in 0..rows - h) for (x in 0..cols - w) {
            if (fits(probe.copy(page = page, x = x, y = y, w = w, h = h))) return x to y
        }
        return null
    }

    fun replace(w: Widget) = copy(widgets = widgets.map { if (it.id == w.id) w else it })

    /** Takes [list] off the deck and puts them first in Recently removed. */
    fun park(list: List<Widget>, now: Long = nowMs()): DeckLayout {
        if (list.isEmpty()) return this
        val ids = list.map { it.id }.toSet()
        return copy(
            widgets = widgets.filter { it.id !in ids },
            parked = list + parked.filter { it.id !in ids },
            parkedAt = parkedAt + list.associate { it.id to now },
        )
    }

    /** Takes [id] off the Recently removed list. */
    fun unpark(id: Long) = copy(parked = parked.filter { it.id != id }, parkedAt = parkedAt - id)

    /** Drops Recently removed widgets older than [PARKED_TTL_MS]. */
    fun pruned(now: Long = nowMs()): DeckLayout {
        val keep = parked.filter { now - (parkedAt[it.id] ?: now) < PARKED_TTL_MS }
        return if (keep.size == parked.size) this else copy(parked = keep, parkedAt = parkedAt.filterKeys { id -> keep.any { it.id == id } })
    }

    private fun Widget.inGrid() = page in 0 until pages && x >= 0 && y >= 0 && x + this.w <= cols && y + h <= rows
    private fun Widget.sizeOk() = this.w in type.minW..maxW(type) && h in type.minH..maxH(type)

    /** [placed] in the original order (new ones last), with [moved] taken off the parked list. */
    private fun rebuilt(placed: List<Widget>, moved: Widget, newlyParked: List<Widget> = emptyList()): DeckLayout {
        val byId = placed.associateBy { it.id }
        return copy(widgets = widgets.map { byId[it.id] ?: it } + placed.filter { p -> widgets.none { it.id == p.id } })
            .unpark(moved.id)
            .park(newlyParked)
    }

    /**
     * Puts [moved] at its new geometry (or adds it, if it's new or parked) and makes room for it,
     * trying in order: push the widgets it covers to the nearest free cells, swap them into the
     * spot [moved] came from, shrink widgets, and finally park whatever still doesn't fit.
     * Null only if [moved] itself can't be on the grid there.
     */
    fun place(moved: Widget): Plan? {
        if (!moved.inGrid() || !moved.sizeOk()) return null
        rearrange(moved)?.let { return Plan(it, emptyList()) }
        push(moved)?.let { return Plan(it, emptyList()) }
        swap(moved)?.let { return Plan(it, emptyList()) }
        return squeeze(moved)
    }

    /**
     * Finds a minimum-displacement full-size rearrangement on [moved]'s page using bounded A*
     * over conflicting widgets. Handles cascading pushes and swaps (e.g. a 1x1 swapping with a
     * 1x2 and its neighbor) without shrinking or teleporting unrelated widgets.
     */
    private fun rearrange(moved: Widget): DeckLayout? {
        if (cols * rows > 64) return null
        val page = moved.page
        val onPage = widgets.filter { it.page == page && it.id != moved.id }
        val movedMask = rectMask(moved.x, moved.y, moved.w, moved.h)
        val n = onPage.size
        val origMasks = LongArray(n) { i -> rectMask(onPage[i].x, onPage[i].y, onPage[i].w, onPage[i].h) }
        if ((0 until n).none { (origMasks[it] and movedMask) != 0L }) {
            return rebuilt(listOf(moved), moved)
        }

        val origin = widgets.find { it.id == moved.id }
        val originMask = if (origin != null && origin.page == page) rectMask(origin.x, origin.y, origin.w, origin.h) else 0L

        class State(
            val lockedWidgets: Long,
            val lockedMask: Long,
            val pos: IntArray, // y * cols + x for locked widgets; -1 if unmoved
            val g: Int,
            val f: Int,
        )

        // Binary min-heap ordered by f (tie-break by g).
        val heap = ArrayList<State>(64)
        fun pushHeap(s: State) {
            heap.add(s)
            var i = heap.size - 1
            while (i > 0) {
                val p = (i - 1) ushr 1
                val cur = heap[i]
                val par = heap[p]
                if (cur.f < par.f || (cur.f == par.f && cur.g < par.g)) {
                    heap[i] = par; heap[p] = cur; i = p
                } else break
            }
        }
        fun popHeap(): State {
            val top = heap[0]
            val last = heap.removeAt(heap.size - 1)
            if (heap.isNotEmpty()) {
                heap[0] = last
                var i = 0
                val sz = heap.size
                while (true) {
                    val l = (i shl 1) + 1
                    if (l >= sz) break
                    val r = l + 1
                    val c = if (r < sz && (heap[r].f < heap[l].f || (heap[r].f == heap[l].f && heap[r].g < heap[l].g))) r else l
                    if (heap[c].f < heap[i].f || (heap[c].f == heap[i].f && heap[c].g < heap[i].g)) {
                        val tmp = heap[i]; heap[i] = heap[c]; heap[c] = tmp; i = c
                    } else break
                }
            }
            return top
        }

        fun countConflicts(lockedWidgets: Long, lockedMask: Long): Int {
            var c = 0
            for (i in 0 until n) {
                if ((lockedWidgets and (1L shl i)) == 0L && (lockedMask and origMasks[i]) != 0L) c++
            }
            return c
        }

        val initConflicts = countConflicts(0L, movedMask)
        pushHeap(State(0L, movedMask, IntArray(n) { -1 }, 0, initConflicts * 12))
        val bestG = HashMap<Pair<Long, Long>, Int>(128)
        bestG[0L to movedMask] = 0

        var expanded = 0
        val maxStates = 500
        while (heap.isNotEmpty() && expanded < maxStates) {
            val cur = popHeap()
            val key = cur.lockedWidgets to cur.lockedMask
            if ((bestG[key] ?: Int.MAX_VALUE) < cur.g) continue
            expanded++

            // Pick the largest conflicting unlocked widget to place next.
            var pick = -1
            var pickArea = -1
            for (i in 0 until n) {
                if ((cur.lockedWidgets and (1L shl i)) == 0L && (cur.lockedMask and origMasks[i]) != 0L) {
                    val area = onPage[i].w * onPage[i].h
                    if (area > pickArea) { pick = i; pickArea = area }
                }
            }
            if (pick == -1) {
                val placed = buildList(n + 1) {
                    add(moved)
                    for (i in 0 until n) {
                        val p = cur.pos[i]
                        if (p >= 0) add(onPage[i].copy(x = p % cols, y = p / cols))
                    }
                }
                return rebuilt(placed, moved)
            }

            val o = onPage[pick]
            val nextLockedWidgets = cur.lockedWidgets or (1L shl pick)
            for (y in 0..rows - o.h) {
                for (x in 0..cols - o.w) {
                    val candMask = rectMask(x, y, o.w, o.h)
                    if ((cur.lockedMask and candMask) != 0L) continue
                    val d2 = dist2(x - o.x, y - o.y)
                    val originOverlap = (candMask and originMask).countOneBits().coerceAtMost(4)
                    val stepCost = d2 * 16 - originOverlap
                    val ng = cur.g + stepCost
                    val nextLockedMask = cur.lockedMask or candMask
                    val nKey = nextLockedWidgets to nextLockedMask
                    if (ng >= (bestG[nKey] ?: Int.MAX_VALUE)) continue
                    bestG[nKey] = ng
                    val nPos = cur.pos.copyOf()
                    nPos[pick] = y * cols + x
                    val nf = ng + countConflicts(nextLockedWidgets, nextLockedMask) * 12
                    pushHeap(State(nextLockedWidgets, nextLockedMask, nPos, ng, nf))
                }
            }
        }
        return null
    }

    private fun rectMask(x: Int, y: Int, w: Int, h: Int): Long {
        val rowBits = if (w == 64) -1L else (1L shl w) - 1L
        var m = 0L
        for (ry in y until y + h) m = m or (rowBits shl (ry * cols + x))
        return m
    }

    /** Pushes covered widgets to the nearest free cells on their page, at full size. */
    private fun push(moved: Widget): DeckLayout? {
        val others = widgets.filter { it.id != moved.id }
        val (hit, keep) = others.partition { it.overlaps(moved) }
        val placed = (keep + moved).toMutableList()
        // Closest to where the moved widget came from first, so swaps feel natural.
        val ref = widgets.find { it.id == moved.id } ?: moved
        for (o in hit.sortedBy { dist2(it.x - ref.x, it.y - ref.y) }) {
            placed += spot(o, placed, shrink = false) ?: return null
        }
        return rebuilt(placed, moved)
    }

    /** Moves the covered widgets, as a group, into the spot [moved] left. */
    private fun swap(moved: Widget): DeckLayout? {
        val origin = widgets.find { it.id == moved.id } ?: return null
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        if (hit.isEmpty()) return null
        val dx = origin.x - moved.x
        val dy = origin.y - moved.y
        val candidates = buildList {
            // Same relative arrangement, shifted into the old spot.
            add(hit.map { it.copy(page = origin.page, x = it.x + dx, y = it.y + dy) })
            // A single bigger widget: anchor it at the old spot's corner instead.
            if (hit.size == 1) {
                val o = hit[0]
                add(listOf(o.copy(page = origin.page, x = origin.x.coerceAtMost(cols - o.w), y = origin.y.coerceAtMost(rows - o.h))))
            }
        }
        for (moves in candidates) {
            val placed = keep + moved + moves
            val ok = moves.all { it.inGrid() } &&
                placed.indices.all { i -> (i + 1 until placed.size).none { j -> placed[i].overlaps(placed[j]) } }
            if (ok) return rebuilt(placed, moved)
        }
        return null
    }

    /** Shrinks the covered widgets, then the rest of the page, and parks what still doesn't fit. */
    private fun squeeze(moved: Widget): Plan {
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        val order = hit.sortedByDescending { it.w * it.h }

        // Pass 1: only the covered widgets give way (smaller if they must).
        run {
            val placed = (keep + moved).toMutableList()
            for (o in order) placed += spot(o, placed, shrink = true) ?: return@run
            return Plan(rebuilt(placed, moved), emptyList())
        }

        // Pass 2: everything else on the page shrinks to its minimum, the covered widgets go in,
        // then the shrunk ones grow back as far as the space allows.
        val page = moved.page
        val shrunk = keep.map { if (it.page == page) it.copy(w = it.type.minW, h = it.type.minH) else it }
        val placed = (shrunk + moved).toMutableList()
        val parkedNow = mutableListOf<Widget>()
        for (o in order) {
            val s = spot(o, placed, shrink = true)
            if (s != null) placed += s else parkedNow += o
        }
        val original = keep.associateBy { it.id }
        for (i in placed.indices) {
            val p = placed[i]
            val o = original[p.id] ?: continue
            if (p.page != page || (p.w == o.w && p.h == o.h)) continue
            placed[i] = regrow(p, o, placed) ?: p
        }
        return Plan(rebuilt(placed, moved, parkedNow), parkedNow)
    }

    /** Largest size up to [full]'s, anchored at [p]'s corner, that overlaps nothing in [placed]. */
    private fun regrow(p: Widget, full: Widget, placed: List<Widget>): Widget? {
        var best: Widget? = null
        for (h in p.h..full.h) for (w in p.w..full.w) {
            val c = p.copy(w = w, h = h)
            if (!c.inGrid() || placed.any { it.id != c.id && it.overlaps(c) }) continue
            if (best == null || w * h > best.w * best.h) best = c
        }
        return best
    }

    /**
     * Nearest free spot for [o] on its page among [placed]. With [shrink], smaller sizes down to
     * the type's minimum are allowed; the biggest size that fits wins, then the closest spot.
     */
    private fun spot(o: Widget, placed: List<Widget>, shrink: Boolean): Widget? {
        var best: Widget? = null
        var bestArea = -1
        var bestD = Int.MAX_VALUE
        val hs = if (shrink) (o.h.coerceAtMost(maxH(o.type)) downTo o.type.minH) else listOf(o.h)
        for (h in hs) {
            val ws = if (shrink) (o.w.coerceAtMost(maxW(o.type)) downTo o.type.minW) else listOf(o.w)
            for (w in ws) {
                val area = w * h
                if (area < bestArea) continue
                for (y in 0..rows - h) for (x in 0..cols - w) {
                    val c = o.copy(x = x, y = y, w = w, h = h)
                    if (placed.any { it.overlaps(c) }) continue
                    val d = dist2(x - o.x, y - o.y)
                    if (area > bestArea || d < bestD) { best = c; bestArea = area; bestD = d }
                }
            }
        }
        return best
    }

    private fun dist2(dx: Int, dy: Int) = dx * dx + dy * dy

    /** Re-lays every widget onto a new grid size, keeping positions where possible and adding pages if needed. */
    fun withGrid(c: Int, r: Int): DeckLayout {
        var out = copy(cols = c, rows = r, widgets = emptyList())
        for (w in widgets.sortedWith(compareBy({ it.page }, { it.y }, { it.x }))) {
            val sized = w.copy(
                w = w.w.coerceIn(w.type.minW, out.maxW(w.type)),
                h = w.h.coerceIn(w.type.minH, out.maxH(w.type)),
            )
            var placed = sized.takeIf { out.fits(it) }
            var page = 0
            while (placed == null) {
                if (page >= out.pages) out = out.copy(pageInfo = out.pageInfo + PageInfo())
                out.firstFree(page, sized.w, sized.h, sized)?.let { (x, y) -> placed = sized.copy(page = page, x = x, y = y) }
                page++
            }
            out = out.copy(widgets = out.widgets + placed!!)
        }
        return out.copy(parked = parked.map { it.copy(w = it.w.coerceIn(it.type.minW, out.maxW(it.type)), h = it.h.coerceIn(it.type.minH, out.maxH(it.type))) })
    }

    companion object {
        /** The grid sizes Deck mode allows, everywhere it can be changed. */
        val COLS = 2..12
        val ROWS = 2..8

        val DEFAULT = DeckLayout(
            // Pure black monochrome: the deck sits on all day, on an OLED.
            pageInfo = listOf(PageInfo(look = Look(seed = SEED_WHITE, theme = ThemeMode.DARK, pureBlack = true))), cols = 6, rows = 3,
            widgets = listOf(
                Widget(1, WidgetType.BRIGHTNESS, 0, 0, 0, 1, 3),
                Widget(2, WidgetType.VOLUME, 0, 1, 0, 1, 3, color = "secondary"),
                Widget(3, WidgetType.SCREEN_OFF, 0, 2, 0, 2, 2, color = "tertiary", shape = 2),
                Widget(4, WidgetType.LAUNCHER, 0, 2, 2, 2, 1, color = "neutral"),
                Widget(5, WidgetType.CLOCK, 0, 4, 0, 2, 1, color = "neutral"),
                Widget(6, WidgetType.MEDIA, 0, 4, 1, 2, 1, color = "primary"),
                Widget(7, WidgetType.BATTERY, 0, 4, 2, 1, 1, color = "neutral"),
                Widget(8, WidgetType.POWER, 0, 5, 2, 1, 1, color = "error", shape = 1),
            ),
        )

        /**
         * A fresh install's layout on a [cols] × [rows] grid: [DEFAULT] without its Power widget,
         * spread onto it, plus a centered [hint] Text widget in the free cell nearest the bottom
         * right, 2 × 1 when the cell to its left is free too. A grid with no free cell on the first page gives
         * up the Battery widget for it. Without [home] (Deck used without its Home screen), the
         * Home widget is left out.
         */
        fun starter(cols: Int, rows: Int, hint: String, home: Boolean = true): DeckLayout {
            val drop = setOfNotNull(WidgetType.POWER, WidgetType.LAUNCHER.takeIf { !home })
            val l = DEFAULT.copy(widgets = DEFAULT.widgets.filter { it.type !in drop }).withGrid(cols, rows)
            val probe = Widget(9, WidgetType.TEXT, 0, 0, 0, 1, 1, label = hint, color = "neutral", opts = mapOf("align" to "center"))
            val cell = (rows - 1 downTo 0).firstNotNullOfOrNull { y ->
                (cols - 1 downTo 0).firstOrNull { x -> l.fits(probe.copy(x = x, y = y)) }?.let { probe.copy(x = it, y = y) }
            }
            val free = cell?.let { c -> c.copy(x = c.x - 1, w = 2).takeIf { c.x > 0 && l.fits(it) } ?: c }
            if (free != null) return l.copy(widgets = l.widgets + free)
            val battery = l.widgets.firstOrNull { it.type == WidgetType.BATTERY && it.page == 0 } ?: return l
            return l.copy(widgets = l.widgets.map { if (it.id == battery.id) probe.copy(x = it.x, y = it.y) else it })
        }
    }
}


package dev.ryly.deck.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.min

// The deck's v2 widget model and layout rules, shared by the deck (app/) and the desktop editor (desktop/).
// Widget = Geometry + Visual(Source / Items) + WidgetLook.

/** Wall-clock milliseconds. */
fun nowMs(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

@Serializable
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
@Serializable
data class Look(
    val seed: Int = SEED_SYSTEM,
    val style: String = "TonalSpot",
    val theme: ThemeMode = ThemeMode.DARK,
    val pureBlack: Boolean = false,
)

internal const val ANY = 99
const val LOCAL_SOURCE = "This deck"

/** Shapes offered for button and toggle widgets (index into ui.widgetShape). */
const val SHAPE_COUNT = 6

/** Material You roles a widget can use, plus plain white; anything else is a "#RRGGBB" preset seed. */
val ROLE_COLORS = listOf("primary", "secondary", "tertiary", "neutral", "white", "error")

/** Recently removed widgets are forgotten after this long. */
const val PARKED_TTL_MS = 24L * 60 * 60 * 1000

/** Web / HA widgets: no color of the widget's own, so the source's (or primary) is used. */
const val AUTO_COLOR = ""

/** Toned widgets' variants (dim is the default). */
@Serializable
enum class Tone(val key: String?, val title: String) {
    @SerialName("bright") BRIGHT("bright", "Bright"),
    @SerialName("dim") DIM(null, "Dim"),
    @SerialName("flat") FLAT("flat", "Flat");

    companion object {
        fun of(key: String?) = entries.firstOrNull { it.key == key?.lowercase() } ?: DIM
    }
}

/** Visual styles for single meter/progress widgets. */
@Serializable
enum class ProgressLook(val key: String, val title: String) {
    @SerialName("fill") FILL("fill", "Fill"),
    @SerialName("bar") BAR("bar", "Bar"),
    @SerialName("ring") RING("ring", "Ring"),
    @SerialName("arc") ARC("arc", "Arc"),
    @SerialName("graph") GRAPH("graph", "Graph");

    /** Card-framed progress styles that support widget Tone (Bright, Dim, Flat). */
    val framed: Boolean get() = this == BAR || this == RING || this == ARC

    companion object {
        fun of(key: String?): ProgressLook = entries.firstOrNull { it.key == key?.lowercase() } ?: FILL
    }
}

/** Visual styles for slider widgets. */
@Serializable
enum class SliderLook(val key: String?, val title: String) {
    @SerialName("fill") FILL(null, "Fill"),
    @SerialName("track") TRACK("track", "Track");

    companion object {
        fun of(key: String?): SliderLook = entries.firstOrNull { it.key == key?.lowercase() } ?: FILL
    }
}

@Serializable
enum class FillDir(val key: String, val title: String) {
    @SerialName("auto") AUTO("auto", "Auto"),
    @SerialName("up") UP("up", "Up"),
    @SerialName("down") DOWN("down", "Down"),
    @SerialName("right") RIGHT("right", "Right"),
    @SerialName("left") LEFT("left", "Left"),
}

@Serializable
enum class TextSize(val title: String) {
    @SerialName("s") SMALL("Small"),
    @SerialName("m") MEDIUM("Medium"),
    @SerialName("l") LARGE("Large"),
}

@Serializable
enum class TextAlignMode(val title: String) {
    @SerialName("start") START("Left"),
    @SerialName("center") CENTER("Center"),
}

@Serializable
enum class PictureFit(val title: String) {
    @SerialName("crop") CROP("Fill"),
    @SerialName("fit") FIT("Fit"),
}

@Serializable
enum class IconTapMode(val title: String) {
    @SerialName("auto") AUTO("Auto"),
    @SerialName("off") OFF("Off"),
}

@Serializable
enum class PanelArrange(val title: String) {
    @SerialName("auto") AUTO("Auto"),
    @SerialName("side") SIDE("Side"),
    @SerialName("below") BELOW("Below"),
}

@Serializable
enum class MetersStyle(val title: String) {
    @SerialName("bars") BARS("Bars"),
    @SerialName("rings") RINGS("Rings"),
    @SerialName("graph") GRAPH("Graph"),
}

/** High-level visual family for `Display as` switching and Inspector labels. */
enum class VisualKind(val title: String) {
    BUTTON("Button"),
    TOGGLE("Toggle"),
    SLIDER("Slider"),
    METER("Meter"),
    VALUE("Value"),
    MEDIA("Controls"),
    PICTURE("Picture"),
    DRAWING("Drawing"),
    CLOCK("Clock"),
    TEXT("Text"),
    ICON("Icon"),
    PANEL("Panel"),
    METERS("Meters"),
}

/** A visual bound to a single primary [Source]. */
sealed interface SingleVisual : Visual {
    val source: Source
}

/**
 * How a widget draws and interacts, independent of which integration provides its [Source].
 */
@Serializable
sealed interface Visual {
    @Serializable
    @SerialName("button")
    data class Button(
        override val source: Source,
        val confirm: Boolean? = null,
    ) : SingleVisual

    @Serializable
    @SerialName("toggle")
    data class Toggle(
        override val source: Source,
        val shapeOn: Int? = null,
        val confirm: Boolean? = null,
    ) : SingleVisual

    @Serializable
    @SerialName("slider")
    data class Slider(
        override val source: Source,
        val style: SliderLook = SliderLook.FILL,
        val alwaysShowValue: Boolean = false,
        val absoluteValue: Boolean = false,
        val iconTap: IconTapMode = IconTapMode.AUTO,
        val showMeter: Boolean = true,
    ) : SingleVisual

    @Serializable
    @SerialName("meter")
    data class Meter(
        override val source: Source,
        val style: ProgressLook = ProgressLook.FILL,
        val fillDir: FillDir = FillDir.AUTO,
        val wave: Boolean = false,
        val showPace: Boolean = true,
    ) : SingleVisual

    @Serializable
    @SerialName("value")
    data class Value(
        override val source: Source,
        val size: TextSize = TextSize.MEDIUM,
        val align: TextAlignMode = TextAlignMode.START,
    ) : SingleVisual

    @Serializable
    @SerialName("media")
    data class Media(
        override val source: Source,
    ) : SingleVisual

    @Serializable
    @SerialName("picture")
    data class Picture(
        override val source: Source.Picture,
        val fit: PictureFit = PictureFit.CROP,
    ) : SingleVisual

    @Serializable
    @SerialName("drawing")
    data class Drawing(
        override val source: Source.Web,
    ) : SingleVisual

    @Serializable
    @SerialName("clock")
    data class Clock(
        val showDate: Boolean = false,
        val showAmPm: Boolean = false,
    ) : Visual

    @Serializable
    @SerialName("text")
    data class Text(
        val text: String = "Text",
        val size: TextSize = TextSize.MEDIUM,
        val align: TextAlignMode = TextAlignMode.START,
    ) : Visual

    @Serializable
    @SerialName("icon")
    data object Icon : Visual

    /**
     * Curated control + quick items card: one optional primary control ([main], drawn as a
     * vertical Side slider when h >= 2 or horizontal Strip when h == 1) alongside concrete,
     * editable [items] ([Item.Preset] swatches/pills and [Item.Slot] live bindings).
     */
    @Serializable
    @SerialName("panel")
    data class Panel(
        val main: Source? = null,
        val mainStyle: SliderLook = SliderLook.TRACK,
        val items: List<Item> = emptyList(),
        val arrange: PanelArrange = PanelArrange.AUTO,
        val alwaysShowValue: Boolean = true,
    ) : Visual

    /**
     * Curated multi-source meter card combining any readable [items] (AI limits, HA sensors,
     * battery, web endpoints, or mixed sources) as stacked bars, rings, or a multi-line graph.
     */
    @Serializable
    @SerialName("meters")
    data class Meters(
        val items: List<Item.Slot> = emptyList(),
        val style: MetersStyle = MetersStyle.BARS,
        val showPace: Boolean = true,
    ) : Visual
}

val Visual.kind: VisualKind
    get() = when (this) {
        is Visual.Button -> VisualKind.BUTTON
        is Visual.Toggle -> VisualKind.TOGGLE
        is Visual.Slider -> VisualKind.SLIDER
        is Visual.Meter -> VisualKind.METER
        is Visual.Value -> VisualKind.VALUE
        is Visual.Media -> VisualKind.MEDIA
        is Visual.Picture -> VisualKind.PICTURE
        is Visual.Drawing -> VisualKind.DRAWING
        is Visual.Clock -> VisualKind.CLOCK
        is Visual.Text -> VisualKind.TEXT
        Visual.Icon -> VisualKind.ICON
        is Visual.Panel -> VisualKind.PANEL
        is Visual.Meters -> VisualKind.METERS
    }

val Visual.primarySource: Source?
    get() = when (this) {
        is SingleVisual -> source
        is Visual.Panel -> main
        is Visual.Meters -> items.firstOrNull()?.source
        is Visual.Clock, is Visual.Text, Visual.Icon -> null
    }

/** Every [Source] referenced by this visual (main source + composite slots + preset targets). */
fun Visual.allSources(): List<Source> = when (this) {
    is SingleVisual -> listOf(source)
    is Visual.Panel -> buildList {
        main?.let(::add)
        items.forEach { item ->
            when (item) {
                is Item.Slot -> add(item.source)
                is Item.Preset -> item.target?.let(::add)
            }
        }
    }
    is Visual.Meters -> items.map { it.source }
    is Visual.Clock, is Visual.Text, Visual.Icon -> emptyList()
}

/** Replaces the primary source on single-source visuals or [Visual.Panel.main]. */
fun Visual.withPrimarySource(source: Source): Visual = when (this) {
    is Visual.Button -> copy(source = source)
    is Visual.Toggle -> copy(source = source)
    is Visual.Slider -> copy(source = source)
    is Visual.Meter -> copy(source = source)
    is Visual.Value -> copy(source = source)
    is Visual.Media -> copy(source = source)
    is Visual.Picture -> if (source is Source.Picture) copy(source = source) else this
    is Visual.Drawing -> if (source is Source.Web) copy(source = source) else this
    is Visual.Panel -> copy(main = source)
    is Visual.Meters -> copy(
        items = if (items.isEmpty()) listOf(Item.Slot("s:0", source))
        else listOf(items.first().copy(source = source)) + items.drop(1),
    )
    is Visual.Clock, is Visual.Text, Visual.Icon -> this
}

/** Rebinds any desktop-backed source(s) to [desk]. */
fun Visual.withDesktop(desk: String?): Visual = when (this) {
    is Visual.Button -> copy(source = source.withDesktop(desk))
    is Visual.Toggle -> copy(source = source.withDesktop(desk))
    is Visual.Slider -> copy(source = source.withDesktop(desk))
    is Visual.Meter -> copy(source = source.withDesktop(desk))
    is Visual.Value -> copy(source = source.withDesktop(desk))
    is Visual.Media -> copy(source = source.withDesktop(desk))
    is Visual.Panel -> copy(
        main = main?.withDesktop(desk),
        items = items.map {
            when (it) {
                is Item.Slot -> it.copy(source = it.source.withDesktop(desk))
                is Item.Preset -> it.copy(target = it.target?.withDesktop(desk))
            }
        },
    )
    is Visual.Meters -> copy(items = items.map { it.copy(source = it.source.withDesktop(desk)) })
    is Visual.Picture, is Visual.Drawing, is Visual.Clock, is Visual.Text, Visual.Icon -> this
}

// --- Size bounds per Visual ----------------------------------------------------------------------

val Visual.minW: Int
    get() = when (this) {
        is Visual.Slider -> if (source.staticCaps().horizontalSlider) 2 else 1
        is Visual.Panel -> 2
        is Visual.Meters -> 2
        else -> 1
    }

val Visual.minH: Int
    get() = when (this) {
        is Visual.Slider -> when {
            source.staticCaps().horizontalSlider -> 1
            source is Source.Ha || source is Source.Web -> 1
            else -> 2
        }
        else -> 1
    }

val Visual.maxW: Int
    get() = when (this) {
        is Visual.Slider -> when {
            source.staticCaps().horizontalSlider -> ANY
            source is Source.Ha || source is Source.Web -> ANY
            else -> 2
        }
        else -> ANY
    }

val Visual.maxH: Int
    get() = when (this) {
        is Visual.Slider -> if (source.staticCaps().horizontalSlider) 2 else ANY
        else -> ANY
    }

val Visual.defW: Int
    get() = when (this) {
        is Visual.Slider -> if (source.staticCaps().horizontalSlider) 3 else 1
        is Visual.Meter -> if (source is Source.Deck && source.what == DeckControl.BATTERY) 1 else 2
        is Visual.Value -> 2
        is Visual.Media -> 2
        is Visual.Picture -> 2
        is Visual.Drawing -> 2
        is Visual.Clock -> 2
        is Visual.Text -> 3
        is Visual.Panel -> 3
        is Visual.Meters -> 2
        else -> 1
    }

val Visual.defH: Int
    get() = when (this) {
        is Visual.Slider -> if (source.staticCaps().horizontalSlider) 1 else 3
        is Visual.Picture -> 2
        is Visual.Drawing -> 2
        is Visual.Panel -> 2
        is Visual.Meters -> 2
        else -> 1
    }

/** True if this slider runs horizontally at grid size [w] × [h]. */
fun Visual.Slider.isHorizontal(w: Int, h: Int): Boolean =
    source.staticCaps().horizontalSlider || ((source is Source.Ha || source is Source.Web) && w > h)

val Visual.hasShape: Boolean
    get() = this is Visual.Button || this is Visual.Toggle

val Visual.hasLabel: Boolean
    get() = when (this) {
        is Visual.Button, is Visual.Toggle, is Visual.Slider, is Visual.Meter,
        Visual.Icon, is Visual.Panel, is Visual.Meters -> true
        else -> false
    }

val Visual.hasIcon: Boolean
    get() = when (this) {
        is Visual.Button, is Visual.Toggle, is Visual.Slider, is Visual.Meter,
        is Visual.Value, is Visual.Text, Visual.Icon, is Visual.Panel -> true
        else -> false
    }

val Visual.hasColor: Boolean
    get() = this !is Visual.Picture

/** Effective progress style for [Visual.Meter], respecting graph capability and source default. */
fun Visual.Meter.effectiveStyle(sourceLook: ProgressLook? = null): ProgressLook {
    val raw = if (style == ProgressLook.FILL && source is Source.Web && sourceLook != null) sourceLook else style
    return if (raw == ProgressLook.GRAPH && !source.staticCaps().history) ProgressLook.FILL else raw
}

/** Effective fill direction for Fill-style [Visual.Meter]. */
fun Visual.Meter.effectiveFillDir(sourceDir: FillDir? = null): FillDir = when {
    fillDir != FillDir.AUTO -> fillDir
    sourceDir != null && sourceDir != FillDir.AUTO -> sourceDir
    source is Source.Deck && source.what == DeckControl.BATTERY -> FillDir.UP
    else -> FillDir.RIGHT
}

/** Whether this visual supports widget Tone (Bright, Dim, Flat). */
fun Visual.supportsTone(sourceLook: ProgressLook? = null): Boolean = when (this) {
    is Visual.Button, is Visual.Value, is Visual.Text, Visual.Icon,
    is Visual.Drawing, is Visual.Clock, is Visual.Panel, is Visual.Meters -> true
    is Visual.Meter -> effectiveStyle(sourceLook).framed
    is Visual.Slider -> style == SliderLook.TRACK
    is Visual.Toggle, is Visual.Media, is Visual.Picture -> false
}

/** Whether taps on this visual can require a second-tap confirmation. */
val Visual.canConfirm: Boolean
    get() = when (this) {
        is Visual.Button -> source.staticCaps().canConfirm
        is Visual.Toggle -> source.staticCaps().canConfirm
        else -> false
    }

/** Human-readable fallback title for any [Visual]. */
fun Visual.defaultTitle(): String = when (this) {
    is Visual.Clock -> "Clock"
    is Visual.Text -> text.ifBlank { "Text" }
    Visual.Icon -> "Icon"
    is Visual.Panel -> main?.defaultTitle() ?: "Panel"
    is Visual.Meters -> if (items.size == 1) items.first().source.defaultTitle() else "Meters"
    is Visual.Toggle -> when (val s = source) {
        is Source.Desktop -> when (s.what) {
            DesktopControl.VOLUME -> "Mute"
            DesktopControl.MIC -> "Mic mute"
            DesktopControl.MEDIA -> "Play / pause"
            else -> s.defaultTitle()
        }
        is Source.Deck -> if (s.what == DeckControl.MEDIA) "Play / pause" else s.defaultTitle()
        else -> s.defaultTitle()
    }
    is Visual.Slider -> when (val s = source) {
        is Source.Deck -> if (s.what == DeckControl.MEDIA) "Playback" else s.defaultTitle()
        is Source.Desktop -> if (s.what == DesktopControl.MEDIA) "Playback" else s.defaultTitle()
        else -> s.defaultTitle()
    }
    is SingleVisual -> source.defaultTitle()
}

/** Short title used inside the Inspector's `Display as` view switcher for [target] on [source]. */
fun viewSwitchTitle(source: Source?, target: VisualKind): String = when (target) {
    VisualKind.TOGGLE -> when (source) {
        is Source.Desktop -> when (source.what) {
            DesktopControl.VOLUME, DesktopControl.MIC -> "Mute"
            DesktopControl.MEDIA -> "Play / pause"
            else -> "Toggle"
        }
        is Source.Deck -> if (source.what == DeckControl.MEDIA) "Play / pause" else "Toggle"
        is Source.Obs -> if (source.what == ObsControl.INPUT) "Mute" else "Toggle"
        is Source.Ha -> "Button"
        else -> "Toggle"
    }
    VisualKind.SLIDER -> when (source) {
        is Source.Deck -> if (source.what == DeckControl.MEDIA) "Scrubber" else "Slider"
        is Source.Desktop -> if (source.what == DesktopControl.MEDIA) "Scrubber" else "Slider"
        else -> "Slider"
    }
    VisualKind.METER -> if (source is Source.Ai) "Single" else "Meter"
    VisualKind.METERS -> if (source is Source.Ai) "Overview" else "Meters"
    else -> target.title
}

// --- Widget Look & Widget ------------------------------------------------------------------------

/** User-owned visual customization that always wins over source defaults once set. */
@Serializable
data class WidgetLook(
    val label: String = "",
    val showLabel: Boolean = false,
    /** Custom glyph key ("lightbulb", "ic_home", etc.), or null for default. */
    val glyph: String? = null,
    val showIcon: Boolean = true,
    /** Material You role ("primary"…), "white", "#RRGGBB", or [AUTO_COLOR] (""). */
    val color: String = "primary",
    /** Null = default (Dim for built-ins, or source's style for web widgets). */
    val tone: Tone? = null,
    val shape: Int = 0,
    val showBadge: Boolean = false,
    val badgeGlyph: String? = null,
)

@Serializable
data class Widget(
    val id: Long,
    val page: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val visual: Visual,
    val look: WidgetLook = WidgetLook(),
) {
    fun overlaps(o: Widget) =
        page == o.page && x < o.x + o.w && o.x < x + w && y < o.y + o.h && o.y < y + h

    val displayLabel: String get() = look.label.ifBlank { visual.defaultTitle() }
    val tone: Tone get() = look.tone ?: Tone.DIM
    val desktopId: String? get() = visual.primarySource?.desktopId

    fun sources(): List<Source> = visual.allSources()

    /** Effective confirmation behavior (Power always confirms; otherwise user override, else source). */
    fun confirms(sourceConfirm: Boolean?): Boolean {
        val src = visual.primarySource
        if (src is Source.Deck && src.what == DeckControl.POWER) return true
        val user = when (visual) {
            is Visual.Button -> visual.confirm
            is Visual.Toggle -> visual.confirm
            else -> null
        }
        return user ?: sourceConfirm ?: false
    }

    /**
     * Compatible [VisualKind]s for this widget's primary source, derived purely from [Caps].
     * Returns empty if switching doesn't apply.
     */
    fun compatibleVisuals(runtimeCaps: Caps? = null): List<VisualKind> {
        val src = visual.primarySource ?: return emptyList()
        val caps = runtimeCaps ?: src.staticCaps()
        return buildList {
            if (caps.media) add(VisualKind.MEDIA)
            if (caps.press && (caps.toggle == null || src is Source.Web)) add(VisualKind.BUTTON)
            if (caps.toggle != null) add(VisualKind.TOGGLE)
            if (caps.level) add(VisualKind.SLIDER)
            if (caps.meter) add(VisualKind.METER)
            if (caps.value) add(VisualKind.VALUE)
            if (caps.drawing) add(VisualKind.DRAWING)
            val panelable = (src is Source.Ha && (caps.level || caps.toggle != null || caps.press)) ||
                (src is Source.Desktop && (src.what == DesktopControl.VOLUME || src.what == DesktopControl.MIC)) ||
                (src is Source.Obs && src.what == ObsControl.INPUT) ||
                src is Source.Web
            if (panelable) add(VisualKind.PANEL)
            if (caps.meter) add(VisualKind.METERS)
            if (visual.kind !in this) add(visual.kind)
        }.takeIf { it.size > 1 }.orEmpty()
    }

    /**
     * Generic in-place view switch (`Display as`): converts between any compatible single visual
     * and curated composite ([Visual.Panel], [Visual.Meters]) while keeping source, color, label,
     * and clamping grid bounds safely.
     */
    fun switchVisual(target: VisualKind, cols: Int, rows: Int): Widget {
        if (visual.kind == target) return this
        val src = visual.primarySource ?: return this
        val nextVisual: Visual = when (target) {
            VisualKind.BUTTON -> Visual.Button(src)
            VisualKind.TOGGLE -> Visual.Toggle(src)
            VisualKind.SLIDER -> Visual.Slider(
                source = src,
                style = if (visual is Visual.Panel) visual.mainStyle else SliderLook.TRACK,
                alwaysShowValue = (visual as? Visual.Panel)?.alwaysShowValue ?: false,
            )
            VisualKind.METER -> Visual.Meter(src)
            VisualKind.VALUE -> Visual.Value(src)
            VisualKind.MEDIA -> Visual.Media(src)
            VisualKind.DRAWING -> if (src is Source.Web) Visual.Drawing(src) else return this
            VisualKind.PANEL -> Visual.Panel(
                main = src,
                mainStyle = (visual as? Visual.Slider)?.style ?: SliderLook.TRACK,
                items = emptyList(),
            )
            VisualKind.METERS -> {
                val initial = if (visual is Visual.Meters) visual.items else listOf(Item.Slot("s:0", src))
                Visual.Meters(items = initial)
            }
            else -> return this
        }
        val newW = w.coerceIn(nextVisual.minW, min(nextVisual.maxW, cols))
        val newH = h.coerceIn(nextVisual.minH, min(nextVisual.maxH, rows))
        val newX = x.coerceIn(0, (cols - newW).coerceAtLeast(0))
        val newY = y.coerceIn(0, (rows - newH).coerceAtLeast(0))
        val nextShowLabel = when (target) {
            VisualKind.PANEL, VisualKind.METERS, VisualKind.METER -> true
            else -> look.showLabel
        }
        return copy(
            x = newX,
            y = newY,
            w = newW,
            h = newH,
            visual = nextVisual,
            look = look.copy(showLabel = nextShowLabel),
        )
    }

    /** Resets look and visual style options back to defaults while keeping geometry, source & items. */
    fun resetAppearance(): Widget {
        val src = visual.primarySource
        val defColor = when {
            src?.isWebLike == true -> AUTO_COLOR
            visual is Visual.Text || visual is Visual.Value || visual is Visual.Icon -> "white"
            src is Source.Obs && src.what == ObsControl.RECORD -> "error"
            else -> "primary"
        }
        val defShowLabel = when {
            visual is Visual.Panel || visual is Visual.Meters -> true
            src is Source.Ha || src is Source.Web -> visual !is Visual.Value && visual !is Visual.Drawing
            src is Source.Obs -> src.what == ObsControl.SCENE || src.what == ObsControl.SOURCE
            src is Source.Ai -> true
            else -> false
        }
        val defShowIcon = visual !is Visual.Text
        val defTone = if (visual is Visual.Text || visual is Visual.Icon || (visual is Visual.Value && src?.isWebLike != true)) Tone.FLAT else null
        val cleanVisual = when (visual) {
            is Visual.Button -> visual.copy(confirm = null)
            is Visual.Toggle -> visual.copy(shapeOn = null, confirm = null)
            is Visual.Slider -> visual.copy(style = SliderLook.FILL, alwaysShowValue = false, absoluteValue = false, iconTap = IconTapMode.AUTO, showMeter = true)
            is Visual.Meter -> visual.copy(style = ProgressLook.FILL, fillDir = FillDir.AUTO, wave = false, showPace = true)
            is Visual.Value -> visual.copy(size = TextSize.MEDIUM, align = TextAlignMode.START)
            is Visual.Clock -> Visual.Clock()
            is Visual.Text -> visual.copy(size = TextSize.MEDIUM, align = TextAlignMode.START)
            is Visual.Panel -> visual.copy(mainStyle = SliderLook.TRACK, arrange = PanelArrange.AUTO, alwaysShowValue = true)
            is Visual.Meters -> visual.copy(style = MetersStyle.BARS, showPace = true)
            is Visual.Picture -> visual.copy(fit = PictureFit.CROP)
            is Visual.Media, is Visual.Drawing, Visual.Icon -> visual
        }
        return copy(
            visual = cleanVisual,
            look = WidgetLook(
                label = "",
                showLabel = defShowLabel,
                glyph = null,
                showIcon = defShowIcon,
                color = defColor,
                tone = defTone,
                shape = 0,
                showBadge = false,
                badgeGlyph = null,
            ),
        )
    }
}

/** Helper to construct a new widget with sensible defaults for [visual]. */
fun newWidget(
    visual: Visual,
    id: Long = 0L,
    page: Int = 0,
    w: Int = visual.defW,
    h: Int = visual.defH,
    color: String? = null,
    shape: Int = 0,
    label: String = "",
    showLabel: Boolean? = null,
    tone: Tone? = null,
): Widget {
    val src = visual.primarySource
    val c = color ?: when {
        src?.isWebLike == true -> AUTO_COLOR
        visual is Visual.Text || visual is Visual.Icon || visual is Visual.Value -> "white"
        src is Source.Obs && src.what == ObsControl.RECORD -> "error"
        else -> "primary"
    }
    val sl = showLabel ?: when {
        visual is Visual.Panel || visual is Visual.Meters -> true
        src is Source.Ha || src is Source.Web -> visual !is Visual.Value && visual !is Visual.Drawing
        src is Source.Obs -> src.what == ObsControl.SCENE || src.what == ObsControl.SOURCE
        src is Source.Ai -> true
        else -> false
    }
    val t = tone ?: if (visual is Visual.Text || visual is Visual.Icon || (visual is Visual.Value && src?.isWebLike != true)) Tone.FLAT else null
    val si = visual !is Visual.Text
    return Widget(
        id = id,
        page = page,
        x = 0,
        y = 0,
        w = w,
        h = h,
        visual = visual,
        look = WidgetLook(
            label = label,
            showLabel = sl,
            showIcon = si,
            color = c,
            tone = t,
            shape = shape,
        ),
    )
}

/** Per-page settings. [id] keeps a page's identity when pages move; [look] null = inherit the Home colors. */
@Serializable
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
 * aside to make room for another ("Recently removed").
 */
@Serializable
data class DeckLayout(
    val pageInfo: List<PageInfo>,
    val cols: Int,
    val rows: Int,
    val widgets: List<Widget>,
    val parked: List<Widget> = emptyList(),
    val parkedAt: Map<Long, Long> = emptyMap(),
) {
    val pages: Int get() = pageInfo.size

    fun maxW(v: Visual) = min(v.maxW, cols)
    fun maxH(v: Visual) = min(v.maxH, rows)

    fun onPage(page: Int) = widgets.filter { it.page == page }

    /** True if [c] is inside the grid, respects its visual limits, and overlaps nothing else. */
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
    private fun Widget.sizeOk() = this.w in visual.minW..maxW(visual) && h in visual.minH..maxH(visual)

    private fun rebuilt(placed: List<Widget>, moved: Widget, newlyParked: List<Widget> = emptyList()): DeckLayout {
        val byId = placed.associateBy { it.id }
        return copy(widgets = widgets.map { byId[it.id] ?: it } + placed.filter { p -> widgets.none { it.id == p.id } })
            .unpark(moved.id)
            .park(newlyParked)
    }

    /**
     * Puts [moved] at its new geometry (or adds it, if it's new or parked) and makes room for it,
     * trying in order: A* rearrange, push, swap, shrink/squeeze, and finally parking what doesn't fit.
     */
    fun place(moved: Widget): Plan? {
        if (!moved.inGrid() || !moved.sizeOk()) return null
        rearrange(moved)?.let { return Plan(it, emptyList()) }
        push(moved)?.let { return Plan(it, emptyList()) }
        swap(moved)?.let { return Plan(it, emptyList()) }
        return squeeze(moved)
    }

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
            val pos: IntArray,
            val g: Int,
            val f: Int,
        )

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

    private fun push(moved: Widget): DeckLayout? {
        val others = widgets.filter { it.id != moved.id }
        val (hit, keep) = others.partition { it.overlaps(moved) }
        val placed = (keep + moved).toMutableList()
        val ref = widgets.find { it.id == moved.id } ?: moved
        for (o in hit.sortedBy { dist2(it.x - ref.x, it.y - ref.y) }) {
            placed += spot(o, placed, shrink = false) ?: return null
        }
        return rebuilt(placed, moved)
    }

    private fun swap(moved: Widget): DeckLayout? {
        val origin = widgets.find { it.id == moved.id } ?: return null
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        if (hit.isEmpty()) return null
        val dx = origin.x - moved.x
        val dy = origin.y - moved.y
        val candidates = buildList {
            add(hit.map { it.copy(page = origin.page, x = it.x + dx, y = it.y + dy) })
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

    private fun squeeze(moved: Widget): Plan {
        val (hit, keep) = widgets.filter { it.id != moved.id }.partition { it.overlaps(moved) }
        val order = hit.sortedByDescending { it.w * it.h }

        run {
            val placed = (keep + moved).toMutableList()
            for (o in order) placed += spot(o, placed, shrink = true) ?: return@run
            return Plan(rebuilt(placed, moved), emptyList())
        }

        val page = moved.page
        val shrunk = keep.map { if (it.page == page) it.copy(w = it.visual.minW, h = it.visual.minH) else it }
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

    private fun regrow(p: Widget, full: Widget, placed: List<Widget>): Widget? {
        var best: Widget? = null
        for (h in p.h..full.h) for (w in p.w..full.w) {
            val c = p.copy(w = w, h = h)
            if (!c.inGrid() || placed.any { it.id != c.id && it.overlaps(c) }) continue
            if (best == null || w * h > best.w * best.h) best = c
        }
        return best
    }

    private fun spot(o: Widget, placed: List<Widget>, shrink: Boolean): Widget? {
        var best: Widget? = null
        var bestArea = -1
        var bestD = Int.MAX_VALUE
        val hs = if (shrink) (o.h.coerceAtMost(maxH(o.visual)) downTo o.visual.minH) else listOf(o.h)
        for (h in hs) {
            val ws = if (shrink) (o.w.coerceAtMost(maxW(o.visual)) downTo o.visual.minW) else listOf(o.w)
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
                w = w.w.coerceIn(w.visual.minW, out.maxW(w.visual)),
                h = w.h.coerceIn(w.visual.minH, out.maxH(w.visual)),
            )
            var placed = sized.takeIf { out.fits(it) }
            var page = 0
            while (placed == null) {
                if (page >= out.pages) out = out.copy(pageInfo = out.pageInfo + PageInfo())
                out.firstFree(page, sized.w, sized.h, sized)?.let { (x, y) -> placed = sized.copy(page = page, x = x, y = y) }
                page++
            }
            out = out.copy(widgets = out.widgets + placed)
        }
        return out.copy(parked = parked.map { it.copy(w = it.w.coerceIn(it.visual.minW, out.maxW(it.visual)), h = it.h.coerceIn(it.visual.minH, out.maxH(it.visual))) })
    }

    companion object {
        val COLS = 2..12
        val ROWS = 2..8

        val DEFAULT = DeckLayout(
            pageInfo = listOf(PageInfo(look = Look(seed = SEED_WHITE, theme = ThemeMode.DARK, pureBlack = true))),
            cols = 6,
            rows = 3,
            widgets = listOf(
                Widget(1, 0, 0, 0, 1, 3, Visual.Slider(Source.Deck(DeckControl.BRIGHTNESS), style = SliderLook.TRACK), WidgetLook(color = "primary")),
                Widget(2, 0, 1, 0, 1, 3, Visual.Slider(Source.Deck(DeckControl.VOLUME), style = SliderLook.TRACK), WidgetLook(color = "secondary")),
                Widget(3, 0, 2, 0, 2, 2, Visual.Button(Source.Deck(DeckControl.SCREEN_OFF)), WidgetLook(color = "tertiary", shape = 2)),
                Widget(4, 0, 2, 2, 2, 1, Visual.Button(Source.Deck(DeckControl.LAUNCHER)), WidgetLook(color = "neutral")),
                Widget(5, 0, 4, 0, 2, 1, Visual.Clock(), WidgetLook(color = "neutral")),
                Widget(6, 0, 4, 1, 2, 1, Visual.Media(Source.Deck(DeckControl.MEDIA)), WidgetLook(color = "primary")),
                Widget(7, 0, 4, 2, 1, 1, Visual.Meter(Source.Deck(DeckControl.BATTERY), fillDir = FillDir.UP), WidgetLook(color = "neutral")),
                Widget(8, 0, 5, 2, 1, 1, Visual.Button(Source.Deck(DeckControl.POWER)), WidgetLook(color = "error", shape = 1)),
            ),
        )

        fun starter(cols: Int, rows: Int, hint: String, home: Boolean = true): DeckLayout {
            val base = DEFAULT.copy(
                widgets = DEFAULT.widgets.filter { w ->
                    val d = (w.visual.primarySource as? Source.Deck)?.what
                    d != DeckControl.POWER && (home || d != DeckControl.LAUNCHER)
                },
            )
            var laid = base.withGrid(cols, rows)
            val id = (laid.widgets.maxOfOrNull { it.id } ?: 0L) + 1
            val textVisual = Visual.Text(text = hint, size = TextSize.SMALL, align = TextAlignMode.CENTER)
            val proto = Widget(id, 0, 0, 0, 1, 1, textVisual, WidgetLook(color = "white", tone = Tone.FLAT, showIcon = false))
            var cell: Pair<Int, Int>? = null
            for (y in rows - 1 downTo 0) for (x in cols - 1 downTo 0) {
                if (cell == null && laid.fits(proto.copy(x = x, y = y))) cell = x to y
            }
            if (cell == null) {
                val bat = laid.widgets.firstOrNull { (it.visual.primarySource as? Source.Deck)?.what == DeckControl.BATTERY && it.page == 0 }
                if (bat != null) {
                    laid = laid.copy(widgets = laid.widgets - bat)
                    cell = bat.x to bat.y
                }
            }
            val (x, y) = cell ?: return laid
            val wide = x > 0 && laid.fits(proto.copy(x = x - 1, y = y, w = 2))
            val text = proto.copy(x = if (wide) x - 1 else x, y = y, w = if (wide) 2 else 1)
            return laid.copy(widgets = laid.widgets + text)
        }
    }
}

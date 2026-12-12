package dev.ryly.deck.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.ui.common.hueSeed

/** The Quick bar's buttons that can be hidden. Settings always shows. */
enum class QuickButton(val label: String) {
    WIFI("Wi-Fi"),
    BLUETOOTH("Bluetooth"),
    SOUND("Sound"),
    GOOGLE_HOME("Google Home"),
    SCREEN_SAVER("Screen saver"),
}

/** What pressing the Quick bar's Screen saver button does. Holding OK always opens all of them. */
enum class SaverButton(val label: String) {
    START("Start screen saver"),
    FAVORITES("Pick from favorites"),
    ALL("Pick from all"),
}

/** How Home's apps are ordered. The automatic orders need Usage access. */
enum class AppOrder(val label: String) {
    MANUAL("Manual"),
    RECENT("Recently opened"),
    MOST_USED("Most used"),
}

/** A screen saver DeckTV can start: one of its own, or Google TV's. */
enum class Saver(val label: String) {
    CLOCK("Clock"),
    RIBBONS("Ribbons"),
    FIREPLACE("Fireplace"),
    STARFIELD("Starfield"),
    BUBBLES("Bubbles"),
    LAVA_LAMP("Lava lamp"),
    DRIFT("Drift"),
    FIREFLIES("Fireflies"),
    SNOWFALL("Snowfall"),
    MESH_GRADIENT("Gradient"),
    HARMONOGRAPH("Harmonograph"),
    MYSTIFY("Mystify"),
    RECS("Recommendations"),
    SYSTEM("Google TV"),
}

/** What the Clock screen saver looks like. Each type keeps its own options; [ClockOptions.position] is shared. */
enum class ClockType(val label: String) { DIGITAL("Digital"), WORDS("Words"), SPLIT_FLAP("Split-flap") }

/**
 * Where the Clock screen saver sits, as an alignment bias ([x], [y] from -1 to 1). Random moves it
 * anywhere each minute; the others keep it near their spot and shift it a little each minute, so it
 * doesn't burn in.
 */
enum class ClockPosition(val label: String, val x: Float, val y: Float) {
    RANDOM("Random", 0f, 0f),
    CENTER("Center", 0f, 0f),
    TOP_LEFT("Top left", -1f, -1f),
    TOP_CENTER("Top center", 0f, -1f),
    TOP_RIGHT("Top right", 1f, -1f),
    LEFT("Left", -1f, 0f),
    RIGHT("Right", 1f, 0f),
    BOTTOM_LEFT("Bottom left", -1f, 1f),
    BOTTOM_CENTER("Bottom center", 0f, 1f),
    BOTTOM_RIGHT("Bottom right", 1f, 1f),
}

/** The Digital clock's sizes: the time, and its AM/PM and date. */
enum class ClockSize(val label: String, val big: TextUnit, val small: TextUnit) {
    SMALL("Small", 32.sp, 16.sp),
    MEDIUM("Medium", 44.sp, 22.sp),
    LARGE("Large", 72.sp, 30.sp),
}

/**
 * The Clock screen saver's options: its [type] and [position], then the Digital clock's own. With
 * [customColor] it's [hue] (below 0 is white); without, it picks a new hue each time it starts.
 * [brightness] is how much of the color shows on the black, before Settings' Brightness. Words and
 * Split-flap keep theirs in [WordClockOptions] and [SplitFlapOptions].
 */
data class ClockOptions(
    val type: ClockType = ClockType.DIGITAL,
    val position: ClockPosition = ClockPosition.RANDOM,
    val hue: Float = -20f,
    val customColor: Boolean = true,
    val brightness: Float = 0.25f,
    val size: ClockSize = ClockSize.MEDIUM,
    val date: Boolean = false,
)

/** How the Clock's Words type draws its letters: softly backlit, flat minimal, or inside a dark square face. */
enum class WordClockStyle(val label: String) { CLASSIC("Classic"), MINIMAL("Minimal"), FRAMED("Framed") }

/** How big the Clock's Words type's grid is: each cell's pitch and letter size. */
enum class WordClockSize(val label: String, val cell: Dp, val letter: TextUnit) {
    SMALL("Small", 24.dp, 15.sp),
    MEDIUM("Medium", 31.dp, 19.sp),
    LARGE("Large", 38.dp, 24.sp),
}

/**
 * The Clock's Words type's options. With [customColor] it's [hue] (below 0 is white); without,
 * it picks a new hue each time it starts. [dots] shows four minute dots under the grid for exact
 * minutes; off, the words round to the nearest five minutes.
 */
data class WordClockOptions(
    val style: WordClockStyle = WordClockStyle.CLASSIC,
    val customColor: Boolean = true,
    val hue: Float = -20f,
    val brightness: Float = 0.7f,
    val size: WordClockSize = WordClockSize.MEDIUM,
    val dots: Boolean = true,
)

/** How the Ribbons screen saver draws them: soft glowing bands, or many thin lines like an aurora. */
enum class RibbonStyle(val label: String) { GLOW("Glow"), AURORA("Aurora") }

/** The Ribbons screen saver's options: their style, how many, and how much of their color shows on the black. */
data class RibbonOptions(val style: RibbonStyle = RibbonStyle.GLOW, val count: Int = 4, val brightness: Float = 0.8f) {
    companion object {
        /** The choices for [count]. */
        val COUNTS = listOf(2, 4, 6, 8)
    }
}

/** How the Fireplace screen saver draws the fire: layered flames, glowing heat lines, or a low ember bed. */
enum class FireplaceStyle(val label: String) { FLAMES("Flames"), LINES("Lines"), EMBERS("Embers") }

/** Color palette for the Fireplace screen saver. */
enum class FireplaceColor(val label: String) { WARM("Warm"), RED("Red"), GOLD("Gold"), GREEN("Green"), BLUE("Blue") }

/** Flame height and spark density for the Fireplace screen saver. */
enum class FireplaceSize(val label: String) { LOW("Low"), MEDIUM("Medium"), HIGH("High") }

/** The Fireplace screen saver's options: style, color palette, size, and overall brightness over pure black. */
data class FireplaceOptions(
    val style: FireplaceStyle = FireplaceStyle.FLAMES,
    val color: FireplaceColor = FireplaceColor.WARM,
    val size: FireplaceSize = FireplaceSize.MEDIUM,
    val brightness: Float = 0.85f,
)

/** How the Starfield screen saver draws stars: classic small white dots, or light-speed streaks. */
enum class StarfieldStyle(val label: String) { CLASSIC("Classic"), WARP("Warp") }

/** How many stars appear at once in the Starfield screen saver. */
enum class StarfieldDensity(val label: String, val count: Int) {
    SPARSE("Sparse", 100),
    MEDIUM("Medium", 220),
    DENSE("Dense", 500),
}

/** How fast stars fly past in the Starfield screen saver. */
enum class StarfieldSpeed(val label: String) { SLOW("Slow"), MEDIUM("Medium"), FAST("Fast") }

/** The Starfield screen saver's options: style, density, speed, and overall brightness over pure black. */
data class StarfieldOptions(
    val style: StarfieldStyle = StarfieldStyle.CLASSIC,
    val density: StarfieldDensity = StarfieldDensity.MEDIUM,
    val speed: StarfieldSpeed = StarfieldSpeed.MEDIUM,
    val brightness: Float = 0.9f,
)

/** How big the Bubbles screen saver's bubbles are, as a fraction of the screen's height. */
enum class BubbleSize(val label: String, val radius: Float) {
    SMALL("Small", 0.07f),
    MEDIUM("Medium", 0.1f),
    LARGE("Large", 0.14f),
}

/**
 * The Bubbles screen saver's options. With [customColor] every bubble is [hue] (below 0 is clear);
 * without, each has its own color, changing now and then.
 */
data class BubbleOptions(
    val customColor: Boolean = false,
    val hue: Float = 200f,
    val count: Int = 10,
    val size: BubbleSize = BubbleSize.MEDIUM,
    val brightness: Float = 0.8f,
) {
    companion object {
        /** The choices for [count]. */
        val COUNTS = listOf(5, 10, 15, 20)
    }
}

/** How the Clock's Split-flap type lays out its tiles: framed clock+date, uniform airport board, or frameless. */
enum class SplitFlapStyle(val label: String) {
    CLASSIC("Classic"),
    BOARD("Board"),
    FRAMELESS("Frameless"),
}

/** Color palette for the Split-flap board's lettering and dark flap surfaces. */
enum class SplitFlapColor(val label: String) {
    WHITE("White"),
    GOLD("Gold"),
    AMBER("Amber"),
    GREEN("Green"),
    BLUE("Blue"),
}

/** Scale of the Split-flap board on screen. */
enum class SplitFlapSize(val label: String, val scale: Float) {
    SMALL("Small", 0.78f),
    MEDIUM("Medium", 1.0f),
    LARGE("Large", 1.24f),
}

/** The Clock's Split-flap type's options: layout style, color palette, size, date row, and overall brightness. */
data class SplitFlapOptions(
    val style: SplitFlapStyle = SplitFlapStyle.CLASSIC,
    val color: SplitFlapColor = SplitFlapColor.WHITE,
    val size: SplitFlapSize = SplitFlapSize.MEDIUM,
    val date: Boolean = true,
    val brightness: Float = 0.75f,
)

/** How the Lava lamp screen saver draws blobs: glossy backlit wax, softer glowing orbs, or flat shapes with crisp edges. */
enum class LavaStyle(val label: String) { CLASSIC("Classic"), GLOW("Glow"), FLAT("Flat") }

/** Color palette for the Lava lamp screen saver. */
enum class LavaColor(val label: String) {
    WARM("Warm"),
    SUNSET("Sunset"),
    VIOLET("Violet"),
    OCEAN("Ocean"),
    EMERALD("Emerald"),
    CYCLE("Cycle"),
}

/** How many blobs float in the Lava lamp screen saver. */
enum class LavaBlobs(val label: String, val count: Int) {
    FEW("Few", 6),
    MEDIUM("Medium", 9),
    MANY("Many", 12),
}

/** How fast blobs rise and sink in the Lava lamp screen saver. */
enum class LavaSpeed(val label: String) { SLOW("Slow"), MEDIUM("Medium"), FAST("Fast") }

/** The Lava lamp screen saver's options: style, color palette, blob count, speed, and brightness over pure black. */
data class LavaLampOptions(
    val style: LavaStyle = LavaStyle.CLASSIC,
    val color: LavaColor = LavaColor.WARM,
    val blobs: LavaBlobs = LavaBlobs.MEDIUM,
    val speed: LavaSpeed = LavaSpeed.MEDIUM,
    val brightness: Float = 0.85f,
)

/** How the Drift screen saver arranges its flow: folded silk waves, swirling fluid currents, or magnetic filings. */
enum class DriftStyle(val label: String) {
    SILK("Silk"),
    CURRENTS("Currents"),
    FILINGS("Filings"),
}

/** Color palette for the Drift screen saver. */
enum class DriftColor(val label: String) {
    SHIFTING("Shifting"),
    OCEAN("Ocean"),
    AURORA("Aurora"),
    EMBER("Ember"),
    DUSK("Dusk"),
    SILVER("Silver"),
}

/** How many fine particles flow at once in the Drift screen saver. */
enum class DriftDensity(val label: String, val count: Int) {
    LOW("Low", 2600),
    MEDIUM("Medium", 4400),
    HIGH("High", 6400),
}

/** How fast the currents and particles move in the Drift screen saver. */
enum class DriftSpeed(val label: String) {
    SLOW("Slow"),
    MEDIUM("Medium"),
    FAST("Fast"),
}

/** The Drift screen saver's options: style, color palette, density, speed, and overall brightness over pure black. */
data class DriftOptions(
    val style: DriftStyle = DriftStyle.SILK,
    val color: DriftColor = DriftColor.SHIFTING,
    val density: DriftDensity = DriftDensity.MEDIUM,
    val speed: DriftSpeed = DriftSpeed.MEDIUM,
    val brightness: Float = 0.85f,
)

/** Color palette for the Fireflies screen saver. */
enum class FireflyColor(val label: String) {
    WARM("Warm"),
    GOLD("Gold"),
    COOL("Cool"),
    MIXED("Mixed"),
}

/** How many fireflies drift over the meadow at once. */
enum class FireflyDensity(val label: String, val count: Int) {
    FEW("Few", 24),
    MEDIUM("Medium", 44),
    MANY("Many", 72),
}

/**
 * What's behind the Fireflies screen saver: a meadow of grass or hills, pure black, or DeckTV
 * itself (Transparent, like Bubbles). Random picks Grass or Hills each time it starts.
 */
enum class FireflyScene(val label: String) {
    GRASS("Grass"),
    HILLS("Hills"),
    NONE("Pure black"),
    TRANSPARENT("Transparent"),
    RANDOM("Random"),
}

/** The Fireflies screen saver's options: color palette, count, what's behind them, and overall brightness. */
data class FireflyOptions(
    val color: FireflyColor = FireflyColor.WARM,
    val density: FireflyDensity = FireflyDensity.MEDIUM,
    val scene: FireflyScene = FireflyScene.GRASS,
    val brightness: Float = 0.85f,
)

/**
 * What sits behind the snow in the Snowfall screen saver. Transparent snows over DeckTV, like
 * Bubbles; Random picks Treeline or Night sky each time it starts.
 */
enum class SnowfallScene(val label: String) {
    TREELINE("Treeline"),
    NIGHT_SKY("Night sky"),
    PURE_BLACK("Pure black"),
    TRANSPARENT("Transparent"),
    RANDOM("Random"),
}

/** How much snow falls at once in the Snowfall screen saver. */
enum class SnowfallAmount(val label: String) {
    LIGHT("Light"),
    MEDIUM("Medium"),
    HEAVY("Heavy"),
}

/** How strongly the wind pushes snow across the screen in the Snowfall screen saver. */
enum class SnowfallWind(val label: String) {
    CALM("Calm"),
    BREEZE("Breeze"),
    BLUSTERY("Blustery"),
}

/** The Snowfall screen saver's options: backdrop scene, snow amount, wind, and overall brightness. */
data class SnowfallOptions(
    val scene: SnowfallScene = SnowfallScene.TREELINE,
    val amount: SnowfallAmount = SnowfallAmount.MEDIUM,
    val wind: SnowfallWind = SnowfallWind.BREEZE,
    val brightness: Float = 0.8f,
)

/** How the Gradient screen saver moves its colors: folding silk, swirling liquid, or aurora curtains on black. */
enum class MeshStyle(val label: String) { SILK("Silk"), LIQUID("Liquid"), AURORA("Aurora") }

/** Color palette for the Gradient screen saver. [CYCLE] drifts smoothly between the others. */
enum class MeshPalette(val label: String) {
    DUSK("Dusk"),
    OCEAN("Ocean"),
    AURORA("Aurora"),
    EMBER("Ember"),
    CYCLE("Cycle"),
}

/** How fast the Gradient screen saver moves. */
enum class MeshSpeed(val label: String) { SLOW("Slow"), MEDIUM("Medium"), FAST("Fast") }

/** The Gradient screen saver's options: style, color palette, speed, and overall brightness. */
data class MeshGradientOptions(
    val style: MeshStyle = MeshStyle.SILK,
    val palette: MeshPalette = MeshPalette.DUSK,
    val speed: MeshSpeed = MeshSpeed.MEDIUM,
    val brightness: Float = 0.75f,
)

/** Curve style for the Harmonograph screen saver: damped pendulums, spirograph rosettes, or twin pens. */
enum class HarmonographStyle(val label: String) {
    PENDULUM("Pendulum"),
    SPIROGRAPH("Spirograph"),
    DUAL("Dual"),
}

/** Color palette for the Harmonograph screen saver. */
enum class HarmonographColor(val label: String) {
    SPECTRUM("Spectrum"),
    GOLD("Gold"),
    NEON("Neon"),
    EMBER("Ember"),
    ICE("Ice"),
    MONO("Mono"),
}

/** Drawing speed for the Harmonograph screen saver. */
enum class HarmonographSpeed(val label: String) {
    SLOW("Slow"),
    MEDIUM("Medium"),
    FAST("Fast"),
}

/** The Harmonograph screen saver's options: curve style, color palette, speed, and brightness over pure black. */
data class HarmonographOptions(
    val style: HarmonographStyle = HarmonographStyle.PENDULUM,
    val color: HarmonographColor = HarmonographColor.SPECTRUM,
    val speed: HarmonographSpeed = HarmonographSpeed.MEDIUM,
    val brightness: Float = 0.85f,
)

/** How the Mystify screen saver draws its polygon trails: crisp wireframes, or soft glowing bands. */
enum class MystifyStyle(val label: String) { CLASSIC("Classic"), GLOW("Glow") }

/** How long each polygon's fading trail is in the Mystify screen saver. */
enum class MystifyTrails(val label: String) { SHORT("Short"), MEDIUM("Medium"), LONG("Long") }

/** The Mystify screen saver's options: style, how many polygons, sides per polygon, trail length, and brightness. */
data class MystifyOptions(
    val style: MystifyStyle = MystifyStyle.CLASSIC,
    val count: Int = 2,
    val sides: Int = 4,
    val trails: MystifyTrails = MystifyTrails.MEDIUM,
    val brightness: Float = 0.75f,
) {
    companion object {
        /** The choices for [count]. */
        val COUNTS = listOf(1, 2, 3)

        /** The choices for [sides]. */
        val SIDES = listOf(3, 4, 5, 6)
    }
}

/** How long the Recommendations screen saver shows each one before the next. */
enum class RecsInterval(val label: String, val seconds: Int) { SHORT("10 s", 10), MEDIUM("20 s", 20), LONG("1 min", 60) }

/**
 * The Recommendations screen saver's options. [opens]: OK opens the one on screen; off, any
 * button only wakes it. [title] shows its title, episode and how far it's been watched;
 * [description] its description; [label] its app icon and kind (or channel); [zoom] slowly zooms
 * landscape art in.
 */
data class RecsSaverOptions(
    val opens: Boolean = true,
    val interval: RecsInterval = RecsInterval.MEDIUM,
    val title: Boolean = true,
    val description: Boolean = true,
    val label: Boolean = true,
    val zoom: Boolean = true,
) {
    /** Any of its text shows. */
    val text get() = title || description || label
}

/** DeckTV's settings, saved on the TV. */
class TvSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var hidden by mutableStateOf(
        prefs.getStringSet(HIDDEN, null).orEmpty().mapNotNull { n -> QuickButton.entries.firstOrNull { it.name == n } }.toSet(),
    )
        private set

    /** The screen savers picked; one of them starts each time, at random. Never empty. */
    var savers by mutableStateOf(
        (prefs.getStringSet(SAVERS, null) ?: setOfNotNull(prefs.getString(SAVER, null)))
            .mapNotNull { n -> Saver.entries.firstOrNull { it.name == n } }.toSet()
            .ifEmpty { setOf(Saver.CLOCK) },
    )
        private set

    var clock by mutableStateOf(
        ClockOptions(
            type = prefs.getString(CLOCK_TYPE, null)?.let { n -> ClockType.entries.firstOrNull { it.name == n } } ?: ClockType.DIGITAL,
            position = prefs.getString(CLOCK_POSITION, null)?.let { n -> ClockPosition.entries.firstOrNull { it.name == n } }
                ?: ClockPosition.RANDOM,
            hue = prefs.getFloat(CLOCK_HUE, ClockOptions().hue),
            // It was Random color, the other way round, before.
            customColor = if (prefs.contains(CLOCK_CUSTOM)) prefs.getBoolean(CLOCK_CUSTOM, true) else !prefs.getBoolean(CLOCK_RANDOM, false),
            size = prefs.getString(CLOCK_SIZE, null)?.let { n -> ClockSize.entries.firstOrNull { it.name == n } } ?: ClockSize.MEDIUM,
            date = prefs.getBoolean(CLOCK_DATE, false),
        ),
    )
        private set

    var wordClock by mutableStateOf(
        WordClockOptions(
            style = prefs.getString(WORD_CLOCK_STYLE, null)?.let { n -> WordClockStyle.entries.firstOrNull { it.name == n } } ?: WordClockStyle.CLASSIC,
            customColor = prefs.getBoolean(WORD_CLOCK_CUSTOM, WordClockOptions().customColor),
            hue = prefs.getFloat(WORD_CLOCK_HUE, WordClockOptions().hue),
            size = prefs.getString(WORD_CLOCK_SIZE, null)?.let { n -> WordClockSize.entries.firstOrNull { it.name == n } } ?: WordClockSize.MEDIUM,
            dots = prefs.getBoolean(WORD_CLOCK_DOTS, WordClockOptions().dots),
        ),
    )
        private set

    var ribbons by mutableStateOf(
        RibbonOptions(
            style = prefs.getString(RIBBON_STYLE, null)?.let { n -> RibbonStyle.entries.firstOrNull { it.name == n } } ?: RibbonStyle.GLOW,
            count = prefs.getInt(RIBBON_COUNT, RibbonOptions().count),
        ),
    )
        private set

    var fireplace by mutableStateOf(
        FireplaceOptions(
            style = prefs.getString(FIREPLACE_STYLE, null)?.let { n -> FireplaceStyle.entries.firstOrNull { it.name == n } } ?: FireplaceStyle.FLAMES,
            color = prefs.getString(FIREPLACE_COLOR, null)?.let { n -> FireplaceColor.entries.firstOrNull { it.name == n } } ?: FireplaceColor.WARM,
            size = prefs.getString(FIREPLACE_SIZE, null)?.let { n -> FireplaceSize.entries.firstOrNull { it.name == n } } ?: FireplaceSize.MEDIUM,
        ),
    )
        private set

    var starfield by mutableStateOf(
        StarfieldOptions(
            style = prefs.getString(STARFIELD_STYLE, null)?.let { n -> StarfieldStyle.entries.firstOrNull { it.name == n } } ?: StarfieldStyle.CLASSIC,
            density = prefs.getString(STARFIELD_DENSITY, null)?.let { n -> StarfieldDensity.entries.firstOrNull { it.name == n } } ?: StarfieldDensity.MEDIUM,
            speed = prefs.getString(STARFIELD_SPEED, null)?.let { n -> StarfieldSpeed.entries.firstOrNull { it.name == n } } ?: StarfieldSpeed.MEDIUM,
        ),
    )
        private set

    var bubbles by mutableStateOf(
        BubbleOptions(
            customColor = prefs.getBoolean(BUBBLES_CUSTOM, BubbleOptions().customColor),
            hue = prefs.getFloat(BUBBLES_HUE, BubbleOptions().hue),
            count = prefs.getInt(BUBBLES_COUNT, BubbleOptions().count).takeIf { it in BubbleOptions.COUNTS } ?: BubbleOptions().count,
            size = prefs.getString(BUBBLES_SIZE, null)?.let { n -> BubbleSize.entries.firstOrNull { it.name == n } } ?: BubbleSize.MEDIUM,
        ),
    )
        private set

    var splitFlap by mutableStateOf(
        SplitFlapOptions(
            style = prefs.getString(SPLIT_FLAP_STYLE, null)?.let { n -> SplitFlapStyle.entries.firstOrNull { it.name == n } } ?: SplitFlapStyle.CLASSIC,
            color = prefs.getString(SPLIT_FLAP_COLOR, null)?.let { n -> SplitFlapColor.entries.firstOrNull { it.name == n } } ?: SplitFlapColor.WHITE,
            size = prefs.getString(SPLIT_FLAP_SIZE, null)?.let { n -> SplitFlapSize.entries.firstOrNull { it.name == n } } ?: SplitFlapSize.MEDIUM,
            date = prefs.getBoolean(SPLIT_FLAP_DATE, SplitFlapOptions().date),
        ),
    )
        private set

    var lavaLamp by mutableStateOf(
        LavaLampOptions(
            style = prefs.getString(LAVA_STYLE, null)?.let { n -> LavaStyle.entries.firstOrNull { it.name == n } } ?: LavaStyle.CLASSIC,
            color = prefs.getString(LAVA_COLOR, null)?.let { n -> LavaColor.entries.firstOrNull { it.name == n } } ?: LavaColor.WARM,
            blobs = prefs.getString(LAVA_BLOBS, null)?.let { n -> LavaBlobs.entries.firstOrNull { it.name == n } } ?: LavaBlobs.MEDIUM,
            speed = prefs.getString(LAVA_SPEED, null)?.let { n -> LavaSpeed.entries.firstOrNull { it.name == n } } ?: LavaSpeed.MEDIUM,
        ),
    )
        private set

    var drift by mutableStateOf(
        DriftOptions(
            style = prefs.getString(DRIFT_STYLE, null)?.let { n -> DriftStyle.entries.firstOrNull { it.name == n } } ?: DriftStyle.SILK,
            color = prefs.getString(DRIFT_COLOR, null)?.let { n -> DriftColor.entries.firstOrNull { it.name == n } } ?: DriftColor.SHIFTING,
            density = prefs.getString(DRIFT_DENSITY, null)?.let { n -> DriftDensity.entries.firstOrNull { it.name == n } } ?: DriftDensity.MEDIUM,
            speed = prefs.getString(DRIFT_SPEED, null)?.let { n -> DriftSpeed.entries.firstOrNull { it.name == n } } ?: DriftSpeed.MEDIUM,
        ),
    )
        private set

    var fireflies by mutableStateOf(
        FireflyOptions(
            color = prefs.getString(FIREFLIES_COLOR, null)?.let { n -> FireflyColor.entries.firstOrNull { it.name == n } } ?: FireflyColor.WARM,
            density = prefs.getString(FIREFLIES_DENSITY, null)?.let { n -> FireflyDensity.entries.firstOrNull { it.name == n } } ?: FireflyDensity.MEDIUM,
            scene = prefs.getString(FIREFLIES_MEADOW, null)?.let { n -> FireflyScene.entries.firstOrNull { it.name == n } } ?: FireflyScene.GRASS,
        ),
    )
        private set

    var snowfall by mutableStateOf(
        SnowfallOptions(
            scene = prefs.getString(SNOWFALL_SCENE, null)?.let { n -> SnowfallScene.entries.firstOrNull { it.name == n } } ?: SnowfallScene.TREELINE,
            amount = prefs.getString(SNOWFALL_AMOUNT, null)?.let { n -> SnowfallAmount.entries.firstOrNull { it.name == n } } ?: SnowfallAmount.MEDIUM,
            wind = prefs.getString(SNOWFALL_WIND, null)?.let { n -> SnowfallWind.entries.firstOrNull { it.name == n } } ?: SnowfallWind.BREEZE,
        ),
    )
        private set

    var meshGradient by mutableStateOf(
        MeshGradientOptions(
            style = prefs.getString(MESH_STYLE, null)?.let { n -> MeshStyle.entries.firstOrNull { it.name == n } } ?: MeshStyle.SILK,
            palette = prefs.getString(MESH_PALETTE, null)?.let { n -> MeshPalette.entries.firstOrNull { it.name == n } } ?: MeshPalette.DUSK,
            speed = prefs.getString(MESH_SPEED, null)?.let { n -> MeshSpeed.entries.firstOrNull { it.name == n } } ?: MeshSpeed.MEDIUM,
        ),
    )
        private set

    var harmonograph by mutableStateOf(
        HarmonographOptions(
            style = prefs.getString(HARMONOGRAPH_STYLE, null)?.let { n -> HarmonographStyle.entries.firstOrNull { it.name == n } } ?: HarmonographStyle.PENDULUM,
            color = prefs.getString(HARMONOGRAPH_COLOR, null)?.let { n -> HarmonographColor.entries.firstOrNull { it.name == n } } ?: HarmonographColor.SPECTRUM,
            speed = prefs.getString(HARMONOGRAPH_SPEED, null)?.let { n -> HarmonographSpeed.entries.firstOrNull { it.name == n } } ?: HarmonographSpeed.MEDIUM,
        ),
    )
        private set

    var mystify by mutableStateOf(
        MystifyOptions(
            style = prefs.getString(MYSTIFY_STYLE, null)?.let { n -> MystifyStyle.entries.firstOrNull { it.name == n } } ?: MystifyStyle.CLASSIC,
            count = prefs.getInt(MYSTIFY_COUNT, MystifyOptions().count).takeIf { it in MystifyOptions.COUNTS } ?: MystifyOptions().count,
            sides = prefs.getInt(MYSTIFY_SIDES, MystifyOptions().sides).takeIf { it in MystifyOptions.SIDES } ?: MystifyOptions().sides,
            trails = prefs.getString(MYSTIFY_TRAILS, null)?.let { n -> MystifyTrails.entries.firstOrNull { it.name == n } } ?: MystifyTrails.MEDIUM,
        ),
    )
        private set

    var recsSaver by mutableStateOf(
        RecsSaverOptions(
            opens = prefs.getBoolean(RECS_SAVER_OPENS, true),
            interval = prefs.getString(RECS_INTERVAL, null)?.let { n -> RecsInterval.entries.firstOrNull { it.name == n } } ?: RecsInterval.MEDIUM,
            title = prefs.getBoolean(RECS_SAVER_TITLE, true),
            description = prefs.getBoolean(RECS_SAVER_DESCRIPTION, true),
            label = prefs.getBoolean(RECS_SAVER_LABEL, true),
            zoom = prefs.getBoolean(RECS_SAVER_ZOOM, true),
        ),
    )
        private set

    /**
     * How bright every screen saver is, from 0 to 1. It scales each one's own designed brightness
     * (its options' `brightness`); for the see-through ones, it's how much of them shows over DeckTV.
     */
    var saverBrightness by mutableStateOf(prefs.getFloat(SAVER_BRIGHTNESS, 1f))
        private set

    /** How much transparent screen savers (Bubbles, and Transparent Fireflies or Snowfall) darken Home behind them, 0 to 1. */
    var saverDim by mutableStateOf(
        when {
            prefs.contains(SAVER_DIM) -> prefs.getFloat(SAVER_DIM, 0f).coerceIn(0f, 1f)
            prefs.getBoolean(BUBBLES_DIM, false) -> 0.6f
            else -> 0f
        },
    )
        private set

    /** Minutes without input before the screen saver starts on DeckTV; 0 is never. */
    var saverAfter by mutableStateOf(prefs.getInt(SAVER_AFTER, 1))
        private set

    /** What pressing the Quick bar's Screen saver button does. */
    var saverButton by mutableStateOf(
        prefs.getString(SAVER_BUTTON, null)?.let { n -> SaverButton.entries.firstOrNull { it.name == n } } ?: SaverButton.START,
    )
        private set

    /** DeckTV's colors: style, hue and pure black. Always dark. */
    var look by mutableStateOf(
        Look(
            seed = prefs.getInt(SEED, DEFAULT_LOOK.seed),
            style = prefs.getString(STYLE, null) ?: DEFAULT_LOOK.style,
            theme = ThemeMode.DARK,
            pureBlack = prefs.getBoolean(PURE_BLACK, DEFAULT_LOOK.pureBlack),
        ),
    )
        private set

    /** Home's order, as picked. Without Usage access it falls back to Manual ([TvState.order]). */
    var order by mutableStateOf(
        prefs.getString(ORDER, null)?.let { n -> AppOrder.entries.firstOrNull { it.name == n } } ?: AppOrder.MANUAL,
    )
        private set

    /** Home shows apps' recommendations above its apps, with TV listings access. */
    var recs by mutableStateOf(prefs.getBoolean(RECS, true))
        private set

    fun updateRecs(on: Boolean) {
        recs = on
        prefs.edit().putBoolean(RECS, on).apply()
    }

    /** Checks for updates on its own, at most every 12 hours (TvUpdates.kt). */
    var updateChecks by mutableStateOf(prefs.getBoolean(UPDATE_CHECKS, true))
        private set

    fun updateUpdateChecks(on: Boolean) {
        updateChecks = on
        prefs.edit().putBoolean(UPDATE_CHECKS, on).apply()
    }

    /** The kinds of recommendation turned off; all are on at first. */
    private var recsOff by mutableStateOf(
        prefs.getStringSet(RECS_OFF, null).orEmpty().mapNotNull { n -> RecKind.entries.firstOrNull { it.name == n } }.toSet(),
    )

    fun shows(k: RecKind) = k !in recsOff

    fun setShown(k: RecKind, shown: Boolean) {
        recsOff = if (shown) recsOff - k else recsOff + k
        prefs.edit().putStringSet(RECS_OFF, recsOff.map { it.name }.toSet()).apply()
    }

    fun updateOrder(o: AppOrder) {
        order = o
        prefs.edit().putString(ORDER, o.name).apply()
    }

    fun shows(b: QuickButton) = b !in hidden

    fun setShown(b: QuickButton, shown: Boolean) {
        hidden = if (shown) hidden - b else hidden + b
        prefs.edit().putStringSet(HIDDEN, hidden.map { it.name }.toSet()).apply()
    }

    /** Picks [s], or unpicks it unless it's the last one. */
    fun toggleSaver(s: Saver) {
        val next = if (s in savers) savers - s else savers + s
        if (next.isEmpty()) return
        savers = next
        prefs.edit().putStringSet(SAVERS, next.map { it.name }.toSet()).apply()
    }

    fun updateClock(o: ClockOptions) {
        clock = o
        prefs.edit()
            .putString(CLOCK_TYPE, o.type.name).putString(CLOCK_POSITION, o.position.name)
            .putFloat(CLOCK_HUE, o.hue).putBoolean(CLOCK_CUSTOM, o.customColor)
            .putString(CLOCK_SIZE, o.size.name).putBoolean(CLOCK_DATE, o.date)
            .apply()
    }

    fun updateWordClock(o: WordClockOptions) {
        wordClock = o
        prefs.edit()
            .putString(WORD_CLOCK_STYLE, o.style.name).putBoolean(WORD_CLOCK_CUSTOM, o.customColor)
            .putFloat(WORD_CLOCK_HUE, o.hue)
            .putString(WORD_CLOCK_SIZE, o.size.name).putBoolean(WORD_CLOCK_DOTS, o.dots)
            .apply()
    }

    fun updateRibbons(o: RibbonOptions) {
        ribbons = o
        prefs.edit().putString(RIBBON_STYLE, o.style.name).putInt(RIBBON_COUNT, o.count).apply()
    }

    fun updateFireplace(o: FireplaceOptions) {
        fireplace = o
        prefs.edit()
            .putString(FIREPLACE_STYLE, o.style.name).putString(FIREPLACE_COLOR, o.color.name)
            .putString(FIREPLACE_SIZE, o.size.name)
            .apply()
    }

    fun updateStarfield(o: StarfieldOptions) {
        starfield = o
        prefs.edit()
            .putString(STARFIELD_STYLE, o.style.name).putString(STARFIELD_DENSITY, o.density.name)
            .putString(STARFIELD_SPEED, o.speed.name)
            .apply()
    }

    fun updateBubbles(o: BubbleOptions) {
        bubbles = o
        prefs.edit()
            .putBoolean(BUBBLES_CUSTOM, o.customColor).putFloat(BUBBLES_HUE, o.hue).putInt(BUBBLES_COUNT, o.count)
            .putString(BUBBLES_SIZE, o.size.name)
            .apply()
    }

    fun updateSplitFlap(o: SplitFlapOptions) {
        splitFlap = o
        prefs.edit()
            .putString(SPLIT_FLAP_STYLE, o.style.name).putString(SPLIT_FLAP_COLOR, o.color.name)
            .putString(SPLIT_FLAP_SIZE, o.size.name).putBoolean(SPLIT_FLAP_DATE, o.date)
            .apply()
    }

    fun updateLavaLamp(o: LavaLampOptions) {
        lavaLamp = o
        prefs.edit()
            .putString(LAVA_STYLE, o.style.name).putString(LAVA_COLOR, o.color.name)
            .putString(LAVA_BLOBS, o.blobs.name).putString(LAVA_SPEED, o.speed.name)
            .apply()
    }

    fun updateDrift(o: DriftOptions) {
        drift = o
        prefs.edit()
            .putString(DRIFT_STYLE, o.style.name).putString(DRIFT_COLOR, o.color.name)
            .putString(DRIFT_DENSITY, o.density.name).putString(DRIFT_SPEED, o.speed.name)
            .apply()
    }

    fun updateFireflies(o: FireflyOptions) {
        fireflies = o
        prefs.edit()
            .putString(FIREFLIES_COLOR, o.color.name).putString(FIREFLIES_DENSITY, o.density.name)
            .putString(FIREFLIES_MEADOW, o.scene.name)
            .apply()
    }

    fun updateSnowfall(o: SnowfallOptions) {
        snowfall = o
        prefs.edit()
            .putString(SNOWFALL_SCENE, o.scene.name).putString(SNOWFALL_AMOUNT, o.amount.name)
            .putString(SNOWFALL_WIND, o.wind.name)
            .apply()
    }

    fun updateMeshGradient(o: MeshGradientOptions) {
        meshGradient = o
        prefs.edit()
            .putString(MESH_STYLE, o.style.name).putString(MESH_PALETTE, o.palette.name)
            .putString(MESH_SPEED, o.speed.name)
            .apply()
    }

    fun updateHarmonograph(o: HarmonographOptions) {
        harmonograph = o
        prefs.edit()
            .putString(HARMONOGRAPH_STYLE, o.style.name).putString(HARMONOGRAPH_COLOR, o.color.name)
            .putString(HARMONOGRAPH_SPEED, o.speed.name)
            .apply()
    }

    fun updateMystify(o: MystifyOptions) {
        mystify = o
        prefs.edit()
            .putString(MYSTIFY_STYLE, o.style.name).putInt(MYSTIFY_COUNT, o.count).putInt(MYSTIFY_SIDES, o.sides)
            .putString(MYSTIFY_TRAILS, o.trails.name)
            .apply()
    }

    fun updateRecsSaver(o: RecsSaverOptions) {
        recsSaver = o
        prefs.edit()
            .putBoolean(RECS_SAVER_OPENS, o.opens).putString(RECS_INTERVAL, o.interval.name)
            .putBoolean(RECS_SAVER_TITLE, o.title).putBoolean(RECS_SAVER_DESCRIPTION, o.description)
            .putBoolean(RECS_SAVER_LABEL, o.label).putBoolean(RECS_SAVER_ZOOM, o.zoom)
            .apply()
    }

    fun updateSaverBrightness(b: Float) {
        saverBrightness = b
        prefs.edit().putFloat(SAVER_BRIGHTNESS, b).apply()
    }

    fun updateSaverDim(d: Float) {
        saverDim = d.coerceIn(0f, 1f)
        prefs.edit().putFloat(SAVER_DIM, saverDim).apply()
    }

    fun updateSaverAfter(minutes: Int) {
        saverAfter = minutes
        prefs.edit().putInt(SAVER_AFTER, minutes).apply()
    }

    fun updateSaverButton(b: SaverButton) {
        saverButton = b
        prefs.edit().putString(SAVER_BUTTON, b.name).apply()
    }

    fun updateLook(l: Look) {
        look = l
        prefs.edit().putInt(SEED, l.seed).putString(STYLE, l.style).putBoolean(PURE_BLACK, l.pureBlack).apply()
    }

    companion object {
        /** The choices for [saverAfter], in minutes. */
        val SAVER_AFTER_CHOICES = listOf(1, 5, 15, 30, 0)

        /** Deck's orange, which DeckTV started with. */
        private val DEFAULT_LOOK = Look(seed = hueSeed(25f), theme = ThemeMode.DARK)

        private const val HIDDEN = "quick_hidden"
        private const val ORDER = "app_order"
        private const val RECS = "recs"
        private const val UPDATE_CHECKS = "update_checks"
        private const val RECS_OFF = "recs_off"
        /** Before several could be picked: the one screen saver. Read once, into [SAVERS]. */
        private const val SAVER = "saver"
        private const val SAVERS = "savers"
        private const val CLOCK_TYPE = "clock_type"
        private const val CLOCK_POSITION = "clock_position"
        private const val CLOCK_HUE = "clock_hue"
        /** Before Custom color: Random color, the other way round. Read once, into [CLOCK_CUSTOM]. */
        private const val CLOCK_RANDOM = "clock_random_color"
        private const val CLOCK_CUSTOM = "clock_custom_color"
        private const val CLOCK_SIZE = "clock_size"
        private const val CLOCK_DATE = "clock_date"
        private const val WORD_CLOCK_STYLE = "word_clock_style"
        private const val WORD_CLOCK_CUSTOM = "word_clock_custom_color"
        private const val WORD_CLOCK_HUE = "word_clock_hue"
        private const val WORD_CLOCK_SIZE = "word_clock_size"
        private const val WORD_CLOCK_DOTS = "word_clock_dots"
        private const val RIBBON_STYLE = "ribbon_style"
        private const val RIBBON_COUNT = "ribbon_count"
        private const val FIREPLACE_STYLE = "fireplace_style"
        private const val FIREPLACE_COLOR = "fireplace_color"
        private const val FIREPLACE_SIZE = "fireplace_size"
        private const val STARFIELD_STYLE = "starfield_style"
        private const val STARFIELD_DENSITY = "starfield_density"
        private const val STARFIELD_SPEED = "starfield_speed"
        private const val BUBBLES_CUSTOM = "bubbles_custom_color"
        private const val BUBBLES_HUE = "bubbles_hue"
        private const val BUBBLES_COUNT = "bubbles_count"
        private const val BUBBLES_SIZE = "bubbles_size"
        /** Before global Background dim: Bubbles' Dim screen switch. Read once, into [SAVER_DIM]. */
        private const val BUBBLES_DIM = "bubbles_dim"
        private const val SPLIT_FLAP_STYLE = "split_flap_style"
        private const val SPLIT_FLAP_COLOR = "split_flap_color"
        private const val SPLIT_FLAP_SIZE = "split_flap_size"
        private const val SPLIT_FLAP_DATE = "split_flap_date"
        private const val LAVA_STYLE = "lava_style"
        private const val LAVA_COLOR = "lava_color"
        private const val LAVA_BLOBS = "lava_blobs"
        private const val LAVA_SPEED = "lava_speed"
        private const val DRIFT_STYLE = "drift_style"
        private const val DRIFT_COLOR = "drift_color"
        private const val DRIFT_DENSITY = "drift_density"
        private const val DRIFT_SPEED = "drift_speed"
        private const val FIREFLIES_COLOR = "fireflies_color"
        private const val FIREFLIES_DENSITY = "fireflies_density"
        private const val FIREFLIES_MEADOW = "fireflies_meadow"
        private const val SNOWFALL_SCENE = "snowfall_scene"
        private const val SNOWFALL_AMOUNT = "snowfall_amount"
        private const val SNOWFALL_WIND = "snowfall_wind"
        private const val MESH_STYLE = "mesh_style"
        private const val MESH_PALETTE = "mesh_palette"
        private const val MESH_SPEED = "mesh_speed"
        private const val HARMONOGRAPH_STYLE = "harmonograph_style"
        private const val HARMONOGRAPH_COLOR = "harmonograph_color"
        private const val HARMONOGRAPH_SPEED = "harmonograph_speed"
        private const val MYSTIFY_STYLE = "mystify_style"
        private const val MYSTIFY_COUNT = "mystify_count"
        private const val MYSTIFY_SIDES = "mystify_sides"
        private const val MYSTIFY_TRAILS = "mystify_trails"
        private const val RECS_INTERVAL = "recs_interval"
        private const val RECS_SAVER_OPENS = "recs_saver_opens"
        private const val RECS_SAVER_TITLE = "recs_saver_title"
        private const val RECS_SAVER_DESCRIPTION = "recs_saver_description"
        private const val RECS_SAVER_LABEL = "recs_saver_label"
        private const val RECS_SAVER_ZOOM = "recs_saver_zoom"
        private const val SAVER_AFTER = "saver_after"
        private const val SAVER_BRIGHTNESS = "saver_brightness"
        private const val SAVER_DIM = "saver_dim"
        private const val SAVER_BUTTON = "saver_button"
        private const val SEED = "look_seed"
        private const val STYLE = "look_style"
        private const val PURE_BLACK = "look_pure_black"
    }
}

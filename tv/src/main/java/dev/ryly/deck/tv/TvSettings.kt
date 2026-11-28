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

/** How Home's apps are ordered. The automatic orders need Usage access. */
enum class AppOrder(val label: String) {
    MANUAL("Manual"),
    RECENT("Recently opened"),
    MOST_USED("Most used"),
}

/** A screen saver DeckTV can start: one of its own, or Google TV's. */
enum class Saver(val label: String) {
    CLOCK("Clock"),
    WORD_CLOCK("Word clock"),
    RIBBONS("Ribbons"),
    FIREPLACE("Fireplace"),
    STARFIELD("Starfield"),
    BUBBLES("Bubbles"),
    SPLIT_FLAP("Split-flap board"),
    LAVA_LAMP("Lava lamp"),
    DRIFT("Drift"),
    FIREFLIES("Fireflies"),
    SNOWFALL("Snowfall"),
    MESH_GRADIENT("Mesh gradient"),
    HARMONOGRAPH("Harmonograph"),
    PENDULUM_WAVE("Pendulum wave"),
    MYSTIFY("Mystify"),
    SYSTEM("Google TV"),
}

/** The Clock screen saver's sizes: the time, and its AM/PM and date. */
enum class ClockSize(val label: String, val big: TextUnit, val small: TextUnit) {
    SMALL("Small", 32.sp, 16.sp),
    MEDIUM("Medium", 44.sp, 22.sp),
    LARGE("Large", 72.sp, 30.sp),
}

/**
 * The Clock screen saver's options. With [customColor] it's [hue] (below 0 is white); without, it
 * picks a new hue each time it starts. [brightness] is how much of the color shows on the black.
 */
data class ClockOptions(
    val hue: Float = -20f,
    val customColor: Boolean = true,
    val brightness: Float = 0.25f,
    val size: ClockSize = ClockSize.MEDIUM,
    val date: Boolean = false,
)

/** How the Word clock screen saver draws its letters: softly backlit, flat minimal, or inside a dark square face. */
enum class WordClockStyle(val label: String) { CLASSIC("Classic"), MINIMAL("Minimal"), FRAMED("Framed") }

/** How big the Word clock screen saver's grid is: each cell's pitch and letter size. */
enum class WordClockSize(val label: String, val cell: Dp, val letter: TextUnit) {
    SMALL("Small", 24.dp, 15.sp),
    MEDIUM("Medium", 31.dp, 19.sp),
    LARGE("Large", 38.dp, 24.sp),
}

/**
 * The Word clock screen saver's options. With [customColor] it's [hue] (below 0 is white); without,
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
    /** Darkens what's under the bubbles. */
    val dim: Boolean = false,
) {
    companion object {
        /** The choices for [count]. */
        val COUNTS = listOf(5, 10, 15, 20)
    }
}

/** How the Split-flap board screen saver lays out its tiles: framed clock+date, uniform airport board, or frameless. */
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

/** The Split-flap board screen saver's options: layout style, color palette, size, date row, and overall brightness. */
data class SplitFlapOptions(
    val style: SplitFlapStyle = SplitFlapStyle.CLASSIC,
    val color: SplitFlapColor = SplitFlapColor.WHITE,
    val size: SplitFlapSize = SplitFlapSize.MEDIUM,
    val date: Boolean = true,
    val brightness: Float = 0.75f,
)

/** How the Lava lamp screen saver draws blobs: glossy backlit wax, or softer glowing orbs. */
enum class LavaStyle(val label: String) { CLASSIC("Classic"), GLOW("Glow") }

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

/** How much of the dark meadow outline appears behind the fireflies. */
enum class FireflyMeadow(val label: String) {
    GRASS("Grass"),
    HILLS("Hills"),
    NONE("None"),
}

/** The Fireflies screen saver's options: color palette, count, meadow silhouette, and overall brightness. */
data class FireflyOptions(
    val color: FireflyColor = FireflyColor.WARM,
    val density: FireflyDensity = FireflyDensity.MEDIUM,
    val meadow: FireflyMeadow = FireflyMeadow.GRASS,
    val brightness: Float = 0.85f,
)

/** What sits behind the snow in the Snowfall screen saver. */
enum class SnowfallScene(val label: String) {
    TREELINE("Treeline"),
    NIGHT_SKY("Night sky"),
    PURE_BLACK("Pure black"),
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

/** How the Mesh gradient screen saver shapes its color fields: smooth mist, folded waves, or drifting orbs on black. */
enum class MeshStyle(val label: String) { SOFT("Soft"), WAVES("Waves"), GLOW("Glow") }

/** Color palette for the Mesh gradient screen saver. [CYCLE] drifts smoothly between the curated palettes. */
enum class MeshPalette(val label: String) {
    DUSK("Dusk"),
    AURORA("Aurora"),
    EMBER("Ember"),
    OCEAN("Ocean"),
    CYCLE("Cycle"),
}

/** How fast the Mesh gradient screen saver drifts. */
enum class MeshSpeed(val label: String) { SLOW("Slow"), MEDIUM("Medium"), FAST("Fast") }

/** The Mesh gradient screen saver's options: style, color palette, drift speed, and overall brightness. */
data class MeshGradientOptions(
    val style: MeshStyle = MeshStyle.SOFT,
    val palette: MeshPalette = MeshPalette.DUSK,
    val speed: MeshSpeed = MeshSpeed.MEDIUM,
    val brightness: Float = 0.65f,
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

/** How the Pendulum wave screen saver draws the pendulums: glowing orbs, connected wave ribbons, or hanging strings. */
enum class PendulumStyle(val label: String) { ORBS("Orbs"), WAVE("Wave"), STRINGS("Strings") }

/** Color palette for the Pendulum wave screen saver. */
enum class PendulumColor(val label: String) {
    SPECTRUM("Spectrum"),
    OCEAN("Ocean"),
    WARM("Warm"),
    WHITE("White"),
}

/** How fast the pendulums swing in the Pendulum wave screen saver. */
enum class PendulumSpeed(val label: String) { SLOW("Slow"), MEDIUM("Medium"), FAST("Fast") }

/** The Pendulum wave screen saver's options: style, color palette, pendulum count, speed, and brightness over pure black. */
data class PendulumOptions(
    val style: PendulumStyle = PendulumStyle.ORBS,
    val color: PendulumColor = PendulumColor.SPECTRUM,
    val count: Int = 18,
    val speed: PendulumSpeed = PendulumSpeed.MEDIUM,
    val brightness: Float = 0.8f,
) {
    companion object {
        /** The choices for [count]. */
        val COUNTS = listOf(12, 18, 24)
    }
}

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
            hue = prefs.getFloat(CLOCK_HUE, ClockOptions().hue),
            // It was Random color, the other way round, before.
            customColor = if (prefs.contains(CLOCK_CUSTOM)) prefs.getBoolean(CLOCK_CUSTOM, true) else !prefs.getBoolean(CLOCK_RANDOM, false),
            brightness = prefs.getFloat(CLOCK_BRIGHTNESS, 0.25f),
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
            brightness = prefs.getFloat(WORD_CLOCK_BRIGHTNESS, WordClockOptions().brightness),
            size = prefs.getString(WORD_CLOCK_SIZE, null)?.let { n -> WordClockSize.entries.firstOrNull { it.name == n } } ?: WordClockSize.MEDIUM,
            dots = prefs.getBoolean(WORD_CLOCK_DOTS, WordClockOptions().dots),
        ),
    )
        private set

    var ribbons by mutableStateOf(
        RibbonOptions(
            style = prefs.getString(RIBBON_STYLE, null)?.let { n -> RibbonStyle.entries.firstOrNull { it.name == n } } ?: RibbonStyle.GLOW,
            count = prefs.getInt(RIBBON_COUNT, RibbonOptions().count),
            brightness = prefs.getFloat(RIBBON_BRIGHTNESS, RibbonOptions().brightness),
        ),
    )
        private set

    var fireplace by mutableStateOf(
        FireplaceOptions(
            style = prefs.getString(FIREPLACE_STYLE, null)?.let { n -> FireplaceStyle.entries.firstOrNull { it.name == n } } ?: FireplaceStyle.FLAMES,
            color = prefs.getString(FIREPLACE_COLOR, null)?.let { n -> FireplaceColor.entries.firstOrNull { it.name == n } } ?: FireplaceColor.WARM,
            size = prefs.getString(FIREPLACE_SIZE, null)?.let { n -> FireplaceSize.entries.firstOrNull { it.name == n } } ?: FireplaceSize.MEDIUM,
            brightness = prefs.getFloat(FIREPLACE_BRIGHTNESS, FireplaceOptions().brightness),
        ),
    )
        private set

    var starfield by mutableStateOf(
        StarfieldOptions(
            style = prefs.getString(STARFIELD_STYLE, null)?.let { n -> StarfieldStyle.entries.firstOrNull { it.name == n } } ?: StarfieldStyle.CLASSIC,
            density = prefs.getString(STARFIELD_DENSITY, null)?.let { n -> StarfieldDensity.entries.firstOrNull { it.name == n } } ?: StarfieldDensity.MEDIUM,
            speed = prefs.getString(STARFIELD_SPEED, null)?.let { n -> StarfieldSpeed.entries.firstOrNull { it.name == n } } ?: StarfieldSpeed.MEDIUM,
            brightness = prefs.getFloat(STARFIELD_BRIGHTNESS, StarfieldOptions().brightness),
        ),
    )
        private set

    var bubbles by mutableStateOf(
        BubbleOptions(
            customColor = prefs.getBoolean(BUBBLES_CUSTOM, BubbleOptions().customColor),
            hue = prefs.getFloat(BUBBLES_HUE, BubbleOptions().hue),
            count = prefs.getInt(BUBBLES_COUNT, BubbleOptions().count).takeIf { it in BubbleOptions.COUNTS } ?: BubbleOptions().count,
            size = prefs.getString(BUBBLES_SIZE, null)?.let { n -> BubbleSize.entries.firstOrNull { it.name == n } } ?: BubbleSize.MEDIUM,
            brightness = prefs.getFloat(BUBBLES_BRIGHTNESS, BubbleOptions().brightness),
            dim = prefs.getBoolean(BUBBLES_DIM, false),
        ),
    )
        private set

    var splitFlap by mutableStateOf(
        SplitFlapOptions(
            style = prefs.getString(SPLIT_FLAP_STYLE, null)?.let { n -> SplitFlapStyle.entries.firstOrNull { it.name == n } } ?: SplitFlapStyle.CLASSIC,
            color = prefs.getString(SPLIT_FLAP_COLOR, null)?.let { n -> SplitFlapColor.entries.firstOrNull { it.name == n } } ?: SplitFlapColor.WHITE,
            size = prefs.getString(SPLIT_FLAP_SIZE, null)?.let { n -> SplitFlapSize.entries.firstOrNull { it.name == n } } ?: SplitFlapSize.MEDIUM,
            date = prefs.getBoolean(SPLIT_FLAP_DATE, SplitFlapOptions().date),
            brightness = prefs.getFloat(SPLIT_FLAP_BRIGHTNESS, SplitFlapOptions().brightness),
        ),
    )
        private set

    var lavaLamp by mutableStateOf(
        LavaLampOptions(
            style = prefs.getString(LAVA_STYLE, null)?.let { n -> LavaStyle.entries.firstOrNull { it.name == n } } ?: LavaStyle.CLASSIC,
            color = prefs.getString(LAVA_COLOR, null)?.let { n -> LavaColor.entries.firstOrNull { it.name == n } } ?: LavaColor.WARM,
            blobs = prefs.getString(LAVA_BLOBS, null)?.let { n -> LavaBlobs.entries.firstOrNull { it.name == n } } ?: LavaBlobs.MEDIUM,
            speed = prefs.getString(LAVA_SPEED, null)?.let { n -> LavaSpeed.entries.firstOrNull { it.name == n } } ?: LavaSpeed.MEDIUM,
            brightness = prefs.getFloat(LAVA_BRIGHTNESS, LavaLampOptions().brightness),
        ),
    )
        private set

    var drift by mutableStateOf(
        DriftOptions(
            style = prefs.getString(DRIFT_STYLE, null)?.let { n -> DriftStyle.entries.firstOrNull { it.name == n } } ?: DriftStyle.SILK,
            color = prefs.getString(DRIFT_COLOR, null)?.let { n -> DriftColor.entries.firstOrNull { it.name == n } } ?: DriftColor.SHIFTING,
            density = prefs.getString(DRIFT_DENSITY, null)?.let { n -> DriftDensity.entries.firstOrNull { it.name == n } } ?: DriftDensity.MEDIUM,
            speed = prefs.getString(DRIFT_SPEED, null)?.let { n -> DriftSpeed.entries.firstOrNull { it.name == n } } ?: DriftSpeed.MEDIUM,
            brightness = prefs.getFloat(DRIFT_BRIGHTNESS, DriftOptions().brightness),
        ),
    )
        private set

    var fireflies by mutableStateOf(
        FireflyOptions(
            color = prefs.getString(FIREFLIES_COLOR, null)?.let { n -> FireflyColor.entries.firstOrNull { it.name == n } } ?: FireflyColor.WARM,
            density = prefs.getString(FIREFLIES_DENSITY, null)?.let { n -> FireflyDensity.entries.firstOrNull { it.name == n } } ?: FireflyDensity.MEDIUM,
            meadow = prefs.getString(FIREFLIES_MEADOW, null)?.let { n -> FireflyMeadow.entries.firstOrNull { it.name == n } } ?: FireflyMeadow.GRASS,
            brightness = prefs.getFloat(FIREFLIES_BRIGHTNESS, FireflyOptions().brightness),
        ),
    )
        private set

    var snowfall by mutableStateOf(
        SnowfallOptions(
            scene = prefs.getString(SNOWFALL_SCENE, null)?.let { n -> SnowfallScene.entries.firstOrNull { it.name == n } } ?: SnowfallScene.TREELINE,
            amount = prefs.getString(SNOWFALL_AMOUNT, null)?.let { n -> SnowfallAmount.entries.firstOrNull { it.name == n } } ?: SnowfallAmount.MEDIUM,
            wind = prefs.getString(SNOWFALL_WIND, null)?.let { n -> SnowfallWind.entries.firstOrNull { it.name == n } } ?: SnowfallWind.BREEZE,
            brightness = prefs.getFloat(SNOWFALL_BRIGHTNESS, SnowfallOptions().brightness),
        ),
    )
        private set

    var meshGradient by mutableStateOf(
        MeshGradientOptions(
            style = prefs.getString(MESH_STYLE, null)?.let { n -> MeshStyle.entries.firstOrNull { it.name == n } } ?: MeshStyle.SOFT,
            palette = prefs.getString(MESH_PALETTE, null)?.let { n -> MeshPalette.entries.firstOrNull { it.name == n } } ?: MeshPalette.DUSK,
            speed = prefs.getString(MESH_SPEED, null)?.let { n -> MeshSpeed.entries.firstOrNull { it.name == n } } ?: MeshSpeed.MEDIUM,
            brightness = prefs.getFloat(MESH_BRIGHTNESS, MeshGradientOptions().brightness),
        ),
    )
        private set

    var harmonograph by mutableStateOf(
        HarmonographOptions(
            style = prefs.getString(HARMONOGRAPH_STYLE, null)?.let { n -> HarmonographStyle.entries.firstOrNull { it.name == n } } ?: HarmonographStyle.PENDULUM,
            color = prefs.getString(HARMONOGRAPH_COLOR, null)?.let { n -> HarmonographColor.entries.firstOrNull { it.name == n } } ?: HarmonographColor.SPECTRUM,
            speed = prefs.getString(HARMONOGRAPH_SPEED, null)?.let { n -> HarmonographSpeed.entries.firstOrNull { it.name == n } } ?: HarmonographSpeed.MEDIUM,
            brightness = prefs.getFloat(HARMONOGRAPH_BRIGHTNESS, HarmonographOptions().brightness),
        ),
    )
        private set

    var pendulum by mutableStateOf(
        PendulumOptions(
            style = prefs.getString(PENDULUM_STYLE, null)?.let { n -> PendulumStyle.entries.firstOrNull { it.name == n } } ?: PendulumStyle.ORBS,
            color = prefs.getString(PENDULUM_COLOR, null)?.let { n -> PendulumColor.entries.firstOrNull { it.name == n } } ?: PendulumColor.SPECTRUM,
            count = prefs.getInt(PENDULUM_COUNT, PendulumOptions().count).takeIf { it in PendulumOptions.COUNTS } ?: PendulumOptions().count,
            speed = prefs.getString(PENDULUM_SPEED, null)?.let { n -> PendulumSpeed.entries.firstOrNull { it.name == n } } ?: PendulumSpeed.MEDIUM,
            brightness = prefs.getFloat(PENDULUM_BRIGHTNESS, PendulumOptions().brightness),
        ),
    )
        private set

    var mystify by mutableStateOf(
        MystifyOptions(
            style = prefs.getString(MYSTIFY_STYLE, null)?.let { n -> MystifyStyle.entries.firstOrNull { it.name == n } } ?: MystifyStyle.CLASSIC,
            count = prefs.getInt(MYSTIFY_COUNT, MystifyOptions().count).takeIf { it in MystifyOptions.COUNTS } ?: MystifyOptions().count,
            sides = prefs.getInt(MYSTIFY_SIDES, MystifyOptions().sides).takeIf { it in MystifyOptions.SIDES } ?: MystifyOptions().sides,
            trails = prefs.getString(MYSTIFY_TRAILS, null)?.let { n -> MystifyTrails.entries.firstOrNull { it.name == n } } ?: MystifyTrails.MEDIUM,
            brightness = prefs.getFloat(MYSTIFY_BRIGHTNESS, MystifyOptions().brightness),
        ),
    )
        private set

    /** Minutes without input before the screen saver starts on DeckTV; 0 is never. */
    var saverAfter by mutableStateOf(prefs.getInt(SAVER_AFTER, 1))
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
            .putFloat(CLOCK_HUE, o.hue).putBoolean(CLOCK_CUSTOM, o.customColor).putFloat(CLOCK_BRIGHTNESS, o.brightness)
            .putString(CLOCK_SIZE, o.size.name).putBoolean(CLOCK_DATE, o.date)
            .apply()
    }

    fun updateWordClock(o: WordClockOptions) {
        wordClock = o
        prefs.edit()
            .putString(WORD_CLOCK_STYLE, o.style.name).putBoolean(WORD_CLOCK_CUSTOM, o.customColor)
            .putFloat(WORD_CLOCK_HUE, o.hue).putFloat(WORD_CLOCK_BRIGHTNESS, o.brightness)
            .putString(WORD_CLOCK_SIZE, o.size.name).putBoolean(WORD_CLOCK_DOTS, o.dots)
            .apply()
    }

    fun updateRibbons(o: RibbonOptions) {
        ribbons = o
        prefs.edit().putString(RIBBON_STYLE, o.style.name).putInt(RIBBON_COUNT, o.count).putFloat(RIBBON_BRIGHTNESS, o.brightness).apply()
    }

    fun updateFireplace(o: FireplaceOptions) {
        fireplace = o
        prefs.edit()
            .putString(FIREPLACE_STYLE, o.style.name).putString(FIREPLACE_COLOR, o.color.name)
            .putString(FIREPLACE_SIZE, o.size.name).putFloat(FIREPLACE_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateStarfield(o: StarfieldOptions) {
        starfield = o
        prefs.edit()
            .putString(STARFIELD_STYLE, o.style.name).putString(STARFIELD_DENSITY, o.density.name)
            .putString(STARFIELD_SPEED, o.speed.name).putFloat(STARFIELD_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateBubbles(o: BubbleOptions) {
        bubbles = o
        prefs.edit()
            .putBoolean(BUBBLES_CUSTOM, o.customColor).putFloat(BUBBLES_HUE, o.hue).putInt(BUBBLES_COUNT, o.count)
            .putString(BUBBLES_SIZE, o.size.name).putFloat(BUBBLES_BRIGHTNESS, o.brightness)
            .putBoolean(BUBBLES_DIM, o.dim)
            .apply()
    }

    fun updateSplitFlap(o: SplitFlapOptions) {
        splitFlap = o
        prefs.edit()
            .putString(SPLIT_FLAP_STYLE, o.style.name).putString(SPLIT_FLAP_COLOR, o.color.name)
            .putString(SPLIT_FLAP_SIZE, o.size.name).putBoolean(SPLIT_FLAP_DATE, o.date)
            .putFloat(SPLIT_FLAP_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateLavaLamp(o: LavaLampOptions) {
        lavaLamp = o
        prefs.edit()
            .putString(LAVA_STYLE, o.style.name).putString(LAVA_COLOR, o.color.name)
            .putString(LAVA_BLOBS, o.blobs.name).putString(LAVA_SPEED, o.speed.name)
            .putFloat(LAVA_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateDrift(o: DriftOptions) {
        drift = o
        prefs.edit()
            .putString(DRIFT_STYLE, o.style.name).putString(DRIFT_COLOR, o.color.name)
            .putString(DRIFT_DENSITY, o.density.name).putString(DRIFT_SPEED, o.speed.name)
            .putFloat(DRIFT_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateFireflies(o: FireflyOptions) {
        fireflies = o
        prefs.edit()
            .putString(FIREFLIES_COLOR, o.color.name).putString(FIREFLIES_DENSITY, o.density.name)
            .putString(FIREFLIES_MEADOW, o.meadow.name).putFloat(FIREFLIES_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateSnowfall(o: SnowfallOptions) {
        snowfall = o
        prefs.edit()
            .putString(SNOWFALL_SCENE, o.scene.name).putString(SNOWFALL_AMOUNT, o.amount.name)
            .putString(SNOWFALL_WIND, o.wind.name).putFloat(SNOWFALL_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateMeshGradient(o: MeshGradientOptions) {
        meshGradient = o
        prefs.edit()
            .putString(MESH_STYLE, o.style.name).putString(MESH_PALETTE, o.palette.name)
            .putString(MESH_SPEED, o.speed.name).putFloat(MESH_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateHarmonograph(o: HarmonographOptions) {
        harmonograph = o
        prefs.edit()
            .putString(HARMONOGRAPH_STYLE, o.style.name).putString(HARMONOGRAPH_COLOR, o.color.name)
            .putString(HARMONOGRAPH_SPEED, o.speed.name).putFloat(HARMONOGRAPH_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updatePendulum(o: PendulumOptions) {
        pendulum = o
        prefs.edit()
            .putString(PENDULUM_STYLE, o.style.name).putString(PENDULUM_COLOR, o.color.name)
            .putInt(PENDULUM_COUNT, o.count).putString(PENDULUM_SPEED, o.speed.name)
            .putFloat(PENDULUM_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateMystify(o: MystifyOptions) {
        mystify = o
        prefs.edit()
            .putString(MYSTIFY_STYLE, o.style.name).putInt(MYSTIFY_COUNT, o.count).putInt(MYSTIFY_SIDES, o.sides)
            .putString(MYSTIFY_TRAILS, o.trails.name).putFloat(MYSTIFY_BRIGHTNESS, o.brightness)
            .apply()
    }

    fun updateSaverAfter(minutes: Int) {
        saverAfter = minutes
        prefs.edit().putInt(SAVER_AFTER, minutes).apply()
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
        /** Before several could be picked: the one screen saver. Read once, into [SAVERS]. */
        private const val SAVER = "saver"
        private const val SAVERS = "savers"
        private const val CLOCK_HUE = "clock_hue"
        /** Before Custom color: Random color, the other way round. Read once, into [CLOCK_CUSTOM]. */
        private const val CLOCK_RANDOM = "clock_random_color"
        private const val CLOCK_CUSTOM = "clock_custom_color"
        private const val CLOCK_BRIGHTNESS = "clock_brightness"
        private const val CLOCK_SIZE = "clock_size"
        private const val CLOCK_DATE = "clock_date"
        private const val WORD_CLOCK_STYLE = "word_clock_style"
        private const val WORD_CLOCK_CUSTOM = "word_clock_custom_color"
        private const val WORD_CLOCK_HUE = "word_clock_hue"
        private const val WORD_CLOCK_BRIGHTNESS = "word_clock_brightness"
        private const val WORD_CLOCK_SIZE = "word_clock_size"
        private const val WORD_CLOCK_DOTS = "word_clock_dots"
        private const val RIBBON_STYLE = "ribbon_style"
        private const val RIBBON_COUNT = "ribbon_count"
        private const val RIBBON_BRIGHTNESS = "ribbon_brightness"
        private const val FIREPLACE_STYLE = "fireplace_style"
        private const val FIREPLACE_COLOR = "fireplace_color"
        private const val FIREPLACE_SIZE = "fireplace_size"
        private const val FIREPLACE_BRIGHTNESS = "fireplace_brightness"
        private const val STARFIELD_STYLE = "starfield_style"
        private const val STARFIELD_DENSITY = "starfield_density"
        private const val STARFIELD_SPEED = "starfield_speed"
        private const val STARFIELD_BRIGHTNESS = "starfield_brightness"
        private const val BUBBLES_CUSTOM = "bubbles_custom_color"
        private const val BUBBLES_HUE = "bubbles_hue"
        private const val BUBBLES_COUNT = "bubbles_count"
        private const val BUBBLES_SIZE = "bubbles_size"
        private const val BUBBLES_BRIGHTNESS = "bubbles_brightness"
        private const val BUBBLES_DIM = "bubbles_dim"
        private const val SPLIT_FLAP_STYLE = "split_flap_style"
        private const val SPLIT_FLAP_COLOR = "split_flap_color"
        private const val SPLIT_FLAP_SIZE = "split_flap_size"
        private const val SPLIT_FLAP_DATE = "split_flap_date"
        private const val SPLIT_FLAP_BRIGHTNESS = "split_flap_brightness"
        private const val LAVA_STYLE = "lava_style"
        private const val LAVA_COLOR = "lava_color"
        private const val LAVA_BLOBS = "lava_blobs"
        private const val LAVA_SPEED = "lava_speed"
        private const val LAVA_BRIGHTNESS = "lava_brightness"
        private const val DRIFT_STYLE = "drift_style"
        private const val DRIFT_COLOR = "drift_color"
        private const val DRIFT_DENSITY = "drift_density"
        private const val DRIFT_SPEED = "drift_speed"
        private const val DRIFT_BRIGHTNESS = "drift_brightness"
        private const val FIREFLIES_COLOR = "fireflies_color"
        private const val FIREFLIES_DENSITY = "fireflies_density"
        private const val FIREFLIES_MEADOW = "fireflies_meadow"
        private const val FIREFLIES_BRIGHTNESS = "fireflies_brightness"
        private const val SNOWFALL_SCENE = "snowfall_scene"
        private const val SNOWFALL_AMOUNT = "snowfall_amount"
        private const val SNOWFALL_WIND = "snowfall_wind"
        private const val SNOWFALL_BRIGHTNESS = "snowfall_brightness"
        private const val MESH_STYLE = "mesh_style"
        private const val MESH_PALETTE = "mesh_palette"
        private const val MESH_SPEED = "mesh_speed"
        private const val MESH_BRIGHTNESS = "mesh_brightness"
        private const val HARMONOGRAPH_STYLE = "harmonograph_style"
        private const val HARMONOGRAPH_COLOR = "harmonograph_color"
        private const val HARMONOGRAPH_SPEED = "harmonograph_speed"
        private const val HARMONOGRAPH_BRIGHTNESS = "harmonograph_brightness"
        private const val PENDULUM_STYLE = "pendulum_style"
        private const val PENDULUM_COLOR = "pendulum_color"
        private const val PENDULUM_COUNT = "pendulum_count"
        private const val PENDULUM_SPEED = "pendulum_speed"
        private const val PENDULUM_BRIGHTNESS = "pendulum_brightness"
        private const val MYSTIFY_STYLE = "mystify_style"
        private const val MYSTIFY_COUNT = "mystify_count"
        private const val MYSTIFY_SIDES = "mystify_sides"
        private const val MYSTIFY_TRAILS = "mystify_trails"
        private const val MYSTIFY_BRIGHTNESS = "mystify_brightness"
        private const val SAVER_AFTER = "saver_after"
        private const val SEED = "look_seed"
        private const val STYLE = "look_style"
        private const val PURE_BLACK = "look_pure_black"
    }
}

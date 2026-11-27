package dev.ryly.deck.tv

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.TextUnit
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

/** A screen saver DeckTV can start: its own Clock, Ribbons or Fireplace, or Google TV's. */
enum class Saver(val label: String) {
    CLOCK("Clock"),
    RIBBONS("Ribbons"),
    FIREPLACE("Fireplace"),
    SYSTEM("Google TV"),
}

/** The Clock screen saver's sizes: the time, and its AM/PM and date. */
enum class ClockSize(val label: String, val big: TextUnit, val small: TextUnit) {
    SMALL("Small", 32.sp, 16.sp),
    MEDIUM("Medium", 44.sp, 22.sp),
    LARGE("Large", 72.sp, 30.sp),
}

/**
 * The Clock screen saver's options. [hue] below 0 is white; [randomColor] picks a new hue each
 * time it starts instead. [brightness] is how much of the color shows on the black.
 */
data class ClockOptions(
    val hue: Float = -20f,
    val randomColor: Boolean = false,
    val brightness: Float = 0.25f,
    val size: ClockSize = ClockSize.MEDIUM,
    val date: Boolean = false,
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
            randomColor = prefs.getBoolean(CLOCK_RANDOM, false),
            brightness = prefs.getFloat(CLOCK_BRIGHTNESS, 0.25f),
            size = prefs.getString(CLOCK_SIZE, null)?.let { n -> ClockSize.entries.firstOrNull { it.name == n } } ?: ClockSize.MEDIUM,
            date = prefs.getBoolean(CLOCK_DATE, false),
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
            .putFloat(CLOCK_HUE, o.hue).putBoolean(CLOCK_RANDOM, o.randomColor).putFloat(CLOCK_BRIGHTNESS, o.brightness)
            .putString(CLOCK_SIZE, o.size.name).putBoolean(CLOCK_DATE, o.date)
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
        private const val CLOCK_RANDOM = "clock_random_color"
        private const val CLOCK_BRIGHTNESS = "clock_brightness"
        private const val CLOCK_SIZE = "clock_size"
        private const val CLOCK_DATE = "clock_date"
        private const val RIBBON_STYLE = "ribbon_style"
        private const val RIBBON_COUNT = "ribbon_count"
        private const val RIBBON_BRIGHTNESS = "ribbon_brightness"
        private const val FIREPLACE_STYLE = "fireplace_style"
        private const val FIREPLACE_COLOR = "fireplace_color"
        private const val FIREPLACE_SIZE = "fireplace_size"
        private const val FIREPLACE_BRIGHTNESS = "fireplace_brightness"
        private const val SAVER_AFTER = "saver_after"
        private const val SEED = "look_seed"
        private const val STYLE = "look_style"
        private const val PURE_BLACK = "look_pure_black"
    }
}

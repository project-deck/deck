package dev.ryly.deck.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

enum class ThemeMode { DARK, LIGHT, AUTO }
enum class ClockFormat { AUTO, H12, H24 }
enum class AppSort { RECENT, MOST_USED, LEAST_USED, NAME, NEWEST }
enum class AppFilter { ALL, INSTALLED, SYSTEM, HIDDEN }
enum class ScreenOffMethod { BLANK, LOCK }

/** Palette styles offered for preset colors (names match com.materialkolor.PaletteStyle). */
val PALETTE_STYLES = listOf("TonalSpot", "Vibrant", "Expressive", "Neutral")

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
    val pureBlack: Boolean = true,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("seed", seed).put("style", style).put("theme", theme.name).put("pureBlack", pureBlack)

    companion object {
        fun fromJson(o: JSONObject, d: Look = Look()) = Look(
            seed = o.optInt("seed", d.seed),
            style = o.optString("style", d.style).takeIf { it in PALETTE_STYLES } ?: d.style,
            theme = ThemeMode.entries.firstOrNull { it.name == o.optString("theme") } ?: d.theme,
            pureBlack = o.optBoolean("pureBlack", d.pureBlack),
        )
    }
}

val UI_SCALES = listOf(0.8f, 0.9f, 1f, 1.1f, 1.25f)

data class Settings(
    // Appearance
    val uiScale: Float = 1f,
    val roundedText: Boolean = false,
    // Home
    val home: Look = Look(),
    val recentCount: Int = 12,
    val colorfulButtons: Boolean = true,
    val clock: ClockFormat = ClockFormat.AUTO,
    val batteryPercent: Boolean = true,
    val sort: AppSort = AppSort.RECENT,
    val filter: AppFilter = AppFilter.ALL,
    val closeAllBackground: Boolean = false,
    // Deck (each page's colors live in its PageInfo)
    val autoDeck: Boolean = true,
    val autoHome: Boolean = true,
    /** Deck-only backlight (perceptual 0..1), used when [deckBrightnessOn]. */
    val deckBrightnessOn: Boolean = false,
    val deckBrightness: Float = 0.35f,
    val dimAfterSec: Int = 30,
    /** Dimmed brightness as a fraction of the normal deck brightness. */
    val dimFactor: Float = 0.35f,
    val offAfterMin: Int = 10,
    val screenOffMethod: ScreenOffMethod = ScreenOffMethod.BLANK,
    /** When blanking the screen, lock/sleep the device after this many minutes (0 = never). */
    val sleepAfterMin: Int = 0,
    val pixelShift: Boolean = true,
    /** The deck's own tap sounds; off is handy while streaming the screen with audio. */
    val tapSounds: Boolean = true,
)

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): Settings {
        val o = runCatching { JSONObject(prefs.getString("v1", null) ?: "{}") }.getOrDefault(JSONObject())
        val d = Settings()
        fun <E : Enum<E>> e(key: String, def: E, values: Array<E>) =
            values.firstOrNull { it.name == o.optString(key) } ?: def

        // Before per-screen looks: one seed/style/pure black, plus a theme per screen.
        // "Monochrome" used to be a style; it is now the white color.
        fun legacy(themeKey: String): Look {
            val mono = o.optString("style") == "Monochrome"
            return Look(
                seed = if (mono) SEED_WHITE else o.optInt("seed", SEED_SYSTEM),
                style = o.optString("style").takeIf { it in PALETTE_STYLES } ?: "TonalSpot",
                theme = e(themeKey, ThemeMode.DARK, ThemeMode.entries.toTypedArray()),
                pureBlack = o.optBoolean("pureBlack", true),
            )
        }

        return Settings(
            uiScale = o.optDouble("uiScale", d.uiScale.toDouble()).toFloat().coerceIn(0.5f, 2f),
            roundedText = o.optBoolean("roundedText", d.roundedText),
            home = o.optJSONObject("home")?.let { Look.fromJson(it) } ?: legacy("launcherTheme"),
            recentCount = o.optInt("recentCount", d.recentCount),
            colorfulButtons = o.optBoolean("colorfulButtons", d.colorfulButtons),
            clock = e("clock", d.clock, ClockFormat.entries.toTypedArray()),
            batteryPercent = o.optBoolean("batteryPercent", d.batteryPercent),
            sort = e("sort", d.sort, AppSort.entries.toTypedArray()),
            filter = e("filter", d.filter, AppFilter.entries.toTypedArray()),
            closeAllBackground = o.optBoolean("closeAllBackground", d.closeAllBackground),
            autoDeck = o.optBoolean("autoDeck", d.autoDeck),
            autoHome = o.optBoolean("autoHome", d.autoHome),
            deckBrightnessOn = o.optBoolean("deckBrightnessOn", d.deckBrightnessOn),
            deckBrightness = o.optDouble("deckBrightness", d.deckBrightness.toDouble()).toFloat(),
            dimAfterSec = o.optInt("dimAfterSec", d.dimAfterSec),
            dimFactor = o.optDouble("dimFactor", d.dimFactor.toDouble()).toFloat(),
            offAfterMin = o.optInt("offAfterMin", d.offAfterMin),
            screenOffMethod = e("screenOffMethod", d.screenOffMethod, ScreenOffMethod.entries.toTypedArray()),
            sleepAfterMin = o.optInt("sleepAfterMin", d.sleepAfterMin),
            pixelShift = o.optBoolean("pixelShift", d.pixelShift),
            tapSounds = o.optBoolean("tapSounds", d.tapSounds),
        )
    }

    /**
     * The deck colors from before each page had its own, if they're still stored. Saving
     * settings drops them, so this only returns something until the first save.
     */
    fun legacyDeckLook(): Look? = runCatching {
        JSONObject(prefs.getString("v1", null) ?: return null).optJSONObject("deck")?.let { Look.fromJson(it) }
    }.getOrNull()

    fun save(s: Settings) {
        val o = JSONObject()
            .put("uiScale", s.uiScale.toDouble()).put("roundedText", s.roundedText)
            .put("home", s.home.toJson())
            .put("recentCount", s.recentCount).put("colorfulButtons", s.colorfulButtons)
            .put("clock", s.clock.name).put("batteryPercent", s.batteryPercent)
            .put("sort", s.sort.name).put("filter", s.filter.name)
            .put("closeAllBackground", s.closeAllBackground)
            .put("autoDeck", s.autoDeck).put("autoHome", s.autoHome)
            .put("deckBrightnessOn", s.deckBrightnessOn).put("deckBrightness", s.deckBrightness.toDouble())
            .put("dimAfterSec", s.dimAfterSec).put("dimFactor", s.dimFactor.toDouble())
            .put("offAfterMin", s.offAfterMin)
            .put("screenOffMethod", s.screenOffMethod.name).put("sleepAfterMin", s.sleepAfterMin)
            .put("pixelShift", s.pixelShift)
            .put("tapSounds", s.tapSounds)
        prefs.edit { putString("v1", o.toString()) }
    }
}

/** Per-app user choices: hidden from recents, hidden everywhere, and Games/Software overrides. */
data class AppPrefs(
    val hideRecent: Set<String> = emptySet(),
    val hideAll: Set<String> = emptySet(),
    val forceGame: Set<String> = emptySet(),
    val forceSoftware: Set<String> = emptySet(),
)

class AppPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("apps", Context.MODE_PRIVATE)

    fun load() = AppPrefs(
        hideRecent = prefs.getStringSet("hideRecent", null).orEmpty().toSet(),
        hideAll = prefs.getStringSet("hideAll", null).orEmpty().toSet(),
        forceGame = prefs.getStringSet("forceGame", null).orEmpty().toSet(),
        forceSoftware = prefs.getStringSet("forceSoftware", null).orEmpty().toSet(),
    )

    fun save(p: AppPrefs) = prefs.edit {
        putStringSet("hideRecent", p.hideRecent)
        putStringSet("hideAll", p.hideAll)
        putStringSet("forceGame", p.forceGame)
        putStringSet("forceSoftware", p.forceSoftware)
    }
}

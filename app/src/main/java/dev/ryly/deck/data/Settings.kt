package dev.ryly.deck.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONObject

enum class ClockFormat { AUTO, H12, H24 }
enum class AppSort { RECENT, MOST_USED, LEAST_USED, NAME, NEWEST }
enum class AppFilter { ALL, INSTALLED, SYSTEM, HIDDEN }
enum class ScreenOffMethod { BLANK, LOCK }
enum class RecentNames { FOCUSED, ALWAYS }
enum class PageDotsMode { SHOW, SWIPING, HIDE }
/** How long a press in Deck mode must be held to enter edit mode; LOCKED never enters it. */
enum class HoldToEdit(val ms: Long) { SHORT(400), LONG(1500), LOCKED(0) }
enum class StartScreen { HOME, DECK }
/** APP: Deck is a normal app, and Back from its first screen leaves it. HOME_APP: Deck is the home app. */
enum class RunMode { APP, HOME_APP }
enum class SwipeUp { NONE, DECK, SWITCHER }
enum class SwipeDown { NONE, NOTIFICATIONS, QUICK_SETTINGS }
/** How App switcher CPU percentages are scaled: 0..100% across all cores, or 100% per core. */
enum class CpuUsageMode { OVERALL, PER_CORE }

/** Quick bar buttons that can be hidden. Settings and Power always show. */
enum class QuickButton { DECK, SWITCHER, GALLERY, FILES, WIFI, BLUETOOTH, BRIGHTNESS, VOLUME }

/** UI scale range and step (Settings → Appearance). 100% is the RP5's look; see [dev.ryly.deck.ui.ScaledDensity]. */
const val UI_SCALE_MIN = 0.5f
const val UI_SCALE_MAX = 2f
const val UI_SCALE_STEP = 0.05f

/**
 * Before scale version 2, 100% was a box 1.25 times as big (726 dp short side), so a stored
 * scale is multiplied by this once to look the same.
 */
private const val SCALE_V1_TO_V2 = 0.8f

data class Settings(
    // Appearance
    val uiScale: Float = 1f,
    val roundedText: Boolean = false,
    /** False until onboarding finishes (or for installs from before it, true). */
    val onboarded: Boolean = false,
    val runMode: RunMode = RunMode.APP,
    // Home
    /** Home (the launcher screen) is used at all. Off: Deck opens straight to Deck mode, with no way to Home. */
    val useHome: Boolean = true,
    val home: Look = Look(),
    val recentCount: Int = 12,
    val recentNames: RecentNames = RecentNames.FOCUSED,
    /** The screen Deck opens to when it starts. */
    val startScreen: StartScreen = StartScreen.HOME,
    val colorfulButtons: Boolean = true,
    val hiddenQuickButtons: Set<QuickButton> = emptySet(),
    /** What swiping up on Home opens. */
    val swipeUp: SwipeUp = SwipeUp.DECK,
    /** What swiping down on Home opens. */
    val swipeDown: SwipeDown = SwipeDown.NOTIFICATIONS,
    /** The Home button: press twice for the App switcher, hold for the Quick sidebar. Needs Accessibility (sys/HomeButton.kt). */
    val homeButtonShortcuts: Boolean = true,
    val clock: ClockFormat = ClockFormat.AUTO,
    val batteryPercent: Boolean = true,
    val sort: AppSort = AppSort.RECENT,
    val filter: AppFilter = AppFilter.ALL,
    val closeAllBackground: Boolean = false,
    /** The App switcher shows each app's last screen (needs root, see sys/Access.kt); off shows big icons like Recents. */
    val switcherPreviews: Boolean = true,
    /** The App switcher's memory bar also shows what Android and other processes use, out of all RAM. */
    val switcherSystemRam: Boolean = false,
    /** The App switcher's memory bar shows cached apps in their own segment instead of counting them as free. */
    val switcherCachedRam: Boolean = false,
    /** How App switcher CPU usage is scaled: across all cores (0–100%) or per core (100% per core). */
    val switcherCpuMode: CpuUsageMode = CpuUsageMode.OVERALL,
    /** Albums (MediaStore relative paths) Gallery shows; null = the default, see [PhotoRepository.isDefaultAlbum]. */
    val galleryAlbums: Set<String>? = null,
    /** Gallery has asked which albums to show, the first time it opened. */
    val galleryAsked: Boolean = false,
    /** Launcher screen timeout in minutes (0 = follow Android's system timeout). */
    val homeOffAfterMin: Int = 5,
    val homeScreenOffMethod: ScreenOffMethod = ScreenOffMethod.BLANK,
    /** When blanking the launcher screen, lock/sleep the device after this many minutes (0 = never). */
    val homeSleepAfterMin: Int = 0,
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
    val pageDots: PageDotsMode = PageDotsMode.SHOW,
    val holdToEdit: HoldToEdit = HoldToEdit.SHORT,
    /** Turn the screen on when the deck is docked while asleep. Needs root. */
    val wakeOnDock: Boolean = false,
    /** Deck mode brightness between [nightFrom] and [nightUntil] (hours, 0..23). */
    val nightOn: Boolean = false,
    val nightBrightness: Float = 0.1f,
    val nightFrom: Int = 22,
    val nightUntil: Int = 7,
    /** Deck mode turns the screen off after a minute untouched between [offFrom] and [offUntil]. */
    val offScheduleOn: Boolean = false,
    val offFrom: Int = 23,
    val offUntil: Int = 7,
    /** Vibrate when a widget is tapped, at [hapticStrength] 0..1. */
    val haptics: Boolean = false,
    val hapticStrength: Float = 0.5f,
    /** The deck's own tap sounds; off is handy while streaming the screen with audio. */
    val tapSounds: Boolean = true,
    /** Deck mode plays its own toggle and press sounds instead of the system tap sound. */
    val deckSounds: Boolean = true,
    /** Volume of the Deck sounds, 0..1 of the system sound volume. */
    val deckSoundVolume: Float = 1f,
    /** Deck sounds play on the alarm stream (through DND) rather than the system sound one. */
    val deckSoundsAsAlarm: Boolean = true,
    // About
    /** Check GitHub for a new Deck on its own (sys/Updates.kt). Off: only Check now in About. */
    val updateChecks: Boolean = true,
    /** Install a downloaded update by itself while docked and the screen is blank or locked. */
    val updateWhenIdle: Boolean = false,
    /** Debug overlay with Deck's own CPU, memory and frame stats. */
    val showResourceUsage: Boolean = false,
    /** Debug: in the background, unload at once instead of after a minute. */
    val unloadNow: Boolean = false,
    /** Debug: free app icons as soon as Deck leaves the screen, so they load (and fade in) again. */
    val unloadIconsNow: Boolean = false,
    /** Debug: icons take an extra 300 ms to load, to check the placeholder and fade. */
    val slowIcons: Boolean = false,
)

/** True when [hour] falls between [from] and [until], wrapping past midnight. */
fun inHours(hour: Int, from: Int, until: Int) =
    if (from <= until) hour in from until until else hour >= from || hour < until

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Nothing was ever saved: a fresh install. */
    fun isFresh(): Boolean = !prefs.contains("v1")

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
                style = o.optString("style").takeIf { it in LOOK_STYLES } ?: "TonalSpot",
                theme = e(themeKey, ThemeMode.DARK, ThemeMode.entries.toTypedArray()),
                pureBlack = o.optBoolean("pureBlack", true),
            )
        }

        // An install from before onboarding has settings saved already.
        val existing = o.length() > 0
        val scale = o.optDouble("uiScale", d.uiScale.toDouble()).toFloat() *
            (if (o.has("uiScale") && o.optInt("scaleVersion", 1) < 2) SCALE_V1_TO_V2 else 1f)
        return Settings(
            uiScale = scale.coerceIn(UI_SCALE_MIN, UI_SCALE_MAX),
            onboarded = o.optBoolean("onboarded", existing),
            // Installs from before run modes were home apps.
            // Home app was called Kiosk.
            runMode = if (o.optString("runMode") == "KIOSK") RunMode.HOME_APP
            else e("runMode", if (existing) RunMode.HOME_APP else d.runMode, RunMode.entries.toTypedArray()),
            useHome = o.optBoolean("useHome", d.useHome),
            roundedText = o.optBoolean("roundedText", d.roundedText),
            home = o.optJSONObject("home")?.let { lookFromJson(it) } ?: legacy("launcherTheme"),
            recentCount = o.optInt("recentCount", d.recentCount),
            recentNames = e("recentNames", d.recentNames, RecentNames.entries.toTypedArray()),
            startScreen = e("startScreen", d.startScreen, StartScreen.entries.toTypedArray()),
            colorfulButtons = o.optBoolean("colorfulButtons", d.colorfulButtons),
            hiddenQuickButtons = o.optJSONArray("hiddenQuickButtons")?.let { a ->
                (0 until a.length()).mapNotNull { i -> QuickButton.entries.firstOrNull { it.name == a.optString(i) } }.toSet()
            } ?: d.hiddenQuickButtons,
            swipeUp = e("swipeUp", d.swipeUp, SwipeUp.entries.toTypedArray()),
            swipeDown = e("swipeDown", d.swipeDown, SwipeDown.entries.toTypedArray()),
            homeButtonShortcuts = o.optBoolean("homeButtonShortcuts", d.homeButtonShortcuts),
            clock = e("clock", d.clock, ClockFormat.entries.toTypedArray()),
            batteryPercent = o.optBoolean("batteryPercent", d.batteryPercent),
            sort = e("sort", d.sort, AppSort.entries.toTypedArray()),
            filter = e("filter", d.filter, AppFilter.entries.toTypedArray()),
            closeAllBackground = o.optBoolean("closeAllBackground", d.closeAllBackground),
            switcherPreviews = o.optBoolean("switcherPreviews", d.switcherPreviews),
            switcherSystemRam = o.optBoolean("switcherSystemRam", d.switcherSystemRam),
            switcherCachedRam = o.optBoolean("switcherCachedRam", d.switcherCachedRam),
            switcherCpuMode = e("switcherCpuMode", d.switcherCpuMode, CpuUsageMode.entries.toTypedArray()),
            galleryAlbums = o.optJSONArray("galleryAlbums")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }
                ?: d.galleryAlbums,
            galleryAsked = o.optBoolean("galleryAsked", existing),
            homeOffAfterMin = o.optInt("homeOffAfterMin", d.homeOffAfterMin),
            homeScreenOffMethod = e("homeScreenOffMethod", d.homeScreenOffMethod, ScreenOffMethod.entries.toTypedArray()),
            homeSleepAfterMin = o.optInt("homeSleepAfterMin", d.homeSleepAfterMin),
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
            pageDots = e("pageDots", d.pageDots, PageDotsMode.entries.toTypedArray()),
            holdToEdit = e("holdToEdit", d.holdToEdit, HoldToEdit.entries.toTypedArray()),
            wakeOnDock = o.optBoolean("wakeOnDock", d.wakeOnDock),
            nightOn = o.optBoolean("nightOn", d.nightOn),
            nightBrightness = o.optDouble("nightBrightness", d.nightBrightness.toDouble()).toFloat(),
            nightFrom = o.optInt("nightFrom", d.nightFrom),
            nightUntil = o.optInt("nightUntil", d.nightUntil),
            offScheduleOn = o.optBoolean("offScheduleOn", d.offScheduleOn),
            offFrom = o.optInt("offFrom", d.offFrom),
            offUntil = o.optInt("offUntil", d.offUntil),
            haptics = o.optBoolean("haptics", d.haptics),
            hapticStrength = o.optDouble("hapticStrength", d.hapticStrength.toDouble()).toFloat(),
            tapSounds = o.optBoolean("tapSounds", d.tapSounds),
            deckSounds = o.optBoolean("deckSounds", d.deckSounds),
            deckSoundsAsAlarm = o.optBoolean("deckSoundsAsAlarm", d.deckSoundsAsAlarm),
            deckSoundVolume = o.optDouble("deckSoundVolume", d.deckSoundVolume.toDouble()).toFloat(),
            updateChecks = o.optBoolean("updateChecks", d.updateChecks),
            updateWhenIdle = o.optBoolean("updateWhenIdle", d.updateWhenIdle),
            showResourceUsage = o.optBoolean("showResourceUsage", d.showResourceUsage),
            unloadNow = o.optBoolean("unloadNow", d.unloadNow),
            unloadIconsNow = o.optBoolean("unloadIconsNow", d.unloadIconsNow),
            slowIcons = o.optBoolean("slowIcons", d.slowIcons),
        )
    }

    /**
     * The deck colors from before each page had its own, if they're still stored. Saving
     * settings drops them, so this only returns something until the first save.
     */
    fun legacyDeckLook(): Look? = runCatching {
        JSONObject(prefs.getString("v1", null) ?: return null).optJSONObject("deck")?.let { lookFromJson(it) }
    }.getOrNull()

    fun save(s: Settings) {
        val o = JSONObject()
            .put("uiScale", s.uiScale.toDouble()).put("scaleVersion", 2).put("roundedText", s.roundedText)
            .put("onboarded", s.onboarded).put("runMode", s.runMode.name).put("useHome", s.useHome)
            .put("home", s.home.toJson())
            .put("recentCount", s.recentCount).put("recentNames", s.recentNames.name).put("startScreen", s.startScreen.name).put("colorfulButtons", s.colorfulButtons)
            .put("hiddenQuickButtons", org.json.JSONArray(s.hiddenQuickButtons.map { it.name }))
            .put("swipeUp", s.swipeUp.name).put("swipeDown", s.swipeDown.name)
            .put("homeButtonShortcuts", s.homeButtonShortcuts)
            .put("clock", s.clock.name).put("batteryPercent", s.batteryPercent)
            .put("sort", s.sort.name).put("filter", s.filter.name)
            .put("closeAllBackground", s.closeAllBackground).put("switcherPreviews", s.switcherPreviews).put("switcherSystemRam", s.switcherSystemRam).put("switcherCachedRam", s.switcherCachedRam).put("switcherCpuMode", s.switcherCpuMode.name)
            .apply { s.galleryAlbums?.let { put("galleryAlbums", org.json.JSONArray(it.sorted())) } }
            .put("galleryAsked", s.galleryAsked)
            .put("homeOffAfterMin", s.homeOffAfterMin)
            .put("homeScreenOffMethod", s.homeScreenOffMethod.name)
            .put("homeSleepAfterMin", s.homeSleepAfterMin)
            .put("autoDeck", s.autoDeck).put("autoHome", s.autoHome)
            .put("deckBrightnessOn", s.deckBrightnessOn).put("deckBrightness", s.deckBrightness.toDouble())
            .put("dimAfterSec", s.dimAfterSec).put("dimFactor", s.dimFactor.toDouble())
            .put("offAfterMin", s.offAfterMin)
            .put("screenOffMethod", s.screenOffMethod.name).put("sleepAfterMin", s.sleepAfterMin)
            .put("pixelShift", s.pixelShift)
            .put("pageDots", s.pageDots.name).put("holdToEdit", s.holdToEdit.name).put("wakeOnDock", s.wakeOnDock)
            .put("nightOn", s.nightOn).put("nightBrightness", s.nightBrightness.toDouble())
            .put("nightFrom", s.nightFrom).put("nightUntil", s.nightUntil)
            .put("offScheduleOn", s.offScheduleOn).put("offFrom", s.offFrom).put("offUntil", s.offUntil)
            .put("haptics", s.haptics).put("hapticStrength", s.hapticStrength.toDouble())
            .put("tapSounds", s.tapSounds)
            .put("deckSounds", s.deckSounds)
            .put("deckSoundVolume", s.deckSoundVolume.toDouble())
            .put("deckSoundsAsAlarm", s.deckSoundsAsAlarm)
            .put("updateChecks", s.updateChecks)
            .put("updateWhenIdle", s.updateWhenIdle)
            .put("showResourceUsage", s.showResourceUsage)
            .put("unloadNow", s.unloadNow)
            .put("unloadIconsNow", s.unloadIconsNow)
            .put("slowIcons", s.slowIcons)
        prefs.edit { putString("v1", o.toString()) }
        appContext.contentResolver.notifyChange(ThemeProvider.URI, null)
    }

    companion object {
        /** The SharedPreferences file; Deck's accessibility service listens to it. */
        const val PREFS = "settings"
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

package dev.ryly.deck.tv

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.ui.common.openChoice

/** The full-screen layer on top. Home is always under the others. */
enum class Layer { HOME, SETTINGS }

/** An app's options popup, and the layer it was opened from. */
data class Options(val app: TvApp, val from: Layer)

/** The Home Quick bar's screen saver picker popup: only favorites, or all screen savers. */
enum class SaverPicker { FAVORITES, ALL }

/** A request to move focus to the cell for [key]; [n] makes a repeat request a new one. */
data class FocusTarget(val key: String, val n: Int)

/** Key of the All apps button under Home's apps, which turns into the Hidden apps divider. */
const val MORE_KEY = "more"

/** What's on screen, and Home's order. Lives as long as the activity. */
class TvState(
    val apps: TvApps,
    val home: HomeOrder,
    val settings: TvSettings,
    val buttons: ButtonStore,
    val device: TvDevice,
    val usage: TvUsage,
) {
    var layer by mutableStateOf(Layer.HOME)
    var options by mutableStateOf<Options?>(null)
    var saverPicker by mutableStateOf<SaverPicker?>(null)
    /** One of DeckTV's own screen savers is on, until any button wakes it. */
    var blank by mutableStateOf(false)

    /** Which of DeckTV's own screen savers [blank] shows. */
    var blankSaver by mutableStateOf(Saver.CLOCK)

    /** Settings' selected tab. Settings opens on its first tab, or on Setup to finish it. */
    var settingsTab by mutableStateOf(Tab.APPEARANCE)

    /** Setup isn't finished: the Home button service is off, so Home goes to Google TV's home screen. */
    val needsSetup get() = !device.homeButtonOn

    /** The popup that says where the Home button service is in Accessibility, before opening it. */
    var homeButtonHelp by mutableStateOf(false)

    /** Settings' "Press a button" capture popup for adding a remapped remote button. */
    var capturingButton by mutableStateOf(false)

    /** The remapped button currently open in Settings' button editor popup. */
    var editingButton by mutableStateOf<ButtonKey?>(null)

    /** Which gesture of [editingButton] is currently open in the action picker popup. */
    var pickingAction by mutableStateOf<PressKind?>(null)

    /** Which gesture of [editingButton] is currently open in the app picker popup. */
    var pickingApp by mutableStateOf<PressKind?>(null)

    /** The Screen savers screen, over Settings, which stays under it so Back returns to the same row. */
    var saversOpen by mutableStateOf(false)

    /** Live preview of Settings' Dim background slider over Home; null when not adjusting it. */
    var dimPreview by mutableStateOf<Float?>(null)

    fun openSettings() {
        settingsTab = if (needsSetup) Tab.SETUP else Tab.APPEARANCE
        layer = Layer.SETTINGS
    }

    /** Edit mode: OK picks a tile up and puts it down, the d-pad carries it. */
    var editing by mutableStateOf(false)
        private set
    var lifted by mutableStateOf<String?>(null)
        private set
    private var liftedFrom = -1

    /** The apps that aren't on Home show under it, after the Hidden apps divider. */
    var showHidden by mutableStateOf(false)
        private set

    var focusTarget by mutableStateOf<FocusTarget?>(null)
        private set

    /** Key of the Home cell with focus, last time Home had it. */
    var focused: String? = null

    private val byPkg by derivedStateOf { apps.all.associateBy { it.pkg } }

    /** Home's order as it works now: the automatic ones need Usage access, else it's Manual. */
    val order get() = if (usage.hasAccess) settings.order else AppOrder.MANUAL

    /** Home's apps, in [order]. Apps never opened or used keep their manual order, after the rest. */
    val homeApps by derivedStateOf {
        val manual = home.keys.mapNotNull { byPkg[it] }
        when (order) {
            AppOrder.MANUAL -> manual
            AppOrder.RECENT -> usage.lastOpened.let { m -> manual.sortedByDescending { m[it.pkg] ?: 0L } }
            AppOrder.MOST_USED -> usage.timeUsed.let { m -> manual.sortedByDescending { m[it.pkg] ?: 0L } }
        }
    }

    /** The apps that aren't on Home, most recently opened first, then by name. */
    val hiddenApps by derivedStateOf {
        val on = home.keys.toSet()
        val last = usage.lastOpened
        apps.all.filter { it.pkg !in on }
            .sortedWith(compareByDescending<TvApp> { last[it.pkg] ?: 0L }.thenBy { it.label.lowercase() })
    }

    /** Everything on Home, top to bottom. */
    val homeCells by derivedStateOf {
        val hidden = hiddenApps
        buildList<Cell> {
            homeApps.mapTo(this, ::AppCell)
            if (!editing && hidden.isNotEmpty()) {
                add(MoreCell(showHidden))
                if (showHidden) hidden.mapTo(this, ::AppCell)
            }
        }
    }

    fun isOnHome(app: TvApp) = app.pkg in home.keys

    fun launch(app: TvApp) {
        usage.opened(app.pkg)
        apps.launch(app)
    }

    /** Focuses [key]'s cell, in place of where a popup closing at the same time would put it. */
    fun focus(key: String) {
        focusTarget = FocusTarget(key, (focusTarget?.n ?: 0) + 1)
    }

    /** The All apps button: shows the hidden apps, and focuses the first. */
    fun openHidden() {
        val first = hiddenApps.firstOrNull() ?: return
        showHidden = true
        focus(first.pkg)
    }

    /** Hides them again; focus on one of them goes back to the All apps button. */
    fun closeHidden() {
        val wasIn = hiddenApps.any { it.pkg == focused }
        showHidden = false
        if (wasIn) focus(MORE_KEY)
    }

    fun startEditing(app: TvApp) {
        options = null
        showHidden = false
        editing = true
        focus(app.pkg)
    }

    fun stopEditing() {
        if (lifted != null) drop()
        editing = false
    }

    /** OK on a tile in edit mode: picks it up, or puts it down. */
    fun toggleLift(app: TvApp) {
        if (lifted == app.pkg) drop()
        else {
            lifted = app.pkg
            liftedFrom = home.keys.indexOf(app.pkg)
        }
    }

    fun drop() {
        lifted = null
        home.save()
    }

    /** Back while carrying a tile: it goes back where it was. */
    fun cancelLift() {
        val key = lifted ?: return
        home.move(home.keys.indexOf(key), liftedFrom)
        lifted = null
    }

    /** Carries the lifted tile [delta] places along Home's order (±1 sideways, ±4 a row). */
    fun moveLifted(delta: Int) {
        val key = lifted ?: return
        val from = home.keys.indexOf(key)
        val to = (from + delta).coerceIn(0, home.keys.lastIndex)
        // Past either end it stops at the first or last place (Down from a short last row).
        if (to != from) home.move(from, to)
    }

    /** Takes [app] off Home, and focuses the tile that took its place. */
    fun removeFromHome(app: TvApp) {
        val next = neighbor(homeApps, app) ?: MORE_KEY
        if (lifted == app.pkg) lifted = null
        home.remove(app.pkg)
        closeOptions(next)
    }

    /** Puts [app] on Home. Picked from the hidden apps, focus stays there, on the next one. */
    fun addToHome(app: TvApp) {
        val next = if (showHidden) neighbor(hiddenApps, app) ?: app.pkg else null
        // The last one: the divider goes, so the next hidden app doesn't open it again.
        if (hiddenApps.size <= 1) showHidden = false
        home.add(app.pkg)
        closeOptions(next)
    }

    /** Closes the options popup; on Home, focus then goes to [next] instead of back to its app. */
    private fun closeOptions(next: String?) {
        val fromHome = options?.from == Layer.HOME
        options = null
        if (fromHome && next != null) focus(next)
    }

    /** The app after [app] in [list], or before it at the end. */
    private fun neighbor(list: List<TvApp>, app: TvApp): String? {
        val i = list.indexOfFirst { it.pkg == app.pkg }
        return (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.pkg
    }

    /** Starts [saver], or one of the screen savers picked in Settings at random. DeckTV's Clock, if Google TV's won't start. */
    fun startScreenSaver(saver: Saver = settings.savers.random()) {
        if (saver == Saver.SYSTEM && device.startSystemSaver()) return
        blankSaver = if (saver == Saver.SYSTEM) Saver.CLOCK else saver
        blank = true
    }

    /** Pressing the Quick bar's Screen saver button: starts one or opens the picker, per Settings. */
    fun pressScreenSaver() {
        when (settings.saverButton) {
            SaverButton.START -> startScreenSaver()
            SaverButton.FAVORITES -> saverPicker = SaverPicker.FAVORITES
            SaverButton.ALL -> saverPicker = SaverPicker.ALL
        }
    }

    /** Picks [saver] from the screen saver popup: closes it and starts [saver]. */
    fun pickScreenSaver(saver: Saver) {
        saverPicker = null
        startScreenSaver(saver)
    }

    /** Display name for a remapped button action, resolving installed app names. */
    fun actionLabel(action: ButtonAction?): String = when (action) {
        null -> "Off"
        ButtonAction.Normal -> "Normal"
        ButtonAction.DoNothing -> "Do nothing"
        is ButtonAction.OpenApp -> byPkg[action.pkg]?.label ?: action.pkg
        ButtonAction.Home -> "Home"
        ButtonAction.LastApp -> "Last app"
        ButtonAction.Dashboard -> "Dashboard"
        ButtonAction.ScreenSaver -> "Screen saver"
        ButtonAction.ScreenSaverPicker -> "Pick screen saver"
        ButtonAction.GoogleHome -> "Google Home"
        ButtonAction.Sound -> "Sound"
        ButtonAction.Bluetooth -> "Bluetooth"
        ButtonAction.Wifi -> "Wi-Fi"
        ButtonAction.DeckSettings -> "DeckTV settings"
        ButtonAction.TvSettings -> "TV settings"
        ButtonAction.PlayPause -> "Play / Pause"
        ButtonAction.Mute -> "Mute"
    }

    /** The Home button: closes everything back to Home's first tile. */
    fun goHome() {
        options = null
        saverPicker = null
        openChoice = null
        homeButtonHelp = false
        capturingButton = false
        editingButton = null
        pickingAction = null
        pickingApp = null
        saversOpen = false
        dimPreview = null
        if (lifted != null) cancelLift()
        editing = false
        showHidden = false
        val wasHome = layer == Layer.HOME
        layer = Layer.HOME
        if (wasHome) focus(homeApps.firstOrNull()?.pkg ?: MORE_KEY)
    }
}

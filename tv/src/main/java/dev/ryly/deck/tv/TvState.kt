package dev.ryly.deck.tv

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.ui.common.openChoice

/** The full-screen layer on top. Home is always under the others. */
enum class Layer { HOME, SETTINGS }

/** An app's options popup, and the layer it was opened from; [fromRec]: from one of its recommendations. */
data class Options(val app: TvApp, val from: Layer, val fromRec: Boolean = false)

/** The Home Quick bar's screen saver picker popup: only favorites, or all screen savers. */
enum class SaverPicker { FAVORITES, ALL }

/** A request to move focus to the cell for [key]; [n] makes a repeat request a new one. */
data class FocusTarget(val key: String, val n: Int)

/** Key of the All apps button under Home's apps, which turns into the Hidden apps divider. */
const val MORE_KEY = "more"

/** Key of the row of recommendations above Home's apps. */
const val RECS_KEY = "recs"

/** Enough recommendations to scroll through, not so many the row never ends. */
private const val RECS_LIMIT = 40

/** What's on screen, and Home's order. Lives as long as the activity. */
class TvState(
    val apps: TvApps,
    val home: HomeOrder,
    val settings: TvSettings,
    val buttons: ButtonStore,
    val device: TvDevice,
    val usage: TvUsage,
    val recs: TvRecs,
) {
    var layer by mutableStateOf(Layer.HOME)
    var options by mutableStateOf<Options?>(null)
    var saverPicker by mutableStateOf<SaverPicker?>(null)
    /** One of DeckTV's own screen savers is on, until any button wakes it. */
    var blank by mutableStateOf(false)

    /** Which of DeckTV's own screen savers [blank] shows. */
    var blankSaver by mutableStateOf(Saver.CLOCK)

    /** The recommendation on screen in the Recommendations screen saver, while it shows. */
    var saverRec by mutableStateOf<RecCard?>(null)

    /** The key of the recommendation Home's row is to focus (RecsRow), until it has. */
    var recsGoTo by mutableStateOf<String?>(null)

    /** Settings' selected tab. Settings opens on its first tab, or on Setup to finish it. */
    var settingsTab by mutableStateOf(Tab.APPEARANCE)

    /** Setup isn't finished: the Home button service is off, so Home goes to Google TV's home screen. */
    val needsSetup get() = !device.homeButtonOn

    /** The popup that says where the Home button service is in Accessibility, before opening it. */
    var homeButtonHelp by mutableStateOf(false)

    /** The update popup is open (TvUpdates.kt). */
    var updatePopup by mutableStateOf(false)

    /** The What's new popup's notes: once after an update, or this version's from About. */
    var whatsNew by mutableStateOf<List<dev.ryly.deck.update.AppRelease>?>(null)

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
    var focused by mutableStateOf<String?>(null)

    /** Focus went up from the grid to the Quick bar, and hasn't come back. */
    var inBar by mutableStateOf(false)

    /** DeckTV isn't on screen: another app is (MainActivity's onStop to onStart). */
    var away by mutableStateOf(false)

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

    /** Every recommendation as it is now ([allRecs]), with Home's Show on Home setting on. */
    val recCards by derivedStateOf { if (settings.recs) allRecs else emptyList() }

    /**
     * Every recommendation as it is now, for Home and the Recommendations screen saver: from apps that
     * are on the TV and not hidden. Watch Next first, the most recently opened apps' first. Then the channels, the apps
     * taking turns in the same order (most recently opened, then most used), so no app's fill
     * the row. Each app's keep their own order. Only the kinds turned on in Settings, and a title
     * in both Watch Next and a channel once, where Watch Next has it.
     */
    val allRecs by derivedStateOf {
        if (!recs.hasAccess) return@derivedStateOf emptyList()
        val last = usage.lastOpened
        val used = usage.timeUsed
        val seen = HashSet<Pair<String, String>>()
        val cards = recs.all.mapNotNull { r ->
            if (!settings.shows(r.kind) || !recs.shows(r.pkg)) return@mapNotNull null
            val app = byPkg[r.pkg] ?: return@mapNotNull null
            RecCard(r, app).takeIf { seen.add(r.pkg to r.title.lowercase()) }
        }
        val byApp = compareByDescending<RecCard> { last[it.app.pkg] ?: 0L }.thenByDescending { used[it.app.pkg] ?: 0L }
        val (watchNext, channels) = cards.partition { it.rec.watchNext }
        // Grouped by app in that order, then one from each app in turn.
        val apps = channels.sortedWith(byApp).groupBy { it.app.pkg }.values
        val turns = buildList {
            var i = 0
            while (apps.any { i < it.size }) {
                apps.forEach { it.getOrNull(i)?.let(::add) }
                i++
            }
        }
        (watchNext.sortedWith(byApp) + turns).take(RECS_LIMIT)
    }

    /** The app has recommendations, or has them hidden: its options can show or hide them. */
    fun hasRecs(app: TvApp) = settings.recs && recs.hasAccess && (!recs.shows(app.pkg) || recs.all.any { it.pkg == app.pkg && settings.shows(it.kind) })

    /** Everything on Home, top to bottom. */
    val homeCells by derivedStateOf {
        val hidden = hiddenApps
        buildList<Cell> {
            if (!editing && shownRecs.isNotEmpty()) add(RecsCell(shownRecs))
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

    /**
     * The recommendations Home shows: [recCards], held while the user is moving along the row so
     * cards don't change or move under them ([recsHeld]), and taken up at the next safe moment
     * ([applyRecs], from MainActivity whenever either changes).
     */
    var shownRecs by mutableStateOf<List<RecCard>>(emptyList())
        private set

    /** The first [shownRecs] are in: Home waits for them, so the row doesn't pop in above the apps. */
    var recsReady by mutableStateOf(false)
        private set

    /** Bumped to send the row back to its first card (RecsRow), forgetting the card it was on. */
    var recsReset by mutableStateOf(0)
        private set

    /** The card the row's focus is on, or last was: its index in [shownRecs]. */
    var recIndex by mutableStateOf(0)

    /** Focus is on the row (or a popup from one of its cards), past its first card, while DeckTV is in use. */
    val recsHeld get() =
        !away && !blank && layer == Layer.HOME && !editing && focused == RECS_KEY && !inBar && recIndex > 0

    /** Focus is on the row itself, where a change of cards would take its card away. */
    private val onRecs get() = focused == RECS_KEY && !inBar

    /**
     * Shows [recCards] in place of [shownRecs], unless [recsHeld] (or [force]). Other cards, or
     * another order, send the row back to its first card ([reset], or else only when they differ);
     * focus on the row goes to that card. The same cards in the same order only update in place.
     */
    fun applyRecs(force: Boolean = false, reset: Boolean = false) {
        if (!apps.loaded || !recs.loaded) return
        recsReady = true
        if (recsHeld && !force) return
        val next = recCards
        val changed = next.map { it.rec.key } != shownRecs.map { it.rec.key }
        shownRecs = next
        if (!changed && !reset) return
        recIndex = 0
        recsReset++
        if (onRecs && next.isNotEmpty()) focus(RECS_KEY)
    }

    /** Back from another app: everything's read again (MainActivity), and the row starts over. */
    fun backHome() {
        away = false
        applyRecs(force = true, reset = true)
    }

    /** Opens a recommendation in its app, or the app if it won't open. */
    fun openRec(card: RecCard) {
        usage.opened(card.app.pkg)
        if (!recs.open(card.rec)) apps.launch(card.app)
    }

    /** Shows or hides [app]'s recommendations, from its options popup. */
    fun setRecsShown(app: TvApp, shown: Boolean) {
        val fromRec = options?.fromRec == true
        recs.setShown(app.pkg, shown)
        options = null
        // The user's own change: shown now. Hidden from one of its cards, focus stays where it
        // was, on the card that took its place (RecsRow), or goes to the first app.
        if (fromRec) {
            shownRecs = recCards
            focus(RECS_KEY.takeIf { shownRecs.isNotEmpty() } ?: homeApps.firstOrNull()?.pkg ?: MORE_KEY)
        } else applyRecs(force = true)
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

    /**
     * Closes the options popup; on Home, focus then goes to [next] instead of back to its app.
     * Opened from a recommendation, focus goes back to it, wherever its app went.
     */
    private fun closeOptions(next: String?) {
        val fromHome = options?.from == Layer.HOME && options?.fromRec != true
        options = null
        if (fromHome && next != null) focus(next)
    }

    /** The app after [app] in [list], or before it at the end. */
    private fun neighbor(list: List<TvApp>, app: TvApp): String? {
        val i = list.indexOfFirst { it.pkg == app.pkg }
        return (list.getOrNull(i + 1) ?: list.getOrNull(i - 1))?.pkg
    }

    /** Starts [saver], or one of the screen savers picked in Settings at random. DeckTV's Clock, if Google TV's won't start or there are no recommendations. */
    fun startScreenSaver(saver: Saver = settings.savers.random()) {
        if (saver == Saver.SYSTEM && device.startSystemSaver()) return
        saverRec = null
        blankSaver = when {
            saver == Saver.SYSTEM -> Saver.CLOCK
            saver == Saver.RECS && allRecs.isEmpty() -> Saver.CLOCK
            else -> saver
        }
        blank = true
    }

    /**
     * A button wakes the screen saver; [ok]: it was OK. On the Recommendations one, OK opens the one
     * on screen when Settings' Open with OK is on. When it's off, any button wakes it, and Home's row
     * focuses that one, if Home is in front.
     */
    fun wake(ok: Boolean) {
        blank = false
        val card = saverRec?.takeIf { blankSaver == Saver.RECS } ?: return
        saverRec = null
        if (settings.recsSaver.opens) {
            if (ok) openRec(card)
            return
        }
        if (layer != Layer.HOME || editing || options != null || saverPicker != null) return
        if (shownRecs.none { it.rec.key == card.rec.key }) return
        recsGoTo = card.rec.key
        focus(RECS_KEY)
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

    /** Where Home starts: the first recommendation, or the first app. */
    val homeStart get() = RECS_KEY.takeIf { shownRecs.isNotEmpty() } ?: homeApps.firstOrNull()?.pkg ?: MORE_KEY

    /** The Home button: closes everything back to Home's start ([homeStart]), with the recommendations from their first. */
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
        applyRecs(force = true, reset = true)
        if (wasHome) focus(homeStart)
    }
}

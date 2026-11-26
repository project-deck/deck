package dev.ryly.deck.tv

import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The full-screen layer on top. Home is always under the others. */
enum class Layer { HOME, ADD_APPS }

/** An app's options popup, and the layer it was opened from. */
data class Options(val app: TvApp, val from: Layer)

/** A request to move focus to the cell for [key]; [n] makes a repeat request a new one. */
data class FocusTarget(val key: String, val n: Int)

/** Key of the + tile at the end of Home. */
const val ADD_KEY = "+"

/** Key of the All apps button under Home's apps, which turns into the Hidden apps divider. */
const val MORE_KEY = "more"

/** What's on screen, and Home's order. Lives as long as the activity. */
class TvState(val apps: TvApps, val home: HomeOrder) {
    var layer by mutableStateOf(Layer.HOME)
    var options by mutableStateOf<Options?>(null)
    var blank by mutableStateOf(false)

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

    /** Home's apps, in order. */
    val homeApps by derivedStateOf { home.keys.mapNotNull { byPkg[it] } }

    /** Every app, by name. */
    val allApps by derivedStateOf { apps.all.sortedBy { it.label.lowercase() } }

    /** The apps that aren't on Home, by name. */
    val hiddenApps by derivedStateOf { home.keys.toSet().let { on -> allApps.filter { it.pkg !in on } } }

    /** Everything on Home, top to bottom. */
    val homeCells by derivedStateOf {
        val hidden = hiddenApps
        buildList<Cell> {
            homeApps.mapTo(this, ::AppCell)
            add(AddCell)
            if (!editing && hidden.isNotEmpty()) {
                add(MoreCell(showHidden))
                if (showHidden) hidden.mapTo(this, ::AppCell)
            }
        }
    }

    fun isOnHome(app: TvApp) = app.pkg in home.keys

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
        val next = neighbor(homeApps, app) ?: ADD_KEY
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

    /** The Home button: closes everything back to Home's first tile. */
    fun goHome() {
        options = null
        if (lifted != null) cancelLift()
        editing = false
        showHidden = false
        val wasHome = layer == Layer.HOME
        layer = Layer.HOME
        if (wasHome) focus(homeApps.firstOrNull()?.pkg ?: ADD_KEY)
    }
}

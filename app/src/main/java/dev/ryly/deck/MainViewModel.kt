package dev.ryly.deck

import android.app.Application
import android.os.SystemClock
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.ryly.deck.data.AppEntry
import dev.ryly.deck.data.AppFilter
import dev.ryly.deck.data.AppPrefs
import dev.ryly.deck.data.AppPrefsStore
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.AppSort
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.DeckStore
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Tone
import androidx.compose.ui.geometry.Offset
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PageInfo
import dev.ryly.deck.data.Plan
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.data.SwitcherApp
import dev.ryly.deck.data.SwitcherRepository
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.sys.DeviceState
import dev.ryly.deck.sys.Root
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Screen { LAUNCHER, DECK }

/** Light-out state of the deck: normal, dimmed backlight, or black. */
enum class Idle { AWAKE, DIM, OFF }

enum class SettingsSection { APPEARANCE, HOME, DECK, SETUP, ABOUT }

sealed interface Panel {
    data object Brightness : Panel
    data object Volume : Panel
    data object Power : Panel
    data class AppOptions(val app: AppEntry) : Panel
    data class HideApp(val app: AppEntry) : Panel
    /** [cell] is the empty grid cell that was tapped, if any. */
    data class AddWidget(val cell: Pair<Int, Int>? = null) : Panel
    /** Icon / app choosers for the widget editor. */
    data class PickIcon(val widget: Long) : Panel
    data class PickApp(val widget: Long) : Panel
    /** Colors of one deck page. */
    data class PageSettings(val page: Int) : Panel
    /** Confirms deleting a page that still has widgets. */
    data class DeletePage(val page: Int) : Panel
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val apps = AppRepository(app)
    val device = DeviceState(app)
    private val deckStore = DeckStore(app)
    private val settingsStore = SettingsStore(app)
    private val appPrefsStore = AppPrefsStore(app)

    var appList by mutableStateOf<List<AppEntry>>(emptyList()); private set
    var appPrefs by mutableStateOf(appPrefsStore.load()); private set
    var settings by mutableStateOf(settingsStore.load()); private set

    var screen by mutableStateOf(Screen.LAUNCHER)
    var allApps by mutableStateOf(false)
    var switcherOpen by mutableStateOf(false)
    var switcherItems by mutableStateOf<List<SwitcherApp>>(emptyList())
    var notificationsOpen by mutableStateOf(false)
    /** 0 = Games, 1 = Software. */
    var allAppsTab by mutableStateOf(0)
    var panel by mutableStateOf<Panel?>(null)
    var settingsOpen by mutableStateOf(false)
    var hiddenAppsOpen by mutableStateOf(false)
    var settingsSection by mutableStateOf(SettingsSection.APPEARANCE)
    var idle by mutableStateOf(Idle.AWAKE)

    var layout by mutableStateOf(loadLayout()); private set
    var editing by mutableStateOf(false)
    /** Widget whose sidebar editor is open. */
    var editingWidget by mutableStateOf<Long?>(null)
    var deckPage by mutableStateOf(0)
    /**
     * A widget waiting to be placed because the page it was added to is full ("overflow mode").
     * It isn't in the layout yet; if it came from the parked list it stays there until placed.
     */
    var pending by mutableStateOf<Widget?>(null); private set

    /** Bumped whenever the launcher should scroll back to its first tile. */
    var resetTick by mutableStateOf(0); private set
    /** Bumped when MainActivity handles a gamepad shortcut directly, so Compose leaves touch mode. */
    var gamepadTick by mutableStateOf(0); private set
    fun onGamepadKey() { gamepadTick++ }

    val recents by derivedStateOf {
        val p = appPrefs
        appList.filter { it.pkg !in p.hideRecent && it.pkg !in p.hideAll }.take(settings.recentCount)
    }

    fun isGame(a: AppEntry) = when (a.pkg) {
        in appPrefs.forceGame -> true
        in appPrefs.forceSoftware -> false
        else -> a.autoGame
    }

    /** Apps for an All-apps tab after the current filter and sort. */
    fun tabApps(games: Boolean, includeHidden: Boolean = false): List<AppEntry> {
        val p = appPrefs
        val s = settings
        val filtered = appList.filter { a ->
            isGame(a) == games && when (s.filter) {
                AppFilter.ALL -> includeHidden || a.pkg !in p.hideAll
                AppFilter.INSTALLED -> (includeHidden || a.pkg !in p.hideAll) && !a.system
                AppFilter.SYSTEM -> (includeHidden || a.pkg !in p.hideAll) && a.system
                AppFilter.HIDDEN -> a.pkg in p.hideAll || a.pkg in p.hideRecent
            }
        }
        return when (s.sort) {
            AppSort.RECENT -> filtered.sortedByDescending { it.lastUsed }
            AppSort.MOST_USED -> filtered.sortedByDescending { it.usageMs }
            AppSort.LEAST_USED -> filtered.sortedBy { it.usageMs }
            AppSort.NAME -> filtered.sortedBy { it.label.lowercase() }
            AppSort.NEWEST -> filtered.sortedByDescending { it.installed }
        }
    }

    private var loadJob: Job? = null
    private var switcherJob: Job? = null
    private val unregisterApps = apps.registerChanges { pkg ->
        if (pkg.isNotEmpty()) apps.invalidate(pkg)
        refreshApps()
    }

    init {
        viewModelScope.launch {
            Root.ensurePermissions(app)
            refreshApps()
        }
    }

    fun refreshApps() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { appList = apps.load() }
    }

    fun launch(app: AppEntry) {
        apps.launch(app)
        allApps = false
        panel = null
    }

    /** True when the plain Home screen is visible with no overlay or panel on top. */
    val onPlainHome: Boolean
        get() = screen == Screen.LAUNCHER && !allApps && !switcherOpen && !notificationsOpen && !settingsOpen && panel == null

    /** Back on the plain launcher (e.g. returning from an app): put focus on the most recent app. */
    fun refocusHome() {
        if (onPlainHome) resetTick++
    }

    fun goHome() {
        allApps = false
        switcherOpen = false
        notificationsOpen = false
        panel = null
        settingsOpen = false
        hiddenAppsOpen = false
        editing = false
        editingWidget = null
        pending = null
        carry = null
        screen = Screen.LAUNCHER
        resetTick++
    }

    fun openDeck() {
        allApps = false
        switcherOpen = false
        notificationsOpen = false
        panel = null
        settingsOpen = false
        hiddenAppsOpen = false
        screen = Screen.DECK
    }

    fun openSwitcher() {
        switcherJob?.cancel()
        switcherJob = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val list = SwitcherRepository.load(ctx)
            switcherItems = list
            switcherOpen = true
            for (app in list) {
                val tid = app.taskId ?: continue
                val bmp = SwitcherRepository.loadPreview(tid) ?: continue
                switcherItems = switcherItems.map { if (it.pkg == app.pkg) it.copy(preview = bmp) else it }
            }
        }
    }

    fun openSettings(section: SettingsSection) {
        panel = null
        editingWidget = null
        settingsSection = section
        settingsOpen = true
    }

    // --- app prefs ----------------------------------------------------------

    private fun commitApps(p: AppPrefs) {
        appPrefs = p
        appPrefsStore.save(p)
    }

    /** Moves an app to the other All-apps tab (or back to auto when that matches). */
    fun moveTab(a: AppEntry) {
        val toGame = !isGame(a)
        val g = appPrefs.forceGame - a.pkg
        val s = appPrefs.forceSoftware - a.pkg
        commitApps(
            when {
                toGame == a.autoGame -> appPrefs.copy(forceGame = g, forceSoftware = s)
                toGame -> appPrefs.copy(forceGame = g + a.pkg, forceSoftware = s)
                else -> appPrefs.copy(forceGame = g, forceSoftware = s + a.pkg)
            },
        )
    }

    fun hideRecent(a: AppEntry) = commitApps(appPrefs.copy(hideRecent = appPrefs.hideRecent + a.pkg))
    fun hideEverywhere(a: AppEntry) = commitApps(appPrefs.copy(hideAll = appPrefs.hideAll + a.pkg))
    fun unhide(a: AppEntry) = commitApps(appPrefs.copy(hideRecent = appPrefs.hideRecent - a.pkg, hideAll = appPrefs.hideAll - a.pkg))
    fun toggleHidden(a: AppEntry) = if (a.pkg in appPrefs.hideAll || a.pkg in appPrefs.hideRecent) unhide(a) else hideEverywhere(a)

    fun unhideAll() = commitApps(appPrefs.copy(hideRecent = emptySet(), hideAll = emptySet()))

    // --- settings -----------------------------------------------------------

    fun updateSettings(s: Settings) {
        settings = s
        settingsStore.save(s)
    }

    /** Deck brightness (perceptual), either the deck-only value or the system one. */
    val deckBrightness: Float get() = if (settings.deckBrightnessOn) settings.deckBrightness else device.brightness.value

    fun setDeckBrightness(v: Float) {
        if (settings.deckBrightnessOn) updateSettings(settings.copy(deckBrightness = v.coerceIn(0.02f, 1f)))
        else device.setBrightness(v)
    }

    /**
     * Before pages had their own colors there was one deck theme; carry it over to every page.
     * Done while loading because the view model may be created inside a composition, where
     * state can't be written.
     */
    private fun loadLayout(): DeckLayout {
        val l = deckStore.loadLayout()
        if (deckStore.hasPageInfo()) return l
        val old = settingsStore.legacyDeckLook()
        if (old == null || old == settings.home) return l
        return l.copy(pageInfo = l.pageInfo.map { it.copy(look = old) }).also(deckStore::saveLayout)
    }

    // --- deck pages ---------------------------------------------------------

    /** Colors of a deck page: its own, or Home's when it inherits. */
    fun pageLook(page: Int): Look = layout.pageInfo.getOrNull(page)?.look ?: settings.home

    /** [look] null = inherit from Home. */
    fun setPageLook(page: Int, look: Look?) {
        if (page !in 0 until layout.pages) return
        commit(layout.copy(pageInfo = layout.pageInfo.mapIndexed { i, p -> if (i == page) p.copy(look = look) else p }))
    }

    /** Adds an empty page right after the current one, with the same colors, and goes to it. */
    fun addPage() = addPage(record = true)

    private fun addPage(record: Boolean) {
        editingWidget = null
        val at = if (layout.pages == 0) 0 else deckPage + 1
        val look = if (layout.pages == 0) DeckLayout.DEFAULT.pageInfo[0].look else layout.pageInfo.getOrNull(deckPage)?.look
        commit(
            layout.copy(
                pageInfo = layout.pageInfo.toMutableList().apply { add(at, PageInfo(look = look)) },
                widgets = layout.widgets.map { if (it.page >= at) it.copy(page = it.page + 1) else it },
            ),
            record = record,
        )
        deckPage = at
    }

    /** Swaps the current page with its neighbor ([dir] -1 = left, +1 = right) and follows it. */
    fun movePage(dir: Int) {
        val a = deckPage
        val b = a + dir
        if (a !in 0 until layout.pages || b !in 0 until layout.pages) return
        val info = layout.pageInfo.toMutableList().apply { this[a] = layout.pageInfo[b]; this[b] = layout.pageInfo[a] }
        commit(
            layout.copy(
                pageInfo = info,
                widgets = layout.widgets.map {
                    when (it.page) { a -> it.copy(page = b); b -> it.copy(page = a); else -> it }
                },
            ),
        )
        deckPage = b
    }

    /** Deletes a page; asks first if it still has widgets. */
    fun requestRemovePage(page: Int) {
        if (layout.widgets.any { it.page == page }) panel = Panel.DeletePage(page) else removePage(page)
    }

    /**
     * Deletes a page; its widgets go to Recently removed. The last page can go too; the deck then
     * shows an empty state.
     */
    fun removePage(page: Int) {
        if (page !in 0 until layout.pages) return
        editingWidget = null
        val parked = layout.park(layout.onPage(page))
        commit(
            parked.copy(
                pageInfo = layout.pageInfo.filterIndexed { i, _ -> i != page },
                widgets = parked.widgets.map { if (it.page > page) it.copy(page = it.page - 1) else it },
            ),
        )
        deckPage = deckPage.coerceAtMost((layout.pages - 1).coerceAtLeast(0))
    }

    // --- deck editing -------------------------------------------------------

    private data class DeckSnapshot(val layout: DeckLayout, val page: Int)
    private val undoStack = ArrayDeque<DeckSnapshot>()
    private val redoStack = ArrayDeque<DeckSnapshot>()
    var canUndo by mutableStateOf(false); private set
    var canRedo by mutableStateOf(false); private set
    private var lastLabelEditId: Long? = null
    private var lastLabelEditMs: Long = 0L

    private fun syncHistory() {
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
    }

    private fun pushUndo() {
        undoStack.addLast(DeckSnapshot(layout, deckPage))
        while (undoStack.size > MAX_UNDO) undoStack.removeFirst()
        redoStack.clear()
        syncHistory()
    }

    private fun commit(l: DeckLayout, record: Boolean = true, coalesceLabelId: Long? = null) {
        if (l == layout) return
        if (record) {
            val now = SystemClock.uptimeMillis()
            val coalesce = coalesceLabelId != null &&
                coalesceLabelId == lastLabelEditId &&
                now - lastLabelEditMs < 2_000L &&
                undoStack.isNotEmpty()
            if (!coalesce) pushUndo() else { redoStack.clear(); syncHistory() }
            lastLabelEditId = coalesceLabelId
            lastLabelEditMs = if (coalesceLabelId != null) now else 0L
        }
        layout = l
        deckStore.saveLayout(l)
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        lastLabelEditId = null
        redoStack.addLast(DeckSnapshot(layout, deckPage))
        restore(prev)
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        lastLabelEditId = null
        undoStack.addLast(DeckSnapshot(layout, deckPage))
        restore(next)
    }

    private fun restore(s: DeckSnapshot) {
        layout = s.layout
        deckStore.saveLayout(s.layout)
        deckPage = s.page.coerceIn(0, (s.layout.pages - 1).coerceAtLeast(0))
        pending = null
        if (editingWidget != null && s.layout.widgets.none { it.id == editingWidget && it.page == deckPage }) editingWidget = null
        syncHistory()
    }

    fun updateWidget(w: Widget): Boolean {
        val old = layout.widgets.find { it.id == w.id } ?: return false
        val geometryChanged = old.x != w.x || old.y != w.y || old.w != w.w || old.h != w.h || old.page != w.page
        if (geometryChanged && !layout.fits(w)) return false
        val labelOnly = old.copy(label = w.label) == w
        commit(layout.replace(w), coalesceLabelId = if (labelOnly) w.id else null)
        return true
    }

    /** Commits the result of a drag or a placement (including any widgets it parked). */
    fun applyPlan(plan: Plan) = commit(plan.layout)

    /** A new widget of [type] with its default size and colors (labels start as flat white text). */
    fun newWidget(type: WidgetType) = Widget(
        id = System.nanoTime(), type = type, page = deckPage, x = 0, y = 0, w = type.defW, h = type.defH,
        color = if (type.kind == Kind.LABEL) "white" else "primary",
        opts = if (type.kind == Kind.LABEL) mapOf("tone" to Tone.FLAT.key!!) else emptyMap(),
    )

    /** Adds a new widget; see [insert]. */
    fun addWidget(type: WidgetType, cell: Pair<Int, Int>? = null): Widget? = insert(newWidget(type), cell)

    /** Brings a parked widget back with its settings; see [insert]. */
    fun addParked(w: Widget, cell: Pair<Int, Int>? = null): Widget? = insert(w, cell)

    /**
     * Puts [probe] on the current page: at [cell] if one was tapped, otherwise the first free
     * spot, at its own size, then its default size, then its smallest. If the page is full it
     * becomes [pending] instead (overflow mode) and this returns null.
     */
    private fun insert(probe: Widget, cell: Pair<Int, Int>?, record: Boolean = true): Widget? {
        var shouldRecord = record
        if (layout.pages == 0) {
            if (shouldRecord) { pushUndo(); shouldRecord = false }
            addPage(record = false)
        }
        val t = probe.type
        val sizes = listOf(
            probe.w.coerceIn(t.minW, layout.maxW(t)) to probe.h.coerceIn(t.minH, layout.maxH(t)),
            t.defW.coerceIn(t.minW, layout.maxW(t)) to t.defH.coerceIn(t.minH, layout.maxH(t)),
            t.minW to t.minH,
        ).distinct()
        val base = probe.copy(page = deckPage)
        fun put(w: Widget): Widget {
            commit(layout.copy(widgets = layout.widgets + w).unpark(w.id), record = shouldRecord)
            return w
        }
        // A tapped cell wins: the widget grows right/down from it, shifted back if it would hang off the grid.
        if (cell != null) {
            for ((w, h) in sizes) {
                val placed = base.copy(
                    x = cell.first.coerceAtMost(layout.cols - w).coerceAtLeast(0),
                    y = cell.second.coerceAtMost(layout.rows - h).coerceAtLeast(0),
                    w = w, h = h,
                )
                if (layout.fits(placed)) return put(placed)
            }
        }
        for ((w, h) in sizes) {
            val spot = layout.firstFree(deckPage, w, h, base) ?: continue
            return put(base.copy(x = spot.first, y = spot.second, w = w, h = h))
        }
        val (w, h) = sizes.first()
        editingWidget = null
        pending = base.copy(w = w, h = h)
        return null
    }

    /**
     * Drops [w] (moved, new, or parked) at its page and cell, making room as a drag does: push,
     * swap, shrink, then park whatever still doesn't fit.
     */
    fun placeWidget(w: Widget): Boolean {
        val plan = layout.place(w) ?: return false
        commit(plan.layout)
        return true
    }

    /** Overflow mode: drops the pending widget at [at] (page and cell), making room as a drag would. */
    fun placePending(at: Widget) {
        val p = pending ?: return
        if (placeWidget(at.copy(id = p.id))) pending = null
    }

    /**
     * A widget being dragged from the Add widget panel onto the deck. [window] is the finger in
     * window px; the deck screen follows it and places the widget when [released].
     */
    class Carry(val widget: Widget, start: Offset) {
        var window by mutableStateOf(start)
        var released by mutableStateOf(false)
    }

    var carry by mutableStateOf<Carry?>(null); private set

    /** Starts dragging [w] (new or parked) out of the Add widget panel, which hides meanwhile. */
    fun startCarry(w: Widget, at: Offset) {
        if (layout.pages == 0) addPage()
        val t = w.type
        editingWidget = null
        carry = Carry(
            w.copy(page = deckPage, w = w.w.coerceIn(t.minW, layout.maxW(t)), h = w.h.coerceIn(t.minH, layout.maxH(t))),
            at,
        )
    }

    /** The carried widget was dropped (placed or thrown away by the deck screen); close the panel. */
    fun endCarry() {
        carry = null
        panel = null
    }

    /** Overflow mode: puts the pending widget on a new page after the current one. */
    fun pendingToNewPage() {
        val p = pending ?: return
        pushUndo()
        addPage(record = false)
        pending = null
        insert(p, null, record = false)?.let { editingWidget = it.id }
    }

    /** Leaves overflow mode. A new widget is dropped; a parked one stays parked. */
    fun cancelPending() {
        pending = null
    }

    /** Takes a widget off the deck; it goes to Recently removed for a day. */
    fun removeWidget(id: Long) {
        if (editingWidget == id) editingWidget = null
        val w = layout.widgets.find { it.id == id } ?: return
        commit(layout.park(listOf(w)).pruned())
    }

    fun setTapSounds(on: Boolean) = updateSettings(settings.copy(tapSounds = on))

    fun setGrid(cols: Int, rows: Int) {
        if (cols == layout.cols && rows == layout.rows) return
        commit(layout.withGrid(cols.coerceIn(3, 8), rows.coerceIn(2, 5)))
        deckPage = deckPage.coerceAtMost((layout.pages - 1).coerceAtLeast(0))
    }

    override fun onCleared() {
        unregisterApps()
    }

    private companion object {
        const val MAX_UNDO = 50
    }
}

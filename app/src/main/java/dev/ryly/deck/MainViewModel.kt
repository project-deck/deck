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
import dev.ryly.deck.data.Photo
import dev.ryly.deck.data.PhotoRepository
import dev.ryly.deck.data.AppPrefsStore
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.AppSort
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.DeckStore
import dev.ryly.deck.data.Kind
import androidx.compose.ui.geometry.Offset
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.PageInfo
import dev.ryly.deck.data.Plan
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.sys.DeviceState
import androidx.compose.runtime.snapshotFlow
import dev.ryly.deck.link.DeckLink
import dev.ryly.deck.link.deckInfo
import dev.ryly.deck.protocol.toDto
import dev.ryly.deck.protocol.toLook
import dev.ryly.deck.protocol.toWidget
import dev.ryly.deck.protocol.DeckMsg
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.web.withPlugin
import dev.ryly.deck.web.haView
import dev.ryly.deck.web.ImageStore
import dev.ryly.deck.web.PluginRegistry
import dev.ryly.deck.web.SecretStore
import dev.ryly.deck.web.WebSources
import dev.ryly.deck.link.appIconPng
import dev.ryly.deck.protocol.AppLook
import dev.ryly.deck.protocol.DeckLive
import dev.ryly.deck.sys.Battery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

enum class Screen { LAUNCHER, DECK }

/** Light-out state of the deck: normal, dimmed backlight, or black. */
enum class Idle { AWAKE, DIM, OFF }

/** The settings tabs, in their order (L1 and R1 step through them). */
enum class SettingsSection { APPEARANCE, HOME, DECK, INTEGRATIONS, SETUP, ABOUT }

sealed interface Panel {
    data object Brightness : Panel
    data object Volume : Panel
    data object Power : Panel
    /** Confirms deleting Gallery photos. */
    data class DeletePhotos(val ids: List<Long>) : Panel
    /** Settings -> Screenshot albums: which albums Gallery shows. */
    data object GalleryAlbums : Panel
    /** Settings -> Quick bar buttons: which buttons the Quick bar shows. */
    data object QuickButtons : Panel
    data class AppOptions(val app: AppEntry) : Panel
    data class HideApp(val app: AppEntry) : Panel
    data class EditApp(val app: AppEntry) : Panel
    /** [cell] is the empty grid cell that was tapped, if any. [allRemoved]: showing every recently removed widget. */
    data class AddWidget(val cell: Pair<Int, Int>? = null, val allRemoved: Boolean = false) : Panel
    /** Icon / app choosers for the widget editor. */
    data class PickIcon(val widget: Long, val badge: Boolean = false) : Panel
    data class PickApp(val widget: Long) : Panel
    /** Home Assistant entity chooser for an HA widget. */
    data class PickEntity(val widget: Long) : Panel
    /** AI usage limit chooser for an AI usage widget. */
    data class PickAiLimit(val widget: Long) : Panel
    /** Multi-limit chooser for an AI overview widget. */
    data class PickAiLimits(val widget: Long) : Panel
    /** Quick action chips editor for an HA control card. */
    data class EditQuickChips(val widget: Long) : Panel
    /** Wizard for pairing a desktop companion. */
    data object AddDesktop : Panel
    /** Connecting a Home Assistant instance (new, or re-authenticating [instanceId]). */
    data class HaSetup(
        val instanceId: String? = null,
        val url: String? = null,
        val returnToAddWidget: Boolean = false,
    ) : Panel
    /** Adding a plugin by its address. */
    data class AddPlugin(val returnToAddWidget: Boolean = false) : Panel
    /** A new shell command on a command widget's desktop. */
    data class NewCommand(val widget: Long) : Panel
    /** Colors of one deck page. */
    data class PageSettings(val page: Int) : Panel
    /** Confirms deleting a page that still has widgets. */
    data class DeletePage(val page: Int) : Panel
    /** The update's notes and Update (sys/Updates.kt). */
    data object Update : Panel
    /** Release notes: once after an update, or this version's from Settings › About. */
    data class WhatsNew(val releases: List<dev.ryly.deck.update.AppRelease>) : Panel
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    val apps = AppRepository(app)
    val device = DeviceState(app)
    val sounds = dev.ryly.deck.sys.DeckSounds(app)
    private val deckStore = DeckStore(app)
    private val settingsStore = SettingsStore(app)
    private val appPrefsStore = AppPrefsStore(app)
    /** Paired desktops: actions out, layout snapshots out, edits in (see link/DeckLink.kt). */
    val link = DeckLink(app, viewModelScope, onEdit = { applyRemote(it) }, onMessage = { onDesktopMessage(it) })

    /** Secrets for web widgets; only their names reach desktops. */
    val secrets = SecretStore(app)
    private val images = ImageStore(app)

    init {
        // Icons sources name that aren't bundled are downloaded once and kept here.
        dev.ryly.deck.ui.common.DynamicIcons.cacheDir = java.io.File(app.filesDir, "icons").path
    }
    /** Web widgets and pictures: fetching, push, actions (see web/WebSources.kt). */
    val web = WebSources(app, viewModelScope, secrets, images, relay = { link.relay(it) })
    val plugins = PluginRegistry(app, viewModelScope, web.http, installed = {
        // Installed plugins, from each desktop; kept while it's away, marked as such.
        link.pcs.flatMap { pc ->
            val away = pc.status != dev.ryly.deck.link.LinkStatus.ONLINE
            pc.installed.map { ip ->
                dev.ryly.deck.web.PluginDto(
                    dev.ryly.deck.web.relayBase(pc.pc.id, ip.id), ip.manifest,
                    error = if (away) "${pc.pc.name} is offline" else if (ip.running) null else ip.error ?: "Stopped",
                    desktop = pc.pc.id,
                    name = ip.name,
                )
            }
        }
    })
    /** The activity is started (MainActivity sets it). */
    var foreground by mutableStateOf(false)
    /**
     * Deck mode's widgets are live (web widgets fetch, Home Assistant is connected, media is
     * polled): while Deck mode or Settings is on screen, for a minute after, and whenever a
     * desktop's window is open, so its editor shows them as they are. Off saves the work on Home,
     * in a game, or with the screen blank; coming back fetches everything at once.
     */
    var deckLive by mutableStateOf(true); private set

    var appList by mutableStateOf<List<AppEntry>>(emptyList()); private set
    var appPrefs by mutableStateOf(appPrefsStore.load()); private set
    var settings by mutableStateOf(settingsStore.load()); private set

    var screen by mutableStateOf(startScreen())

    /** The screen Deck opens to: Deck mode when Home is off or Start on says so. */
    private fun startScreen() =
        if (!settings.useHome || settings.startScreen == dev.ryly.deck.data.StartScreen.DECK) Screen.DECK else Screen.LAUNCHER

    /** The onboarding wizard is showing: on a fresh install, or from Settings → About → Run setup again. */
    var onboarding by mutableStateOf(!settings.onboarded); private set

    /**
     * Layout on show of the wizard. A fresh install's grid step lays out [DeckLayout.starter];
     * otherwise it spreads this onto the new grid, each time from the same start.
     */
    private var onboardingBase: DeckLayout? = null
    /** The wizard is showing on a fresh install: its grid step lays out the starter layout. */
    var onboardingFresh = false; private set

    fun startOnboarding() {
        goHome()
        onboardingBase = layout
        onboardingFresh = !deckStore.hasLayout()
        onboarding = true
    }

    /** Start (the gamepad's +) in the wizard: its Next. */
    var onboardingNextTick by mutableStateOf(0)

    /** The wizard's Done: Deck opens to its start screen. */
    fun finishOnboarding() {
        updateSettings(settings.copy(onboarded = true))
        onboarding = false
        onboardingBase = null
        goHome()
        screen = startScreen()
    }

    /**
     * The grid the wizard suggests for the screen at [scale]: as many cells as fit while they stay
     * about as big as the RP5's (6 × 3, 149 dp). Bigger screens get more, smaller ones fewer.
     */
    fun suggestedGrid(scale: Float): Pair<Int, Int> {
        val (w, h) = dev.ryly.deck.ui.UiScale.screenDp(getApplication(), scale)
        val sp = dev.ryly.deck.ui.common.DeckSpacing
        val gap = sp.GAP.value
        fun count(avail: Float, range: IntRange) =
            range.lastOrNull { n -> (avail - gap * (n - 1)) / n >= MIN_CELL_DP } ?: range.first
        val cols = count(w - 2 * sp.SIDE_PAD.value, DeckLayout.COLS)
        val rows = count(h - sp.TOP_PAD.value - sp.BOTTOM_PAD.value, DeckLayout.ROWS)
        return cols to rows
    }

    /** The wizard's grid step: lays the layout onto [cols] × [rows], without an undo step. */
    fun setOnboardingGrid(cols: Int, rows: Int) {
        val c = cols.coerceIn(DeckLayout.COLS)
        val r = rows.coerceIn(DeckLayout.ROWS)
        val next = if (onboardingFresh) DeckLayout.starter(c, r, "Hold to edit", home = settings.useHome)
        else (onboardingBase ?: layout).let { if (it.cols == c && it.rows == r) it else it.withGrid(c, r) }
        commit(next, record = false)
        deckPage = 0
    }
    var allApps by mutableStateOf(false)
    /** Home's App switcher. */
    val switcher = dev.ryly.deck.ui.SwitcherModel(app, viewModelScope, { settings }, { access })
    var switcherOpen: Boolean
        get() = switcher.open
        set(v) { switcher.open = v }
    var notificationsOpen by mutableStateOf(false)
    /** 0 = Games, 1 = Software. */
    var allAppsTab by mutableStateOf(0)
    var panel by mutableStateOf<Panel?>(null)
    var settingsOpen by mutableStateOf(false)
    /** What this device lets Deck do (see sys/Access.kt); UI hides or grays out the rest. */
    var access by mutableStateOf(dev.ryly.deck.sys.AccessState()); private set
    var hiddenAppsOpen by mutableStateOf(false)
    /** Which list the hidden apps picker edits: Recents only (true) or everywhere (false). */
    var hiddenAppsRecents by mutableStateOf(false)
    val photos = PhotoRepository(app)
    var galleryOpen by mutableStateOf(false)
    /** Every non-camera image, hidden albums included; refreshed each time Gallery opens. */
    var photoList by mutableStateOf<List<Photo>>(emptyList()); private set
    var settingsSection by mutableStateOf(SettingsSection.APPEARANCE)
    var idle by mutableStateOf(Idle.AWAKE)
    var brightnessPreview by mutableStateOf<Float?>(null)

    var layout by mutableStateOf(loadLayout()); private set
    var editing by mutableStateOf(false)
    /** Bumped when a hold tries to enter edit mode while Hold to edit is Locked; Deck mode shows a note. */
    var editLockedTick by mutableStateOf(0)
    /** Bumped when the disabled Home widget or triple swipe down is used while Home is disabled. */
    var homeDisabledTick by mutableStateOf(0); private set
    fun notifyHomeDisabled() { homeDisabledTick++ }
    /** True during the Night brightness hours; MainActivity updates it. */
    var night by mutableStateOf(false)
    /** True during the scheduled screen-off hours; MainActivity updates it. */
    var offHours by mutableStateOf(false)

    /** Edit mode from a hold in Deck mode, unless Hold to edit is Locked. Returns whether it opened. */
    fun requestEdit(): Boolean {
        if (settings.holdToEdit == dev.ryly.deck.data.HoldToEdit.LOCKED) { editLockedTick++; return false }
        editing = true
        return true
    }

    /** Settings › Deck › Edit layout: always allowed, even when Locked. */
    fun editLayout() {
        openDeck()
        editing = true
    }

    /** One tap's vibration at [strength] 0..1. */
    fun haptic(strength: Float = settings.hapticStrength) {
        val ctx = getApplication<Application>()
        val v = if (android.os.Build.VERSION.SDK_INT >= 31) {
            ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION") ctx.getSystemService(android.os.Vibrator::class.java)
        } ?: return
        if (!v.hasVibrator()) return
        val k = strength.coerceIn(0f, 1f)
        val effect = if (v.hasAmplitudeControl()) {
            android.os.VibrationEffect.createOneShot(20, (1 + k * 254).toInt())
        } else {
            // No amplitude control: a longer pulse feels stronger.
            android.os.VibrationEffect.createOneShot((8 + k * 32).toLong(), android.os.VibrationEffect.DEFAULT_AMPLITUDE)
        }
        runCatching { v.vibrate(effect) }
    }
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

    /** Whether anything on Home has focus; the launcher keeps this current. */
    var homeHasFocus = false
    /**
     * The Quick bar button that last opened something (its key), or null when a recent app, All
     * apps or the Notifications panel did. Home focuses it again on return (Files, Wi-Fi, Gallery...).
     */
    var homeButton: String? = null
    /** Home has focused its first app once since Deck started (see LauncherScreen). */
    var startFocused = false
    /** Bumped to put focus on the first recent app right away. */
    var focusFirstTick by mutableStateOf(0); private set
    fun focusFirstRecent() { focusFirstTick++ }
    /** Bumped when MainActivity handles a gamepad shortcut directly, so Compose leaves touch mode. */
    var gamepadTick by mutableStateOf(0); private set
    fun onGamepadKey() { gamepadTick++ }

    val recents by derivedStateOf {
        val p = appPrefs
        appList.filter { it.prefKey !in p.hideRecent && it.prefKey !in p.hideAll }.take(settings.recentCount)
    }

    fun isGame(a: AppEntry) = when (a.prefKey) {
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
                AppFilter.ALL -> includeHidden || a.prefKey !in p.hideAll
                AppFilter.INSTALLED -> (includeHidden || a.prefKey !in p.hideAll) && !a.system
                AppFilter.SYSTEM -> (includeHidden || a.prefKey !in p.hideAll) && a.system
                AppFilter.HIDDEN -> a.prefKey in p.hideAll || a.prefKey in p.hideRecent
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
    private val unregisterApps = apps.registerChanges { pkg ->
        if (pkg.isNotEmpty()) apps.invalidate(pkg)
        refreshApps()
    }

    init {
        if (onboarding) {
            onboardingBase = layout
            onboardingFresh = !deckStore.hasLayout()
            // A fresh install starts at the size that suits this screen.
            if (settingsStore.isFresh()) settings = settings.copy(uiScale = dev.ryly.deck.ui.UiScale.suggested(app))
        }
        dev.ryly.deck.sys.Access.init(app)
        dev.ryly.deck.sys.Updates.init(app)
        // Once after an update: what changed since the version that ran before.
        viewModelScope.launch {
            dev.ryly.deck.sys.Updates.whatsNew.collect {
                if (it.isNotEmpty() && settings.onboarded && panel == null) {
                    panel = Panel.WhatsNew(it)
                    dev.ryly.deck.sys.Updates.whatsNewSeen()
                }
            }
        }
        // Install when idle: the screen went blank.
        viewModelScope.launch { snapshotFlow { idle == Idle.OFF }.collect { if (it) installUpdateWhenIdle() } }
        dev.ryly.deck.sys.ShizukuShell.start(app)
        viewModelScope.launch { dev.ryly.deck.sys.Access.state.collect { access = it } }
        viewModelScope.launch {
            // Root found on an earlier start stays on while it's checked again in the background.
            dev.ryly.deck.sys.Access.verifyRoot(app)
            refreshApps()
        }
        link.start()
        startWeb()
        viewModelScope.launch {
            snapshotFlow {
                Triple(settings.uiScale, settings.clock, settings.roundedText) to
                    link.pcs.map { dev.ryly.deck.protocol.PairedDesktop(it.pc.id, it.pc.name) }
            }.collect { (s, pcs) ->
                link.setInfo(DeckMsg.Info(deckInfo(app, s.first, s.second, s.third, pcs)))
            }
        }
        // The deck's own widget state, so desktop editors draw them as they look here.
        viewModelScope.launch {
            val d = device
            val deviceFlow = combine(
                listOf(d.brightness, d.volume, d.wifiOn, d.btOn, d.dnd, d.playing, d.battery, d.mediaProgress),
            ) { it.toList() }
            val ownFlow = snapshotFlow {
                Triple(
                    if (settings.deckBrightnessOn) settings.deckBrightness else null,
                    settings.tapSounds,
                    layout.widgets.filter { it.type == WidgetType.APP }.mapNotNull { it.opt("app") }.toSet() to appList,
                )
            }
            // Per component: the icon it was made from, so a renamed app or a new icon is sent again.
            val icons = mutableMapOf<String, Pair<dev.ryly.deck.data.IconRef, AppLook>>()
            combine(deviceFlow, ownFlow) { ds, own -> ds to own }
                .collect { (ds, own) ->
                    val (deckBrightness, tapSounds, appsPair) = own
                    val (components, apps) = appsPair
                    val looks = components.mapNotNull { comp ->
                        val cn = android.content.ComponentName.unflattenFromString(comp)
                        val app = apps.find { it.component == cn && !it.isShortcut } ?: return@mapNotNull null
                        val cached = icons[comp]?.takeIf { it.first == app.icon && it.second.label == app.label }?.second
                        comp to (cached ?: AppLook(app.label, app.icon.get()?.let { withContext(Dispatchers.Default) { appIconPng(it) } })
                            .also { icons[comp] = app.icon to it })
                    }.toMap()
                    val battery = ds[6] as Battery
                    val mediaProg = ds[7] as dev.ryly.deck.sys.MediaProgress
                    link.pushLive(
                        DeckMsg.Live(
                            DeckLive(
                                brightness = deckBrightness ?: ds[0] as Float,
                                volume = ds[1] as Float,
                                volumeMax = device.maxVolume,
                                wifi = ds[2] as Boolean, bluetooth = ds[3] as Boolean, dnd = ds[4] as Boolean,
                                tapSounds = tapSounds, playing = ds[5] as Boolean,
                                mediaProgress = mediaProg.fraction, mediaDurationMs = mediaProg.durationMs,
                                battery = battery.level, plugged = battery.plugged,
                                apps = looks,
                            ),
                        ),
                    )
                }
        }
        // Every layout change (and page / history change) goes to connected desktops.
        viewModelScope.launch {
            snapshotFlow { DeckMsg.Layout(layout.toDto(), settings.home.toDto(), deckPage, canUndo, canRedo) }
                .collect { link.pushLayout(it) }
        }
    }

    fun refreshApps() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch { appList = apps.load() }
    }

    fun renameApp(app: AppEntry, name: String) {
        apps.custom.setName(app.key, name.takeIf { it != app.originalLabel })
        refreshApps()
    }

    fun setAppIcon(app: AppEntry, bytes: ByteArray?) {
        viewModelScope.launch {
            if (bytes != null && withContext(Dispatchers.IO) { apps.custom.setIcon(app.key, bytes) }) refreshApps()
        }
    }

    fun resetApp(app: AppEntry) {
        apps.custom.reset(app.key)
        refreshApps()
    }

    /** Weak ref to MainActivity's decor view, used to anchor the centered app-open scale-up. */
    var hostView: java.lang.ref.WeakReference<android.view.View>? = null
    /** True while an app launch transition is leaving Deck; drives the launcher exit scale, fade and blur. */
    var launching by mutableStateOf(false)
    /** Bumped on every launch so back-to-back launches restart the exit animation cleanly. */
    var launchTick by mutableStateOf(0); private set
    /** Close All apps once Deck is covered by the launched app, so Home doesn't flash underneath during exit. */
    private var closeAllAppsOnStop = false

    fun launch(app: AppEntry) {
        if (apps.launch(app, hostView?.get())) onAppLaunched()
    }

    fun launch(component: android.content.ComponentName) {
        if (apps.launch(component, hostView?.get())) onAppLaunched()
    }

    private fun onAppLaunched() {
        launching = true
        launchTick++
        panel = null
        if (allApps) closeAllAppsOnStop = true
    }

    /** Called when another app finishes covering Deck (MainActivity.onStop). */
    fun onStopped() {
        launching = false
        if (closeAllAppsOnStop) {
            allApps = false
            closeAllAppsOnStop = false
        }
    }

    /** Safety fallback if a launched activity never covered Deck. */
    fun finishLaunch() {
        launching = false
        closeAllAppsOnStop = false
    }

    /**
     * Deck mode or Home with nothing open on top: what the screen shows can be rebuilt from this
     * view model alone, so MainActivity may unload it in the background (nothing typed or
     * scrolled is lost).
     */
    val unloadable: Boolean
        get() = !allApps && !galleryOpen && !switcherOpen && !notificationsOpen && !settingsOpen && panel == null &&
            !hiddenAppsOpen && !editing && pending == null && carry == null && dev.ryly.deck.ui.common.openChoice == null

    /**
     * Frees what loads again when shown: decoded app icons, Gallery thumbnails, App switcher
     * previews and pictures. Called while Deck is in the background.
     */
    fun releaseMemory() {
        dev.ryly.deck.data.Icons.clear()
        photos.clearCache()
        switcher.dropPreviews()
        web.releasePictures()
    }

    /** True when the plain Home screen is visible with no overlay or panel on top. */
    val onPlainHome: Boolean
        get() = screen == Screen.LAUNCHER && !allApps && !galleryOpen && !switcherOpen && !notificationsOpen && !settingsOpen && !onboarding && panel == null

    /** Back on the plain launcher (e.g. returning from an app): put focus on the most recent app. */
    fun refocusHome() {
        if (onPlainHome) resetTick++
    }

    fun goHome() {
        launching = false
        closeAllAppsOnStop = false
        allApps = false
        switcherOpen = false
        notificationsOpen = false
        panel = null
        settingsOpen = false
        hiddenAppsOpen = false
        galleryOpen = false
        editing = false
        editingWidget = null
        pending = null
        carry = null
        screen = if (settings.useHome) Screen.LAUNCHER else Screen.DECK
        resetTick++
    }

    /** Pulls down Android's Quick Settings (see [dev.ryly.deck.sys.SystemActions.quickSettings]). */
    fun openQuickSettings() {
        viewModelScope.launch { dev.ryly.deck.sys.SystemActions.quickSettings(getApplication()) }
    }

    fun openDeck() {
        launching = false
        closeAllAppsOnStop = false
        allApps = false
        switcherOpen = false
        notificationsOpen = false
        panel = null
        settingsOpen = false
        hiddenAppsOpen = false
        galleryOpen = false
        screen = Screen.DECK
    }

    /**
     * Deck's own App switcher, or Android's recents when Deck can't list running apps. Only the
     * Quick bar's button gets focus back when it closes; opened any other way (a swipe), Home
     * keeps the focus it had. The Home button pressed twice opens its own, over any screen
     * ([dev.ryly.deck.ui.SwitcherOverlay]).
     */
    fun openSwitcher(fromQuickBar: Boolean = false) {
        if (!fromQuickBar) homeButton = null
        if (!access.ownSwitcher) {
            dev.ryly.deck.sys.SystemActions.systemRecents()
            return
        }
        // Quick bar taps wait briefly for the fresh list so cards don't reorder after opening;
        // a swipe-up already started loading on drag start and is mid-animation.
        if (fromQuickBar) switcher.openAfterLoad() else switcher.load(open = true)
    }

    fun openGallery() {
        galleryOpen = true
        refreshPhotos()
    }

    fun refreshPhotos() {
        viewModelScope.launch { photoList = photos.load() }
    }

    /** Bumped by X in Gallery. */
    var galleryDeleteTick by mutableStateOf(0)
    /** Android's delete request for photos the user confirmed; Gallery launches it (it needs an activity). */
    var deleteRequest by mutableStateOf<android.content.IntentSender?>(null)
    /** Bumped after photos are deleted, so Gallery leaves selection mode. */
    var photosDeleted by mutableStateOf(0); private set
    /** Bumped when a delete request finishes either way, so Gallery puts focus back. */
    var deleteFinished by mutableStateOf(0); private set
    private var deleting: Set<Long> = emptySet()

    /**
     * Deletes photos through MediaStore. With Manage media (granted through root) Android does it
     * without asking again; otherwise it shows its own confirmation too.
     */
    fun deletePhotos(ids: List<Long>) {
        val uris = photoList.filter { it.id in ids }.map { it.uri }
        if (uris.isEmpty()) return
        deleting = ids.toSet()
        deleteRequest = runCatching {
            android.provider.MediaStore.createDeleteRequest(getApplication<Application>().contentResolver, uris).intentSender
        }.getOrNull()
    }

    fun onDeleteResult(ok: Boolean) {
        deleteRequest = null
        if (ok) {
            photoList = photoList.filter { it.id !in deleting }
            photosDeleted++
        }
        deleting = emptySet()
        deleteFinished++
        refreshPhotos()
    }

    /** Drops a photo whose format turned out to be unsupported, so Gallery doesn't show an empty tile. */
    fun dropPhoto(id: Long) {
        photoList = photoList.filter { it.id != id }
    }

    fun albumShown(key: String) = settings.galleryAlbums?.contains(key) ?: PhotoRepository.isDefaultAlbum(key)

    /** Gallery's photos: only the albums picked in Settings -> Screenshot albums. */
    val galleryPhotos: List<Photo>
        get() = photoList.filter { albumShown(it.album) }

    fun setAlbumShown(key: String, shown: Boolean) {
        // The first change turns the default into an explicit list.
        val current = settings.galleryAlbums ?: photoList.map { it.album }.filter(PhotoRepository::isDefaultAlbum).toSet()
        updateSettings(settings.copy(galleryAlbums = if (shown) current + key else current - key))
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
        val g = appPrefs.forceGame - a.prefKey
        val s = appPrefs.forceSoftware - a.prefKey
        commitApps(
            when {
                toGame == a.autoGame -> appPrefs.copy(forceGame = g, forceSoftware = s)
                toGame -> appPrefs.copy(forceGame = g + a.prefKey, forceSoftware = s)
                else -> appPrefs.copy(forceGame = g, forceSoftware = s + a.prefKey)
            },
        )
    }

    fun hideRecent(a: AppEntry) = commitApps(appPrefs.copy(hideRecent = appPrefs.hideRecent + a.prefKey))
    fun hideEverywhere(a: AppEntry) = commitApps(appPrefs.copy(hideAll = appPrefs.hideAll + a.prefKey))
    fun unhide(a: AppEntry) = commitApps(appPrefs.copy(hideRecent = appPrefs.hideRecent - a.prefKey, hideAll = appPrefs.hideAll - a.prefKey))
    fun toggleHidden(a: AppEntry) = if (a.prefKey in appPrefs.hideAll || a.prefKey in appPrefs.hideRecent) unhide(a) else hideEverywhere(a)

    fun unhideAll() = commitApps(appPrefs.copy(hideRecent = emptySet(), hideAll = emptySet()))

    /** Hidden apps picker: toggles one list only, [recents] or everywhere. */
    fun toggleHiddenIn(a: AppEntry, recents: Boolean) = commitApps(
        if (recents) appPrefs.copy(hideRecent = appPrefs.hideRecent.let { if (a.prefKey in it) it - a.prefKey else it + a.prefKey })
        else appPrefs.copy(hideAll = appPrefs.hideAll.let { if (a.prefKey in it) it - a.prefKey else it + a.prefKey }),
    )
    fun unhideAllIn(recents: Boolean) =
        commitApps(if (recents) appPrefs.copy(hideRecent = emptySet()) else appPrefs.copy(hideAll = emptySet()))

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
    fun movePage(dir: Int) = movePage(deckPage, dir)

    /** Swaps page [a] with its neighbor; the deck keeps showing the same page. */
    private fun movePage(a: Int, dir: Int) {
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
        deckPage = when (deckPage) { a -> b; b -> a; else -> deckPage }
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
        // A page before the shown one went (from a desktop editor): keep showing the same page.
        val shown = if (page < deckPage) deckPage - 1 else deckPage
        deckPage = shown.coerceAtMost((layout.pages - 1).coerceAtLeast(0))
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

    /** Switches widget [w] to a compatible [target] view, adjusting size and shifting neighbors if needed. */
    fun switchWidgetView(w: Widget, target: WidgetType): Boolean {
        if (target == w.type) return true
        var switched = w.switchView(target, layout.cols, layout.rows)
        val haView = target.haView
        val entity = switched.opt("entity")
        if (haView != null && !entity.isNullOrBlank()) {
            switched = switched.withOpt("defIcon", dev.ryly.deck.web.haIcon(entity, haView))
        }
        return if (layout.fits(switched)) updateWidget(switched) else placeWidget(switched)
    }

    /** Commits the result of a drag or a placement (including any widgets it parked). */
    fun applyPlan(plan: Plan) = commit(plan.layout)

    /** A new widget of [type] with its default size and colors (labels start as flat white text). */
    fun newWidget(type: WidgetType) = dev.ryly.deck.data.newWidget(type, System.nanoTime(), deckPage)

    /** Adds a new widget; see [insert]. */
    fun addWidget(type: WidgetType, cell: Pair<Int, Int>? = null): Widget? = insert(newWidget(type), cell)

    /** Adds [w] (a fresh widget, e.g. one already pointed at a desktop); see [insert]. */
    fun addWidget(w: Widget, cell: Pair<Int, Int>? = null): Widget? = insert(w, cell)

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

    /** Copies widget [id] with its size, look and options into the nearest free spot. */
    fun duplicateWidget(id: Long): Widget? {
        val src = layout.widgets.find { it.id == id } ?: return null
        val copy = src.copy(id = System.nanoTime())
        layout.firstFree(src.page, copy.w, copy.h, copy)?.let { (x, y) ->
            val placed = copy.copy(x = x, y = y)
            commit(layout.copy(widgets = layout.widgets + placed))
            if (editingWidget == id) editingWidget = placed.id
            return placed
        }
        for (p in 0 until layout.pages) {
            val spot = layout.firstFree(p, copy.w, copy.h, copy) ?: continue
            val placed = copy.copy(page = p, x = spot.first, y = spot.second)
            commit(layout.copy(widgets = layout.widgets + placed))
            deckPage = p
            if (editingWidget == id) editingWidget = placed.id
            return placed
        }
        pushUndo()
        addPage(record = false)
        val newPage = layout.pages - 1
        val placed = copy.copy(page = newPage, x = 0, y = 0)
        commit(layout.copy(widgets = layout.widgets + placed), record = false)
        deckPage = newPage
        if (editingWidget == id) editingWidget = placed.id
        return placed
    }

    /** Home on or off. Off: Deck mode is the only screen, so it goes there. */
    fun setUseHome(on: Boolean) {
        updateSettings(settings.copy(useHome = on, startScreen = if (on) settings.startScreen else dev.ryly.deck.data.StartScreen.DECK))
        if (!on) screen = Screen.DECK
    }

    fun setTapSounds(on: Boolean) = updateSettings(settings.copy(tapSounds = on))

    fun setShowResourceUsage(on: Boolean) = updateSettings(settings.copy(showResourceUsage = on))

    /** Settings › About › Install when idle: docked, and the screen blank or locked (MainActivity). */
    fun installUpdateWhenIdle() {
        val app = getApplication<Application>()
        if (settings.updateChecks && settings.updateWhenIdle && DeviceState.isDocked(app)) dev.ryly.deck.sys.Updates.installWhenIdle(app)
    }

    fun setGrid(cols: Int, rows: Int) {
        if (cols == layout.cols && rows == layout.rows) return
        commit(layout.withGrid(cols.coerceIn(DeckLayout.COLS), rows.coerceIn(DeckLayout.ROWS)))
        deckPage = deckPage.coerceAtMost((layout.pages - 1).coerceAtLeast(0))
    }

    // --- web widgets, pictures, plugins -------------------------------------------------

    private fun startWeb() {
        // Images no widget refers to any more (removed, or replaced) go at start, so undo keeps them for a session.
        images.gc((layout.widgets + layout.parked).mapNotNull { it.opt("src") }.filter { it.startsWith("file:") }.toSet())
        plugins.refresh()
        web.ha.start()
        // Plugin widgets run as their plugin's current manifest describes them.
        viewModelScope.launch {
            snapshotFlow { layout.widgets to plugins.all }.collect { (widgets, ps) -> web.sync(widgets.map { it.withPlugin(ps) }) }
        }
        // Deck mode's widgets refresh only while they're live (see deckLive).
        viewModelScope.launch {
            snapshotFlow { (foreground && idle != Idle.OFF && (screen == Screen.DECK || settingsOpen)) to link.watched }
                .collectLatest { (shown, watched) ->
                    if (shown || watched) deckLive = true
                    else { kotlinx.coroutines.delay(LIVE_AFTER_MS); deckLive = false }
                }
        }
        viewModelScope.launch { snapshotFlow { settings.slowIcons }.collect { dev.ryly.deck.data.Icons.slowMs = if (it) 300L else 0L } }
        viewModelScope.launch {
            snapshotFlow { deckLive }.collect { live ->
                web.setActive(live)
                web.ha.setActive(live)
                // A plugin may have changed while Deck mode was away.
                if (live) plugins.refreshIfOld()
                device.setMediaPolling(live)
                link.retain("active", DeckMsg.Active(live))
            }
        }
        // Looking for desktops and Home Assistant on the network is only for while Deck is on screen.
        viewModelScope.launch {
            snapshotFlow { foreground }.collect {
                link.setForeground(it)
                web.ha.setDiscovery(it)
                if (it) web.restorePictures()
            }
        }
        // What desktops need to draw web widgets and pictures, and to offer plugins and secrets.
        viewModelScope.launch {
            snapshotFlow { DeckMsg.Web(web.views.toMap(), web.offline.filterValues { it }.keys, web.problems.toMap()) }.collect { link.retain("web", it) }
        }
        viewModelScope.launch {
            var sent = emptyMap<Long, String>()
            snapshotFlow { web.thumbs.toMap() }.collect { now ->
                now.forEach { (id, data) -> link.retain("img:$id", DeckMsg.Image(id, data)) }
                (sent.keys - now.keys).forEach { link.drop("img:$it", DeckMsg.Image(it, null)) }
                sent = now
            }
        }
        viewModelScope.launch { snapshotFlow { plugins.all }.collect { link.retain("plugins", DeckMsg.Plugins(it)) } }
        viewModelScope.launch { snapshotFlow { secrets.names }.collect { link.retain("secrets", DeckMsg.Secrets(it)) } }
        viewModelScope.launch { snapshotFlow { web.ha.status }.collect { link.retain("ha", DeckMsg.Ha(it)) } }
    }

    private fun onDesktopMessage(m: PcMsg) {
        when (m) {
            is PcMsg.SetSecret -> secrets.set(m.name, m.value)
            is PcMsg.AddPlugin -> plugins.add(m.url)
            is PcMsg.RemovePlugin -> plugins.remove(m.url)
            PcMsg.RefreshPlugins -> plugins.refresh()
            is PcMsg.SetImage -> setPicture(m.id, runCatching { java.util.Base64.getDecoder().decode(m.data) }.getOrNull())
            is PcMsg.RefreshWidget -> web.refresh(m.id)
            is PcMsg.SetHa -> {
                val url = dev.ryly.deck.web.haBaseUrl(m.url)
                val token = m.token
                if (url != null && token != null) viewModelScope.launch { web.ha.useToken(url, token, m.id) }
            }
            is PcMsg.HaLogin -> dev.ryly.deck.web.haBaseUrl(m.url)?.let { url -> viewModelScope.launch { web.ha.signIn(url, m.clientId, m.code, m.id) } }
            is PcMsg.HaSignOut -> web.ha.signOut(m.id)
            is PcMsg.HaListEntities -> viewModelScope.launch {
                val targetId = m.id ?: web.ha.status.allInstances.firstOrNull()?.id
                val r = web.ha.entities(targetId)
                link.retain("ha.entities:${targetId.orEmpty()}", DeckMsg.HaEntities(r.getOrDefault(emptyList()), r.exceptionOrNull()?.message, targetId))
            }
            else -> {}
        }
    }

    /** Stores [bytes] and shows them in picture widget [id] (an ordinary, undoable change). */
    fun setPicture(id: Long, bytes: ByteArray?) {
        bytes ?: return
        viewModelScope.launch {
            val src = withContext(Dispatchers.IO) { images.save(bytes) } ?: return@launch
            layout.widgets.find { it.id == id && it.type == WidgetType.PICTURE }?.let { updateWidget(it.withOpt("src", src)) }
        }
    }

    // --- remote editing (desktop companion) ---------------------------------------------

    /** Applies a change asked for by a desktop editor; the new layout goes back to it through [link]. */
    private fun applyRemote(op: EditOp) {
        when (op) {
            is EditOp.Place -> op.widget.toWidget()?.let { placeWidget(it) }
            is EditOp.Add -> {
                val t = runCatching { WidgetType.valueOf(op.type) }.getOrNull() ?: return
                if (layout.pages == 0) addPageAt(0)
                val page = op.page.coerceIn(0, layout.pages - 1)
                val base = newWidget(t).let { it.copy(page = page, opts = it.opts + op.opts) }
                // A size from the editor (plugin widgets say theirs), within the type's limits.
                val w = (op.w ?: base.w).coerceIn(t.minW, layout.maxW(t))
                val h = (op.h ?: base.h).coerceIn(t.minH, layout.maxH(t))
                val (x, y) = if (op.x != null && op.y != null) op.x!! to op.y!! else layout.firstFree(page, w, h, base) ?: (0 to 0)
                placeWidget(base.copy(x = x.coerceIn(0, layout.cols - w), y = y.coerceIn(0, layout.rows - h), w = w, h = h))
            }
            is EditOp.Update -> {
                val old = layout.widgets.find { it.id == op.widget.id } ?: return
                val n = op.widget
                updateWidget(old.copy(label = n.label.take(if (old.type.kind == Kind.LABEL) 40 else 24), color = n.color, shape = n.shape, showLabel = n.showLabel, opts = n.opts))
            }
            is EditOp.Remove -> removeWidget(op.id)
            is EditOp.Duplicate -> duplicateWidget(op.id)
            is EditOp.AddPage -> addPageAt((op.after + 1).coerceIn(0, layout.pages))
            is EditOp.RemovePage -> removePage(op.page)
            is EditOp.MovePage -> movePage(op.page, op.dir)
            is EditOp.PageLook -> setPageLook(op.page, op.look?.toLook())
            is EditOp.ShowPage -> if (op.page in 0 until layout.pages) deckPage = op.page
            is EditOp.Grid -> setGrid(op.cols, op.rows)
            EditOp.Undo -> undo()
            EditOp.Redo -> redo()
        }
    }

    /** Inserts an empty page at [at] with its left neighbor's colors, without changing which page is shown. */
    private fun addPageAt(at: Int) {
        val look = if (layout.pages == 0) DeckLayout.DEFAULT.pageInfo[0].look else layout.pageInfo.getOrNull((at - 1).coerceAtLeast(0))?.look
        commit(
            layout.copy(
                pageInfo = layout.pageInfo.toMutableList().apply { add(at, PageInfo(look = look)) },
                widgets = layout.widgets.map { if (it.page >= at) it.copy(page = it.page + 1) else it },
            ),
        )
        if (layout.pages > 1 && deckPage >= at) deckPage++
    }

    override fun onCleared() {
        unregisterApps()
        link.stop()
        sounds.release()
    }

    private companion object {
        const val MAX_UNDO = 50
        /** Smallest cell the wizard's suggested grid allows, in dp: a little under the RP5's 149. */
        const val MIN_CELL_DP = 142f
        /** How long Deck mode's widgets stay live after it leaves the screen. */
        const val LIVE_AFTER_MS = 60_000L
    }
}

package dev.ryly.deck

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.os.PowerManager
import androidx.compose.ui.platform.ComposeView
import kotlinx.coroutines.Job
import androidx.activity.ComponentActivity
import androidx.activity.addCallback
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.sys.DeviceState
import dev.ryly.deck.sys.Access
import dev.ryly.deck.sys.SystemActions
import dev.ryly.deck.ui.App
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    private var lastInput = SystemClock.uptimeMillis()
    private var swallowTouch = false
    private var swallowKey = -1
    // Deck touches are single-pointer; see dispatchPrimaryOnly.
    private var singleTouch = false
    private var primaryId = -1
    private var primaryLifted = false
    private var unloadJob: Job? = null
    /** The UI was let go of in the background ([unload]); onStart builds it again. */
    private var unloaded = false
    private val ui: ComposeView? get() = findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) as? ComposeView
    private val durationScaleListener = ValueAnimator.DurationScaleChangeListener { scale ->
        if (scale != 1f) overrideAnimatorDurationScale()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        hideSystemBars()

        // Keep process-local ValueAnimator/RippleDrawable animations at 1x despite the system
        // "Animator duration scale" developer option.
        overrideAnimatorDurationScale()
        ValueAnimator.registerDurationScaleChangeListener(durationScaleListener)

        // Back from the first screen: in App mode Deck goes to the background like any app; a
        // home app stays. Compose BackHandlers take priority over this.
        onBackPressedDispatcher.addCallback(this) {
            if (vm.settings.runMode == dev.ryly.deck.data.RunMode.APP) moveTaskToBack(true)
        }

        // Pin Compose's MotionDurationScale to 1x so the system animator duration scale doesn't
        // speed up or disable in-app motion.
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(
            coroutineContext = FixedMotionDurationScale,
            lifecycle = lifecycle,
        )
        window.decorView.compositionContext = recomposer
        setContent(parent = recomposer) { App(vm) }

        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { watchDock() } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.RESUMED) { watchIdle() } }
        lifecycleScope.launch {
            snapshotFlow {
                val st = vm.settings
                listOf(
                    vm.screen, vm.idle, st.dimFactor, st.deckBrightnessOn, st.deckBrightness, st.homeOffAfterMin, vm.brightnessPreview,
                    vm.night && st.nightOn, st.nightBrightness,
                )
            }.collect { applyWindow() }
        }
        // System brightness is a StateFlow, not snapshot state; dimming is relative to it.
        lifecycleScope.launch {
            vm.device.brightness.collect { if (vm.idle == Idle.DIM) applyWindow() }
        }
        // Night brightness and screen-off hours: checked every half minute while Deck is on
        // screen, right away when it comes back, and when their hours change, so a new From or
        // Until shows at once.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                snapshotFlow { vm.settings.let { listOf(it.nightFrom, it.nightUntil, it.offFrom, it.offUntil) } }
                    .collectLatest { (nightFrom, nightUntil, offFrom, offUntil) ->
                        while (true) {
                            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
                            vm.night = dev.ryly.deck.data.inHours(hour, nightFrom, nightUntil)
                            vm.offHours = dev.ryly.deck.data.inHours(hour, offFrom, offUntil)
                            delay(30_000)
                        }
                    }
            }
        }
        // Wake on dock: USB power turns the screen on, even while the deck sleeps (the activity
        // isn't resumed then, so the dock watcher below doesn't run).
        registerReceiver(powerReceiver, android.content.IntentFilter(Intent.ACTION_POWER_CONNECTED))
    }

    private val powerReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context, intent: Intent) {
            if (!vm.settings.wakeOnDock) return
            val pm = getSystemService(android.os.PowerManager::class.java)
            if (pm?.isInteractive == true) return
            lifecycleScope.launch { SystemActions.wake(this@MainActivity) }
        }
    }

    override fun onStart() {
        super.onStart()
        unloadJob?.cancel()
        if (unloaded) {
            unloaded = false
            ui?.setContent { App(vm) }
        }
        vm.device.start()
        vm.foreground = true
    }

    override fun onStop() {
        vm.foreground = false
        vm.device.stop()
        // Another app came to the front: let go of the UI after a while. Not when the screen
        // just turned off, so Deck mode is back at once when it wakes.
        if (getSystemService(PowerManager::class.java)?.isInteractive != false) {
            // Not Main.immediate: unload() waits until Deck has actually stopped.
            val after = if (vm.settings.unloadNow) 0L else UNLOAD_AFTER_MS
            unloadJob = lifecycleScope.launch(kotlinx.coroutines.Dispatchers.Main) { delay(after); unload() }
        }
        // Debug (Settings › About): icons load again, and fade in, on return.
        if (vm.settings.unloadIconsNow) dev.ryly.deck.data.Icons.clear(redraw = true)
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Android is short of memory while Deck is out of sight: let go now.
        @Suppress("DEPRECATION")
        if (level >= TRIM_MEMORY_BACKGROUND && !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            unloadJob?.cancel()
            unload()
        }
    }

    /**
     * While another app (a game) runs: drops Home or Deck mode's UI, when nothing open on it
     * would be lost, and frees the icons and images it loaded. Everything comes back on return:
     * the screen from the view model, and the images fade in as they load.
     */
    private fun unload() {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (!unloaded && vm.unloadable) {
            ui?.disposeComposition()
            unloaded = true
        }
        vm.releaseMemory()
        // The bitmaps only go with a garbage collection; nothing's on screen, so ask for one now.
        Runtime.getRuntime().gc()
    }

    override fun onDestroy() {
        ValueAnimator.unregisterDurationScaleChangeListener(durationScaleListener)
        runCatching { unregisterReceiver(powerReceiver) }
        super.onDestroy()
    }

    override fun onPause() {
        dev.ryly.deck.sys.HomeButton.deckInFront = false
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        dev.ryly.deck.sys.HomeButton.deckInFront = true
        hideSystemBars()
        Access.refresh(this)
        lastInput = SystemClock.uptimeMillis()
        vm.idle = Idle.AWAKE
        vm.refreshApps()
        vm.refocusHome()
        if (vm.settings.autoHome && vm.screen == Screen.DECK && !DeviceState.isDocked(this)) vm.goHome()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Home button pressed while we're already the home task. On Home itself, with Home button
        // shortcuts on, a second press may follow (sys/HomeButton.kt): focus waits for it.
        if (intent.hasCategory(Intent.CATEGORY_HOME)) {
            val shortcuts = vm.access.accessibility && vm.settings.homeButtonShortcuts
            val wait = if (shortcuts && vm.foreground && vm.onPlainHome) HOME_FOCUS_WAIT_MS else 0L
            vm.goHome(wait)
            // The switcher's list loads meanwhile, so it opens with the apps where they'll stay.
            if (wait > 0) vm.switcher.load()
        }
        // The Home button pressed twice (sys/HomeButton.kt): the first press already came home.
        if (intent.action == dev.ryly.deck.sys.HomeButton.ACTION_SWITCHER && !vm.onboarding) vm.openSwitcher()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    private fun hideSystemBars() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    /** Polls the USB presence node (cheap sysfs read) and reacts to edges only. */
    private suspend fun watchDock() {
        var stable = DeviceState.isDocked(this)
        var candidate = stable
        var count = 0
        while (true) {
            delay(500)
            val now = DeviceState.isDocked(this)
            if (now == candidate) count++ else { candidate = now; count = 1 }
            if (count >= 2 && now != stable) {
                stable = now
                onDockChanged(now)
            }
        }
    }

    private fun onDockChanged(docked: Boolean) {
        wake()
        if (docked) {
            // Only from the plain launcher; never yank the user out of a menu.
            if (vm.settings.autoDeck && vm.onPlainHome) vm.openDeck()
        } else if (vm.settings.autoHome && vm.screen == Screen.DECK) {
            vm.goHome()
        }
    }

    private suspend fun watchIdle() {
        var blankSince = 0L
        while (true) {
            delay(1000)
            val s = vm.settings
            val deck = vm.screen == Screen.DECK
            if (vm.onboarding || deck && (vm.editing || vm.panel != null || vm.settingsOpen)) {
                blankSince = 0L
                continue
            }
            // Scheduled hours turn Deck mode's screen off after a minute untouched.
            val scheduled = deck && s.offScheduleOn && vm.offHours
            val offMin = when {
                scheduled -> 1
                deck -> s.offAfterMin
                else -> s.homeOffAfterMin
            }
            val method = if (deck) s.screenOffMethod else s.homeScreenOffMethod
            val sleepMin = if (deck) s.sleepAfterMin else s.homeSleepAfterMin
            val dimSec = if (deck) s.dimAfterSec else 0

            if (!deck && offMin <= 0) {
                blankSince = 0L
                if (vm.idle != Idle.AWAKE) vm.idle = Idle.AWAKE
                continue
            }
            val now = SystemClock.uptimeMillis()
            if (vm.idle == Idle.OFF) {
                if (blankSince == 0L) blankSince = now
                // Lock after: only when Deck can lock; otherwise the screen stays blank.
                if (method == ScreenOffMethod.BLANK && sleepMin > 0 && now - blankSince >= sleepMin * 60_000L && Access.now.canLock) {
                    // A failed lock (the accessibility service isn't running) leaves the screen
                    // blank and tries again later, rather than turning it back on.
                    if (SystemActions.lock()) {
                        lastInput = SystemClock.uptimeMillis()
                        vm.idle = Idle.AWAKE
                        blankSince = 0L
                    } else {
                        blankSince = SystemClock.uptimeMillis()
                    }
                }
                continue
            }
            blankSince = 0L
            val idleMs = now - lastInput
            if (offMin > 0 && idleMs >= offMin * 60_000L) {
                // Lock falls back to Blank when Deck can't lock, or locking fails.
                if (method == ScreenOffMethod.LOCK && Access.now.canLock && SystemActions.lock()) {
                    lastInput = SystemClock.uptimeMillis()
                    vm.idle = Idle.AWAKE
                } else {
                    vm.idle = Idle.OFF
                    blankSince = now
                }
            } else if (dimSec > 0 && idleMs >= dimSec * 1000L) {
                vm.idle = Idle.DIM
            } else {
                vm.idle = Idle.AWAKE
            }
        }
    }

    private fun wake() {
        lastInput = SystemClock.uptimeMillis()
        vm.idle = Idle.AWAKE
    }

    private fun applyWindow() {
        val deck = vm.screen == Screen.DECK
        val s = vm.settings
        if (deck || s.homeOffAfterMin > 0) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Perceptual 0..1; the backlight is linear, so square it (same curve as DeviceState).
        val night = deck && s.nightOn && vm.night
        val base = when {
            night -> s.nightBrightness
            deck && s.deckBrightnessOn -> s.deckBrightness
            else -> vm.device.brightness.value
        }
        fun linear(v: Float) = (v * v).coerceIn(0.002f, 1f)
        val preview = vm.brightnessPreview
        window.attributes = window.attributes.apply {
            screenBrightness = when {
                vm.idle == Idle.OFF -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF
                vm.idle == Idle.DIM -> linear(base * s.dimFactor)
                preview != null -> linear(preview)
                night || (deck && s.deckBrightnessOn) -> linear(base)
                else -> WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    // --- input --------------------------------------------------------------

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            lastInput = SystemClock.uptimeMillis()
            // The tap that wakes a dimmed/black deck shouldn't also press a button.
            if (vm.idle != Idle.AWAKE) { wake(); swallowTouch = true }
        }
        if (swallowTouch) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) swallowTouch = false
            return true
        }
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            singleTouch = vm.screen == Screen.DECK
            primaryId = ev.getPointerId(0)
            primaryLifted = false
        }
        if (singleTouch) return dispatchPrimaryOnly(ev)
        return super.dispatchTouchEvent(ev)
    }

    /**
     * The deck is single-touch: only the first finger of a gesture gets through. A second finger
     * could start another drag or resize mid-gesture, which the deck's editing doesn't handle.
     * If the first finger lifts while others stay down, the gesture ends there.
     */
    private fun dispatchPrimaryOnly(ev: MotionEvent): Boolean {
        if (primaryLifted) return true
        if (ev.pointerCount == 1 && ev.getPointerId(0) == primaryId) return super.dispatchTouchEvent(ev)
        val action = when (ev.actionMasked) {
            MotionEvent.ACTION_POINTER_DOWN -> return true
            MotionEvent.ACTION_POINTER_UP -> {
                if (ev.getPointerId(ev.actionIndex) != primaryId) return true
                primaryLifted = true
                MotionEvent.ACTION_UP
            }
            else -> ev.actionMasked
        }
        val i = ev.findPointerIndex(primaryId)
        if (i < 0) return true
        val props = arrayOf(MotionEvent.PointerProperties().also { ev.getPointerProperties(i, it) })
        val coords = arrayOf(MotionEvent.PointerCoords().also { ev.getPointerCoords(i, it) })
        val single = MotionEvent.obtain(
            ev.downTime, ev.eventTime, action, 1, props, coords, ev.metaState, ev.buttonState,
            ev.xPrecision, ev.yPrecision, ev.deviceId, ev.edgeFlags, ev.source, ev.flags,
        )
        return try { super.dispatchTouchEvent(single) } finally { single.recycle() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // The bare deck ignores the gamepad except B (back) and Home; the buttons are reserved
        // for shortcuts. Menus opened over it (settings, panels) still take the gamepad.
        if (vm.screen == Screen.DECK && vm.panel == null && !vm.settingsOpen && !vm.onboarding && isPadKey(event.keyCode)) return true
        lastInput = SystemClock.uptimeMillis()
        if (event.action == KeyEvent.ACTION_DOWN && vm.idle != Idle.AWAKE) {
            wake(); swallowKey = event.keyCode; return true
        }
        if (event.keyCode == swallowKey) {
            if (event.action == KeyEvent.ACTION_UP) swallowKey = -1
            return true
        }

        // Holding A fires repeated key-downs. Compose's key long-press uses a timer, not these, and
        // if a long-press opens a menu the repeats would land on its first item, so the release
        // would select it. Drop them.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && event.keyCode in CONFIRM_KEYS) return true

        val down = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        // Nothing focused on Home (startup, or touch left none): the first d-pad press focuses
        // the first recent app instead of whatever Android would pick.
        if (event.keyCode in DPAD_KEYS && vm.onPlainHome && !vm.homeHasFocus && vm.recents.isNotEmpty()) {
            if (down) { vm.onGamepadKey(); vm.focusFirstRecent(); swallowKey = event.keyCode }
            return true
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> return super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_DPAD_CENTER))
            KeyEvent.KEYCODE_BUTTON_B -> {
                // B is gamepad input too: without this, B after a swipe leaves touch mode on and no focus shows.
                if (down) vm.onGamepadKey()
                return super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_BACK))
            }
            KeyEvent.KEYCODE_BUTTON_X -> {
                // In Gallery, X deletes, even when touch left nothing focused.
                if (vm.galleryOpen && vm.panel == null && !vm.settingsOpen && !vm.switcherOpen) {
                    if (down) { vm.onGamepadKey(); vm.galleryDeleteTick++ }
                    return true
                }
                if (vm.onPlainHome && vm.access.hasSwitcher) {
                    if (down) {
                        vm.onGamepadKey()
                        vm.openSwitcher()
                        swallowKey = event.keyCode
                    }
                    return true
                }
                return super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_MENU))
            }
            KeyEvent.KEYCODE_BUTTON_Y -> {
                if (vm.onPlainHome) {
                    if (down) {
                        vm.onGamepadKey()
                        vm.allApps = true
                        swallowKey = event.keyCode
                    }
                    return true
                }
                return super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_MENU))
            }
            KeyEvent.KEYCODE_BUTTON_L1 -> { if (down) shoulder(-1); return true }
            KeyEvent.KEYCODE_BUTTON_R1 -> { if (down) shoulder(+1); return true }
            // Start (+) is the wizard's Next. The deck is touch-only; Start does nothing there.
            KeyEvent.KEYCODE_BUTTON_START -> {
                if (down && vm.onboarding && vm.panel == null && dev.ryly.deck.ui.openChoice == null) { vm.onGamepadKey(); vm.onboardingNextTick++ }
                return true
            }
            KeyEvent.KEYCODE_BUTTON_SELECT -> {
                if (down && !vm.onboarding) { if (vm.screen == Screen.DECK) vm.goHome() else vm.openDeck() }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Deck pages sit to the right of the launcher: R1 moves right, L1 moves left. */
    private fun shoulder(dir: Int) {
        if (vm.onboarding || vm.panel != null || vm.switcherOpen || vm.notificationsOpen) return
        if (vm.galleryOpen && !vm.settingsOpen) return
        if (vm.hiddenAppsOpen) { vm.allAppsTab = if (dir > 0) 1 else 0; return }
        if (vm.settingsOpen) {
            val all = SettingsSection.entries
            vm.settingsSection = all[(vm.settingsSection.ordinal + dir).coerceIn(0, all.lastIndex)]
            return
        }
        if (vm.allApps) { vm.allAppsTab = if (dir > 0) 1 else 0; return }
        when (vm.screen) {
            Screen.LAUNCHER -> if (dir > 0) vm.openDeck()
            Screen.DECK -> {
                val next = vm.deckPage + dir
                when {
                    next < 0 -> vm.goHome()
                    next < vm.layout.pages -> vm.deckPage = next
                }
            }
        }
    }

    /** Gamepad buttons and the d-pad (including stick-generated d-pad keys), minus B and Home. */
    private fun isPadKey(code: Int) = when (code) {
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_MODE -> false
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_DPAD_UP_LEFT, KeyEvent.KEYCODE_DPAD_UP_RIGHT,
        KeyEvent.KEYCODE_DPAD_DOWN_LEFT, KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MENU -> true
        else -> KeyEvent.isGamepadButton(code)
    }

    private companion object {
        /** A second Home press comes within the double-tap time; a little more covers its delivery. */
        val HOME_FOCUS_WAIT_MS = android.view.ViewConfiguration.getDoubleTapTimeout() + 100L

        /** How long Deck waits in the background before unloading, like Deck Keyboard. */
        const val UNLOAD_AFTER_MS = 60_000L

        val FixedMotionDurationScale = object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }

        val setDurationScale = runCatching {
            ValueAnimator::class.java.getMethod("setDurationScale", Float::class.javaPrimitiveType)
        }.getOrNull()

        fun overrideAnimatorDurationScale() {
            runCatching { setDurationScale?.invoke(null, 1f) }
        }

        val DPAD_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        )

        val CONFIRM_KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_MENU,
        )
    }

    private fun remap(e: KeyEvent, code: Int) = KeyEvent(
        e.downTime, e.eventTime, e.action, code, e.repeatCount, e.metaState,
        e.deviceId, e.scanCode, e.flags, e.source,
    )
}

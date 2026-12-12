package dev.ryly.deck.tv

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var state: TvState
    private var lastInput = SystemClock.uptimeMillis()
    private var swallowKey = -1

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val home = HomeOrder(this)
        val apps = TvApps(this, lifecycleScope, onChange = home::sync)
        val recs = TvRecs(this, lifecycleScope)
        state = TvState(apps, home, TvSettings(this), ButtonStore(this), TvDevice(this), TvUsage(this, lifecycleScope), recs)
        recs.onRequestAccess = ::requestListings
        apps.start()
        // Watched for as long as DeckTV runs, so they're up to date when an app closes.
        recs.start()
        handleIntent(intent, coldStart = true)

        // In-app motion runs at normal speed, whatever the system's animation scale.
        val recomposer = window.decorView.createLifecycleAwareWindowRecomposer(FixedMotionDurationScale, lifecycle)
        window.decorView.compositionContext = recomposer
        setContent(parent = recomposer) { TvRoot(state) }

        // New recommendations, or a moment it's safe to show them (TvState.recsHeld): shown then.
        lifecycleScope.launch {
            snapshotFlow { Triple(state.recCards, state.recsHeld, state.apps.loaded && state.recs.loaded) }
                .collect { state.applyRecs() }
        }

        // Once after an update: what changed since the version that ran before.
        lifecycleScope.launch {
            val updater = TvUpdates.get(this@MainActivity)
            updater.whatsNew.collect {
                if (it.isEmpty()) return@collect
                state.whatsNew = it
                updater.whatsNewSeen()
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                coroutineScope {
                    launch { watchIdle() }
                    launch { holdOffSystemSaver() }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        state.device.start()
        state.usage.refresh()
        state.recs.refresh()
        state.backHome()
        TvUpdates.get(this).checkIfDue(state.settings.updateChecks)
    }

    override fun onStop() {
        state.away = true
        state.device.stop()
        super.onStop()
    }

    override fun onDestroy() {
        state.recs.stop()
        state.apps.stop()
        super.onDestroy()
    }

    override fun onPause() {
        super.onPause()
        state.blank = false
    }

    private val askListings = registerForActivityResult(ActivityResultContracts.RequestPermission()) { state.recs.refresh() }

    /**
     * Setup's TV listings row: Android's permission prompt, or once it's been turned down for good
     * (Android stops showing it), DeckTV's app info, where it can still be allowed.
     */
    private fun requestListings() {
        val prefs = getSharedPreferences("recs", MODE_PRIVATE)
        if (prefs.getBoolean(ASKED, false) && !shouldShowRequestPermissionRationale(TvRecs.PERMISSION)) {
            state.apps.open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            return
        }
        prefs.edit().putBoolean(ASKED, true).apply()
        askListings.launch(TvRecs.PERMISSION)
    }

    /** Starts the screen saver after Settings' Start after without input, while DeckTV is on screen. */
    private suspend fun watchIdle() = snapshotFlow { state.settings.saverAfter }.collectLatest { minutes ->
        lastInput = SystemClock.uptimeMillis()
        if (minutes == 0) return@collectLatest
        val after = minutes * 60_000L
        while (true) {
            // One already on (from the Quick bar, or the last time round) stays until it's woken.
            if (state.blank) {
                snapshotFlow { state.blank }.first { !it }
                lastInput = SystemClock.uptimeMillis()
            }
            val left = after - (SystemClock.uptimeMillis() - lastInput)
            if (left > 0) {
                delay(left)
                continue
            }
            // Google TV's screen saver pauses DeckTV, which stops this.
            state.startScreenSaver()
        }
    }

    /**
     * While DeckTV's own screen saver shows, keeps Google TV's from starting over it, which it does
     * after the TV's own idle time. Only until the TV's sleep time (its Energy setting), so the TV
     * still turns off when it would have.
     *
     * A plain screen wake lock, not the window's keep-screen-on: releasing that one counts as input
     * (ON_AFTER_RELEASE), which would start Google TV's screen saver instead of sleeping.
     */
    @Suppress("DEPRECATION")
    private suspend fun holdOffSystemSaver() = snapshotFlow { state.blank }.collectLatest { blank ->
        if (!blank) return@collectLatest
        val lock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "DeckTV:screen saver")
            .apply { setReferenceCounted(false) }
        try {
            val sleepAfter = runCatching { Settings.Secure.getLong(contentResolver, SLEEP_TIMEOUT) }.getOrDefault(-1L)
            if (sleepAfter <= 0) {
                lock.acquire()
                awaitCancellation()
            }
            // A little past it: the TV may have seen input DeckTV didn't, and let go early, its own
            // screen saver would show until then.
            val left = lastInput + sleepAfter - SystemClock.uptimeMillis() + SLEEP_MARGIN
            if (left > 0) lock.acquire(left)
            awaitCancellation()
        } finally {
            if (lock.isHeld) lock.release()
        }
    }

    /**
     * The Home button, or a remapped remote button targeting DeckTV. On DeckTV, Home goes back to
     * Home's first tile; from another app it just comes back. DeckTV may be paused by then:
     * Google's home screen can open for a moment first.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent, coldStart = false)
    }

    private fun handleIntent(intent: Intent, coldStart: Boolean) {
        lastInput = SystemClock.uptimeMillis()
        when (intent.getStringExtra(HomeService.EXTRA_ACTION)) {
            HomeService.ACTION_SCREEN_SAVER -> {
                state.goHome()
                state.startScreenSaver()
                return
            }
            HomeService.ACTION_SAVER_PICKER -> {
                state.goHome()
                state.saverPicker = SaverPicker.ALL
                return
            }
            HomeService.ACTION_SETTINGS -> {
                state.blank = false
                state.options = null
                state.saverPicker = null
                state.openSettings()
                return
            }
        }
        if (coldStart) return
        val onDeckTv = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) ||
            intent.getBooleanExtra(HomeService.EXTRA_FROM_DECKTV, false)
        when {
            state.blank -> state.blank = false
            onDeckTv -> state.goHome()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastInput = SystemClock.uptimeMillis()
        // The press that wakes the blank screen only wakes it.
        if (event.action == KeyEvent.ACTION_DOWN && state.blank) {
            state.wake(ok = event.keyCode in OK_KEYS)
            swallowKey = event.keyCode
            return true
        }
        if (event.keyCode == swallowKey) {
            if (event.action == KeyEvent.ACTION_UP) swallowKey = -1
            return true
        }
        // Holding OK repeats key-downs. Compose's long press uses a timer, and if it opens a popup
        // the repeats would land on its first item. Drop them.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0 && event.keyCode in CONFIRM_KEYS) return true
        return when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_DPAD_CENTER))
            KeyEvent.KEYCODE_BUTTON_B -> super.dispatchKeyEvent(remap(event, KeyEvent.KEYCODE_BACK))
            else -> super.dispatchKeyEvent(event)
        }
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        lastInput = SystemClock.uptimeMillis()
        if (state.blank) {
            state.wake(ok = false)
            return true
        }
        return super.dispatchGenericMotionEvent(event)
    }

    private fun remap(e: KeyEvent, code: Int) = KeyEvent(
        e.downTime, e.eventTime, e.action, code, e.repeatCount, e.metaState,
        e.deviceId, e.scanCode, e.flags, e.source,
    )

    private companion object {
        /** Settings.Secure.SLEEP_TIMEOUT (hidden, but readable): when the TV goes to sleep after no input. */
        const val SLEEP_TIMEOUT = "sleep_timeout"
        const val SLEEP_MARGIN = 5_000L
        /** Android's TV listings prompt has been shown once (in the "recs" prefs). */
        const val ASKED = "asked"

        val FixedMotionDurationScale = object : MotionDurationScale {
            override val scaleFactor: Float = 1f
        }

        /** OK, which opens what the Recommendations screen saver shows. */
        val OK_KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
        )

        val CONFIRM_KEYS = setOf(
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_MENU,
        )
    }
}

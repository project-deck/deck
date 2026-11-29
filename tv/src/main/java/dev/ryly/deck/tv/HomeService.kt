package dev.ryly.deck.tv

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Makes DeckTV the home screen on Google TV, and remaps remote shortcut buttons:
 *
 * - The Home button opens DeckTV ([onKeyEvent] sees it before the system does).
 * - Remapped shortcut buttons are swallowed in [onKeyEvent] before `GlobalKeyManager` launches
 *   their stock apps, with single, long and double press actions ([ButtonStore]).
 * - Whenever Google's home screen comes to the front anyway (after startup, Back out of an app,
 *   a voice command), DeckTV opens over it.
 */
class HomeService : AccessibilityService() {
    /** Google's home screen: the system's own Home activity. */
    private var stockHome: ComponentName? = null

    /** The package of the activity currently in front, and the one before it (for Last app). */
    private var currentApp: String? = null
    private var previousApp: String? = null

    private val main = Handler(Looper.getMainLooper())
    private val gestures = KeyGestureDetector(::runAction, main)

    /** Swallows the matching key-up after a button is captured in Settings, so its stock app doesn't launch. */
    private var swallowCapture: ButtonKey? = null

    override fun onServiceConnected() {
        stockHome = findStockHome()
        ButtonStore.load(this)
        ButtonStore.onChanged = { main.post { gestures.reset() } }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        ButtonStore.onChanged = null
        gestures.reset()
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        // Button capture in Settings: intercept the next remote press before anything acts on it.
        val capture = captureListener
        if (capture != null) {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_BUTTON_B || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                return false
            }
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                val key = ButtonKey.from(event)
                swallowCapture = key
                val reserved = isReservedKey(event.keyCode)
                val label = buttonLabel(key, event.device)
                main.post { capture(CapturedKey(key, label, reserved)) }
            } else if (event.action == KeyEvent.ACTION_UP && swallowCapture?.matches(event) == true) {
                swallowCapture = null
            }
            return true
        }

        // Drop the release of a just-captured key even after the capture popup has already closed.
        swallowCapture?.let { k ->
            if (k.matches(event)) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    swallowCapture = null
                } else {
                    if (event.action == KeyEvent.ACTION_UP) swallowCapture = null
                    return true
                }
            }
        }

        if (event.keyCode == KeyEvent.KEYCODE_HOME) {
            // Both halves of the press are ours, so the system never goes to its own home.
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) openDeckTv(fromDeckTv = currentApp == packageName)
            return true
        }

        val mapping = ButtonStore.snapshot.firstOrNull { it.key.matches(event) } ?: return false
        return gestures.onKeyEvent(event, mapping)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val home = stockHome ?: return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Only the home screen itself, not other windows of the same app (Google TV's side panel).
        if (pkg == home.packageName && cls == home.className) {
            // The system's own Home press got there first: from DeckTV, it's still a Home press there.
            openDeckTv(fromDeckTv = currentApp == packageName)
        } else if (pkg != SYSTEM_UI && pkg != home.packageName && isActivity(pkg, cls)) {
            if (pkg != currentApp) {
                if (currentApp != null) previousApp = currentApp
                currentApp = pkg
            }
        }
    }

    /** Whether a window is an activity, not a dialog, toast or keyboard. */
    private fun isActivity(pkg: String, cls: String) =
        runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess

    override fun onInterrupt() {
        gestures.reset()
    }

    private fun runAction(action: ButtonAction) {
        when (action) {
            ButtonAction.Normal, ButtonAction.DoNothing -> {}
            is ButtonAction.OpenApp -> launchPackage(action.pkg)
            ButtonAction.Home -> openDeckTv(fromDeckTv = currentApp == packageName)
            ButtonAction.LastApp -> {
                val target = previousApp ?: return
                if (target == packageName) openDeckTv(fromDeckTv = false) else launchPackage(target)
            }
            ButtonAction.Dashboard -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
            ButtonAction.ScreenSaver -> openDeckTv(fromDeckTv = currentApp == packageName, action = ACTION_SCREEN_SAVER)
            ButtonAction.ScreenSaverPicker -> openDeckTv(fromDeckTv = currentApp == packageName, action = ACTION_SAVER_PICKER)
            ButtonAction.GoogleHome -> TvDevice.openGoogleHome(this)
            ButtonAction.Sound -> TvDevice.openSoundOutput(this)
            ButtonAction.Bluetooth -> TvDevice.openBluetooth(this)
            ButtonAction.Wifi -> TvDevice.openWifi(this)
            ButtonAction.DeckSettings -> openDeckTv(fromDeckTv = currentApp == packageName, action = ACTION_SETTINGS)
            ButtonAction.TvSettings -> TvDevice.openTvSettings(this)
            ButtonAction.PlayPause -> {
                val audio = getSystemService(AudioManager::class.java)
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
            ButtonAction.Mute -> {
                val audio = getSystemService(AudioManager::class.java)
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
            }
        }
    }

    private fun launchPackage(pkg: String) {
        val intent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
            ?: packageManager.getLaunchIntentForPackage(pkg)
            ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { startActivity(intent) }
    }

    /** [fromDeckTv]: Home was pressed on DeckTV itself, so it goes back to its first tile. */
    private fun openDeckTv(fromDeckTv: Boolean, action: String? = null) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .putExtra(EXTRA_FROM_DECKTV, fromDeckTv)
        if (action != null) intent.putExtra(EXTRA_ACTION, action)
        runCatching { startActivity(intent) }
    }

    /** The Home activity the system would pick, unless that's DeckTV already. */
    private fun findStockHome(): ComponentName? {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val info = packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo ?: return null
        if (info.packageName == packageName) return null
        return ComponentName(info.packageName, info.name)
    }

    companion object {
        private const val SYSTEM_UI = "com.android.systemui"

        /** On the intent that opens DeckTV: the Home press came from DeckTV itself. */
        const val EXTRA_FROM_DECKTV = "dev.ryly.deck.tv.FROM_DECKTV"

        /** Optional DeckTV-side action triggered by a remapped remote button. */
        const val EXTRA_ACTION = "dev.ryly.deck.tv.ACTION"
        const val ACTION_SCREEN_SAVER = "screen_saver"
        const val ACTION_SAVER_PICKER = "saver_picker"
        const val ACTION_SETTINGS = "settings"

        /** Set while Settings' "Press a button" popup is open. */
        @Volatile
        var captureListener: ((CapturedKey) -> Unit)? = null
    }
}

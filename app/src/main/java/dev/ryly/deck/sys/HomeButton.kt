package dev.ryly.deck.sys

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.ViewConfiguration
import dev.ryly.deck.MainActivity
import dev.ryly.deck.ui.QuickSidebar
import dev.ryly.deck.ui.SwitcherOverlay

/**
 * Home button shortcuts, read from [DeckAccessibility]'s key filter, which sees each key before
 * the system acts on it. A press goes home, a second press soon after opens the App switcher, and
 * holding it opens the [QuickSidebar] over whatever is running.
 *
 * On Deck's own screen a press goes home at once, and a second press opens Home's App switcher.
 * In another app a press waits for a possible second press first, which opens the switcher over
 * that app ([SwitcherOverlay]) instead of going home. A press while that switcher is open closes it.
 *
 * The filter sits in front of every key every app gets, so [onKey] returns at its first line
 * for anything but Home, and the shortcuts' setting turns the filter off altogether.
 */
class HomeButton(
    private val service: AccessibilityService,
    private val sidebar: QuickSidebar,
    private val switcher: SwitcherOverlay,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val doubleTapMs = ViewConfiguration.getDoubleTapTimeout().toLong()
    private val holdMs = ViewConfiguration.getLongPressTimeout().toLong()

    /** When the last press that went home at once was let go, for spotting a second press. */
    private var lastUpAt = 0L
    /** What the press that's down now has already done, so its release does nothing more. */
    private var handled = false
    /** The press that's down started while the Quick sidebar was open: its release closes it. */
    private var closing = false

    /**
     * Going home through accessibility sends a Home key of its own (a press and a release).
     * On the RP5 (Android 13) it doesn't come back through the filter, but if a system did send
     * it back, catching it would go home again forever. So that many virtual Home keys are let
     * through to the system, until [ownHomeUntil].
     */
    private var ownHomeKeys = 0
    private var ownHomeUntil = 0L

    private val hold = Runnable {
        handled = true
        lastUpAt = 0L
        sidebar.show()
    }

    /** A press in another app, let go: goes home unless a second press comes first. */
    private val later = Runnable { goHome() }
    private var waiting = false

    /** True when the key was used and must not reach the system or the app. */
    fun onKey(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_HOME) return false
        if (ownHomeKeys > 0 && e.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD && SystemClock.uptimeMillis() < ownHomeUntil) {
            ownHomeKeys--
            return false
        }
        when (e.action) {
            KeyEvent.ACTION_DOWN -> {
                if (e.repeatCount > 0) return true
                handler.removeCallbacks(hold)
                handled = false
                closing = sidebar.isOpen
                if (closing) return true
                when {
                    switcher.isOpen -> {
                        handled = true
                        cancelWait()
                        switcher.close()
                    }
                    waiting -> {
                        handled = true
                        cancelWait()
                        openSwitcher()
                    }
                    lastUpAt > 0 && e.eventTime - lastUpAt <= doubleTapMs -> {
                        handled = true
                        lastUpAt = 0L
                        openSwitcher()
                    }
                    else -> {
                        handler.postDelayed(hold, holdMs)
                        // A second press may open the switcher over this app: its list loads meanwhile.
                        if (!deckInFront && Access.now.ownSwitcher) switcher.prefetch()
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(hold)
                when {
                    closing -> { closing = false; sidebar.close() }
                    handled || e.isCanceled -> handled = false
                    deckInFront -> { lastUpAt = e.eventTime; goHome() }
                    else -> { lastUpAt = 0L; waiting = true; handler.postDelayed(later, doubleTapMs) }
                }
            }
        }
        return true
    }

    /** Lets go of a press in progress, when the filter turns off or the service stops. */
    fun reset() {
        handler.removeCallbacks(hold)
        cancelWait()
        handled = false
        closing = false
        lastUpAt = 0L
    }

    private fun cancelWait() {
        handler.removeCallbacks(later)
        waiting = false
    }

    /** The same as the system's Home: on Deck's own screen it ends in `MainActivity.onNewIntent`. */
    private fun goHome() {
        waiting = false
        ownHomeKeys = 2
        ownHomeUntil = SystemClock.uptimeMillis() + OWN_HOME_MS
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) ownHomeKeys = 0
    }

    /**
     * Deck's own App switcher when it can list running apps: Home's when Deck is in front (the
     * first press already came home), over the app otherwise. Android's recents when it can't.
     */
    private fun openSwitcher() {
        val a = Access.now
        if (a.ownSwitcher) {
            if (!deckInFront) { switcher.show(); return }
            if (a.isHome && runCatching { service.startActivity(switcherIntent(service)) }.isSuccess) return
        }
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
    }

    companion object {
        /** Opens Deck's App switcher over Home ([MainActivity.onNewIntent]). */
        const val ACTION_SWITCHER = "dev.ryly.deck.action.APP_SWITCHER"

        private const val OWN_HOME_MS = 1_000L

        /** Deck's activity is resumed (MainActivity), so a press needn't wait for a second one. */
        @Volatile var deckInFront = false

        fun switcherIntent(context: Context) = Intent(ACTION_SWITCHER)
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

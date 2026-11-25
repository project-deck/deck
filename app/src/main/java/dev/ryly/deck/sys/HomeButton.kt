package dev.ryly.deck.sys

import android.accessibilityservice.AccessibilityService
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
 * It works the same everywhere, Deck's own screens too: a press waits for a possible second press
 * first, which opens the switcher over what's showing ([SwitcherOverlay]) instead of going home,
 * so that stays as it was. A press while the switcher is open closes it.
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
        sidebar.show()
    }

    /** A press let go of: goes home unless a second press comes first. */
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
                    else -> {
                        handler.postDelayed(hold, holdMs)
                        // A second press may open the switcher: its list loads meanwhile.
                        if (Access.now.ownSwitcher) switcher.prefetch()
                    }
                }
            }
            KeyEvent.ACTION_UP -> {
                handler.removeCallbacks(hold)
                when {
                    closing -> { closing = false; sidebar.close() }
                    handled || e.isCanceled -> handled = false
                    else -> { waiting = true; handler.postDelayed(later, doubleTapMs) }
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
    }

    private fun cancelWait() {
        handler.removeCallbacks(later)
        waiting = false
    }

    /** The same as the system's Home: on Deck's own screen it ends in `MainActivity.onNewIntent`. */
    private fun goHome() {
        waiting = false
        switcher.cancelPrefetch()
        ownHomeKeys = 2
        ownHomeUntil = SystemClock.uptimeMillis() + OWN_HOME_MS
        if (!service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)) ownHomeKeys = 0
    }

    /** Deck's own App switcher when it can list running apps, Android's recents when it can't. */
    private fun openSwitcher() {
        if (Access.now.ownSwitcher) switcher.show()
        else service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
    }

    private companion object {
        const val OWN_HOME_MS = 1_000L
    }
}

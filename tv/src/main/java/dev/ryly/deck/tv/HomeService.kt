package dev.ryly.deck.tv

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * Makes DeckTV the home screen on Google TV, which only lets its own launcher be Home: with that
 * launcher off, its setup app's recovery screen takes Home instead. So Google's launcher stays,
 * and this opens DeckTV over it, the way other Google TV launchers do:
 *
 * - The Home button opens DeckTV ([onKeyEvent] sees it before the system does).
 * - Whenever Google's home screen comes to the front anyway (after startup, Back out of an app,
 *   a voice command), DeckTV opens over it.
 */
class HomeService : AccessibilityService() {
    /** Google's home screen: the system's own Home activity. */
    private var stockHome: ComponentName? = null

    /** The package of the last activity that came to the front, other than Google's home screen. */
    private var lastApp: String? = null

    override fun onServiceConnected() {
        stockHome = findStockHome()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        // Both halves of the press are ours, so the system never goes to its own home.
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) openDeckTv(fromDeckTv = lastApp == packageName)
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val home = stockHome ?: return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: return
        // Only the home screen itself, not other windows of the same app (Google TV's side panel).
        if (pkg == home.packageName && cls == home.className) {
            // The system's own Home press got there first: from DeckTV, it's still a Home press there.
            openDeckTv(fromDeckTv = lastApp == packageName)
        } else if (isActivity(pkg, cls)) {
            lastApp = pkg
        }
    }

    /** Whether a window is an activity, not a dialog, toast or keyboard. */
    private fun isActivity(pkg: String, cls: String) =
        runCatching { packageManager.getActivityInfo(ComponentName(pkg, cls), 0) }.isSuccess

    override fun onInterrupt() {}

    /** [fromDeckTv]: Home was pressed on DeckTV itself, so it goes back to its first tile. */
    private fun openDeckTv(fromDeckTv: Boolean) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_HOME)
            .setClass(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            .putExtra(EXTRA_FROM_DECKTV, fromDeckTv)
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
        /** On the intent that opens DeckTV: the Home press came from DeckTV itself. */
        const val EXTRA_FROM_DECKTV = "dev.ryly.deck.tv.FROM_DECKTV"
    }
}

package dev.ryly.deck.sys

import android.content.Context
import android.os.PowerManager

/**
 * Device actions that need more than a normal app gets, each with its best route: a shell
 * (root or Shizuku), then Deck's accessibility service. Each returns false when nothing worked,
 * so the caller can fall back (Screen off uses Blank instead of Lock).
 */
object SystemActions {
    suspend fun lock(): Boolean = (Access.now.shell && Shell.run("input keyevent 223")) || DeckAccessibility.lock()

    /** Restarts, or opens Android's power menu when Deck can't restart by itself. */
    suspend fun reboot(): Boolean = (Access.now.canReboot && Shell.run("svc power reboot")) || DeckAccessibility.powerMenu()
    suspend fun shutdown(): Boolean = (Access.now.canReboot && Shell.run("svc power shutdown")) || DeckAccessibility.powerMenu()

    /** Pulls down Quick Settings: the hidden StatusBarManager API, then accessibility, then a shell. */
    suspend fun quickSettings(context: Context): Boolean {
        val ok = runCatching {
            val sb = context.getSystemService("statusbar")
            sb!!.javaClass.getMethod("expandSettingsPanel").invoke(sb)
        }.isSuccess
        return ok || DeckAccessibility.quickSettings() || Shell.run("cmd statusbar expand-settings")
    }

    /** Android's own recent apps screen, for devices where Deck's App switcher can't work. */
    fun systemRecents(): Boolean = DeckAccessibility.recents()

    /** Turns the screen on. A shell key press when possible; a wake lock otherwise (needs no access). */
    @Suppress("DEPRECATION")
    suspend fun wake(context: Context) {
        if (Access.now.shell && Shell.run("input keyevent KEYCODE_WAKEUP")) return
        runCatching {
            val pm = context.getSystemService(PowerManager::class.java)
            pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "deck:wake")
                .acquire(2_000)
        }
    }
}

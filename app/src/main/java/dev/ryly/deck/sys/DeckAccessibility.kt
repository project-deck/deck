package dev.ryly.deck.sys

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.ui.QuickSidebar
import dev.ryly.deck.ui.SwitcherOverlay

/**
 * Deck's optional accessibility service. Stock Android's only way for an app to lock the screen,
 * open the power menu, Quick Settings or recent apps without root, and to catch the Home button
 * ([HomeButton]). It asks for no events and can't read window content (res/xml/accessibility.xml).
 *
 * With Home button shortcuts on, it filters key events: every key every app gets passes through
 * [onKeyEvent] first, so that stays a single comparison for anything but Home.
 */
class DeckAccessibility : AccessibilityService() {
    private var sidebar: QuickSidebar? = null
    private var switcher: SwitcherOverlay? = null
    private var home: HomeButton? = null
    private var filtering = false

    // Settings are one JSON value in the same process's prefs; the listener fires when Deck saves them.
    private val settingsPrefs by lazy { getSharedPreferences(SettingsStore.PREFS, Context.MODE_PRIVATE) }
    private val onSettings = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> applyFilter() }

    override fun onServiceConnected() {
        instance = this
        val s = QuickSidebar(this)
        val sw = SwitcherOverlay(this)
        sidebar = s
        switcher = sw
        home = HomeButton(this, s, sw)
        settingsPrefs.registerOnSharedPreferenceChangeListener(onSettings)
        applyFilter()
        Access.refresh(this)
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        teardown()
        Access.refresh(this)
        return super.onUnbind(intent)
    }

    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun teardown() {
        if (instance === this) instance = null
        runCatching { settingsPrefs.unregisterOnSharedPreferenceChangeListener(onSettings) }
        home?.reset()
        sidebar?.close(now = true)
        switcher?.destroy()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_HOME) return false
        return home?.onKey(event) == true
    }

    /** Filters keys only while Home button shortcuts are on, so with them off nothing passes through Deck. */
    private fun applyFilter() {
        val on = SettingsStore(this).load().homeButtonShortcuts
        if (on == filtering) return
        val info = serviceInfo ?: return
        info.flags = if (on) info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        else info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        serviceInfo = info
        filtering = on
        if (!on) { home?.reset(); sidebar?.close(); switcher?.close() }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        @Volatile private var instance: DeckAccessibility? = null

        fun component(context: Context) = ComponentName(context, DeckAccessibility::class.java)

        /** Turned on in Android's accessibility settings (it may still be connecting). */
        fun isOn(context: Context): Boolean {
            if (instance != null) return true
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                ?: return false
            val me = component(context)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Runs one of [AccessibilityService]'s GLOBAL_ACTION_*; false when the service isn't running. */
        fun global(action: Int): Boolean = instance?.performGlobalAction(action) == true

        fun lock() = global(GLOBAL_ACTION_LOCK_SCREEN)
        fun powerMenu() = global(GLOBAL_ACTION_POWER_DIALOG)
        fun quickSettings() = global(GLOBAL_ACTION_QUICK_SETTINGS)
        fun recents() = global(GLOBAL_ACTION_RECENTS)

        /** Opens the Quick sidebar on [slider] (see [QuickSidebar.show]); false when the service isn't running. */
        fun quickSidebar(slider: QuickSidebar.Slider, gamepad: Boolean): Boolean {
            val s = instance?.sidebar ?: return false
            s.show(slider, gamepad)
            return true
        }
    }
}

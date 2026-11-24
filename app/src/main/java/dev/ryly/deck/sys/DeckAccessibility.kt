package dev.ryly.deck.sys

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Deck's optional accessibility service. Stock Android's only way for an app to lock the screen,
 * open the power menu, Quick Settings or recent apps without root. It asks for no events and
 * can't read window content (res/xml/accessibility.xml).
 */
class DeckAccessibility : AccessibilityService() {
    override fun onServiceConnected() { instance = this; Access.refresh(this) }
    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        Access.refresh(this)
        return super.onUnbind(intent)
    }
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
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
    }
}

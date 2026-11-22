package dev.ryly.deck

import android.app.Activity
import android.content.pm.LauncherApps
import android.os.Bundle

/**
 * Handles "Add to home screen" from other apps (e.g. a game in a frontend). Having this makes
 * Android report pinned shortcuts as supported; the request is accepted right away and the
 * shortcut shows up among the apps through LauncherApps.Callback.onShortcutsChanged.
 */
class PinShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        runCatching {
            val req = getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
            if (req != null && req.isValid && req.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT) req.accept()
        }
        finish()
    }
}

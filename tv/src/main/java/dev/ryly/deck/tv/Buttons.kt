package dev.ryly.deck.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Identifies a physical button on a TV remote. Uses [keyCode] when Android knows it, and falls back
 * to [scanCode] when a remote sends a raw keycode-unknown button.
 */
data class ButtonKey(val keyCode: Int, val scanCode: Int = 0) {
    fun matches(event: KeyEvent): Boolean =
        if (keyCode != KeyEvent.KEYCODE_UNKNOWN) event.keyCode == keyCode
        else event.keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode != 0 && event.scanCode == scanCode

    companion object {
        fun from(event: KeyEvent): ButtonKey =
            if (event.keyCode != KeyEvent.KEYCODE_UNKNOWN) ButtonKey(event.keyCode)
            else ButtonKey(KeyEvent.KEYCODE_UNKNOWN, event.scanCode)
    }
}

/** Which gesture on a remapped button is being edited or triggered. */
enum class PressKind(val label: String) {
    SINGLE("Press"),
    LONG("Long press"),
    DOUBLE("Double press"),
}

/** What a remapped remote button press does. */
sealed interface ButtonAction {
    /** Lets the button press propagate normally to the system. */
    data object Normal : ButtonAction
    /** Swallows the button press without doing anything (blocks accidental ad button presses). */
    data object DoNothing : ButtonAction
    data class OpenApp(val pkg: String) : ButtonAction
    data object Home : ButtonAction
    data object LastApp : ButtonAction
    data object Dashboard : ButtonAction
    data object ScreenSaver : ButtonAction
    data object ScreenSaverPicker : ButtonAction
    data object GoogleHome : ButtonAction
    data object Sound : ButtonAction
    data object Bluetooth : ButtonAction
    data object Wifi : ButtonAction
    data object DeckSettings : ButtonAction
    data object TvSettings : ButtonAction
    data object PlayPause : ButtonAction
    data object Mute : ButtonAction

    companion object {
        fun toJson(action: ButtonAction): JSONObject = JSONObject().apply {
            when (action) {
                Normal -> put("type", "normal")
                DoNothing -> put("type", "do_nothing")
                is OpenApp -> { put("type", "open_app"); put("pkg", action.pkg) }
                Home -> put("type", "home")
                LastApp -> put("type", "last_app")
                Dashboard -> put("type", "dashboard")
                ScreenSaver -> put("type", "screen_saver")
                ScreenSaverPicker -> put("type", "screen_saver_picker")
                GoogleHome -> put("type", "google_home")
                Sound -> put("type", "sound")
                Bluetooth -> put("type", "bluetooth")
                Wifi -> put("type", "wifi")
                DeckSettings -> put("type", "deck_settings")
                TvSettings -> put("type", "tv_settings")
                PlayPause -> put("type", "play_pause")
                Mute -> put("type", "mute")
            }
        }

        fun fromJson(o: JSONObject?): ButtonAction? = when (o?.optString("type")) {
            "normal" -> Normal
            "do_nothing" -> DoNothing
            "open_app" -> o.optString("pkg").takeIf { it.isNotEmpty() }?.let(::OpenApp)
            "home" -> Home
            "last_app" -> LastApp
            "dashboard" -> Dashboard
            "screen_saver" -> ScreenSaver
            "screen_saver_picker" -> ScreenSaverPicker
            "google_home" -> GoogleHome
            "sound" -> Sound
            "bluetooth" -> Bluetooth
            "wifi" -> Wifi
            "deck_settings" -> DeckSettings
            "tv_settings" -> TvSettings
            "play_pause" -> PlayPause
            "mute" -> Mute
            else -> null
        }
    }
}

/** One remapped remote button and its actions. [longPress] and [doublePress] are null when off. */
data class ButtonMapping(
    val key: ButtonKey,
    val label: String,
    val single: ButtonAction = ButtonAction.DoNothing,
    val longPress: ButtonAction? = null,
    val doublePress: ButtonAction? = null,
) {
    fun action(kind: PressKind): ButtonAction? = when (kind) {
        PressKind.SINGLE -> single
        PressKind.LONG -> longPress
        PressKind.DOUBLE -> doublePress
    }

    fun withAction(kind: PressKind, action: ButtonAction?): ButtonMapping = when (kind) {
        PressKind.SINGLE -> {
            val next = action ?: ButtonAction.DoNothing
            // Android can't replay a swallowed press after waiting for a double press.
            copy(single = next, doublePress = if (next == ButtonAction.Normal) null else doublePress)
        }
        PressKind.LONG -> copy(longPress = action?.takeUnless { it == ButtonAction.Normal })
        PressKind.DOUBLE -> copy(doublePress = if (single == ButtonAction.Normal) null else action)
    }
}

/** A key reported back to Settings while listening for a button to remap. */
data class CapturedKey(val key: ButtonKey, val label: String, val reserved: Boolean)

/**
 * Navigation, power and volume keys that must not be remapped: capturing them would break remote
 * navigation, or the system intercepts them before accessibility can.
 */
fun isReservedKey(keyCode: Int): Boolean = keyCode in RESERVED_KEYS

private val RESERVED_KEYS = setOf(
    KeyEvent.KEYCODE_DPAD_UP,
    KeyEvent.KEYCODE_DPAD_DOWN,
    KeyEvent.KEYCODE_DPAD_LEFT,
    KeyEvent.KEYCODE_DPAD_RIGHT,
    KeyEvent.KEYCODE_DPAD_CENTER,
    KeyEvent.KEYCODE_DPAD_UP_LEFT,
    KeyEvent.KEYCODE_DPAD_UP_RIGHT,
    KeyEvent.KEYCODE_DPAD_DOWN_LEFT,
    KeyEvent.KEYCODE_DPAD_DOWN_RIGHT,
    KeyEvent.KEYCODE_ENTER,
    KeyEvent.KEYCODE_NUMPAD_ENTER,
    KeyEvent.KEYCODE_BUTTON_A,
    KeyEvent.KEYCODE_BACK,
    KeyEvent.KEYCODE_ESCAPE,
    KeyEvent.KEYCODE_BUTTON_B,
    KeyEvent.KEYCODE_HOME,
    KeyEvent.KEYCODE_POWER,
    KeyEvent.KEYCODE_SLEEP,
    KeyEvent.KEYCODE_WAKEUP,
    KeyEvent.KEYCODE_VOLUME_UP,
    KeyEvent.KEYCODE_VOLUME_DOWN,
)

/** Friendly name for a remote button, recognizing the Onn 4K Plus remote's shortcut buttons too. */
fun buttonLabel(key: ButtonKey, device: InputDevice? = null): String {
    if (key.keyCode == KeyEvent.KEYCODE_UNKNOWN) return "Button ${key.scanCode}"
    // Onn 4K Plus remote (Vendor_0957_Product_0031.kl): exact physical labels.
    if (device != null && device.vendorId == 0x0957 && device.productId == 0x0031) {
        when (key.keyCode) {
            KeyEvent.KEYCODE_BUTTON_3 -> return "YouTube"
            KeyEvent.KEYCODE_BUTTON_4 -> return "Netflix"
            KeyEvent.KEYCODE_BUTTON_9 -> return "Disney+"
            KeyEvent.KEYCODE_BUTTON_10 -> return "Paramount+"
            KeyEvent.KEYCODE_FEATURED_APP_1 -> return "Free TV"
            KeyEvent.KEYCODE_MACRO_1 -> return "Star"
            KeyEvent.KEYCODE_NOTIFICATION -> return "Dashboard"
            KeyEvent.KEYCODE_GUIDE -> return "Live TV"
            KeyEvent.KEYCODE_PROFILE_SWITCH -> return "Profile"
        }
    }
    return when (key.keyCode) {
        KeyEvent.KEYCODE_FEATURED_APP_1 -> "App button 1"
        KeyEvent.KEYCODE_FEATURED_APP_2 -> "App button 2"
        KeyEvent.KEYCODE_FEATURED_APP_3 -> "App button 3"
        KeyEvent.KEYCODE_FEATURED_APP_4 -> "App button 4"
        KeyEvent.KEYCODE_MACRO_1 -> "Shortcut 1"
        KeyEvent.KEYCODE_MACRO_2 -> "Shortcut 2"
        KeyEvent.KEYCODE_MACRO_3 -> "Shortcut 3"
        KeyEvent.KEYCODE_MACRO_4 -> "Shortcut 4"
        KeyEvent.KEYCODE_GUIDE -> "Guide"
        KeyEvent.KEYCODE_PROFILE_SWITCH -> "Profile"
        KeyEvent.KEYCODE_NOTIFICATION -> "Dashboard"
        KeyEvent.KEYCODE_SETTINGS -> "Settings"
        KeyEvent.KEYCODE_TV_INPUT -> "Input"
        KeyEvent.KEYCODE_CHANNEL_UP -> "Channel up"
        KeyEvent.KEYCODE_CHANNEL_DOWN -> "Channel down"
        KeyEvent.KEYCODE_BOOKMARK -> "Bookmark"
        KeyEvent.KEYCODE_INFO -> "Info"
        KeyEvent.KEYCODE_MENU -> "Menu"
        KeyEvent.KEYCODE_VOLUME_MUTE -> "Mute"
        KeyEvent.KEYCODE_CAPTIONS -> "Captions"
        KeyEvent.KEYCODE_PROG_RED -> "Red"
        KeyEvent.KEYCODE_PROG_GREEN -> "Green"
        KeyEvent.KEYCODE_PROG_YELLOW -> "Yellow"
        KeyEvent.KEYCODE_PROG_BLUE -> "Blue"
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> "Play / Pause"
        KeyEvent.KEYCODE_MEDIA_STOP -> "Stop"
        KeyEvent.KEYCODE_MEDIA_REWIND -> "Rewind"
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "Fast forward"
        KeyEvent.KEYCODE_MEDIA_NEXT -> "Next"
        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> "Previous"
        else -> {
            val raw = KeyEvent.keyCodeToString(key.keyCode).removePrefix("KEYCODE_")
            raw.lowercase().split('_').filter { it.isNotEmpty() }.joinToString(" ") { w ->
                w.replaceFirstChar { it.uppercase() }
            }.ifEmpty { "Button ${key.keyCode}" }
        }
    }
}

/**
 * Remapped remote buttons, saved on the TV and shared live with [HomeService] in the same process.
 */
class ButtonStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var mappings by mutableStateOf(load(context))
        private set

    fun find(key: ButtonKey): ButtonMapping? = mappings.firstOrNull { it.key == key }

    /** Adds [key] if it isn't remapped yet, and returns the existing or newly added mapping. */
    fun addOrGet(key: ButtonKey, label: String): ButtonMapping {
        find(key)?.let { return it }
        val created = ButtonMapping(key, label)
        update(mappings + created)
        return created
    }

    fun setAction(key: ButtonKey, kind: PressKind, action: ButtonAction?) {
        val next = mappings.map { if (it.key == key) it.withAction(kind, action) else it }
        if (next != mappings) update(next)
    }

    fun remove(key: ButtonKey) {
        val next = mappings.filterNot { it.key == key }
        if (next.size != mappings.size) update(next)
    }

    private fun update(next: List<ButtonMapping>) {
        mappings = next
        snapshot = next
        onChanged?.invoke()
        prefs.edit().putString(KEY_LIST, encode(next)).apply()
    }

    companion object {
        private const val PREFS = "buttons"
        private const val KEY_LIST = "mappings"

        /** Live snapshot read by [HomeService.onKeyEvent] with no disk I/O. */
        @Volatile
        var snapshot: List<ButtonMapping> = emptyList()
            private set

        /** Notifies [HomeService] to cancel pending press timers when mappings change. */
        @Volatile
        var onChanged: (() -> Unit)? = null

        fun load(context: Context): List<ButtonMapping> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LIST, null)
            val list = decode(raw)
            snapshot = list
            return list
        }

        private fun encode(list: List<ButtonMapping>): String = JSONArray().apply {
            list.forEach { m ->
                put(JSONObject().apply {
                    put("keyCode", m.key.keyCode)
                    if (m.key.scanCode != 0) put("scanCode", m.key.scanCode)
                    put("label", m.label)
                    put("single", ButtonAction.toJson(m.single))
                    m.longPress?.let { put("long", ButtonAction.toJson(it)) }
                    m.doublePress?.let { put("double", ButtonAction.toJson(it)) }
                })
            }
        }.toString()

        private fun decode(raw: String?): List<ButtonMapping> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val keyCode = o.optInt("keyCode", KeyEvent.KEYCODE_UNKNOWN)
                        val scanCode = o.optInt("scanCode", 0)
                        if (keyCode == KeyEvent.KEYCODE_UNKNOWN && scanCode == 0) continue
                        val key = ButtonKey(keyCode, if (keyCode == KeyEvent.KEYCODE_UNKNOWN) scanCode else 0)
                        val label = o.optString("label").ifBlank { buttonLabel(key) }
                        val single = ButtonAction.fromJson(o.optJSONObject("single")) ?: ButtonAction.DoNothing
                        val longPress = ButtonAction.fromJson(o.optJSONObject("long"))
                            ?.takeUnless { it == ButtonAction.Normal }
                        val doublePress = if (single == ButtonAction.Normal) null
                            else ButtonAction.fromJson(o.optJSONObject("double"))
                        add(ButtonMapping(key, label, single, longPress, doublePress))
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

/**
 * Turns raw key-down and key-up events for remapped buttons into single, long and double presses.
 *
 * When a button has no double press set, its single press fires immediately on release with no
 * waiting window. Holding past [LONG_PRESS_MS] fires the long press while still held and drops the
 * matching release.
 *
 * [ButtonAction.Normal] passes the key event through (`return false`):
 * - All events when Press is Normal and Long/Double are off.
 * - Release (`ACTION_UP`) when Press is Normal and Long press is set (after a short press).
 * - The full second press (`ACTION_DOWN`, repeats, `ACTION_UP`) when Double press is Normal.
 */
class KeyGestureDetector(
    private val onAction: (ButtonAction) -> Unit,
    private val handler: Handler = Handler(Looper.getMainLooper()),
) {
    private var pressedKey: ButtonKey? = null
    private var longFired = false
    private var passthroughKey: ButtonKey? = null
    private var pendingKey: ButtonKey? = null
    private var pendingSingle: ButtonAction? = null
    private var longRunnable: Runnable? = null
    private var doubleRunnable: Runnable? = null

    fun onKeyEvent(event: KeyEvent, mapping: ButtonMapping): Boolean {
        val key = mapping.key
        if (mapping.single == ButtonAction.Normal && mapping.longPress == null && mapping.doublePress == null) {
            return false
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (passthroughKey == key) {
                    if (event.repeatCount > 0) return false
                    // A fresh press without a prior release means the previous key-up was dropped.
                    passthroughKey = null
                }
                if (event.repeatCount > 0) return true
                // A second press on another button finishes any pending single press on the first.
                if (pendingKey != null && pendingKey != key) flushPending()

                if (pendingKey == key && mapping.doublePress != null) {
                    clearPending()
                    cancelLong()
                    if (mapping.doublePress == ButtonAction.Normal) {
                        pressedKey = null
                        longFired = false
                        passthroughKey = key
                        return false
                    }
                    pressedKey = key
                    longFired = true
                    onAction(mapping.doublePress)
                    return true
                }

                cancelLong()
                pressedKey = key
                longFired = false
                val longAction = mapping.longPress
                if (longAction != null) {
                    val r = Runnable {
                        if (pressedKey == key) {
                            longFired = true
                            longRunnable = null
                            onAction(longAction)
                        }
                    }
                    longRunnable = r
                    handler.postDelayed(r, LONG_PRESS_MS)
                }
                return true
            }
            KeyEvent.ACTION_UP -> {
                if (passthroughKey == key) {
                    passthroughKey = null
                    return false
                }
                cancelLong()
                if (pressedKey != key) return true
                pressedKey = null
                if (event.isCanceled || longFired) {
                    longFired = false
                    return true
                }
                if (mapping.doublePress != null) {
                    clearPending()
                    pendingKey = key
                    pendingSingle = mapping.single
                    val r = Runnable { flushPending() }
                    doubleRunnable = r
                    handler.postDelayed(r, DOUBLE_PRESS_MS)
                } else if (mapping.single == ButtonAction.Normal) {
                    return false
                } else {
                    onAction(mapping.single)
                }
                return true
            }
            else -> return passthroughKey != key
        }
    }

    fun reset() {
        cancelLong()
        clearPending()
        pressedKey = null
        longFired = false
        passthroughKey = null
    }

    private fun cancelLong() {
        longRunnable?.let(handler::removeCallbacks)
        longRunnable = null
    }

    private fun clearPending() {
        doubleRunnable?.let(handler::removeCallbacks)
        doubleRunnable = null
        pendingKey = null
        pendingSingle = null
    }

    private fun flushPending() {
        val action = pendingSingle
        clearPending()
        if (action != null) onAction(action)
    }

    companion object {
        const val LONG_PRESS_MS = 500L
        const val DOUBLE_PRESS_MS = 280L
    }
}

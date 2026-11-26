package dev.ryly.deck.desktop.sys

import com.sun.jna.NativeLong
import dev.ryly.deck.protocol.KeyNames
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Keystrokes as posted CoreGraphics events, which macOS treats like a real keyboard. Posting needs
 * Accessibility access (System Settings > Privacy & Security > Accessibility); the prompt is shown
 * the first time the deck sends a key, not at startup.
 *
 * `super` is Command, `alt` is Option. Media keys (volume, brightness, playback) are posted as
 * the keyboard's top row sends them. Text is typed as Unicode, so it doesn't depend on the layout.
 *
 * All events are posted from one thread, in call order, like [UinputKeyboard].
 */
class MacKeyboard : KeyBackend {
    private val _problem = MutableStateFlow<String?>("Not started")
    override val problem: StateFlow<String?> = _problem.asStateFlow()

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "cgevent").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val cg = MacNative.coreGraphics

    // Only touched on the executor thread.
    /** How many presses hold each key down, so overlapping holds share a key. */
    private val held = HashMap<MacKey, Int>()
    private var asked = false

    override fun start() {
        submit { checkAccess(prompt = false) }
    }

    override fun requestAccess() {
        submit { cg?.CGRequestPostEventAccess(); checkAccess(prompt = false) }
    }

    override fun press(combo: String) {
        val keys = parse(combo) ?: return
        submit { if (checkAccess()) keys.forEach { down(it); pause(STEP_MS) } }
    }

    override fun release(combo: String) {
        val keys = parse(combo) ?: return
        submit { keys.asReversed().forEach { up(it); pause(STEP_MS) } }
    }

    override fun tap(combo: String) {
        val keys = parse(combo) ?: return
        submit { if (checkAccess()) tapKeys(keys) }
    }

    override suspend fun type(text: String) {
        withContext(dispatcher) {
            if (!checkAccess()) return@withContext
            var i = 0
            while (i < text.length) {
                coroutineContext.ensureActive()
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                when (cp) {
                    '\r'.code -> if (i >= text.length || text[i] != '\n') tapKeys(listOf(MacKeyMap.RETURN))
                    '\n'.code -> tapKeys(listOf(MacKeyMap.RETURN))
                    '\t'.code -> tapKeys(listOf(MacKeyMap.TAB))
                    else -> typeUnicode(cp)
                }
                pause(CHAR_MS)
            }
        }
    }

    override fun close() {
        try {
            executor.submit { releaseAll() }.get()
        } catch (_: Exception) {
        }
        _problem.value = "Closed"
    }

    // --- executor thread ---

    private fun submit(block: () -> Unit) {
        try {
            executor.execute {
                try {
                    block()
                } catch (e: Throwable) {
                    _problem.value = "Keystroke error: ${e.message ?: e}"
                }
            }
        } catch (_: Exception) {
            // Executor shut down; nothing to do.
        }
    }

    /**
     * True when events can be posted. Without access, asks macOS once per run (it shows its own
     * prompt only the first time), then reports how to allow it. Checked on every use, so access
     * granted later starts working without a restart.
     */
    private fun checkAccess(prompt: Boolean = true): Boolean {
        val g = cg ?: run { _problem.value = "Can't load CoreGraphics"; return false }
        if (g.CGPreflightPostEventAccess() != 0.toByte()) {
            _problem.value = null
            return true
        }
        if (prompt && !asked) {
            asked = true
            if (g.CGRequestPostEventAccess() != 0.toByte()) { _problem.value = null; return true }
        }
        _problem.value = "Allow Deck in System Settings > Privacy & Security > Accessibility"
        return false
    }

    private fun tapKeys(keys: List<MacKey>) {
        val mods = keys.dropLast(1)
        val key = keys.last()
        mods.forEach { down(it); pause(STEP_MS) }
        down(key)
        pause(TAP_MS)
        up(key)
        mods.asReversed().forEach { pause(STEP_MS); up(it) }
    }

    private fun down(k: MacKey) {
        val n = held[k] ?: 0
        held[k] = n + 1
        if (n == 0) post(k, true)
    }

    private fun up(k: MacKey) {
        val n = held[k] ?: return
        if (n > 1) held[k] = n - 1 else {
            held.remove(k)
            post(k, false)
        }
    }

    private fun releaseAll() {
        held.keys.toList().asReversed().forEach { k -> held.remove(k); post(k, false) }
    }

    /** Modifier flags of what's held down now; every posted key carries them. */
    private fun flags(): Long = held.keys.fold(0L) { acc, k -> acc or k.flag }

    private fun post(k: MacKey, down: Boolean) {
        if (k.media >= 0) { MacNative.postMediaKey(k.media, down); return }
        key(k.code, down, flags())
    }

    private fun key(code: Int, down: Boolean, flags: Long, unicode: ShortArray? = null) {
        val g = cg ?: return
        val e = g.CGEventCreateKeyboardEvent(null, code.toShort(), if (down) 1 else 0) ?: return
        try {
            g.CGEventSetFlags(e, flags)
            if (unicode != null) g.CGEventKeyboardSetUnicodeString(e, NativeLong(unicode.size.toLong()), unicode)
            g.CGEventPost(MacNative.HID_EVENT_TAP, e)
        } finally {
            g.CFRelease(e)
        }
    }

    /** One character as a Unicode key event: no modifiers, independent of the keyboard layout. */
    private fun typeUnicode(cp: Int) {
        val chars = Character.toChars(cp).map { it.code.toShort() }.toShortArray()
        key(0, true, 0L, chars)
        pause(TAP_MS / 2)
        key(0, false, 0L, chars)
    }

    private fun pause(ms: Long) = Thread.sleep(ms)

    /** Null if the combo has a key macOS has no code for (f21-f24, printscreen...): it's not sent at all. */
    private fun parse(combo: String): List<MacKey>? {
        val names = KeyNames.normalize(combo)?.split('+') ?: return null
        val keys = names.map { MacKeyMap.keys[it] ?: run { System.err.println("Keys: no macOS key for $it in $combo"); return null } }
        return keys.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val STEP_MS = 8L
        const val TAP_MS = 20L
        const val CHAR_MS = 6L
    }
}

/** A key: a virtual key code with its modifier flag (0 for other keys), or a media key ([media] >= 0). */
data class MacKey(val code: Int, val flag: Long = 0L, val media: Int = -1)

/** Protocol [KeyNames] to macOS virtual key codes (Carbon's kVK_* constants, ANSI positions). */
object MacKeyMap {
    val RETURN = MacKey(0x24)
    val TAB = MacKey(0x30)

    private fun media(nx: Int) = MacKey(-1, media = nx)

    val keys: Map<String, MacKey> = buildMap {
        put("ctrl", MacKey(0x3B, 0x40000)) // kCGEventFlagMaskControl
        put("shift", MacKey(0x38, 0x20000)) // kCGEventFlagMaskShift
        put("alt", MacKey(0x3A, 0x80000)) // Option, kCGEventFlagMaskAlternate
        put("super", MacKey(0x37, 0x100000)) // Command, kCGEventFlagMaskCommand
        val letters = mapOf(
            'a' to 0x00, 's' to 0x01, 'd' to 0x02, 'f' to 0x03, 'h' to 0x04, 'g' to 0x05, 'z' to 0x06, 'x' to 0x07,
            'c' to 0x08, 'v' to 0x09, 'b' to 0x0B, 'q' to 0x0C, 'w' to 0x0D, 'e' to 0x0E, 'r' to 0x0F, 'y' to 0x10,
            't' to 0x11, 'o' to 0x1F, 'u' to 0x20, 'i' to 0x22, 'p' to 0x23, 'l' to 0x25, 'j' to 0x26, 'k' to 0x28,
            'n' to 0x2D, 'm' to 0x2E,
        )
        letters.forEach { (c, code) -> put("$c", MacKey(code)) }
        val digits = listOf(0x1D, 0x12, 0x13, 0x14, 0x15, 0x17, 0x16, 0x1A, 0x1C, 0x19) // 0..9
        digits.forEachIndexed { i, code -> put("$i", MacKey(code)) }
        val fKeys = listOf(
            0x7A, 0x78, 0x63, 0x76, 0x60, 0x61, 0x62, 0x64, 0x65, 0x6D, 0x67, 0x6F, // F1..F12
            0x69, 0x6B, 0x71, 0x6A, 0x40, 0x4F, 0x50, 0x5A, // F13..F20 (macOS has no F21..F24)
        )
        fKeys.forEachIndexed { i, code -> put("f${i + 1}", MacKey(code)) }
        putAll(
            mapOf(
                "enter" to RETURN, "esc" to MacKey(0x35), "tab" to TAB, "space" to MacKey(0x31),
                "backspace" to MacKey(0x33), "delete" to MacKey(0x75), "insert" to MacKey(0x72), // Help, where Insert is
                "home" to MacKey(0x73), "end" to MacKey(0x77), "pageup" to MacKey(0x74), "pagedown" to MacKey(0x79),
                "up" to MacKey(0x7E), "down" to MacKey(0x7D), "left" to MacKey(0x7B), "right" to MacKey(0x7C),
                "minus" to MacKey(0x1B), "equal" to MacKey(0x18), "leftbrace" to MacKey(0x21), "rightbrace" to MacKey(0x1E),
                "backslash" to MacKey(0x2A), "semicolon" to MacKey(0x29), "apostrophe" to MacKey(0x27),
                "grave" to MacKey(0x32), "comma" to MacKey(0x2B), "dot" to MacKey(0x2F), "slash" to MacKey(0x2C),
                "capslock" to MacKey(0x39), "menu" to MacKey(0x6E), // kVK_ContextualMenu
                "volumeup" to media(MacNative.NX_KEYTYPE_SOUND_UP), "volumedown" to media(MacNative.NX_KEYTYPE_SOUND_DOWN),
                "mute" to media(MacNative.NX_KEYTYPE_MUTE), "playpause" to media(MacNative.NX_KEYTYPE_PLAY),
                "nextsong" to media(MacNative.NX_KEYTYPE_NEXT), "previoussong" to media(MacNative.NX_KEYTYPE_PREVIOUS),
                "brightnessup" to media(MacNative.NX_KEYTYPE_BRIGHTNESS_UP),
                "brightnessdown" to media(MacNative.NX_KEYTYPE_BRIGHTNESS_DOWN),
            ),
        )
        // No macOS key: f21..f24, printscreen, pause, micmute, stopcd.
    }
}

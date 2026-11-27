package dev.ryly.deck.desktop.sys

import dev.ryly.deck.protocol.KeyNames
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * Keystrokes through SendInput, which Windows treats like a real keyboard. Keys are sent as scan
 * codes (where the key is, like uinput on Linux), so Windows maps them through the active layout
 * and games that read raw input see them too. Media and volume keys go as virtual keys. Text is
 * typed as Unicode, so it doesn't depend on the layout.
 *
 * Needs no setup. Windows doesn't let a normal app type into apps running as administrator, and
 * doesn't say when it drops those keys.
 *
 * All events are sent from one thread, in call order, like [UinputKeyboard].
 */
class WinKeyboard : KeyBackend {
    private val _problem = MutableStateFlow<String?>("Not started")
    override val problem: StateFlow<String?> = _problem.asStateFlow()

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "sendinput").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()

    // Only touched on the executor thread.
    /** How many presses hold each key down, so overlapping holds share a key. */
    private val held = LinkedHashMap<WinKey, Int>()

    override fun start() {
        submit { _problem.value = if (WinNative.user32 == null) "Can't load user32" else null }
    }

    override fun press(combo: String) {
        val keys = parse(combo) ?: return
        submit { keys.forEach { down(it); pause(STEP_MS) } }
    }

    override fun release(combo: String) {
        val keys = parse(combo) ?: return
        submit { keys.asReversed().forEach { up(it); pause(STEP_MS) } }
    }

    override fun tap(combo: String) {
        val keys = parse(combo) ?: return
        submit { tapKeys(keys) }
    }

    override suspend fun type(text: String) {
        withContext(dispatcher) {
            // Let go of modifiers held by press() so they don't change what's typed, then restore them.
            val mods = held.filterKeys { it in WinKeyMap.MODIFIERS }
            mods.keys.forEach { held.remove(it); send(it, false) }
            try {
                var i = 0
                while (i < text.length) {
                    coroutineContext.ensureActive()
                    val c = text[i++]
                    when (c) {
                        '\r' -> if (i >= text.length || text[i] != '\n') tapKeys(listOf(WinKeyMap.ENTER))
                        '\n' -> tapKeys(listOf(WinKeyMap.ENTER))
                        '\t' -> tapKeys(listOf(WinKeyMap.TAB))
                        // Each UTF-16 unit on its own, surrogate pairs included: Windows joins them.
                        else -> {
                            WinNative.sendKey(0, c.code, WinNative.KEYEVENTF_UNICODE)
                            WinNative.sendKey(0, c.code, WinNative.KEYEVENTF_UNICODE or WinNative.KEYEVENTF_KEYUP)
                        }
                    }
                    pause(CHAR_MS)
                }
            } finally {
                mods.forEach { (k, n) -> held[k] = n; send(k, true) }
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

    private fun tapKeys(keys: List<WinKey>) {
        val mods = keys.dropLast(1)
        val key = keys.last()
        mods.forEach { down(it); pause(STEP_MS) }
        down(key)
        pause(TAP_MS)
        up(key)
        mods.asReversed().forEach { pause(STEP_MS); up(it) }
    }

    private fun down(k: WinKey) {
        val n = held[k] ?: 0
        held[k] = n + 1
        if (n == 0) send(k, true)
    }

    private fun up(k: WinKey) {
        val n = held[k] ?: return
        if (n > 1) held[k] = n - 1 else {
            held.remove(k)
            send(k, false)
        }
    }

    private fun releaseAll() {
        held.keys.toList().asReversed().forEach { k -> held.remove(k); send(k, false) }
    }

    private fun send(k: WinKey, down: Boolean) {
        var flags = if (down) 0 else WinNative.KEYEVENTF_KEYUP
        if (k.extended) flags = flags or WinNative.KEYEVENTF_EXTENDEDKEY
        if (k.vk == 0) flags = flags or WinNative.KEYEVENTF_SCANCODE
        if (!WinNative.sendKey(k.vk, k.scan, flags)) System.err.println("Keys: Windows didn't take a key event")
    }

    private fun pause(ms: Long) = Thread.sleep(ms)

    /** Null if the combo has a key Windows has no code for (micmute, brightness): it's not sent at all. */
    private fun parse(combo: String): List<WinKey>? {
        val names = KeyNames.normalize(combo)?.split('+') ?: return null
        val keys = names.map { WinKeyMap.keys[it] ?: run { System.err.println("Keys: no Windows key for $it in $combo"); return null } }
        return keys.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val STEP_MS = 8L
        const val TAP_MS = 20L
        const val CHAR_MS = 4L
    }
}

/**
 * A key: a set 1 scan code (with the E0 prefix as [extended]), or a virtual key ([vk] != 0) for
 * keys that have no fixed scan code, like the media keys.
 */
data class WinKey(val scan: Int, val extended: Boolean = false, val vk: Int = 0)

/** Protocol [KeyNames] to Windows keys. */
object WinKeyMap {
    val ENTER = WinKey(0x1C)
    val TAB = WinKey(0x0F)
    private fun e0(scan: Int) = WinKey(scan, extended = true)
    private fun vk(code: Int) = WinKey(0, extended = true, vk = code)

    private val ctrl = WinKey(0x1D)
    private val shift = WinKey(0x2A)
    private val alt = WinKey(0x38)
    private val win = e0(0x5B)
    val MODIFIERS = setOf(ctrl, shift, alt, win)

    val keys: Map<String, WinKey> = buildMap {
        put("ctrl", ctrl)
        put("shift", shift)
        put("alt", alt)
        put("super", win)
        // The main block's set 1 scan codes are Linux's evdev codes (KeyMap), for every key there.
        val main = ('a'..'z').map { "$it" } + ('0'..'9').map { "$it" } + (1..12).map { "f$it" } + listOf(
            "enter", "esc", "tab", "space", "backspace", "minus", "equal", "leftbrace", "rightbrace", "backslash",
            "semicolon", "apostrophe", "grave", "comma", "dot", "slash", "capslock",
        )
        main.forEach { put(it, WinKey(KeyMap.codes.getValue(it))) }
        // F13..F23 are 0x64..0x6E, F24 is 0x76.
        (13..24).forEach { put("f$it", WinKey(if (it == 24) 0x76 else 0x64 + it - 13)) }
        putAll(
            mapOf(
                "insert" to e0(0x52), "delete" to e0(0x53), "home" to e0(0x47), "end" to e0(0x4F),
                "pageup" to e0(0x49), "pagedown" to e0(0x51), "up" to e0(0x48), "down" to e0(0x50),
                "left" to e0(0x4B), "right" to e0(0x4D), "menu" to e0(0x5D), "printscreen" to e0(0x37),
                "pause" to WinKey(0, vk = 0x13), // VK_PAUSE: its scan code is a 6-byte sequence
                "volumeup" to vk(0xAF), "volumedown" to vk(0xAE), "mute" to vk(0xAD), "playpause" to vk(0xB3),
                "nextsong" to vk(0xB0), "previoussong" to vk(0xB1), "stopcd" to vk(0xB2),
            ),
        )
        // No Windows key: micmute, brightnessup, brightnessdown.
    }
}

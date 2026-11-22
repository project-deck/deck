package dev.ryly.deck.desktop.sys

import dev.ryly.deck.protocol.KeyNames

/** Protocol [KeyNames] and US QWERTY characters to Linux evdev key codes (linux/input-event-codes.h). */
object KeyMap {
    const val KEY_LEFTCTRL = 29
    const val KEY_LEFTSHIFT = 42
    const val KEY_LEFTALT = 56
    const val KEY_LEFTMETA = 125
    const val KEY_ENTER = 28
    const val KEY_TAB = 15
    const val KEY_SPACE = 57
    const val KEY_U = 22

    private val letters = mapOf(
        'q' to 16, 'w' to 17, 'e' to 18, 'r' to 19, 't' to 20, 'y' to 21, 'u' to 22, 'i' to 23, 'o' to 24, 'p' to 25,
        'a' to 30, 's' to 31, 'd' to 32, 'f' to 33, 'g' to 34, 'h' to 35, 'j' to 36, 'k' to 37, 'l' to 38,
        'z' to 44, 'x' to 45, 'c' to 46, 'v' to 47, 'b' to 48, 'n' to 49, 'm' to 50,
    )

    /** KEY_1..KEY_9 are 2..10, KEY_0 is 11. */
    private fun digit(c: Char) = if (c == '0') 11 else c - '1' + 2

    private val fKeys = (1..24).associate {
        "f$it" to when {
            it <= 10 -> 58 + it // KEY_F1 = 59
            it <= 12 -> 76 + it // KEY_F11 = 87
            else -> 170 + it // KEY_F13 = 183
        }
    }

    /** Every protocol key name to its code. */
    val codes: Map<String, Int> = buildMap {
        put("ctrl", KEY_LEFTCTRL)
        put("shift", KEY_LEFTSHIFT)
        put("alt", KEY_LEFTALT)
        put("super", KEY_LEFTMETA)
        letters.forEach { (c, code) -> put("$c", code) }
        ('0'..'9').forEach { put("$it", digit(it)) }
        putAll(fKeys)
        putAll(
            mapOf(
                "enter" to KEY_ENTER, "esc" to 1, "tab" to KEY_TAB, "space" to KEY_SPACE, "backspace" to 14,
                "delete" to 111, "insert" to 110, "home" to 102, "end" to 107, "pageup" to 104, "pagedown" to 109,
                "up" to 103, "down" to 108, "left" to 105, "right" to 106, "minus" to 12, "equal" to 13,
                "leftbrace" to 26, "rightbrace" to 27, "backslash" to 43, "semicolon" to 39, "apostrophe" to 40,
                "grave" to 41, "comma" to 51, "dot" to 52, "slash" to 53, "capslock" to 58,
                "printscreen" to 99, // KEY_SYSRQ: what a PC keyboard's PrtSc key sends
                "pause" to 119,
                "menu" to 127, // KEY_COMPOSE: the PC "context menu" key (KEY_MENU 139 is a remote's menu)
                "volumeup" to 115, "volumedown" to 114, "mute" to 113, "micmute" to 248, "playpause" to 164,
                "nextsong" to 163, "previoussong" to 165, "stopcd" to 166,
                "brightnessdown" to 224, "brightnessup" to 225,
            ),
        )
    }

    init {
        val missing = (KeyNames.MODIFIERS + KeyNames.KEYS).filter { it !in codes }
        check(missing.isEmpty()) { "No evdev code for $missing" }
    }

    /** A key and whether shift must be held, for one character on a US QWERTY layout. */
    data class Stroke(val code: Int, val shift: Boolean)

    private val shifted = mapOf(
        '!' to '1', '@' to '2', '#' to '3', '$' to '4', '%' to '5', '^' to '6', '&' to '7', '*' to '8', '(' to '9',
        ')' to '0', '_' to '-', '+' to '=', '{' to '[', '}' to ']', '|' to '\\', ':' to ';', '"' to '\'', '~' to '`',
        '<' to ',', '>' to '.', '?' to '/',
    )
    private val punct = mapOf(
        '-' to 12, '=' to 13, '[' to 26, ']' to 27, '\\' to 43, ';' to 39, '\'' to 40, '`' to 41, ',' to 51,
        '.' to 52, '/' to 53, ' ' to KEY_SPACE, '\n' to KEY_ENTER, '\t' to KEY_TAB,
    )

    /** Null for characters a US layout can't type directly (use Unicode entry instead). */
    fun stroke(c: Char): Stroke? = when (c) {
        in 'a'..'z' -> Stroke(letters.getValue(c), false)
        in 'A'..'Z' -> Stroke(letters.getValue(c.lowercaseChar()), true)
        in '0'..'9' -> Stroke(digit(c), false)
        in shifted -> stroke(shifted.getValue(c))!!.copy(shift = true)
        in punct -> Stroke(punct.getValue(c), false)
        else -> null
    }
}

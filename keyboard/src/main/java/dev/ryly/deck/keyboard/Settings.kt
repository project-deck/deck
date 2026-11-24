package dev.ryly.deck.keyboard

import android.content.Context
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/** What holding a letter key does. */
enum class HoldFor(val label: String) { NONE("None"), ACCENTS("Accents"), REPEAT("Repeat") }

/**
 * Keyboard layouts that can be turned on in Settings and switched with the globe key.
 */
enum class KeyboardLayout(val label: String, val locale: Locale? = null) {
    ENGLISH("English", Locale.US),
    SPANISH("Español", Locale.forLanguageTag("es")),
    FRENCH("Français", Locale.FRENCH),
    GERMAN("Deutsch", Locale.GERMAN),
    PORTUGUESE("Português", Locale.forLanguageTag("pt")),
    ITALIAN("Italiano", Locale.ITALIAN),
    POLISH("Polski", Locale.forLanguageTag("pl")),
    TURKISH("Türkçe", Locale.forLanguageTag("tr")),
    VIETNAMESE("Tiếng Việt", Locale.forLanguageTag("vi")),
    RUSSIAN("Русский", Locale.forLanguageTag("ru")),
    UKRAINIAN("Українська", Locale.forLanguageTag("uk")),
    ARABIC("العربية", Locale.forLanguageTag("ar")),
    HINDI("हिन्दी", Locale.forLanguageTag("hi")),
    KOREAN("한국어", Locale.KOREAN),
    JAPANESE("日本語", Locale.JAPANESE),
    CHINESE("中文", Locale.SIMPLIFIED_CHINESE),
    EMOJI("Emojis", null),
}

/** Gamepad buttons that can be bound to a shortcut. A and the d-pad are fixed. */
enum class Pad(val keyCode: Int, val label: String) {
    B(KeyEvent.KEYCODE_BUTTON_B, "B"),
    X(KeyEvent.KEYCODE_BUTTON_X, "X"),
    Y(KeyEvent.KEYCODE_BUTTON_Y, "Y"),
    L1(KeyEvent.KEYCODE_BUTTON_L1, "L1"),
    R1(KeyEvent.KEYCODE_BUTTON_R1, "R1"),
    L2(KeyEvent.KEYCODE_BUTTON_L2, "L2"),
    R2(KeyEvent.KEYCODE_BUTTON_R2, "R2"),
    L3(KeyEvent.KEYCODE_BUTTON_THUMBL, "L3"),
    R3(KeyEvent.KEYCODE_BUTTON_THUMBR, "R3"),
    PLUS(KeyEvent.KEYCODE_BUTTON_START, "+"),
    MINUS(KeyEvent.KEYCODE_BUTTON_SELECT, "−");

    companion object {
        fun of(keyCode: Int): Pad? = entries.firstOrNull { it.keyCode == keyCode }
    }
}

/** Shortcuts a gamepad button can do. */
enum class Action(val label: String, val default: Pad?) {
    BACKSPACE("Backspace", Pad.B),
    SPACE("Space", Pad.Y),
    OK("OK", Pad.PLUS),
    CANCEL("Cancel", Pad.MINUS),
    SUGGESTIONS("Go to suggestions", Pad.X),
    PICK_TOP_SUGGESTION("Pick top suggestion", null),
    CURSOR_LEFT("Cursor left", Pad.L1),
    CURSOR_RIGHT("Cursor right", Pad.R1),
    TO_START("Cursor to start", Pad.L2),
    TO_END("Cursor to end", Pad.R2),
    SHIFT("Shift", Pad.L3),
    SYMBOLS("Symbols", Pad.R3),
}

/** Vibration strengths, from the settings slider (0 is off). */
val VIBRATION_LEVELS = listOf("Off", "Light", "Medium", "Strong")
val REPEAT_DELAYS = listOf(200, 300, 400, 500, 650, 800)
/** Repeats per second. */
val REPEAT_RATES = listOf(8, 12, 16, 20, 25, 30)

data class KbSettings(
    /** Send every key to the app as it's typed, instead of replacing its text on OK. */
    val liveTyping: Boolean = false,
    val holdFor: HoldFor = HoldFor.ACCENTS,
    /** Milliseconds before a held key repeats (or shows its accents). */
    val repeatDelay: Int = 400,
    val repeatRate: Int = 20,
    /** Index into [VIBRATION_LEVELS]. */
    val vibration: Int = 2,
    /** 0 is off, 10 is full volume. */
    val sound: Int = 5,
    val bindings: Map<Action, Pad?> = Action.entries.associateWith { it.default },
    /** Optional keys at the right of the bottom row. */
    val showSymbols: Boolean = true,
    val showAccents: Boolean = false,
    /** The cursor left and right keys. */
    val showArrows: Boolean = true,
    /** The keyboard slides in and out. */
    val animations: Boolean = true,
    /** Filter offensive words out of suggestions. */
    val hideOffensiveWords: Boolean = true,
    /** Enabled keyboard layouts, in the order shown by the layout picker. */
    val layouts: List<KeyboardLayout> = listOf(KeyboardLayout.ENGLISH, KeyboardLayout.EMOJI),
    /** Blur the app behind the keyboard, where the device can. */
    val blur: Boolean = true,
    /** See-through keyboard, with the opacities below (0 to 10, in tenths). */
    val transparent: Boolean = false,
    /** The dimmed layer over the app. */
    val backdropOpacity: Int = 6,
    /** Everything the keyboard draws: the text field and the panel, with their keys and text. */
    val keyboardOpacity: Int = 10,
    /** The panel behind the keys. */
    val frameOpacity: Int = 4,
    /** Each key, suggestion and the text field's box. */
    val keysOpacity: Int = 7,
) {
    /** The keyboard's look as opacities from 0 to 1, with transparency on or off. */
    val glass: Glass get() = if (!transparent) Glass.OPAQUE else Glass(
        backdrop = backdropOpacity / 10f,
        keyboard = keyboardOpacity / 10f,
        frame = frameOpacity / 10f,
        keys = keysOpacity / 10f,
    )

    fun actionFor(pad: Pad): Action? = bindings.entries.firstOrNull { it.value == pad }?.key
    fun padFor(action: Action): Pad? = bindings[action]
    fun availableLayouts(): List<KeyboardLayout> = KeyboardLayout.entries.filter { it !in layouts }
    fun addLayout(layout: KeyboardLayout): KbSettings = if (layout in layouts) this else copy(layouts = layouts + layout)
    fun removeLayout(layout: KeyboardLayout): KbSettings = if (layouts.size <= 1) this else copy(layouts = layouts - layout)
    fun moveLayout(layout: KeyboardLayout, delta: Int): KbSettings {
        val i = layouts.indexOf(layout)
        val j = i + delta
        if (i < 0 || j !in layouts.indices) return this
        val next = layouts.toMutableList()
        next[i] = next[j].also { next[j] = next[i] }
        return copy(layouts = next)
    }

    /** Binds [pad] to [action]. The action that had [pad] takes [action]'s old button, if any. */
    fun bind(action: Action, pad: Pad?): KbSettings {
        val old = bindings[action]
        val other = pad?.let(::actionFor)?.takeIf { it != action }
        val next = bindings.toMutableMap()
        next[action] = pad
        if (other != null) next[other] = old
        return copy(bindings = next)
    }
}

/** Opacities of the keyboard's layers, 0 to 1. [backdrop] is null for the default dim. */
data class Glass(val backdrop: Float?, val keyboard: Float, val frame: Float, val keys: Float) {
    companion object {
        val OPAQUE = Glass(backdrop = null, keyboard = 1f, frame = 1f, keys = 1f)
    }
}

/** The settings, shared by the keyboard and its settings screen (one process). */
object Store {
    /** About as many as fit in the top row beside the close button on the deck (about 1000dp wide). */
    private const val MAX_RECENT_EMOJIS = 12
    private const val EMOJI_SEP = "\u001F"

    var settings by mutableStateOf(KbSettings())
        private set
    var recentEmojis by mutableStateOf<List<String>>(emptyList())
        private set
    private var loaded = false

    fun load(context: Context): KbSettings {
        if (loaded) return settings
        val sp = prefs(context)
        val d = KbSettings()
        recentEmojis = sp.getString("recent_emojis", "").orEmpty()
            .split(EMOJI_SEP)
            .filter { it.isNotEmpty() }
            .distinct()
            .take(MAX_RECENT_EMOJIS)
        settings = KbSettings(
            liveTyping = sp.getBoolean("live_typing", d.liveTyping),
            holdFor = runCatching { HoldFor.valueOf(sp.getString("hold_for", null)!!) }.getOrDefault(d.holdFor),
            repeatDelay = sp.getInt("repeat_delay", d.repeatDelay),
            repeatRate = sp.getInt("repeat_rate", d.repeatRate),
            vibration = sp.getInt("vibration", d.vibration).coerceIn(VIBRATION_LEVELS.indices),
            sound = sp.getInt("sound", d.sound).coerceIn(0, 10),
            bindings = Action.entries.associateWith { a ->
                if (!sp.contains("bind_${a.name}")) a.default
                else sp.getString("bind_${a.name}", "").takeUnless { it.isNullOrEmpty() }?.let { runCatching { Pad.valueOf(it) }.getOrNull() }
            },
            showSymbols = sp.getBoolean("show_symbols", d.showSymbols),
            showAccents = sp.getBoolean("show_accents", d.showAccents),
            showArrows = sp.getBoolean("show_arrows", d.showArrows),
            animations = sp.getBoolean("animations", d.animations),
            hideOffensiveWords = sp.getBoolean("hide_offensive_words", d.hideOffensiveWords),
            layouts = if (!sp.contains("layouts")) d.layouts else {
                sp.getString("layouts", "").orEmpty()
                    .split(',')
                    .mapNotNull { name -> runCatching { KeyboardLayout.valueOf(name) }.getOrNull() }
                    .distinct()
                    .ifEmpty { listOf(KeyboardLayout.ENGLISH) }
            },
            blur = sp.getBoolean("blur", d.blur),
            transparent = sp.getBoolean("transparent", d.transparent),
            backdropOpacity = sp.getInt("backdrop_opacity", d.backdropOpacity).coerceIn(0, 10),
            keyboardOpacity = sp.getInt("keyboard_opacity", d.keyboardOpacity).coerceIn(1, 10),
            frameOpacity = sp.getInt("frame_opacity", d.frameOpacity).coerceIn(0, 10),
            keysOpacity = sp.getInt("keys_opacity", d.keysOpacity).coerceIn(0, 10),
        )
        loaded = true
        return settings
    }

    fun update(context: Context, change: (KbSettings) -> KbSettings) {
        val s = change(load(context))
        settings = s
        prefs(context).edit().apply {
            putBoolean("live_typing", s.liveTyping)
            putString("hold_for", s.holdFor.name)
            putInt("repeat_delay", s.repeatDelay)
            putInt("repeat_rate", s.repeatRate)
            putInt("vibration", s.vibration)
            putInt("sound", s.sound)
            putBoolean("show_symbols", s.showSymbols)
            putBoolean("show_accents", s.showAccents)
            putBoolean("show_arrows", s.showArrows)
            putBoolean("animations", s.animations)
            putBoolean("hide_offensive_words", s.hideOffensiveWords)
            putString("layouts", s.layouts.joinToString(",") { it.name })
            putBoolean("blur", s.blur)
            putBoolean("transparent", s.transparent)
            putInt("backdrop_opacity", s.backdropOpacity)
            putInt("keyboard_opacity", s.keyboardOpacity)
            putInt("frame_opacity", s.frameOpacity)
            putInt("keys_opacity", s.keysOpacity)
            Action.entries.forEach { putString("bind_${it.name}", s.bindings[it]?.name ?: "") }
        }.apply()
    }

    fun recordEmoji(context: Context, emoji: String) {
        load(context)
        val next = (listOf(emoji) + recentEmojis.filter { it != emoji }).take(MAX_RECENT_EMOJIS)
        recentEmojis = next
        prefs(context).edit().putString("recent_emojis", next.joinToString(EMOJI_SEP)).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("keyboard", Context.MODE_PRIVATE)
}

/** Whether the keyboard is on screen, so the settings screen knows when its test ends. */
object KeyboardShown {
    var shown by mutableStateOf(false)
}

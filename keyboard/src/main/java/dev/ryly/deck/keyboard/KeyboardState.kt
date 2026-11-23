package dev.ryly.deck.keyboard

import android.text.InputType
import android.text.TextUtils
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What the app's text field asks for, read from its [EditorInfo]. */
data class Field(
    val hint: String = "",
    val password: Boolean = false,
    /** A password field that shows its text anyway (TYPE_TEXT_VARIATION_VISIBLE_PASSWORD). */
    val visiblePassword: Boolean = false,
    val multiLine: Boolean = false,
    val email: Boolean = false,
    val suggestions: Boolean = true,
    /** EditorInfo.IME_ACTION_*; NONE when OK should only close. */
    val action: Int = EditorInfo.IME_ACTION_NONE,
    val capsMode: Int = 0,
) {
    companion object {
        fun of(info: EditorInfo): Field {
            val type = info.inputType
            val cls = type and InputType.TYPE_MASK_CLASS
            val variation = type and InputType.TYPE_MASK_VARIATION
            val text = cls == InputType.TYPE_CLASS_TEXT
            val password = (text && variation in PASSWORD_VARIATIONS) ||
                (cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
            val multiLine = text && type and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
            val email = text && (variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS)
            val noEnterAction = info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            val rawHint = (info.hintText ?: info.label)?.toString().orEmpty()
            val fallbackHint = when {
                action == EditorInfo.IME_ACTION_SEARCH -> "Search"
                email -> "Email"
                password -> "Password"
                else -> ""
            }
            return Field(
                hint = rawHint.ifBlank { fallbackHint },
                password = password,
                visiblePassword = text && variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                multiLine = multiLine,
                email = email,
                suggestions = text && !password && !email &&
                    variation != InputType.TYPE_TEXT_VARIATION_URI &&
                    type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS == 0,
                action = if (multiLine && noEnterAction) EditorInfo.IME_ACTION_NONE else action,
                capsMode = if (text) type and (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_CAP_WORDS or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) else 0,
            )
        }

        private val PASSWORD_VARIATIONS = setOf(
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
        )
    }
}

/** Edits as they happen, so live typing can mirror them into the app. */
interface EditSink {
    fun inserted(text: String)
    fun deleted(before: Int)
    fun moved(cursor: Int, delta: Int)
}

/** The accent options shown while holding A on a key, or after a long press. */
data class Accents(val key: Key, val chars: List<Char>, val index: Int)

/**
 * Everything the keyboard shows: its own text and cursor, the layer and shift, and which key
 * has gamepad focus. All edits go through here; [sink] hears about each one.
 */
class KeyboardState(private val sink: EditSink) {
    var field by mutableStateOf(Field())
        private set
    var text by mutableStateOf("")
        private set
    var cursor by mutableIntStateOf(0)
        private set
    var layer by mutableStateOf(Layer.LETTERS)
        private set
    var shift by mutableStateOf(Shift.OFF)
        private set
    var showPassword by mutableStateOf(false)
        private set
    var suggestions by mutableStateOf<List<String>>(emptyList())
    var offerShowOffensive by mutableStateOf(false)

    /** The focused cell. For keys spanning several cells, which one the focus entered by. */
    var focusRow by mutableIntStateOf(1)
        private set
    var focusCol by mutableIntStateOf(0)
        private set
    /** Focused suggestion (or the show-password toggle), or -1 when focus is on the keys. */
    var topFocus by mutableIntStateOf(-1)
        private set
    var accents by mutableStateOf<Accents?>(null)
        private set
    /** The keys, with the optional ones that are turned on in Settings. */
    var grid by mutableStateOf(Grid())
    /** The gamepad was used last: show the focus ring. */
    var usingPad by mutableStateOf(true)
    /** Per-key press counters; bumped on each tap or repeat to flash a slight tint on that key. */
    val keyFlashes = mutableStateMapOf<Key, Int>()

    fun flash(key: Key) { keyFlashes[key] = (keyFlashes[key] ?: 0) + 1 }
    fun clearFlashes() { keyFlashes.clear() }

    val focusedKey: Key? get() = if (topFocus >= 0) null else grid.at(focusRow, focusCol)

    /** Suggestions (or the show-password toggle) on the left of the top row. */
    val leftTopCount: Int get() = when {
        this.field.password && !this.field.visiblePassword -> 1
        offerShowOffensive -> 1
        else -> suggestions.size
    }

    /** Items in the row above the keys: suggestions (or show-password), plus the close button. */
    val topCount: Int get() = leftTopCount + 1

    fun start(field: Field, text: String, grid: Grid) {
        this.field = field
        this.grid = grid
        this.text = text
        cursor = text.length
        layer = Layer.LETTERS
        shift = Shift.OFF
        showPassword = field.visiblePassword
        accents = null
        keyFlashes.clear()
        if (topFocus >= 0) topFocus = -1
        if (!enabled(grid.at(focusRow, focusCol))) { focusRow = 1; focusCol = 0 }
        autoShift()
    }

    // ---- What keys type and whether they work -------------------------------------------------

    fun charOf(key: Key): Char {
        val c = Grid.char(layer, field.email, key.row, key.col)
        return if (shift != Shift.OFF && layer != Layer.SYMBOLS) c.uppercaseChar() else c
    }

    fun enabled(key: Key): Boolean = when (key.fn) {
        Fn.RETURN -> field.multiLine
        Fn.SHIFT -> layer != Layer.SYMBOLS
        else -> true
    }

    // ---- Editing --------------------------------------------------------------------------------

    fun insert(s: String) {
        text = text.substring(0, cursor) + s + text.substring(cursor)
        cursor += s.length
        sink.inserted(s)
        if (shift == Shift.ONCE) shift = Shift.OFF
        autoShift()
    }

    fun backspace() {
        if (cursor == 0) return
        val start = text.offsetByCodePoints(cursor, -1)
        val n = cursor - start
        text = text.removeRange(start, cursor)
        cursor = start
        sink.deleted(n)
        autoShift()
    }

    fun moveCursor(delta: Int) {
        if (delta == 0) return
        val to = runCatching { text.offsetByCodePoints(cursor, delta) }.getOrElse { if (delta < 0) 0 else text.length }
        placeCursor(to)
    }

    fun placeCursor(to: Int) {
        val c = to.coerceIn(0, text.length)
        if (c == cursor) return
        val delta = text.codePointCount(minOf(c, cursor), maxOf(c, cursor)).let { if (c < cursor) -it else it }
        cursor = c
        sink.moved(c, delta)
    }

    /** The word being typed: from the last non-letter before the cursor up to the cursor. */
    fun currentWord(): String {
        var i = cursor
        while (i > 0 && (text[i - 1].isLetter() || text[i - 1] == '\'')) i--
        return text.substring(i, cursor)
    }

    fun pickSuggestion(word: String) {
        val typed = currentWord()
        repeat(typed.length) { backspace() }
        insert("$word ")
        topFocus = -1
    }

    // ---- Layers and shift ----------------------------------------------------------------------

    fun toggleLayer(target: Layer) {
        layer = if (layer == target) Layer.LETTERS else target
    }

    /** One press: shift for one letter. Pressing again turns it off. */
    fun toggleShift() {
        shift = if (shift == Shift.OFF) Shift.ONCE else Shift.OFF
    }

    fun capsLock() {
        shift = Shift.LOCK
    }

    fun togglePasswordShown() {
        showPassword = !showPassword
    }

    /** Capitalize where the field asks for it (start of a sentence or word). */
    private fun autoShift() {
        if (shift == Shift.LOCK || field.capsMode == 0) return
        shift = if (TextUtils.getCapsMode(text, cursor, field.capsMode) != 0) Shift.ONCE else Shift.OFF
    }

    // ---- Accents ----------------------------------------------------------------------------------

    fun openAccents(key: Key): Boolean {
        if (key.fn != Fn.CHAR) return false
        val base = charOf(key)
        val chars = Grid.variants(base)
        if (chars.isEmpty()) return false
        accents = Accents(key, chars, 0)
        return true
    }

    fun moveAccent(delta: Int) {
        val a = accents ?: return
        accents = a.copy(index = (a.index + delta).mod(a.chars.size))
    }

    fun selectAccent(index: Int) {
        val a = accents ?: return
        val i = index.coerceIn(a.chars.indices)
        if (a.index != i) accents = a.copy(index = i)
    }

    fun closeAccents() {
        accents = null
    }

    // ---- Gamepad focus ---------------------------------------------------------------------------

    fun focus(key: Key) {
        topFocus = -1
        focusRow = key.row
        focusCol = key.col
    }

    /**
     * Moves focus one key in a direction, wrapping at the edges. The row of suggestions sits
     * above the top row in the vertical cycle. Disabled keys are skipped. Moving back the other
     * way always returns to the same key, because focus remembers which cell of a big key it
     * entered by.
     */
    fun move(dRow: Int, dCol: Int) {
        if (topFocus >= 0) {
            if (dCol != 0) topFocus = (topFocus + dCol).mod(topCount)
            else {
                topFocus = -1
                focusRow = if (dRow > 0) 0 else Grid.ROWS - 1
                if (!enabled(grid.at(focusRow, focusCol))) move(dRow, 0)
            }
            return
        }
        var r = focusRow
        var c = focusCol
        repeat(Grid.ROWS + Grid.COLS) {
            val k = grid.at(r, c)
            if (dCol != 0) c = (if (dCol > 0) k.col + k.w else k.col - 1).mod(Grid.COLS)
            if (dRow != 0) {
                r = if (dRow > 0) k.row + k.h else k.row - 1
                if (r !in 0 until Grid.ROWS) {
                    if (topCount > 0) {
                        focusCol = c
                        topFocus = 0
                        return
                    }
                    r = r.mod(Grid.ROWS)
                }
            }
            if (enabled(grid.at(r, c))) {
                focusRow = r
                focusCol = c
                return
            }
        }
    }

    /** The suggestions button (X): jump to the first suggestion, or back to the key focus came from. */
    fun toggleTopFocus() {
        topFocus = if (topFocus >= 0 || leftTopCount == 0) -1 else 0
    }

    /** Suggestions changed: keep focus on a real item. */
    fun clampTopFocus() {
        if (topFocus >= topCount) topFocus = if (topCount == 0) -1 else topCount - 1
    }
}

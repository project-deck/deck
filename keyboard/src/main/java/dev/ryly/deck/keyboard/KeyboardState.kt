package dev.ryly.deck.keyboard

import android.icu.text.BreakIterator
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
    fun composed(text: String) {}
}

/** The accent options shown while holding A on a key, or after a long press. */
data class Accents(val key: Key, val chars: List<Char>, val index: Int)

/** Which area of the emoji layout has gamepad focus. */
enum class EmojiZone { SIDEBAR, GRID, ACTIONS }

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
    var activeLayout by mutableStateOf(KeyboardLayout.ENGLISH)
        private set
    var layer by mutableStateOf(Layer.LETTERS)
        private set
    var shift by mutableStateOf(Shift.OFF)
        private set
    var showPassword by mutableStateOf(false)
        private set
    var suggestions by mutableStateOf<List<String>>(emptyList())
    var localCandidates by mutableStateOf<List<String>>(emptyList())
        private set
    var composing by mutableStateOf("")
        private set
    var recentEmojis by mutableStateOf<List<String>>(emptyList())
    var offerShowOffensive by mutableStateOf(false)
    private var engine: ComposingEngine? = null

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
    /** Focused index in the layout picker popup, or null when closed. */
    var layoutPickerIndex by mutableStateOf<Int?>(null)
        private set
    /** Gamepad focus within the emoji layout. */
    var emojiZone by mutableStateOf(EmojiZone.GRID)
        private set
    var emojiCategory by mutableIntStateOf(0)
        private set
    var emojiRow by mutableIntStateOf(0)
        private set
    var emojiCol by mutableIntStateOf(0)
        private set
    var emojiAction by mutableIntStateOf(0)
        private set
    /** Bumped to scroll the emoji grid to [emojiScrollTargetCategory]'s header. */
    var emojiScrollVersion by mutableIntStateOf(0)
        private set
    var emojiScrollTargetCategory by mutableIntStateOf(0)
        private set
    /** The keys, with the optional ones that are turned on in Settings. */
    var grid by mutableStateOf(Grid())
    /** The gamepad was used last: show the focus ring. */
    var usingPad by mutableStateOf(true)
    /** Per-key press counters; bumped on each tap or repeat to flash a slight tint on that key. */
    val keyFlashes = mutableStateMapOf<Key, Int>()
    val emojiFlashes = mutableStateMapOf<String, Int>()
    val emojiActionFlashes = mutableStateMapOf<Fn, Int>()

    fun flash(key: Key) { keyFlashes[key] = (keyFlashes[key] ?: 0) + 1 }
    fun flashEmoji(emoji: String) { emojiFlashes[emoji] = (emojiFlashes[emoji] ?: 0) + 1 }
    fun flashEmojiAction(fn: Fn) { emojiActionFlashes[fn] = (emojiActionFlashes[fn] ?: 0) + 1 }
    fun clearFlashes() {
        keyFlashes.clear()
        emojiFlashes.clear()
        emojiActionFlashes.clear()
    }

    val focusedKey: Key? get() = if (topFocus >= 0) null else grid.at(focusRow, focusCol)

    /** Combined suggestions shown in the top bar (OS dictionary + local kana candidates). */
    val allSuggestions: List<String>
        get() = if (localCandidates.isEmpty()) suggestions else (suggestions + localCandidates).distinct()

    /** Suggestions (or recent emojis, or the show-password toggle) on the left of the top row. */
    val leftTopCount: Int get() = when {
        this.field.password && !this.field.visiblePassword -> 1
        activeLayout == KeyboardLayout.EMOJI -> recentEmojis.size
        offerShowOffensive -> 1
        else -> allSuggestions.size
    }

    /**
     * Items in the row above the keys that gamepad focus reaches: the suggestions (or
     * show-password). The close button is touch only; the gamepad closes with B.
     */
    val topCount: Int get() = leftTopCount

    fun start(field: Field, text: String, grid: Grid, initialLayout: KeyboardLayout = KeyboardLayout.ENGLISH, cursor: Int = text.length) {
        this.field = field
        this.grid = grid
        this.text = text
        this.cursor = cursor.coerceIn(0, text.length)
        activeLayout = initialLayout
        engine = engineFor(initialLayout)
        composing = ""
        localCandidates = emptyList()
        layer = Layer.LETTERS
        shift = Shift.OFF
        showPassword = field.visiblePassword
        accents = null
        layoutPickerIndex = null
        emojiZone = EmojiZone.GRID
        emojiCategory = 0
        emojiRow = 0
        emojiCol = 0
        emojiAction = 0
        clearFlashes()
        if (topFocus >= 0) topFocus = -1
        focusCol = focusCol.coerceAtMost(grid.cols - 1)
        if (!enabled(grid.at(focusRow, focusCol))) { focusRow = 1; focusCol = 0 }
        autoShift()
    }

    /** The app's field changed on its own (inline): take its text and cursor, without telling [sink]. */
    fun sync(text: String, cursor: Int) {
        engine?.reset()
        composing = ""
        localCandidates = emptyList()
        this.text = text
        this.cursor = cursor.coerceIn(0, text.length)
        accents = null
        if (shift == Shift.ONCE) shift = Shift.OFF
        autoShift()
    }

    /** The narrow grid's OK key types a new line in a multi-line field, like a phone's Return key. */
    val okIsReturn: Boolean get() = grid.narrow && this.field.multiLine

    // ---- What keys type and whether they work -------------------------------------------------

    fun charOf(key: Key): Char =
        Grid.char(activeLayout, layer, field.email, shift != Shift.OFF && layer != Layer.SYMBOLS, key.row, key.col)

    fun enabled(key: Key): Boolean = when (key.fn) {
        Fn.RETURN -> field.multiLine
        Fn.SHIFT -> layer != Layer.SYMBOLS && Languages.of(activeLayout).supportsShift
        else -> true
    }

    // ---- Editing --------------------------------------------------------------------------------

    private fun engineFor(layout: KeyboardLayout): ComposingEngine? = when (layout) {
        KeyboardLayout.KOREAN -> HangulEngine()
        KeyboardLayout.JAPANESE -> JapaneseEngine()
        KeyboardLayout.CHINESE -> PinyinEngine()
        else -> null
    }

    private fun syncEngine() {
        val e = engine
        val comp = e?.composing.orEmpty()
        composing = comp
        localCandidates = e?.localCandidates.orEmpty()
        sink.composed(comp)
    }

    fun commitComposing() {
        val e = engine ?: return
        val committed = e.commit()
        composing = ""
        localCandidates = emptyList()
        if (committed.isNotEmpty()) {
            text = text.substring(0, cursor) + committed + text.substring(cursor)
            cursor += committed.length
            sink.inserted(committed)
        } else {
            sink.composed("")
        }
    }

    fun typeChar(ch: Char) {
        val e = engine
        if (e != null && layer == Layer.LETTERS) {
            val committed = e.input(ch, shifted = shift != Shift.OFF)
            if (committed.isNotEmpty()) {
                text = text.substring(0, cursor) + committed + text.substring(cursor)
                cursor += committed.length
                sink.inserted(committed)
            }
            syncEngine()
            if (shift == Shift.ONCE) shift = Shift.OFF
            autoShift()
        } else {
            commitComposing()
            insert(ch.toString())
        }
    }

    fun insert(s: String) {
        if (composing.isNotEmpty()) commitComposing()
        text = text.substring(0, cursor) + s + text.substring(cursor)
        cursor += s.length
        sink.inserted(s)
        if (shift == Shift.ONCE) shift = Shift.OFF
        autoShift()
    }

    fun backspace() {
        if (engine?.backspace() == true) {
            syncEngine()
            return
        }
        if (cursor == 0) return
        val start = prevGrapheme(text, cursor)
        val n = cursor - start
        text = text.removeRange(start, cursor)
        cursor = start
        sink.deleted(n)
        autoShift()
    }

    fun moveCursor(delta: Int) {
        if (delta == 0) return
        if (composing.isNotEmpty()) commitComposing()
        var to = cursor
        if (delta < 0) repeat(-delta) { to = prevGrapheme(text, to) }
        else repeat(delta) { to = nextGrapheme(text, to) }
        placeCursor(to)
    }

    private fun prevGrapheme(s: String, index: Int): Int {
        if (index <= 0) return 0
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        val prev = it.preceding(index.coerceAtMost(s.length))
        return if (prev == BreakIterator.DONE) 0 else prev
    }

    private fun nextGrapheme(s: String, index: Int): Int {
        if (index >= s.length) return s.length
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        val next = it.following(index.coerceAtLeast(0))
        return if (next == BreakIterator.DONE) s.length else next
    }

    fun placeCursor(to: Int) {
        if (composing.isNotEmpty()) commitComposing()
        val c = to.coerceIn(0, text.length)
        if (c == cursor) return
        val delta = text.codePointCount(minOf(c, cursor), maxOf(c, cursor)).let { if (c < cursor) -it else it }
        cursor = c
        sink.moved(c, delta)
    }

    /** The word being typed: from the last non-letter before the cursor up to the cursor. */
    fun currentWord(): String {
        var i = cursor
        while (i > 0 && isWordChar(text[i - 1])) i--
        return text.substring(i, cursor)
    }

    /** Letters, apostrophes, and the marks that join letters (Devanagari vowel signs, Arabic vowels). */
    private fun isWordChar(c: Char): Boolean = c.isLetter() || c == '\'' || Character.getType(c).toByte() in MARKS

    fun pickSuggestion(word: String) {
        val noSpace = activeLayout == KeyboardLayout.JAPANESE || activeLayout == KeyboardLayout.CHINESE
        if (composing.isNotEmpty()) {
            engine?.reset()
            composing = ""
            localCandidates = emptyList()
            sink.composed("")
            insert(if (noSpace) word else "$word ")
        } else {
            // Delete the typed word by chars: one grapheme can span several of them.
            val n = currentWord().length
            if (n > 0) {
                text = text.removeRange(cursor - n, cursor)
                cursor -= n
                sink.deleted(n)
            }
            insert(if (noSpace) word else "$word ")
        }
        topFocus = -1
    }

    // ---- Layers and shift ----------------------------------------------------------------------

    fun toggleLayer(target: Layer) {
        commitComposing()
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
        if (!Languages.of(activeLayout).autoCaps || shift == Shift.LOCK || field.capsMode == 0) return
        shift = if (TextUtils.getCapsMode(text, cursor, field.capsMode) != 0) Shift.ONCE else Shift.OFF
    }

    // ---- Accents ----------------------------------------------------------------------------------

    fun openAccents(key: Key): Boolean {
        if (key.fn != Fn.CHAR) return false
        val base = charOf(key)
        val chars = Grid.variants(activeLayout, base)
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
                focusRow = if (dRow > 0) 0 else grid.rows - 1
                if (!enabled(grid.at(focusRow, focusCol))) move(dRow, 0)
            }
            return
        }
        var r = focusRow
        var c = focusCol
        repeat(grid.rows + grid.cols) {
            val k = grid.at(r, c)
            if (dCol != 0) c = (if (dCol > 0) k.col + k.w else k.col - 1).mod(grid.cols)
            if (dRow != 0) {
                r = if (dRow > 0) k.row + k.h else k.row - 1
                if (r !in 0 until grid.rows) {
                    if (topCount > 0) {
                        focusCol = c
                        topFocus = 0
                        return
                    }
                    r = r.mod(grid.rows)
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

    // ---- Layouts & Emoji navigation -------------------------------------------------------------

    fun openLayoutPicker(layouts: List<KeyboardLayout>) {
        if (layouts.size <= 1) return
        accents = null
        layoutPickerIndex = layouts.indexOf(activeLayout).coerceAtLeast(0)
    }

    fun moveLayoutPicker(delta: Int, count: Int) {
        val idx = layoutPickerIndex ?: return
        if (count <= 0) return
        layoutPickerIndex = (idx + delta).mod(count)
    }

    fun closeLayoutPicker() {
        layoutPickerIndex = null
    }

    fun switchLayout(layout: KeyboardLayout) {
        commitComposing()
        accents = null
        layoutPickerIndex = null
        topFocus = -1
        if (activeLayout == layout) return
        activeLayout = layout
        layer = Layer.LETTERS
        shift = Shift.OFF
        engine = engineFor(layout)
        syncEngine()
        if (layout == KeyboardLayout.EMOJI) {
            emojiZone = EmojiZone.GRID
        } else {
            if (!enabled(grid.at(focusRow, focusCol))) {
                focusRow = 1
                focusCol = 0
            }
            autoShift()
        }
    }

    fun emojiActions(hasGlobe: Boolean): List<Fn> =
        if (hasGlobe) listOf(Fn.BACKSPACE, Fn.SPACE, Fn.GLOBE, Fn.OK)
        else listOf(Fn.BACKSPACE, Fn.SPACE, Fn.OK)

    fun focusedEmoji(): String? {
        if (topFocus >= 0 || emojiZone != EmojiZone.GRID) return null
        return EMOJI_GRID.rows.getOrNull(emojiRow)?.emojis?.getOrNull(emojiCol)
    }

    fun focusedEmojiAction(hasGlobe: Boolean): Fn? {
        if (topFocus >= 0 || emojiZone != EmojiZone.ACTIONS) return null
        return emojiActions(hasGlobe).getOrNull(emojiAction)
    }

    fun jumpEmojiCategory(categoryIndex: Int, enterGrid: Boolean = false) {
        val cat = categoryIndex.coerceIn(0, EMOJI_CATEGORIES.lastIndex)
        emojiCategory = cat
        emojiRow = EMOJI_GRID.firstRowOf(cat)
        emojiCol = 0
        emojiScrollTargetCategory = cat
        emojiScrollVersion++
        if (enterGrid) {
            topFocus = -1
            emojiZone = EmojiZone.GRID
        }
    }

    fun moveEmoji(dRow: Int, dCol: Int, hasGlobe: Boolean) {
        val actions = emojiActions(hasGlobe)
        if (topFocus >= 0) {
            if (dCol != 0) topFocus = (topFocus + dCol).mod(topCount)
            else if (dRow != 0) {
                topFocus = -1
                if (emojiZone == EmojiZone.ACTIONS) emojiAction = if (dRow > 0) 0 else actions.lastIndex
            }
            return
        }
        when (emojiZone) {
            EmojiZone.SIDEBAR -> {
                if (dRow != 0) {
                    val next = emojiCategory + dRow
                    if (next < 0) {
                        if (topCount > 0) topFocus = 0
                    } else if (next <= EMOJI_CATEGORIES.lastIndex) {
                        jumpEmojiCategory(next, enterGrid = false)
                    }
                } else if (dCol > 0) {
                    emojiRow = EMOJI_GRID.firstRowOf(emojiCategory)
                    emojiCol = 0
                    emojiZone = EmojiZone.GRID
                }
            }
            EmojiZone.GRID -> {
                if (dCol < 0) {
                    if (emojiCol > 0) {
                        emojiCol--
                    } else {
                        emojiCategory = EMOJI_GRID.rows[emojiRow].categoryIndex
                        emojiZone = EmojiZone.SIDEBAR
                    }
                } else if (dCol > 0) {
                    val rowLen = EMOJI_GRID.rows[emojiRow].emojis.size
                    if (emojiCol + 1 < rowLen) {
                        emojiCol++
                    } else {
                        emojiAction = emojiAction.coerceIn(0, actions.lastIndex)
                        emojiZone = EmojiZone.ACTIONS
                    }
                } else if (dRow != 0) {
                    val next = emojiRow + dRow
                    if (next < 0) {
                        if (topCount > 0) topFocus = 0
                    } else if (next <= EMOJI_GRID.rows.lastIndex) {
                        emojiRow = next
                        emojiCol = emojiCol.coerceAtMost(EMOJI_GRID.rows[emojiRow].emojis.lastIndex)
                        emojiCategory = EMOJI_GRID.rows[emojiRow].categoryIndex
                    }
                }
            }
            EmojiZone.ACTIONS -> {
                if (dCol < 0) {
                    emojiZone = EmojiZone.GRID
                } else if (dRow != 0) {
                    val next = emojiAction + dRow
                    if (next < 0) {
                        if (topCount > 0) topFocus = 0
                    } else if (next <= actions.lastIndex) {
                        emojiAction = next
                    }
                }
            }
        }
    }

    private companion object {
        val MARKS = setOf(Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK)
    }
}

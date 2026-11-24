package dev.ryly.deck.keyboard

// The key grid: an ortholinear grid of cells. Character keys fill the left 11 columns of the
// top 4 rows; the rest are function keys, some spanning several cells. The bottom row's Symbols,
// Accents, Globe (when more than one layout is enabled) and cursor keys are optional; Space
// takes the room they leave.
//
// Wide (13 x 5):
//   1 2 3 4 5 6 7 8 9 0 -  | ⌫  ⌫ |
//   q w e r t y u i o p /  | ↵  ↵ |
//   a s d f g h j k l : '  | ↵  ↵ |
//   z x c v b n m , . ? !  | OK OK |
//   ⇧ ⇧ #+ àá 🌐 [ space ] ◀ ▶ | OK OK |
//
// Narrow (11 x 5), for a screen held upright: the bottom row is laid out like a phone keyboard,
// and Return and OK share one key (Return in a multi-line field, the field's action otherwise).
//   1 2 3 4 5 6 7 8 9 0 -
//   q w e r t y u i o p /
//   a s d f g h j k l : '
//   z x c v b n m , . ? !
//   ⇧ #+ àá 🌐 ◀ [space] ▶ ⌫ OK OK

enum class Layer { LETTERS, SYMBOLS, ACCENTS }

enum class Shift { OFF, ONCE, LOCK }

enum class Fn { CHAR, BACKSPACE, RETURN, OK, SHIFT, SYMBOLS, ACCENTS, GLOBE, LEFT, RIGHT, SPACE }

data class Key(val fn: Fn, val row: Int, val col: Int, val w: Int = 1, val h: Int = 1) {
    fun contains(r: Int, c: Int) = r in row until row + h && c in col until col + w
}

/** The keys, with the optional bottom-row keys that are turned on. [narrow] is the upright layout. */
class Grid(
    symbols: Boolean = true,
    accents: Boolean = false,
    arrows: Boolean = true,
    globe: Boolean = false,
    val narrow: Boolean = false,
) {
    val rows = ROWS
    val cols = if (narrow) CHAR_COLS else COLS

    val keys: List<Key> = buildList {
        for (r in 0 until CHAR_ROWS) for (c in 0 until CHAR_COLS) add(Key(Fn.CHAR, r, c))
        if (narrow) {
            // Drop the cursor keys when Space would get too small for them.
            val fixed = 1 + listOf(symbols, accents, globe).count { it } + 1 + 2
            val withArrows = arrows && cols - fixed - 2 >= MIN_SPACE
            var col = 0
            add(Key(Fn.SHIFT, 4, col++))
            if (symbols) add(Key(Fn.SYMBOLS, 4, col++))
            if (accents) add(Key(Fn.ACCENTS, 4, col++))
            if (globe) add(Key(Fn.GLOBE, 4, col++))
            if (withArrows) add(Key(Fn.LEFT, 4, col++))
            val spaceEnd = cols - 3 - if (withArrows) 1 else 0
            add(Key(Fn.SPACE, 4, col, w = spaceEnd - col))
            col = spaceEnd
            if (withArrows) add(Key(Fn.RIGHT, 4, col++))
            add(Key(Fn.BACKSPACE, 4, col++))
            add(Key(Fn.OK, 4, col, w = 2))
        } else {
            add(Key(Fn.BACKSPACE, 0, 11, w = 2))
            add(Key(Fn.RETURN, 1, 11, w = 2, h = 2))
            add(Key(Fn.OK, 3, 11, w = 2, h = 2))
            add(Key(Fn.SHIFT, 4, 0, w = 2))
            // The layer keys and Globe sit right of Shift, the cursor keys at the right; Space fills between.
            var col = 2
            if (symbols) add(Key(Fn.SYMBOLS, 4, col++))
            if (accents) add(Key(Fn.ACCENTS, 4, col++))
            if (globe) add(Key(Fn.GLOBE, 4, col++))
            val spaceEnd = if (arrows) CHAR_COLS - 2 else CHAR_COLS
            add(Key(Fn.SPACE, 4, col, w = spaceEnd - col))
            if (arrows) { add(Key(Fn.LEFT, 4, spaceEnd)); add(Key(Fn.RIGHT, 4, spaceEnd + 1)) }
        }
    }

    private val cells: Array<Array<Key>> = Array(rows) { r -> Array(cols) { c -> keys.first { it.contains(r, c) } } }

    fun at(r: Int, c: Int): Key = cells[r][c.coerceIn(0, cols - 1)]

    fun key(fn: Fn): Key? = keys.firstOrNull { it.fn == fn }

    companion object {
        const val ROWS = 5
        const val COLS = 13
        const val CHAR_COLS = 11
        const val CHAR_ROWS = 4
        /** The narrowest Space in the narrow layout, in cells. */
        private const val MIN_SPACE = 3

        fun of(s: KbSettings, narrow: Boolean = false) = Grid(s.showSymbols, s.showAccents, s.showArrows, globe = s.layouts.size > 1, narrow = narrow)

        internal val SYMBOLS = listOf("1234567890-", "!@#$%^&*()_", "~`=+[]{}\\|;", "<>\"',.?/:€£")
        internal val ACCENTS = listOf("àáâäãåāæçćč", "èéêëēėęìíîï", "òóôöõøōœùúû", "üūñńßśšýÿžź")

        /** The character a key types for [layout], taking [layer], [email], and [shifted] into account. */
        fun char(layout: KeyboardLayout, layer: Layer, email: Boolean, shifted: Boolean, r: Int, c: Int): Char =
            Languages.of(layout).charAt(layer, email, shifted, r, c)

        /** What holding A (or a long press) on [c] offers in [layout], or empty. */
        fun variants(layout: KeyboardLayout, c: Char): List<Char> =
            Languages.of(layout).variantsFor(c)

        internal fun defaultVariants(lower: Char): List<Char> = VARIANTS[lower].orEmpty()

        private val VARIANTS: Map<Char, List<Char>> = mapOf(
            'a' to "àáâäãåāæ", 'c' to "çćč", 'e' to "èéêëēėę", 'i' to "ìíîïī", 'l' to "ł",
            'n' to "ñń", 'o' to "òóôöõøōœ", 's' to "ßśš", 'u' to "ùúûüū", 'y' to "ýÿ", 'z' to "žźż",
            '-' to "–—", '?' to "¿", '!' to "¡", '.' to "…", '\'' to "‘’\"“”", '/' to "\\",
            '$' to "€£¥¢", '0' to "°",
        ).mapValues { (_, v) -> v.toList() }
    }
}

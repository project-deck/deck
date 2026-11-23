package dev.ryly.deck.keyboard

// The key grid: an ortholinear 13 x 5 grid of cells. Character keys fill the left 11 columns
// of the top 4 rows; the rest are function keys, some spanning several cells. The bottom row's
// Symbols, Accents, Globe (when more than one layout is enabled) and cursor keys are optional;
// Space takes the room they leave.
//
//   1 2 3 4 5 6 7 8 9 0 -  | ⌫  ⌫ |
//   q w e r t y u i o p /  | ↵  ↵ |
//   a s d f g h j k l : '  | ↵  ↵ |
//   z x c v b n m , . ? !  | OK OK |
//   ⇧ ⇧ #+ àá 🌐 [ space ] ◀ ▶ | OK OK |

enum class Layer { LETTERS, SYMBOLS, ACCENTS }

enum class Shift { OFF, ONCE, LOCK }

enum class Fn { CHAR, BACKSPACE, RETURN, OK, SHIFT, SYMBOLS, ACCENTS, GLOBE, LEFT, RIGHT, SPACE }

data class Key(val fn: Fn, val row: Int, val col: Int, val w: Int = 1, val h: Int = 1) {
    fun contains(r: Int, c: Int) = r in row until row + h && c in col until col + w
}

/** The keys, with the optional bottom-row keys that are turned on. */
class Grid(symbols: Boolean = true, accents: Boolean = false, arrows: Boolean = true, globe: Boolean = false) {
    val keys: List<Key> = buildList {
        for (r in 0 until CHAR_ROWS) for (c in 0 until CHAR_COLS) add(Key(Fn.CHAR, r, c))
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

    private val cells: Array<Array<Key>> = Array(ROWS) { r -> Array(COLS) { c -> keys.first { it.contains(r, c) } } }

    fun at(r: Int, c: Int): Key = cells[r][c]

    fun key(fn: Fn): Key? = keys.firstOrNull { it.fn == fn }

    companion object {
        const val ROWS = 5
        const val COLS = 13
        const val CHAR_COLS = 11
        const val CHAR_ROWS = 4

        fun of(s: KbSettings) = Grid(s.showSymbols, s.showAccents, s.showArrows, globe = s.layouts.size > 1)

        private val LETTERS = listOf("1234567890-", "qwertyuiop/", "asdfghjkl:'", "zxcvbnm,.?!")
        private val EMAIL = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!")
        private val SYMBOLS = listOf("1234567890-", "!@#$%^&*()_", "~`=+[]{}\\|;", "<>\"',.?/:€£")
        private val ACCENTS = listOf("àáâäãåāæçćč", "èéêëēėęìíîï", "òóôöõøōœùúû", "üūñńßśšýÿžź")

        /** The character a key types, before shift. */
        fun char(layer: Layer, email: Boolean, r: Int, c: Int): Char = when (layer) {
            Layer.LETTERS -> if (email) EMAIL[r][c] else LETTERS[r][c]
            Layer.SYMBOLS -> SYMBOLS[r][c]
            Layer.ACCENTS -> ACCENTS[r][c]
        }

        /** What holding A (or a long press) on [c] offers, or empty. */
        fun variants(c: Char): List<Char> {
            val lower = c.lowercaseChar()
            val list = VARIANTS[lower] ?: return emptyList()
            return if (c.isUpperCase()) list.map { it.uppercaseChar() } else list
        }

        private val VARIANTS: Map<Char, List<Char>> = mapOf(
            'a' to "àáâäãåāæ", 'c' to "çćč", 'e' to "èéêëēėę", 'i' to "ìíîïī", 'l' to "ł",
            'n' to "ñń", 'o' to "òóôöõøōœ", 's' to "ßśš", 'u' to "ùúûüū", 'y' to "ýÿ", 'z' to "žźż",
            '-' to "–—", '?' to "¿", '!' to "¡", '.' to "…", '\'' to "‘’\"“”", '/' to "\\",
            '$' to "€£¥¢", '0' to "°",
        ).mapValues { (_, v) -> v.toList() }
    }
}

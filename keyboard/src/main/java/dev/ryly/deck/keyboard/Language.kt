package dev.ryly.deck.keyboard

/**
 * Character layout and typing rules for one text-based [KeyboardLayout].
 * Every language maps onto the same 11 x 4 character area of the ortholinear grid.
 */
data class LanguageSpec(
    val layout: KeyboardLayout,
    /** 4 rows of 11 characters in default (unshifted) letters layer. */
    val rows: List<String>,
    /** Optional 4 rows of 11 characters when shifted (e.g. Korean double consonants/vowels). */
    val shiftedRows: List<String>? = null,
    /** Optional 4 rows of 11 characters for email fields. */
    val emailRows: List<String>? = null,
    /** Whether auto-capitalization from EditorInfo applies. */
    val autoCaps: Boolean = true,
    /** Whether the Shift key is enabled on the letters layer. */
    val supportsShift: Boolean = true,
    /** Language-specific accent/variant overrides for long-press / hold-A. */
    val variants: Map<Char, List<Char>> = emptyMap(),
) {
    fun charAt(layer: Layer, email: Boolean, shifted: Boolean, r: Int, c: Int): Char = when (layer) {
        Layer.SYMBOLS -> Grid.SYMBOLS[r][c]
        Layer.ACCENTS -> Grid.ACCENTS[r][c].let { if (shifted) it.uppercaseChar() else it }
        Layer.LETTERS -> {
            if (shifted && shiftedRows != null) {
                shiftedRows[r][c]
            } else {
                val base = if (email && emailRows != null) emailRows[r][c] else rows[r][c]
                if (shifted && supportsShift) base.uppercaseChar() else base
            }
        }
    }

    fun variantsFor(c: Char): List<Char> {
        val lower = c.lowercaseChar()
        val list = variants[lower] ?: Grid.defaultVariants(lower)
        if (list.isEmpty()) return emptyList()
        return if (c.isUpperCase()) list.map { it.uppercaseChar() } else list
    }
}

object Languages {
    private val ENGLISH = LanguageSpec(
        layout = KeyboardLayout.ENGLISH,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl:'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
    )

    private val SPANISH = LanguageSpec(
        layout = KeyboardLayout.SPANISH,
        rows = listOf("1234567890-", "qwertyuiop¿", "asdfghjklñ'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'a' to "áàäâãåāæ".toList(),
            'e' to "éèëêēėę".toList(),
            'i' to "íìïîī".toList(),
            'o' to "óòöôõøōœ".toList(),
            'u' to "úüùûū".toList(),
            'n' to "ñń".toList(),
            '!' to "¡".toList(),
            '?' to "¿".toList(),
        ),
    )

    private val FRENCH = LanguageSpec(
        layout = KeyboardLayout.FRENCH,
        rows = listOf("1234567890-", "azertyuiopé", "qsdfghjklmè", "wxcvbn',.?ç"),
        emailRows = listOf("1234567890-", "azertyuiop/", "qsdfghjklm@", "wxcvbn,._-!"),
        variants = mapOf(
            'a' to "àâæäáãåā".toList(),
            'e' to "éèêëēėę".toList(),
            'i' to "îïíìī".toList(),
            'o' to "ôœöóòõø".toList(),
            'u' to "ùûüúū".toList(),
            'c' to "çćč".toList(),
            '?' to "!¿".toList(),
        ),
    )

    private val GERMAN = LanguageSpec(
        layout = KeyboardLayout.GERMAN,
        rows = listOf("1234567890ß", "qwertzuiopü", "asdfghjklöä", "yxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertzuiop/", "asdfghjkl@'", "yxcvbnm,._!"),
        variants = mapOf(
            'a' to "äàáâãåāæ".toList(),
            'o' to "öòóôõøōœ".toList(),
            'u' to "üùúûū".toList(),
            's' to "ßśš".toList(),
        ),
    )

    private val PORTUGUESE = LanguageSpec(
        layout = KeyboardLayout.PORTUGUESE,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjklç'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'a' to "ãáàâäåāæ".toList(),
            'e' to "éêèëēėę".toList(),
            'i' to "íìîïī".toList(),
            'o' to "õóôòöøōœ".toList(),
            'u' to "úüùûū".toList(),
            'c' to "çćč".toList(),
        ),
    )

    private val ITALIAN = LanguageSpec(
        layout = KeyboardLayout.ITALIAN,
        rows = listOf("1234567890-", "qwertyuiopè", "asdfghjklà'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'a' to "àáâäãåāæ".toList(),
            'e' to "èéêëēėę".toList(),
            'i' to "ìíîïī".toList(),
            'o' to "òóôöõøōœ".toList(),
            'u' to "ùúûüū".toList(),
        ),
    )

    private val POLISH = LanguageSpec(
        layout = KeyboardLayout.POLISH,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl:'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'a' to "ąàáâä".toList(),
            'c' to "ćçč".toList(),
            'e' to "ęèéêë".toList(),
            'l' to "ł".toList(),
            'n' to "ńñ".toList(),
            'o' to "óòôö".toList(),
            's' to "śßš".toList(),
            'z' to "żźž".toList(),
        ),
    )

    private val TURKISH = LanguageSpec(
        layout = KeyboardLayout.TURKISH,
        rows = listOf("1234567890-", "qwertyuıopğ", "asdfghjkliş", "zxcvbnmöçü."),
        shiftedRows = listOf("1234567890-", "QWERTYUIOPĞ", "ASDFGHJKLİŞ", "ZXCVBNMÖÇÜ,"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'i' to "ıîïíì".toList(),
            'u' to "üûùú".toList(),
            'o' to "öôòó".toList(),
            'c' to "ç".toList(),
            's' to "ş".toList(),
            'g' to "ğ".toList(),
            '.' to ",?!…".toList(),
        ),
    )

    private val VIETNAMESE = LanguageSpec(
        layout = KeyboardLayout.VIETNAMESE,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjklđ'", "zxcvbnm,.?!"),
        emailRows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl@'", "zxcvbnm,._!"),
        variants = mapOf(
            'a' to "ăâáàảãạ".toList(),
            'e' to "êéèẻẽẹ".toList(),
            'i' to "íìỉĩị".toList(),
            'o' to "ôơóòỏõọ".toList(),
            'u' to "ưúùủũụ".toList(),
            'y' to "ýỳỷỹỵ".toList(),
            'd' to "đ".toList(),
        ),
    )

    /** Standard Russian Cyrillic (ЙЦУКЕН) mapped onto the 11 x 4 grid. */
    private val RUSSIAN = LanguageSpec(
        layout = KeyboardLayout.RUSSIAN,
        rows = listOf("1234567890-", "йцукенгшщзх", "фывапролджэ", "ячсмитьбю.,"),
        variants = mapOf(
            'е' to "ё".toList(),
            'ь' to "ъ".toList(),
            '.' to "?!…".toList(),
        ),
    )

    /** Standard Ukrainian Cyrillic (ЙЦУКЕН) mapped onto the 11 x 4 grid. */
    private val UKRAINIAN = LanguageSpec(
        layout = KeyboardLayout.UKRAINIAN,
        rows = listOf("1234567890-", "йцукенгшщзх", "фівапролджє", "ячсмитьбюї."),
        variants = mapOf(
            'г' to "ґ".toList(),
            'и' to "ії".toList(),
            'ь' to "'".toList(),
            '.' to ",?!…".toList(),
        ),
    )

    /** Standard Arabic layout mapped onto the 11 x 4 grid. */
    private val ARABIC = LanguageSpec(
        layout = KeyboardLayout.ARABIC,
        rows = listOf("1234567890-", "ضصثقفغعهخحج", "شسيبلاتنمكط", "ذظزوةىرؤئد،"),
        autoCaps = false,
        supportsShift = false,
        variants = mapOf(
            'ا' to "أإآٱ".toList(),
            'ي' to "ئى".toList(),
            'و' to "ؤ".toList(),
            'ه' to "ة".toList(),
            '،' to ".؟!؛".toList(),
        ),
    )

    /** Standard Hindi InScript Devanagari mapped onto the 11 x 4 grid. */
    private val HINDI = LanguageSpec(
        layout = KeyboardLayout.HINDI,
        rows = listOf("1234567890-", "ौैाीूबहगदजड", "ोे्िुपरकतचट", "ंमनवलसय,.?।"),
        shiftedRows = listOf("1234567890-", "औऐआईऊभङघधझढ", "ओएअइउफऱखथछठ", "ँणळशषञःऋ,.!"),
        autoCaps = false,
        supportsShift = true,
    )

    /** Standard Korean 2-beolsik (두벌식) mapped onto the 11 x 4 grid. */
    private val KOREAN = LanguageSpec(
        layout = KeyboardLayout.KOREAN,
        rows = listOf("1234567890-", "ㅂㅈㄷㄱㅅㅛㅕㅑㅐㅔ/", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ:'", "ㅋㅌㅊㅍㅠㅜㅡ,.?!"),
        shiftedRows = listOf("1234567890-", "ㅃㅉㄸㄲㅆㅛㅕㅑㅒㅖ/", "ㅁㄴㅇㄹㅎㅗㅓㅏㅣ:'", "ㅋㅌㅊㅍㅠㅜㅡ,.?!"),
        autoCaps = false,
        supportsShift = true,
    )

    /** Japanese Romaji input on QWERTY; Shift enters Katakana mode. */
    private val JAPANESE = LanguageSpec(
        layout = KeyboardLayout.JAPANESE,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl:'", "zxcvbnm,.?!"),
        autoCaps = false,
        supportsShift = true,
    )

    /** Simplified Chinese Pinyin input on QWERTY. */
    private val CHINESE = LanguageSpec(
        layout = KeyboardLayout.CHINESE,
        rows = listOf("1234567890-", "qwertyuiop/", "asdfghjkl:'", "zxcvbnm,.?!"),
        autoCaps = false,
        supportsShift = false,
    )

    private val ALL: Map<KeyboardLayout, LanguageSpec> = mapOf(
        KeyboardLayout.ENGLISH to ENGLISH,
        KeyboardLayout.SPANISH to SPANISH,
        KeyboardLayout.FRENCH to FRENCH,
        KeyboardLayout.GERMAN to GERMAN,
        KeyboardLayout.PORTUGUESE to PORTUGUESE,
        KeyboardLayout.ITALIAN to ITALIAN,
        KeyboardLayout.POLISH to POLISH,
        KeyboardLayout.TURKISH to TURKISH,
        KeyboardLayout.VIETNAMESE to VIETNAMESE,
        KeyboardLayout.RUSSIAN to RUSSIAN,
        KeyboardLayout.UKRAINIAN to UKRAINIAN,
        KeyboardLayout.ARABIC to ARABIC,
        KeyboardLayout.HINDI to HINDI,
        KeyboardLayout.KOREAN to KOREAN,
        KeyboardLayout.JAPANESE to JAPANESE,
        KeyboardLayout.CHINESE to CHINESE,
    )

    fun of(layout: KeyboardLayout): LanguageSpec = ALL[layout] ?: ENGLISH
}

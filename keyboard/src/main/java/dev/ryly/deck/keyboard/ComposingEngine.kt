package dev.ryly.deck.keyboard

/**
 * Handles language-specific inline text composition (Korean Hangul, Japanese Romaji, Chinese Pinyin).
 * Word/conversion candidates come from the OS dictionary via [Suggest], plus algorithmic
 * Hiragana/Katakana forms for Japanese.
 */
interface ComposingEngine {
    /** Currently composing text shown inline (underlined) at the cursor. */
    val composing: String
    /** Algorithmic inline candidates (e.g. Hiragana / Katakana for Japanese). */
    val localCandidates: List<String> get() = emptyList()

    /** Processes one typed character. Returns any newly committed text. */
    fun input(ch: Char, shifted: Boolean = false): String
    /** Handles Backspace. Returns true if consumed by the composing buffer. */
    fun backspace(): Boolean
    /** Commits and clears the composing buffer. Returns committed text. */
    fun commit(): String
    /** Clears composing state without committing. */
    fun reset()
}

// ---- Korean (2-beolsik Hangul composer) ----------------------------------------------------------

/**
 * Standard Korean 2-beolsik (두벌식) syllable composer.
 * Composes modern Hangul syllables (U+AC00..U+D7A3) algorithmically with compound vowels,
 * compound final consonants, vowel splitting, and step-by-step Backspace decomposition.
 */
class HangulEngine : ComposingEngine {
    private var cho = -1
    private var jung = -1
    private var jong = 0

    override val composing: String
        get() = when {
            cho >= 0 && jung >= 0 -> Char(0xAC00 + (cho * 21 + jung) * 28 + jong).toString()
            cho >= 0 -> CHO[cho].toString()
            jung >= 0 -> JUNG[jung].toString()
            else -> ""
        }

    override fun input(ch: Char, shifted: Boolean): String {
        val cIdx = CHO.indexOf(ch)
        val vIdx = JUNG.indexOf(ch)
        if (cIdx < 0 && vIdx < 0) {
            val prev = commit()
            return prev + ch
        }
        if (cIdx >= 0) {
            return when {
                cho < 0 && jung < 0 -> { cho = cIdx; "" }
                cho >= 0 && jung < 0 -> { val prev = commit(); cho = cIdx; prev }
                cho >= 0 && jung >= 0 && jong == 0 -> {
                    val j = JONG.indexOf(ch)
                    if (j > 0) { jong = j; "" }
                    else { val prev = commit(); cho = cIdx; prev }
                }
                cho >= 0 && jung >= 0 && jong > 0 -> {
                    val combined = COMPOUND_JONG[jong to ch]
                    if (combined != null) { jong = combined; "" }
                    else { val prev = commit(); cho = cIdx; prev }
                }
                else -> { val prev = commit(); cho = cIdx; prev }
            }
        } else {
            return when {
                cho < 0 && jung < 0 -> { jung = vIdx; "" }
                cho >= 0 && jung < 0 -> { jung = vIdx; "" }
                cho >= 0 && jung >= 0 && jong == 0 -> {
                    val combined = COMPOUND_JUNG[jung to vIdx]
                    if (combined != null) { jung = combined; "" }
                    else { val prev = commit(); jung = vIdx; prev }
                }
                cho >= 0 && jung >= 0 && jong > 0 -> {
                    val split = SPLIT_JONG[jong]
                    val nextCho: Int
                    if (split != null) {
                        jong = split.first
                        nextCho = CHO.indexOf(split.second)
                    } else {
                        val moved = JONG[jong]
                        jong = 0
                        nextCho = CHO.indexOf(moved)
                    }
                    val prev = commit()
                    cho = nextCho
                    jung = vIdx
                    prev
                }
                else -> {
                    val combined = COMPOUND_JUNG[jung to vIdx]
                    if (combined != null) { jung = combined; "" }
                    else { val prev = commit(); jung = vIdx; prev }
                }
            }
        }
    }

    override fun backspace(): Boolean {
        if (cho < 0 && jung < 0) return false
        when {
            jong > 0 -> jong = SPLIT_JONG[jong]?.first ?: 0
            jung >= 0 -> jung = SPLIT_JUNG[jung] ?: -1
            cho >= 0 -> cho = -1
        }
        return true
    }

    override fun commit(): String {
        val out = composing
        reset()
        return out
    }

    override fun reset() {
        cho = -1
        jung = -1
        jong = 0
    }

    companion object {
        private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        private const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        private const val JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"

        private val COMPOUND_JUNG = mapOf(
            (8 to 0) to 9, (8 to 1) to 10, (8 to 20) to 11,
            (13 to 4) to 14, (13 to 5) to 15, (13 to 20) to 16,
            (18 to 20) to 19,
        )
        private val SPLIT_JUNG = COMPOUND_JUNG.entries.associate { (k, v) -> v to k.first }

        private val COMPOUND_JONG = mapOf(
            (1 to 'ㅅ') to 3, (4 to 'ㅈ') to 5, (4 to 'ㅎ') to 6,
            (8 to 'ㄱ') to 9, (8 to 'ㅁ') to 10, (8 to 'ㅂ') to 11, (8 to 'ㅅ') to 12,
            (8 to 'ㅌ') to 13, (8 to 'ㅍ') to 14, (8 to 'ㅎ') to 15, (17 to 'ㅅ') to 18,
        )
        private val SPLIT_JONG = COMPOUND_JONG.entries.associate { (k, v) -> v to k }
    }
}

// ---- Japanese (Romaji -> Hiragana / Katakana) ----------------------------------------------------

/**
 * Romaji-to-Kana composer. Shift switches to Katakana; OS spell-checker supplies additional
 * word/Kanji suggestions for the composing kana reading.
 */
class JapaneseEngine : ComposingEngine {
    private val kana = StringBuilder()
    private val romaji = StringBuilder()
    private var katakanaMode = false

    override val composing: String
        get() = kana.toString() + romaji.toString()

    override val localCandidates: List<String>
        get() {
            val base = kana.toString() + if (romaji.toString() == "n") "ん" else ""
            if (base.isEmpty()) return emptyList()
            val hira = toHiragana(base)
            val kata = toKatakana(base)
            return if (katakanaMode) listOf(kata, hira).distinct() else listOf(hira, kata).distinct()
        }

    override fun input(ch: Char, shifted: Boolean): String {
        katakanaMode = shifted
        val lower = ch.lowercaseChar()
        if (lower in 'a'..'z') {
            romaji.append(lower)
            flushRomaji()
            return ""
        }
        val mapped = when (ch) {
            '-' -> "ー"
            ',' -> "、"
            '.' -> "。"
            '?' -> "？"
            '!' -> "！"
            else -> null
        }
        if (mapped != null) {
            if (composing.isNotEmpty() && ch == '-') {
                flushTrailingN()
                // Unfinished romaji stays before the mark, as typed.
                kana.append(romaji)
                romaji.clear()
                kana.append("ー")
                return ""
            }
            return commit() + mapped
        }
        return commit() + ch
    }

    override fun backspace(): Boolean {
        if (romaji.isNotEmpty()) {
            romaji.deleteCharAt(romaji.length - 1)
            return true
        }
        if (kana.isNotEmpty()) {
            kana.deleteCharAt(kana.length - 1)
            return true
        }
        return false
    }

    override fun commit(): String {
        flushTrailingN()
        val out = composing
        reset()
        return out
    }

    override fun reset() {
        kana.clear()
        romaji.clear()
    }

    private fun emitKana(hira: String) {
        kana.append(if (katakanaMode) toKatakana(hira) else hira)
    }

    private fun flushTrailingN() {
        if (romaji.toString() == "n") {
            romaji.clear()
            emitKana("ん")
        }
    }

    private fun flushRomaji() {
        while (romaji.isNotEmpty()) {
            val s = romaji.toString()
            val exact = ROMAJI[s]
            if (exact != null) {
                romaji.clear()
                emitKana(exact)
                return
            }
            if (s.length >= 2 && s[0] == s[1] && s[0] != 'n' && s[0] !in VOWELS) {
                emitKana("っ")
                romaji.deleteCharAt(0)
                continue
            }
            if (s.length >= 2 && s[0] == 'n' && s[1] != 'y' && s[1] != 'n' && s[1] !in VOWELS) {
                emitKana("ん")
                romaji.deleteCharAt(0)
                continue
            }
            if (ROMAJI_PREFIXES.contains(s)) return
            kana.append(s[0])
            romaji.deleteCharAt(0)
        }
    }

    companion object {
        private const val VOWELS = "aeiou"

        private fun toKatakana(s: String): String = buildString(s.length) {
            for (c in s) append(if (c in '\u3041'..'\u3096') (c.code + 0x60).toChar() else c)
        }

        private fun toHiragana(s: String): String = buildString(s.length) {
            for (c in s) append(if (c in '\u30A1'..'\u30F6') (c.code - 0x60).toChar() else c)
        }

        private val ROMAJI: Map<String, String> = mapOf(
            "a" to "あ", "i" to "い", "u" to "う", "e" to "え", "o" to "お",
            "ka" to "か", "ki" to "き", "ku" to "く", "ke" to "け", "ko" to "こ",
            "sa" to "さ", "shi" to "し", "si" to "し", "su" to "す", "se" to "せ", "so" to "そ",
            "ta" to "た", "chi" to "ち", "ti" to "ち", "tsu" to "つ", "tu" to "つ", "te" to "て", "to" to "と",
            "na" to "な", "ni" to "に", "nu" to "ぬ", "ne" to "ね", "no" to "の",
            "ha" to "は", "hi" to "ひ", "fu" to "ふ", "hu" to "ふ", "he" to "へ", "ho" to "ほ",
            "ma" to "ま", "mi" to "み", "mu" to "む", "me" to "め", "mo" to "も",
            "ya" to "や", "yu" to "ゆ", "yo" to "よ",
            "ra" to "ら", "ri" to "り", "ru" to "る", "re" to "れ", "ro" to "ろ",
            "wa" to "わ", "wi" to "ゐ", "we" to "ゑ", "wo" to "を", "nn" to "ん", "xn" to "ん",
            "ga" to "が", "gi" to "ぎ", "gu" to "ぐ", "ge" to "げ", "go" to "ご",
            "za" to "ざ", "ji" to "じ", "zi" to "じ", "zu" to "ず", "ze" to "ぜ", "zo" to "ぞ",
            "da" to "だ", "di" to "ぢ", "du" to "づ", "dzu" to "づ", "de" to "で", "do" to "ど",
            "ba" to "ば", "bi" to "び", "bu" to "ぶ", "be" to "べ", "bo" to "ぼ",
            "pa" to "ぱ", "pi" to "ぴ", "pu" to "ぷ", "pe" to "ぺ", "po" to "ぽ",
            "kya" to "きゃ", "kyu" to "きゅ", "kyo" to "きょ",
            "sha" to "しゃ", "shu" to "しゅ", "sho" to "しょ", "sya" to "しゃ", "syu" to "しゅ", "syo" to "しょ",
            "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ", "tya" to "ちゃ", "tyu" to "ちゅ", "tyo" to "ちょ",
            "nya" to "にゃ", "nyu" to "にゅ", "nyo" to "にょ",
            "hya" to "ひゃ", "hyu" to "ひゅ", "hyo" to "ひょ",
            "mya" to "みゃ", "myu" to "みゅ", "myo" to "みょ",
            "rya" to "りゃ", "ryu" to "りゅ", "ryo" to "りょ",
            "gya" to "ぎゃ", "gyu" to "ぎゅ", "gyo" to "ぎょ",
            "ja" to "じゃ", "ju" to "じゅ", "jo" to "じょ", "jya" to "じゃ", "jyu" to "じゅ", "jyo" to "じょ",
            "zya" to "じゃ", "zyu" to "じゅ", "zyo" to "じょ",
            "bya" to "びゃ", "byu" to "びゅ", "byo" to "びょ",
            "pya" to "ぴゃ", "pyu" to "ぴゅ", "pyo" to "ぴょ",
            "fa" to "ふぁ", "fi" to "ふぃ", "fe" to "ふぇ", "fo" to "ふぉ",
            "va" to "ゔぁ", "vi" to "ゔぃ", "vu" to "ゔ", "ve" to "ゔぇ", "vo" to "ゔぉ",
            "xa" to "ぁ", "xi" to "ぃ", "xu" to "ぅ", "xe" to "ぇ", "xo" to "ぉ",
            "la" to "ぁ", "li" to "ぃ", "lu" to "ぅ", "le" to "ぇ", "lo" to "ぉ",
            "xtu" to "っ", "xtsu" to "っ", "ltu" to "っ", "ltsu" to "っ",
            "xya" to "ゃ", "xyu" to "ゅ", "xyo" to "ょ", "lya" to "ゃ", "lyu" to "ゅ", "lyo" to "ょ",
        )

        private val ROMAJI_PREFIXES: Set<String> = buildSet {
            for (k in ROMAJI.keys) {
                for (len in 1 until k.length) add(k.substring(0, len))
            }
        }
    }
}

// ---- Chinese (Pinyin composing buffer, backed by OS dictionary) ----------------------------------

/**
 * Buffers Pinyin letters and maps full-width Chinese punctuation.
 * Conversion candidates are queried from the OS dictionary via [Suggest].
 */
class PinyinEngine : ComposingEngine {
    private val buffer = StringBuilder()

    override val composing: String
        get() = buffer.toString()

    override fun input(ch: Char, shifted: Boolean): String {
        val lower = ch.lowercaseChar()
        if (lower in 'a'..'z') {
            buffer.append(lower)
            return ""
        }
        val mapped = when (ch) {
            ',' -> "，"
            '.' -> "。"
            '?' -> "？"
            '!' -> "！"
            ':' -> "："
            else -> null
        }
        return commit() + (mapped ?: ch.toString())
    }

    override fun backspace(): Boolean {
        if (buffer.isEmpty()) return false
        buffer.deleteCharAt(buffer.length - 1)
        return true
    }

    override fun commit(): String {
        val out = buffer.toString()
        buffer.clear()
        return out
    }

    override fun reset() {
        buffer.clear()
    }
}

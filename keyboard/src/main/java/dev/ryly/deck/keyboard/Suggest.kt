package dev.ryly.deck.keyboard

import android.content.Context
import android.view.textservice.SentenceSuggestionsInfo
import android.view.textservice.SpellCheckerSession
import android.view.textservice.SuggestionsInfo
import android.view.textservice.TextInfo
import android.view.textservice.TextServicesManager
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Word suggestions for the word being typed. Uses the OS spell checker for the active layout's
 * locale, and fills in English completions from the bundled list (assets/words.txt).
 */
class Suggest(private val context: Context, private val onResult: (List<String>, Boolean) -> Unit) {
    /**
     * The bundled words, most common first, one per line. Kept as one string, which takes a
     * tenth of the memory of a list of words. Loaded on first use, and dropped when memory is low.
     */
    @Volatile private var words: String? = null
    @Volatile private var offensive: Set<String> = emptySet()
    @Volatile private var loading = false
    private var session: SpellCheckerSession? = null
    private var sessionLocale: Locale? = null
    private var seq = 0
    private var pending = ""
    private var pendingLocale: Locale = Locale.US

    /** Loads the bundled words in the background, if they aren't loaded yet. */
    fun prepare() {
        if (words != null || loading) return
        loading = true
        thread(name = "deck-keyboard-words", isDaemon = true) {
            if (offensive.isEmpty()) offensive = runCatching {
                context.assets.open("offensive.txt").bufferedReader().readLines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            }.getOrDefault(emptySet())
            words = runCatching { context.assets.open("words.txt").bufferedReader().readText() }.getOrDefault("")
            loading = false
        }
    }

    /** The keyboard is hidden: close the spell checker session, so its app can stop. */
    fun idle() {
        session?.close()
        session = null
        sessionLocale = null
    }

    /** Memory is low: drop the bundled words until they're needed again. */
    fun dropWords() {
        if (!loading) words = null
    }

    private fun session(locale: Locale): SpellCheckerSession? {
        if (session != null && sessionLocale == locale) return session
        session?.close()
        session = null
        sessionLocale = null
        val tsm = context.getSystemService(TextServicesManager::class.java) ?: return null
        if (!tsm.isSpellCheckerEnabled) return null
        session = runCatching { tsm.newSpellCheckerSession(null, locale, listener, false) }.getOrNull()
        if (session != null) sessionLocale = locale
        return session
    }

    private val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
        override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {}

        override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
            val info = results?.firstOrNull()?.takeIf { it.suggestionsCount > 0 }?.getSuggestionsInfoAt(0)
                ?: return deliver(pending, pendingLocale, emptyList())
            if (info.sequence != seq) return
            deliver(pending, pendingLocale, (0 until info.suggestionsCount).map { info.getSuggestionAt(it) })
        }
    }

    /** Asks for suggestions for [word] in [locale]. Results arrive on the main thread through onResult. */
    fun request(word: String, locale: Locale = Locale.US) {
        prepare()
        pending = word
        pendingLocale = locale
        seq++
        if (word.isEmpty()) return onResult(emptyList(), false)
        val s = session(locale)
        if (s == null) return deliver(word, locale, emptyList())
        s.getSentenceSuggestions(arrayOf(TextInfo(word, 0, word.length, 0, seq)), MAX)
    }

    private fun deliver(word: String, locale: Locale, spelled: List<String>) {
        if (word != pending || locale != pendingLocale) return
        val english = locale.language == Locale.ENGLISH.language
        if (!english) {
            val cleaned = spelled.filter { it.isNotBlank() && it != word }.distinct().take(MAX)
            onResult(cleaned, false)
            return
        }
        val key = word.lowercase()
        val hideOffensive = Store.settings.hideOffensiveWords
        val osSuggestions = spelled
            .filter { !hideOffensive || !isOffensive(it) }
            .map { matchCase(word, it) }
            .distinctBy { it.lowercase() }
            .filter { it.lowercase() != key && it.isNotBlank() }
        val merged = if (osSuggestions.isNotEmpty()) {
            osSuggestions.take(MAX)
        } else {
            completions(key)
                .filter { !hideOffensive || !isOffensive(it) }
                .map { matchCase(word, it) }
                .distinctBy { it.lowercase() }
                .filter { it.lowercase() != key && it.isNotBlank() }
                .take(MAX)
                .toList()
        }
        val offerShowOffensive = hideOffensive && merged.isEmpty() && key in offensive
        onResult(merged, offerShowOffensive)
    }

    /** Bundled words longer than [key] that start with it, most common first. */
    private fun completions(key: String): Sequence<String> = sequence {
        val all = words ?: return@sequence
        var i = 0
        while (i < all.length) {
            val end = all.indexOf('\n', i).let { if (it < 0) all.length else it }
            if (end - i > key.length && all.regionMatches(i, key, 0, key.length, ignoreCase = true)) {
                val w = all.substring(i, end).trim()
                if (w.length > key.length) yield(w)
            }
            i = end + 1
        }
    }

    private fun isOffensive(suggestion: String): Boolean {
        val list = offensive
        if (list.isEmpty()) return false
        val lower = suggestion.lowercase()
        if (lower in list) return true
        return lower.split(' ', '-').any { it in list }
    }

    /** "Hel" suggests "Hello", and "HEL" suggests "HELLO". */
    private fun matchCase(typed: String, word: String): String = when {
        typed.length > 1 && typed.all { !it.isLetter() || it.isUpperCase() } -> word.uppercase()
        typed.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercaseChar() }
        else -> word
    }

    fun close() = idle()

    companion object {
        const val MAX = 5
    }
}

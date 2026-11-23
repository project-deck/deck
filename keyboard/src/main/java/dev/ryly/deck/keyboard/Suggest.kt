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
 * Word suggestions for the word being typed. Uses the system spell checker when there is one,
 * and fills the rest from the bundled list of common English words (assets/words.txt, most
 * common first).
 */
class Suggest(private val context: Context, private val onResult: (List<String>, Boolean) -> Unit) {
    @Volatile private var words: List<String> = emptyList()
    @Volatile private var offensive: Set<String> = emptySet()
    private var session: SpellCheckerSession? = null
    private var seq = 0
    private var pending = ""

    init {
        thread(name = "deck-keyboard-words", isDaemon = true) {
            words = runCatching { context.assets.open("words.txt").bufferedReader().readLines().filter { it.isNotBlank() } }.getOrDefault(emptyList())
            offensive = runCatching {
                context.assets.open("offensive.txt").bufferedReader().readLines().map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
            }.getOrDefault(emptySet())
        }
    }

    private fun session(): SpellCheckerSession? {
        session?.let { return it }
        val tsm = context.getSystemService(TextServicesManager::class.java) ?: return null
        if (!tsm.isSpellCheckerEnabled) return null
        session = runCatching { tsm.newSpellCheckerSession(null, Locale.US, listener, false) }.getOrNull()
        return session
    }

    private val listener = object : SpellCheckerSession.SpellCheckerSessionListener {
        override fun onGetSuggestions(results: Array<out SuggestionsInfo>?) {}

        override fun onGetSentenceSuggestions(results: Array<out SentenceSuggestionsInfo>?) {
            val info = results?.firstOrNull()?.takeIf { it.suggestionsCount > 0 }?.getSuggestionsInfoAt(0)
                ?: return deliver(pending, emptyList(), false)
            if (info.sequence != seq) return
            val typo = info.suggestionsAttributes and SuggestionsInfo.RESULT_ATTR_LOOKS_LIKE_TYPO != 0
            deliver(pending, (0 until info.suggestionsCount).map { info.getSuggestionAt(it) }, typo)
        }
    }

    /** Asks for suggestions for [word]. Results arrive on the main thread through onResult. */
    fun request(word: String) {
        pending = word
        seq++
        if (word.isEmpty()) return onResult(emptyList(), false)
        val s = session()
        if (s == null) return deliver(word, emptyList(), false)
        s.getSentenceSuggestions(arrayOf(TextInfo(word, 0, word.length, 0, seq)), MAX)
    }

    private fun deliver(word: String, spelled: List<String>, typo: Boolean) {
        if (word != pending) return
        val key = word.lowercase()
        val hideOffensive = Store.settings.hideOffensiveWords
        val completions = words.asSequence()
            .filter { it.length > word.length && it.lowercase().startsWith(key) && (!hideOffensive || !isOffensive(it)) }
            .take(MAX)
            .toList()
        val merged = (if (typo) spelled + completions else completions + spelled)
            .filter { !hideOffensive || !isOffensive(it) }
            .map { matchCase(word, it) }
            .distinctBy { it.lowercase() }
            .filter { it.lowercase() != key && it.isNotBlank() }
            .take(MAX)
        val offerShowOffensive = hideOffensive && merged.isEmpty() && key in offensive
        onResult(merged, offerShowOffensive)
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

    fun close() {
        session?.close()
        session = null
    }

    companion object {
        const val MAX = 5
    }
}

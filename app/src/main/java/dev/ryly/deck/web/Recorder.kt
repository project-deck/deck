package dev.ryly.deck.web

import dev.ryly.deck.data.Series

/**
 * Values of meter/progress sources over time, for the Graph style when a source sends no history
 * of its own. Keyed by `Source.stateKey()` so history survives `Display as` switches and works
 * for every item inside [dev.ryly.deck.data.Visual.Meters]. Kept in memory while Deck runs.
 */
class Recorder {
    private val series = mutableMapOf<String, Series>()

    /** Notes [v]'s numeric value for [sourceKey], attaching recorded history when [wantGraph] is true. */
    fun record(sourceKey: String, v: ViewState, wantGraph: Boolean): ViewState {
        val value = v.value ?: return v
        val now = System.currentTimeMillis()
        var s = (series[sourceKey] ?: Series()).plus(now, value.toFloat(), since = now - KEEP_MS)
        if (s.size > MAX_SAMPLES) s = Series(s.t.takeLast(MAX_SAMPLES), s.v.takeLast(MAX_SAMPLES))
        series[sourceKey] = s
        if (v.history != null || !wantGraph) return v
        return v.copy(history = List(s.size) { listOf(s.t[it].toDouble(), s.v[it].toDouble()) })
    }

    fun historyOf(sourceKey: String): Series? = series[sourceKey]

    fun retain(keys: Set<String>) {
        series.keys.retainAll(keys)
    }

    private companion object {
        const val KEEP_MS = 24 * 3_600_000L
        const val MAX_SAMPLES = 500
    }
}

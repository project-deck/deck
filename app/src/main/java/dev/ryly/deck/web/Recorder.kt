package dev.ryly.deck.web

import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Series
import dev.ryly.deck.data.Widget

/**
 * Values of progress widgets over time, for the Graph look when their source sends no history of
 * its own. Kept in memory while Deck runs (not across restarts), for a day at most. Main thread.
 */
class Recorder {
    private val series = mutableMapOf<Long, Series>()

    /** Notes [v]'s value for [w], and returns [v] with the recorded history when [w] is drawn as a graph. */
    fun record(w: Widget, v: ViewState): ViewState {
        if (w.type.kind != Kind.PROGRESS || !w.type.hasGraph) return v
        val value = v.value ?: return v
        val now = System.currentTimeMillis()
        var s = (series[w.id] ?: Series()).plus(now, value.toFloat(), since = now - KEEP_MS)
        if (s.size > MAX_SAMPLES) s = Series(s.t.takeLast(MAX_SAMPLES), s.v.takeLast(MAX_SAMPLES))
        series[w.id] = s
        // Only sent (to the drawing, and to desktops) while it's drawn as a graph.
        if (v.history != null || (w.opt("look") ?: v.look) != "graph") return v
        return v.copy(history = List(s.size) { listOf(s.t[it].toDouble(), s.v[it].toDouble()) })
    }

    fun retain(ids: Set<Long>) {
        series.keys.retainAll(ids)
    }

    private companion object {
        const val KEEP_MS = 24 * 3_600_000L
        const val MAX_SAMPLES = 500
    }
}

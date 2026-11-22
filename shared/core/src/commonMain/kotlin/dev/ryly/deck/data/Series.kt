package dev.ryly.deck.data

import kotlinx.serialization.Serializable

// Values over time, for graphs. Whoever produces a value keeps its history (the desktop for AI
// usage) and sends it with the value, so the deck and the editor draw the same graph.

/** Samples: [t] epoch ms (ascending) and [v] values, same length. */
@Serializable
data class Series(val t: List<Long> = emptyList(), val v: List<Float> = emptyList()) {
    val size get() = minOf(t.size, v.size)
    fun isEmpty() = size == 0

    /**
     * Adds a sample at [time], dropping samples before [since]. A run of equal values keeps only its
     * first and last sample, so a value that rarely changes stays small however often it's read.
     */
    fun plus(time: Long, value: Float, since: Long = Long.MIN_VALUE): Series {
        val ts = ArrayList<Long>(size + 1)
        val vs = ArrayList<Float>(size + 1)
        for (i in 0 until size) if (t[i] >= since && t[i] < time) { ts += t[i]; vs += v[i] }
        val n = ts.size
        if (n >= 2 && vs[n - 1] == value && vs[n - 2] == value) ts[n - 1] = time
        else { ts += time; vs += value }
        return Series(ts, vs)
    }

    fun since(from: Long): Series {
        val i = t.indexOfFirst { it >= from }
        return when (i) {
            0 -> this
            -1 -> Series()
            else -> Series(t.drop(i), v.drop(i))
        }
    }
}

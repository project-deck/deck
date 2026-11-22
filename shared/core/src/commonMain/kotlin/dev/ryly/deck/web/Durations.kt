package dev.ryly.deck.web

// Durations written like the `ms` npm package: "100" (ms), "10s", "2.5 hrs", "60min", "1d", "-1h".

private val DURATION = Regex("""^(-?\d*\.?\d+)\s*([a-zA-Z]*)$""")

private val UNITS: Map<String, Double> = buildMap {
    fun put(ms: Double, vararg names: String) = names.forEach { put(it, ms) }
    put(1.0, "", "ms", "msec", "msecs", "millisecond", "milliseconds")
    put(1000.0, "s", "sec", "secs", "second", "seconds")
    put(60_000.0, "m", "min", "mins", "minute", "minutes")
    put(3_600_000.0, "h", "hr", "hrs", "hour", "hours")
    put(86_400_000.0, "d", "day", "days")
    put(604_800_000.0, "w", "week", "weeks")
    put(31_557_600_000.0, "y", "yr", "yrs", "year", "years")
}

/** Milliseconds, or null if [s] isn't a duration. */
fun parseDuration(s: String?): Long? {
    val m = DURATION.matchEntire(s?.trim() ?: return null) ?: return null
    val n = m.groupValues[1].toDoubleOrNull() ?: return null
    val unit = UNITS[m.groupValues[2].lowercase()] ?: return null
    return (n * unit).toLong()
}

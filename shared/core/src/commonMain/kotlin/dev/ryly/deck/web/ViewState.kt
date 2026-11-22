package dev.ryly.deck.web

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

// What a web widget shows, as sent by its endpoint (docs/widgets.md). One shape for every view:
// each view uses the fields it understands and ignores the rest. Data (value, on, timers) comes
// from the endpoint; looks the user set on the deck (label, icon, color, style) win over it.

@Serializable
data class ViewState(
    /** Glyph name from the deck's icon set ("light_mode", "timer"). */
    val icon: String? = null,
    val label: String? = null,
    /** A role ("primary", "error"…), a color name ("blue") or "#RRGGBB". */
    val color: String? = null,
    /** "bright", "dim" or "flat" (buttons and text). */
    val style: String? = null,
    val value: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    /** Sliders: values snap to this. */
    val step: Double? = null,
    /** Shown after the value ("%", "°"). */
    val unit: String? = null,
    /** Progress: "up", "down", "left" or "right". */
    val fill: String? = null,
    /** Toggles: on or off. */
    val on: Boolean? = null,
    /** False: drawn dimmed and doesn't react. */
    val enabled: Boolean? = null,
    /** Pictures: image URL. */
    val image: String? = null,
    /** Counts down to this time (epoch ms) in the label, ticking on the deck. */
    val until: Long? = null,
    /** Counts up from this time (epoch ms) in the label. */
    val since: Long? = null,
    /** Tap: an action, see [parseAction]. */
    val onPress: JsonElement? = null,
    /** Slider or progress change: an action with {value}. */
    val onValue: JsonElement? = null,
    /** When to fetch again (epoch ms). `refreshIn` is turned into this when the state arrives. */
    val refreshAt: Long? = null,
)

/** Lenient: quoted numbers, unknown keys and odd values don't reject a whole state. */
val WebJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = false
}

/** Timestamps below this are seconds, not milliseconds (it's March 1973 in ms). */
private const val SECONDS_LIMIT = 100_000_000_000L

/** A time field: epoch seconds or ms, or a duration string relative to [now] ([ago] = in the past). */
private fun instant(e: JsonElement?, now: Long, ago: Boolean = false): Long? {
    val p = e as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    if (!p.isString) {
        val n = p.longOrNull ?: p.doubleOrNull?.toLong() ?: return null
        return if (n in 1 until SECONDS_LIMIT) n * 1000 else n
    }
    p.content.trim().toLongOrNull()?.let { return if (it in 1 until SECONDS_LIMIT) it * 1000 else it }
    val d = parseDuration(p.content) ?: return null
    return if (ago) now - d else now + d
}

/**
 * Parses an endpoint's JSON into a [ViewState], resolving relative times against [now]:
 * `until: "10s"`, `since: "5min"` (ago), `refreshIn: "60min"`, and epoch seconds or ms.
 */
fun parseViewState(o: JsonObject, now: Long): ViewState = decodeViewState(normalizeTimes(o, now))

/** A state whose times are already absolute (see [normalizeTimes]). */
fun decodeViewState(o: JsonObject): ViewState =
    runCatching { WebJson.decodeFromJsonElement<ViewState>(o) }.getOrDefault(ViewState())

/**
 * [o] with its relative times made absolute against [now] (epoch ms). Do this when a message
 * arrives, before merging it into earlier ones, so later merges don't shift the times again.
 * A key present with null stays null (a push patch clearing it).
 */
fun normalizeTimes(o: JsonObject, now: Long): JsonObject {
    if (o.keys.none { it in TIME_KEYS }) return o
    return JsonObject(
        o.filterKeys { it !in TIME_KEYS } + buildMap {
            fun time(key: String, v: Long?) { if (v != null) put(key, JsonPrimitive(v)) else if (o[key] is JsonNull) put(key, JsonNull) }
            time("until", instant(o["until"], now))
            time("since", instant(o["since"], now, ago = true))
            val at = instant(o["refreshAt"], now) ?: instant(o["refreshIn"], now)
            if (at != null) put("refreshAt", JsonPrimitive(at))
        },
    )
}

private val TIME_KEYS = setOf("until", "since", "refreshAt", "refreshIn")

/** [patch] over [base]: its keys replace, and a null value removes the key. */
fun mergeJson(base: JsonObject?, patch: JsonObject): JsonObject {
    if (base == null) return JsonObject(patch.filterValues { it !is JsonNull })
    val out = base.toMutableMap()
    for ((k, v) in patch) if (v is JsonNull) out.remove(k) else out[k] = v
    return JsonObject(out)
}

/** Color names an endpoint may use, mapped to the deck's preset seeds (data/Model.kt COLOR_PRESETS). */
val COLOR_NAMES: Map<String, String> = mapOf(
    "red" to "#E53935", "orange" to "#FB8C00", "yellow" to "#FDD835", "lime" to "#7CB342",
    "green" to "#43A047", "teal" to "#00897B", "cyan" to "#00ACC1", "blue" to "#1E88E5",
    "indigo" to "#3949AB", "purple" to "#8E24AA", "pink" to "#D81B60", "brown" to "#6D4C41",
    "grey" to "#78909C", "gray" to "#78909C",
)

private val HEX = Regex("^#[0-9a-fA-F]{6}$")
private val ROLES = setOf("primary", "secondary", "tertiary", "neutral", "white", "error")

/** An endpoint color as a widget color key, or null if it isn't one. */
fun colorKey(c: String?): String? {
    val k = c?.trim()?.lowercase() ?: return null
    return when {
        k in ROLES -> k
        HEX.matches(k) -> k.uppercase()
        else -> COLOR_NAMES[k]
    }
}

/** Numbers as people write them: "90", "2.5", "0.33". */
fun formatNumber(d: Double): String {
    if (d.isNaN() || d.isInfinite()) return ""
    val r = kotlin.math.round(d * 100) / 100
    if (r == kotlin.math.floor(r) && kotlin.math.abs(r) < 1e15) return r.toLong().toString()
    return r.toString()
}

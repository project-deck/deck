package dev.ryly.deck.web

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

// What a data-driven widget shows: as sent by a web widget's endpoint, rendered by a Home Assistant
// template, or built by an integration (AI usage, OBS). One shape for every view: each view uses
// the fields it understands and ignores the rest. Data (value, on, timers) comes from the source;
// looks the user set on the deck (label, icon, color, style, look) win over it.
//
// Anything a built-in widget can show gets a field here, so plugins can show it too.

/** One series in a multi-series progress card (stacked bars or multi-line graph). */
@Serializable
data class ViewSeries(
    val label: String,
    val value: Double,
    val min: Double? = null,
    val max: Double? = null,
    val unit: String? = null,
    val caption: String? = null,
    /** Material Symbols name or provider key ("claude", "codex", "antigravity"). */
    val icon: String? = null,
    val color: String? = null,
    val marker: Double? = null,
    val history: List<List<Double>>? = null,
    val span: Long? = null,
    val until: Long? = null,
    val pace: List<Double>? = null,
)

/** One quick action chip on a control card. */
@Serializable
data class ViewChip(
    val id: String,
    val label: String,
    val icon: String? = null,
    val active: Boolean = false,
    val color: String? = null,
    /** Web widgets / plugins: HTTP action triggered when the chip is tapped. */
    val onPress: JsonElement? = null,
)

@Serializable
data class ViewState(
    /** Material Symbols name ("light_mode", "timer"). Toggles: the icon while on, unless [iconOff] is set. */
    val icon: String? = null,
    /** Toggles: the icon while off. */
    val iconOff: String? = null,
    /** Text; may use time templates ({until}, {since:time}, see [TimeTemplates]). */
    val label: String? = null,
    /** A second, smaller line: under the value on progress, instead of the label on toggles. Time templates too. */
    val caption: String? = null,
    /** A small icon before the caption. */
    val captionIcon: String? = null,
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
    /** How the value is written: "number" (default) or "duration" (seconds, shown as m:ss). */
    val format: String? = null,
    /** Progress: "up", "down", "left" or "right". */
    val fill: String? = null,
    /** Progress: a line across the bar at this value (a target, or where it should be by now). */
    val marker: Double? = null,
    /** Progress: "bar" or "graph", when the user hasn't picked one. */
    val look: String? = null,
    /** Graphs: samples as [time, value] pairs, oldest first. Times are absolute ms once parsed. */
    val history: List<List<Double>>? = null,
    /** Graphs: the time the graph covers (ms once parsed), ending at [until] if set, else now. */
    val span: Long? = null,
    /** Graphs: a dashed line from the first value at the graph's start to the second at its end. */
    val pace: List<Double>? = null,
    /** Toggles: on or off. */
    val on: Boolean? = null,
    /** Sliders: muted (the muted icon, and a faint fill). */
    val muted: Boolean? = null,
    /** Sliders: an audio meter along the edge, [level, peak, hold] as 0..1. */
    val meter: List<Double>? = null,
    /** False: drawn dimmed and doesn't react. */
    val enabled: Boolean? = null,
    /** Taps need a second tap within 3 s, like the Power widget. */
    val confirm: Boolean? = null,
    /** Pictures: image URL. Missing or null: nothing to show (not an error). */
    val image: String? = null,
    /** Counts down to this time (epoch ms), ticking on the deck. */
    val until: Long? = null,
    /** Counts up from this time (epoch ms). */
    val since: Long? = null,
    /** Tap: an action, see [parseAction]. With [onRelease], sent when the finger goes down. */
    val onPress: JsonElement? = null,
    /** Buttons: sent when the finger lifts (hold-to-press, like push to talk). */
    val onRelease: JsonElement? = null,
    /** Slider or progress change: an action with {value}. */
    val onValue: JsonElement? = null,
    /** Sliders: a tap on the icon (mute). */
    val onIconPress: JsonElement? = null,
    /** When to fetch again (epoch ms). `refreshIn` is turned into this when the state arrives. */
    val refreshAt: Long? = null,
    /** Drawing widgets: what to draw (see Drawing.kt). */
    val draw: JsonObject? = null,
    /** Multi-series progress cards: several values/histories shown together as stacked bars or multi-line graph. */
    val series: List<ViewSeries>? = null,
    /** Control cards: quick action chips below the primary control. */
    val chips: List<ViewChip>? = null,
    /** Lights: live color temperature in Kelvin (for preset matching & "Use current"). */
    val kelvin: Int? = null,
    /** Lights: live RGB color hex "#RRGGBB". */
    val rgb: String? = null,
    /** Climate / domain mode (e.g. "heat", "cool", "heat_cool", "off"). */
    val mode: String? = null,
)

/** Lenient: quoted numbers, unknown keys and odd values don't reject a whole state. */
val WebJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    explicitNulls = false
    encodeDefaults = false
}

/** A state, and what was wrong with the JSON it came from (fields left out, and why). */
data class CheckedView(val view: ViewState, val problems: List<String> = emptyList())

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

/** A duration field: a number of ms, or a string like "1h". */
private fun duration(e: JsonElement?): Long? {
    val p = e as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return if (p.isString) parseDuration(p.content) else p.longOrNull ?: p.doubleOrNull?.toLong()
}

/**
 * Parses a source's JSON into a [ViewState], resolving relative times against [now]:
 * `until: "10s"`, `since: "5min"` (ago), `refreshIn: "60min"`, and epoch seconds or ms. A field that
 * doesn't parse is left out, so the rest still shows.
 */
fun parseViewState(o: JsonObject, now: Long): ViewState = readViewState(o, now).view

/** [parseViewState], with what was wrong. */
fun readViewState(o: JsonObject, now: Long): CheckedView {
    val problems = mutableListOf<String>()
    val v = checkView(normalizeTimes(o, now, problems))
    return CheckedView(v.view, problems + v.problems)
}

/** A state whose times are already absolute (see [normalizeTimes]). */
fun decodeViewState(o: JsonObject): ViewState = checkView(o).view

/**
 * Decodes [o] field by field: a field of the wrong type or with a value the deck doesn't know is
 * left out and described in [CheckedView.problems], instead of the whole state being dropped.
 * Unknown keys are ignored silently (a newer source talking to an older deck).
 */
@OptIn(ExperimentalSerializationApi::class)
fun checkView(o: JsonObject): CheckedView {
    val problems = mutableListOf<String>()
    val good = LinkedHashMap<String, JsonElement>()
    for ((k, v) in o) {
        val i = FIELD_INDEX[k] ?: continue
        if (v is JsonNull) continue
        // A drawing keeps its good shapes; the ones left out are listed.
        if (k == "draw") {
            val p = mutableListOf<String>()
            if (parseDrawing(v, p) != null) good[k] = v
            problems += p
            continue
        }
        val ok = runCatching { WebJson.decodeFromJsonElement<ViewState>(JsonObject(mapOf(k to v))) }.isSuccess
        val bad = if (!ok) "isn't ${expected(VIEW.getElementDescriptor(i).kind)}" else invalid(k, v)
        if (bad == null) good[k] = v else problems += "$k: ${shown(v)} $bad"
    }
    val view = runCatching { WebJson.decodeFromJsonElement<ViewState>(JsonObject(good)) }.getOrElse {
        problems += "can't read the state"
        ViewState()
    }
    return CheckedView(view, problems)
}

@OptIn(ExperimentalSerializationApi::class)
private val VIEW = ViewState.serializer().descriptor

@OptIn(ExperimentalSerializationApi::class)
private val FIELD_INDEX: Map<String, Int> = VIEW.elementNames.withIndex().associate { (i, n) -> n to i }

private fun expected(kind: SerialKind): String = when (kind) {
    PrimitiveKind.DOUBLE, PrimitiveKind.FLOAT, PrimitiveKind.INT -> "a number"
    PrimitiveKind.LONG -> "a time"
    PrimitiveKind.BOOLEAN -> "true or false"
    PrimitiveKind.STRING -> "text"
    StructureKind.LIST -> "a list"
    is PolymorphicKind, SerialKind.CONTEXTUAL -> "an action"
    else -> "valid"
}

/** What's wrong with a field that decoded, or null if it's fine. */
private fun invalid(k: String, v: JsonElement): String? {
    val s = (v as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.lowercase()
    return when (k) {
        "color" -> if (colorKey(s) == null) "isn't a color" else null
        "style" -> if (s !in setOf("bright", "dim", "flat")) "isn't bright, dim or flat" else null
        "fill" -> if (s !in setOf("up", "down", "left", "right")) "isn't up, down, left or right" else null
        "look" -> if (s !in setOf("fill", "bar", "ring", "arc", "graph")) "isn't fill, bar, ring, arc or graph" else null
        "format" -> if (s !in setOf("number", "duration")) "isn't number or duration" else null
        "onPress", "onRelease", "onValue", "onIconPress" -> if (parseAction(v, null) == null) "isn't an action" else null
        "history" -> if ((v as? JsonArray)?.all { (it as? JsonArray)?.size == 2 } != true) "isn't a list of [time, value] pairs" else null
        else -> null
    }
}

/** A value as it appears in a problem: short, JSON-ish. */
private fun shown(v: JsonElement): String = v.toString().let { if (it.length > 40) it.take(37) + "…" else it }

/**
 * [o] with its relative times made absolute against [now] (epoch ms), and its durations in ms. Do
 * this when a message arrives, before merging it into earlier ones, so later merges don't shift the
 * times again. A key present with null stays null (a push patch clearing it). Times that don't
 * parse are left out and added to [problems].
 */
fun normalizeTimes(o: JsonObject, now: Long, problems: MutableList<String>? = null): JsonObject {
    if (o.keys.none { it in TIME_KEYS }) return o
    return JsonObject(
        o.filterKeys { it !in TIME_KEYS } + buildMap {
            fun bad(key: String, what: String) { problems?.add("$key: ${shown(o[key]!!)} isn't $what") }
            fun time(key: String, v: Long?, what: String = "a time") {
                when {
                    v != null -> put(key, JsonPrimitive(v))
                    o[key] is JsonNull -> put(key, JsonNull)
                    o[key] != null -> bad(key, what)
                }
            }
            time("until", instant(o["until"], now))
            time("since", instant(o["since"], now, ago = true))
            time("span", duration(o["span"]), "a duration")
            when {
                o["refreshAt"] != null -> time("refreshAt", instant(o["refreshAt"], now))
                o["refreshIn"] != null -> {
                    val at = instant(o["refreshIn"], now)
                    if (at != null) put("refreshAt", JsonPrimitive(at)) else bad("refreshIn", "a duration")
                }
            }
            when (val h = o["history"]) {
                null -> {}
                is JsonNull -> put("history", JsonNull)
                else -> {
                    val list = history(h, now)
                    if (list != null) put("history", list) else bad("history", "a list of [time, value] pairs")
                }
            }
            when (val ser = o["series"]) {
                null -> {}
                is JsonNull -> put("series", JsonNull)
                is JsonArray -> put("series", JsonArray(ser.map { el ->
                    if (el is JsonObject) normalizeTimes(el, now) else el
                }))
                else -> {}
            }
        },
    )
}

/** History samples with absolute times ("5min" is five minutes ago), sorted; null if malformed. */
private fun history(e: JsonElement, now: Long): JsonArray? {
    val list = e as? JsonArray ?: return null
    val samples = list.map { s ->
        val pair = s as? JsonArray ?: return null
        if (pair.size != 2) return null
        val t = instant(pair[0], now, ago = true) ?: return null
        val v = (pair[1] as? JsonPrimitive)?.let { it.doubleOrNull ?: it.content.toDoubleOrNull() } ?: return null
        t to v
    }.sortedBy { it.first }
    return JsonArray(samples.map { (t, v) -> JsonArray(listOf(JsonPrimitive(t), JsonPrimitive(v))) })
}

private val TIME_KEYS = setOf("until", "since", "refreshAt", "refreshIn", "span", "history", "series")

/**
 * [patch] over [base]: its keys replace, and a null value removes the key. Keys in [deep] are
 * objects merged the same way one level down (the widgets' parts of a shared state).
 */
fun mergeJson(base: JsonObject?, patch: JsonObject, deep: Set<String> = emptySet()): JsonObject {
    if (base == null) return JsonObject(patch.filterValues { it !is JsonNull })
    val out = base.toMutableMap()
    for ((k, v) in patch) when {
        v is JsonNull -> out.remove(k)
        k in deep && v is JsonObject -> out[k] = mergeJson(base[k] as? JsonObject, v)
        else -> out[k] = v
    }
    return JsonObject(out)
}

/** Color names a source may use, mapped to the deck's preset seeds (data/Model.kt COLOR_PRESETS). */
val COLOR_NAMES: Map<String, String> = mapOf(
    "red" to "#E53935", "orange" to "#FB8C00", "yellow" to "#FDD835", "lime" to "#7CB342",
    "green" to "#43A047", "teal" to "#00897B", "cyan" to "#00ACC1", "blue" to "#1E88E5",
    "indigo" to "#3949AB", "purple" to "#8E24AA", "pink" to "#D81B60", "brown" to "#6D4C41",
    "grey" to "#78909C", "gray" to "#78909C",
)

private val HEX = Regex("^#[0-9a-fA-F]{6}$")
private val ROLES = setOf("primary", "secondary", "tertiary", "neutral", "white", "error")

/** A source's color as a widget color key, or null if it isn't one. */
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

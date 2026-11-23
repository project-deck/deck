package dev.ryly.deck.web

import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

// Home Assistant (docs/widgets.md#home-assistant). The deck signs in to HA and keeps one WebSocket
// open. HA widgets (WidgetType.ha: Button, Slider, Meter, Value) store only which entity they show
// (opts "entity"); what its state looks like and which service a tap or a drag calls follow from the
// entity's domain and the widget's type, here, so both apps agree. Advanced opts: "service" and
// "data" replace the default action, "template" (an HA template rendering state JSON) is merged
// over the state, "min"/"max"/"unit" set a meter's range.

/** Secrets holding a deck's HA credentials: a long-lived token, or a sign-in's refresh token. */
const val HA_SECRET_TOKEN = "homeassistant"
const val HA_SECRET_REFRESH = "homeassistant.refresh"
/** Instance id assigned to a migrated single-instance setup (keeps the legacy secret names). */
const val HA_DEFAULT_ID = "default"

fun haTokenSecret(id: String): String = if (id == HA_DEFAULT_ID) HA_SECRET_TOKEN else "$HA_SECRET_TOKEN.$id"
fun haRefreshSecret(id: String): String = if (id == HA_DEFAULT_ID) HA_SECRET_REFRESH else "$HA_SECRET_TOKEN.$id.refresh"

/** What each HA widget type can show. */
enum class HaView(val key: String, val type: WidgetType) {
    BUTTON("button", WidgetType.HA_BUTTON),
    SLIDER("slider", WidgetType.HA_SLIDER),
    METER("meter", WidgetType.HA_METER),
    VALUE("value", WidgetType.HA_VALUE),
}

val WidgetType.haView: HaView? get() = HaView.entries.find { it.type == this }

/** One configured Home Assistant instance. */
@Serializable
data class HaInstanceStatus(
    val id: String,
    val url: String,
    /** HA's location name ("Home"), once connected. */
    val name: String? = null,
    /** connecting, connected or error. */
    val state: String = "connecting",
    val error: String? = null,
    /** Signed in through HA's login page (true) or with a pasted token. */
    val login: Boolean = false,
) {
    val connected get() = state == "connected"
    val displayName get() = name?.takeIf { it.isNotBlank() } ?: url.substringAfter("://")
}

/** The deck's HA connections, for desktops and the deck's own setup screens. */
@Serializable
data class HaStatus(
    val url: String? = null,
    /** HA's location name ("Home"), once connected. */
    val name: String? = null,
    /** off (not set up), connecting, connected or error. */
    val state: String = "off",
    val error: String? = null,
    /** Signed in through HA's login page (true) or with a pasted token. */
    val login: Boolean = false,
    /** Home Assistant servers found on the network. */
    val found: List<HaFound> = emptyList(),
    /** All configured Home Assistant instances (multi-instance; empty on older decks). */
    val instances: List<HaInstanceStatus> = emptyList(),
) {
    /** All configured instances, synthesizing the legacy single instance when talking to an older deck. */
    val allInstances: List<HaInstanceStatus>
        get() = when {
            instances.isNotEmpty() -> instances
            url != null && state != "off" -> listOf(HaInstanceStatus(HA_DEFAULT_ID, url, name, state, error, login))
            else -> emptyList()
        }
    val configured get() = allInstances.isNotEmpty()
    val connected get() = allInstances.any { it.connected }
    fun instance(id: String?): HaInstanceStatus? =
        if (id == null) allInstances.firstOrNull() else allInstances.find { it.id == id }
}

@Serializable
data class HaFound(val name: String, val url: String)

/** An entity, as entity pickers list them. [views]: the HaView keys it works with. */
@Serializable
data class HaEntity(
    val id: String,
    val name: String = "",
    val state: String = "",
    val unit: String? = null,
    val area: String? = null,
    val views: List<String> = emptyList(),
    /** Which Home Assistant instance this entity belongs to (optional for older builds). */
    val instanceId: String? = null,
)

val Widget.isHa: Boolean get() = type.ha
val Widget.haInstance: String? get() = if (type.ha) opt("ha")?.trim()?.takeIf { it.isNotEmpty() } else null
val Widget.haEntity: String? get() = if (type.ha) opt("entity")?.trim()?.takeIf { it.isNotEmpty() } else null
val Widget.haTemplate: String? get() = if (type.ha) opt("template")?.takeIf { it.isNotBlank() } else null

fun haDomain(entityId: String) = entityId.substringBefore('.')

/** An entity's state and attributes. */
data class HaState(val state: String, val attributes: JsonObject) {
    fun attr(k: String) = attributes[k] as? JsonPrimitive
    fun num(k: String) = attr(k)?.doubleOrNull
    fun text(k: String) = attr(k)?.contentOrNull
    val features get() = attr("supported_features")?.longOrNull ?: 0L
    fun has(feature: Long) = features and feature != 0L
}

private val BUTTON_DOMAINS = setOf(
    "light", "switch", "input_boolean", "fan", "cover", "valve", "lock", "scene", "script", "button", "input_button",
    "automation", "media_player", "siren", "humidifier", "climate", "vacuum", "lawn_mower",
)

/** Whether [id] in [s] goes up and down, so a slider can set it. */
private fun settable(id: String, s: HaState): Boolean = when (haDomain(id)) {
    "light" -> (s.attributes["supported_color_modes"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull !in setOf("onoff", null) } == true ||
        s.num("brightness") != null
    "fan" -> s.has(1) // SET_SPEED
    "cover" -> s.has(4) // SET_POSITION
    "valve" -> s.has(4)
    "media_player" -> s.has(4) // VOLUME_SET
    "climate" -> s.has(1) // TARGET_TEMPERATURE
    "number", "input_number" -> true
    else -> false
}

/** The HA widget types that make sense for [id] in [s]. */
fun haViews(id: String, s: HaState): List<HaView> = buildList {
    val domain = haDomain(id)
    if (domain in BUTTON_DOMAINS) add(HaView.BUTTON)
    val slider = settable(id, s)
    if (slider) add(HaView.SLIDER)
    if (slider || s.state.toDoubleOrNull() != null || domain == "climate") add(HaView.METER)
    add(HaView.VALUE)
}

/** Whether [id] in [s] is "on" for a button: lit while on, open, playing, locked, heating… */
fun haOn(id: String, s: HaState): Boolean = when (haDomain(id)) {
    "lock" -> s.state == "locked"
    "climate", "humidifier" -> s.state !in setOf("off", "unavailable", "unknown")
    "media_player" -> s.state == "playing"
    "cover", "valve" -> s.state == "open" || s.state == "opening"
    "vacuum", "lawn_mower" -> s.state == "cleaning" || s.state == "mowing"
    "person", "device_tracker" -> s.state == "home"
    else -> s.state == "on"
}

/** A number's value, range and unit as a slider or meter shows it. */
private data class Level(val value: Double?, val min: Double, val max: Double, val step: Double?, val unit: String?)

private fun level(id: String, s: HaState, on: Boolean): Level? = when (haDomain(id)) {
    "light" -> Level(if (on) (s.num("brightness")?.let { it / 255 * 100 } ?: 100.0) else 0.0, 0.0, 100.0, 1.0, "%")
    "fan" -> Level(if (on) s.num("percentage") ?: 100.0 else 0.0, 0.0, 100.0, s.num("percentage_step"), "%")
    "cover" -> Level(s.num("current_position") ?: if (on) 100.0 else 0.0, 0.0, 100.0, 1.0, "%")
    "valve" -> Level(s.num("current_position") ?: if (on) 100.0 else 0.0, 0.0, 100.0, 1.0, "%")
    "media_player" -> Level((s.num("volume_level") ?: 0.0) * 100, 0.0, 100.0, 1.0, "%")
    "climate" -> Level(s.num("temperature") ?: s.num("current_temperature"), s.num("min_temp") ?: 7.0, s.num("max_temp") ?: 35.0, s.num("target_temp_step") ?: 0.5, s.text("temperature_unit") ?: "°")
    "number", "input_number" -> Level(s.state.toDoubleOrNull(), s.num("min") ?: 0.0, s.num("max") ?: 100.0, s.num("step"), s.text("unit_of_measurement"))
    else -> s.state.toDoubleOrNull()?.let { v ->
        val unit = s.text("unit_of_measurement")
        val percent = unit == "%" || s.text("device_class") in setOf("battery", "humidity", "moisture")
        Level(v, 0.0, if (percent) 100.0 else maxOf(100.0, v), null, unit)
    }
}

/** A state as people read it: "21.5 °C", "On", "Partly cloudy". */
fun haStateText(s: HaState): String {
    val unit = s.text("unit_of_measurement")
    s.state.toDoubleOrNull()?.let { return listOfNotNull(formatNumber(it), unit).joinToString(" ") }
    return s.state.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/**
 * What entity [id] in [s] looks like in a widget of [view], as state JSON (ViewState). Meters take
 * their range from [opts] "min"/"max"/"unit" when set.
 */
fun haViewState(view: HaView, id: String, s: HaState, opts: Map<String, String> = emptyMap()): JsonObject = buildJsonObject {
    val on = haOn(id, s)
    put("on", on)
    if (s.state == "unavailable") put("enabled", false)
    put("label", if (view == HaView.VALUE) haStateText(s) else s.text("friendly_name") ?: id)
    // A light's own color while it's on.
    if (haDomain(id) == "light" && on) {
        val rgb = (s.attributes["rgb_color"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        if (rgb?.size == 3) put("color", "#" + rgb.joinToString("") { it.coerceIn(0, 255).toString(16).padStart(2, '0') }.uppercase())
    }
    if (view == HaView.SLIDER || view == HaView.METER) {
        val l = level(id, s, on)
        val min = opts["min"]?.toDoubleOrNull() ?: l?.min ?: 0.0
        val max = opts["max"]?.toDoubleOrNull() ?: l?.max ?: 100.0
        l?.value?.let { put("value", it) }
        put("min", min); put("max", max)
        l?.step?.let { put("step", it) }
        (opts["unit"] ?: l?.unit)?.let { put("unit", it) }
    }
}

/** A service call: domain, service and its data. */
data class HaCall(val domain: String, val service: String, val data: JsonObject)

/** What tapping a button for [id] (now in [s]) does: toggle, press, activate, lock or unlock… */
fun haPress(id: String, s: HaState?): HaCall {
    val d = haDomain(id)
    val target = buildJsonObject { put("entity_id", id) }
    fun call(domain: String, service: String) = HaCall(domain, service, target)
    return when (d) {
        "scene", "script" -> call(d, "turn_on")
        "button", "input_button" -> call(d, "press")
        "lock" -> call(d, if (s?.state == "locked") "unlock" else "lock")
        "media_player" -> call(d, "media_play_pause")
        "vacuum" -> call(d, if (s?.state == "cleaning") "return_to_base" else "start")
        "lawn_mower" -> call(d, if (s?.state == "mowing") "dock" else "start_mowing")
        "light", "switch", "input_boolean", "fan", "cover", "valve", "automation", "siren", "humidifier", "climate" -> call(d, "toggle")
        else -> call("homeassistant", "toggle")
    }
}

/** What setting a slider for [id] to [value] (in the entity's own units, see [haViewState]) calls. */
fun haSetValue(id: String, value: Double): HaCall? {
    val d = haDomain(id)
    fun call(service: String, key: String?, v: Double, int: Boolean = false) = HaCall(d, service, buildJsonObject {
        put("entity_id", id)
        if (key != null) { if (int) put(key, kotlin.math.round(v).toLong()) else put(key, v) }
    })
    return when (d) {
        "light" -> if (value <= 0) call("turn_off", null, 0.0) else call("turn_on", "brightness_pct", value.coerceIn(1.0, 100.0), int = true)
        "fan" -> call("set_percentage", "percentage", value, int = true)
        "cover" -> call("set_cover_position", "position", value, int = true)
        "valve" -> call("set_valve_position", "position", value, int = true)
        "media_player" -> call("volume_set", "volume_level", (value / 100).coerceIn(0.0, 1.0))
        "climate" -> call("set_temperature", "temperature", value)
        "number", "input_number" -> call("set_value", "value", value)
        else -> null
    }
}

/** The user's own action (opts "service", "data" with {value}/{on} templates), or null. */
fun Widget.haCustomCall(vars: (String) -> String?): HaCall? {
    val (domain, service) = haService(opt("service") ?: return null) ?: return null
    val data = opt("data")?.takeIf { it.isNotBlank() }?.let { expandJson(it, vars) }
        ?.let { runCatching { WebJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        ?: haEntity?.let { e -> buildJsonObject { put("entity_id", e) } }
        ?: JsonObject(emptyMap())
    return HaCall(domain, service, data)
}

/** The glyph an entity's widget shows by default. */
fun haIcon(id: String, view: HaView): String = when (haDomain(id)) {
    "light" -> "lightbulb"
    "switch", "input_boolean", "automation" -> "mode_off_on"
    "fan", "climate" -> if (view == HaView.SLIDER || view == HaView.METER) "thermostat" else "ac_unit"
    "media_player" -> if (view == HaView.SLIDER) "volume_up" else "speaker"
    "scene" -> "celebration"
    "script" -> "terminal"
    "button", "input_button" -> "touch_app"
    "lock" -> "lock"
    "cover", "valve" -> "tune"
    "sensor", "binary_sensor" -> "sensors"
    "weather" -> "cloud"
    "person", "device_tracker" -> "person"
    else -> view.type.icon.removePrefix("ic_g_").removePrefix("ic_")
}

/** "light.turn_on" → ("light", "turn_on"), or null if it isn't a service name. */
fun haService(s: String): Pair<String, String>? {
    val m = SERVICE.matchEntire(s.trim()) ?: return null
    return m.groupValues[1] to m.groupValues[2]
}

private val SERVICE = Regex("""([a-z0-9_]+)\.([a-z0-9_]+)""")

/**
 * A template result as state JSON. HA sends templates' results as JSON values where it can (an
 * object), otherwise as text (which may be JSON).
 */
fun haTemplateResult(e: JsonElement?): JsonObject? = when (e) {
    is JsonObject -> e
    is JsonPrimitive -> e.contentOrNull?.let { s -> runCatching { WebJson.parseToJsonElement(s) as? JsonObject }.getOrNull() }
    else -> null
}

// --- signing in ----------------------------------------------------------------------------------
//
// HA's login is OAuth-like (IndieAuth): the client id is a URL, and HA accepts a redirect on the
// same host without fetching anything. The deck shows HA's login page in a WebView and catches the
// redirect; a desktop opens the browser with a redirect to a port it listens on, then hands the
// code to the deck, which exchanges it for tokens (bound to that client id).

const val HA_DECK_CLIENT = "http://127.0.0.1/deck"
const val HA_DECK_REDIRECT = "http://127.0.0.1/deck/signed-in"

/** HA's login page for [base] (no trailing slash). */
fun haAuthorizeUrl(base: String, clientId: String, redirect: String, state: String): String =
    "$base/auth/authorize?response_type=code&client_id=${urlEncode(clientId)}&redirect_uri=${urlEncode(redirect)}&state=${urlEncode(state)}"

/**
 * What someone typed as HA's address → a base URL, or null. Without a scheme: a port or a local
 * name (an IP, "homeassistant.local") means plain HTTP on 8123 by default, a domain means HTTPS.
 */
fun haBaseUrl(input: String): String? {
    var u = input.trim().trimEnd('/')
    if (u.isEmpty() || ' ' in u) return null
    if ("://" !in u) {
        val host = u.substringBefore('/').substringBefore(':')
        val local = host.endsWith(".local") || '.' !in host || host.all { it.isDigit() || it == '.' }
        u = when {
            ':' in u.substringBefore('/') -> "http://$u"
            local -> "http://$host:8123"
            else -> "https://$u"
        }
    }
    return u.takeIf { isHttp(it) && originOf(it) != null }
}

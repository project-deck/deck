package dev.ryly.deck.web

import dev.ryly.deck.data.Caps
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.ToggleKind
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.VisualKind
import dev.ryly.deck.data.flattenStackItems
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.math.abs
import kotlin.math.roundToInt

// Home Assistant (v2): typed Source.Ha state conversion, runtime capabilities, service calls
// (including Item.Preset and SlotOp), best-visual selection, and materialized item suggestions.

const val HA_SECRET_TOKEN = "homeassistant"
const val HA_SECRET_REFRESH = "homeassistant.refresh"
const val HA_DEFAULT_ID = "default"

fun haTokenSecret(id: String): String = if (id == HA_DEFAULT_ID) HA_SECRET_TOKEN else "$HA_SECRET_TOKEN.$id"
fun haRefreshSecret(id: String): String = if (id == HA_DEFAULT_ID) HA_SECRET_REFRESH else "$HA_SECRET_TOKEN.$id.refresh"

/** Compatibility view tags stored on [HaEntity.views] for entity pickers. */
enum class HaView(val key: String) {
    BUTTON("button"),
    SLIDER("slider"),
    METER("meter"),
    VALUE("value"),
    CONTROL("control"),
}

@Serializable
data class HaInstanceStatus(
    val id: String,
    val url: String,
    val name: String? = null,
    val state: String = "connecting",
    val error: String? = null,
    val login: Boolean = false,
) {
    val connected get() = state == "connected"
    val displayName get() = name?.takeIf { it.isNotBlank() } ?: url.substringAfter("://")
}

@Serializable
data class HaStatus(
    val url: String? = null,
    val name: String? = null,
    val state: String = "off",
    val error: String? = null,
    val login: Boolean = false,
    val found: List<HaFound> = emptyList(),
    val instances: List<HaInstanceStatus> = emptyList(),
) {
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

/** An entity as entity pickers list them. [views] are [HaView.key] values it supports. */
@Serializable
data class HaEntity(
    val id: String,
    val name: String = "",
    val state: String = "",
    val unit: String? = null,
    val area: String? = null,
    val views: List<String> = emptyList(),
    val instanceId: String? = null,
)

fun haDomain(entityId: String) = entityId.substringBefore('.')

/** An entity's live state and attributes. */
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

private val MOMENTARY_DOMAINS = setOf("scene", "script", "button", "input_button")

/** Whether [id] in [s] has a controllable numeric level (brightness, speed, position, temp…). */
fun haSettable(id: String, s: HaState): Boolean = when (haDomain(id)) {
    "light" -> (s.attributes["supported_color_modes"] as? JsonArray)?.any { (it as? JsonPrimitive)?.contentOrNull !in setOf("onoff", null) } == true ||
        s.num("brightness") != null
    "fan" -> s.has(1)
    "cover" -> s.has(4)
    "valve" -> s.has(4)
    "media_player" -> s.has(4)
    "climate" -> s.has(1)
    "number", "input_number" -> true
    else -> false
}

/** Whether a light entity supports setting color temperature or RGB color. */
fun haLightSupportsColor(s: HaState): Pair<Boolean, Boolean> {
    val modes = (s.attributes["supported_color_modes"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val kelvin = modes.any { it in setOf("color_temp", "hs", "rgb", "xy", "rgbw", "rgbww") } || s.num("color_temp_kelvin") != null
    val rgb = modes.any { it in setOf("hs", "rgb", "xy", "rgbw", "rgbww") } || s.attributes["rgb_color"] != null
    return kelvin to rgb
}

/** Views supported by [id] in [s], stored on [HaEntity.views]. */
fun haViews(id: String, s: HaState): List<HaView> = buildList {
    val domain = haDomain(id)
    val button = domain in BUTTON_DOMAINS
    if (button) add(HaView.BUTTON)
    val slider = haSettable(id, s)
    if (slider) add(HaView.SLIDER)
    if (button || slider) add(HaView.CONTROL)
    if (slider || s.state.toDoubleOrNull() != null || domain == "climate") add(HaView.METER)
    add(HaView.VALUE)
}

/** Exact runtime [Caps] derived from an entity's [HaState] or [HaEntity.views]. */
fun haCaps(id: String, s: HaState): Caps {
    val domain = haDomain(id)
    val isButton = domain in BUTTON_DOMAINS
    val isMomentary = domain in MOMENTARY_DOMAINS
    val isSettable = haSettable(id, s)
    val isNumeric = isSettable || s.state.toDoubleOrNull() != null || domain == "climate"
    val (kelvin, rgb) = if (domain == "light") haLightSupportsColor(s) else (false to false)
    return Caps(
        press = isButton,
        toggle = if (isButton && !isMomentary) ToggleKind.ON_OFF else null,
        level = isSettable,
        meter = isNumeric,
        value = true,
        history = isNumeric,
        color = rgb,
        kelvin = kelvin,
    )
}

/** Derives [Caps] from a catalog [HaEntity] when full live attributes aren't loaded yet. */
fun haEntityCaps(e: HaEntity): Caps {
    val domain = haDomain(e.id)
    val isMomentary = domain in MOMENTARY_DOMAINS
    val hasBtn = HaView.BUTTON.key in e.views
    val hasSlider = HaView.SLIDER.key in e.views
    val hasMeter = HaView.METER.key in e.views
    return Caps(
        press = hasBtn,
        toggle = if (hasBtn && !isMomentary) ToggleKind.ON_OFF else null,
        level = hasSlider,
        meter = hasMeter,
        value = true,
        history = hasMeter,
        color = domain == "light",
        kelvin = domain == "light",
    )
}

/** Picks the most natural default [Visual] when a user picks [entity] via Add widget → Entity. */
fun bestVisualForHa(entity: HaEntity, instanceId: String?): Visual {
    val src = Source.Ha(instance = instanceId ?: entity.instanceId, entity = entity.id)
    val domain = haDomain(entity.id)
    return when {
        HaView.SLIDER.key in entity.views && domain in setOf("light", "fan", "cover", "valve", "climate", "number", "input_number") ->
            Visual.Slider(src, style = SliderLook.TRACK)
        HaView.BUTTON.key in entity.views ->
            if (domain in MOMENTARY_DOMAINS) Visual.Button(src) else Visual.Toggle(src)
        HaView.METER.key in entity.views -> Visual.Meter(src)
        else -> Visual.Value(src)
    }
}

/** Whether [id] in [s] is "on": lit while on, open, playing, locked, heating… */
fun haOn(id: String, s: HaState): Boolean = when (haDomain(id)) {
    "lock" -> s.state == "locked"
    "climate", "humidifier" -> s.state !in setOf("off", "unavailable", "unknown")
    "media_player" -> s.state == "playing"
    "cover", "valve" -> s.state == "open" || s.state == "opening"
    "vacuum", "lawn_mower" -> s.state == "cleaning" || s.state == "mowing"
    "person", "device_tracker" -> s.state == "home"
    else -> s.state == "on"
}

private data class HaLevel(val value: Double?, val min: Double, val max: Double, val step: Double?, val unit: String?)

private fun haLevel(id: String, s: HaState, on: Boolean): HaLevel? = when (haDomain(id)) {
    "light" -> HaLevel(if (on) (s.num("brightness")?.let { it / 255 * 100 } ?: 100.0) else 0.0, 0.0, 100.0, 1.0, "%")
    "fan" -> HaLevel(if (on) s.num("percentage") ?: 100.0 else 0.0, 0.0, 100.0, s.num("percentage_step"), "%")
    "cover" -> HaLevel(s.num("current_position") ?: if (on) 100.0 else 0.0, 0.0, 100.0, 1.0, "%")
    "valve" -> HaLevel(s.num("current_position") ?: if (on) 100.0 else 0.0, 0.0, 100.0, 1.0, "%")
    "media_player" -> HaLevel((s.num("volume_level") ?: 0.0) * 100, 0.0, 100.0, 1.0, "%")
    "climate" -> HaLevel(s.num("temperature") ?: s.num("current_temperature"), s.num("min_temp") ?: 7.0, s.num("max_temp") ?: 35.0, s.num("target_temp_step") ?: 0.5, s.text("temperature_unit") ?: "°")
    "number", "input_number" -> HaLevel(s.state.toDoubleOrNull(), s.num("min") ?: 0.0, s.num("max") ?: 100.0, s.num("step"), s.text("unit_of_measurement"))
    else -> s.state.toDoubleOrNull()?.let { v ->
        val unit = s.text("unit_of_measurement")
        val percent = unit == "%" || s.text("device_class") in setOf("battery", "humidity", "moisture")
        HaLevel(v, 0.0, if (percent) 100.0 else maxOf(100.0, v), null, unit)
    }
}

/** A state as people read it: "21.5 °C", "On", "Partly cloudy". */
fun haStateText(s: HaState): String {
    val unit = s.text("unit_of_measurement")
    s.state.toDoubleOrNull()?.let { return listOfNotNull(formatNumber(it), unit).joinToString(" ") }
    return s.state.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

/**
 * Converts a [Source.Ha] entity's [HaState] into a single visual-agnostic [ViewState] JSON object.
 * Every visual (Button, Toggle, Slider, Meter, Value, Panel, Meters) reads the same state!
 */
fun haViewStateFor(source: Source.Ha, s: HaState): JsonObject = buildJsonObject {
    val id = source.entity
    val on = haOn(id, s)
    put("on", on)
    if (s.state == "unavailable") put("enabled", false)
    put("label", s.text("friendly_name") ?: id)
    // Readable state text for Value views and non-numeric sensors.
    val stateText = haStateText(s)
    if (s.state.toDoubleOrNull() == null) put("caption", stateText)

    // Light color / kelvin metadata.
    if (haDomain(id) == "light") {
        s.num("color_temp_kelvin")?.roundToInt()?.let { put("kelvin", it) }
        val rgb = (s.attributes["rgb_color"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
        if (rgb?.size == 3) {
            val hex = "#" + rgb.joinToString("") { it.coerceIn(0, 255).toString(16).padStart(2, '0') }.uppercase()
            put("rgb", hex)
            if (on) put("color", hex)
        }
    }
    if (haDomain(id) == "climate") {
        put("mode", s.state)
    }

    val l = haLevel(id, s, on)
    if (l != null || source.min != null || source.max != null) {
        val min = source.min ?: l?.min ?: 0.0
        val max = source.max ?: l?.max ?: 100.0
        l?.value?.let { put("value", it) }
        put("min", min)
        put("max", max)
        l?.step?.let { put("step", it) }
        (source.unit ?: l?.unit)?.let { put("unit", it) }
    }
}

// --- Materialized item suggestions (used by Light card template & "Suggest" button) --------------

/**
 * Suggests concrete, editable [StackItem]s for [source] without duplicating anything already in [existing].
 * Idempotent: calling it twice produces no duplicate entries.
 */
fun suggestItems(
    source: Source,
    existing: List<StackItem>,
    catalog: List<HaEntity> = emptyList(),
    haState: HaState? = null,
): List<StackItem> = buildList {
    val flat = existing.flattenStackItems()
    val existingEntities = flat.filterIsInstance<StackItem.Button>()
        .mapNotNull { (it.source as? Source.Ha)?.entity }.toSet()
    val existingPresets = flat.filterIsInstance<StackItem.Preset>()

    when (source) {
        is Source.Ha -> {
            val eid = source.entity
            val domain = haDomain(eid)
            val entityMeta = catalog.find { it.id == eid }
            val area = entityMeta?.area
            when (domain) {
                "light" -> {
                    // 1. Materialized color-temp swatches (content-driven: no label/level -> sleek circular dots)
                    //    or brightness pills when dimmable-only.
                    val supportsTemp = haState?.let { haLightSupportsColor(it).first } ?: true
                    if (supportsTemp) {
                        val kelvins = listOf(2200, 2700, 4000, 5500)
                        for (k in kelvins) {
                            if (existingPresets.none { it.kelvin != null && abs(it.kelvin - k) <= 250 && it.level == null }) {
                                add(StackItem.Preset(id = "p:k$k", kelvin = k))
                            }
                        }
                    } else {
                        for (pct in listOf(25, 50, 75, 100)) {
                            val lv = pct / 100f
                            if (existingPresets.none { it.level != null && abs(it.level - lv) < 0.06f }) {
                                add(StackItem.Preset(id = "p:b$pct", label = "$pct%", level = lv))
                            }
                        }
                    }

                    // 2. Detect a matching Adaptive Lighting switch in the same area or matching slug.
                    val slug = eid.substringAfter('.').lowercase()
                    val adaptive = catalog.filter { it.id.startsWith("switch.adaptive_lighting_") && !it.id.contains("sleep_mode") && !it.id.contains("adapt_") }
                    val matchedAdaptive = adaptive.firstOrNull { area != null && it.area == area }
                        ?: adaptive.firstOrNull { sw ->
                            val swSlug = sw.id.removePrefix("switch.adaptive_lighting_").lowercase()
                            swSlug.isNotBlank() && (slug.contains(swSlug) || swSlug.contains(slug.substringBefore('_')))
                        }
                        ?: adaptive.singleOrNull()
                    if (matchedAdaptive != null && matchedAdaptive.id !in existingEntities) {
                        add(
                            StackItem.Button(
                                id = "btn:${matchedAdaptive.id}",
                                source = Source.Ha(instance = source.instance, entity = matchedAdaptive.id),
                                op = SlotOp.TOGGLE,
                                label = "Adaptive",
                                glyph = "wb_auto",
                            ),
                        )
                    }

                    // 3. Up to 2 scenes from the same area.
                    if (area != null) {
                        catalog.filter { haDomain(it.id) == "scene" && it.area == area && it.id !in existingEntities }
                            .take(2)
                            .forEach { sc ->
                                add(
                                    StackItem.Button(
                                        id = "btn:${sc.id}",
                                        source = Source.Ha(instance = source.instance, entity = sc.id),
                                        op = SlotOp.DEFAULT,
                                        label = sc.name.ifBlank { sc.id.substringAfter('.') },
                                        glyph = "celebration",
                                    ),
                                )
                            }
                    }
                }
                "climate" -> {
                    val modes = (haState?.attributes?.get("hvac_modes") as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        ?.takeIf { it.isNotEmpty() }
                        ?: listOf("heat_cool", "heat", "cool", "off")
                    modes.take(5).forEach { mode ->
                        if (existingPresets.none { it.mode == mode }) {
                            val label = when (mode) {
                                "heat_cool" -> "Auto"
                                "off" -> "Off"
                                else -> mode.replace('_', ' ').replaceFirstChar { it.uppercase() }
                            }
                            add(StackItem.Preset(id = "p:hvac:$mode", label = label, mode = mode, off = mode == "off"))
                        }
                    }
                }
                "fan" -> {
                    listOf(
                        Triple("Low", 0.33f, false),
                        Triple("Med", 0.66f, false),
                        Triple("High", 1.0f, false),
                        Triple("Off", null, true),
                    ).forEach { (label, lv, off) ->
                        val dup = if (off) existingPresets.any { it.off }
                        else existingPresets.any { it.level != null && lv != null && abs(it.level - lv) < 0.08f }
                        if (!dup) add(StackItem.Preset(id = "p:fan:${label.lowercase()}", label = label, level = lv, off = off))
                    }
                }
            }
        }
        is Source.Desktop -> {
            if (source.what == DesktopControl.VOLUME || source.what == DesktopControl.MIC) {
                for (pct in listOf(25, 50, 75, 100)) {
                    val lv = pct / 100f
                    if (existingPresets.none { it.level != null && abs(it.level - lv) < 0.06f }) {
                        add(StackItem.Preset(id = "p:lv$pct", label = "$pct%", level = lv))
                    }
                }
            }
        }
        is Source.Obs -> {
            if (source.what == ObsControl.INPUT) {
                for ((label, lv) in listOf("-24 dB" to 0.35f, "-12 dB" to 0.6f, "-6 dB" to 0.78f, "0 dB" to 1.0f)) {
                    if (existingPresets.none { it.level != null && abs(it.level - lv) < 0.06f }) {
                        add(StackItem.Preset(id = "p:db:${label.filter { it.isDigit() }}", label = label, level = lv))
                    }
                }
            }
        }
        else -> {}
    }
}

/** Builds a clean Light card [Visual.Stack]: vertical slider + 1-level column group of controls (reorderable to left or right). */
fun buildLightCardStack(
    source: Source.Ha,
    catalog: List<HaEntity> = emptyList(),
    haState: HaState? = null,
): Visual.Stack {
    val slider = StackItem.Slider(id = "s:main", source = source, style = SliderLook.TRACK, showValue = false)
    val controls = suggestItems(source, emptyList(), catalog, haState)
    val items = buildList<StackItem> {
        add(slider)
        if (controls.isNotEmpty()) {
            add(StackItem.Group(id = "g:controls", axis = StackAxis.COLUMN, items = controls))
        }
    }
    return Visual.Stack(axis = StackAxis.ROW, items = items)
}

// --- Service calls -------------------------------------------------------------------------------

data class HaCall(val domain: String, val service: String, val data: JsonObject)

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

fun haSetOn(id: String, on: Boolean): HaCall {
    val d = haDomain(id)
    val target = buildJsonObject { put("entity_id", id) }
    return when (d) {
        "lock" -> HaCall(d, if (on) "lock" else "unlock", target)
        "cover" -> HaCall(d, if (on) "open_cover" else "close_cover", target)
        "valve" -> HaCall(d, if (on) "open_valve" else "close_valve", target)
        "media_player" -> HaCall(d, if (on) "media_play" else "media_pause", target)
        "scene", "script" -> HaCall(d, "turn_on", target)
        "button", "input_button" -> HaCall(d, "press", target)
        else -> HaCall(if (d in BUTTON_DOMAINS) d else "homeassistant", if (on) "turn_on" else "turn_off", target)
    }
}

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

fun haPresetCall(id: String, preset: StackItem.Preset, s: HaState?): HaCall? {
    if (id.isBlank()) return null
    val d = haDomain(id)
    if (preset.mode != null && d == "climate") {
        return HaCall("climate", "set_hvac_mode", buildJsonObject {
            put("entity_id", id)
            put("hvac_mode", preset.mode)
        })
    }
    if (preset.off) return haSetOn(id, false)
    if (d == "light") {
        return HaCall("light", "turn_on", buildJsonObject {
            put("entity_id", id)
            preset.level?.let { put("brightness_pct", (it * 100f).roundToInt().coerceIn(1, 100)) }
            preset.kelvin?.let { put("color_temp_kelvin", it) }
            preset.rgb?.let { hex ->
                val clean = hex.removePrefix("#")
                if (clean.length == 6) {
                    val r = clean.substring(0, 2).toIntOrNull(16)
                    val g = clean.substring(2, 4).toIntOrNull(16)
                    val b = clean.substring(4, 6).toIntOrNull(16)
                    if (r != null && g != null && b != null) {
                        put("rgb_color", buildJsonArray { add(JsonPrimitive(r)); add(JsonPrimitive(g)); add(JsonPrimitive(b)) })
                    }
                }
            }
        })
    }
    val lv = preset.level
    if (lv != null) {
        val l = s?.let { haLevel(id, it, true) }
        val min = l?.min ?: 0.0
        val max = l?.max ?: 100.0
        return haSetValue(id, min + lv.coerceIn(0f, 1f) * (max - min))
    }
    return haPress(id, s)
}

/** Custom service call configured on [Source.Ha] (service + JSON data with `{value}`/`{on}` templates). */
fun Source.Ha.customCall(vars: (String) -> String?): HaCall? {
    val (domain, svc) = haService(service ?: return null) ?: return null
    val obj = data?.takeIf { it.isNotBlank() }?.let { expandJson(it, vars) }
        ?.let { runCatching { WebJson.parseToJsonElement(it) as? JsonObject }.getOrNull() }
        ?: entity.takeIf { it.isNotBlank() }?.let { e -> buildJsonObject { put("entity_id", e) } }
        ?: JsonObject(emptyMap())
    return HaCall(domain, svc, obj)
}

fun haIcon(id: String, visualKind: VisualKind? = null): String = when (haDomain(id)) {
    "light" -> "lightbulb"
    "switch", "input_boolean", "automation" -> "mode_off_on"
    "fan", "climate" -> if (visualKind == VisualKind.SLIDER || visualKind == VisualKind.METER) "thermostat" else "ac_unit"
    "media_player" -> if (visualKind == VisualKind.SLIDER) "volume_up" else "speaker"
    "scene" -> "celebration"
    "script" -> "terminal"
    "button", "input_button" -> "touch_app"
    "lock" -> "lock"
    "cover", "valve" -> "tune"
    "sensor", "binary_sensor" -> "sensors"
    "weather" -> "cloud"
    "person", "device_tracker" -> "person"
    else -> "mode_off_on"
}

/** "light.turn_on" → ("light", "turn_on"), or null if it isn't a service name. */
fun haService(s: String): Pair<String, String>? {
    val m = SERVICE.matchEntire(s.trim()) ?: return null
    return m.groupValues[1] to m.groupValues[2]
}

private val SERVICE = Regex("""([a-z0-9_]+)\.([a-z0-9_]+)""")

fun haTemplateResult(e: JsonElement?): JsonObject? = when (e) {
    is JsonObject -> e
    is JsonPrimitive -> e.contentOrNull?.let { s -> runCatching { WebJson.parseToJsonElement(s) as? JsonObject }.getOrNull() }
    else -> null
}

// --- signing in ----------------------------------------------------------------------------------

const val HA_DECK_CLIENT = "http://127.0.0.1/deck"
const val HA_DECK_REDIRECT = "http://127.0.0.1/deck/signed-in"

fun haAuthorizeUrl(base: String, clientId: String, redirect: String, state: String): String =
    "$base/auth/authorize?response_type=code&client_id=${urlEncode(clientId)}&redirect_uri=${urlEncode(redirect)}&state=${urlEncode(state)}"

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

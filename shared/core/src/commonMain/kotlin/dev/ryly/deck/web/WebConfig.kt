package dev.ryly.deck.web

import dev.ryly.deck.data.Source
import dev.ryly.deck.data.WebAction
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// Web sources & HTTP action helpers (v2).
// Templates: {value} {fraction} {on} anywhere; {<option>} for plugin options; {secret:<name>} only
// in what the user configured (never in actions an endpoint sends or installed plugin desktop:// URLs).

/** An HTTP request a source makes. [trusted]: configured by the user, so secrets may be expanded. */
data class HttpAction(
    val method: String,
    val url: String,
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val trusted: Boolean = false,
)

val HTTP_METHODS = listOf("GET", "POST", "PUT", "PATCH", "DELETE")
private val METHODS = HTTP_METHODS.toSet()

const val DEFAULT_ACTION_METHOD = "POST"

/**
 * An endpoint's action: `"https://x/stop"`, `"GET https://x/seek?v={value}"`, or
 * `{"method": "PUT", "url": "...", "body": "..." | {...}, "headers": {...}}`. Relative URLs
 * resolve against [base] (the state URL).
 */
fun parseAction(e: JsonElement?, base: String?): HttpAction? = when (e) {
    is JsonPrimitive -> e.contentOrNull?.let { shorthand(it, base) }
    is JsonObject -> (e["url"] as? JsonPrimitive)?.contentOrNull?.let { url ->
        val body = when (val b = e["body"]) {
            null -> null
            is JsonPrimitive -> b.contentOrNull
            else -> b.toString()
        }
        HttpAction(
            method = ((e["method"] as? JsonPrimitive)?.contentOrNull?.uppercase()?.takeIf { it in METHODS }) ?: DEFAULT_ACTION_METHOD,
            url = resolveUrl(base, url),
            body = body,
            headers = (e["headers"] as? JsonObject)?.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.contentOrNull?.let { k to it } }?.toMap().orEmpty(),
        )
    }
    else -> null
}

private fun shorthand(s: String, base: String?): HttpAction? {
    val t = s.trim()
    if (t.isEmpty()) return null
    val first = t.substringBefore(' ').uppercase()
    return if (first in METHODS && ' ' in t) {
        HttpAction(first, resolveUrl(base, t.substringAfter(' ').trim()))
    } else {
        HttpAction(DEFAULT_ACTION_METHOD, resolveUrl(base, t))
    }
}

/** Converts a user-configured [WebAction] on a [Source.Web] into a trusted [HttpAction]. */
fun WebAction?.toHttpAction(baseUrl: String?): HttpAction? {
    val u = this?.url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return HttpAction(
        method = method.uppercase().takeIf { it in METHODS } ?: DEFAULT_ACTION_METHOD,
        url = resolveUrl(baseUrl?.takeIf { it.isNotBlank() }, u),
        body = body?.takeIf { it.isNotEmpty() },
        trusted = true,
    )
}

/**
 * [body] (JSON) with templates expanded, keeping types: a string that is just one template
 * (`"{value}"`) becomes a number or boolean when the value is one. Not JSON: expanded as text.
 */
fun expandJson(body: String, vars: (String) -> String?): String {
    val root = runCatching { WebJson.parseToJsonElement(body) }.getOrNull() ?: return expand(body, encode = false, vars)
    fun walk(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.mapValues { walk(it.value) })
        is kotlinx.serialization.json.JsonArray -> kotlinx.serialization.json.JsonArray(e.map(::walk))
        is JsonPrimitive -> if (!e.isString) e else {
            val whole = TEMPLATE.matchEntire(e.content)?.let { vars(it.groupValues[1]) }
            when {
                whole == null -> JsonPrimitive(expand(e.content, encode = false, vars))
                whole == "true" || whole == "false" -> JsonPrimitive(whole == "true")
                whole.toDoubleOrNull() != null -> JsonPrimitive(whole.toLongOrNull() ?: whole.toDouble())
                else -> JsonPrimitive(whole)
            }
        }
    }
    return walk(root).toString()
}

/** "Name: value" lines. */
fun parseHeaders(s: String?): Map<String, String> =
    s.orEmpty().lines().mapNotNull { line ->
        val i = line.indexOf(':')
        if (i <= 0) null else line.substring(0, i).trim().takeIf { it.isNotEmpty() }?.let { it to line.substring(i + 1).trim() }
    }.toMap()

val Source.Web.stateUrl: String? get() = url.trim().takeIf { it.isNotEmpty() }

private val TEMPLATE = Regex("""\{([A-Za-z][A-Za-z0-9_.:-]*)\}""")

fun expand(template: String, encode: Boolean, vars: (String) -> String?): String =
    TEMPLATE.replace(template) { m -> vars(m.groupValues[1])?.let { if (encode) urlEncode(it) else it } ?: m.value }

fun urlEncode(s: String): String = buildString {
    for (b in s.encodeToByteArray()) {
        val c = b.toInt().toChar()
        if (c.isLetterOrDigit() && c.code < 128 || c in "-_.~") append(c) else append('%').append(HEXDIGITS[(b.toInt() shr 4) and 15]).append(HEXDIGITS[b.toInt() and 15])
    }
}

private const val HEXDIGITS = "0123456789ABCDEF"

fun originOf(url: String?): String? {
    val u = url?.trim() ?: return null
    val i = u.indexOf("://").takeIf { it > 0 } ?: return null
    val end = u.indexOfAny(charArrayOf('/', '?', '#'), i + 3).let { if (it < 0) u.length else it }
    return u.substring(0, end).lowercase()
}

fun resolveUrl(base: String?, url: String): String {
    val u = url.trim()
    if ("://" in u || base == null) return u
    val origin = originOf(base) ?: return u
    if (u.startsWith("/")) return origin + u
    val path = base.substring(origin.length).substringBefore('?').substringBefore('#')
    val dir = path.substringBeforeLast('/', "")
    return "$origin$dir/$u"
}

fun relayBase(pcId: String, plugin: String) = "desktop://$plugin.$pcId/"

data class RelayTarget(val pcId: String, val plugin: String, val ws: Boolean, val path: String)

fun parseRelay(url: String?): RelayTarget? {
    val u = url?.trim() ?: return null
    val ws = when {
        u.startsWith("desktop://", true) -> false
        u.startsWith("desktop-ws://", true) -> true
        else -> return null
    }
    val rest = u.substringAfter("://")
    val host = rest.substringBefore('/').substringBefore('?').substringBefore('#')
    val plugin = host.substringBefore('.')
    val pcId = host.substringAfter('.', "")
    if (plugin.isEmpty() || pcId.isEmpty()) return null
    val path = rest.substring(host.length).substringBefore('#').let { if (it.startsWith("/")) it else "/$it" }
    return RelayTarget(pcId, plugin.lowercase(), ws, path)
}

fun isRelayed(url: String?) = parseRelay(url) != null

val PLUGIN_ID = Regex("^[a-z0-9][a-z0-9-]{0,39}$")

fun isHttp(url: String?) = url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))
fun isWebSocket(url: String?) = url != null && (url.startsWith("ws://", true) || url.startsWith("wss://", true))

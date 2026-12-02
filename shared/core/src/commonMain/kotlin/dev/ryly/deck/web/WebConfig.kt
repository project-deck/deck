package dev.ryly.deck.web

import dev.ryly.deck.data.Widget
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

// A web widget's own settings live in its opts (so the layout format and the protocol don't change):
//
//   url          state endpoint: http(s) (JSON, or an SSE stream) or ws(s) (WebSocket, JSON messages)
//   key          this widget's part of the answer; widgets with the same url and headers share one request
//   poll         refetch interval when the endpoint doesn't say ("30s"); empty = only on wake and after actions
//   headers      "Name: value" lines, sent with every request to the url's origin
//   pressUrl / pressMethod / pressBody    what a tap does (when the endpoint doesn't send onPress)
//   releaseUrl / …Method / …Body          buttons: when the finger lifts (press is then on the way down)
//   valueUrl / valueMethod / valueBody    what a slider or seek does ({value})
//   iconUrl / iconMethod / iconBody       sliders: a tap on the icon
//   min / max / unit / step               defaults for sliders and progress
//   confirm      "1" / "0": taps need a second tap (the user's choice, over the source's)
//   defIcon / pconfirm                    a plugin manifest's icon and confirm, under the endpoint's
//   plugin / pw / o.<key>                 plugin widgets: manifest URL, widget id, option values
//
// Pictures use src (a URL, or "file:<name>" for an image stored on the deck), fit and poll.
//
// Templates: {value} {fraction} {on} anywhere; {<option>} for plugin options; {secret:<name>} only
// in what the user configured (never in actions an endpoint sends, so it can't ask for secrets; a
// plugin manifest's are dropped when the widget is added, see pluginOpts).

/** An HTTP request a widget makes. [trusted]: configured by the user, so secrets may be expanded. */
data class HttpAction(
    val method: String,
    val url: String,
    val body: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val trusted: Boolean = false,
)

private val METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")

/** Actions without a method are POSTs: they change something. */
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

/** The action the user configured under [prefix] ("press" or "value"), or null. */
fun Widget.configuredAction(prefix: String): HttpAction? {
    val url = opt("${prefix}Url")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return HttpAction(
        method = opt("${prefix}Method")?.uppercase()?.takeIf { it in METHODS } ?: DEFAULT_ACTION_METHOD,
        url = resolveUrl(opt("url"), url),
        body = opt("${prefix}Body")?.takeIf { it.isNotEmpty() },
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
        else -> e
    }
    return walk(root).toString()
}

/** "Name: value" lines. */
fun parseHeaders(s: String?): Map<String, String> =
    s.orEmpty().lines().mapNotNull { line ->
        val i = line.indexOf(':')
        if (i <= 0) null else line.substring(0, i).trim().takeIf { it.isNotEmpty() }?.let { it to line.substring(i + 1).trim() }
    }.toMap()

/** The state URL template, or null for widgets without one (plain buttons). */
val Widget.stateUrl: String? get() = opt("url")?.trim()?.takeIf { it.isNotEmpty() }

/** Plugin option values (opts "o.<key>"). */
val Widget.options: Map<String, String> get() = opts.filterKeys { it.startsWith("o.") }.mapKeys { it.key.removePrefix("o.") }

private val TEMPLATE = Regex("""\{([A-Za-z][A-Za-z0-9_.:-]*)\}""")

/**
 * Replaces `{name}` with [vars] (names it doesn't know stay as they are, so JSON bodies are safe).
 * [encode] URL-encodes the values (for URLs).
 */
fun expand(template: String, encode: Boolean, vars: (String) -> String?): String =
    TEMPLATE.replace(template) { m -> vars(m.groupValues[1])?.let { if (encode) urlEncode(it) else it } ?: m.value }

fun urlEncode(s: String): String = buildString {
    for (b in s.encodeToByteArray()) {
        val c = b.toInt().toChar()
        if (c.isLetterOrDigit() && c.code < 128 || c in "-_.~") append(c) else append('%').append(HEXDIGITS[(b.toInt() shr 4) and 15]).append(HEXDIGITS[b.toInt() and 15])
    }
}

private const val HEXDIGITS = "0123456789ABCDEF"

/** "https://host:port" in lower case, or null. */
fun originOf(url: String?): String? {
    val u = url?.trim() ?: return null
    val i = u.indexOf("://").takeIf { it > 0 } ?: return null
    val end = u.indexOfAny(charArrayOf('/', '?', '#'), i + 3).let { if (it < 0) u.length else it }
    return u.substring(0, end).lowercase()
}

/** [url] against [base]: absolute URLs stay, "/x" is on base's origin, "x" is next to base's path. */
fun resolveUrl(base: String?, url: String): String {
    val u = url.trim()
    if ("://" in u || base == null) return u
    val origin = originOf(base) ?: return u
    if (u.startsWith("/")) return origin + u
    val path = base.substring(origin.length).substringBefore('?').substringBefore('#')
    val dir = path.substringBeforeLast('/', "")
    return "$origin$dir/$u"
}

// Installed plugins run on a desktop, listening only on that PC, and the deck reaches them through
// the desktop's own connection (Wi-Fi or USB). Their URLs name the plugin and the desktop instead of
// an address: desktop://<plugin>.<desktop id>/path, and desktop-ws:// for WebSockets. The deck
// turns them into requests to that desktop's relay (RELAY_PATH, RELAY_WS_PATH in Protocol.kt).

/** The base URL of installed plugin [plugin] on desktop [pcId]; its manifest's relative URLs resolve against it. */
fun relayBase(pcId: String, plugin: String) = "desktop://$plugin.$pcId/"

/** An installed plugin's URL, taken apart: [path] starts with "/" and keeps the query. */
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

/** Plugin ids: what an installed plugin's URLs and folder are named after. */
val PLUGIN_ID = Regex("^[a-z0-9][a-z0-9-]{0,39}$")

/** True for http(s) URLs (WebSockets and files aren't fetched with plain requests). */
fun isHttp(url: String?) = url != null && (url.startsWith("http://", true) || url.startsWith("https://", true))
fun isWebSocket(url: String?) = url != null && (url.startsWith("ws://", true) || url.startsWith("wss://", true))

package dev.ryly.deck.web

import dev.ryly.deck.data.WidgetType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Plugins are HTTP servers. Their manifest (GET on the URL the user adds) lists widgets; adding one
// makes an ordinary web widget whose opts point at the plugin's endpoints (docs/widgets.md).

@Serializable
data class PluginManifest(
    val name: String = "",
    val icon: String? = null,
    val widgets: List<PluginWidget> = emptyList(),
)

@Serializable
data class PluginWidget(
    val id: String,
    val title: String = id,
    /** button, toggle, slider, progress, text or picture. */
    val view: String = "button",
    val icon: String? = null,
    /** State endpoint, relative to the manifest; may use {option} templates. */
    val url: String? = null,
    val w: Int? = null,
    val h: Int? = null,
    /** Default refetch interval ("30s") when the endpoint doesn't send refreshIn. */
    val poll: String? = null,
    /** Sent with every request to the plugin; may use {option} templates. */
    val headers: Map<String, String> = emptyMap(),
    /** A fixed tap action (otherwise the endpoint sends onPress). */
    val onPress: JsonElement? = null,
    val onValue: JsonElement? = null,
    val options: List<PluginOption> = emptyList(),
)

@Serializable
data class PluginOption(
    val key: String,
    val title: String = key,
    /** text, number, bool, choice, or secret (the name of a secret stored on the deck). */
    val type: String = "text",
    val default: String? = null,
    val choices: List<PluginChoice> = emptyList(),
)

@Serializable
data class PluginChoice(val value: String, val title: String = value)

/** A plugin as the deck knows it: its manifest, or why it couldn't be loaded. */
@Serializable
data class PluginDto(val url: String, val manifest: PluginManifest? = null, val error: String? = null)

/** The widget type for a manifest view, or null if this deck doesn't know it. */
fun viewType(view: String): WidgetType? = when (view.lowercase()) {
    "button" -> WidgetType.WEB_BUTTON
    "toggle" -> WidgetType.WEB_TOGGLE
    "slider" -> WidgetType.WEB_SLIDER
    "progress" -> WidgetType.WEB_PROGRESS
    "text" -> WidgetType.WEB_TEXT
    "picture", "image" -> WidgetType.PICTURE
    else -> null
}

/**
 * The opts a new widget from [w] (of the plugin at [manifestUrl]) starts with. A manifest can't
 * name a secret: `{secret:…}` templates and `secret:` defaults are dropped, so a plugin only gets
 * the secrets the user picks for its options of type secret.
 */
fun pluginOpts(manifestUrl: String, w: PluginWidget): Map<String, String> = buildMap {
    val url = w.url?.let { resolveUrl(manifestUrl, noSecrets(it)) }
    if (viewType(w.view) == WidgetType.PICTURE) url?.let { put("src", it) } else url?.let { put("url", it) }
    put("plugin", manifestUrl)
    put("pw", w.id)
    w.poll?.let { put("poll", it) }
    if (w.headers.isNotEmpty()) put("headers", w.headers.entries.joinToString("\n") { noSecrets("${it.key}: ${it.value}") })
    // The manifest icon is a default under the endpoint's, not the user's own choice (opts["glyph"]).
    w.icon?.let { put("defIcon", it) }
    for (o in w.options) o.default?.takeUnless { it.startsWith("secret:") }?.let { put("o.${o.key}", noSecrets(it)) }
    parseAction(w.onPress, manifestUrl)?.let { a ->
        put("pressUrl", noSecrets(a.url)); put("pressMethod", a.method); a.body?.let { put("pressBody", noSecrets(it)) }
    }
    parseAction(w.onValue, manifestUrl)?.let { a ->
        put("valueUrl", noSecrets(a.url)); put("valueMethod", a.method); a.body?.let { put("valueBody", noSecrets(it)) }
    }
}

private val SECRET_TEMPLATE = Regex("""\{secret:[^}]*\}""")

/** [s] without its `{secret:…}` templates. */
private fun noSecrets(s: String): String = s.replace(SECRET_TEMPLATE, "")

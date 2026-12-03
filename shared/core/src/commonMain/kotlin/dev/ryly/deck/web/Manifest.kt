package dev.ryly.deck.web

import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Plugins are HTTP servers. Their manifest (GET on the URL the user adds) lists widgets; adding one
// makes an ordinary web widget whose opts point at the plugin's endpoints. The deck keeps each
// plugin's last manifest and builds its widgets from it (withPlugin), so a plugin's changes reach
// widgets already added; the copy in the widget's opts is what's used until the manifest is known.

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
    /** button, toggle, slider, progress, text, picture or drawing. */
    val view: String = "button",
    val icon: String? = null,
    /** State endpoint, relative to the manifest; may use {option} templates. */
    val url: String? = null,
    /**
     * This widget's part of the endpoint's answer. Widgets with the same url share one request (or
     * stream), so one endpoint can serve all of a plugin's widgets: `{"progress": {...}, "bed": {...}}`.
     */
    val key: String? = null,
    val w: Int? = null,
    val h: Int? = null,
    /** Default refetch interval ("30s") when the endpoint doesn't send refreshIn. */
    val poll: String? = null,
    /** Sent with every request to the plugin; may use {option} templates. */
    val headers: Map<String, String> = emptyMap(),
    /** A fixed tap action (otherwise the endpoint sends onPress). */
    val onPress: JsonElement? = null,
    val onValue: JsonElement? = null,
    /** Buttons: a fixed action when the finger lifts (onPress is then sent when it goes down). */
    val onRelease: JsonElement? = null,
    /** Sliders: a fixed action for a tap on the icon. */
    val onIconPress: JsonElement? = null,
    /** Taps need a second tap within 3 s (the user can turn it off, or on for any widget). */
    val confirm: Boolean? = null,
    val options: List<PluginOption> = emptyList(),
)

@Serializable
data class PluginOption(
    val key: String,
    val title: String = key,
    /**
     * text, number, bool, choice, or secret. A widget option's secret is the name of a secret stored
     * on the deck; an installed plugin's setting of type secret is kept on its desktop.
     */
    val type: String = "text",
    val default: String? = null,
    val choices: List<PluginChoice> = emptyList(),
    /** Installed plugins' settings: the choices come from the running plugin (GET choices/<key>). */
    val dynamic: Boolean = false,
    /** A line under the setting saying what it's for. */
    val description: String? = null,
)

@Serializable
data class PluginChoice(val value: String, val title: String = value)

/**
 * A plugin as the deck knows it: its manifest, or why it couldn't be loaded. Installed plugins (run
 * by a desktop) have [desktop] set, that desktop's id, and a `desktop://` [url] (see [relayBase]).
 */
@Serializable
data class PluginDto(
    val url: String,
    val manifest: PluginManifest? = null,
    val error: String? = null,
    val desktop: String? = null,
    /** An installed plugin's name from its desktop, for while it has no manifest (stopped). */
    val name: String? = null,
)

/** A plugin's address's host (for an installed plugin, its relay host). */
fun PluginDto.host(): String = url.substringAfter("://").substringBefore('/')

/** A plugin's name: its manifest's, else its desktop's name for it, else its host. */
fun PluginDto.title(): String = manifest?.name?.ifBlank { null } ?: name?.ifBlank { null } ?: host()

/** Where a plugin is, under its name: "On <desktop>" for an installed one ([desktopName] by id), else its host. */
fun PluginDto.where(desktopName: (String) -> String?): String =
    desktop?.let { id -> desktopName(id)?.let { "On $it" } ?: "On a desktop" } ?: host()

/**
 * A plugin installed on a desktop, as the desktop tells its decks: its manifest while it runs,
 * else why not ([error]: stopped, crashed, starting).
 */
@Serializable
data class InstalledPlugin(
    val id: String,
    val name: String,
    val icon: String? = null,
    val version: String? = null,
    val manifest: PluginManifest? = null,
    val running: Boolean = false,
    val error: String? = null,
)

/** The widget type for a manifest view, or null if this deck doesn't know it. */
fun viewType(view: String): WidgetType? = when (view.lowercase()) {
    "button" -> WidgetType.WEB_BUTTON
    "toggle" -> WidgetType.WEB_TOGGLE
    "slider" -> WidgetType.WEB_SLIDER
    "progress" -> WidgetType.WEB_PROGRESS
    "text" -> WidgetType.WEB_TEXT
    "picture", "image" -> WidgetType.PICTURE
    "drawing", "canvas" -> WidgetType.WEB_DRAWING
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
    w.key?.takeIf { it.isNotBlank() }?.let { put("key", it) }
    w.poll?.let { put("poll", it) }
    if (w.confirm == true) put("pconfirm", "1")
    if (w.headers.isNotEmpty()) put("headers", w.headers.entries.joinToString("\n") { noSecrets("${it.key}: ${it.value}") })
    // The manifest icon is a default under the endpoint's, not the user's own choice (opts["glyph"]).
    w.icon?.let { put("defIcon", it) }
    for (o in w.options) o.default?.takeUnless { it.startsWith("secret:") }?.let { put("o.${o.key}", noSecrets(it)) }
    parseAction(w.onPress, manifestUrl)?.let { a ->
        put("pressUrl", noSecrets(a.url)); put("pressMethod", a.method); a.body?.let { put("pressBody", noSecrets(it)) }
    }
    for ((prefix, e) in listOf("value" to w.onValue, "release" to w.onRelease, "icon" to w.onIconPress)) parseAction(e, manifestUrl)?.let { a ->
        put("${prefix}Url", noSecrets(a.url)); put("${prefix}Method", a.method); a.body?.let { put("${prefix}Body", noSecrets(it)) }
    }
}

/** Opts a plugin widget's manifest entry decides (see [pluginOpts]); the rest are the user's. */
private val MANIFEST_KEYS = setOf("url", "src", "key", "poll", "headers", "defIcon", "pconfirm") +
    listOf("press", "value", "release", "icon").flatMap { p -> listOf("${p}Url", "${p}Method", "${p}Body") }

/** [w]'s entry in its plugin's manifest, when [plugins] has that manifest. */
fun pluginEntry(w: Widget, plugins: List<PluginDto>): PluginWidget? {
    val url = w.opt("plugin") ?: return null
    return plugins.find { it.url == url }?.manifest?.widgets?.find { it.id == w.opt("pw") }
}

/**
 * [this] built from its plugin's current manifest in [plugins]: its endpoint, actions, icon and
 * refresh come from the manifest; its option values (`o.*`, the manifest's default for options it
 * hasn't set) and its styling stay. Unchanged when the manifest isn't known or no longer has the
 * widget, or the widget's view changed (its type is fixed).
 */
fun Widget.withPlugin(plugins: List<PluginDto>): Widget {
    val url = opt("plugin") ?: return this
    val pw = pluginEntry(this, plugins) ?: return this
    if (viewType(pw.view) != type) return this
    val fresh = pluginOpts(url, pw)
    val mine = opts.filterKeys { it !in MANIFEST_KEYS }
    val merged = fresh.filterKeys { it !in mine } + mine
    return if (merged == opts) this else copy(opts = merged)
}

private val SECRET_TEMPLATE = Regex("""\{secret:[^}]*\}""")

/** [s] without its `{secret:…}` templates. */
private fun noSecrets(s: String): String = s.replace(SECRET_TEMPLATE, "")

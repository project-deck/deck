package dev.ryly.deck.web

import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.WebAction
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defH
import dev.ryly.deck.data.defW
import dev.ryly.deck.data.newWidget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Plugins are HTTP servers whose manifest lists widgets. Adding one builds a typed v2 Widget
// backed by Source.Web (or Source.Picture), resolved against its live manifest via [withPlugin].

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
    val url: String? = null,
    val key: String? = null,
    val w: Int? = null,
    val h: Int? = null,
    val poll: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val onPress: JsonElement? = null,
    val onValue: JsonElement? = null,
    val onRelease: JsonElement? = null,
    val onIconPress: JsonElement? = null,
    val confirm: Boolean? = null,
    val options: List<PluginOption> = emptyList(),
)

@Serializable
data class PluginOption(
    val key: String,
    val title: String = key,
    val type: String = "text",
    val default: String? = null,
    val choices: List<PluginChoice> = emptyList(),
    val dynamic: Boolean = false,
    val description: String? = null,
)

@Serializable
data class PluginChoice(val value: String, val title: String = value)

@Serializable
data class PluginDto(
    val url: String,
    val manifest: PluginManifest? = null,
    val error: String? = null,
    val desktop: String? = null,
    val name: String? = null,
)

fun PluginDto.host(): String = url.substringAfter("://").substringBefore('/')

fun PluginDto.title(): String = manifest?.name?.ifBlank { null } ?: name?.ifBlank { null } ?: host()

fun PluginDto.where(desktopName: (String) -> String?): String =
    desktop?.let { id -> desktopName(id)?.let { "On $it" } ?: "On a desktop" } ?: host()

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

private fun manifestAction(e: JsonElement?, manifestUrl: String): WebAction? =
    parseAction(e, manifestUrl)?.let { a ->
        WebAction(method = a.method, url = noSecrets(a.url), body = a.body?.let(::noSecrets))
    }

/** Builds a [Source.Web] from plugin manifest widget [pw] at [manifestUrl]. */
fun pluginWebSource(manifestUrl: String, pw: PluginWidget, existingOptions: Map<String, String> = emptyMap()): Source.Web {
    val resolvedUrl = pw.url?.let { resolveUrl(manifestUrl, noSecrets(it)) }.orEmpty()
    val headersText = pw.headers.takeIf { it.isNotEmpty() }
        ?.entries?.joinToString("\n") { noSecrets("${it.key}: ${it.value}") }
    val defaults = buildMap {
        for (o in pw.options) o.default?.takeUnless { it.startsWith("secret:") }?.let { put(o.key, noSecrets(it)) }
    }
    return Source.Web(
        url = resolvedUrl,
        key = pw.key?.takeIf { it.isNotBlank() },
        poll = pw.poll,
        headers = headersText,
        onPress = manifestAction(pw.onPress, manifestUrl),
        onRelease = manifestAction(pw.onRelease, manifestUrl),
        onValue = manifestAction(pw.onValue, manifestUrl),
        onIconPress = manifestAction(pw.onIconPress, manifestUrl),
        plugin = manifestUrl,
        pluginWidget = pw.id,
        options = defaults + existingOptions,
        defaultIcon = pw.icon,
        defaultConfirm = pw.confirm == true,
    )
}

/** Builds a [Source.Picture] from plugin manifest widget [pw] at [manifestUrl]. */
fun pluginPictureSource(manifestUrl: String, pw: PluginWidget, existingOptions: Map<String, String> = emptyMap()): Source.Picture {
    val resolvedUrl = pw.url?.let { resolveUrl(manifestUrl, noSecrets(it)) }.orEmpty()
    val headersText = pw.headers.takeIf { it.isNotEmpty() }
        ?.entries?.joinToString("\n") { noSecrets("${it.key}: ${it.value}") }
    val defaults = buildMap {
        for (o in pw.options) o.default?.takeUnless { it.startsWith("secret:") }?.let { put(o.key, noSecrets(it)) }
    }
    return Source.Picture(
        src = resolvedUrl,
        poll = pw.poll,
        headers = headersText,
        plugin = manifestUrl,
        pluginWidget = pw.id,
        options = defaults + existingOptions,
    )
}

/** Builds a new v2 [Widget] from plugin manifest entry [pw], or null if its view isn't known. */
fun pluginWidget(manifestUrl: String, pw: PluginWidget, id: Long = 0L, page: Int = 0): Widget? {
    val visual: Visual = when (pw.view.lowercase()) {
        "button" -> Visual.Button(pluginWebSource(manifestUrl, pw))
        "toggle" -> Visual.Toggle(pluginWebSource(manifestUrl, pw))
        "slider" -> Visual.Slider(pluginWebSource(manifestUrl, pw), style = SliderLook.TRACK)
        "progress" -> Visual.Meter(pluginWebSource(manifestUrl, pw))
        "text" -> Visual.Value(pluginWebSource(manifestUrl, pw))
        "picture", "image" -> Visual.Picture(pluginPictureSource(manifestUrl, pw))
        "drawing", "canvas" -> Visual.Drawing(pluginWebSource(manifestUrl, pw))
        else -> return null
    }
    return newWidget(
        visual = visual,
        id = id,
        page = page,
        w = pw.w ?: visual.defW,
        h = pw.h ?: visual.defH,
    )
}

/** Finds the plugin manifest entry for a [Source.Web] or [Source.Picture], if known. */
fun pluginEntry(source: Source?, plugins: List<PluginDto>): PluginWidget? {
    val (url, wid) = when (source) {
        is Source.Web -> (source.plugin ?: return null) to (source.pluginWidget ?: return null)
        is Source.Picture -> (source.plugin ?: return null) to (source.pluginWidget ?: return null)
        else -> return null
    }
    return plugins.find { it.url == url }?.manifest?.widgets?.find { it.id == wid }
}

/** Resolves a single [Source] against the latest loaded plugin manifests while preserving user option values. */
fun Source.withPlugin(plugins: List<PluginDto>): Source = when (this) {
    is Source.Web -> {
        val pUrl = plugin ?: return this
        val pw = pluginEntry(this, plugins) ?: return this
        val fresh = pluginWebSource(pUrl, pw, options)
        fresh.copy(min = min, max = max, step = step, unit = unit)
    }
    is Source.Picture -> {
        val pUrl = plugin ?: return this
        val pw = pluginEntry(this, plugins) ?: return this
        pluginPictureSource(pUrl, pw, options)
    }
    else -> this
}

/** Resolves all plugin sources inside [this] widget against the current manifests in [plugins]. */
fun Widget.withPlugin(plugins: List<PluginDto>): Widget {
    val v = when (visual) {
        is Visual.Button -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Toggle -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Slider -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Meter -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Value -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Media -> visual.copy(source = visual.source.withPlugin(plugins))
        is Visual.Picture -> (visual.source.withPlugin(plugins) as? Source.Picture)?.let { visual.copy(source = it) } ?: visual
        is Visual.Drawing -> (visual.source.withPlugin(plugins) as? Source.Web)?.let { visual.copy(source = it) } ?: visual
        is Visual.Stack -> visual.copy(items = visual.items.map { it.withPlugin(plugins) })
        is Visual.Clock, is Visual.Text, Visual.Icon -> visual
    }
    return if (v == visual) this else copy(visual = v)
}

private fun StackItem.withPlugin(plugins: List<PluginDto>): StackItem = when (this) {
    is StackItem.Slider -> copy(source = source.withPlugin(plugins))
    is StackItem.Button -> copy(source = source.withPlugin(plugins))
    is StackItem.Meter -> copy(source = source.withPlugin(plugins))
    is StackItem.Preset -> copy(target = target?.withPlugin(plugins))
    is StackItem.Group -> copy(items = items.map { it.withPlugin(plugins) })
}

private val SECRET_TEMPLATE = Regex("""\{secret:[^}]*\}""")

private fun noSecrets(s: String): String = s.replace(SECRET_TEMPLATE, "")

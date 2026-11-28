package dev.ryly.deck.ui.common

import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_unknown_glyph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import org.jetbrains.compose.resources.DrawableResource

// Icons by name. The deck bundles a set of Material Symbols (GLYPHS, the icon picker's); any other
// Material Symbols name a source sends is downloaded once from Iconify, cached on disk, and drawn
// the same way. A name Iconify doesn't have shows a question mark in a square.

/** An icon: bundled with the app, or a Material Symbols name that isn't (downloaded, or unknown). */
sealed interface Glyph {
    data class Bundled(val res: DrawableResource) : Glyph
    /** [fallback] shows while the icon downloads, or when it can't be downloaded right now (none: blank). */
    data class Named(val name: String, val fallback: DrawableResource?) : Glyph
}

val DrawableResource.glyph: Glyph get() = Glyph.Bundled(this)

/** A name as the deck stores it: "local-fire-department", "material-symbols:bolt-rounded" → "local_fire_department", "bolt". */
fun glyphKey(name: String): String =
    name.trim().lowercase().removePrefix("material-symbols:").replace('-', '_').removeSuffix("_rounded")

/** The icon for a source's name ([fallback] while a download is pending), or null for none. */
fun glyphOf(name: String?, fallback: DrawableResource?): Glyph? {
    val k = name?.let(::glyphKey)?.takeIf { it.isNotEmpty() } ?: return null
    return GLYPHS[k]?.glyph ?: Glyph.Named(k, fallback)
}

@Composable
fun Ico(g: Glyph, modifier: Modifier = Modifier, tint: Color = Color.Unspecified, size: Dp = 24.dp) {
    when (g) {
        is Glyph.Bundled -> Ico(g.res, modifier, tint, size)
        is Glyph.Named -> when (val s = DynamicIcons.state(g.name)) {
            is IconState.Loaded -> Icon(s.vector, null, modifier.size(size), if (tint == Color.Unspecified) LocalContentColor.current else tint)
            IconState.Missing -> Ico(Res.drawable.ic_unknown_glyph, modifier, tint, size)
            else -> g.fallback?.let { Ico(it, modifier, tint, size) } ?: Box(modifier.size(size))
        }
    }
}

sealed interface IconState {
    data object Loading : IconState
    data class Loaded(val vector: ImageVector) : IconState
    /** Iconify has no icon by this name. */
    data object Missing : IconState
    /** Couldn't ask (offline): tried again after a while. */
    data class Failed(val at: Long) : IconState
}

/**
 * Downloaded icons. Each app sets [cacheDir] at start (null: no downloads, every unknown name is
 * missing). Reading a state starts its download, so only icons something draws are fetched.
 */
object DynamicIcons {
    var cacheDir: String? = null

    private val states = mutableStateMapOf<String, IconState>()
    // On the main thread, so [loading] and [states] need no locks; the actuals do their IO elsewhere.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    fun state(name: String): IconState {
        val s = states[name]
        if (s != null && !(s is IconState.Failed && nowMs() - s.at > RETRY_MS)) return s
        val dir = cacheDir ?: return IconState.Missing
        // Not written while composing: the read above would see it change mid-frame.
        scope.launch { load(dir, name) }
        return s ?: IconState.Loading
    }

    private val loading = mutableSetOf<String>()

    private suspend fun load(dir: String, name: String) {
        if (!loading.add(name)) return
        try {
            val cached = readIconCache(dir, name)
            val body = cached ?: fetchIconText("$API?icons=${name.replace('_', '-')}-rounded,${name.replace('_', '-')}")?.let { iconifyBody(it, name) }
            when {
                body == null -> states[name] = IconState.Failed(nowMs())
                body.isEmpty() -> states[name] = IconState.Missing
                else -> {
                    val v = vectorOf(body)
                    states[name] = if (v != null) IconState.Loaded(v) else IconState.Missing
                    if (cached == null && v != null) writeIconCache(dir, name, body)
                }
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            states[name] = IconState.Failed(nowMs())
        } finally {
            loading.remove(name)
        }
    }

    private const val API = "https://api.iconify.design/material-symbols.json"
    private const val RETRY_MS = 60_000L
}

/**
 * The icon's SVG body (rounded variant first) from an Iconify answer; "" when Iconify has neither
 * name, null when the answer isn't one.
 */
internal fun iconifyBody(json: String, name: String): String? {
    val root = runCatching { Json.parseToJsonElement(json) as? JsonObject }.getOrNull() ?: return null
    val icons = root["icons"] as? JsonObject ?: JsonObject(emptyMap())
    val aliases = root["aliases"] as? JsonObject ?: JsonObject(emptyMap())
    val w = (root["width"] as? JsonPrimitive)?.doubleOrNull ?: 24.0
    val h = (root["height"] as? JsonPrimitive)?.doubleOrNull ?: 24.0
    fun body(id: String): String? {
        val icon = (icons[id] ?: ((aliases[id] as? JsonObject)?.get("parent") as? JsonPrimitive)?.contentOrNull?.let { icons[it] }) as? JsonObject
        return (icon?.get("body") as? JsonPrimitive)?.contentOrNull
    }
    val dashed = name.replace('_', '-')
    val b = body("$dashed-rounded") ?: body(dashed) ?: return ""
    // The viewport goes in front, so the cache holds everything needed to draw it.
    return "<svg $w $h>$b"
}

private val VIEWPORT = Regex("""^<svg ([\d.]+) ([\d.]+)>""")
private val PATH = Regex("""<path([^>]*)/>""")
private val D = Regex("""\sd="([^"]+)"""")
private val OTHER = Regex("""\s(d|fill)="[^"]*"""")

/** An icon body ("<svg w h>" then plain `<path d=…/>` elements) as a vector, or null if it has anything else. */
internal fun vectorOf(body: String): ImageVector? {
    val vp = VIEWPORT.find(body) ?: return null
    val paths = body.substring(vp.range.last + 1)
    val b = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp,
        viewportWidth = vp.groupValues[1].toFloat(), viewportHeight = vp.groupValues[2].toFloat(),
    )
    var any = false
    for (m in PATH.findAll(paths)) {
        val attrs = m.groupValues[1]
        val d = D.find(attrs)?.groupValues?.get(1) ?: return null
        val extra = OTHER.replace(attrs, "").trim()
        if (extra.isNotEmpty() && extra != "fill-rule=\"evenodd\"") return null
        b.addPath(
            pathData = runCatching { addPathNodes(d) }.getOrNull() ?: return null,
            pathFillType = if (extra.isNotEmpty()) PathFillType.EvenOdd else PathFillType.NonZero,
            fill = SolidColor(Color.White),
        )
        any = true
    }
    if (!any || PATH.replace(paths, "").isNotBlank()) return null
    return b.build()
}

/** GETs [url] as text; null on any failure. */
internal expect suspend fun fetchIconText(url: String): String?

internal expect suspend fun readIconCache(dir: String, name: String): String?

internal expect suspend fun writeIconCache(dir: String, name: String, body: String)

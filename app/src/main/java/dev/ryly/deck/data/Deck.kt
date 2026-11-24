package dev.ryly.deck.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

// The model and layout rules are in shared/core (data/Model.kt); this is the deck's storage.

fun Look.toJson(): JSONObject = JSONObject()
    .put("seed", seed).put("style", style).put("theme", theme.name).put("pureBlack", pureBlack)

fun lookFromJson(o: JSONObject, d: Look = Look()) = Look(
    seed = o.optInt("seed", d.seed),
    style = o.optString("style", d.style).takeIf { it in LOOK_STYLES } ?: d.style,
    theme = ThemeMode.entries.firstOrNull { it.name == o.optString("theme") } ?: d.theme,
    pureBlack = o.optBoolean("pureBlack", d.pureBlack),
)

class DeckStore(context: Context) {
    private val prefs = context.getSharedPreferences("deck", Context.MODE_PRIVATE)

    /** False for layouts saved before pages had their own settings (or no saved layout). */
    /** A layout was ever saved (false on a fresh install, which shows [DeckLayout.DEFAULT]). */
    fun hasLayout(): Boolean = prefs.contains("layout")

    fun hasPageInfo(): Boolean = runCatching { JSONObject(prefs.getString("layout", null)!!).has("pageInfo") }.getOrDefault(false)

    fun loadLayout(): DeckLayout = runCatching {
        val o = JSONObject(prefs.getString("layout", null) ?: return DeckLayout.DEFAULT)
        val info = o.optJSONArray("pageInfo")
        val pageInfo = if (info != null) {
            (0 until info.length()).map { i ->
                val p = info.getJSONObject(i)
                PageInfo(id = p.optLong("id").takeIf { it != 0L } ?: newPageId(), look = p.optJSONObject("look")?.let { lookFromJson(it) })
            }
        } else {
            List(o.getInt("pages").coerceAtLeast(1)) { PageInfo() }
        }
        val parkedArr = o.optJSONArray("parked")
        val now = System.currentTimeMillis()
        DeckLayout(
            pageInfo = pageInfo,
            cols = o.optInt("cols", 6),
            rows = o.optInt("rows", 3),
            widgets = widgets(o.getJSONArray("widgets")),
            parked = parkedArr?.let { widgets(it) }.orEmpty(),
            parkedAt = parkedArr?.let { a ->
                (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { it.optLong("id") to it.optLong("removedAt", now) } }.toMap()
            }.orEmpty(),
        ).pruned(now)
    }.getOrDefault(DeckLayout.DEFAULT)

    // One unreadable widget is dropped on its own, rather than failing the whole layout (which
    // would load the default one, and the next save would replace the user's layout with it).
    private fun widgets(arr: JSONArray) = (0 until arr.length()).mapNotNull { i -> runCatching { widget(arr.getJSONObject(i)) }.getOrNull() }

    private fun widget(w: JSONObject): Widget? {
        val type = runCatching { WidgetType.valueOf(w.getString("type")) }.getOrNull() ?: return null
        val opts = w.optJSONObject("opts")
        val widget = Widget(
            id = w.getLong("id"),
            type = type,
            page = w.getInt("page"),
            x = w.getInt("x"), y = w.getInt("y"),
            w = w.getInt("w"), h = w.getInt("h"),
            label = w.optString("label"),
            // "accent" is the pre-presets field name. An empty color is kept: web widgets use the endpoint's.
            color = if (w.has("color")) w.getString("color") else w.optString("accent", "primary").lowercase(),
            shape = w.optInt("shape").coerceIn(0, SHAPE_COUNT - 1),
            showLabel = w.optBoolean("showLabel"),
            opts = opts?.keys()?.asSequence()?.associateWith { opts.getString(it) }.orEmpty(),
        )
        // "clear" was a color; it's now the flat tone.
        return if (widget.color == "clear") {
            widget.copy(color = "white").let { if (type.toned) it.withOpt("tone", Tone.FLAT.key) else it }
        } else {
            widget
        }
    }

    private fun json(list: List<Widget>, removedAt: Map<Long, Long> = emptyMap()) = JSONArray().apply {
        list.forEach { w ->
            put(
                JSONObject()
                    .apply { removedAt[w.id]?.let { put("removedAt", it) } }
                    .put("id", w.id).put("type", w.type.name).put("page", w.page)
                    .put("x", w.x).put("y", w.y).put("w", w.w).put("h", w.h)
                    .put("label", w.label).put("color", w.color)
                    .put("shape", w.shape).put("showLabel", w.showLabel)
                    .put("opts", JSONObject(w.opts)),
            )
        }
    }

    fun saveLayout(l: DeckLayout) {
        val info = JSONArray().apply {
            l.pageInfo.forEach { p -> put(JSONObject().put("id", p.id).apply { p.look?.let { put("look", it.toJson()) } }) }
        }
        prefs.edit {
            putString(
                "layout",
                JSONObject()
                    .put("pages", l.pages).put("pageInfo", info)
                    .put("cols", l.cols).put("rows", l.rows)
                    .put("widgets", json(l.widgets)).put("parked", json(l.parked, l.parkedAt))
                    .toString(),
            )
        }
    }
}

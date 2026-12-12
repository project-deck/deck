package dev.ryly.deck.data

import android.content.Context
import androidx.core.content.edit
import dev.ryly.deck.protocol.DeckJson
import org.json.JSONObject

// The v2 model and layout rules live in shared/core (data/Model.kt); this is the deck's storage.
// Stored as typed JSON under "layout_v2" (leaving any legacy v1 "layout" untouched).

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

    fun hasLayout(): Boolean = prefs.contains(KEY_V2)

    fun hasPageInfo(): Boolean = prefs.contains(KEY_V2)

    fun loadLayout(): DeckLayout = runCatching {
        val raw = prefs.getString(KEY_V2, null) ?: return DeckLayout.DEFAULT
        DeckJson.decodeFromString(DeckLayout.serializer(), raw).pruned(System.currentTimeMillis())
    }.getOrDefault(DeckLayout.DEFAULT)

    fun saveLayout(l: DeckLayout) {
        val encoded = DeckJson.encodeToString(DeckLayout.serializer(), l)
        prefs.edit { putString(KEY_V2, encoded) }
    }

    private companion object {
        const val KEY_V2 = "layout_v2"
    }
}

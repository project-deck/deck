package dev.ryly.deck.link

import android.content.Context
import android.provider.Settings
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A paired desktop: its certificate fingerprint is pinned and [token] proves this deck to it. */
data class PairedPc(
    val id: String,
    val name: String,
    val fingerprint: String,
    val token: String,
    /** Last LAN address it was reached at (mDNS normally finds it again). */
    val host: String? = null,
    val port: Int,
)

/** Paired desktops and this deck's own identity, in shared prefs `pcs.xml`. */
class PcStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("pcs", Context.MODE_PRIVATE)

    val deviceId: String = prefs.getString("deviceId", null) ?: UUID.randomUUID().toString().also { id -> prefs.edit { putString("deviceId", id) } }

    val deviceName: String get() =
        runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: android.os.Build.MODEL.replace('_', ' ')

    fun load(): List<PairedPc> = runCatching {
        val a = JSONArray(prefs.getString("paired", "[]"))
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            PairedPc(
                id = o.getString("id"), name = o.getString("name"), fingerprint = o.getString("fp"), token = o.getString("token"),
                host = o.optString("host").ifBlank { null }, port = o.getInt("port"),
            )
        }
    }.getOrDefault(emptyList())

    fun save(list: List<PairedPc>) = prefs.edit {
        putString(
            "paired",
            JSONArray().apply {
                list.forEach { p ->
                    put(JSONObject().put("id", p.id).put("name", p.name).put("fp", p.fingerprint).put("token", p.token).put("host", p.host ?: "").put("port", p.port))
                }
            }.toString(),
        )
    }
}

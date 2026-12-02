package dev.ryly.deck.web

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Plugins: HTTP servers whose manifest lists widgets. Plugins added by address: the deck keeps the
 * URLs and fetches the manifests, since it's the deck that talks to them. Installed plugins run on a
 * desktop, which sends their manifests ([all] includes them); desktops get the list to offer the widgets in
 * Add widget. Each plugin's last manifest is kept, and plugin widgets are built from it
 * (withPlugin), so a plugin's changes reach widgets already added. A widget also keeps a copy of
 * what it needs in its opts, for when no manifest has ever loaded.
 */
class PluginRegistry(
    context: Context,
    private val scope: CoroutineScope,
    private val http: OkHttpClient,
    /** Plugins installed on paired desktops (Compose state, so [all] follows them). */
    private val installed: () -> List<PluginDto> = { emptyList() },
) {
    private val store = PluginStore(context)

    /** Every plugin added by address, with its last manifest (kept from before when it can't be fetched) or why it couldn't load. */
    var plugins by mutableStateOf(store.load().map { url -> PluginDto(url, store.manifest(url)?.let(::decode)) }); private set

    /** Plugins added by address, then those installed on desktops: everything widgets can come from. */
    val all: List<PluginDto> get() = plugins + installed()

    /** URLs being fetched right now (Add plugin waits on these). */
    var loading by mutableStateOf<Set<String>>(emptySet()); private set

    private var loadedAt = 0L

    fun refresh() {
        loadedAt = System.currentTimeMillis()
        plugins.forEach { load(it.url) }
    }

    /** Fetches the manifests again if it's been a minute since the last time (when Deck mode opens). */
    fun refreshIfOld() {
        if (System.currentTimeMillis() - loadedAt > REFRESH_MS) refresh()
    }

    fun add(url: String) {
        val u = url.trim().takeIf { isHttp(it) } ?: return
        if (plugins.none { it.url == u }) {
            plugins = plugins + PluginDto(u)
            store.save(plugins.map { it.url })
        }
        load(u)
    }

    fun remove(url: String) {
        plugins = plugins.filter { it.url != url }
        store.save(plugins.map { it.url })
    }

    private fun load(url: String) {
        // Nothing is written until the coroutine runs: this is called while the view model is created.
        scope.launch {
            loading = loading + url
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val text = readLimited(resp, MAX_MANIFEST).decodeToString()
                        decode(text)?.let { it to text } ?: throw IOException("Not a plugin manifest")
                    }
                }
            }
            loading = loading - url
            // Removed meanwhile.
            if (plugins.none { it.url == url }) return@launch
            r.onSuccess { (m, text) -> store.saveManifest(url, text) }
            val dto = r.fold(
                { (m, _) -> PluginDto(url, m) },
                // The last manifest stays in use, so its widgets keep working while it's unreachable.
                { e -> PluginDto(url, plugins.find { it.url == url }?.manifest, e.message ?: e::class.simpleName) },
            )
            plugins = plugins.map { if (it.url == url) dto else it }
        }
    }

    private fun decode(text: String): PluginManifest? =
        runCatching { WebJson.decodeFromString(PluginManifest.serializer(), text) }.getOrNull()

    private companion object {
        const val MAX_MANIFEST = 512 * 1024
        const val REFRESH_MS = 60_000L
    }
}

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
 * Plugins: HTTP servers whose manifest lists widgets (docs/widgets.md). The deck keeps the URLs and
 * fetches the manifests, since it's the deck that talks to them; desktops get the list to offer the
 * widgets in Add widget. Adding a widget copies what it needs into its opts, so widgets keep
 * working when a manifest can't be fetched.
 */
class PluginRegistry(context: Context, private val scope: CoroutineScope, private val http: OkHttpClient) {
    private val store = PluginStore(context)

    /** Every added plugin; manifest null until fetched (or with an error). Starts without manifests. */
    var plugins by mutableStateOf(store.load().map { PluginDto(it) }); private set

    fun refresh() = plugins.forEach { load(it.url) }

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
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        if (resp.body.contentLength() > MAX_MANIFEST) throw IOException("Too big")
                        WebJson.decodeFromString(PluginManifest.serializer(), resp.body.string().take(MAX_MANIFEST))
                    }
                }
            }
            val dto = PluginDto(url, r.getOrNull(), r.exceptionOrNull()?.let { it.message ?: it::class.simpleName })
            plugins = plugins.map { if (it.url == url) dto else it }
        }
    }

    private companion object {
        const val MAX_MANIFEST = 512 * 1024
    }
}

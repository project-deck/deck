package dev.ryly.deck.web

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.ui.common.WidgetAction
import dev.ryly.deck.ui.common.webValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Runs the deck's web widgets and pictures (docs/widgets.md): fetches their state (polling, or
 * pushed over SSE or a WebSocket), sends their actions, and loads picture images. Everything here
 * is best effort: a source that can't be reached dims its widget and is retried with backoff.
 *
 * State lives in Compose maps written on the main thread. Nothing is written while constructing
 * (the view model may be created inside a composition).
 */
class WebSources(context: Context, private val scope: CoroutineScope, private val secrets: SecretStore, private val images: ImageStore) {
    /** What each web widget's endpoint last said, times already absolute. */
    val views = mutableStateMapOf<Long, ViewState>()
    /** Web widgets whose source can't be reached right now. */
    val offline = mutableStateMapOf<Long, Boolean>()
    /** Widgets whose last action failed, with when (they flash). */
    val failed = mutableStateMapOf<Long, Long>()
    /** Picture widgets' images, and the small copies the desktop editor previews. */
    val pictures = mutableStateMapOf<Long, ImageBitmap>()
    val thumbs = mutableStateMapOf<Long, String>()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    /**
     * State fetches, which may turn out to be SSE streams: no call timeout, and a read timeout long
     * enough for a stream that sends a comment line now and then (docs/widgets.md asks for one
     * every 30 s). WebSockets also ping.
     */
    private val streaming = http.newBuilder().readTimeout(90, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).pingInterval(30, TimeUnit.SECONDS).build()

    /** Home Assistant: widgets with an entity or template get their state from it instead of a URL. */
    val ha = HaClient(context, scope, http, streaming, secrets, views, offline, failed)

    /** [kick] carries [FETCH] (fetch now) or [RESCHEDULE] (the state changed, work out the next fetch again). */
    private class Runner(val key: List<String?>, val job: Job, val kick: Channel<Boolean>)

    private val runners = mutableMapOf<Long, Runner>()
    /** The stored image each picture shows, so waking the deck doesn't decode it again. */
    private val shownFile = mutableMapOf<Long, String>()
    /** The last JSON from each endpoint, so pushed patches merge into it. */
    private val raw = mutableMapOf<Long, JsonObject>()
    private var widgets: Map<Long, Widget> = emptyMap()
    private var active = false
    private var released = false

    // --- lifecycle ------------------------------------------------------------------------------

    /** The widgets on the deck changed: start, restart (config changed) or stop their runners. */
    fun sync(list: List<Widget>) {
        val mine = list.filter { it.type.web || it.type == WidgetType.PICTURE }
        widgets = mine.associateBy { it.id }
        // Forget widgets that are gone.
        (runners.keys - widgets.keys).forEach { stop(it) }
        (views.keys + pictures.keys + offline.keys + failed.keys - widgets.keys).forEach(::forget)
        ha.sync(mine.filter { it.isHa })
        if (active) mine.forEach(::ensure)
    }

    /** Off while the app is in the background or the deck screen is blanked; on again fetches at once. */
    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (on) widgets.values.forEach(::ensure) else runners.keys.toList().forEach(::stop)
    }

    /** Fetch [id]'s state now (after an action, or asked by the editor). */
    fun refresh(id: Long) {
        runners[id]?.kick?.trySend(FETCH)
    }

    /** [id]'s state came from elsewhere (an action's answer): its refreshAt may have changed. */
    private fun reschedule(id: Long) {
        runners[id]?.kick?.trySend(RESCHEDULE)
    }

    private fun forget(id: Long) {
        views.remove(id); offline.remove(id); failed.remove(id); pictures.remove(id); thumbs.remove(id); raw.remove(id); shownFile.remove(id)
    }

    /**
     * Frees the pictures' images while Deck is in the background; [restorePictures] loads them
     * again (and they fade in) when it's back. The desktop previews ([thumbs]) are small and stay.
     */
    fun releasePictures() {
        pictures.clear()
        shownFile.clear()
        released = true
    }

    /**
     * Deck is on screen again: pictures freed by [releasePictures] load again. Their runners may
     * have kept running (a desktop's window kept Deck mode live), waiting for their next refresh.
     */
    fun restorePictures() {
        if (!released) return
        released = false
        widgets.values.filter { it.type == WidgetType.PICTURE && it.id !in pictures }.forEach { refresh(it.id) }
    }

    private fun stop(id: Long) {
        runners.remove(id)?.job?.cancel()
    }

    /** What makes a runner start over when it changes. */
    private fun keyOf(w: Widget): List<String?> =
        listOf(w.type.name, w.opt("url"), w.opt("src"), w.opt("poll"), w.opt("headers")) + w.opts.filterKeys { it.startsWith("o.") }.toSortedMap().map { "${it.key}=${it.value}" }

    private fun ensure(w: Widget) {
        // Home Assistant widgets are HaClient's.
        if (w.isHa) { stop(w.id); return }
        val key = keyOf(w)
        val r = runners[w.id]
        if (r != null && r.key == key && r.job.isActive) return
        r?.job?.cancel()
        val kick = Channel<Boolean>(16)
        val job = scope.launch {
            if (w.type == WidgetType.PICTURE) runPicture(w.id, kick) else runWeb(w.id, kick)
        }
        runners[w.id] = Runner(key, job, kick)
    }

    // --- templates ------------------------------------------------------------------------------

    /**
     * Template values for [w]: {value}/{fraction}/{on} from [vars], plugin options, and secrets
     * (only when [trusted]: in what the user configured, never in what an endpoint sent).
     */
    private fun resolver(w: Widget, trusted: Boolean, vars: Map<String, String> = emptyMap()): (String) -> String? = { name ->
        when {
            name in vars -> vars[name]
            name.startsWith("secret:") -> if (trusted) secrets.get(name.removePrefix("secret:")) else null
            else -> w.options[name]?.let { v ->
                // Plugin options of type secret hold "secret:<name>".
                if (v.startsWith("secret:")) (if (trusted) secrets.get(v.removePrefix("secret:")) else null) else v
            }
        }
    }

    private fun stateUrl(w: Widget, template: String? = w.stateUrl): String? = template?.let { expand(it, encode = true, resolver(w, trusted = true)) }

    private fun configuredHeaders(w: Widget): Map<String, String> =
        parseHeaders(w.opt("headers")).mapValues { (_, v) -> expand(v, encode = false, resolver(w, trusted = true)) }

    private fun Request.Builder.headers(h: Map<String, String>) = apply { h.forEach { (k, v) -> runCatching { header(k, v) } } }

    // --- web widgets ----------------------------------------------------------------------------

    private suspend fun runWeb(id: Long, kick: Channel<Boolean>) {
        var backoff = MIN_BACKOFF
        while (true) {
            val w = widgets[id] ?: return
            val url = stateUrl(w)
            if (url == null) {
                // A plain button: nothing to fetch. Wait for a config change (which restarts this).
                offline.remove(id)
                kick.receive()
                continue
            }
            // Streams reconnect soon after they end; polled states go by refreshAt, else the poll setting.
            var retry: Long? = null
            var stream = false
            val started = System.currentTimeMillis()
            try {
                when {
                    isWebSocket(url) -> { socket(w, url); stream = true }
                    isHttp(url) -> stream = fetch(w, url)
                    else -> { offline[id] = true; kick.receive(); continue }
                }
                // A stream that keeps closing right away backs off like an error.
                if (stream && System.currentTimeMillis() - started < 10_000) {
                    retry = backoff
                    backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
                } else {
                    backoff = MIN_BACKOFF
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "widget $id: ${e.message}")
                offline[id] = true
                retry = backoff
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
            }
            while (true) {
                val wait = retry ?: if (stream) 1000L else nextFetch(id, w)
                if (withTimeoutOrNull(wait ?: Long.MAX_VALUE) { kick.receive() } != RESCHEDULE) break
            }
        }
    }

    /** Milliseconds until [id]'s next fetch: its refreshAt, else its poll setting, else never (null). */
    private fun nextFetch(id: Long, w: Widget): Long? =
        views[id]?.refreshAt?.let { (it - System.currentTimeMillis()).coerceAtLeast(MIN_POLL) }
            ?: parseDuration(w.opt("poll"))?.coerceAtLeast(MIN_POLL)

    /**
     * One GET of the state. JSON replaces the state; an SSE stream (text/event-stream) is read until
     * it ends, each event merged in. Returns true if it was a stream.
     */
    private suspend fun fetch(w: Widget, url: String): Boolean = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).headers(configuredHeaders(w)).header("Accept", "application/json, text/event-stream").build()
        val call = streaming.newCall(req)
        // A stream blocks in a read that cancelling doesn't stop: close the call when the runner stops.
        val watch = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val type = resp.body.contentType()
                if (type?.type == "text" && type.subtype == "event-stream") {
                    readSse(w.id, resp)
                    true
                } else {
                    // Any other content type is read as JSON (plenty of servers say text/plain).
                    val text = readLimited(resp, MAX_JSON_BYTES).decodeToString()
                    val obj = Json.parseToJsonElement(text) as? JsonObject ?: throw IOException("Not a JSON object")
                    withContext(Dispatchers.Main) { apply(w.id, obj, merge = false) }
                    false
                }
            }
        } finally {
            watch.cancel()
        }
    }

    /** Server-sent events: each event's data is a JSON patch. */
    private suspend fun readSse(id: Long, resp: Response) {
        val src = resp.body.source()
        val data = StringBuilder()
        withContext(Dispatchers.Main) { offline.remove(id) }
        while (true) {
            val line = src.readUtf8Line() ?: break
            when {
                line.isEmpty() -> {
                    if (data.isNotEmpty()) {
                        val obj = runCatching { Json.parseToJsonElement(data.toString()) as? JsonObject }.getOrNull()
                        data.clear()
                        if (obj != null) withContext(Dispatchers.Main) { apply(id, obj, merge = true) }
                    }
                }
                line.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(line.removePrefix("data:").removePrefix(" ")) }
                else -> {} // comments, event names, ids and retry hints aren't needed
            }
            if (data.length > MAX_JSON_BYTES) throw IOException("Event too big")
        }
    }

    /** A WebSocket: each text message is a JSON patch. Returns when it closes. */
    private suspend fun socket(w: Widget, url: String) {
        val closed = CompletableDeferred<Throwable?>()
        val ws = streaming.newWebSocket(
            Request.Builder().url(url).headers(configuredHeaders(w)).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { scope.launch { offline.remove(w.id) } }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.length > MAX_JSON_BYTES) return
                    val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
                    scope.launch { apply(w.id, obj, merge = true) }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); closed.complete(null) }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(null) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(t) }
            },
        )
        try {
            closed.await()?.let { throw IOException(it.message ?: "WebSocket failed", it) }
        } finally {
            ws.cancel()
        }
    }

    /** A new state (or, with [merge], a patch) from [id]'s endpoint. Main thread. */
    private fun apply(id: Long, obj: JsonObject, merge: Boolean) {
        if (id !in widgets) return
        val m = mergeJson(if (merge) raw[id] else null, normalizeTimes(obj, System.currentTimeMillis()))
        raw[id] = m
        views[id] = decodeViewState(m)
        offline.remove(id)
    }

    // --- actions --------------------------------------------------------------------------------

    private val inflight = mutableSetOf<Long>()
    private val pendingValue = mutableMapOf<Long, Float>()

    /** Handles a tap, toggle or value change. False if the widget has nothing to do (not set up yet). */
    fun act(w: Widget, a: WidgetAction): Boolean {
        if (w.isHa) return ha.act(w, a)
        val v = views[w.id]
        return when (a) {
            WidgetAction.Press -> run(w, action(w, "press"), emptyMap())
            WidgetAction.Toggle -> {
                val on = !(v?.on ?: false)
                val act = action(w, "press") ?: return false
                views[w.id] = (v ?: ViewState()).copy(on = on) // optimistic
                run(w, act, mapOf("on" to on.toString()))
            }
            is WidgetAction.Level -> {
                val act = action(w, "value") ?: return false
                views[w.id] = (v ?: ViewState()).copy(value = webValue(w, v, a.value)) // optimistic
                // One request at a time per widget; the latest value wins.
                if (w.id in inflight) { pendingValue[w.id] = a.value; return true }
                sendValue(w, a.value)
                true
            }
            else -> false
        }
    }

    private fun sendValue(w: Widget, f: Float) {
        val act = action(w, "value") ?: return
        val value = webValue(w, views[w.id], f)
        inflight += w.id
        run(w, act, mapOf("value" to formatNumber(value), "fraction" to formatNumber(f.toDouble()))) {
            inflight -= w.id
            pendingValue.remove(w.id)?.let { sendValue(widgets[w.id] ?: w, it) }
        }
    }

    /** The user's configured action, else the one the endpoint sent. */
    private fun action(w: Widget, prefix: String): HttpAction? {
        w.configuredAction(prefix)?.let { return it }
        val v = views[w.id] ?: return null
        return parseAction(if (prefix == "press") v.onPress else v.onValue, stateUrl(w))
    }

    private fun run(w: Widget, act: HttpAction?, vars: Map<String, String>, done: () -> Unit = {}): Boolean {
        act ?: return false
        val r = resolver(w, act.trusted, vars)
        val url = expand(act.url, encode = true, r)
        val body = act.body?.let { expand(it, encode = false, r) }
        // The user's headers go with their own actions, and with the endpoint's only on its own origin.
        val state = stateUrl(w)
        val headers = (if (act.trusted || (state != null && originOf(url) == originOf(state))) configuredHeaders(w) else emptyMap()) +
            act.headers.mapValues { (_, v) -> expand(v, encode = false, r) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val media = (if (body?.trimStart()?.startsWith("{") == true || body?.trimStart()?.startsWith("[") == true) "application/json" else "text/plain").toMediaType()
                    val reqBody = if (act.method == "GET") null else (body ?: "").toRequestBody(media)
                    val req = Request.Builder().url(url).headers(headers).method(act.method, reqBody).build()
                    http.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val json = resp.body.contentType()?.subtype?.contains("json") == true
                        if (json) Json.parseToJsonElement(readLimited(resp, MAX_JSON_BYTES).decodeToString()) as? JsonObject else null
                    }
                }
            }
            result.onSuccess { obj ->
                // An action's JSON answer is the widget's new state; otherwise fetch it again.
                if (obj != null) { apply(w.id, obj, merge = false); reschedule(w.id) } else refresh(w.id)
            }.onFailure {
                Log.w(TAG, "action on ${w.id}: ${it.message}")
                failed[w.id] = System.currentTimeMillis()
                refresh(w.id)
            }
            done()
        }
        return true
    }

    // --- pictures -------------------------------------------------------------------------------

    private suspend fun runPicture(id: Long, kick: Channel<Boolean>) {
        var backoff = MIN_BACKOFF
        while (true) {
            val w = widgets[id] ?: return
            val src = w.opt("src")?.trim().orEmpty()
            var next: Long? = null
            try {
                when {
                    src.startsWith("file:") -> if (shownFile[id] != src || id !in pictures) {
                        val f = images.file(src) ?: throw IOException("Missing image")
                        show(id, withContext(Dispatchers.IO) { f.readBytes() })
                        shownFile[id] = src
                    }
                    isHttp(src) -> {
                        shownFile.remove(id)
                        val url = stateUrl(w, src)!!
                        next = loadPicture(w, url)
                        backoff = MIN_BACKOFF
                    }
                    else -> { pictures.remove(id); thumbs.remove(id); shownFile.remove(id) }
                }
                offline.remove(id)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                Log.w(TAG, "picture $id: ${e.message}")
                offline[id] = true
                next = backoff
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
            }
            withTimeoutOrNull(next ?: Long.MAX_VALUE) { kick.receive() }
        }
    }

    /** An image URL, or a JSON endpoint whose `image` is one. Returns when to load it again. */
    private suspend fun loadPicture(w: Widget, url: String): Long? {
        val headers = configuredHeaders(w)
        val (bytes, view) = withContext(Dispatchers.IO) {
            http.newCall(Request.Builder().url(url).headers(headers).build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                val type = resp.body.contentType()
                if (type?.subtype?.contains("json") == true) {
                    val obj = Json.parseToJsonElement(readLimited(resp, MAX_JSON_BYTES).decodeToString()) as? JsonObject ?: throw IOException("Not a JSON object")
                    null to parseViewState(obj, System.currentTimeMillis())
                } else {
                    readLimited(resp, ImageStore.MAX_IMAGE_BYTES) to null
                }
            }
        }
        val img = bytes ?: run {
            val imageUrl = view?.image?.let { resolveUrl(url, it) } ?: throw IOException("No image")
            withContext(Dispatchers.IO) {
                // The user's headers only go to the endpoint's own origin.
                val h = if (originOf(imageUrl) == originOf(url)) headers else emptyMap()
                http.newCall(Request.Builder().url(imageUrl).headers(h).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    readLimited(resp, ImageStore.MAX_IMAGE_BYTES)
                }
            }
        }
        show(w.id, img)
        val poll = parseDuration(w.opt("poll"))?.coerceAtLeast(MIN_POLL)
        return view?.refreshAt?.let { (it - System.currentTimeMillis()).coerceAtLeast(MIN_POLL) } ?: poll
    }

    private suspend fun show(id: Long, bytes: ByteArray) {
        val (bmp, thumb) = withContext(Dispatchers.Default) {
            val b = ImageStore.decode(bytes) ?: throw IOException("Not an image")
            b to ImageStore.thumbnail(b)
        }
        pictures[id] = bmp.asImageBitmap()
        thumbs[id] = thumb
    }

    private companion object {
        const val TAG = "DeckWeb"
        const val FETCH = true
        const val RESCHEDULE = false
        const val MIN_POLL = 1000L
        const val MIN_BACKOFF = 2000L
        const val MAX_BACKOFF = 5 * 60_000L
        const val MAX_JSON_BYTES = 1024 * 1024
    }
}

/** [resp]'s body. Throws "Too big" past [limit] bytes, without reading more than that. */
internal fun readLimited(resp: Response, limit: Int): ByteArray {
    val len = resp.body.contentLength()
    if (len > limit) throw IOException("Too big")
    val src = resp.body.source()
    if (!src.request(limit.toLong() + 1)) return src.readByteArray()
    throw IOException("Too big")
}

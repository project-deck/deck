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
import dev.ryly.deck.protocol.RELAY_DECK_HEADER
import dev.ryly.deck.protocol.RELAY_PATH
import dev.ryly.deck.protocol.RELAY_TOKEN_HEADER
import dev.ryly.deck.protocol.RELAY_WS_PATH
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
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
 * Runs the deck's web widgets and pictures: fetches their state (polling, or pushed over SSE or a
 * WebSocket), sends their actions, and loads picture images. Everything here is best effort: a
 * source that can't be reached dims its widgets and is retried with backoff.
 *
 * Widgets with the same state URL and headers share one **feed**: one request (or stream) for all
 * of them, each taking its part of the answer by its `key` (the whole answer without one).
 *
 * Installed plugins' URLs (`desktop://`, see WebConfig.kt) go through their desktop's relay, over
 * the same address and pinned certificate as its connection. Secrets are never expanded into them:
 * they'd reach the desktop.
 *
 * State lives in Compose maps written on the main thread. Nothing is written while constructing
 * (the view model may be created inside a composition).
 */
class WebSources(
    context: Context,
    private val scope: CoroutineScope,
    private val secrets: SecretStore,
    private val images: ImageStore,
    /** A paired desktop's plugin relay, for installed plugins' `desktop://` URLs; null while it's offline. */
    private val relay: (String) -> dev.ryly.deck.link.RelayConn? = { null },
) {
    /** What each web widget's source last said, times already absolute. */
    val views = mutableStateMapOf<Long, ViewState>()
    /** Web widgets whose source can't be reached right now (or answers with an error). */
    val offline = mutableStateMapOf<Long, Boolean>()
    /** What was wrong with each widget's last answer (an error, fields left out): its warning icon. */
    val problems = mutableStateMapOf<Long, List<String>>()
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
     * enough for a stream that sends a comment line at least every 30 s. WebSockets also ping.
     */
    private val streaming = http.newBuilder().readTimeout(90, TimeUnit.SECONDS).callTimeout(0, TimeUnit.SECONDS).pingInterval(30, TimeUnit.SECONDS).build()

    /** Values of progress widgets drawn as graphs, when their source sends no history. */
    private val recorder = Recorder()

    /** Home Assistant: widgets with an entity or template get their state from it instead of a URL. */
    val ha = HaClient(context, scope, http, streaming, secrets, views, offline, failed, problems, recorder)

    /** Where state comes from: the expanded URL and headers. Widgets with the same one share a feed. */
    private data class FeedKey(val url: String, val headers: Map<String, String>)

    /** [kick] carries [FETCH] (fetch now) or [RESCHEDULE] (a state changed, work out the next fetch again). */
    private class Feed(val job: Job, val kick: Channel<Boolean>) {
        /** The last answer, with pushed patches merged in; times already absolute. */
        var doc: JsonObject? = null
    }

    private val feeds = mutableMapOf<FeedKey, Feed>()
    /** Each fetching widget's feed, and the key it reads from it. */
    private val feedOf = mutableMapOf<Long, Pair<FeedKey, String?>>()
    /** The stored image each picture shows, so waking the deck doesn't decode it again. */
    private val shownFile = mutableMapOf<Long, String>()
    /** The image URL each picture last loaded, so an answer that doesn't change it doesn't load it again… */
    private val shownImage = mutableMapOf<Long, String>()
    /** …until its own refresh comes (its part's refreshAt, or its poll setting), e.g. a snapshot. */
    private val imageDue = mutableMapOf<Long, Long>()
    private var widgets: Map<Long, Widget> = emptyMap()
    private var active = false
    private var released = false

    // --- lifecycle ------------------------------------------------------------------------------

    /** The widgets on the deck changed: group them into feeds again, starting and stopping what changed. */
    fun sync(list: List<Widget>) {
        val mine = list.filter { it.type.web || it.type == WidgetType.PICTURE }
        widgets = mine.associateBy { it.id }
        // Forget widgets that are gone.
        (views.keys + pictures.keys + offline.keys + failed.keys + problems.keys - widgets.keys).forEach(::forget)
        recorder.retain(widgets.keys)
        ha.sync(mine.filter { it.isHa })
        regroup()
    }

    /** Off while the app is in the background or the deck screen is blanked; on again fetches at once. */
    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (!on) { feeds.values.forEach { it.job.cancel() }; feeds.clear() }
        regroup()
    }

    /** Fetch [id]'s state now (after an action, or asked by the editor). */
    fun refresh(id: Long) {
        feedOf[id]?.let { feeds[it.first] }?.kick?.trySend(FETCH)
    }

    /** [id]'s state came from elsewhere (an action's answer): its refreshAt may have changed. */
    private fun reschedule(id: Long) {
        feedOf[id]?.let { feeds[it.first] }?.kick?.trySend(RESCHEDULE)
    }

    private fun forget(id: Long) {
        views.remove(id); offline.remove(id); problems.remove(id); failed.remove(id); pictures.remove(id); thumbs.remove(id)
        shownFile.remove(id); shownImage.remove(id); imageDue.remove(id); feedOf.remove(id)
    }

    /**
     * Frees the pictures' images while Deck is in the background; [restorePictures] loads them
     * again (and they fade in) when it's back. The desktop previews ([thumbs]) are small and stay.
     */
    fun releasePictures() {
        pictures.clear()
        shownFile.clear()
        shownImage.clear()
        imageDue.clear()
        released = true
    }

    /**
     * Deck is on screen again: pictures freed by [releasePictures] load again. Their feeds may have
     * kept running (a desktop's window kept Deck mode live), waiting for their next refresh.
     */
    fun restorePictures() {
        if (!released) return
        released = false
        regroup()
        widgets.values.filter { it.type == WidgetType.PICTURE && it.id !in pictures }.forEach { refresh(it.id) }
    }

    /** Works out each widget's feed, starts the feeds that are new and stops those nobody reads. */
    private fun regroup() {
        val was = feedOf.toMap()
        feedOf.clear()
        for (w in widgets.values) {
            if (w.isHa) continue
            val src = w.opt("src")?.trim().orEmpty()
            when {
                w.type == WidgetType.PICTURE && src.startsWith("file:") -> showFile(w, src)
                else -> {
                    val key = feedKey(w)
                    if (key != null) feedOf[w.id] = key to w.opt("key")?.takeIf { it.isNotBlank() }
                    else if (w.type == WidgetType.PICTURE) { pictures.remove(w.id); thumbs.remove(w.id); offline.remove(w.id); problems.remove(w.id) }
                    // A plain button: nothing to fetch, and nothing to dim.
                    else { offline.remove(w.id); problems.remove(w.id) }
                }
            }
        }
        if (!active) return
        val wanted = feedOf.values.map { it.first }.toSet()
        (feeds.keys - wanted).forEach { feeds.remove(it)?.job?.cancel() }
        for (key in wanted) {
            val feed = feeds[key]
            if (feed == null) {
                val kick = Channel<Boolean>(16)
                val job = scope.launch { runFeed(key, kick) }
                feeds[key] = Feed(job, kick)
            } else {
                // Widgets that joined, or now read another part: show what the feed already has.
                val doc = feed.doc
                if (doc != null) feedOf.filter { it.value.first == key && was[it.key] != it.value }.keys
                    .mapNotNull { showPart(it, doc, emptyMap(), load = true) }
                    .forEach { (id, url) -> scope.launch { runCatching { loadImage(id, url) } } }
                // A refresh setting may have changed.
                feed.kick.trySend(RESCHEDULE)
            }
        }
    }

    private fun members(key: FeedKey): List<Long> = feedOf.filterValues { it.first == key }.keys.toList()

    private fun feedKey(w: Widget): FeedKey? {
        val template = (if (w.type == WidgetType.PICTURE) w.opt("src") else w.stateUrl)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return FeedKey(stateUrl(w, template)!!, configuredHeaders(w))
    }

    private fun showFile(w: Widget, src: String) {
        if (shownFile[w.id] == src && w.id in pictures) return
        shownFile[w.id] = src
        scope.launch {
            try {
                val f = images.file(src) ?: throw IOException("Missing image")
                show(w.id, withContext(Dispatchers.IO) { f.readBytes() })
                offline.remove(w.id); problems.remove(w.id)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                shownFile.remove(w.id)
                offline[w.id] = true
            }
        }
    }

    // --- templates ------------------------------------------------------------------------------

    /**
     * Template values for [w]: {value}/{fraction}/{on} from [vars], plugin options, and secrets
     * (only when [trusted]: in what the user configured, never in what an endpoint sent).
     */
    private fun resolver(w: Widget, trusted: Boolean, vars: Map<String, String> = emptyMap()): (String) -> String? = { name ->
        when {
            name in vars -> vars[name]
            name.startsWith("secret:") -> if (trusted && !relayed(w)) secrets.get(name.removePrefix("secret:")) else null
            else -> w.options[name]?.let { v ->
                // Plugin options of type secret hold "secret:<name>".
                if (v.startsWith("secret:")) (if (trusted && !relayed(w)) secrets.get(v.removePrefix("secret:")) else null) else v
            }
        }
    }

    private fun stateUrl(w: Widget, template: String? = w.stateUrl): String? = template?.let { expand(it, encode = true, resolver(w, trusted = true)) }

    /** The user's headers for [w]; [secrets] false leaves `{secret:…}` unexpanded (a request that goes through a desktop). */
    private fun configuredHeaders(w: Widget, secrets: Boolean = true): Map<String, String> =
        parseHeaders(w.opt("headers")).mapValues { (_, v) -> expand(v, encode = false, resolver(w, trusted = secrets)) }

    private fun Request.Builder.headers(h: Map<String, String>) = apply { h.forEach { (k, v) -> runCatching { header(k, v) } } }

    /**
     * Whether [w]'s source is an installed plugin, reached through a desktop (no secrets go there).
     * Judged on its URL as it will be sent (options filled in, never secrets), not its template.
     */
    private fun relayed(w: Widget): Boolean {
        val template = (if (w.type == WidgetType.PICTURE) w.opt("src") else w.stateUrl) ?: return false
        return isRelayed(expand(template, encode = true, resolver(w, trusted = false)))
    }

    // --- relay ----------------------------------------------------------------------------------

    /** Where a request for a URL really goes: an installed plugin's through its desktop, the rest as it is. */
    private class Route(val url: String, val client: OkHttpClient, val headers: Map<String, String> = emptyMap())

    private val relayClients = mutableMapOf<Pair<String, OkHttpClient>, OkHttpClient>()

    /** [url] routed with [base]'s settings. Throws when it's an installed plugin's and its desktop is offline. */
    private fun route(url: String, base: OkHttpClient): Route {
        val t = parseRelay(url) ?: return Route(url, base)
        val r = relay(t.pcId) ?: throw IOException("Its desktop is offline")
        val client = synchronized(relayClients) {
            relayClients.getOrPut(r.fingerprint to base) {
                base.newBuilder().sslSocketFactory(r.ssl, r.trust).hostnameVerifier { _, _ -> true }.build()
            }
        }
        val prefix = if (t.ws) "wss://${r.hostPort}$RELAY_WS_PATH" else "https://${r.hostPort}$RELAY_PATH"
        return Route("$prefix/${t.plugin}${t.path}", client, mapOf(RELAY_DECK_HEADER to r.deckId, RELAY_TOKEN_HEADER to r.token))
    }

    private fun isStream(url: String) = isWebSocket(url) || parseRelay(url)?.ws == true
    private fun isFetched(url: String) = isHttp(url) || parseRelay(url)?.ws == false

    // --- feeds ----------------------------------------------------------------------------------

    /** The source answered, but not with something usable: shown as a problem on its widgets. */
    private class BadAnswer(message: String) : IOException(message)

    private suspend fun runFeed(key: FeedKey, kick: Channel<Boolean>) {
        var backoff = MIN_BACKOFF
        while (true) {
            val feed = feeds[key] ?: return
            if (members(key).isEmpty()) return
            // Streams reconnect soon after they end; polled states go by refreshAt, else the poll setting.
            var retry: Long? = null
            var stream = false
            val started = System.currentTimeMillis()
            try {
                when {
                    isStream(key.url) -> { socket(key, feed); stream = true }
                    isFetched(key.url) -> when (fetch(key, feed)) {
                        Fetched.STREAM -> stream = true
                        // The state came, but a picture's image didn't: try again soon, like an error.
                        Fetched.IMAGE_FAILED -> { retry = backoff; backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF) }
                        Fetched.OK -> {}
                    }
                    else -> {
                        members(key).forEach { offline[it] = true; problems[it] = listOf("The address isn't http(s) or ws(s)") }
                        kick.receive()
                        continue
                    }
                }
                // A stream that keeps closing right away backs off like an error.
                if (stream && System.currentTimeMillis() - started < 10_000) {
                    retry = backoff
                    backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
                } else if (retry == null) {
                    backoff = MIN_BACKOFF
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val ids = members(key)
                Log.w(TAG, "widgets $ids: ${e.message}")
                for (id in ids) {
                    offline[id] = true
                    if (e is BadAnswer) problems[id] = listOf(e.message ?: "Bad answer") else problems.remove(id)
                }
                retry = backoff
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
            }
            while (true) {
                val wait = retry ?: if (stream) 1000L else nextFetch(key, feed)
                if (withTimeoutOrNull(wait ?: Long.MAX_VALUE) { kick.receive() } != RESCHEDULE) break
            }
        }
    }

    /**
     * Milliseconds until the feed's next fetch: the soonest of its widgets', each its refreshAt (its
     * part's, else the whole answer's), else its poll setting; never (null) when none has either.
     */
    private fun nextFetch(key: FeedKey, feed: Feed): Long? {
        val now = System.currentTimeMillis()
        val docAt = (feed.doc?.get("refreshAt") as? JsonPrimitive)?.longOrNull
        return members(key).mapNotNull { id ->
            val at = views[id]?.refreshAt ?: docAt.takeIf { feedOf[id]?.second != null }
            at?.let { (it - now).coerceAtLeast(MIN_POLL) } ?: parseDuration(widgets[id]?.opt("poll"))?.coerceAtLeast(MIN_POLL)
        }.minOrNull()
    }

    private enum class Fetched { OK, STREAM, IMAGE_FAILED }

    /**
     * One GET. JSON replaces the feed's state, an image goes to its pictures, and an SSE stream
     * (text/event-stream) is read until it ends, each event merged in.
     */
    private suspend fun fetch(key: FeedKey, feed: Feed): Fetched {
        val pictureOnly = members(key).all { widgets[it]?.type == WidgetType.PICTURE }
        val route = route(key.url, streaming)
        val answer: Any? = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(route.url).headers(key.headers).headers(route.headers).header("Accept", "application/json, text/event-stream, image/*").build()
            val call = route.client.newCall(req)
            // A stream blocks in a read that cancelling doesn't stop: close the call when the feed stops.
            val watch = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw BadAnswer("HTTP ${resp.code}")
                    val type = resp.body.contentType()
                    when {
                        // Nothing to show is a state too, not an error.
                        resp.code == 204 || resp.body.contentLength() == 0L -> JsonObject(emptyMap())
                        type?.type == "text" && type.subtype == "event-stream" -> { readSse(key, feed, resp); null }
                        type?.type == "image" || (pictureOnly && type?.subtype?.contains("json") != true) -> readLimited(resp, ImageStore.MAX_IMAGE_BYTES)
                        // Anything else is read as JSON (plenty of servers say text/plain).
                        else -> {
                            val text = readLimited(resp, MAX_JSON_BYTES).decodeToString()
                            if (text.isBlank()) JsonObject(emptyMap())
                            else runCatching { Json.parseToJsonElement(text) }.getOrElse { throw BadAnswer("The answer isn't JSON") } as? JsonObject
                                ?: throw BadAnswer("The answer isn't a JSON object")
                        }
                    }
                }
            } finally {
                watch.cancel()
            }
        }
        when (answer) {
            null -> return Fetched.STREAM
            is JsonObject -> {
                val loaded = applyDoc(key, feed, answer, merge = false).map { (id, url) -> runCatching { loadImage(id, url) }.isSuccess }
                if (false in loaded) return Fetched.IMAGE_FAILED
            }
            is ByteArray -> for (id in members(key)) {
                if (widgets[id]?.type == WidgetType.PICTURE) {
                    show(id, answer)
                    shownImage[id] = key.url
                    offline.remove(id); problems.remove(id)
                } else {
                    offline[id] = true; problems[id] = listOf("The answer is an image, not JSON")
                }
            }
        }
        return Fetched.OK
    }

    /** Server-sent events: each event's data is a JSON patch. */
    private suspend fun readSse(key: FeedKey, feed: Feed, resp: Response) {
        val src = resp.body.source()
        val data = StringBuilder()
        withContext(Dispatchers.Main) { members(key).forEach { offline.remove(it) } }
        while (true) {
            val line = src.readUtf8Line() ?: break
            when {
                line.isEmpty() -> {
                    if (data.isNotEmpty()) {
                        val obj = runCatching { Json.parseToJsonElement(data.toString()) as? JsonObject }.getOrNull()
                        data.clear()
                        if (obj != null) withContext(Dispatchers.Main) { patch(key, feed, obj) }
                    }
                }
                line.startsWith("data:") -> { if (data.isNotEmpty()) data.append('\n'); data.append(line.removePrefix("data:").removePrefix(" ")) }
                else -> {} // comments, event names, ids and retry hints aren't needed
            }
            if (data.length > MAX_JSON_BYTES) throw BadAnswer("An event is too big")
        }
    }

    /** A WebSocket: each text message is a JSON patch. Returns when it closes. */
    private suspend fun socket(key: FeedKey, feed: Feed) {
        val closed = CompletableDeferred<Throwable?>()
        val route = route(key.url, streaming)
        val ws = route.client.newWebSocket(
            Request.Builder().url(route.url).headers(key.headers).headers(route.headers).build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { scope.launch { members(key).forEach { offline.remove(it) } } }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (text.length > MAX_JSON_BYTES) return
                    val obj = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return
                    scope.launch { patch(key, feed, obj) }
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

    /** A pushed patch: merged into the feed's state; pictures load an image only when it changed. */
    private fun patch(key: FeedKey, feed: Feed, obj: JsonObject) {
        if (feeds[key] !== feed) return
        applyDoc(key, feed, obj, merge = true).forEach { (id, url) -> scope.launch { runCatching { loadImage(id, url) } } }
    }

    /**
     * A new answer (or, with [merge], a patch) for the feed at [key]: stored, and each widget's part
     * shown. Main thread. Returns the images pictures need to load.
     */
    private fun applyDoc(key: FeedKey, feed: Feed, obj: JsonObject, merge: Boolean): List<Pair<Long, String?>> {
        val ids = members(key)
        val keys = ids.mapNotNull { feedOf[it]?.second }.toSet()
        val now = System.currentTimeMillis()
        // Times are made absolute as a message arrives, in the whole answer and in each widget's part.
        val timeProblems = mutableMapOf<String?, List<String>>()
        fun norm(o: JsonObject, part: String?) = mutableListOf<String>().let { p -> normalizeTimes(o, now, p).also { timeProblems[part] = p } }
        var n = norm(obj, null)
        for (k in keys) (n[k] as? JsonObject)?.let { n = JsonObject(n + (k to norm(it, k))) }
        val doc = mergeJson(if (merge) feed.doc else null, n, deep = keys)
        feed.doc = doc
        return ids.mapNotNull { id -> showPart(id, doc, timeProblems, load = !merge) }
    }

    /**
     * Shows [id]'s part of [doc]. Returns a picture's image to load: when it changed, or with [load]
     * (a fetched answer) when the picture's own refresh is due. Pictures that share a feed with
     * widgets polled more often don't load the same image each time.
     */
    private fun showPart(id: Long, doc: JsonObject, timeProblems: Map<String?, List<String>>, load: Boolean): Pair<Long, String?>? {
        val w = widgets[id] ?: return null
        val (key, part) = feedOf[id] ?: return null
        val obj = if (part == null) doc else doc[part] as? JsonObject
        offline.remove(id)
        if (obj == null) {
            views.remove(id)
            problems[id] = listOf("The answer has no \"$part\"")
            return null
        }
        val checked = checkView(obj)
        val wrong = timeProblems[part].orEmpty() + checked.problems
        views[id] = recorder.record(w, checked.view)
        if (wrong.isEmpty()) problems.remove(id) else problems[id] = wrong
        if (w.type != WidgetType.PICTURE) return null
        val url = checked.view.image?.takeIf { it.isNotBlank() }?.let { resolveUrl(key.url, it) }
        val now = System.currentTimeMillis()
        val due = imageDue[id]?.let { now >= it - DUE_SLACK } == true
        if (url != shownImage[id] || id !in pictures || (load && due)) {
            val poll = parseDuration(w.opt("poll"))?.coerceAtLeast(MIN_POLL)
            listOfNotNull(checked.view.refreshAt, poll?.let { now + it }).minOrNull()?.let { imageDue[id] = it } ?: imageDue.remove(id)
            return id to url
        }
        return null
    }

    /** Loads [url] into picture [id]; no image (null) clears it, which isn't an error. */
    private suspend fun loadImage(id: Long, url: String?) {
        if (url == null) {
            pictures.remove(id); thumbs.remove(id); shownImage.remove(id)
            return
        }
        val key = feedOf[id]?.first ?: return
        try {
            val route = route(url, http)
            val bytes = withContext(Dispatchers.IO) {
                // The user's headers only go to the source's own origin.
                val h = if (originOf(url) == originOf(key.url)) key.headers else emptyMap()
                route.client.newCall(Request.Builder().url(route.url).headers(h).headers(route.headers).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw BadAnswer("The image: HTTP ${resp.code}")
                    readLimited(resp, ImageStore.MAX_IMAGE_BYTES)
                }
            }
            show(id, bytes)
            shownImage[id] = url
        } catch (e: IOException) {
            offline[id] = true
            problems[id] = listOf(if (e is BadAnswer) e.message!! else "Can't load the image: ${e.message}")
            throw e
        }
    }

    // --- actions --------------------------------------------------------------------------------

    private val inflight = mutableSetOf<Long>()
    private val pendingValue = mutableMapOf<Long, Float>()

    /** Handles a tap, toggle or value change. False if the widget has nothing to do (not set up yet). */
    fun act(widget: Widget, a: WidgetAction): Boolean {
        if (widget.isHa) return ha.act(widget, a)
        // As it runs: a plugin widget's actions come from its plugin's current manifest.
        val w = widgets[widget.id] ?: widget
        val v = views[w.id]
        return when (a) {
            WidgetAction.Press -> run(w, action(w, "press"), emptyMap())
            // Hold-to-press: the press action on the way down, the release action on the way up.
            is WidgetAction.Hold -> run(w, action(w, if (a.down) "press" else "release"), emptyMap())
            WidgetAction.IconTap -> run(w, action(w, "icon"), emptyMap())
            is WidgetAction.Chip -> {
                val chipAct = v?.chips?.find { it.id == a.id }?.onPress?.let { parseAction(it, stateUrl(w)) }
                run(w, chipAct, mapOf("chip" to a.id))
            }
            // Drawings: the tap area and where, in the drawing's units; held ones press and release.
            is WidgetAction.Touch -> {
                val vars = mapOf(
                    "hit" to a.hit.orEmpty(),
                    "x" to formatNumber(a.at.x.toDouble()),
                    "y" to formatNumber(a.at.y.toDouble()),
                    "event" to when (a.phase) { WidgetAction.Touch.Phase.TAP -> "tap"; WidgetAction.Touch.Phase.DOWN -> "down"; WidgetAction.Touch.Phase.UP -> "up" },
                )
                run(w, action(w, if (a.phase == WidgetAction.Touch.Phase.UP) "release" else "press"), vars)
            }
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

    /** The user's configured action, else the one the source sent. */
    private fun action(w: Widget, prefix: String): HttpAction? {
        w.configuredAction(prefix)?.let { return it }
        val v = views[w.id] ?: return null
        val sent = when (prefix) {
            "press" -> v.onPress
            "release" -> v.onRelease
            "icon" -> v.onIconPress
            else -> v.onValue
        }
        return parseAction(sent, stateUrl(w))
    }

    private fun run(w: Widget, act: HttpAction?, vars: Map<String, String>, done: () -> Unit = {}): Boolean {
        act ?: return false
        // Where it goes, worked out without secrets: one going through a desktop never gets them.
        val probe = expand(act.url, encode = true, resolver(w, trusted = false, vars))
        val r = resolver(w, act.trusted && !isRelayed(probe), vars)
        val url = expand(act.url, encode = true, r)
        // Drawings send where they were touched, as JSON, when the action has no body of its own.
        val body = act.body?.let { expand(it, encode = false, r) }
            ?: if (w.type == WidgetType.WEB_DRAWING && act.method != "GET") touchBody(vars) else null
        // The user's headers go with their own actions, and with the source's only on its own origin.
        val state = stateUrl(w)
        val headers = (if (act.trusted || (state != null && originOf(url) == originOf(state))) configuredHeaders(w, secrets = !isRelayed(url)) else emptyMap()) +
            act.headers.mapValues { (_, v) -> expand(v, encode = false, r) }
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val route = route(url, http)
                    val media = (if (body?.trimStart()?.startsWith("{") == true || body?.trimStart()?.startsWith("[") == true) "application/json" else "text/plain").toMediaType()
                    val reqBody = if (act.method == "GET") null else (body ?: "").toRequestBody(media)
                    val req = Request.Builder().url(route.url).headers(headers).headers(route.headers).method(act.method, reqBody).build()
                    route.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val json = resp.body.contentType()?.subtype?.contains("json") == true
                        if (json) Json.parseToJsonElement(readLimited(resp, MAX_JSON_BYTES).decodeToString()) as? JsonObject else null
                    }
                }
            }
            result.onSuccess { obj ->
                // An action's JSON answer is the widget's new state; otherwise fetch it again.
                if (obj != null) { answer(w, obj); reschedule(w.id) } else refresh(w.id)
            }.onFailure {
                Log.w(TAG, "action on ${w.id}: ${it.message}")
                failed[w.id] = System.currentTimeMillis()
                refresh(w.id)
            }
            done()
        }
        return true
    }

    /**
     * An action's JSON answer. A widget reading the whole answer of its feed gets a new answer for all
     * of them; one with a key, when the answer has that key, patches the feed; otherwise it's this
     * widget's own new state.
     */
    private fun answer(w: Widget, obj: JsonObject) {
        if (w.id !in widgets) return
        val at = feedOf[w.id]
        val feed = at?.let { feeds[it.first] }
        val part = at?.second
        val images = when {
            at != null && feed != null && part == null -> applyDoc(at.first, feed, obj, merge = false)
            at != null && feed != null && obj[part] is JsonObject -> applyDoc(at.first, feed, obj, merge = true)
            else -> {
                val checked = readViewState(obj, System.currentTimeMillis())
                views[w.id] = checked.view
                if (checked.problems.isEmpty()) problems.remove(w.id) else problems[w.id] = checked.problems
                offline.remove(w.id)
                emptyList()
            }
        }
        images.forEach { (id, url) -> scope.launch { runCatching { loadImage(id, url) } } }
    }

    /** A drawing's touch as JSON: {"hit": "bed", "x": 12.5, "y": 40, "event": "tap"} (no hit: null). */
    private fun touchBody(vars: Map<String, String>): String = JsonObject(
        mapOf(
            "hit" to (vars["hit"]?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull),
            "x" to JsonPrimitive(vars["x"]?.toDoubleOrNull() ?: 0.0),
            "y" to JsonPrimitive(vars["y"]?.toDoubleOrNull() ?: 0.0),
            "event" to JsonPrimitive(vars["event"] ?: "tap"),
        ),
    ).toString()

    // --- pictures -------------------------------------------------------------------------------

    private suspend fun show(id: Long, bytes: ByteArray) {
        val (bmp, thumb) = withContext(Dispatchers.Default) {
            val b = ImageStore.decode(bytes) ?: throw BadAnswer("The image can't be read")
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
        /** A refresh that's due this soon counts as due (fetches don't land on the exact ms). */
        const val DUE_SLACK = 500L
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

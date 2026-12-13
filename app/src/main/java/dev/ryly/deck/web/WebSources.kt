package dev.ryly.deck.web

import android.content.Context
import android.util.Log
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.toLiveState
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
import kotlinx.serialization.json.JsonNull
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
 * Runs the deck's web, Home Assistant, and picture sources (v2, source-keyed).
 *
 * State maps are keyed by `Source.stateKey()`, so standalone widgets, [Visual.Panel] items, and
 * [Visual.Meters] items share feeds, cached state, and recorded history seamlessly.
 */
class WebSources(
    context: Context,
    private val scope: CoroutineScope,
    private val secrets: SecretStore,
    private val images: ImageStore,
    private val relay: (String) -> dev.ryly.deck.link.RelayConn? = { null },
) {
    /** Latest [ViewState] per `Source.stateKey()`. */
    val views = mutableStateMapOf<String, ViewState>()
    /** Sources currently unreachable or answering with an error. */
    val offline = mutableStateMapOf<String, Boolean>()
    /** Validation/fetch issues per `Source.stateKey()`. */
    val problems = mutableStateMapOf<String, List<String>>()
    /** Widget ids whose last action failed (flashes that widget). */
    val failed = mutableStateMapOf<Long, Long>()
    /** Picture images and thumbnails per `Source.Picture.stateKey()`. */
    val pictures = mutableStateMapOf<String, ImageBitmap>()
    val thumbs = mutableStateMapOf<String, String>()

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private val streaming = http.newBuilder()
        .readTimeout(90, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    val recorder = Recorder()

    val ha = HaClient(context, scope, http, streaming, secrets, views, offline, failed, problems, recorder)

    private data class FeedKey(val url: String, val headers: Map<String, String>)

    private class Feed(val job: Job, val kick: Channel<Boolean>) {
        var doc: JsonObject? = null
    }

    private val feeds = mutableMapOf<FeedKey, Feed>()
    private val feedOf = mutableMapOf<String, Pair<FeedKey, String?>>()
    private val shownFile = mutableMapOf<String, String>()
    private val shownImage = mutableMapOf<String, String>()
    private val imageDue = mutableMapOf<String, Long>()

    private var webSources: Map<String, Source.Web> = emptyMap()
    private var picSources: Map<String, Source.Picture> = emptyMap()
    private var graphKeys: Set<String> = emptySet()
    private var drawingKeys: Set<String> = emptySet()
    private var active = false
    private var released = false

    // --- lifecycle ------------------------------------------------------------------------------

    fun sync(list: List<Widget>) {
        val webs = linkedMapOf<String, Source.Web>()
        val pics = linkedMapOf<String, Source.Picture>()
        val graphs = mutableSetOf<String>()
        val drawings = mutableSetOf<String>()
        val allKeys = mutableSetOf<String>()
        for (w in list) {
            val isGraph = when (val v = w.visual) {
                is Visual.Meter -> v.style == ProgressLook.GRAPH
                is Visual.Stack -> v.isPureMeters && v.metersStyle == MetersStyle.GRAPH
                else -> false
            }
            for (s in w.sources()) {
                val key = s.stateKey()
                allKeys += key
                if (isGraph) graphs += key
                when (s) {
                    is Source.Web -> {
                        webs[key] = s
                        if (w.visual is Visual.Drawing) drawings += key
                    }
                    is Source.Picture -> pics[key] = s
                    else -> {}
                }
            }
        }
        webSources = webs
        picSources = pics
        graphKeys = graphs
        drawingKeys = drawings

        val keepState = webs.keys + pics.keys + list.flatMap { it.sources() }.filterIsInstance<Source.Ha>().map { it.stateKey() }
        (views.keys + pictures.keys + offline.keys + problems.keys - keepState).forEach(::forget)
        recorder.retain(allKeys)
        ha.sync(list)
        regroup()
    }

    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        if (!on) { feeds.values.forEach { it.job.cancel() }; feeds.clear() }
        regroup()
    }

    fun refresh(widget: Widget) {
        widget.sources().forEach { refreshKey(it.stateKey()) }
    }

    fun refreshKey(sourceKey: String) {
        feedOf[sourceKey]?.let { feeds[it.first] }?.kick?.trySend(FETCH)
    }

    private fun reschedule(sourceKey: String) {
        feedOf[sourceKey]?.let { feeds[it.first] }?.kick?.trySend(RESCHEDULE)
    }

    private fun forget(key: String) {
        views.remove(key); offline.remove(key); problems.remove(key); pictures.remove(key); thumbs.remove(key)
        shownFile.remove(key); shownImage.remove(key); imageDue.remove(key); feedOf.remove(key)
    }

    fun releasePictures() {
        pictures.clear()
        shownFile.clear()
        shownImage.clear()
        imageDue.clear()
        released = true
    }

    fun restorePictures() {
        if (!released) return
        released = false
        regroup()
        picSources.keys.filter { it !in pictures }.forEach(::refreshKey)
    }

    private fun regroup() {
        val was = feedOf.toMap()
        feedOf.clear()
        for ((k, pic) in picSources) {
            val src = pic.src.trim()
            if (src.startsWith("file:")) {
                showFile(k, src)
            } else {
                val fk = picFeedKey(pic)
                if (fk != null) feedOf[k] = fk to null
                else { pictures.remove(k); thumbs.remove(k); offline.remove(k); problems.remove(k) }
            }
        }
        for ((k, web) in webSources) {
            val fk = webFeedKey(web)
            if (fk != null) feedOf[k] = fk to web.key?.takeIf { it.isNotBlank() }
            else { offline.remove(k); problems.remove(k) }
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
                val doc = feed.doc
                if (doc != null) feedOf.filter { it.value.first == key && was[it.key] != it.value }.keys
                    .mapNotNull { showPart(it, doc, emptyMap(), load = true) }
                    .forEach { (sk, url) -> scope.launch { runCatching { loadImage(sk, url) } } }
                feed.kick.trySend(RESCHEDULE)
            }
        }
    }

    private fun members(key: FeedKey): List<String> = feedOf.filterValues { it.first == key }.keys.toList()

    private fun webFeedKey(web: Source.Web): FeedKey? {
        val tpl = web.stateUrl ?: return null
        val expanded = expand(tpl, encode = true, resolver(web.options, relayed(tpl, web.options), trusted = true))
        return FeedKey(expanded, configuredHeaders(web.headers, web.options, !isRelayed(expanded)))
    }

    private fun picFeedKey(pic: Source.Picture): FeedKey? {
        val tpl = pic.src.trim().takeIf { it.isNotEmpty() && !it.startsWith("file:") } ?: return null
        val expanded = expand(tpl, encode = true, resolver(pic.options, relayed(tpl, pic.options), trusted = true))
        return FeedKey(expanded, configuredHeaders(pic.headers, pic.options, !isRelayed(expanded)))
    }

    private fun showFile(key: String, src: String) {
        if (shownFile[key] == src && key in pictures) return
        shownFile[key] = src
        scope.launch {
            try {
                val f = images.file(src) ?: throw IOException("Missing image")
                show(key, withContext(Dispatchers.IO) { f.readBytes() })
                offline.remove(key); problems.remove(key)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                shownFile.remove(key)
                offline[key] = true
            }
        }
    }

    // --- templates ------------------------------------------------------------------------------

    private fun resolver(
        options: Map<String, String>,
        isRelayedTarget: Boolean,
        trusted: Boolean,
        vars: Map<String, String> = emptyMap(),
    ): (String) -> String? = { name ->
        when {
            name in vars -> vars[name]
            name.startsWith("secret:") -> if (trusted && !isRelayedTarget) secrets.get(name.removePrefix("secret:")) else null
            else -> options[name]?.let { v ->
                if (v.startsWith("secret:")) (if (trusted && !isRelayedTarget) secrets.get(v.removePrefix("secret:")) else null) else v
            }
        }
    }

    private fun relayed(template: String?, options: Map<String, String>): Boolean {
        val t = template?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        return isRelayed(expand(t, encode = true, resolver(options, isRelayedTarget = true, trusted = false)))
    }

    private fun expandedStateUrl(web: Source.Web): String? =
        web.stateUrl?.let { expand(it, encode = true, resolver(web.options, relayed(it, web.options), trusted = true)) }

    private fun configuredHeaders(raw: String?, options: Map<String, String>, allowSecrets: Boolean): Map<String, String> =
        parseHeaders(raw).mapValues { (_, v) -> expand(v, encode = false, resolver(options, !allowSecrets, trusted = allowSecrets)) }

    private fun Request.Builder.headers(h: Map<String, String>) = apply { h.forEach { (k, v) -> runCatching { header(k, v) } } }

    // --- relay ----------------------------------------------------------------------------------

    private class Route(val url: String, val client: OkHttpClient, val headers: Map<String, String> = emptyMap())

    private val relayClients = mutableMapOf<Pair<String, OkHttpClient>, OkHttpClient>()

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

    private class BadAnswer(message: String) : IOException(message)

    private suspend fun runFeed(key: FeedKey, kick: Channel<Boolean>) {
        var backoff = MIN_BACKOFF
        while (true) {
            val feed = feeds[key] ?: return
            if (members(key).isEmpty()) return
            var retry: Long? = null
            var stream = false
            val started = System.currentTimeMillis()
            try {
                when {
                    isStream(key.url) -> { socket(key, feed); stream = true }
                    isFetched(key.url) -> when (fetch(key, feed)) {
                        Fetched.STREAM -> stream = true
                        Fetched.IMAGE_FAILED -> { retry = backoff; backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF) }
                        Fetched.OK -> {}
                    }
                    else -> {
                        members(key).forEach { offline[it] = true; problems[it] = listOf("The address isn't http(s) or ws(s)") }
                        kick.receive()
                        continue
                    }
                }
                if (stream && System.currentTimeMillis() - started < 10_000) {
                    retry = backoff
                    backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
                } else if (retry == null) {
                    backoff = MIN_BACKOFF
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                val keys = members(key)
                Log.w(TAG, "sources $keys: ${e.message}")
                for (sk in keys) {
                    offline[sk] = true
                    if (e is BadAnswer) problems[sk] = listOf(e.message ?: "Bad answer") else problems.remove(sk)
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

    private fun nextFetch(key: FeedKey, feed: Feed): Long? {
        val now = System.currentTimeMillis()
        val docAt = (feed.doc?.get("refreshAt") as? JsonPrimitive)?.longOrNull
        return members(key).mapNotNull { sk ->
            val at = views[sk]?.refreshAt ?: docAt.takeIf { feedOf[sk]?.second != null }
            val poll = webSources[sk]?.poll ?: picSources[sk]?.poll
            at?.let { (it - now).coerceAtLeast(MIN_POLL) } ?: parseDuration(poll)?.coerceAtLeast(MIN_POLL)
        }.minOrNull()
    }

    private enum class Fetched { OK, STREAM, IMAGE_FAILED }

    private suspend fun fetch(key: FeedKey, feed: Feed): Fetched {
        val pictureOnly = members(key).all { it in picSources }
        val route = route(key.url, streaming)
        val answer: Any? = withContext(Dispatchers.IO) {
            val req = Request.Builder().url(route.url).headers(key.headers).headers(route.headers).header("Accept", "application/json, text/event-stream, image/*").build()
            val call = route.client.newCall(req)
            val watch = launch { try { awaitCancellation() } finally { call.cancel() } }
            try {
                call.execute().use { resp ->
                    if (!resp.isSuccessful) throw BadAnswer("HTTP ${resp.code}")
                    val type = resp.body.contentType()
                    when {
                        resp.code == 204 || resp.body.contentLength() == 0L -> JsonObject(emptyMap())
                        type?.type == "text" && type.subtype == "event-stream" -> { readSse(key, feed, resp); null }
                        type?.type == "image" || (pictureOnly && type?.subtype?.contains("json") != true) -> readLimited(resp, ImageStore.MAX_IMAGE_BYTES)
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
                val loaded = applyDoc(key, feed, answer, merge = false).map { (sk, url) -> runCatching { loadImage(sk, url) }.isSuccess }
                if (false in loaded) return Fetched.IMAGE_FAILED
            }
            is ByteArray -> for (sk in members(key)) {
                if (sk in picSources) {
                    show(sk, answer)
                    shownImage[sk] = key.url
                    offline.remove(sk); problems.remove(sk)
                } else {
                    offline[sk] = true; problems[sk] = listOf("The answer is an image, not JSON")
                }
            }
        }
        return Fetched.OK
    }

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
                else -> {}
            }
            if (data.length > MAX_JSON_BYTES) throw BadAnswer("An event is too big")
        }
    }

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

    private fun patch(key: FeedKey, feed: Feed, obj: JsonObject) {
        if (feeds[key] !== feed) return
        applyDoc(key, feed, obj, merge = true).forEach { (sk, url) -> scope.launch { runCatching { loadImage(sk, url) } } }
    }

    private fun applyDoc(key: FeedKey, feed: Feed, obj: JsonObject, merge: Boolean): List<Pair<String, String?>> {
        val memberKeys = members(key)
        val parts = memberKeys.mapNotNull { feedOf[it]?.second }.toSet()
        val now = System.currentTimeMillis()
        val timeProblems = mutableMapOf<String?, List<String>>()
        fun norm(o: JsonObject, part: String?) = mutableListOf<String>().let { p -> normalizeTimes(o, now, p).also { timeProblems[part] = p } }
        var n = norm(obj, null)
        for (k in parts) (n[k] as? JsonObject)?.let { n = JsonObject(n + (k to norm(it, k))) }
        val doc = mergeJson(if (merge) feed.doc else null, n, deep = parts)
        feed.doc = doc
        return memberKeys.mapNotNull { sk -> showPart(sk, doc, timeProblems, load = !merge) }
    }

    private fun showPart(sk: String, doc: JsonObject, timeProblems: Map<String?, List<String>>, load: Boolean): Pair<String, String?>? {
        val (key, part) = feedOf[sk] ?: return null
        val obj = if (part == null) doc else doc[part] as? JsonObject
        offline.remove(sk)
        if (obj == null) {
            views.remove(sk)
            problems[sk] = listOf("The answer has no \"$part\"")
            return null
        }
        val checked = checkView(obj)
        val wrong = timeProblems[part].orEmpty() + checked.problems
        val wantGraph = sk in graphKeys || checked.view.look == "graph"
        views[sk] = recorder.record(sk, checked.view, wantGraph)
        if (wrong.isEmpty()) problems.remove(sk) else problems[sk] = wrong
        val pic = picSources[sk] ?: return null
        val url = checked.view.image?.takeIf { it.isNotBlank() }?.let { resolveUrl(key.url, it) }
        val now = System.currentTimeMillis()
        val due = imageDue[sk]?.let { now >= it - DUE_SLACK } == true
        if (url != shownImage[sk] || sk !in pictures || (load && due)) {
            val poll = parseDuration(pic.poll)?.coerceAtLeast(MIN_POLL)
            listOfNotNull(checked.view.refreshAt, poll?.let { now + it }).minOrNull()?.let { imageDue[sk] = it } ?: imageDue.remove(sk)
            return sk to url
        }
        return null
    }

    private suspend fun loadImage(sk: String, url: String?) {
        if (url == null) {
            pictures.remove(sk); thumbs.remove(sk); shownImage.remove(sk)
            return
        }
        val key = feedOf[sk]?.first ?: return
        try {
            val route = route(url, http)
            val bytes = withContext(Dispatchers.IO) {
                val h = if (originOf(url) == originOf(key.url)) key.headers else emptyMap()
                route.client.newCall(Request.Builder().url(route.url).headers(h).headers(route.headers).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw BadAnswer("The image: HTTP ${resp.code}")
                    readLimited(resp, ImageStore.MAX_IMAGE_BYTES)
                }
            }
            show(sk, bytes)
            shownImage[sk] = url
        } catch (e: IOException) {
            offline[sk] = true
            problems[sk] = listOf(if (e is BadAnswer) e.message!! else "Can't load the image: ${e.message}")
            throw e
        }
    }

    // --- actions --------------------------------------------------------------------------------

    private val inflight = mutableSetOf<String>()
    private val pendingValue = mutableMapOf<String, Pair<Long, Float>>()

    fun act(widgetId: Long, source: Source, action: SourceAction): Boolean {
        if (source is Source.Ha) return ha.act(widgetId, source, action)
        if (source !is Source.Web) return false
        val sk = source.stateKey()
        val web = webSources[sk] ?: source
        val v = views[sk]
        return when (action) {
            SourceAction.Press -> run(widgetId, sk, web, resolveAction(sk, web, "press"), emptyMap())
            SourceAction.Release -> run(widgetId, sk, web, resolveAction(sk, web, "release"), emptyMap())
            is SourceAction.Hold -> run(widgetId, sk, web, resolveAction(sk, web, if (action.down) "press" else "release"), emptyMap())
            SourceAction.IconTap -> run(widgetId, sk, web, resolveAction(sk, web, "icon"), emptyMap())
            is SourceAction.WebChip -> {
                val chipAct = v?.chips?.find { it.id == action.id }?.onPress?.let { parseAction(it, expandedStateUrl(web)) }
                run(widgetId, sk, web, chipAct, mapOf("chip" to action.id))
            }
            is SourceAction.Touch -> {
                val vars = mapOf(
                    "hit" to action.hit.orEmpty(),
                    "x" to formatNumber(action.x.toDouble()),
                    "y" to formatNumber(action.y.toDouble()),
                    "event" to when (action.phase) {
                        SourceAction.Touch.Phase.DOWN -> "down"
                        SourceAction.Touch.Phase.MOVE -> "tap"
                        SourceAction.Touch.Phase.UP -> "up"
                    },
                )
                run(widgetId, sk, web, resolveAction(sk, web, if (action.phase == SourceAction.Touch.Phase.UP) "release" else "press"), vars)
            }
            SourceAction.Toggle -> {
                val on = !(v?.on ?: false)
                val act = resolveAction(sk, web, "press") ?: return false
                views[sk] = (v ?: ViewState()).copy(on = on)
                run(widgetId, sk, web, act, mapOf("on" to on.toString()))
            }
            is SourceAction.SetOn -> {
                val act = resolveAction(sk, web, "press") ?: return false
                views[sk] = (v ?: ViewState()).copy(on = action.on)
                run(widgetId, sk, web, act, mapOf("on" to action.on.toString()))
            }
            is SourceAction.SetLevel -> sendLevelQueued(widgetId, sk, web, action.fraction)
            is SourceAction.SetPreset -> {
                val lv = action.preset.level
                if (lv != null) sendLevelQueued(widgetId, sk, web, lv)
                else if (action.preset.off) act(widgetId, web, SourceAction.SetOn(false))
                else act(widgetId, web, SourceAction.Press)
            }
            else -> false
        }
    }

    private fun sendLevelQueued(widgetId: Long, sk: String, web: Source.Web, fraction: Float): Boolean {
        resolveAction(sk, web, "value") ?: return false
        val v = views[sk]
        val value = v.toLiveState(web).denormalize(fraction)
        views[sk] = (v ?: ViewState()).copy(value = value)
        if (sk in inflight) { pendingValue[sk] = widgetId to fraction; return true }
        sendValue(widgetId, sk, web, fraction)
        return true
    }

    private fun sendValue(widgetId: Long, sk: String, web: Source.Web, f: Float) {
        val act = resolveAction(sk, web, "value") ?: return
        val value = views[sk].toLiveState(web).denormalize(f)
        inflight += sk
        run(widgetId, sk, web, act, mapOf("value" to formatNumber(value), "fraction" to formatNumber(f.toDouble()))) {
            inflight -= sk
            pendingValue.remove(sk)?.let { (wid, nextF) -> sendValue(wid, sk, webSources[sk] ?: web, nextF) }
        }
    }

    private fun resolveAction(sk: String, web: Source.Web, prefix: String): HttpAction? {
        val configured = when (prefix) {
            "press" -> web.onPress
            "release" -> web.onRelease
            "icon" -> web.onIconPress
            else -> web.onValue
        }.toHttpAction(web.stateUrl)
        if (configured != null) return configured
        val v = views[sk] ?: return null
        val sent = when (prefix) {
            "press" -> v.onPress
            "release" -> v.onRelease
            "icon" -> v.onIconPress
            else -> v.onValue
        }
        return parseAction(sent, expandedStateUrl(web))
    }

    private fun run(widgetId: Long, sk: String, web: Source.Web, act: HttpAction?, vars: Map<String, String>, done: () -> Unit = {}): Boolean {
        act ?: return false
        val probe = expand(act.url, encode = true, resolver(web.options, isRelayedTarget = true, trusted = false, vars = vars))
        val r = resolver(web.options, isRelayed(probe), trusted = act.trusted && !isRelayed(probe), vars = vars)
        val url = expand(act.url, encode = true, r)
        val body = act.body?.let { expand(it, encode = false, r) }
            ?: if (sk in drawingKeys && act.method != "GET") touchBody(vars) else null
        val state = expandedStateUrl(web)
        val headers = (if (act.trusted || (state != null && originOf(url) == originOf(state))) configuredHeaders(web.headers, web.options, !isRelayed(url)) else emptyMap()) +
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
                if (obj != null) { answer(sk, obj); reschedule(sk) } else refreshKey(sk)
            }.onFailure {
                Log.w(TAG, "action on $sk: ${it.message}")
                failed[widgetId] = System.currentTimeMillis()
                refreshKey(sk)
            }
            done()
        }
        return true
    }

    private fun answer(sk: String, obj: JsonObject) {
        if (sk !in webSources && sk !in picSources) return
        val at = feedOf[sk]
        val feed = at?.let { feeds[it.first] }
        val part = at?.second
        val imgs = when {
            at != null && feed != null && part == null -> applyDoc(at.first, feed, obj, merge = false)
            at != null && feed != null && obj[part] is JsonObject -> applyDoc(at.first, feed, obj, merge = true)
            else -> {
                val checked = readViewState(obj, System.currentTimeMillis())
                views[sk] = checked.view
                if (checked.problems.isEmpty()) problems.remove(sk) else problems[sk] = checked.problems
                offline.remove(sk)
                emptyList()
            }
        }
        imgs.forEach { (k, url) -> scope.launch { runCatching { loadImage(k, url) } } }
    }

    private fun touchBody(vars: Map<String, String>): String = JsonObject(
        mapOf(
            "hit" to (vars["hit"]?.takeIf { it.isNotEmpty() }?.let(::JsonPrimitive) ?: JsonNull),
            "x" to JsonPrimitive(vars["x"]?.toDoubleOrNull() ?: 0.0),
            "y" to JsonPrimitive(vars["y"]?.toDoubleOrNull() ?: 0.0),
            "event" to JsonPrimitive(vars["event"] ?: "tap"),
        ),
    ).toString()

    // --- pictures -------------------------------------------------------------------------------

    private suspend fun show(sk: String, bytes: ByteArray) {
        val (bmp, thumb) = withContext(Dispatchers.Default) {
            val b = ImageStore.decode(bytes) ?: throw BadAnswer("The image can't be read")
            b to ImageStore.thumbnail(b)
        }
        pictures[sk] = bmp.asImageBitmap()
        thumbs[sk] = thumb
    }

    private companion object {
        const val TAG = "DeckWeb"
        const val FETCH = true
        const val RESCHEDULE = false
        const val MIN_POLL = 1000L
        const val MIN_BACKOFF = 2000L
        const val MAX_BACKOFF = 5 * 60_000L
        const val MAX_JSON_BYTES = 1024 * 1024
        const val DUE_SLACK = 500L
    }
}

internal fun readLimited(resp: Response, limit: Int): ByteArray {
    val len = resp.body.contentLength()
    if (len > limit) throw IOException("Too big")
    val src = resp.body.source()
    if (!src.request(limit.toLong() + 1)) return src.readByteArray()
    throw IOException("Too big")
}

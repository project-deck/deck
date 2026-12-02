package dev.ryly.deck.desktop.plugins

import dev.ryly.deck.protocol.RELAY_DECK_HEADER
import dev.ryly.deck.protocol.RELAY_PATH
import dev.ryly.deck.protocol.RELAY_TOKEN_HEADER
import dev.ryly.deck.protocol.RELAY_WS_PATH
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.request.httpMethod
import io.ktor.server.request.uri
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.route
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.webSocket
import io.ktor.utils.io.writeFully
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import io.ktor.server.request.receiveChannel
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.readByteArray
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.future.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.time.Duration
import java.util.concurrent.CompletionStage

/**
 * The desktop's side of installed plugins' traffic: decks send requests for a plugin to this
 * desktop (over their Wi-Fi or USB connection, same TLS port), and they're passed on to the plugin
 * on this PC, answers and streams (SSE, WebSockets) included. Only paired decks get through
 * ([authorized]: their id and pairing token); plugins themselves never listen beyond this PC.
 */
class Relay(private val plugins: PluginManager, private val authorized: (deckId: String?, token: String?) -> Boolean) {
    private val client: HttpClient = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(3))
        .build()

    /** Adds the relay's routes. */
    fun install(r: Route) {
        r.route("$RELAY_PATH/{plugin}/{path...}") { handle { http(call) } }
        r.webSocket("$RELAY_WS_PATH/{plugin}/{path...}") { ws(this) }
    }

    private fun allowed(h: Headers) = authorized(h[RELAY_DECK_HEADER], h[RELAY_TOKEN_HEADER])

    /** The plugin-side path for a request to [prefix]/<plugin>/…: everything after the plugin's id, query included. */
    private fun pathOf(call: ApplicationCall, prefix: String, plugin: String): String {
        val rest = call.request.uri.removePrefix("$prefix/$plugin")
        return when {
            rest.isEmpty() -> "/"
            rest.startsWith("?") -> "/$rest"
            else -> rest
        }
    }

    private suspend fun http(call: ApplicationCall) {
        if (!allowed(call.request.headers)) return call.respondText("Not paired", status = HttpStatusCode.Unauthorized)
        val id = call.parameters["plugin"].orEmpty()
        val port = plugins.port(id) ?: return call.respondText("The plugin isn't running", status = HttpStatusCode.ServiceUnavailable)
        val length = call.request.headers["Content-Length"]?.toLongOrNull() ?: 0
        if (length > MAX_BODY) return call.respondText("Too big", status = HttpStatusCode.PayloadTooLarge)
        // Read up to one byte past the limit, so a chunked body can't be bigger either.
        val body = if (length > 0 || call.request.headers["Transfer-Encoding"] != null) call.receiveChannel().readRemaining(MAX_BODY + 1).readByteArray() else ByteArray(0)
        if (body.size > MAX_BODY) return call.respondText("Too big", status = HttpStatusCode.PayloadTooLarge)
        val req = HttpRequest.newBuilder(URI("http://127.0.0.1:$port" + pathOf(call, RELAY_PATH, id)))
            .method(call.request.httpMethod.value, if (body.isEmpty()) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofByteArray(body))
        call.request.headers.forEach { name, values ->
            if (name.lowercase() !in SKIP_REQUEST) values.forEach { v -> runCatching { req.header(name, v) } }
        }
        val resp = try {
            withContext(Dispatchers.IO) { client.send(req.build(), HttpResponse.BodyHandlers.ofInputStream()) }
        } catch (e: Exception) {
            return call.respondText("The plugin didn't answer: ${e.message}", status = HttpStatusCode.BadGateway)
        }
        resp.headers().map().forEach { (name, values) ->
            if (name.lowercase() !in SKIP_RESPONSE) values.forEach { v -> runCatching { call.response.headers.append(name, v, safeOnly = false) } }
        }
        val type = resp.headers().firstValue("Content-Type").orElse(null)?.let { runCatching { ContentType.parse(it) }.getOrNull() }
        val sse = type?.match(ContentType.Text.EventStream) == true
        resp.body().use { input ->
            call.respondBytesWriter(type, HttpStatusCode.fromValue(resp.statusCode())) {
                val writing = Mutex()
                // Whether what was written last ended an event, so a keep-alive can't split one.
                var atBoundary = true
                coroutineScope {
                    // A blocked read can't be cancelled: when the deck goes away (the call is
                    // cancelled), closing the stream ends it, so it doesn't hold a thread.
                    val closer = launch { try { awaitCancellation() } finally { runCatching { input.close() } } }
                    // A deck that left is only noticed on a write: a quiet event stream gets an
                    // SSE comment (which decks ignore) now and then, so it's noticed soon.
                    val keepAlive = if (!sse) null else launch {
                        while (true) {
                            delay(KEEP_ALIVE_MS)
                            writing.withLock { if (atBoundary) { writeFully(KEEP_ALIVE, 0, KEEP_ALIVE.size); flush() } }
                        }
                    }
                    try {
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            // Streams (SSE) go on as each piece arrives.
                            val n = withContext(Dispatchers.IO) { input.read(buf) }
                            if (n < 0) break
                            writing.withLock {
                                writeFully(buf, 0, n)
                                flush()
                                atBoundary = n >= 2 && buf[n - 1] == '\n'.code.toByte() && buf[n - 2] == '\n'.code.toByte()
                            }
                        }
                    } finally {
                        keepAlive?.cancel()
                        closer.cancel()
                    }
                }
            }
        }
    }

    private suspend fun ws(session: DefaultWebSocketServerSession) = with(session) {
        if (!allowed(call.request.headers)) return@with close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Not paired"))
        val id = call.parameters["plugin"].orEmpty()
        val port = plugins.port(id) ?: return@with close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "The plugin isn't running"))
        // Bounded: the plugin is asked for its next message only once the deck has this one.
        val fromPlugin = Channel<String>(1)
        val upstream = try {
            client.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(3))
                .buildAsync(URI("ws://127.0.0.1:$port" + pathOf(call, RELAY_WS_PATH, id)), Listener(fromPlugin)).await()
        } catch (e: Exception) {
            return@with close(CloseReason(CloseReason.Codes.TRY_AGAIN_LATER, "The plugin didn't answer"))
        }
        val pump = launch {
            for (text in fromPlugin) { send(Frame.Text(text)); upstream.request(1) }
            close(CloseReason(CloseReason.Codes.NORMAL, "The plugin closed it"))
        }
        try {
            for (f in incoming) if (f is Frame.Text) upstream.sendText(f.readText(), true).await()
        } finally {
            pump.cancel()
            runCatching { upstream.sendClose(WebSocket.NORMAL_CLOSURE, "").await() }
            upstream.abort()
        }
    }

    /** Text messages from the plugin, whole, into [out]; [out] closes when the plugin does. */
    private class Listener(private val out: Channel<String>) : WebSocket.Listener {
        private val part = StringBuilder()

        override fun onOpen(webSocket: WebSocket) { webSocket.request(1) }

        override fun onText(webSocket: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
            part.append(data)
            if (part.length > MAX_MESSAGE) { webSocket.abort(); out.close(); return null }
            // A whole message waits for the deck to take it (the pump asks for the next one); parts are read on.
            if (last) { out.trySend(part.toString()); part.setLength(0) } else webSocket.request(1)
            return null
        }

        override fun onClose(webSocket: WebSocket, statusCode: Int, reason: String?): CompletionStage<*>? { out.close(); return null }
        override fun onError(webSocket: WebSocket, error: Throwable) { out.close() }
    }

    private companion object {
        const val MAX_BODY = 8L * 1024 * 1024
        const val MAX_MESSAGE = 4 * 1024 * 1024
        const val KEEP_ALIVE_MS = 15_000L
        val KEEP_ALIVE = ":\n\n".toByteArray()
        /** Not passed to the plugin: the deck's credentials, and what the connection itself decides. */
        val SKIP_REQUEST = setOf(
            RELAY_DECK_HEADER.lowercase(), RELAY_TOKEN_HEADER.lowercase(),
            "host", "connection", "content-length", "transfer-encoding", "expect", "upgrade", "keep-alive", "te", "trailer",
            "proxy-connection", "accept-encoding",
        )
        val SKIP_RESPONSE = setOf("content-type", "content-length", "transfer-encoding", "connection", "keep-alive", ":status")
    }
}

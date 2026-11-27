package dev.ryly.deck.desktop.link

import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.ObsInput
import dev.ryly.deck.protocol.ObsOutput
import dev.ryly.deck.protocol.ObsScene
import dev.ryly.deck.protocol.ObsSource
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.obsFaderToDb
import dev.ryly.deck.protocol.obsMulToFader
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.future.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.net.ConnectException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpTimeoutException
import java.net.http.WebSocket
import java.security.MessageDigest
import java.time.Duration
import java.util.Base64
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max

/** Where OBS is. With [auto], port and password come from the local OBS's obs-websocket settings. */
@Serializable
data class ObsConfig(
    val enabled: Boolean = true,
    val auto: Boolean = true,
    val host: String = "127.0.0.1",
    val port: Int = 4455,
    val password: String = "",
)

/**
 * A client for OBS Studio's obs-websocket (protocol v5): keeps [state] current from OBS's events,
 * reconnects while OBS isn't running, and runs the deck's OBS actions. [levels] has the meters of
 * the inputs in [meterInputs] (fader positions [level, peak, hold], ~20 per second while they change).
 */
class ObsLink(private val scope: CoroutineScope, private val config: () -> ObsConfig) {
    private val _state = MutableStateFlow(ObsState())
    val state: StateFlow<ObsState> = _state
    private val _levels = MutableStateFlow<Map<String, List<Float>>>(emptyMap())
    val levels: StateFlow<Map<String, List<Float>>> = _levels
    /** Why it isn't connected (null while connected or turned off). */
    private val _problem = MutableStateFlow<String?>(null)
    val problem: StateFlow<String?> = _problem

    private var job: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var ws: WebSocket? = null
    /** The current session's messages. Closed to end it: [WebSocket.abort] never tells the listener. */
    @Volatile private var incoming: Channel<JsonObject>? = null
    private val sendLock = Mutex()
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonObject?>>()
    private val ids = AtomicLong(1)
    @Volatile private var meterInputs: Set<String> = emptySet()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) { loop() }
    }

    /** Reconnects now (settings changed, or the tray's Reload). */
    fun restart() {
        ws?.abort()
        incoming?.close()
        kick.trySend(Unit)
    }

    fun stop() {
        job?.cancel()
        ws?.abort()
        incoming?.close()
    }

    /** Inputs whose levels some Mixer widget shows. Meters are only subscribed to while there are any. */
    fun setMeterInputs(inputs: Set<String>) {
        val was = meterInputs.isNotEmpty()
        meterInputs = inputs
        if (inputs.isEmpty()) _levels.value = emptyMap()
        if (was != inputs.isNotEmpty()) scope.launch(Dispatchers.IO) {
            send(buildJsonObject { put("op", 3); put("d", buildJsonObject { put("eventSubscriptions", subscriptions()) }) })
        }
    }

    // --- actions (each returns an error message, or null when OBS took it) -------------------

    suspend fun setScene(scene: String) = call("SetCurrentProgramScene") { put("sceneName", scene) }

    suspend fun toggleSource(scene: String, source: String): String? {
        val id = request("GetSceneItemId", buildJsonObject { put("sceneName", scene); put("sourceName", source) })
            .orReturn { return it }?.int("sceneItemId") ?: return "No such source"
        val on = request("GetSceneItemEnabled", buildJsonObject { put("sceneName", scene); put("sceneItemId", id) })
            .orReturn { return it }?.bool("sceneItemEnabled") ?: return "No such source"
        return call("SetSceneItemEnabled") { put("sceneName", scene); put("sceneItemId", id); put("sceneItemEnabled", !on) }
    }

    private val volumes = ConcurrentHashMap<String, Float>()
    private var volumeJob: Job? = null

    /** Fader position 0..1. Slider drags send many: only the latest per input goes out, one at a time. */
    fun setVolume(input: String, fader: Float) {
        volumes[input] = fader.coerceIn(0f, 1f)
        synchronized(volumes) {
            if (volumeJob?.isActive == true) return
            volumeJob = scope.launch(Dispatchers.IO) {
                while (true) {
                    val (name, f) = synchronized(volumes) {
                        val e = volumes.entries.firstOrNull() ?: run { volumeJob = null; return@launch }
                        volumes.remove(e.key)
                        e.key to e.value
                    }
                    // OBS takes -100 dB as silence.
                    val db = obsFaderToDb(f).let { if (it.isInfinite()) -100f else it }
                    call("SetInputVolume") { put("inputName", name); put("inputVolumeDb", db) }
                }
            }
        }
    }

    suspend fun toggleMute(input: String) = call("ToggleInputMute") { put("inputName", input) }
    suspend fun toggleStream() = call("ToggleStream")
    suspend fun toggleRecord() = call("ToggleRecord")
    suspend fun toggleVirtualCam() = call("ToggleVirtualCam")

    private suspend fun call(type: String, data: (kotlinx.serialization.json.JsonObjectBuilder.() -> Unit)? = null): String? =
        request(type, data?.let { buildJsonObject(it) }).error()

    // --- connection -------------------------------------------------------------------------

    private suspend fun loop() {
        while (scope.isActive) {
            val cfg = config()
            if (!cfg.enabled) {
                _problem.value = null
            } else {
                val (port, password) = resolve(cfg)
                // Nothing answers: OBS is closed, or open with its WebSocket server turned off.
                fun unreachable() = if (cfg.auto && localServerOff()) "Turn on OBS's WebSocket server: Tools › WebSocket Server Settings" else "OBS isn't running"
                val error = runCatching { session(cfg.host, port, password) }.fold({ it }, { e ->
                    when (e) {
                        is ConnectException, is HttpTimeoutException -> unreachable()
                        is java.util.concurrent.CompletionException -> if (e.cause is ConnectException || e.cause is HttpTimeoutException) unreachable() else e.cause?.message ?: e.message
                        else -> e.message ?: e::class.simpleName
                    }
                })
                _problem.value = error
            }
            ws = null
            pending.values.forEach { it.complete(null) }
            pending.clear()
            _state.value = ObsState()
            _levels.value = emptyMap()
            withTimeoutOrNull(if (cfg.enabled) 3000L else Long.MAX_VALUE) { kick.receive() }
        }
    }

    /** One connection; returns why it ended. */
    private suspend fun session(host: String, port: Int, password: String?): String? {
        val incoming = Channel<JsonObject>(Channel.UNLIMITED).also { this.incoming = it }
        var closeCode = 0
        val listener = object : WebSocket.Listener {
            private val buf = StringBuilder()
            override fun onText(ws: WebSocket, data: CharSequence, last: Boolean): CompletionStage<*>? {
                buf.append(data)
                if (last) {
                    val msg = runCatching { Json.parseToJsonElement(buf.toString()).jsonObject }.getOrNull()
                    buf.setLength(0)
                    if (msg != null) {
                        val d = msg["d"] as? JsonObject
                        // Responses go straight to their caller, so the event loop can wait for them.
                        if (msg.int("op") == 7 && d != null) {
                            val ok = (d["requestStatus"] as? JsonObject)?.bool("result") == true
                            val id = d.str("requestId")
                            val comment = (d["requestStatus"] as? JsonObject)?.str("comment")
                            pending.remove(id)?.complete(
                                if (ok) (d["responseData"] as? JsonObject ?: JsonObject(emptyMap()))
                                else JsonObject(mapOf("error" to JsonPrimitive(comment ?: "OBS refused it"))),
                            )
                        } else {
                            incoming.trySend(msg)
                        }
                    }
                }
                ws.request(1)
                return null
            }
            override fun onClose(ws: WebSocket, statusCode: Int, reason: String): CompletionStage<*>? {
                closeCode = statusCode
                incoming.close()
                return null
            }
            override fun onError(ws: WebSocket, error: Throwable) { incoming.close() }
        }
        val socket = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()
            .newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .subprotocols("obswebsocket.json")
            .buildAsync(URI("ws://$host:$port"), listener)
            .await()
        ws = socket
        try {
            val hello = withTimeoutOrNull(5000) { incoming.receiveCatching().getOrNull() }
                ?.takeIf { it.int("op") == 0 }?.get("d") as? JsonObject ?: return "No answer from OBS"
            val auth = hello["authentication"] as? JsonObject
            if (auth != null && password.isNullOrEmpty()) return "OBS needs its WebSocket password"
            val identify = buildJsonObject {
                put("rpcVersion", 1)
                put("eventSubscriptions", subscriptions())
                if (auth != null) put("authentication", b64sha(b64sha(password + auth.str("salt")) + auth.str("challenge")))
            }
            send(buildJsonObject { put("op", 1); put("d", identify) })
            val identified = withTimeoutOrNull(5000) { incoming.receiveCatching().getOrNull() }
            if (identified?.int("op") != 2) return if (closeCode == 4009) "Wrong OBS password" else "OBS didn't accept the connection"
            _problem.value = null
            var st = fetchAll()
            _state.value = st
            while (true) {
                val m = incoming.receiveCatching().getOrNull() ?: break
                if (m.int("op") != 5) continue
                val ev = m["d"] as? JsonObject ?: continue
                val data = ev["eventData"] as? JsonObject ?: JsonObject(emptyMap())
                st = when (ev.str("eventType")) {
                    "InputVolumeMeters" -> { meters(data); continue }
                    "CurrentProgramSceneChanged" -> st.copy(scene = data.str("sceneName"))
                    "SceneListChanged", "SceneCreated", "SceneRemoved", "SceneNameChanged" -> fetchScenes(st)
                    "SceneItemCreated", "SceneItemRemoved", "SceneItemListReindexed", "SceneItemEnableStateChanged" -> {
                        val name = data.str("sceneName")
                        st.copy(scenes = st.scenes.map { if (it.name == name) it.copy(sources = fetchSources(name)) else it })
                    }
                    "InputCreated", "InputRemoved" -> st.copy(inputs = fetchInputs())
                    "InputNameChanged" -> fetchScenes(st.copy(inputs = fetchInputs()))
                    "InputVolumeChanged" -> st.copy(inputs = st.inputs.map { if (it.name == data.str("inputName")) it.copy(db = data.float("inputVolumeDb") ?: it.db) else it })
                    "InputMuteStateChanged" -> st.copy(inputs = st.inputs.map { if (it.name == data.str("inputName")) it.copy(muted = data.bool("inputMuted") == true) else it })
                    "StreamStateChanged" -> st.copy(stream = fetchOutput("GetStreamStatus"))
                    "RecordStateChanged" -> st.copy(record = fetchOutput("GetRecordStatus"))
                    "VirtualcamStateChanged" -> st.copy(vcam = data.bool("outputActive") == true)
                    "ExitStarted" -> break
                    else -> continue
                }
                _state.value = st
            }
            return "OBS closed"
        } finally {
            socket.abort()
        }
    }

    private fun subscriptions(): Int {
        // General, Scenes, Inputs, Outputs, SceneItems; InputVolumeMeters only while a meter is shown.
        val base = (1 shl 0) or (1 shl 2) or (1 shl 3) or (1 shl 6) or (1 shl 7)
        return if (meterInputs.isEmpty()) base else base or (1 shl 16)
    }

    private suspend fun send(msg: JsonObject) {
        val s = ws ?: return
        sendLock.withLock { runCatching { s.sendText(msg.toString(), true).await() } }
    }

    /** Sends a request and waits for its answer: the response data, or failure with OBS's reason. */
    private suspend fun request(type: String, data: JsonObject? = null): Result<JsonObject?> {
        if (ws == null) return Result.failure(Exception("OBS isn't connected"))
        val id = ids.getAndIncrement().toString()
        val answer = CompletableDeferred<JsonObject?>()
        pending[id] = answer
        send(buildJsonObject {
            put("op", 6)
            put("d", buildJsonObject {
                put("requestType", type)
                put("requestId", id)
                if (data != null) put("requestData", data)
            })
        })
        val r = withTimeoutOrNull(5000) { answer.await() }
        pending.remove(id)
        return when {
            r == null -> Result.failure(Exception("OBS didn't answer"))
            r["error"] != null && r.size == 1 -> Result.failure(Exception(r.str("error")))
            else -> Result.success(r)
        }
    }

    private suspend fun get(type: String, data: JsonObject? = null): JsonObject? = request(type, data).getOrNull()

    private fun Result<JsonObject?>.error(): String? = exceptionOrNull()?.message

    private inline fun Result<JsonObject?>.orReturn(onError: (String) -> Nothing): JsonObject? =
        fold({ it }, { onError(it.message ?: "Failed") })

    // --- state ------------------------------------------------------------------------------

    private suspend fun fetchAll(): ObsState {
        val st = fetchScenes(ObsState(connected = true))
        val vcam = get("GetVirtualCamStatus")?.bool("outputActive") == true
        return st.copy(
            inputs = fetchInputs(),
            stream = fetchOutput("GetStreamStatus"),
            record = fetchOutput("GetRecordStatus"),
            vcam = vcam,
        )
    }

    private suspend fun fetchScenes(st: ObsState): ObsState {
        val list = get("GetSceneList") ?: return st
        // OBS lists the highest index at the top.
        val names = list.arr("scenes").map { it.jsonObject }.sortedByDescending { it.int("sceneIndex") ?: 0 }.mapNotNull { it.str("sceneName") }
        return st.copy(scene = list.str("currentProgramSceneName"), scenes = names.map { ObsScene(it, fetchSources(it)) })
    }

    private suspend fun fetchSources(scene: String?): List<ObsSource> {
        if (scene == null) return emptyList()
        val items = get("GetSceneItemList", buildJsonObject { put("sceneName", scene) }) ?: return emptyList()
        return items.arr("sceneItems").map { it.jsonObject }.sortedByDescending { it.int("sceneItemIndex") ?: 0 }
            .mapNotNull { o -> o.str("sourceName")?.let { ObsSource(it, o.bool("sceneItemEnabled") == true) } }
            .distinctBy { it.name }
    }

    /** Inputs with audio (the ones GetInputVolume works for). */
    private suspend fun fetchInputs(): List<ObsInput> {
        val list = get("GetInputList") ?: return emptyList()
        return list.arr("inputs").map { it.jsonObject }.mapNotNull { o ->
            val name = o.str("inputName") ?: return@mapNotNull null
            val q = buildJsonObject { put("inputName", name) }
            val vol = get("GetInputVolume", q) ?: return@mapNotNull null
            val muted = get("GetInputMute", q)?.bool("inputMuted") == true
            ObsInput(name, vol.float("inputVolumeDb") ?: 0f, muted, mic = o.str("inputKind").orEmpty().contains("input_capture"))
        }
    }

    private suspend fun fetchOutput(type: String): ObsOutput {
        val s = get(type) ?: return ObsOutput()
        val active = s.bool("outputActive") == true
        return ObsOutput(active, paused = active && s.bool("outputPaused") == true, ms = if (active) s.long("outputDuration") ?: 0L else 0L)
            .received(nowMs())
    }

    // Meters: peak falls back gradually, and the hold marker stays 1.5 s before it falls.
    private val peaks = HashMap<String, Float>()
    private val holds = HashMap<String, Pair<Float, Long>>()

    private fun meters(data: JsonObject) {
        val want = meterInputs
        if (want.isEmpty()) return
        val now = System.currentTimeMillis()
        val out = HashMap<String, List<Float>>()
        for (e in data.arr("inputs")) {
            val o = e.jsonObject
            val name = o.str("inputName") ?: continue
            if (name !in want) continue
            var mag = 0f
            var peak = 0f
            for (ch in o.arr("inputLevelsMul")) {
                val v = ch.jsonArray
                mag = max(mag, v.getOrNull(0)?.jsonPrimitive?.floatOrNull ?: 0f)
                peak = max(peak, v.getOrNull(1)?.jsonPrimitive?.floatOrNull ?: 0f)
            }
            val level = obsMulToFader(mag)
            val p = max(obsMulToFader(peak), (peaks[name] ?: 0f) - 0.025f).coerceAtLeast(level)
            peaks[name] = p
            val (h, at) = holds[name] ?: (0f to 0L)
            val hold = when {
                p >= h -> { holds[name] = p to now; p }
                now - at > 1500 -> max(p, h - 0.025f).also { holds[name] = it to at }
                else -> h
            }
            out[name] = listOf(level, p, hold).map { (it * 1000).toInt() / 1000f }
        }
        if (out != _levels.value) _levels.value = out
    }

    // --- helpers ----------------------------------------------------------------------------

    private fun b64sha(s: String): String = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()))

    /** Port and password: the local OBS's own settings when [ObsConfig.auto], else the configured ones. */
    private fun resolve(cfg: ObsConfig): Pair<Int, String?> {
        if (cfg.auto) localObsSettings()?.let { return it }
        return cfg.port to cfg.password.ifEmpty { null }
    }

    companion object {
        /** obs-websocket's settings file (native OBS, the Flatpak, macOS, Windows), most recently changed first. */
        private val settingsFiles: List<File> get() {
            val home = System.getProperty("user.home")
            val config = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config"
            val file = "obs-studio/plugin_config/obs-websocket/config.json"
            return listOf(
                File(config, file),
                File(home, ".var/app/com.obsproject.Studio/config/$file"),
                File(home, "Library/Application Support/$file"), // macOS
                File(System.getenv("APPDATA") ?: "$home/AppData/Roaming", file), // Windows
            ).filter { it.isFile }.sortedByDescending { it.lastModified() }
        }

        /** (port, password) from the local OBS, or null if it can't be read. */
        fun localObsSettings(): Pair<Int, String?>? {
            val f = settingsFiles.firstOrNull() ?: return null
            val o = runCatching { Json.parseToJsonElement(f.readText()).jsonObject }.getOrNull() ?: return null
            val port = o.int("server_port") ?: 4455
            val password = if (o.bool("auth_required") == false) null else o.str("server_password")?.ifEmpty { null }
            return port to password
        }

        /** The local OBS's WebSocket server is turned off in its settings (OBS may still be running). */
        fun localServerOff(): Boolean {
            val f = settingsFiles.firstOrNull() ?: return false
            val o = runCatching { Json.parseToJsonElement(f.readText()).jsonObject }.getOrNull() ?: return false
            return o.bool("server_enabled") == false
        }
    }
}

private fun JsonObject.prim(k: String) = this[k] as? JsonPrimitive
private fun JsonObject.str(k: String): String? = prim(k)?.takeIf { it.isString }?.content
private fun JsonObject.int(k: String): Int? = prim(k)?.intOrNull
private fun JsonObject.long(k: String): Long? = prim(k)?.longOrNull
private fun JsonObject.float(k: String): Float? = prim(k)?.floatOrNull
private fun JsonObject.bool(k: String): Boolean? = prim(k)?.booleanOrNull
private fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray) ?: emptyList()

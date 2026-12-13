package dev.ryly.deck.desktop.link

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.desktop.sys.AudioDev
import dev.ryly.deck.desktop.sys.AudioLevel
import dev.ryly.deck.desktop.sys.HostExec
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.Actions
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.DeckJson
import dev.ryly.deck.protocol.DeckMsg
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.Event
import dev.ryly.deck.protocol.KeyNames
import dev.ryly.deck.protocol.PROTOCOL_VERSION
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.protocol.StateKeys
import dev.ryly.deck.protocol.WS_PATH
import dev.ryly.deck.protocol.pairingCode
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.engine.sslConnector
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.origin
import io.ktor.server.routing.routing
import io.ktor.server.websocket.DefaultWebSocketServerSession
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.CloseReason
import io.ktor.websocket.Frame
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.util.Base64
import kotlin.time.Duration.Companion.seconds

/** A deck connected right now. Compose state, updated on the UI thread. */
class DeckConn(val id: String, name: String, val address: String, val protocolVersion: Int = PROTOCOL_VERSION) {
    val incompatibleVersion: Boolean get() = protocolVersion < PROTOCOL_VERSION
    var name by mutableStateOf(name)
    var info by mutableStateOf<DeckInfo?>(null)
    var layout by mutableStateOf<DeckMsg.Layout?>(null)
    var live by mutableStateOf<dev.ryly.deck.protocol.DeckLive?>(null)
    /** The deck's widgets are live ([DeckMsg.Active]); only then does it get meter levels. */
    var active by mutableStateOf(true)
    /** Web widgets as the deck shows them, and those whose source is unreachable. */
    var web by mutableStateOf(DeckMsg.Web())
    /** Picture sources' preview images (base64), by source stateKey. */
    var images by mutableStateOf<Map<String, String>>(emptyMap())
    var plugins by mutableStateOf<List<dev.ryly.deck.web.PluginDto>>(emptyList())
    /** Names of the secrets stored on the deck. */
    var secrets by mutableStateOf<List<String>>(emptyList())
    /** The deck's Home Assistant connections, and the entities it last listed (per instance id). */
    var ha by mutableStateOf(dev.ryly.deck.web.HaStatus())
    var haEntities by mutableStateOf(DeckMsg.HaEntities())
    var haEntitiesByInstance by mutableStateOf<Map<String, DeckMsg.HaEntities>>(emptyMap())

    fun haEntitiesFor(instanceId: String?): DeckMsg.HaEntities {
        val key = instanceId ?: ha.allInstances.firstOrNull()?.id ?: dev.ryly.deck.web.HA_DEFAULT_ID
        return haEntitiesByInstance[key] ?: haEntities.takeIf { it.instanceId == null || it.instanceId == key } ?: DeckMsg.HaEntities()
    }
    /** Messages that must all arrive (edits, results, pairing). */
    internal val out = Channel<PcMsg>(Channel.UNLIMITED)
    /**
     * State that only matters at its newest (audio, media, OBS and its levels, AI usage, commands):
     * one of each waits to go out, so a stalled connection can't pile them up.
     */
    private val latest = java.util.concurrent.ConcurrentHashMap<String, PcMsg>()
    internal val latestReady = Channel<Unit>(Channel.CONFLATED)

    /** Queues [m]: state replaces any older one of its kind still waiting, everything else is kept. */
    internal fun post(m: PcMsg) {
        val kind = when (m) {
            is PcMsg.State -> "state:${m.key}"
            is PcMsg.Obs -> "obs"
            is PcMsg.ObsLevels -> "levels"
            is PcMsg.Ai -> "ai"
            is PcMsg.Commands -> "commands"
            is PcMsg.Installed -> "installed"
            else -> null
        }
        if (kind == null) { out.trySend(m); return }
        latest[kind] = m
        latestReady.trySend(Unit)
    }

    /** Takes the waiting state messages. */
    internal fun takeLatest(): List<PcMsg> = latest.keys.toList().mapNotNull { latest.remove(it) }
    internal var session: DefaultWebSocketServerSession? = null
    /** Combos held down by this deck (hold-to-press), released if it disconnects mid-hold. */
    internal val held = mutableSetOf<String>()
    val viaUsb get() = address == "127.0.0.1" || address == "::1" || address == "0:0:0:0:0:0:0:1" || address == "localhost"
}

class PairRequest(val deckName: String, val code: String) {
    internal val decision = CompletableDeferred<Boolean>()
    fun answer(ok: Boolean) { decision.complete(ok) }
}

data class LogEntry(val time: Long, val text: String, val ok: Boolean = true)

/**
 * The desktop side of the deck link: TLS WebSocket server, pairing, action dispatch and the state
 * the UI shows. One per process.
 */
class Hub(private val scope: CoroutineScope) {
    var config by mutableStateOf(ConfigStore.load()); private set
    val tls = TlsIdentity.loadOrCreate()
    val audio = Platform.audio()
    val keys = Platform.keys()
    val media = Platform.media()
    val obs = ObsLink(scope) { config.obs }
    val ai = AiUsage(scope) { config.ai }
    /** Installed plugins: run here, reached by decks through [relay]. */
    val plugins = dev.ryly.deck.desktop.plugins.PluginManager(scope) { config.pcId }
    private val relay = dev.ryly.deck.desktop.plugins.Relay(plugins) { id, token -> deckAllowed(id, token) }

    val decks = mutableStateListOf<DeckConn>()
    val pairing = mutableStateListOf<PairRequest>()
    val log = mutableStateListOf<LogEntry>()
    var serverProblem by mutableStateOf<String?>(null); private set
    /** Bumped when the window should come to the front (a deck wants to pair or asks for setup). */
    var attention by mutableStateOf(0); private set
    /** What still needs setting up here ([neededSetup]), as decks are told. */
    var setupNeeds by mutableStateOf<List<dev.ryly.deck.protocol.SetupNeed>>(emptyList()); private set
    /** The setup being walked through ([SetupIds]), shown as a popup over the window. */
    var setupOpen by mutableStateOf<String?>(null)

    /** An installed plugin's page a deck asked for; the window shows it, then clears this. */
    var pluginAsked by mutableStateOf<String?>(null)

    /** Shows the setup for [id] in front of everything (from the editor, or a deck asking), or an installed plugin's page. */
    fun openSetup(id: String) {
        if (id.startsWith(dev.ryly.deck.protocol.PLUGIN_SETUP_PREFIX)) pluginAsked = id.removePrefix(dev.ryly.deck.protocol.PLUGIN_SETUP_PREFIX) else setupOpen = id
        attention++
    }

    /**
     * The window is open: decks keep their widgets live so the editor shows them as they are
     * ([PcMsg.Watching]). Set by the app as the window opens and closes.
     */
    var watching = false
        set(on) {
            if (field == on) return
            field = on
            broadcast(PcMsg.Watching(on))
        }

    private val mdns = Mdns()
    private val adb = AdbReverse()
    private var server: io.ktor.server.engine.EmbeddedServer<*, *>? = null

    fun start() {
        audio.start(scope)
        keys.start()
        media.start(scope)
        forward(audio.sink, StateKeys.SINK)
        forward(audio.source, StateKeys.SOURCE)
        scope.launch {
            media.state.collect { m -> broadcast(PcMsg.State(StateKeys.MEDIA, m.progress, m.playing, m.durationMs)) }
        }
        obs.start()
        // OBS changes come in bursts (a fader dragged in OBS): at most 20 updates a second, the latest.
        scope.launch {
            obs.state.collect { s ->
                broadcast(PcMsg.Obs(s.sent(nowMs())))
                kotlinx.coroutines.delay(50)
            }
        }
        scope.launch { obs.levels.collect { l -> decks.toList().filter { it.active }.forEach { it.post(PcMsg.ObsLevels(l)) } } }
        ai.start()
        scope.launch { ai.state.collect { broadcast(PcMsg.Ai(it)) } }
        plugins.start()
        scope.launch {
            androidx.compose.runtime.snapshotFlow { plugins.forDecks() }.distinctUntilChanged().collect { broadcast(PcMsg.Installed(it)) }
        }
        scope.launch {
            combine(keys.problem, media.needsTool) { p, m -> neededSetup(p, m) }.distinctUntilChanged().collect {
                withContext(Dispatchers.Main) { setupNeeds = it }
                broadcast(PcMsg.Setup(it))
            }
        }
        startServer()
        mdns.start(scope, config.name, config.port, config.pcId, tls.fingerprint)
        if (config.adbReverse) adb.start(scope, config.port)
    }

    fun stop() {
        plugins.stopAll()
        obs.stop()
        ai.stop()
        adb.stop()
        mdns.stop()
        keys.close()
        runCatching { server?.stop(200, 500) }
    }

    /**
     * Troubleshooting (tray menu): reloads the config from disk, drops every deck connection (the
     * decks reconnect), and restarts mDNS, adb reverse and uinput. The server is only started
     * again if it failed: Ktor's Netty engine can't be restarted in the same process.
     */
    fun reload() = scope.launch(Dispatchers.IO) {
        adb.stop()
        mdns.stop()
        keys.close()
        withContext(Dispatchers.Main) { config = ConfigStore.load() }
        decks.toList().forEach { d -> d.session?.let { s -> launch { runCatching { s.close(CloseReason(CloseReason.Codes.GOING_AWAY, "reload")) } } } }
        keys.start()
        obs.restart()
        ai.restart()
        if (server == null) withContext(Dispatchers.Main) { serverProblem = null; startServer() }
        mdns.start(scope, config.name, config.port, config.pcId, tls.fingerprint)
        if (config.adbReverse) adb.start(scope, config.port)
        note("Reloaded")
    }

    fun updateConfig(f: (DesktopConfig) -> DesktopConfig) {
        val c = f(config)
        if (c == config) return
        config = c
        ConfigStore.save(c)
    }

    // --- UI actions -------------------------------------------------------------------------

    fun edit(deck: DeckConn, op: EditOp) {
        if (deck.incompatibleVersion) return
        deck.out.trySend(PcMsg.Edit(op))
    }

    /** Anything else for the deck: secrets, plugins, images, refreshes. */
    fun send(deck: DeckConn, m: PcMsg) { deck.post(m) }

    fun saveCommand(cmd: CommandDto) {
        updateConfig { c -> c.copy(commands = if (c.commands.any { it.id == cmd.id }) c.commands.map { if (it.id == cmd.id) cmd else it } else c.commands + cmd) }
        broadcast(PcMsg.Commands(config.commands))
    }

    fun deleteCommand(id: String) {
        updateConfig { c -> c.copy(commands = c.commands.filter { it.id != id }) }
        broadcast(PcMsg.Commands(config.commands))
    }

    /** Runs a command now, as if pressed on the deck (the Commands screen's play button). */
    fun testCommand(cmd: CommandDto) = scope.launch { runCommand(cmd) }

    fun unpair(id: String) {
        updateConfig { c -> c.copy(decks = c.decks.filter { it.id != id }) }
        decks.filter { it.id == id }.forEach { it.out.trySend(PcMsg.Denied("Unpaired on ${config.name}", unpaired = true)) }
    }

    fun rename(name: String) {
        val before = config.name
        updateConfig { it.copy(name = name.trim().ifBlank { it.name }) }
        if (config.name == before) return
        mdns.restart(config.name)
        // Connected decks take the name from Welcome, which they accept at any time.
        broadcast(PcMsg.Welcome(config.pcId, config.name, Platform.os, commands = config.commands))
    }

    fun setObs(c: ObsConfig) {
        updateConfig { it.copy(obs = c) }
        obs.restart()
    }

    fun setAi(c: AiConfig) {
        updateConfig { it.copy(ai = c) }
        ai.restart()
    }

    fun setAdbReverse(on: Boolean) {
        updateConfig { it.copy(adbReverse = on) }
        if (on) adb.start(scope, config.port) else adb.stop()
    }

    private fun note(text: String, ok: Boolean = true) = scope.launch(Dispatchers.Main) {
        log.add(0, LogEntry(System.currentTimeMillis(), text, ok))
        while (log.size > 200) log.removeAt(log.lastIndex)
    }

    // --- server -----------------------------------------------------------------------------

    private fun startServer() {
        runCatching {
            server = embeddedServer(
                Netty,
                configure = {
                    sslConnector(tls.keyStore, TlsIdentity.ALIAS, { TlsIdentity.PASSWORD }, { TlsIdentity.PASSWORD }) {
                        host = "0.0.0.0"
                        port = config.port
                    }
                },
            ) {
                install(WebSockets) {
                    pingPeriod = 10.seconds
                    timeout = 25.seconds
                    maxFrameSize = 4L * 1024 * 1024
                }
                routing {
                    webSocket(WS_PATH) { session(this, call.request.origin.remoteHost) }
                    relay.install(this)
                }
            }.also { it.start(wait = false) }
        }.onFailure { server = null; serverProblem = "Can't listen on port ${config.port}: ${it.message}" }
    }

    /** A paired deck, by its id and pairing token (the plugin relay's check). */
    private fun deckAllowed(id: String?, token: String?): Boolean {
        if (id == null || token == null) return false
        val known = config.decks.find { it.id == id } ?: return false
        return java.security.MessageDigest.isEqual(known.tokenHash.toByteArray(), sha256Hex(token).toByteArray())
    }

    private suspend fun DefaultWebSocketServerSession.sendMsg(m: PcMsg) =
        send(Frame.Text(DeckJson.encodeToString(PcMsg.serializer(), m)))

    private suspend fun DefaultWebSocketServerSession.receiveMsg(): DeckMsg? {
        while (true) {
            val f = incoming.receiveCatching().getOrNull() ?: return null
            if (f !is Frame.Text) continue
            return runCatching { DeckJson.decodeFromString(DeckMsg.serializer(), f.readText()) }.getOrNull() ?: continue
        }
    }

    private suspend fun session(ws: DefaultWebSocketServerSession, address: String) = with(ws) {
        val hello = withTimeoutOrNull(10.seconds) { receiveMsg() } as? DeckMsg.Hello ?: return@with close()
        val known = config.decks.find { it.id == hello.deviceId }
        val token = hello.token
        val trusted = known != null && token != null &&
            java.security.MessageDigest.isEqual(known.tokenHash.toByteArray(), sha256Hex(token).toByteArray())
        if (!trusted) {
            val deckNonce = hello.nonce
            if (deckNonce == null) {
                sendMsg(PcMsg.Denied("Not paired with ${config.name}"))
                return@with close(CloseReason(CloseReason.Codes.NORMAL, "not paired"))
            }
            if (!pair(this, hello, deckNonce)) return@with
        }
        val conn = DeckConn(hello.deviceId, hello.name, address, hello.version).also { it.session = this }
        if (known != null && known.name != hello.name) {
            updateConfig { c -> c.copy(decks = c.decks.map { if (it.id == known.id) it.copy(name = hello.name) else it }) }
        }
        sendMsg(PcMsg.Welcome(config.pcId, config.name, Platform.os, commands = config.commands))
        audio.sink.value?.let { sendMsg(state(StateKeys.SINK, it)) }
        audio.source.value?.let { sendMsg(state(StateKeys.SOURCE, it)) }
        media.state.value.let { sendMsg(PcMsg.State(StateKeys.MEDIA, it.progress, it.playing, it.durationMs)) }
        sendMsg(PcMsg.Obs(obs.state.value.sent(nowMs())))
        sendMsg(PcMsg.Ai(ai.state.value))
        sendMsg(PcMsg.Setup(setupNeeds))
        sendMsg(PcMsg.Installed(plugins.forDecks()))
        if (watching) sendMsg(PcMsg.Watching(true))
        withContext(Dispatchers.Main) {
            decks.removeAll { it.id == conn.id }
            decks.add(conn)
        }
        note("${conn.name} connected${if (conn.viaUsb) " over USB" else ""}")
        val writer = launch {
            while (true) {
                val m = select<PcMsg?> {
                    conn.out.onReceive { it }
                    conn.latestReady.onReceive { null }
                }
                if (m == null) { conn.takeLatest().forEach { sendMsg(it) }; continue }
                sendMsg(m)
                if (m is PcMsg.Denied) { close(CloseReason(CloseReason.Codes.NORMAL, m.reason)); break }
            }
        }
        try {
            while (true) {
                val m = receiveMsg() ?: break
                handle(conn, m)
            }
        } finally {
            writer.cancel()
            synchronized(conn.held) { conn.held.forEach(keys::release); conn.held.clear() }
            withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) { decks.remove(conn); updateMeters() }
            note("${conn.name} disconnected")
        }
    }

    /** Shows the code on both screens and waits (2 min max) for the user's answer here. */
    private suspend fun pair(ws: DefaultWebSocketServerSession, hello: DeckMsg.Hello, deckNonce: String): Boolean = with(ws) {
        val pcNonce = randomToken(12)
        sendMsg(PcMsg.PairPending(pcNonce, config.pcId, config.name))
        val req = PairRequest(hello.name, pairingCode(tls.fingerprint, deckNonce, pcNonce))
        withContext(Dispatchers.Main) { pairing.add(req); attention++ }
        val ok = try {
            withTimeoutOrNull(120.seconds) {
                select {
                    req.decision.onAwait { it }
                    // The deck gave up (left the screen, cancelled): stop asking.
                    incoming.onReceiveCatching { false }
                }
            } ?: false
        } finally {
            withContext(Dispatchers.Main + kotlinx.coroutines.NonCancellable) { pairing.remove(req) }
        }
        if (!ok) {
            runCatching { sendMsg(PcMsg.Denied("Pairing declined on ${config.name}")) }
            close(CloseReason(CloseReason.Codes.NORMAL, "declined"))
            return@with false
        }
        val token = randomToken(32)
        updateConfig { c ->
            c.copy(decks = c.decks.filter { it.id != hello.deviceId } + PairedDeck(hello.deviceId, hello.name, sha256Hex(token), System.currentTimeMillis()))
        }
        sendMsg(PcMsg.Paired(token))
        note("Paired ${hello.name}")
        true
    }

    private suspend fun handle(conn: DeckConn, m: DeckMsg) {
        when (m) {
            is DeckMsg.Info -> withContext(Dispatchers.Main) { conn.info = m.info }
            is DeckMsg.Layout -> withContext(Dispatchers.Main) { conn.layout = m; updateMeters() }
            is DeckMsg.Live -> withContext(Dispatchers.Main) { conn.live = m.live }
            is DeckMsg.Active -> withContext(Dispatchers.Main) { conn.active = m.on; updateMeters() }
            is DeckMsg.Invoke -> invoke(conn, m)
            is DeckMsg.SaveCommand -> withContext(Dispatchers.Main) { saveCommand(m.command) }
            is DeckMsg.DeleteCommand -> withContext(Dispatchers.Main) { deleteCommand(m.id) }
            is DeckMsg.Web -> withContext(Dispatchers.Main) { conn.web = m }
            is DeckMsg.Image -> withContext(Dispatchers.Main) { conn.images = if (m.data == null) conn.images - m.key else conn.images + (m.key to m.data!!) }
            is DeckMsg.Plugins -> withContext(Dispatchers.Main) { conn.plugins = m.plugins }
            is DeckMsg.Secrets -> withContext(Dispatchers.Main) { conn.secrets = m.names }
            is DeckMsg.Ha -> withContext(Dispatchers.Main) { conn.ha = m.status }
            is DeckMsg.HaEntities -> withContext(Dispatchers.Main) {
                conn.haEntities = m
                val key = m.instanceId ?: conn.ha.allInstances.firstOrNull()?.id ?: dev.ryly.deck.web.HA_DEFAULT_ID
                conn.haEntitiesByInstance = conn.haEntitiesByInstance + (key to m)
            }
            is DeckMsg.OpenSetup -> withContext(Dispatchers.Main) { openSetup(m.id) }
            is DeckMsg.Hello -> {}
        }
    }

    // --- actions ----------------------------------------------------------------------------

    private fun invoke(conn: DeckConn, m: DeckMsg.Invoke) {
        val dev = if (m.params["dev"] == "source") AudioDev.SOURCE else AudioDev.SINK
        when (m.action) {
            Actions.VOLUME -> m.value?.let { audio.setVolume(dev, it) }
            Actions.MUTE -> if (m.event == Event.PRESS) audio.toggleMute(dev)
            Actions.COMMAND -> if (m.event == Event.PRESS) {
                val cmd = config.commands.find { it.id == m.params["id"] }
                if (cmd == null) reply(conn, m.id, false, "Unknown command") else scope.launch { reply(conn, m.id, runCommand(cmd)) }
            }
            Actions.KEYS -> {
                val combo = KeyNames.normalize(m.params["keys"].orEmpty()) ?: return reply(conn, m.id, false, "Unknown keys")
                if (m.params["hold"] == "1") {
                    when (m.event) {
                        Event.PRESS -> { synchronized(conn.held) { conn.held += combo }; keys.press(combo) }
                        Event.RELEASE -> { synchronized(conn.held) { conn.held -= combo }; keys.release(combo) }
                        Event.VALUE -> {}
                    }
                } else if (m.event == Event.PRESS) {
                    keys.tap(combo)
                }
            }
            Actions.TEXT -> if (m.event == Event.PRESS) m.params["text"]?.let { scope.launch { keys.type(it) } }
            Actions.MEDIA_PLAY_PAUSE -> if (m.event == Event.PRESS) media.playPause()
            Actions.MEDIA_NEXT -> if (m.event == Event.PRESS) media.next()
            Actions.MEDIA_PREVIOUS -> if (m.event == Event.PRESS) media.previous()
            Actions.MEDIA_SEEK -> m.value?.let { media.seek(it) }
            Actions.OBS_VOLUME -> {
                val input = m.params["input"]
                val v = m.value
                if (input != null && v != null) obs.setVolume(input, v)
            }
            Actions.OBS_SCENE, Actions.OBS_SOURCE, Actions.OBS_MUTE, Actions.OBS_STREAM, Actions.OBS_RECORD, Actions.OBS_VCAM ->
                if (m.event == Event.PRESS) scope.launch {
                    val p = m.params
                    // Each returns an error message, or null when OBS took it.
                    val scene = p["scene"]
                    val source = p["source"]
                    val input = p["input"]
                    val error = when (m.action) {
                        Actions.OBS_SCENE -> if (scene != null) obs.setScene(scene) else "No scene"
                        Actions.OBS_SOURCE -> if (scene != null && source != null) obs.toggleSource(scene, source) else "No source"
                        Actions.OBS_MUTE -> if (input != null) obs.toggleMute(input) else "No input"
                        Actions.OBS_STREAM -> obs.toggleStream()
                        Actions.OBS_RECORD -> obs.toggleRecord()
                        else -> obs.toggleVirtualCam()
                    }
                    if (error != null) { reply(conn, m.id, false, error); note("OBS: $error", false) }
                }
            else -> reply(conn, m.id, false, "Unknown action ${m.action}")
        }
    }

    private fun reply(conn: DeckConn, id: Long, r: Pair<Boolean, String?>) = reply(conn, id, r.first, r.second)
    private fun reply(conn: DeckConn, id: Long, ok: Boolean, message: String?) { conn.out.trySend(PcMsg.Result(id, ok, message)) }

    /** Runs through the shell ([Platform.shell]); waits up to 3 s for the exit code, longer-running commands count as started. */
    private suspend fun runCommand(cmd: CommandDto): Pair<Boolean, String?> {
        if (!config.allowCommands) return (false to "Commands are turned off").also { note("Blocked: ${cmd.name}", false) }
        val r = HostExec.launch(*Platform.shell(cmd.command), waitMs = 3000)
        val ok = r.code == null || r.code == 0
        note(if (ok) "Ran ${cmd.name}" else "${cmd.name} failed (${r.code}): ${r.stderr.take(120)}", ok)
        return ok to (if (ok) null else r.stderr.lineSequence().firstOrNull { it.isNotBlank() } ?: "Exit ${r.code}")
    }

    private fun forward(flow: StateFlow<AudioLevel?>, key: String) = scope.launch {
        flow.collect { lvl -> if (lvl != null) broadcast(state(key, lvl)) }
    }

    private fun state(key: String, l: AudioLevel) = PcMsg.State(key, l.volume, l.muted)

    /** Mixer widgets with a meter, on any connected deck that's live: only their levels are sent. */
    private fun updateMeters() {
        val inputs = decks.toList().filter { it.active }.flatMap { it.layout?.layout?.widgets.orEmpty() }
            .flatMap { w ->
                when (val v = w.visual) {
                    is dev.ryly.deck.data.Visual.Slider -> if (v.showMeter) listOf(v.source) else emptyList()
                    is dev.ryly.deck.data.Visual.Stack -> v.leafItems.filterIsInstance<dev.ryly.deck.data.StackItem.Slider>()
                        .filter { it.showMeter }.map { it.source }
                    else -> emptyList()
                }
            }
            .mapNotNull { src ->
                val obsSrc = src as? dev.ryly.deck.data.Source.Obs ?: return@mapNotNull null
                if (obsSrc.desk == config.pcId && obsSrc.what == dev.ryly.deck.data.ObsControl.INPUT) obsSrc.name else null
            }
            .toSet()
        obs.setMeterInputs(inputs)
    }

    private fun broadcast(m: PcMsg) { decks.toList().forEach { it.post(m) } }

    private companion object {
        val random = SecureRandom()
        fun randomToken(bytes: Int): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(bytes).also(random::nextBytes))
    }
}

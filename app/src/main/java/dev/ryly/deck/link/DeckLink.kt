package dev.ryly.deck.link

import android.annotation.SuppressLint
import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.protocol.Actions
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.DEFAULT_PORT
import dev.ryly.deck.protocol.DeckJson
import dev.ryly.deck.protocol.DeckMsg
import dev.ryly.deck.protocol.EditOp
import dev.ryly.deck.protocol.Event
import dev.ryly.deck.protocol.MDNS_TYPE
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.PROTOCOL_VERSION
import dev.ryly.deck.protocol.obsFaderToDb
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.protocol.WS_PATH
import dev.ryly.deck.protocol.certFingerprint
import dev.ryly.deck.protocol.pairingCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.InetSocketAddress
import java.net.Socket
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager

enum class LinkStatus { OFFLINE, CONNECTING, ONLINE }

/** A desktop seen on the network (mDNS) or over USB (adb reverse). */
data class FoundPc(val id: String?, val name: String, val host: String, val port: Int, val usb: Boolean = false)

/** Live state of one paired desktop, as Compose state. */
class PcConn(pc: PairedPc) {
    var pc by mutableStateOf(pc); internal set
    var status by mutableStateOf(LinkStatus.OFFLINE); internal set
    /** Peer protocol version reported in Welcome; edits from < PROTOCOL_VERSION are refused. */
    var protocolVersion by mutableStateOf(0); internal set
    var commands by mutableStateOf<List<CommandDto>>(emptyList()); internal set
    /** StateKeys -> (value, on). */
    val values = mutableStateMapOf<String, Pair<Float?, Boolean?>>()
    /** StateKeys -> extra (e.g. media duration in ms). */
    val extras = mutableStateMapOf<String, Long?>()
    var viaUsb by mutableStateOf(false); internal set
    /** The desktop's OBS (empty while it, or OBS, is offline). */
    var obs by mutableStateOf(ObsState()); internal set
    /** OBS meters: input -> [level, peak, hold]. Read while drawing only. */
    var obsLevels by mutableStateOf<Map<String, List<Float>>>(emptyMap()); internal set
    /** AI usage the desktop reads from its CLIProxyAPI hub (empty while it's offline). */
    var ai by mutableStateOf(dev.ryly.deck.protocol.AiState()); internal set
    /** The desktop's window is open ([PcMsg.Watching]): its editor shows the deck's widgets live. */
    var watching by mutableStateOf(false); internal set
    /** What still needs setting up on the desktop before some of its widgets work ([PcMsg.Setup]). */
    var setup by mutableStateOf<List<dev.ryly.deck.protocol.SetupNeed>>(emptyList()); internal set
    /** Plugins installed on the desktop ([PcMsg.Installed]); kept while it's offline, so their widgets keep their look. */
    var installed by mutableStateOf<List<dev.ryly.deck.web.InstalledPlugin>>(emptyList()); internal set
    /** Where the current connection goes (127.0.0.1 over USB), for the plugin relay. */
    @Volatile internal var address: Pair<String, Int>? = null
    internal var socket: WebSocket? = null
    internal var job: Job? = null
    internal val kick = Channel<Unit>(Channel.CONFLATED)
}

/**
 * A desktop's plugin relay as reachable now: [hostPort] of its connection, its pinned certificate
 * ([ssl], [trust]), and this deck's id and token, which the relay checks.
 */
class RelayConn(
    val hostPort: String,
    val fingerprint: String,
    val ssl: javax.net.ssl.SSLSocketFactory,
    val trust: X509TrustManager,
    val deckId: String,
    val token: String,
)

/** Pairing in progress; [code] appears once the desktop answers. */
class Pairing(val target: FoundPc) {
    var code by mutableStateOf<String?>(null); internal set
    var pcName by mutableStateOf(target.name); internal set
    /** Set when it failed or was declined. */
    var error by mutableStateOf<String?>(null); internal set
    var done by mutableStateOf(false); internal set
    internal var socket: WebSocket? = null
}

/**
 * The deck's side of the desktop link (see protocol/). Keeps a TLS WebSocket open to every paired
 * desktop, trying USB (adb reverse at 127.0.0.1) first, then the address mDNS found. Sends layout
 * snapshots and actions; receives edits and live state. All state changes happen on the main thread.
 */
class DeckLink(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onEdit: (EditOp) -> Unit,
    /** Messages for the rest of the deck: secrets, plugins, images, refreshes. */
    private val onMessage: (PcMsg) -> Unit = {},
) {
    private val store = PcStore(context)
    val deviceId get() = store.deviceId

    // Plain lists in one state each: the view model (and this) may be created inside a composition,
    // where state objects can't be written, so nothing here may mutate state during construction.
    var pcs by mutableStateOf(store.load().map(::PcConn)); private set
    val found = mutableStateListOf<FoundPc>()
    var pairing by mutableStateOf<Pairing?>(null); private set

    /** Widget ids whose last action failed, with when, so the widget can flash. */
    val failed = mutableStateMapOf<Long, Long>()

    private var info: DeckMsg.Info? = null
    private var layout: DeckMsg.Layout? = null
    private var live: DeckMsg.Live? = null
    /** Other state desktops get on connect and on change (web states, images, plugins), by key. */
    private val retained = linkedMapOf<String, DeckMsg>()
    private val ids = AtomicLong(1)
    private val invokeWidget = mutableMapOf<Long, Long>()

    fun start() {
        pcs.forEach(::connectLoop)
    }

    private var probeJob: Job? = null

    /**
     * Looks for desktops (mDNS, and USB) only while Deck is on screen. In the background, paired
     * desktops stay connected and reconnect to their last address; coming back looks again at once.
     */
    fun setForeground(on: Boolean) {
        if (!on) {
            stopDiscovery()
            probeJob?.cancel()
            probeJob = null
            // Nothing reports a desktop leaving while discovery is off.
            found.removeAll { !it.usb }
            return
        }
        startDiscovery()
        if (probeJob?.isActive == true) return
        // Probe for a desktop reachable over USB (adb reverse), so it can be paired without Wi-Fi.
        probeJob = scope.launch {
            pcs.filter { it.status == LinkStatus.OFFLINE }.forEach { it.kick.trySend(Unit) }
            while (isActive) {
                val open = withContext(Dispatchers.IO) {
                    runCatching { Socket().use { it.connect(InetSocketAddress("127.0.0.1", DEFAULT_PORT), 300) }; true }.getOrDefault(false)
                }
                val usb = FoundPc(null, "USB", "127.0.0.1", DEFAULT_PORT, usb = true)
                if (open && found.none { it.usb }) found.add(usb) else if (!open) found.removeAll { it.usb }
                if (open) pcs.filter { it.status == LinkStatus.OFFLINE }.forEach { it.kick.trySend(Unit) }
                delay(4000)
            }
        }
    }

    fun stop() {
        stopDiscovery()
        pcs.forEach { it.job?.cancel(); it.socket?.close(1000, null) }
    }

    fun pc(id: String?): PcConn? = pcs.find { it.pc.id == id }

    // --- outgoing ---------------------------------------------------------------------------

    fun setInfo(i: DeckMsg.Info) { info = i; online().forEach { send(it, i) } }

    fun pushLive(l: DeckMsg.Live) {
        if (l == live) return
        live = l
        online().forEach { send(it, l) }
    }

    fun pushLayout(l: DeckMsg.Layout) {
        if (l == layout) return
        layout = l
        online().filter { it.protocolVersion >= PROTOCOL_VERSION }.forEach { send(it, l) }
    }

    /** Sends [m] to connected desktops if it changed, and to every desktop that connects later. */
    fun retain(key: String, m: DeckMsg) {
        if (retained[key] == m) return
        retained[key] = m
        online().forEach { send(it, m) }
    }

    /** Stops sending [key] to desktops that connect later (after a last [m] to the connected ones). */
    fun drop(key: String, m: DeckMsg? = null) {
        if (retained.remove(key) != null && m != null) online().forEach { send(it, m) }
    }

    /** Runs [action] on desktop [pcId]; [widget] gets flagged if it fails. */
    fun invoke(pcId: String?, widget: Long, action: String, params: Map<String, String> = emptyMap(), event: Event = Event.PRESS, value: Float? = null) {
        val c = pc(pcId)?.takeIf { it.status == LinkStatus.ONLINE } ?: return
        val id = ids.getAndIncrement()
        invokeWidget[id] = widget
        if (invokeWidget.size > 200) invokeWidget.keys.take(100).forEach(invokeWidget::remove)
        send(c, DeckMsg.Invoke(id, action, params, event, value))
    }

    /** (desktop, action, dev) -> (widget, value): the latest value for each target. */
    private val pendingValues = mutableMapOf<Triple<String, String, String>, Pair<Long, Float>>()
    private var valueJob: Job? = null

    /** Slider values: at most one per ~30 ms per target, always the latest. */
    fun value(pcId: String?, widget: Long, action: String, dev: String, v: Float, stateKey: String) {
        val c = pc(pcId) ?: return
        c.values[stateKey] = v to c.values[stateKey]?.second // optimistic, so the slider doesn't lag
        queueValue(pcId!!, widget, action, dev, v)
    }

    /** An OBS input's fader position (0..1), coalesced like [value]. */
    fun obsVolume(pcId: String?, widget: Long, input: String, v: Float) {
        val c = pc(pcId) ?: return
        c.obs = c.obs.copy(inputs = c.obs.inputs.map { if (it.name == input) it.copy(db = obsFaderToDb(v)) else it })
        queueValue(pcId!!, widget, Actions.OBS_VOLUME, input, v)
    }

    private fun queueValue(pcId: String, widget: Long, action: String, dev: String, v: Float) {
        pendingValues[Triple(pcId, action, dev)] = widget to v
        if (valueJob?.isActive == true) return
        valueJob = scope.launch {
            while (pendingValues.isNotEmpty()) {
                val batch = pendingValues.toMap()
                pendingValues.clear()
                batch.forEach { (k, wv) ->
                    val (wid, value) = wv
                    val params = when {
                        k.third.isEmpty() -> emptyMap()
                        k.second == Actions.OBS_VOLUME -> mapOf("input" to k.third)
                        else -> mapOf("dev" to k.third)
                    }
                    invoke(k.first, wid, k.second, params, Event.VALUE, value)
                }
                delay(33)
            }
        }
    }

    /** Asks the desktop to show its window and walk through setting up [id] ([dev.ryly.deck.protocol.SetupNeed.id]). */
    fun openSetup(pcId: String, id: String) {
        val c = pc(pcId) ?: return
        send(c, DeckMsg.OpenSetup(id))
    }

    fun saveCommand(pcId: String, cmd: CommandDto) {
        val c = pc(pcId) ?: return
        c.commands = c.commands.filter { it.id != cmd.id } + cmd
        send(c, DeckMsg.SaveCommand(cmd))
    }

    fun unpair(id: String) {
        val c = pc(id) ?: return
        c.job?.cancel()
        c.socket?.close(1000, "unpaired")
        pcs = pcs - c
        persist()
    }

    private fun online() = pcs.filter { it.status == LinkStatus.ONLINE }

    // --- plugin relay -----------------------------------------------------------------------

    private val relaySsl = mutableMapOf<String, Pair<javax.net.ssl.SSLSocketFactory, X509TrustManager>>()

    /**
     * How to reach desktop [pcId]'s plugin relay right now, over the same address and pinned
     * certificate as its connection; null while it's offline. Any thread.
     */
    fun relay(pcId: String): RelayConn? {
        val c = pcs.find { it.pc.id == pcId }?.takeIf { it.status == LinkStatus.ONLINE } ?: return null
        val (host, port) = c.address ?: return null
        val fp = c.pc.fingerprint
        val (ssl, trust) = synchronized(relaySsl) {
            relaySsl.getOrPut(fp) {
                val t = PinningTrustManager(fp)
                SSLContext.getInstance("TLS").apply { init(null, arrayOf(t), SecureRandom()) }.socketFactory to t
            }
        }
        val hostPort = if (':' in host) "[${host.substringBefore('%')}]:$port" else "$host:$port"
        return RelayConn(hostPort, fp, ssl, trust, store.deviceId, c.pc.token)
    }

    /** Some desktop's window is open, so the deck keeps its widgets live for its editor. */
    val watched: Boolean get() = pcs.any { it.watching && it.status == LinkStatus.ONLINE }

    private fun send(c: PcConn, m: DeckMsg) {
        c.socket?.send(DeckJson.encodeToString(DeckMsg.serializer(), m))
    }

    private fun persist() = store.save(pcs.map { it.pc })

    // --- connections ------------------------------------------------------------------------

    private sealed interface WsEvent {
        data class Open(val ws: WebSocket, val fingerprint: String?) : WsEvent
        data class Message(val msg: PcMsg) : WsEvent
        data class Closed(val reason: String?) : WsEvent
    }

    /** Opens a socket; events arrive on the returned channel. [expect] pins the certificate (null = record it). */
    private fun open(host: String, port: Int, expect: String?): Pair<WebSocket, Channel<WsEvent>> {
        val events = Channel<WsEvent>(Channel.UNLIMITED)
        val trust = PinningTrustManager(expect)
        val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), SecureRandom()) }
        val client = OkHttpClient.Builder()
            .sslSocketFactory(ssl.socketFactory, trust)
            .hostnameVerifier { _, _ -> true } // identity is the pinned certificate, not a hostname
            .connectTimeout(3, TimeUnit.SECONDS)
            .pingInterval(10, TimeUnit.SECONDS)
            .build()
        val ws = client.newWebSocket(
            // mDNS can resolve to IPv6, which needs brackets (and can't carry a zone) in a URL.
            Request.Builder().url("wss://${if (':' in host) "[${host.substringBefore('%')}]" else host}:$port$WS_PATH").build(),
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) { events.trySend(WsEvent.Open(webSocket, trust.seen)) }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { DeckJson.decodeFromString(PcMsg.serializer(), text) }.getOrNull()?.let { events.trySend(WsEvent.Message(it)) }
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); events.trySend(WsEvent.Closed(reason)) }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { events.trySend(WsEvent.Closed(reason)) }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { events.trySend(WsEvent.Closed(t.message)) }
            },
        )
        client.dispatcher.executorService.shutdown() // threads end once the socket is done
        return ws to events
    }

    private fun connectLoop(c: PcConn) {
        c.job?.cancel()
        c.job = scope.launch {
            var backoff = 1000L
            while (isActive) {
                val candidates = buildList {
                    add(Triple("127.0.0.1", DEFAULT_PORT, true))
                    found.find { it.id == c.pc.id && !it.usb }?.let { add(Triple(it.host, it.port, false)) }
                    c.pc.host?.let { h -> if (none { it.first == h }) add(Triple(h, c.pc.port, false)) }
                }
                var connected = false
                for ((host, port, usb) in candidates) {
                    c.status = LinkStatus.CONNECTING
                    if (session(c, host, port, usb)) { connected = true; break }
                }
                c.status = LinkStatus.OFFLINE
                c.socket = null
                c.address = null
                c.obs = ObsState()
                c.obsLevels = emptyMap()
                c.ai = dev.ryly.deck.protocol.AiState()
                c.watching = false
                if (connected) backoff = 1000L
                // Wait, but wake early when discovery or the USB probe sees something new.
                withTimeoutOrNull(backoff) { c.kick.receive() }
                backoff = (backoff * 2).coerceAtMost(30_000L)
            }
        }
    }

    /** One connection attempt; returns true if it got online (and has now ended). */
    private suspend fun session(c: PcConn, host: String, port: Int, usb: Boolean): Boolean {
        val (ws, events) = runCatching { open(host, port, c.pc.fingerprint) }.getOrElse { return false }
        var online = false
        try {
            while (true) {
                val e = withTimeoutOrNull(if (online) Long.MAX_VALUE else 8000) { events.receive() } ?: break
                when (e) {
                    is WsEvent.Open -> {
                        c.socket = ws
                        send(c, DeckMsg.Hello(store.deviceId, store.deviceName, token = c.pc.token))
                    }
                    is WsEvent.Message -> when (val m = e.msg) {
                        is PcMsg.Welcome -> {
                            if (m.pcId != c.pc.id) break // someone else's desktop on this address
                            online = true
                            c.protocolVersion = m.version
                            c.address = host to port
                            c.status = LinkStatus.ONLINE
                            c.viaUsb = usb
                            c.commands = m.commands
                            if (m.name != c.pc.name || (!usb && host != c.pc.host)) {
                                c.pc = c.pc.copy(name = m.name, host = if (usb) c.pc.host else host, port = if (usb) c.pc.port else port)
                                persist()
                            }
                            info?.let { send(c, it) }
                            if (m.version >= PROTOCOL_VERSION) layout?.let { send(c, it) }
                            live?.let { send(c, it) }
                            retained.values.forEach { send(c, it) }
                        }
                        is PcMsg.Commands -> c.commands = m.commands
                        is PcMsg.State -> {
                            c.values[m.key] = m.value to m.on
                            if (m.extra != null) c.extras[m.key] = m.extra
                        }
                        is PcMsg.Obs -> c.obs = m.state.received(System.currentTimeMillis())
                        is PcMsg.ObsLevels -> c.obsLevels = m.levels
                        is PcMsg.Ai -> c.ai = m.state
                        is PcMsg.Setup -> c.setup = m.needs
                        is PcMsg.Installed -> c.installed = m.plugins
                        is PcMsg.Watching -> c.watching = m.on
                        is PcMsg.Result -> if (!m.ok) invokeWidget[m.id]?.let { failed[it] = System.currentTimeMillis() }
                        is PcMsg.Edit -> if (c.protocolVersion >= PROTOCOL_VERSION) onEdit(m.op)
                        // Older desktops say so only in the reason.
                        is PcMsg.Denied -> { if (online || m.unpaired || m.reason.startsWith("Unpaired")) unpairedRemotely(c); break }
                        is PcMsg.PairPending, is PcMsg.Paired -> break
                        else -> onMessage(m)
                    }
                    is WsEvent.Closed -> break
                }
            }
        } finally {
            ws.close(1000, null)
        }
        return online
    }

    private fun unpairedRemotely(c: PcConn) {
        c.job?.cancel()
        pcs = pcs - c
        persist()
    }

    // --- pairing ----------------------------------------------------------------------------

    fun pair(target: FoundPc) {
        cancelPairing()
        val p = Pairing(target)
        pairing = p
        scope.launch {
            val nonce = randomToken()
            val (ws, events) = runCatching { open(target.host, target.port, expect = null) }.getOrElse { p.error = "Can't connect"; return@launch }
            p.socket = ws
            var fingerprint: String? = null
            try {
                while (true) {
                    val e = withTimeoutOrNull(150_000) { events.receive() } ?: run { p.error = "Timed out"; null } ?: break
                    when (e) {
                        is WsEvent.Open -> {
                            fingerprint = e.fingerprint
                            ws.send(DeckJson.encodeToString(DeckMsg.serializer(), DeckMsg.Hello(store.deviceId, store.deviceName, nonce = nonce)))
                        }
                        is WsEvent.Message -> when (val m = e.msg) {
                            is PcMsg.PairPending -> {
                                p.pcName = m.name
                                p.code = fingerprint?.let { pairingCode(it, nonce, m.nonce) }
                            }
                            is PcMsg.Paired -> {
                                val fp = fingerprint ?: run { p.error = "Pairing failed"; null } ?: break
                                // Welcome follows with the desktop's id.
                                val w = withTimeoutOrNull(5000) {
                                    var r: PcMsg.Welcome? = null
                                    while (r == null) (events.receive() as? WsEvent.Message)?.msg?.let { if (it is PcMsg.Welcome) r = it }
                                    r
                                } ?: run { p.error = "Pairing failed"; null } ?: break
                                val pc = PairedPc(w.pcId, w.name, fp, m.token, if (target.usb) null else target.host, target.port)
                                pcs.filter { it.pc.id == pc.id }.forEach { old -> old.job?.cancel(); old.socket?.close(1000, null) }
                                pcs = pcs.filter { it.pc.id != pc.id }
                                val conn = PcConn(pc)
                                pcs = pcs + conn
                                persist()
                                p.done = true
                                ws.close(1000, null)
                                connectLoop(conn)
                                break
                            }
                            is PcMsg.Denied -> { p.error = m.reason; break }
                            else -> {}
                        }
                        is WsEvent.Closed -> { if (!p.done && p.error == null) p.error = e.reason ?: "Disconnected"; break }
                    }
                }
            } finally {
                ws.close(1000, null)
                if (p.done) { delay(1200); if (pairing === p) pairing = null }
            }
        }
    }

    fun cancelPairing() {
        pairing?.socket?.close(1000, "cancelled")
        pairing = null
    }

    // --- discovery --------------------------------------------------------------------------

    private val nsd by lazy { context.getSystemService(NsdManager::class.java) }
    private var discovering: NsdManager.DiscoveryListener? = null
    private val resolveQueue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    private fun startDiscovery() {
        if (discovering != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { discovering = null }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onServiceFound(info: NsdServiceInfo) { scope.launch { resolveQueue.addLast(info); resolveNext() } }
            override fun onServiceLost(info: NsdServiceInfo) { scope.launch { found.removeAll { !it.usb && it.name == info.serviceName } } }
        }
        discovering = l
        runCatching { nsd.discoverServices(MDNS_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { discovering = null }
    }

    private fun stopDiscovery() {
        discovering?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discovering = null
        resolveQueue.clear()
    }

    /** API 33's NsdManager resolves one service at a time. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving) return
        val next = resolveQueue.removeFirstOrNull() ?: return
        resolving = true
        nsd.resolveService(next, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { scope.launch { resolving = false; resolveNext() } }
            override fun onServiceResolved(info: NsdServiceInfo) {
                scope.launch {
                    resolving = false
                    val host = info.host?.hostAddress
                    if (host != null) {
                        val id = info.attributes["id"]?.let { String(it) }
                        val f = FoundPc(id, info.serviceName, host, info.port)
                        found.removeAll { !it.usb && (it.name == f.name || (id != null && it.id == id)) }
                        found.add(f)
                        pcs.find { it.pc.id == id && it.status == LinkStatus.OFFLINE }?.kick?.trySend(Unit)
                    }
                    resolveNext()
                }
            }
        })
    }

    private companion object {
        fun randomToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(12).also(SecureRandom()::nextBytes))
    }
}

/**
 * Accepts exactly one certificate ([expect]), or while pairing ([expect] null) any certificate,
 * remembering its fingerprint so the pairing code covers it.
 */
@SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
private class PinningTrustManager(private val expect: String?) : X509TrustManager {
    @Volatile var seen: String? = null

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val fp = certFingerprint(chain.first().encoded)
        if (expect != null && fp != expect) throw CertificateException("Certificate changed")
        seen = fp
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = throw CertificateException()
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

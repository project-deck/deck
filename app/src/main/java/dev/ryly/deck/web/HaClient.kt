package dev.ryly.deck.web

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.core.content.edit
import dev.ryly.deck.data.Widget
import dev.ryly.deck.ui.common.WidgetAction
import dev.ryly.deck.ui.common.webValue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.security.SecureRandom
import kotlin.math.abs

private data class StoredHa(
    val id: String,
    val url: String,
    val clientId: String? = null,
    val name: String? = null,
)

/**
 * The deck's Home Assistant connections.
 *
 * Supports multiple Home Assistant instances simultaneously. Each instance keeps its own OAuth
 * refresh token or long-lived token in [SecretStore] and its own WebSocket (`subscribe_entities`,
 * `render_template`, `call_service`, and registry commands for entity pickers). Existing single-
 * instance configs and widgets without `opts["ha"]` migrate automatically to [HA_DEFAULT_ID].
 *
 * Main thread throughout; nothing is written to Compose state while constructing.
 */
class HaClient(
    context: Context,
    private val scope: CoroutineScope,
    private val http: OkHttpClient,
    private val streaming: OkHttpClient,
    private val secrets: SecretStore,
    private val views: SnapshotStateMap<Long, ViewState>,
    private val offline: SnapshotStateMap<Long, Boolean>,
    private val failed: SnapshotStateMap<Long, Long>,
    /** What was wrong with each widget's template (an error, fields left out). */
    private val problems: SnapshotStateMap<Long, List<String>>,
    /** Keeps the values of meters drawn as graphs. */
    private val recorder: Recorder,
) {
    private val prefs = context.getSharedPreferences("homeassistant", Context.MODE_PRIVATE)
    private val entries = mutableListOf<Instance>()
    private var found: List<HaFound> = emptyList()
    private var setupError: String? = null

    init {
        loadStored().filter { hasCredentials(it.id) }.forEach { entries += Instance(it) }
    }

    var status by mutableStateOf(buildStatus()); private set

    /** The entities pickers offer, keyed by instance id (fetched by [entities]). */
    var catalogs by mutableStateOf<Map<String, List<HaEntity>>>(emptyMap()); private set

    fun catalogFor(instanceId: String?): List<HaEntity> =
        catalogs[instanceId ?: entries.firstOrNull()?.id].orEmpty()

    private var allWidgets: Map<Long, Widget> = emptyMap()
    private val discovery = Discovery(context)

    /** Starts connecting all configured instances. Call once, after construction. */
    fun start() {
        entries.forEach { it.start() }
    }

    private var active = true

    /**
     * Connected only while Deck mode's widgets are live. Paused, the widgets keep showing what HA
     * last said (not dimmed as offline), and coming back reconnects and catches up at once.
     */
    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        entries.forEach { if (on) it.start() else it.stop() }
    }

    /** Listens for Home Assistant on mDNS, for setup. Only while Deck is on screen. */
    fun setDiscovery(on: Boolean) = if (on) discovery.start() else discovery.stop()

    private fun hasCredentials(id: String) =
        secrets.get(haRefreshSecret(id)) != null || secrets.get(haTokenSecret(id)) != null

    private fun loadStored(): List<StoredHa> {
        prefs.getString("instances", null)?.let { raw ->
            runCatching {
                val arr = WebJson.parseToJsonElement(raw) as? JsonArray ?: return@runCatching null
                arr.mapNotNull { el ->
                    val o = el as? JsonObject ?: return@mapNotNull null
                    val id = (o["id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    val url = (o["url"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
                    val clientId = (o["clientId"] as? JsonPrimitive)?.contentOrNull
                    val name = (o["name"] as? JsonPrimitive)?.contentOrNull
                    StoredHa(id, url, clientId, name)
                }
            }.getOrNull()?.let { return it }
        }
        val legacyUrl = prefs.getString("url", null) ?: return emptyList()
        return listOf(StoredHa(HA_DEFAULT_ID, legacyUrl, prefs.getString("client", null)))
    }

    private fun persist() {
        val arr = buildJsonArray {
            entries.forEach { e ->
                add(
                    buildJsonObject {
                        put("id", e.id)
                        put("url", e.url)
                        e.clientId?.let { put("clientId", it) }
                        e.name?.let { put("name", it) }
                    },
                )
            }
        }
        prefs.edit {
            putString("instances", arr.toString())
            remove("url")
            remove("client")
        }
    }

    private fun buildStatus(): HaStatus {
        val list = entries.map { it.toStatus() }
        val first = list.firstOrNull()
        return HaStatus(
            url = first?.url,
            name = first?.name,
            state = first?.state ?: "off",
            error = setupError ?: first?.error,
            login = first?.login ?: false,
            found = found,
            instances = list,
        )
    }

    private fun publishStatus() {
        status = buildStatus()
    }

    private fun find(id: String?) = if (id == null) entries.firstOrNull() else entries.find { it.id == id }

    private fun instanceFor(w: Widget): Instance? = find(w.haInstance)

    // --- setup ----------------------------------------------------------------------------------

    /** Checks that [base] is a Home Assistant (its login page answers). */
    suspend fun probe(base: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$base/auth/providers").build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Not Home Assistant (HTTP ${resp.code})")
                WebJson.parseToJsonElement(resp.body.string())
            }
            Unit
        }.recoverCatching { throw IOException(describe(it, base)) }
    }

    /**
     * Finishes signing in: [code] from HA's login page (for [client]) becomes the deck's own tokens.
     * Updates [id] if provided (or an existing instance with the same URL), otherwise adds a new one.
     * Returns the instance id.
     */
    suspend fun signIn(base: String, client: String, code: String, id: String? = null): Result<String> {
        setupError = null
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val body = FormBody.Builder().add("grant_type", "authorization_code").add("code", code).add("client_id", client).build()
                http.newCall(Request.Builder().url("$base/auth/token").post(body).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw IOException(if (resp.code == 400) "The sign-in expired. Try again." else "HTTP ${resp.code}")
                    WebJson.parseToJsonElement(resp.body.string()) as JsonObject
                }
            }.recoverCatching { if (it is IOException && it.message?.startsWith("The sign") == true) throw it else throw IOException(describe(it, base)) }
        }
        val o = r.getOrElse {
            setupError = it.message
            publishStatus()
            return Result.failure(it)
        }
        val refresh = (o["refresh_token"] as? JsonPrimitive)?.contentOrNull ?: run {
            val err = IOException("No refresh token")
            setupError = err.message
            publishStatus()
            return Result.failure(err)
        }
        val inst = upsert(id, base, client)
        secrets.set(haTokenSecret(inst.id), null)
        secrets.set(haRefreshSecret(inst.id), refresh)
        // The access token that came with it saves a round trip.
        (o["access_token"] as? JsonPrimitive)?.contentOrNull?.let { inst.access = it; inst.accessUntil = System.currentTimeMillis() + expiresIn(o) }
        inst.restart()
        persist()
        publishStatus()
        resyncAll()
        return Result.success(inst.id)
    }

    /**
     * Connects with a long-lived [token] (HA → Profile → Security), after checking it.
     * Updates [id] if provided (or an existing instance with the same URL), otherwise adds a new one.
     * Returns the instance id.
     */
    suspend fun useToken(base: String, token: String, id: String? = null): Result<String> {
        setupError = null
        val r = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("$base/api/").header("Authorization", "Bearer ${token.trim()}").build()).execute().use { resp ->
                    if (resp.code == 401 || resp.code == 403) throw IOException("Home Assistant didn't accept the token")
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                }
            }.recoverCatching { if (it.message?.startsWith("Home Assistant didn't") == true) throw it else throw IOException(describe(it, base)) }
        }
        r.onFailure {
            setupError = it.message
            publishStatus()
            return Result.failure(it)
        }
        val inst = upsert(id, base, null)
        secrets.set(haRefreshSecret(inst.id), null)
        secrets.set(haTokenSecret(inst.id), token.trim())
        inst.restart()
        persist()
        publishStatus()
        resyncAll()
        return Result.success(inst.id)
    }

    private fun upsert(id: String?, base: String, client: String?): Instance {
        val existing = id?.let { entries.find { e -> e.id == it } }
            ?: entries.find { it.url.equals(base, ignoreCase = true) }
        if (existing != null) {
            existing.url = base
            existing.clientId = client
            existing.state = "connecting"
            existing.error = null
            return existing
        }
        val newId = if (entries.isEmpty()) HA_DEFAULT_ID else randomId()
        return Instance(StoredHa(newId, base, client)).also { entries += it }
    }

    /** Disconnects instance [id] (or the first if null) and forgets its credentials. */
    fun signOut(id: String? = null) {
        val inst = find(id) ?: return
        val base = inst.url
        val refresh = secrets.get(haRefreshSecret(inst.id))
        if (refresh != null) scope.launch(Dispatchers.IO) {
            runCatching {
                val body = FormBody.Builder().add("action", "revoke").add("token", refresh).build()
                http.newCall(Request.Builder().url("$base/auth/token").post(body).build()).execute().close()
            }
        }
        inst.stop()
        entries.remove(inst)
        secrets.set(haRefreshSecret(inst.id), null)
        secrets.set(haTokenSecret(inst.id), null)
        catalogs = catalogs - inst.id
        setupError = null
        persist()
        publishStatus()
        resyncAll()
    }

    private fun expiresIn(o: JsonObject) = ((o["expires_in"] as? JsonPrimitive)?.longOrNull ?: 1800L) * 1000 - 60_000

    private class AuthException(message: String) : IOException(message)

    private fun describe(e: Throwable, base: String?): String {
        val host = base?.substringAfter("://")?.substringBefore('/')
        return when (e) {
            is java.net.UnknownHostException -> "Can't find $host"
            is java.net.ConnectException, is java.net.SocketTimeoutException -> "Can't reach $host"
            is javax.net.ssl.SSLException -> "$host's certificate isn't trusted"
            else -> e.message ?: e::class.simpleName ?: "Error"
        }
    }

    // --- widgets --------------------------------------------------------------------------------

    /** The widgets on the deck changed. */
    fun sync(list: List<Widget>) {
        allWidgets = list.filter { it.isHa }.associateBy { it.id }
        holds.keys.retainAll(allWidgets.keys)
        resyncAll()
    }

    private fun resyncAll() {
        // Not set up yet: nothing to show, nothing to dim.
        allWidgets.values.filter { it.haEntity == null && it.haTemplate == null }.forEach { views.remove(it.id); offline.remove(it.id); problems.remove(it.id) }
        val byInst = mutableMapOf<String, MutableMap<Long, Widget>>()
        allWidgets.values.forEach { w ->
            val inst = instanceFor(w)
            if (inst == null) {
                if (w.haEntity != null || w.haTemplate != null) offline[w.id] = true
            } else {
                byInst.getOrPut(inst.id) { mutableMapOf() }[w.id] = w
            }
        }
        entries.forEach { inst ->
            inst.widgets = byInst[inst.id].orEmpty()
            inst.conn?.sync()
        }
    }

    /**
     * What the user set, shown instead of HA's reports while a command is on its way ([inflight]),
     * then [until] HA has gone [QUIET_MS] without reporting anything else (at most [MAX_HOLD_MS]).
     */
    private class Hold(val value: Double?, val on: Boolean?, var inflight: Boolean, var until: Long = Long.MAX_VALUE, var cap: Long = Long.MAX_VALUE)

    private val holds = mutableMapOf<Long, Hold>()
    private val sending = mutableSetOf<Long>()
    private val queued = mutableMapOf<Long, Double>()
    private val lastSent = mutableMapOf<Long, Long>()

    /** A tap or a drag on HA widget [w]. False if it has nothing to do yet (no entity). */
    fun act(w: Widget, a: WidgetAction): Boolean = when (a) {
        WidgetAction.Press, WidgetAction.Toggle, WidgetAction.IconTap -> press(w)
        is WidgetAction.Level -> level(w, a.value)
        is WidgetAction.Chip -> chip(w, a.id)
        else -> false
    }

    private fun chip(w: Widget, chipId: String): Boolean {
        val inst = instanceFor(w) ?: return false
        val call = haChipCall(w, chipId) { eid -> inst.conn?.state(eid) } ?: return false
        scope.launch {
            val r = inst.call(call)
            r.onFailure { flash(w.id, it) }
        }
        return true
    }

    private fun vars(w: Widget, value: Double? = null): (String) -> String? = { name ->
        when (name) {
            "value" -> value?.let(::formatNumber)
            "on" -> (views[w.id]?.on ?: false).toString()
            else -> null
        }
    }

    private fun press(w: Widget): Boolean {
        val inst = instanceFor(w) ?: return false
        val entity = w.haEntity
        val custom = w.haCustomCall(vars(w))
        val call = custom ?: entity?.let { haPress(it, inst.conn?.state(it)) } ?: return false
        // Toggles flip right away; HA confirms (or corrects) a moment later.
        val v = views[w.id]
        if (custom == null && v != null && call.service in FLIPS) {
            val on = !(v.on ?: false)
            holds[w.id] = Hold(null, on, inflight = true)
            views[w.id] = v.copy(on = on)
        }
        scope.launch {
            val r = inst.call(call)
            r.onFailure { flash(w.id, it) }
            settle(inst, w.id, r.isFailure)
        }
        return true
    }

    private fun level(w: Widget, fraction: Float): Boolean {
        if (w.haEntity == null && w.opt("service") == null) return false
        val v = views[w.id]
        val value = webValue(w, v, fraction)
        holds[w.id] = Hold(value, null, inflight = true)
        views[w.id] = (v ?: ViewState()).copy(value = value)
        if (w.id in sending) queued[w.id] = value else sendLevel(w.id, value)
        return true
    }

    private fun sendLevel(id: Long, first: Double) {
        sending += id
        scope.launch {
            // Not faster than the lights keep up with; meanwhile the latest value wins.
            val wait = MIN_GAP_MS - (System.currentTimeMillis() - (lastSent[id] ?: 0L))
            if (wait > 0) delay(wait)
            val value = queued.remove(id) ?: first
            lastSent[id] = System.currentTimeMillis()
            val w = allWidgets[id]
            val inst = w?.let(::instanceFor)
            val call = w?.let { it.haCustomCall(vars(it, value)) ?: it.haEntity?.let { e -> haSetValue(e, value) } }
            val r = if (call != null && inst != null) inst.call(call) else Result.success(Unit)
            r.onFailure { flash(id, it) }
            sending -= id
            val next = queued.remove(id)
            when {
                next != null && id in allWidgets -> sendLevel(id, next)
                inst != null -> settle(inst, id, r.isFailure)
                // Nothing was sent (its server is gone): don't hold the value forever.
                else -> holds.remove(id)
            }
        }
    }

    private fun flash(id: Long, e: Throwable) {
        Log.w(TAG, "action on $id: ${e.message}")
        failed[id] = System.currentTimeMillis()
    }

    /** The last command finished: hold on until HA goes quiet, then show what it reports. */
    private fun settle(inst: Instance, id: Long, failedNow: Boolean) {
        val h = holds[id] ?: return
        if (failedNow) { holds.remove(id); inst.conn?.render(id); return }
        val now = System.currentTimeMillis()
        h.inflight = false
        h.until = now + QUIET_MS
        h.cap = now + MAX_HOLD_MS
        inst.conn?.render(id)
        scope.launch {
            while (holds[id] === h) {
                delay((h.until - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                inst.conn?.render(id) ?: holds.remove(id)
            }
        }
    }

    // --- entities -------------------------------------------------------------------------------

    /** Every entity worth showing in a picker for [instanceId] (or the first instance if null), by area and name. */
    suspend fun entities(instanceId: String? = null): Result<List<HaEntity>> {
        val inst = find(instanceId) ?: return Result.failure(IOException("Not connected"))
        val r = inst.entities()
        r.onSuccess { catalogs = catalogs + (inst.id to it) }
        return r
    }

    // --- per-instance connection ----------------------------------------------------------------

    private inner class Instance(stored: StoredHa) {
        val id: String = stored.id
        var url: String = stored.url
        var clientId: String? = stored.clientId
        var name: String? = stored.name
        var state: String = "connecting"
        var error: String? = null
        var access: String? = null
        var accessUntil: Long = 0L

        var widgets: Map<Long, Widget> = emptyMap()
        var job: Job? = null
        var conn: Conn? = null

        fun toStatus() = HaInstanceStatus(id, url, name, state, error, login = clientId != null)

        fun start() {
            if (active && hasCredentials(id) && job?.isActive != true) {
                job = scope.launch { connect() }
            }
        }

        fun stop() {
            job?.cancel()
            job = null
            conn = null
        }

        fun restart() {
            job?.cancel()
            job = null
            access = null
            start()
        }

        /** An access token: the long-lived one, or a fresh one from the refresh token. */
        private suspend fun accessToken(force: Boolean): String {
            secrets.get(haTokenSecret(id))?.let { return it }
            val refresh = secrets.get(haRefreshSecret(id)) ?: throw AuthException("Not signed in")
            if (!force && access != null && System.currentTimeMillis() < accessUntil) return access!!
            val base = url
            val o = withContext(Dispatchers.IO) {
                val body = FormBody.Builder().add("grant_type", "refresh_token").add("refresh_token", refresh).add("client_id", clientId ?: HA_DECK_CLIENT).build()
                http.newCall(Request.Builder().url("$base/auth/token").post(body).build()).execute().use { resp ->
                    if (resp.code == 400 || resp.code == 401 || resp.code == 403) throw AuthException("Signed out by Home Assistant. Sign in again.")
                    if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                    WebJson.parseToJsonElement(resp.body.string()) as JsonObject
                }
            }
            access = (o["access_token"] as? JsonPrimitive)?.contentOrNull ?: throw IOException("No access token")
            accessUntil = System.currentTimeMillis() + expiresIn(o)
            return access!!
        }

        /** Calls a service over this instance's WebSocket. */
        suspend fun call(c: HaCall): Result<Unit> {
            val cn = conn?.takeIf { it.ready } ?: return Result.failure(IOException("Not connected"))
            return runCatching {
                cn.request("call_service", mapOf("domain" to JsonPrimitive(c.domain), "service" to JsonPrimitive(c.service), "service_data" to c.data))
                Unit
            }
        }

        suspend fun entities(): Result<List<HaEntity>> = runCatching {
            val c = conn?.takeIf { it.ready } ?: throw IOException(error ?: "Not connected")
            val states = c.request("get_states") as? JsonArray ?: throw IOException("Unexpected answer")
            val display = c.request("config/entity_registry/list_for_display") as? JsonObject
            val devices = runCatching { c.request("config/device_registry/list") as? JsonArray }.getOrNull()
            val areas = runCatching { c.request("config/area_registry/list") as? JsonArray }.getOrNull()
            fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull
            val areaName = areas.orEmpty().associate { (it as JsonObject)["area_id"].str() to it["name"].str() }
            val deviceArea = devices.orEmpty().associate { (it as JsonObject)["id"].str() to it["area_id"].str() }
            val reg = (display?.get("entities") as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.associateBy { it["ei"].str() }
            states.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val eid = o["entity_id"].str() ?: return@mapNotNull null
                val entry = reg[eid]
                if ((entry?.get("hb") as? JsonPrimitive)?.booleanOrNull == true || entry?.get("ec") != null) return@mapNotNull null
                val s = HaState(o["state"].str().orEmpty(), o["attributes"] as? JsonObject ?: JsonObject(emptyMap()))
                HaEntity(
                    eid, s.text("friendly_name") ?: eid, haStateText(s), s.text("unit_of_measurement"),
                    areaName[entry?.get("ai").str() ?: deviceArea[entry?.get("di").str()]],
                    haViews(eid, s).map { it.key },
                    instanceId = id,
                )
            }.sortedWith(compareBy({ it.area == null }, { it.area?.lowercase() }, { it.name.lowercase() }))
        }

        private suspend fun connect() {
            var backoff = MIN_BACKOFF
            var retryAuth = false
            while (true) {
                val base = url
                if (state != "connected") { state = "connecting"; publishStatus() }
                val token = try {
                    accessToken(force = retryAuth)
                } catch (e: AuthException) {
                    state = "error"; error = e.message; publishStatus(); return
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    state = "error"; error = describe(e, base); publishStatus()
                    delay(backoff); backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
                    continue
                }
                val wsUrl = base.replaceFirst(Regex("^http", RegexOption.IGNORE_CASE), "ws") + "/api/websocket"
                // An address OkHttp can't use (an old saved one, say) won't get better by retrying.
                val request = try {
                    Request.Builder().url(wsUrl).build()
                } catch (e: IllegalArgumentException) {
                    state = "error"; error = describe(e, base); publishStatus(); return
                }
                val inbox = Channel<String?>(Channel.UNLIMITED)
                var failure: Throwable? = null
                val ws = streaming.newWebSocket(
                    request,
                    object : WebSocketListener() {
                        override fun onMessage(webSocket: WebSocket, text: String) { inbox.trySend(text) }
                        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); inbox.trySend(null) }
                        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { inbox.trySend(null) }
                        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { failure = t; inbox.trySend(null) }
                    },
                )
                val c = Conn(ws)
                conn = c
                var rejected = false
                try {
                    while (true) {
                        val text = inbox.receive() ?: break
                        if (text.length > MAX_MESSAGE) continue
                        val m = runCatching { WebJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: continue
                        when ((m["type"] as? JsonPrimitive)?.contentOrNull) {
                            "auth_required" -> ws.send(buildJsonObject { put("type", "auth"); put("access_token", token) }.toString())
                            "auth_ok" -> {
                                c.ready = true
                                backoff = MIN_BACKOFF
                                retryAuth = false
                                state = "connected"; error = null; publishStatus()
                                c.sync()
                                scope.launch {
                                    runCatching { (c.request("get_config") as? JsonObject)?.get("location_name") }.getOrNull()?.let {
                                        val n = (it as? JsonPrimitive)?.contentOrNull
                                        if (n != null && n != name) {
                                            name = n
                                            persist()
                                            publishStatus()
                                        }
                                    }
                                }
                            }
                            "auth_invalid" -> { rejected = true; ws.close(1000, null); break }
                            "event" -> c.onEvent(m)
                            "result" -> c.onResult(m)
                        }
                    }
                } finally {
                    ws.cancel()
                    c.close()
                    if (conn === c) conn = null
                    // Paused on purpose (see setActive): what HA last said still stands.
                    if (active) widgets.keys.forEach { if (widgets[it]?.haEntity != null || widgets[it]?.haTemplate != null) offline[it] = true }
                }
                if (rejected) {
                    // An expired access token gets one fresh try; a rejected long-lived token waits for setup.
                    if (secrets.get(haRefreshSecret(id)) != null && !retryAuth) { retryAuth = true; access = null; continue }
                    state = "error"; error = "Home Assistant didn't accept the deck's sign-in. Sign in again."; publishStatus()
                    return
                }
                state = "error"; error = failure?.let { describe(it, base) } ?: "Disconnected"; publishStatus()
                Log.w(TAG, "disconnected ($id): $error")
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF)
            }
        }

        /** One connection's subscriptions, requests and what they've said. */
        inner class Conn(val ws: WebSocket) {
            var ready = false
            private var next = 1
            private val pending = mutableMapOf<Int, CompletableDeferred<JsonElement?>>()
            private var entitySub: Int? = null
            private var entityIds: Set<String> = emptySet()
            private val states = mutableMapOf<String, HaState>()
            private var statesLoaded = false
            /** Widget id → (subscription id, template). */
            private val templates = mutableMapOf<Long, Pair<Int, String>>()
            private val templateWidget = mutableMapOf<Int, Long>()
            private val templateResults = mutableMapOf<Long, JsonObject>()
            private val templateErrors = mutableMapOf<Long, String>()

            fun state(entity: String) = states[entity]

            private fun send(type: String, fields: Map<String, JsonElement> = emptyMap()): Int {
                val id = next++
                ws.send(JsonObject(fields + mapOf("id" to JsonPrimitive(id), "type" to JsonPrimitive(type))).toString())
                return id
            }

            /** A command's result (null if it has none); throws with HA's message if it failed. */
            suspend fun request(type: String, fields: Map<String, JsonElement> = emptyMap()): JsonElement? {
                val d = CompletableDeferred<JsonElement?>()
                val id = send(type, fields)
                pending[id] = d
                return try { withTimeout(REQUEST_TIMEOUT_MS) { d.await() } } finally { pending.remove(id) }
            }

            fun close() {
                pending.values.forEach { it.completeExceptionally(IOException("Disconnected")) }
                pending.clear()
            }

            /** Subscribes to what the widgets need now, and drops what they don't. */
            fun sync() {
                if (!ready) return
                val ids = (widgets.values.mapNotNull { it.haEntity } + widgets.values.flatMap { it.haChipEntities() }).toSet()
                if (ids != entityIds) {
                    entitySub?.let { send("unsubscribe_events", mapOf("subscription" to JsonPrimitive(it))) }
                    entityIds = ids
                    states.keys.retainAll(ids)
                    statesLoaded = false
                    entitySub = if (ids.isEmpty()) null else send("subscribe_entities", mapOf("entity_ids" to buildJsonArray { ids.sorted().forEach { add(JsonPrimitive(it)) } }))
                }
                val want = widgets.values.mapNotNull { w -> w.haTemplate?.let { w.id to it } }.toMap()
                for ((wid, sub) in templates.toMap()) if (want[wid] != sub.second) {
                    send("unsubscribe_events", mapOf("subscription" to JsonPrimitive(sub.first)))
                    templates.remove(wid); templateWidget.remove(sub.first); templateResults.remove(wid)
                }
                for ((wid, t) in want) if (wid !in templates) {
                    val id = send("render_template", mapOf("template" to JsonPrimitive(t), "report_errors" to JsonPrimitive(true)))
                    templates[wid] = id to t
                    templateWidget[id] = wid
                }
                widgets.keys.forEach(::render)
            }

            fun onResult(m: JsonObject) {
                val id = (m["id"] as? JsonPrimitive)?.intOrNull ?: return
                val ok = (m["success"] as? JsonPrimitive)?.booleanOrNull == true
                val error = ((m["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
                pending[id]?.let { if (ok) it.complete(m["result"]) else it.completeExceptionally(IOException(error ?: "Failed")); return }
                if (ok) return
                Log.w(TAG, "request $id failed: $error")
                templateWidget[id]?.let { offline[it] = true; problems[it] = listOf("template: ${error ?: "failed"}") }
                if (id == entitySub) widgets.values.filter { it.haEntity != null }.forEach { offline[it.id] = true }
            }

            fun onEvent(m: JsonObject) {
                val id = (m["id"] as? JsonPrimitive)?.intOrNull ?: return
                val ev = m["event"] as? JsonObject ?: return
                if (id == entitySub) { onEntities(ev); return }
                val wid = templateWidget[id] ?: return
                val error = (ev["error"] as? JsonPrimitive)?.contentOrNull
                if (error != null) Log.w(TAG, "template of $wid: $error")
                if (error != null) templateErrors[wid] = "template: $error" else templateErrors.remove(wid)
                val result = haTemplateResult(ev["result"])
                if (result == null) { if (error != null) problems[wid] = listOf(templateErrors[wid]!!); return }
                templateResults[wid] = result
                render(wid, fresh = true)
            }

            /** subscribe_entities events: "a" adds whole states, "c" changes ("+" new values, "-" removed attributes), "r" removes. */
            private fun onEntities(ev: JsonObject) {
                val changed = mutableSetOf<String>()
                (ev["a"] as? JsonObject)?.forEach { (eid, v) ->
                    val s = v as? JsonObject ?: return@forEach
                    states[eid] = HaState((s["s"] as? JsonPrimitive)?.contentOrNull.orEmpty(), s["a"] as? JsonObject ?: JsonObject(emptyMap()))
                    changed += eid
                }
                (ev["c"] as? JsonObject)?.forEach { (eid, v) ->
                    val d = v as? JsonObject ?: return@forEach
                    val cur = states[eid] ?: return@forEach
                    var s = cur.state
                    val a = cur.attributes.toMutableMap()
                    (d["+"] as? JsonObject)?.let { plus ->
                        (plus["s"] as? JsonPrimitive)?.contentOrNull?.let { s = it }
                        (plus["a"] as? JsonObject)?.let { a.putAll(it) }
                    }
                    ((d["-"] as? JsonObject)?.get("a") as? JsonArray)?.forEach { k -> (k as? JsonPrimitive)?.contentOrNull?.let { a.remove(it) } }
                    states[eid] = HaState(s, JsonObject(a))
                    changed += eid
                }
                (ev["r"] as? JsonArray)?.forEach { (it as? JsonPrimitive)?.contentOrNull?.let { eid -> states.remove(eid); changed += eid } }
                val first = !statesLoaded
                statesLoaded = true
                widgets.values.filter { w ->
                    w.haEntity != null && (first || w.haEntity in changed || w.haChipEntities().any { it in changed })
                }.forEach { render(it.id, fresh = true) }
            }

            /**
             * Shows widget [id]: its entity's state, its template's result over it, and what the user just
             * set. [fresh]: HA just reported a change.
             */
            fun render(id: Long, fresh: Boolean = false) {
                val w = widgets[id] ?: return
                val view = w.type.haView ?: return
                val entity = w.haEntity
                val st = entity?.let { states[it] }
                if (entity != null && st == null) {
                    if (statesLoaded) offline[id] = true // HA doesn't have it
                    return
                }
                var obj = st?.let { haViewState(view, entity, it, w.opts) { eid -> states[eid] } }
                templateResults[id]?.let { obj = mergeJson(obj, it) }
                val checked = checkView(obj ?: return)
                val wrong = listOfNotNull(templateErrors[id]) + checked.problems
                if (wrong.isEmpty()) problems.remove(id) else problems[id] = wrong
                var v = recorder.record(w, checked.view)
                holds[id]?.let { h ->
                    val now = System.currentTimeMillis()
                    // Lights round brightness (0–255 in HA, 0–100 in Cync), so close is the same.
                    val tolerance = maxOf(v.step ?: 0.0, ((v.max ?: 100.0) - (v.min ?: 0.0)) * 0.025)
                    val matches = (h.value == null || v.value?.let { abs(it - h.value) <= tolerance } == true) && (h.on == null || v.on == h.on)
                    // Anything else HA reports means the lights are still catching up: wait longer.
                    if (!h.inflight && !matches && fresh) h.until = minOf(maxOf(h.until, now + QUIET_MS), h.cap)
                    if (!h.inflight && now >= h.until) holds.remove(id)
                    else v = v.copy(value = h.value ?: v.value, on = h.on ?: v.on)
                }
                views[id] = v
                offline.remove(id)
            }
        }
    }

    // --- discovery ------------------------------------------------------------------------------

    /** Home Assistant announces itself as _home-assistant._tcp with its URLs in the TXT record. */
    private inner class Discovery(context: Context) {
        private val nsd by lazy { context.getSystemService(NsdManager::class.java) }
        private var listener: NsdManager.DiscoveryListener? = null
        private val queue = ArrayDeque<NsdServiceInfo>()
        private var resolving = false
        private val byService = mutableMapOf<String, List<HaFound>>()

        fun start() {
            if (listener != null) return
            val l = object : NsdManager.DiscoveryListener {
                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { scope.launch { listener = null } }
                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
                override fun onDiscoveryStarted(serviceType: String) {}
                override fun onDiscoveryStopped(serviceType: String) {}
                override fun onServiceFound(info: NsdServiceInfo) { scope.launch { queue.addLast(info); resolveNext() } }
                override fun onServiceLost(info: NsdServiceInfo) { scope.launch { byService.remove(info.serviceName); publish() } }
            }
            listener = l
            runCatching { nsd.discoverServices("_home-assistant._tcp", NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
        }

        fun stop() {
            val l = listener ?: return
            listener = null
            runCatching { nsd.stopServiceDiscovery(l) }
            queue.clear()
            // Nothing reports a server leaving while discovery is off; it's found again on start.
            if (byService.isEmpty()) return
            byService.clear()
            publish()
        }

        private fun publish() {
            found = byService.values.flatten().distinctBy { it.url }
            publishStatus()
        }

        @Suppress("DEPRECATION")
        private fun resolveNext() {
            if (resolving) return
            val next = queue.removeFirstOrNull() ?: return
            resolving = true
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) { scope.launch { resolving = false; resolveNext() } }
                override fun onServiceResolved(info: NsdServiceInfo) {
                    scope.launch {
                        resolving = false
                        fun txt(k: String) = info.attributes[k]?.let { String(it) }?.trim()?.takeIf { it.isNotEmpty() && isHttp(it) }?.trimEnd('/')
                        val name = info.attributes["location_name"]?.let { String(it) }?.takeIf { it.isNotBlank() } ?: info.serviceName
                        // IPv6 in brackets, without its zone ("%wlan0"), which isn't allowed in a URL.
                        val host = info.host?.hostAddress?.let { if (':' in it) "[${it.substringBefore('%')}]" else it }
                        val urls = listOfNotNull(txt("internal_url") ?: txt("base_url") ?: host?.let { "http://$it:${info.port}" }, txt("external_url")).distinct()
                        if (listener != null) { byService[info.serviceName] = urls.map { HaFound(name, it) }; publish() }
                        resolveNext()
                    }
                }
            })
        }
    }

    private companion object {
        const val TAG = "DeckHa"
        const val MIN_BACKOFF = 2000L
        const val MAX_BACKOFF = 5 * 60_000L
        const val MAX_MESSAGE = 16 * 1024 * 1024
        const val REQUEST_TIMEOUT_MS = 20_000L
        /**
         * Least time between two slider commands to one widget. HA answers in ~20 ms, but Cync lights
         * take ~0.5 s per command: at 300 ms they queue up and keep changing for seconds after a drag.
         */
        const val MIN_GAP_MS = 700L
        /** How long HA must report nothing but what the user set before the hold ends. */
        const val QUIET_MS = 3000L
        const val MAX_HOLD_MS = 20_000L
        val FLIPS = setOf("toggle", "lock", "unlock", "media_play_pause", "start", "return_to_base", "start_mowing", "dock")
        fun randomId(): String = ByteArray(4).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    }
}

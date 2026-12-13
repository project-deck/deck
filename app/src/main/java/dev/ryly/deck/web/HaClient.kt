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
import dev.ryly.deck.data.Caps
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.toLiveState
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
 * The deck's Home Assistant connections (v2, source-keyed).
 *
 * Every [Source.Ha] across standalone widgets, [Visual.Panel] main/items, and [Visual.Meters]
 * items shares one subscription and state map keyed by `Source.stateKey()`.
 */
class HaClient(
    context: Context,
    private val scope: CoroutineScope,
    private val http: OkHttpClient,
    private val streaming: OkHttpClient,
    private val secrets: SecretStore,
    private val views: SnapshotStateMap<String, ViewState>,
    private val offline: SnapshotStateMap<String, Boolean>,
    private val failed: SnapshotStateMap<Long, Long>,
    private val problems: SnapshotStateMap<String, List<String>>,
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

    /** The entities pickers offer, keyed by instance id. */
    var catalogs by mutableStateOf<Map<String, List<HaEntity>>>(emptyMap()); private set

    fun catalogFor(instanceId: String?): List<HaEntity> =
        catalogs[instanceId ?: entries.firstOrNull()?.id].orEmpty()

    private var allSources: Map<String, Source.Ha> = emptyMap()
    private var graphKeys: Set<String> = emptySet()
    private val discovery = Discovery(context)

    fun start() {
        entries.forEach { it.start() }
    }

    private var active = true

    fun setActive(on: Boolean) {
        if (on == active) return
        active = on
        entries.forEach { if (on) it.start() else it.stop() }
    }

    fun setDiscovery(on: Boolean) = if (on) discovery.start() else discovery.stop()

    /** Current raw [HaState] for [entityId] on [instanceId], if connected and subscribed. */
    fun stateOf(instanceId: String?, entityId: String): HaState? =
        find(instanceId)?.conn?.state(entityId)

    /** Runtime-refined [Caps] for [source], if live state or catalog entry is available. */
    fun capsOf(source: Source.Ha): Caps? {
        if (source.entity.isBlank()) return null
        stateOf(source.instance, source.entity)?.let { return haCaps(source.entity, it) }
        catalogFor(source.instance).find { it.id == source.entity }?.let { return haEntityCaps(it) }
        return null
    }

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

    private fun instanceFor(src: Source.Ha): Instance? = find(src.instance)

    // --- setup ----------------------------------------------------------------------------------

    suspend fun probe(base: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("$base/auth/providers").build()).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Not Home Assistant (HTTP ${resp.code})")
                WebJson.parseToJsonElement(resp.body.string())
            }
            Unit
        }.recoverCatching { throw IOException(describe(it, base)) }
    }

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
        (o["access_token"] as? JsonPrimitive)?.contentOrNull?.let { inst.access = it; inst.accessUntil = System.currentTimeMillis() + expiresIn(o) }
        inst.restart()
        persist()
        publishStatus()
        resyncAll()
        return Result.success(inst.id)
    }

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

    // --- sources --------------------------------------------------------------------------------

    fun sync(widgets: List<Widget>) {
        val srcs = linkedMapOf<String, Source.Ha>()
        val graphs = mutableSetOf<String>()
        for (w in widgets) {
            val isGraph = when (val v = w.visual) {
                is Visual.Meter -> v.style == ProgressLook.GRAPH
                is Visual.Stack -> v.isPureMeters && v.metersStyle == MetersStyle.GRAPH
                else -> false
            }
            for (s in w.sources()) {
                if (s is Source.Ha) {
                    val key = s.stateKey()
                    srcs[key] = s
                    if (isGraph) graphs += key
                }
            }
        }
        allSources = srcs
        graphKeys = graphs
        holds.keys.retainAll(allSources.keys)
        resyncAll()
    }

    private fun resyncAll() {
        allSources.filterValues { it.entity.isBlank() && it.template.isNullOrBlank() }
            .keys.forEach { k -> views.remove(k); offline.remove(k); problems.remove(k) }
        val byInst = mutableMapOf<String, MutableMap<String, Source.Ha>>()
        allSources.forEach { (k, src) ->
            val inst = instanceFor(src)
            if (inst == null) {
                if (src.entity.isNotBlank() || !src.template.isNullOrBlank()) offline[k] = true
            } else {
                byInst.getOrPut(inst.id) { mutableMapOf() }[k] = src
            }
        }
        entries.forEach { inst ->
            inst.sources = byInst[inst.id].orEmpty()
            inst.conn?.sync()
        }
    }

    private class Hold(val value: Double?, val on: Boolean?, var inflight: Boolean, var until: Long = Long.MAX_VALUE, var cap: Long = Long.MAX_VALUE)

    private val holds = mutableMapOf<String, Hold>()
    private val sending = mutableSetOf<String>()
    private val queued = mutableMapOf<String, Pair<Long, Double>>()
    private val lastSent = mutableMapOf<String, Long>()

    fun act(widgetId: Long, source: Source.Ha, action: SourceAction): Boolean = when (action) {
        SourceAction.Press, SourceAction.Toggle, SourceAction.IconTap -> press(widgetId, source)
        is SourceAction.SetOn -> setOn(widgetId, source, action.on)
        is SourceAction.SetLevel -> level(widgetId, source, action.fraction)
        is SourceAction.SetPreset -> preset(widgetId, source, action.preset)
        else -> false
    }

    private fun vars(key: String, value: Double? = null): (String) -> String? = { name ->
        when (name) {
            "value" -> value?.let(::formatNumber)
            "on" -> (views[key]?.on ?: false).toString()
            else -> null
        }
    }

    private fun press(widgetId: Long, source: Source.Ha): Boolean {
        val inst = instanceFor(source) ?: return false
        val key = source.stateKey()
        val entity = source.entity.takeIf { it.isNotBlank() }
        val custom = source.customCall(vars(key))
        val call = custom ?: entity?.let { haPress(it, inst.conn?.state(it)) } ?: return false
        val v = views[key]
        if (custom == null && v != null && call.service in FLIPS) {
            val on = !(v.on ?: false)
            holds[key] = Hold(null, on, inflight = true)
            views[key] = v.copy(on = on)
        }
        scope.launch {
            val r = inst.call(call)
            r.onFailure { flash(widgetId, it) }
            settle(inst, key, r.isFailure)
        }
        return true
    }

    private fun setOn(widgetId: Long, source: Source.Ha, on: Boolean): Boolean {
        val inst = instanceFor(source) ?: return false
        val key = source.stateKey()
        val entity = source.entity.takeIf { it.isNotBlank() } ?: return false
        val call = haSetOn(entity, on)
        val v = views[key]
        if (v != null) {
            holds[key] = Hold(null, on, inflight = true)
            views[key] = v.copy(on = on)
        }
        scope.launch {
            val r = inst.call(call)
            r.onFailure { flash(widgetId, it) }
            settle(inst, key, r.isFailure)
        }
        return true
    }

    private fun preset(widgetId: Long, source: Source.Ha, p: dev.ryly.deck.data.StackItem.Preset): Boolean {
        val inst = instanceFor(source) ?: return false
        val key = source.stateKey()
        val entity = source.entity.takeIf { it.isNotBlank() } ?: return false
        val call = haPresetCall(entity, p, inst.conn?.state(entity)) ?: return false
        val v = views[key]
        if (v != null) {
            val nextOn = if (p.off) false else true
            val nextVal = if (p.off) 0.0 else p.level?.let { lv -> v.toLiveState(source).denormalize(lv) }
            holds[key] = Hold(nextVal, nextOn, inflight = true)
            views[key] = v.copy(
                on = nextOn,
                value = nextVal ?: v.value,
                kelvin = p.kelvin ?: v.kelvin,
                rgb = p.rgb ?: v.rgb,
                mode = p.mode ?: v.mode,
            )
        }
        scope.launch {
            val r = inst.call(call)
            r.onFailure { flash(widgetId, it) }
            settle(inst, key, r.isFailure)
        }
        return true
    }

    private fun level(widgetId: Long, source: Source.Ha, fraction: Float): Boolean {
        if (source.entity.isBlank() && source.service.isNullOrBlank()) return false
        val key = source.stateKey()
        val v = views[key]
        val value = v.toLiveState(source).denormalize(fraction)
        holds[key] = Hold(value, value > 0.0, inflight = true)
        views[key] = (v ?: ViewState()).copy(value = value, on = if (haDomain(source.entity) == "light") value > 0.0 else v?.on)
        if (key in sending) queued[key] = widgetId to value else sendLevel(key, widgetId, source, value)
        return true
    }

    private fun sendLevel(key: String, widgetId: Long, source: Source.Ha, first: Double) {
        sending += key
        scope.launch {
            val wait = MIN_GAP_MS - (System.currentTimeMillis() - (lastSent[key] ?: 0L))
            if (wait > 0) delay(wait)
            val nextPair = queued.remove(key)
            val wid = nextPair?.first ?: widgetId
            val value = nextPair?.second ?: first
            lastSent[key] = System.currentTimeMillis()
            val src = allSources[key] ?: source
            val inst = instanceFor(src)
            val call = src.customCall(vars(key, value)) ?: src.entity.takeIf { it.isNotBlank() }?.let { e -> haSetValue(e, value) }
            val r = if (call != null && inst != null) inst.call(call) else Result.success(Unit)
            r.onFailure { flash(wid, it) }
            sending -= key
            val queuedNext = queued.remove(key)
            when {
                queuedNext != null && key in allSources -> sendLevel(key, queuedNext.first, allSources[key]!!, queuedNext.second)
                inst != null -> settle(inst, key, r.isFailure)
                else -> holds.remove(key)
            }
        }
    }

    private fun flash(widgetId: Long, e: Throwable) {
        Log.w(TAG, "action on widget $widgetId: ${e.message}")
        failed[widgetId] = System.currentTimeMillis()
    }

    private fun settle(inst: Instance, key: String, failedNow: Boolean) {
        val h = holds[key] ?: return
        if (failedNow) { holds.remove(key); inst.conn?.render(key); return }
        val now = System.currentTimeMillis()
        h.inflight = false
        h.until = now + QUIET_MS
        h.cap = now + MAX_HOLD_MS
        inst.conn?.render(key)
        scope.launch {
            while (holds[key] === h) {
                delay((h.until - System.currentTimeMillis()).coerceAtLeast(0) + 50)
                inst.conn?.render(key) ?: holds.remove(key)
            }
        }
    }

    // --- entities -------------------------------------------------------------------------------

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

        var sources: Map<String, Source.Ha> = emptyMap()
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
                    if (active) sources.forEach { (k, src) -> if (src.entity.isNotBlank() || !src.template.isNullOrBlank()) offline[k] = true }
                }
                if (rejected) {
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

        inner class Conn(val ws: WebSocket) {
            var ready = false
            private var next = 1
            private val pending = mutableMapOf<Int, CompletableDeferred<JsonElement?>>()
            private var entitySub: Int? = null
            private var entityIds: Set<String> = emptySet()
            private val states = mutableMapOf<String, HaState>()
            private var statesLoaded = false
            private val templates = mutableMapOf<String, Pair<Int, String>>()
            private val templateKey = mutableMapOf<Int, String>()
            private val templateResults = mutableMapOf<String, JsonObject>()
            private val templateErrors = mutableMapOf<String, String>()

            fun state(entity: String) = states[entity]

            private fun send(type: String, fields: Map<String, JsonElement> = emptyMap()): Int {
                val id = next++
                ws.send(JsonObject(fields + mapOf("id" to JsonPrimitive(id), "type" to JsonPrimitive(type))).toString())
                return id
            }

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

            fun sync() {
                if (!ready) return
                val ids = sources.values.mapNotNull { it.entity.takeIf { e -> e.isNotBlank() } }.toSet()
                if (ids != entityIds) {
                    entitySub?.let { send("unsubscribe_events", mapOf("subscription" to JsonPrimitive(it))) }
                    entityIds = ids
                    states.keys.retainAll(ids)
                    statesLoaded = false
                    entitySub = if (ids.isEmpty()) null else send("subscribe_entities", mapOf("entity_ids" to buildJsonArray { ids.sorted().forEach { add(JsonPrimitive(it)) } }))
                }
                val want = sources.mapNotNull { (k, s) -> s.template?.takeIf { it.isNotBlank() }?.let { k to it } }.toMap()
                for ((k, sub) in templates.toMap()) if (want[k] != sub.second) {
                    send("unsubscribe_events", mapOf("subscription" to JsonPrimitive(sub.first)))
                    templates.remove(k); templateKey.remove(sub.first); templateResults.remove(k)
                }
                for ((k, t) in want) if (k !in templates) {
                    val id = send("render_template", mapOf("template" to JsonPrimitive(t), "report_errors" to JsonPrimitive(true)))
                    templates[k] = id to t
                    templateKey[id] = k
                }
                sources.keys.forEach(::render)
            }

            fun onResult(m: JsonObject) {
                val id = (m["id"] as? JsonPrimitive)?.intOrNull ?: return
                val ok = (m["success"] as? JsonPrimitive)?.booleanOrNull == true
                val error = ((m["error"] as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull
                pending[id]?.let { if (ok) it.complete(m["result"]) else it.completeExceptionally(IOException(error ?: "Failed")); return }
                if (ok) return
                Log.w(TAG, "request $id failed: $error")
                templateKey[id]?.let { offline[it] = true; problems[it] = listOf("template: ${error ?: "failed"}") }
                if (id == entitySub) sources.filterValues { it.entity.isNotBlank() }.keys.forEach { offline[it] = true }
            }

            fun onEvent(m: JsonObject) {
                val id = (m["id"] as? JsonPrimitive)?.intOrNull ?: return
                val ev = m["event"] as? JsonObject ?: return
                if (id == entitySub) { onEntities(ev); return }
                val key = templateKey[id] ?: return
                val error = (ev["error"] as? JsonPrimitive)?.contentOrNull
                if (error != null) Log.w(TAG, "template of $key: $error")
                if (error != null) templateErrors[key] = "template: $error" else templateErrors.remove(key)
                val result = haTemplateResult(ev["result"])
                if (result == null) { if (error != null) problems[key] = listOf(templateErrors[key]!!); return }
                templateResults[key] = result
                render(key, fresh = true)
            }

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
                sources.filterValues { s -> s.entity.isNotBlank() && (first || s.entity in changed) }
                    .keys.forEach { render(it, fresh = true) }
            }

            fun render(key: String, fresh: Boolean = false) {
                val src = sources[key] ?: return
                val entity = src.entity.takeIf { it.isNotBlank() }
                val st = entity?.let { states[it] }
                if (entity != null && st == null) {
                    if (statesLoaded) offline[key] = true
                    return
                }
                var obj = st?.let { haViewStateFor(src, it) }
                templateResults[key]?.let { obj = mergeJson(obj, it) }
                val checked = checkView(obj ?: return)
                val wrong = listOfNotNull(templateErrors[key]) + checked.problems
                if (wrong.isEmpty()) problems.remove(key) else problems[key] = wrong
                var v = recorder.record(key, checked.view, key in graphKeys)
                holds[key]?.let { h ->
                    val now = System.currentTimeMillis()
                    val tolerance = maxOf(v.step ?: 0.0, ((v.max ?: 100.0) - (v.min ?: 0.0)) * 0.025)
                    val matches = (h.value == null || v.value?.let { abs(it - h.value) <= tolerance } == true) && (h.on == null || v.on == h.on)
                    if (!h.inflight && !matches && fresh) h.until = minOf(maxOf(h.until, now + QUIET_MS), h.cap)
                    if (!h.inflight && now >= h.until) holds.remove(key)
                    else v = v.copy(value = h.value ?: v.value, on = h.on ?: v.on)
                }
                views[key] = v
                offline.remove(key)
            }
        }
    }

    // --- discovery ------------------------------------------------------------------------------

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
        const val MIN_GAP_MS = 700L
        const val QUIET_MS = 3000L
        const val MAX_HOLD_MS = 20_000L
        val FLIPS = setOf("toggle", "lock", "unlock", "media_play_pause", "start", "return_to_base", "start_mowing", "dock")
        fun randomId(): String = ByteArray(4).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    }
}

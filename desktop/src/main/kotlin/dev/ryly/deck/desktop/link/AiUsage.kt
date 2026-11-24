package dev.ryly.deck.desktop.link

import dev.ryly.deck.data.Series
import dev.ryly.deck.protocol.AiAccount
import dev.ryly.deck.protocol.AiState
import dev.ryly.deck.protocol.AiWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Base64

// AI subscription usage (Claude, Codex, Antigravity) from a CLIProxyAPI hub. The hub holds the
// accounts' sign-ins; its management API lists them (`auth-files`) and makes requests with an
// account's token (`api-call`), so each provider's own usage endpoint can be read without any
// tokens here. The same requests T3 Code's usage view makes. Usage history is kept here (the
// desktop reads it around the clock) and sent with the state, so graphs survive deck restarts.

@Serializable
data class AiConfig(
    val enabled: Boolean = true,
    /** Read the hub that T3 Code's usage view uses (its settings and saved management key). */
    val auto: Boolean = true,
    /** Hub address, like `https://hub.example.ts.net:8317`. */
    val url: String = "",
    /** The hub's management key. Stays on this desktop. */
    val key: String = "",
)

class AiUsage(private val scope: CoroutineScope, private val config: () -> AiConfig) {
    private val _state = MutableStateFlow(AiState())
    val state: StateFlow<AiState> = _state

    private var job: Job? = null
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    private val historyFile = File(Paths.dir, "ai-history.json")
    private var history: Map<String, Series> = loadHistory()

    private data class HubAddr(val url: String, val key: String)

    fun start() {
        job = scope.launch(Dispatchers.IO) { loop() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** The new loop waits for the old one to finish, so two never read or save history at once. */
    fun restart() {
        val old = job
        old?.cancel()
        job = scope.launch(Dispatchers.IO) { old?.join(); loop() }
    }

    /** Reads the hub now. */
    fun refresh() { kick.trySend(Unit) }

    private suspend fun loop() {
        while (true) {
            val c = config()
            if (!c.enabled) { _state.value = AiState(); return }
            val hub = if (c.auto) fromT3() else HubAddr(c.url.trim(), c.key.trim()).takeIf { it.url.isNotEmpty() && it.key.isNotEmpty() }
            if (hub == null) {
                _state.value = AiState(error = if (c.auto) "T3 Code has no CLIProxyAPI usage source" else "Set the hub's address and management key")
            } else {
                read(hub)
            }
            withTimeoutOrNull(POLL_MS) { kick.receive() }
        }
    }

    // --- reading ------------------------------------------------------------------------------

    private suspend fun read(hub: HubAddr) {
        val prev = _state.value
        val files = runCatching { management(hub, "auth-files", null).jsonObject["files"] as? JsonArray }
            .getOrElse { e -> _state.value = prev.copy(configured = true, error = e.message ?: "Can't reach the hub"); return }
            ?: return run { _state.value = prev.copy(configured = true, error = "The hub sent no accounts") }
        val now = System.currentTimeMillis()
        val accounts = kotlinx.coroutines.coroutineScope {
            files.mapNotNull { it as? JsonObject }
                .filter { it.bool("disabled") != true && it.str("provider") in PROVIDERS }
                .map { f ->
                    async {
                        val provider = f.str("provider")!!
                        val email = f.str("email")
                        runCatching { readAccount(hub, f, provider, now) }.fold(
                            { AiAccount(provider, email, windows = it) },
                            { e ->
                                // Keep the last windows read, marked as failed.
                                val old = prev.accounts.find { it.provider == provider && it.email == email }
                                AiAccount(provider, email, windows = old?.windows.orEmpty(), error = e.message ?: "Couldn't read usage")
                            },
                        )
                    }
                }.awaitAll()
        }
        // History: one series per account and window, trimmed to the window (or a week).
        val next = mutableMapOf<String, Series>()
        val withHistory = accounts.map { a ->
            a.copy(windows = a.windows.map { w ->
                val key = "${a.provider}|${a.email}|${w.id}"
                val old = history[key] ?: Series()
                val since = if (w.resetsAt != null && w.spanMs != null) w.resetsAt!! - w.spanMs!! else now - WEEK_MS
                val s = if (a.error == null) old.plus(now, w.used, since) else old.since(since)
                next[key] = s
                w.copy(history = s)
            })
        }
        if (next != history) { history = next; saveHistory(next) }
        _state.value = AiState(configured = true, accounts = withHistory, checkedAt = if (accounts.any { it.error == null }) now else prev.checkedAt)
    }

    private fun readAccount(hub: HubAddr, f: JsonObject, provider: String, now: Long): List<AiWindow> {
        val index = f.str("auth_index") ?: error("No account index")
        return when (provider) {
            "claude" -> claude(apiCall(hub, index, "https://api.anthropic.com/api/oauth/usage", CLAUDE_HEADERS))
            "codex" -> {
                val account = (f["id_token"] as? JsonObject)?.str("chatgpt_account_id")?.takeIf { it.isNotBlank() }
                codex(apiCall(hub, index, "https://chatgpt.com/backend-api/wham/usage", CODEX_HEADERS + listOfNotNull(account?.let { "Chatgpt-Account-Id" to it })))
            }
            "antigravity" -> {
                val project = f.str("project_id") ?: error("No Antigravity project")
                val body = buildJsonObject { put("project", project) }.toString()
                // Google answers differently per endpoint (a personal account's real quota is on daily):
                // ask both, the first answer for a bucket wins.
                val seen = mutableSetOf<String>()
                ANTIGRAVITY_ENDPOINTS.flatMap { base ->
                    runCatching { antigravity(apiCall(hub, index, "$base/v1internal:retrieveUserQuotaSummary", ANTIGRAVITY_HEADERS, body), now) }.getOrDefault(emptyList())
                }.filter { seen.add(it.id) }.ifEmpty { error("No Antigravity quota reported") }
            }
            else -> emptyList()
        }
    }

    private fun claude(o: JsonObject): List<AiWindow> {
        fun win(key: String, id: String, title: String, span: Long) = (o[key] as? JsonObject)?.let { w ->
            val used = w.num("utilization") ?: return@let null
            AiWindow(id, title, used.toFloat(), iso(w.str("resets_at")), span)
        }
        val scoped = (o["limits"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { l ->
            if (l.str("kind") != "weekly_scoped") return@mapNotNull null
            val name = ((l["scope"] as? JsonObject)?.get("model") as? JsonObject)?.str("display_name") ?: return@mapNotNull null
            val used = l.num("percent") ?: return@mapNotNull null
            AiWindow("week:$name", (if (name.startsWith("Claude")) name else "Claude $name") + " week", used.toFloat(), iso(l.str("resets_at")), WEEK_MS)
        }
        return listOfNotNull(win("five_hour", "5h", "Claude 5h", 5 * HOUR_MS), win("seven_day", "week", "Claude week", WEEK_MS)) + scoped
    }

    private fun codex(o: JsonObject): List<AiWindow> {
        val limits = o["rate_limit"] as? JsonObject ?: return emptyList()
        return listOf("primary_window", "secondary_window").mapNotNull { k ->
            val w = limits[k] as? JsonObject ?: return@mapNotNull null
            val used = w.num("used_percent") ?: return@mapNotNull null
            val secs = w.num("limit_window_seconds")?.toLong()
            val id = when (secs) {
                5 * 3600L -> "5h"
                7 * 86400L -> "week"
                30 * 86400L -> "month"
                null -> k.substringBefore('_')
                else -> if (secs % 86400L == 0L) "${secs / 86400}d" else "${secs / 3600}h"
            }
            AiWindow(id, "Codex $id", used.toFloat(), w.num("reset_at")?.let { (it * 1000).toLong() }, secs?.let { it * 1000 })
        }
    }

    private fun antigravity(o: JsonObject, now: Long): List<AiWindow> {
        val groups = (o["groups"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        return groups.flatMap { g ->
            (g["buckets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.mapNotNull { b ->
                if (b.bool("disabled") == true) return@mapNotNull null
                val id = b.str("bucketId") ?: return@mapNotNull null
                val remaining = b.num("remainingFraction") ?: return@mapNotNull null
                val (short, span) = when (b.str("window")) {
                    "5h" -> "5h" to 5 * HOUR_MS
                    "weekly" -> "week" to WEEK_MS
                    else -> (b.str("displayName") ?: "quota") to null
                }
                val family = when {
                    id.startsWith("3p-") -> "Claude (AG)"
                    id.startsWith("gemini-argon-") -> "Argon"
                    id.startsWith("gemini-carbon-") -> "Carbon"
                    id.startsWith("gemini-") -> "Gemini"
                    else -> g.str("displayName") ?: "Antigravity"
                }
                // An unused window reports a reset one window from now that keeps moving: not a real reset.
                var reset = iso(b.str("resetTime"))
                if (remaining >= 1.0 && span != null && reset != null && kotlin.math.abs(reset - now - span) <= 60_000L) reset = null
                AiWindow(id, "$family $short", ((1 - remaining.coerceIn(0.0, 1.0)) * 100).toFloat(), reset, span)
            }
        }
    }

    // --- hub requests -------------------------------------------------------------------------

    private fun management(hub: HubAddr, path: String, body: String?): JsonElement {
        val base = hub.url.trimEnd('/').removeSuffix("/management.html").trimEnd('/')
        val req = HttpRequest.newBuilder(URI("$base/v0/management/$path"))
            .timeout(Duration.ofSeconds(20))
            .header("Authorization", "Bearer ${hub.key}")
            .apply { if (body != null) header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)) else GET() }
            .build()
        val res = try {
            http.send(req, HttpResponse.BodyHandlers.ofString())
        } catch (e: Exception) {
            throw IllegalStateException("Can't reach the hub (${e.javaClass.simpleName})")
        }
        when (res.statusCode()) {
            in 200..299 -> {}
            401, 403 -> error("The hub refused the management key")
            else -> error("The hub answered HTTP ${res.statusCode()}")
        }
        return json.parseToJsonElement(res.body())
    }

    /** A request made by the hub with the account's own token (`$TOKEN$` in a header). */
    private fun apiCall(hub: HubAddr, authIndex: String, url: String, headers: Map<String, String>, data: String? = null): JsonObject {
        val body = buildJsonObject {
            put("auth_index", authIndex)
            put("method", if (data == null) "GET" else "POST")
            put("url", url)
            put("header", JsonObject(headers.mapValues { JsonPrimitive(it.value) }))
            if (data != null) put("data", data)
        }
        val res = management(hub, "api-call", body.toString()).jsonObject
        val code = res.num("status_code")?.toInt() ?: error("Odd answer from the hub")
        if (code !in 200..299) error("The provider answered HTTP $code")
        return json.parseToJsonElement(res.str("body") ?: "{}").jsonObject
    }

    /** The CLIProxyAPI usage source in T3 Code's settings, with the key T3 saved for it. */
    private fun fromT3(): HubAddr? = runCatching {
        val dir = File(System.getProperty("user.home"), ".t3/userdata")
        val sources = json.parseToJsonElement(File(dir, "settings.json").readText()).jsonObject["usageLimitSources"] as? JsonObject ?: return null
        sources.firstNotNullOfOrNull { (id, v) ->
            val o = v as? JsonObject ?: return@firstNotNullOfOrNull null
            if (o.str("kind") != "cliproxy" || o.bool("enabled") == false) return@firstNotNullOfOrNull null
            val url = o.str("url") ?: return@firstNotNullOfOrNull null
            val name = Base64.getUrlEncoder().withoutPadding().encodeToString(id.toByteArray())
            val key = File(dir, "secrets/usage-limit-source-$name.bin").takeIf { it.isFile }?.readText()?.trim()
            if (key.isNullOrEmpty()) null else HubAddr(url, key)
        }
    }.getOrNull()

    // --- history ------------------------------------------------------------------------------

    private fun loadHistory(): Map<String, Series> = runCatching {
        json.decodeFromString(HISTORY, historyFile.readText())
    }.getOrDefault(emptyMap())

    private fun saveHistory(h: Map<String, Series>) {
        runCatching {
            val tmp = File(Paths.dir, "ai-history.json.tmp")
            tmp.writeText(json.encodeToString(HISTORY, h))
            Paths.restrict(tmp)
            Files.move(tmp.toPath(), historyFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        }
    }

    private companion object {
        const val POLL_MS = 2 * 60_000L
        const val HOUR_MS = 3_600_000L
        const val WEEK_MS = 7 * 24 * HOUR_MS
        val PROVIDERS = setOf("claude", "codex", "antigravity")
        val json = Json { ignoreUnknownKeys = true }
        val HISTORY = MapSerializer(String.serializer(), Series.serializer())

        // What each provider's own client sends (as T3 Code does).
        val CLAUDE_HEADERS = mapOf(
            "Authorization" to "Bearer \$TOKEN\$",
            "anthropic-beta" to "oauth-2025-04-20",
            "User-Agent" to "claude-code/2.1.273",
        )
        val CODEX_HEADERS = mapOf(
            "Authorization" to "Bearer \$TOKEN\$",
            "Content-Type" to "application/json",
            "OpenAI-Beta" to "codex-1",
            "Originator" to "Codex Desktop",
        )
        val ANTIGRAVITY_HEADERS = mapOf(
            "Authorization" to "Bearer \$TOKEN\$",
            "Content-Type" to "application/json",
            // Google only reports the Gemini groups to the Antigravity client.
            "User-Agent" to "antigravity/hub/2.24.0 (aidev_client; os_type=linux; arch=x64; cl=963137146)",
        )
        val ANTIGRAVITY_ENDPOINTS = listOf("https://daily-cloudcode-pa.googleapis.com", "https://cloudcode-pa.googleapis.com")

        fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.num(k: String) = (this[k] as? JsonPrimitive)?.doubleOrNull
        fun JsonObject.bool(k: String) = (this[k] as? JsonPrimitive)?.booleanOrNull
        fun iso(s: String?): Long? = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() }
    }
}

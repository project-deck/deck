package dev.ryly.deck.desktop.plugins

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.ryly.deck.desktop.link.Paths
import dev.ryly.deck.desktop.sys.HostExec
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.web.InstalledPlugin
import dev.ryly.deck.web.PluginChoice
import dev.ryly.deck.web.PluginManifest
import dev.ryly.deck.web.WebJson
import dev.ryly.deck.web.relayBase
import dev.ryly.deck.web.resolveUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.TimeUnit

// Installed plugins: downloaded from GitHub (or run from a folder while developing one), started
// with the desktop and stopped with it, restarted when they crash, with their settings and log.
// Each is an HTTP server listening only on this PC; decks reach it through the desktop's relay
// (Relay.kt), so nothing new is open on the network.
//
// Files, in the config folder's plugins/: installed.json, and per plugin <id>/ with its versions
// (app-*), its data/ and its settings.json.

/** Where an installed plugin came from: a GitHub repository, or a folder on this PC. */
@Serializable
data class InstalledEntry(
    val id: String,
    /** "owner/repo", or null for a folder. */
    val repo: String? = null,
    /** The files it runs from (a folder of its own, or the folder it was added from). */
    val dir: String,
    val version: String = "",
    val enabled: Boolean = true,
    /** The version before the last update, kept to go back to. */
    val previousDir: String? = null,
    val previousVersion: String? = null,
    /** GitHub: the last release list's ETag (an unchanged list doesn't count against the hourly limit), and when it was checked. */
    val etag: String? = null,
    val checkedAt: Long = 0,
    /** A newer release, when the last check found one. */
    val update: UpdateInfo? = null,
) {
    val local: Boolean get() = repo == null
}

@Serializable
data class UpdateInfo(val version: String, val tag: String, val notes: String = "")

enum class RunState { OFF, STARTING, RUNNING, RESTARTING, FAILED }

/** A plugin as it runs right now. */
data class RunInfo(
    val state: RunState = RunState.OFF,
    /** Why it isn't running, or what went wrong with its manifest. */
    val error: String? = null,
    val port: Int? = null,
    val pkg: PluginPackage? = null,
    /** Its widgets, with URLs the deck can use (desktop://, see WebConfig.kt). */
    val manifest: PluginManifest? = null,
)

/** The last lines a plugin printed. [version] changes with each new line. */
class PluginLog {
    private val lines = ArrayDeque<String>()
    val version = MutableStateFlow(0)

    fun add(line: String) {
        synchronized(lines) {
            lines.addLast(line.take(2000))
            while (lines.size > MAX_LINES) lines.removeFirst()
        }
        version.value++
    }

    fun text(): String = synchronized(lines) { lines.joinToString("\n") }

    private companion object { const val MAX_LINES = 1000 }
}

@Serializable
private data class InstalledFile(val plugins: List<InstalledEntry> = emptyList())

class PluginManager(private val scope: CoroutineScope, private val pcId: () -> String) {
    private val root = File(Paths.dir, "plugins").apply { mkdirs(); Paths.restrict(this, dir = true) }
    private val storeFile = File(root, "installed.json")
    private val github = GitHub()
    private val local: HttpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(2)).build()
    /** One install, update or removal at a time. */
    private val busy = Mutex()

    /** Installed plugins, in the order they were added. Compose state, changed on the main thread. */
    var entries by mutableStateOf(load()); private set
    /** How each one runs. */
    val runs = mutableStateMapOf<String, RunInfo>()
    val logs = java.util.concurrent.ConcurrentHashMap<String, PluginLog>()

    private val jobs = mutableMapOf<String, Job>()
    private val processes = java.util.concurrent.ConcurrentHashMap<String, Process>()
    private var checker: Job? = null

    init {
        // If the desktop is killed, its plugins go with it.
        Runtime.getRuntime().addShutdownHook(Thread { processes.values.forEach { kill(it, family(it)) } })
    }

    fun start() {
        entries.filter { it.enabled }.forEach { launch(it.id) }
        checker = scope.launch {
            delay(30_000)
            while (isActive) {
                checkUpdates(force = false)
                delay(3_600_000)
            }
        }
    }

    /** Stops every plugin (the desktop is quitting). Blocks for a few seconds at most. */
    fun stopAll() {
        checker?.cancel()
        jobs.values.forEach { it.cancel() }
        val all = processes.values.toList().associateWith(::family)
        all.keys.forEach(::ask)
        val until = System.currentTimeMillis() + 3000
        all.keys.forEach { p -> runCatching { p.waitFor((until - System.currentTimeMillis()).coerceAtLeast(0), TimeUnit.MILLISECONDS) } }
        all.forEach { (p, kids) -> kill(p, kids) }
    }

    fun entry(id: String) = entries.find { it.id == id }
    fun log(id: String) = logs.getOrPut(id) { PluginLog() }

    /** The port a running plugin listens on, for the relay. Any thread. */
    fun port(id: String): Int? = runs[id]?.takeIf { it.state == RunState.RUNNING || it.state == RunState.STARTING }?.port

    /** What decks are told: each plugin with its widgets while it runs. */
    fun forDecks(): List<InstalledPlugin> = entries.map { e ->
        val r = runs[e.id] ?: RunInfo()
        InstalledPlugin(
            id = e.id,
            name = r.pkg?.name ?: e.id,
            icon = r.pkg?.icon,
            version = e.version.ifEmpty { null },
            manifest = r.manifest,
            running = r.state == RunState.RUNNING && r.manifest != null,
            error = when {
                !e.enabled -> "Turned off"
                r.state == RunState.RUNNING && r.manifest == null -> r.error ?: "Starting"
                r.state == RunState.RUNNING -> null
                r.state == RunState.STARTING -> "Starting"
                else -> r.error ?: "Not running"
            },
        )
    }

    // --- installing -----------------------------------------------------------------------------

    /** Installs the newest release of a GitHub repository ("owner/repo" or its link). Returns its id. */
    suspend fun installFromGitHub(text: String, onStep: (String) -> Unit = {}): String = busy.withLock {
        val repo = parseRepo(text) ?: throw IOException("Use owner/repo or a github.com link")
        onStep("Finding its latest release")
        val list = github.releases(repo) ?: throw IOException("GitHub didn't answer")
        val release = github.newest(repo, list.releases)
        val id = release.pkg.id
        entry(id)?.let { e -> if (e.repo != repo) throw IOException("A plugin called $id is already installed") }
        onStep("Downloading ${release.pkg.name} ${release.pkg.version.ifEmpty { release.tag }}")
        val dir = fetch(release)
        val old = entry(id)
        val e = InstalledEntry(
            id, repo, dir.path, release.pkg.version.ifEmpty { release.tag }, enabled = old?.enabled ?: true,
            previousDir = old?.dir, previousVersion = old?.version, etag = list.etag, checkedAt = System.currentTimeMillis(),
        )
        old?.previousDir?.let { dropDir(it) }
        save(entries.filter { it.id != id } + e)
        relaunch(id)
        id
    }

    /** Adds a plugin from a folder on this PC (one being developed): it runs from there. Returns its id. */
    suspend fun installFromFolder(path: String): String = busy.withLock {
        val dir = File(path.trim().replaceFirst(Regex("^~"), System.getProperty("user.home"))).absoluteFile
        val pkg = withContext(Dispatchers.IO) { readPackage(dir) }
        pkg.problem()?.let { throw IOException(it) }
        entry(pkg.id)?.let { e -> if (e.dir != dir.path) throw IOException("A plugin called ${pkg.id} is already installed") }
        save(entries.filter { it.id != pkg.id } + InstalledEntry(pkg.id, null, dir.path, pkg.version))
        relaunch(pkg.id)
        pkg.id
    }

    /** Installs the update the last check found. */
    suspend fun update(id: String) {
        val e = entry(id) ?: return
        installFromGitHub(e.repo ?: return)
    }

    /** Goes back to the version before the last update. */
    suspend fun rollBack(id: String) = busy.withLock {
        val e = entry(id) ?: return@withLock
        val prev = e.previousDir ?: return@withLock
        // Stopped first: its files may be in use (locked, on Windows) while it runs.
        stopRun(id)
        dropDir(e.dir)
        save(entries.map { if (it.id == id) it.copy(dir = prev, version = e.previousVersion.orEmpty(), previousDir = null, previousVersion = null, update = null, etag = null, checkedAt = 0) else it })
        relaunch(id)
    }

    /** Stops and removes [id] with its settings and data (a folder it was added from stays). */
    suspend fun uninstall(id: String) = busy.withLock {
        stopRun(id)
        val e = entry(id) ?: return@withLock
        save(entries.filter { it.id != id })
        withContext(Dispatchers.Main) { runs.remove(id) }
        withContext(Dispatchers.IO) {
            if (!e.local) File(e.dir).deleteRecursively()
            File(root, id).deleteRecursively()
        }
    }

    fun setEnabled(id: String, on: Boolean) = scope.launch {
        busy.withLock {
            if (entry(id) == null) return@withLock
            save(entries.map { if (it.id == id) it.copy(enabled = on) else it })
            if (on) launch(id) else { stopRun(id); setRun(id, RunInfo(RunState.OFF, pkg = runs[id]?.pkg)) }
        }
    }

    fun restart(id: String) = scope.launch { busy.withLock { if (entry(id) != null) relaunch(id) } }

    /** Checks each GitHub plugin for a newer release (at most once a day unless [force]). */
    suspend fun checkUpdates(force: Boolean) {
        val now = System.currentTimeMillis()
        for (e in entries.filter { it.repo != null && (force || now - it.checkedAt > DAY) }) {
            val repo = e.repo!!
            runCatching {
                val list = github.releases(repo, e.etag.takeIf { !force })
                val update = if (list == null) e.update else {
                    val r = github.newest(repo, list.releases)
                    val v = r.pkg.version.ifEmpty { r.tag }
                    if (compareVersions(v, e.version) > 0) UpdateInfo(v, r.tag, r.notes) else null
                }
                save(entries.map { if (it.id == e.id) it.copy(update = update, etag = list?.etag ?: e.etag, checkedAt = now) else it })
            }.onFailure { log(e.id).add("[deck] Couldn't check for updates: ${it.message}") }
        }
    }

    /** Downloads and unpacks [r] into a new folder of its own. */
    private suspend fun fetch(r: Release): File = withContext(Dispatchers.IO) {
        val home = File(root, r.pkg.id).apply { mkdirs() }
        val dir = File(home, "app-" + r.tag.replace(Regex("[^A-Za-z0-9._-]"), "_") + "-" + System.currentTimeMillis().toString(36))
        val tmp = Files.createTempFile("deck-plugin", r.archiveName.substringAfterLast('/')).toFile()
        try {
            github.download(r.archiveUrl, tmp)
            unpack(tmp, r.archiveName, dir)
            val pkg = readPackage(dir)
            if (pkg.id != r.pkg.id) throw IOException("The release's files are for another plugin (${pkg.id})")
            pkg.problem()?.let { throw IOException(it) }
            dir
        } catch (e: Exception) {
            dir.deleteRecursively()
            throw e
        } finally {
            tmp.delete()
        }
    }

    private fun dropDir(path: String) {
        val f = File(path)
        // Only the folders this manager made: never one a plugin was added from.
        if (f.canonicalPath.startsWith(root.canonicalPath + File.separator)) f.deleteRecursively()
    }

    // --- settings -------------------------------------------------------------------------------

    fun settingsFile(id: String) = File(File(root, id).apply { mkdirs() }, "settings.json")

    /** The settings' values as stored (defaults for those never set). */
    fun settings(id: String): Map<String, String> {
        val pkg = runs[id]?.pkg ?: entry(id)?.let { runCatching { readPackage(File(it.dir)) }.getOrNull() } ?: return emptyMap()
        val stored = runCatching { WebJson.parseToJsonElement(settingsFile(id).readText()) as? JsonObject }.getOrNull().orEmpty()
        return pkg.settings.associate { o -> o.key to ((stored[o.key] as? JsonPrimitive)?.contentOrNull ?: o.default.orEmpty()) }
    }

    /** Stores a setting; the plugin is restarted to use it (or told, if it takes them live). */
    fun setSetting(id: String, key: String, value: String) {
        val pkg = runs[id]?.pkg ?: entry(id)?.let { runCatching { readPackage(File(it.dir)) }.getOrNull() } ?: return
        writeSettings(id, pkg, settings(id) + (key to value))
        scope.launch {
            val port = runs[id]?.port
            if (pkg.liveSettings && port != null && runs[id]?.state == RunState.RUNNING) {
                val ok = runCatching {
                    withContext(Dispatchers.IO) {
                        local.send(
                            HttpRequest.newBuilder(URI(near(port, pkg, "settings"))).timeout(Duration.ofSeconds(5))
                                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(settingsFile(id).readText())).build(),
                            HttpResponse.BodyHandlers.discarding(),
                        ).statusCode() in 200..299
                    }
                }.getOrDefault(false)
                if (ok) { loadManifest(id, port, pkg); return@launch }
            }
            busy.withLock { if (entry(id) != null) relaunch(id) }
        }
    }

    /** Typed values: on/off settings as booleans, numbers as numbers, the rest as text. */
    private fun writeSettings(id: String, pkg: PluginPackage, values: Map<String, String>) {
        val o = JsonObject(
            pkg.settings.associate { opt ->
                val v = values[opt.key] ?: opt.default.orEmpty()
                opt.key to when (opt.type) {
                    "bool" -> JsonPrimitive(v == "true" || v == "1")
                    "number" -> v.toDoubleOrNull()?.let { n -> if (n == kotlin.math.floor(n) && kotlin.math.abs(n) < 1e15) JsonPrimitive(n.toLong()) else JsonPrimitive(n) } ?: JsonPrimitive(v)
                    else -> JsonPrimitive(v)
                }
            },
        )
        val f = settingsFile(id)
        val tmp = File(f.parentFile, "settings.json.tmp")
        tmp.writeText(o.toString())
        Paths.restrict(tmp)
        Files.move(tmp.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    /** The choices a running plugin offers for a dynamic setting (GET choices/<key>). */
    suspend fun choices(id: String, key: String): List<PluginChoice> {
        val r = runs[id] ?: return emptyList()
        val port = r.port ?: return emptyList()
        val pkg = r.pkg ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val resp = local.send(HttpRequest.newBuilder(URI(near(port, pkg, "choices/" + dev.ryly.deck.web.urlEncode(key)))).timeout(Duration.ofSeconds(10)).build(), HttpResponse.BodyHandlers.ofString())
            if (resp.statusCode() != 200) throw IOException("The plugin answered ${resp.statusCode()}")
            val list = WebJson.parseToJsonElement(resp.body()) as? JsonArray ?: throw IOException("The plugin's choices aren't a list")
            list.mapNotNull { e ->
                when (e) {
                    is JsonPrimitive -> e.contentOrNull?.let { PluginChoice(it) }
                    is JsonObject -> runCatching { WebJson.decodeFromJsonElement(PluginChoice.serializer(), e) }.getOrNull()
                    else -> null
                }
            }
        }
    }

    // --- running --------------------------------------------------------------------------------

    private fun launch(id: String) {
        if (jobs[id]?.isActive == true) return
        jobs[id] = scope.launch(Dispatchers.IO) { loop(id) }
    }

    private suspend fun relaunch(id: String) {
        stopRun(id)
        if (entry(id)?.enabled == true) launch(id)
    }

    private suspend fun stopRun(id: String) {
        val job = jobs.remove(id) ?: return
        job.cancel()
        job.join()
    }

    /** Runs [id] until cancelled, starting it again after crashes (waiting longer each time). */
    private suspend fun loop(id: String) {
        var backoff = 2000L
        while (true) {
            val e = entry(id) ?: return
            val pkg = try {
                withContext(Dispatchers.IO) { readPackage(File(e.dir)) }.also { p -> p.problem()?.let { throw IOException(it) } }
            } catch (ex: Exception) {
                setRun(id, RunInfo(RunState.FAILED, ex.message ?: "Can't read its plugin.json"))
                return
            }
            val started = System.currentTimeMillis()
            val code = try {
                runOnce(id, File(e.dir), pkg)
            } catch (ex: IOException) {
                setRun(id, RunInfo(RunState.FAILED, ex.message, pkg = pkg))
                log(id).add("[deck] ${ex.message}")
                return
            }
            if (System.currentTimeMillis() - started > 60_000) backoff = 2000L
            val why = "Stopped (exit code $code); starting again in ${backoff / 1000} s"
            log(id).add("[deck] $why")
            setRun(id, RunInfo(RunState.RESTARTING, why, pkg = pkg))
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(60_000L)
        }
    }

    /** One run of [pkg] from [dir]: returns its exit code; cancelling stops it. Throws when it can't start. */
    private suspend fun runOnce(id: String, dir: File, pkg: PluginPackage): Int {
        val port = freePort()
        val home = File(root, id).apply { mkdirs() }
        val data = File(home, "data").apply { mkdirs() }
        if (!settingsFile(id).exists() || pkg.settings.isNotEmpty()) writeSettings(id, pkg, settings(id))
        val cmd = pkg.command()!!.toMutableList()
        // A program shipped with the plugin runs from its folder (and needs to be executable: zips don't keep that).
        File(dir, cmd[0]).takeIf { it.isFile }?.let { f -> f.setExecutable(true); cmd[0] = f.absolutePath }
        val env = mapOf(
            "DECK_PORT" to port.toString(),
            "DECK_SETTINGS" to settingsFile(id).absolutePath,
            "DECK_DATA" to data.absolutePath,
            "DECK_PLUGIN_ID" to id,
            "PYTHONUNBUFFERED" to "1",
        )
        log(id).add("[deck] Starting ${pkg.name} ${pkg.version} on port $port: ${cmd.joinToString(" ")}")
        val p = try {
            HostExec.spawn(cmd, dir, env)
        } catch (e: Exception) {
            throw IOException("Can't start ${cmd[0]}: ${e.message}")
        }
        processes[id] = p
        val reader = Thread({
            runCatching { p.inputStream.bufferedReader().useLines { lines -> lines.forEach { log(id).add(it) } } }
        }, "plugin-$id").apply { isDaemon = true; start() }
        // Everything after starting it is inside the try, so a stop at any point still ends it.
        try {
            setRun(id, RunInfo(RunState.STARTING, port = port, pkg = pkg))
            return withContext(Dispatchers.IO) {
                val watch = launch { awaitManifest(id, port, pkg, p) }
                val code = runInterruptible { p.waitFor() }
                watch.cancel()
                code
            }
        } finally {
            withContext(NonCancellable) {
                processes.remove(id)
                if (p.isAlive) {
                    // Its children, found while it's still their parent (asking it to stop may orphan them).
                    val kids = family(p)
                    ask(p)
                    runCatching { runInterruptible(Dispatchers.IO) { p.waitFor(3, TimeUnit.SECONDS) } }
                    kill(p, kids)
                }
                reader.join(500)
            }
        }
    }

    /** Waits for the plugin to serve its manifest; it's running once it does. */
    private suspend fun awaitManifest(id: String, port: Int, pkg: PluginPackage, p: Process) {
        val start = System.currentTimeMillis()
        while (p.isAlive) {
            if (loadManifest(id, port, pkg)) return
            delay(if (System.currentTimeMillis() - start < 30_000) 400 else 5000)
        }
    }

    /** Reloads [id]'s manifest (after it started, or took new settings). True when it loaded. */
    private suspend fun loadManifest(id: String, port: Int, pkg: PluginPackage): Boolean {
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val url = "http://127.0.0.1:$port" + pkg.manifest.let { if (it.startsWith("/")) it else "/$it" }
                val resp = local.send(HttpRequest.newBuilder(URI(url)).header("Accept", "application/json").timeout(Duration.ofSeconds(5)).build(), HttpResponse.BodyHandlers.ofString())
                if (resp.statusCode() != 200) throw IOException("Its manifest answered ${resp.statusCode()}")
                val json = rewrite(WebJson.parseToJsonElement(resp.body()), url, port, id)
                WebJson.decodeFromJsonElement(PluginManifest.serializer(), json)
            }
        }
        val m = result.getOrNull()
        if (m != null) setRun(id, RunInfo(RunState.RUNNING, port = port, pkg = pkg, manifest = m))
        else if (result.exceptionOrNull() !is java.net.ConnectException) setRun(id, RunInfo(RunState.STARTING, result.exceptionOrNull()?.message, port, pkg))
        return m != null
    }

    /**
     * The manifest with URLs decks can use: widgets' endpoints and actions made absolute against the
     * manifest's address, then any address on this PC turned into the plugin's desktop:// one.
     */
    private fun rewrite(e: JsonElement, manifestUrl: String, port: Int, id: String): JsonElement {
        val base = relayBase(pcId(), id).removeSuffix("/")
        val wsBase = base.replaceFirst("desktop://", "desktop-ws://")
        val local = listOf("127.0.0.1", "localhost").flatMap { h -> listOf("http://$h:$port" to base, "ws://$h:$port" to wsBase) }
        // "http://127.0.0.1:4000" mustn't match port 40001: the address has to end there.
        fun ours(s: String, from: String) = s.startsWith(from, true) && (s.length == from.length || s[from.length] in "/?#")
        fun relay(s: String): String = local.firstOrNull { (from, _) -> ours(s, from) }?.let { (from, to) -> to + s.substring(from.length).ifEmpty { "/" } } ?: s
        fun abs(s: String): String = relay(resolveUrl(manifestUrl, s))
        fun action(a: JsonElement): JsonElement = when (a) {
            is JsonPrimitive -> a.contentOrNull?.let { t ->
                val first = t.substringBefore(' ')
                JsonPrimitive(if (' ' in t && first.uppercase() in METHODS) "$first ${abs(t.substringAfter(' ').trim())}" else abs(t))
            } ?: a
            is JsonObject -> JsonObject(a.mapValues { (k, v) -> if (k == "url" && v is JsonPrimitive) JsonPrimitive(abs(v.content)) else v })
            else -> a
        }
        val o = e as? JsonObject ?: return e
        val widgets = (o["widgets"] as? JsonArray)?.map { w ->
            val wo = w as? JsonObject ?: return@map w
            JsonObject(wo.mapValues { (k, v) -> if (k == "url" && v is JsonPrimitive) JsonPrimitive(abs(v.content)) else if (k in ACTIONS) action(v) else v })
        }
        return JsonObject(if (widgets != null) o + ("widgets" to JsonArray(widgets)) else o)
    }

    /** A URL next to the plugin's manifest ("settings", "choices/x"). */
    private fun near(port: Int, pkg: PluginPackage, path: String) = resolveUrl("http://127.0.0.1:$port" + pkg.manifest.let { if (it.startsWith("/")) it else "/$it" }, path)

    private suspend fun setRun(id: String, r: RunInfo) = withContext(Dispatchers.Main) {
        runs[id] = r
    }

    // --- storage --------------------------------------------------------------------------------

    private fun load(): List<InstalledEntry> = runCatching {
        PackageJson.decodeFromString(InstalledFile.serializer(), storeFile.readText()).plugins
    }.getOrDefault(emptyList())

    @Synchronized
    private fun save(list: List<InstalledEntry>) {
        entries = list
        val tmp = File(root, "installed.json.tmp")
        tmp.writeText(PackageJson.encodeToString(InstalledFile.serializer(), InstalledFile(list)))
        Paths.restrict(tmp)
        Files.move(tmp.toPath(), storeFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        const val DAY = 24 * 3_600_000L
        val METHODS = setOf("GET", "POST", "PUT", "PATCH", "DELETE")
        val ACTIONS = setOf("onPress", "onValue", "onRelease", "onIconPress")

        fun freePort(): Int = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }

        /** Asks [p] to stop: its stdin closes, then the polite signal. */
        fun ask(p: Process) {
            runCatching { p.outputStream.close() }
            if (Platform.os != "windows") runCatching { p.destroy() }
        }

        /** Everything [p] started, while it's still running. */
        fun family(p: Process): List<ProcessHandle> = runCatching { p.descendants().toList() }.getOrDefault(emptyList())

        /** Stops [p] and [kids] (from [family], taken before it was asked to stop), now. */
        fun kill(p: Process, kids: List<ProcessHandle>) {
            (kids + runCatching { p.descendants().toList() }.getOrDefault(emptyList())).forEach { runCatching { it.destroyForcibly() } }
            runCatching { p.destroyForcibly() }
        }
    }
}

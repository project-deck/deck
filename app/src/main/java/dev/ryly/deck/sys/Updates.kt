package dev.ryly.deck.sys

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import androidx.core.content.edit
import dev.ryly.deck.BuildConfig
import dev.ryly.deck.update.AppRelease
import dev.ryly.deck.update.Product
import dev.ryly.deck.update.RELEASES_URL
import dev.ryly.deck.update.Version
import dev.ryly.deck.update.between
import dev.ryly.deck.update.parseReleases
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Deck's own updates, from GitHub Releases (shared/core `update/Releases.kt`). Only release builds
 * check: a dev build from ./deck is newer than any release ([BuildConfig.UPDATES]).
 *
 * Checks happen on their own at most every [CHECK_EVERY_MS] ([checkIfDue], when Deck comes to the
 * front), or from Settings › About. Installing is a tap, or by itself while docked and idle when
 * the user turned that on ([installWhenIdle]). Deck is killed as it updates; Android starts it again
 * as Home, and the first start on the new version shows What's new ([whatsNew]).
 */
object Updates {
    enum class Phase { IDLE, CHECKING, DOWNLOADING, INSTALLING }

    data class State(
        val phase: Phase = Phase.IDLE,
        /** The releases newer than this build, newest first: the first is the update. */
        val newer: List<AppRelease> = emptyList(),
        /** While downloading, 0..1. */
        val progress: Float = 0f,
        /** Why the last check or install failed, for About. */
        val error: String? = null,
        /** When the last check succeeded (wall clock), 0 for never. */
        val checkedAt: Long = 0,
    ) {
        val update: AppRelease? get() = newer.firstOrNull()
        val busy: Boolean get() = phase != Phase.IDLE
    }

    const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
    private const val PREFS = "updates"

    val enabled: Boolean get() = BuildConfig.UPDATES

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** The notes to show once after an update: the versions since the one that ran before. */
    private val _whatsNew = MutableStateFlow<List<AppRelease>>(emptyList())
    val whatsNew: StateFlow<List<AppRelease>> = _whatsNew

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }
    private var current = ""

    /** Reads the last check and works out What's new. Call once, at start. */
    fun init(context: Context) {
        current = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull().orEmpty()
        if (!enabled) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val releases = parseReleases(prefs.getString("body", null).orEmpty(), Product.DECK)
        _state.value = State(newer = releases.between(current), checkedAt = prefs.getLong("checkedAt", 0))
        val seen = prefs.getString("seen", null)
        if (seen != null && Version.compare(current, seen) > 0) _whatsNew.value = releases.between(seen, current)
        if (seen != current) prefs.edit { putString("seen", current) }
        // An earlier download is no use once it's installed, or a newer one is out.
        updatesDir(context).listFiles()?.forEach { f -> if (f.name != state.value.update?.let { apkName(it) }) f.delete() }
    }

    /** What's new was shown. */
    fun whatsNewSeen() { _whatsNew.value = emptyList() }

    /** The notes of this version, for About's What's new (empty before the first check). */
    fun currentNotes(context: Context): AppRelease? {
        val body = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("body", null) ?: return null
        return parseReleases(body, Product.DECK, prereleases = true).firstOrNull { it.version == current }
    }

    /** Checks when automatic checks are on and the last one is old enough. */
    fun checkIfDue(context: Context, auto: Boolean) {
        if (!enabled || !auto || _state.value.busy) return
        if (System.currentTimeMillis() - _state.value.checkedAt < CHECK_EVERY_MS) return
        // Not more than once a minute while it fails (offline): Deck comes to the front often.
        if (SystemClock.elapsedRealtime() - lastTry < 60_000) return
        scope.launch { check(context.applicationContext) }
    }

    /** Settings › About › Check now. */
    fun checkNow(context: Context) {
        if (!enabled || _state.value.busy) return
        scope.launch { check(context.applicationContext) }
    }

    private var lastTry = 0L

    private suspend fun check(context: Context): Boolean = lock.withLock {
        lastTry = SystemClock.elapsedRealtime()
        _state.update { it.copy(phase = Phase.CHECKING, error = null) }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        try {
            val req = Request.Builder().url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "Deck/$current")
                .apply { prefs.getString("etag", null)?.let { header("If-None-Match", it) } }
                .build()
            val body = http.newCall(req).execute().use { resp ->
                when (resp.code) {
                    // Nothing changed since the last check (and it doesn't count against GitHub's limit).
                    304 -> prefs.getString("body", null).orEmpty()
                    200 -> resp.body.string().also { prefs.edit { putString("body", it); putString("etag", resp.header("ETag")) } }
                    403, 429 -> throw IOException("GitHub's limit on checks was reached. Try again in an hour.")
                    else -> throw IOException("GitHub answered ${resp.code}")
                }
            }
            val now = System.currentTimeMillis()
            prefs.edit { putLong("checkedAt", now) }
            _state.update { it.copy(phase = Phase.IDLE, newer = parseReleases(body, Product.DECK).between(current), checkedAt = now) }
            true
        } catch (e: Exception) {
            _state.update { it.copy(phase = Phase.IDLE, error = message(e)) }
            false
        }
    }

    /** Downloads the update and hands it to Android's installer. Deck restarts when it's done. */
    fun install(context: Context) {
        if (!enabled || _state.value.busy || _state.value.update == null) return
        scope.launch { install(context.applicationContext, auto = false) }
    }

    /**
     * While docked with the screen blank or locked, when the user turned that on: checks if it's
     * time, then installs, but only if Android lets Deck do it without asking.
     */
    fun installWhenIdle(context: Context) {
        if (!enabled || _state.value.busy) return
        val app = context.applicationContext
        scope.launch {
            if (System.currentTimeMillis() - _state.value.checkedAt >= CHECK_EVERY_MS && !check(app)) return@launch
            if (_state.value.update != null) install(app, auto = true)
        }
    }

    private suspend fun install(context: Context, auto: Boolean) {
        val release = _state.value.update ?: return
        val asset = release.apk(Product.DECK)
        if (asset == null) {
            _state.update { it.copy(error = "Deck ${release.version} has no file for Android") }
            return
        }
        lock.withLock {
            try {
                _state.update { it.copy(phase = Phase.DOWNLOADING, progress = 0f, error = null) }
                val file = download(context, release, asset.url, asset.size, asset.sha256)
                _state.update { it.copy(phase = Phase.INSTALLING) }
                // With root or Shizuku, allow Deck to install apps rather than have Android ask.
                if (!context.packageManager.canRequestPackageInstalls() && Access.now.shell) {
                    Shell.run("appops set ${context.packageName} REQUEST_INSTALL_PACKAGES allow")
                }
                commit(context, file, auto)
            } catch (e: Exception) {
                _state.update { it.copy(phase = Phase.IDLE, error = message(e)) }
            }
        }
    }

    private fun download(context: Context, release: AppRelease, url: String, size: Long, sha256: String?): File {
        val dir = updatesDir(context).apply { mkdirs() }
        val file = File(dir, apkName(release))
        if (file.exists() && file.length() == size && (sha256 == null || sha256Of(file) == sha256)) return file
        val part = File(dir, file.name + ".part")
        http.newCall(Request.Builder().url(url).header("User-Agent", "Deck/$current").build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("The download answered ${resp.code}")
            val total = resp.body.contentLength().takeIf { it > 0 } ?: size
            resp.body.byteStream().use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) _state.update { it.copy(progress = (done.toFloat() / total).coerceIn(0f, 1f)) }
                    }
                }
            }
        }
        if (sha256 != null && sha256Of(part) != sha256) {
            part.delete()
            throw IOException("The download was damaged. Try again.")
        }
        if (!part.renameTo(file)) throw IOException("Couldn't save the download")
        return file
    }

    private fun commit(context: Context, file: File, auto: Boolean) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            // Silent when Android allows it: Deck updating itself, with UPDATE_PACKAGES_WITHOUT_USER_ACTION.
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("deck.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            // Android stops Deck to update it and shows whatever app was open before. Deck opens
            // itself again once it's updated ([onReplaced]), but only after an update it started.
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit(commit = true) { putBoolean("reopen", true) }
            val intent = Intent(context, UpdateReceiver::class.java).putExtra("auto", auto)
            // Mutable: the installer adds its status to it.
            val pending = PendingIntent.getBroadcast(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
    }

    /** The installer's answer. Success never arrives: Android stops Deck to update it. */
    internal fun onStatus(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (intent.getBooleanExtra("auto", false) || confirm == null) {
                    // Nobody's there to answer Android's question: leave it for a tap.
                    val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                    if (id >= 0) runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                    _state.update { it.copy(phase = Phase.IDLE) }
                } else {
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    // Android asks now; if the user says no, the next status is a failure.
                }
            }
            PackageInstaller.STATUS_SUCCESS -> _state.update { it.copy(phase = Phase.IDLE) }
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.update { it.copy(phase = Phase.IDLE) }
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                _state.update { it.copy(phase = Phase.IDLE, error = "Android couldn't install it" + (why?.let { w -> ": $w" } ?: "")) }
            }
        }
    }

    /** Deck was just updated: open it again, when the update was its own. */
    internal fun onReplaced(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean("reopen", false)) return
        prefs.edit(commit = true) { remove("reopen") }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .setClassName(context.packageName, "dev.ryly.deck.MainActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(home) }
    }

    private fun updatesDir(context: Context) = File(context.cacheDir, "updates")
    private fun apkName(release: AppRelease) = "Deck-${release.version}.apk"

    private fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun message(e: Exception): String = when (e) {
        is java.net.UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException -> "Couldn't reach GitHub"
        else -> e.message ?: e.javaClass.simpleName
    }
}

/** Gets the installer's status for [Updates]. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Updates.onReplaced(context)
        else Updates.onStatus(context, intent)
    }
}

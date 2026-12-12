package dev.ryly.deck.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * An Android app's updates from GitHub Releases ([parseReleases]): checks for them, downloads and
 * installs them. Deck keeps itself and Deck Keyboard up to date; DeckTV keeps itself.
 *
 * The app keeps one for as long as it runs, and passes the installer's answers to it from a
 * receiver of its own ([onStatus]), which also reopens the app after it updated itself
 * ([onReplaced], on MY_PACKAGE_REPLACED). Its manifest needs REQUEST_INSTALL_PACKAGES, and
 * UPDATE_PACKAGES_WITHOUT_USER_ACTION so Android doesn't ask each time: it lets an app update
 * itself, and the apps it installed, once it may install apps at all.
 */
class Updater(
    context: Context,
    /** Only release builds update anything: a dev build from ./deck is newer than any release. */
    val enabled: Boolean,
    /** What this app keeps up to date, and their packages. Its own is one of them. */
    private val apps: Map<Product, String>,
    /** The app's receiver, which passes the installer's answers to [onStatus]. */
    private val receiver: Class<*>,
    /** Before installing a package: lets this app install it without Android asking, when it can (root, Shizuku). */
    private val prepare: suspend (pkg: String) -> Unit = {},
) {
    enum class Phase { IDLE, CHECKING, DOWNLOADING, INSTALLING }

    /** An installed app with newer releases ([newer], newest first: the first is the update). */
    data class Update(val product: Product, val packageName: String, val newer: List<AppRelease>) {
        val release: AppRelease get() = newer.first()
    }

    data class State(
        val phase: Phase = Phase.IDLE,
        /** This app's own comes last: installing it stops the app. */
        val updates: List<Update> = emptyList(),
        /** While downloading, 0..1. */
        val progress: Float = 0f,
        /** The app being downloaded or installed. */
        val working: Product? = null,
        /** Why the last check or install failed. */
        val error: String? = null,
        /** When the last check succeeded (wall clock), 0 for never. */
        val checkedAt: Long = 0,
    ) {
        val busy: Boolean get() = phase != Phase.IDLE
    }

    private val app = context.applicationContext
    private val self = app.packageName
    private val product = apps.entries.first { it.value == self }.key
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var lastTry = 0L

    /** This app's version. */
    val current: String = installedVersion(self).orEmpty()

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** The notes to show once after an update: the versions since the one that ran before. */
    private val _whatsNew = MutableStateFlow<List<AppRelease>>(emptyList())
    val whatsNew: StateFlow<List<AppRelease>> = _whatsNew

    /** Installs waiting for the installer's answer, by session. */
    private val waiting = ConcurrentHashMap<Int, CompletableDeferred<Boolean>>()

    init {
        if (enabled) {
            val body = cachedBody()
            _state.value = State(updates = updatesFrom(body), checkedAt = prefs.getLong(CHECKED_AT, 0))
            val seen = prefs.getString(SEEN, null)
            if (seen != null && Version.compare(current, seen) > 0) _whatsNew.value = parseReleases(body, product).between(seen, current)
            if (seen != current) prefs.edit().putString(SEEN, current).apply()
            // An earlier download is no use once it's installed, or a newer one is out.
            val keep = _state.value.updates.map { fileName(it) }.toSet()
            downloads().listFiles()?.forEach { f -> if (f.name !in keep) f.delete() }
        }
    }

    /** What's new was shown. */
    fun whatsNewSeen() { _whatsNew.value = emptyList() }

    /** The notes of this version, for What's new in Settings (null before the first check). */
    fun currentNotes(): AppRelease? =
        parseReleases(cachedBody(), product, prereleases = true).firstOrNull { it.version == current }

    /** Works the updates out again, without checking: another app may have been installed or updated. */
    fun refresh() {
        if (!enabled || _state.value.busy) return
        scope.launch { _state.update { if (it.busy) it else it.copy(updates = updatesFrom(cachedBody())) } }
    }

    /** Checks when [auto] (the user's Check automatically) is on and the last check is old enough. */
    fun checkIfDue(auto: Boolean) {
        if (!enabled || !auto || _state.value.busy) return
        if (System.currentTimeMillis() - _state.value.checkedAt < CHECK_EVERY_MS) return
        // Not more than once a minute while it fails (offline): apps come to the front often.
        if (SystemClock.elapsedRealtime() - lastTry < 60_000) return
        scope.launch { check() }
    }

    /** Settings' Check for updates. */
    fun checkNow() {
        if (!enabled || _state.value.busy) return
        scope.launch { check() }
    }

    /** Downloads every update and installs it, this app's own last. */
    fun install() {
        if (!enabled || _state.value.busy || _state.value.updates.isEmpty()) return
        scope.launch { installAll(auto = false) }
    }

    /**
     * Unattended (the deck docked and idle, when the user turned that on): checks if it's time,
     * then installs, but only what Android lets this app install without asking.
     */
    fun installWhenIdle() {
        if (!enabled || _state.value.busy) return
        scope.launch {
            if (System.currentTimeMillis() - _state.value.checkedAt >= CHECK_EVERY_MS && !check()) return@launch
            if (_state.value.updates.isNotEmpty()) installAll(auto = true)
        }
    }

    private suspend fun check(): Boolean = lock.withLock {
        lastTry = SystemClock.elapsedRealtime()
        _state.update { it.copy(phase = Phase.CHECKING, error = null) }
        try {
            val body = fetch()
            val now = System.currentTimeMillis()
            prefs.edit().putLong(CHECKED_AT, now).apply()
            _state.update { it.copy(phase = Phase.IDLE, updates = updatesFrom(body), checkedAt = now) }
            true
        } catch (e: Exception) {
            _state.update { it.copy(phase = Phase.IDLE, error = message(e)) }
            false
        }
    }

    private fun fetch(): String {
        val conn = URL(RELEASES_URL).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.useCaches = false
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            conn.setRequestProperty("User-Agent", userAgent())
            prefs.getString(ETAG, null)?.let { conn.setRequestProperty("If-None-Match", it) }
            return when (val code = conn.responseCode) {
                // Nothing changed since the last check (and it doesn't count against GitHub's limit).
                304 -> cachedBody()
                200 -> conn.inputStream.bufferedReader().use { it.readText() }.also {
                    prefs.edit().putString(BODY, it).putString(ETAG, conn.getHeaderField("ETag")).apply()
                }
                403, 429 -> throw IOException("GitHub's limit on checks was reached. Try again in an hour.")
                else -> throw IOException("GitHub answered $code")
            }
        } finally {
            conn.disconnect()
        }
    }

    /**
     * One app failing (Android asked while nobody was there, the user said no, a download broke)
     * doesn't hold the others back: Deck Keyboard's first update asks, and Deck's own still goes.
     */
    private suspend fun installAll(auto: Boolean) = lock.withLock {
        var error: String? = null
        for (u in _state.value.updates) {
            val asset = u.release.apk(u.product)
            if (asset == null) {
                error = "${u.product.title} ${u.release.version} has no file for Android"
                continue
            }
            try {
                _state.update { it.copy(phase = Phase.DOWNLOADING, working = u.product, progress = 0f, error = null) }
                val file = download(u, asset)
                _state.update { it.copy(phase = Phase.INSTALLING) }
                prepare(u.packageName)
                if (u.packageName == self) {
                    // Android stops this app to update it; it opens again once it's updated (onReplaced).
                    prefs.edit().putBoolean(REOPEN, true).commit()
                    commit(file, u.packageName, auto)
                    return@withLock
                }
                val done = CompletableDeferred<Boolean>()
                commit(file, u.packageName, auto, done)
                // Long enough to answer Android, if it asks.
                if (withTimeoutOrNull(10 * 60_000L) { done.await() } == true) file.delete()
                else error = _state.value.error ?: error
            } catch (e: Exception) {
                error = message(e)
            }
        }
        _state.update { it.copy(phase = Phase.IDLE, working = null, error = error, updates = updatesFrom(cachedBody())) }
    }

    private fun download(u: Update, asset: ReleaseAsset): File {
        val dir = downloads().apply { mkdirs() }
        val file = File(dir, fileName(u))
        if (file.exists() && file.length() == asset.size && (asset.sha256 == null || sha256Of(file) == asset.sha256)) return file
        val part = File(dir, file.name + ".part")
        val conn = URL(asset.url).openConnection() as HttpURLConnection
        try {
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            conn.setRequestProperty("User-Agent", userAgent())
            if (conn.responseCode != 200) throw IOException("The download answered ${conn.responseCode}")
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: asset.size
            conn.inputStream.use { input ->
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
        } finally {
            conn.disconnect()
        }
        if (asset.sha256 != null && sha256Of(part) != asset.sha256) {
            part.delete()
            throw IOException("The download was damaged. Try again.")
        }
        if (!part.renameTo(file)) throw IOException("Couldn't save the download")
        return file
    }

    /** Hands [file] to Android's installer; its answer comes to [onStatus]. Returns the session. */
    private fun commit(file: File, pkg: String, auto: Boolean, done: CompletableDeferred<Boolean>? = null): Int {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(file.length())
            // Silent when Android allows it (UPDATE_PACKAGES_WITHOUT_USER_ACTION).
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        // Before committing, so the answer can't come first.
        if (done != null) waiting[id] = done
        installer.openSession(id).use { session ->
            file.inputStream().use { input ->
                session.openWrite("app.apk", 0, file.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val intent = Intent(app, receiver).putExtra(EXTRA_AUTO, auto)
            // Mutable: the installer adds its answer to it.
            val pending = PendingIntent.getBroadcast(app, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
            session.commit(pending.intentSender)
        }
        return id
    }

    /** The installer's answer, from the app's receiver. Success never comes for this app's own update: Android stops it. */
    fun onStatus(intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (intent.getBooleanExtra(EXTRA_AUTO, false) || confirm == null) {
                    // Nobody's there to answer Android: leave it for a tap.
                    if (id >= 0) runCatching { app.packageManager.packageInstaller.abandonSession(id) }
                    finish(id, ok = false, error = null)
                } else {
                    // Android asks now; if the user says no, the next answer is a failure.
                    app.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            PackageInstaller.STATUS_SUCCESS -> finish(id, ok = true, error = null)
            PackageInstaller.STATUS_FAILURE_ABORTED -> finish(id, ok = false, error = null)
            else -> {
                val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                finish(id, ok = false, error = "Android couldn't install it" + (why?.let { ": $it" } ?: ""))
            }
        }
    }

    private fun finish(id: Int, ok: Boolean, error: String?) {
        // Another app's install: installAll goes on to the next.
        waiting.remove(id)?.let { done ->
            if (error != null) _state.update { it.copy(error = error) }
            done.complete(ok)
            return
        }
        // This app's own, which failed (success never comes: Android stopped the app).
        if (!ok) {
            prefs.edit().remove(REOPEN).apply()
            _state.update { it.copy(phase = Phase.IDLE, working = null, error = error) }
        }
    }

    private fun updatesFrom(body: String): List<Update> = apps.mapNotNull { (product, pkg) ->
        val installed = installedVersion(pkg) ?: return@mapNotNull null
        // Another app's own build from ./deck: leave it be.
        if (pkg != self && Version.parse(installed)?.suffix == "dev") return@mapNotNull null
        val newer = parseReleases(body, product).between(installed)
        if (newer.isEmpty()) null else Update(product, pkg, newer)
    }.sortedBy { it.packageName == self }

    private fun installedVersion(pkg: String): String? =
        runCatching { app.packageManager.getPackageInfo(pkg, 0).versionName }.getOrNull()

    private fun cachedBody(): String = prefs.getString(BODY, null).orEmpty()
    private fun userAgent() = "${product.title.replace(" ", "")}/$current"
    private fun downloads() = File(app.cacheDir, "updates")
    private fun fileName(u: Update) = "${u.product.apkPrefix}${u.release.version}.apk"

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

    companion object {
        const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L
        private const val PREFS = "updates"
        private const val BODY = "body"
        private const val ETAG = "etag"
        private const val CHECKED_AT = "checkedAt"
        private const val SEEN = "seen"
        private const val REOPEN = "reopen"
        private const val EXTRA_AUTO = "auto"

        /**
         * The app was just updated (MY_PACKAGE_REPLACED): opens [home] again, when the update was
         * its own. Otherwise Android shows whatever app was open before.
         */
        fun onReplaced(context: Context, home: Intent) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(REOPEN, false)) return
            prefs.edit().remove(REOPEN).commit()
            runCatching { context.startActivity(home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        }
    }
}

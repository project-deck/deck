package dev.ryly.deck.sys

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

/** Where Shizuku is at on this device, from not installed to ready for Deck. */
enum class ShizukuStatus { MISSING, STOPPED, DENIED, READY }

/**
 * Shell commands through Shizuku: adb-level access (uid shell) without root. Shizuku runs as
 * its own app; the user starts it (wireless debugging, or root) and allows Deck once. Commands
 * then work like `adb shell`, except reading files only root can see.
 */
object ShizukuShell {
    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST = 7301
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var app: Context

    /** Follows Shizuku starting, stopping and answering Deck's request. Call once. */
    fun start(context: Context) {
        app = context.applicationContext
        Shizuku.addBinderReceivedListenerSticky { update() }
        Shizuku.addBinderDeadListener { update() }
        Shizuku.addRequestPermissionResultListener { code, _ -> if (code == REQUEST) update() }
        update()
    }

    /** Re-reads the status. When Shizuku has just become ready, grants what Deck uses, as root does. */
    fun update() {
        if (!::app.isInitialized) return
        val was = Access.now.shizuku
        val now = status(app)
        Access.setShizuku(now)
        if (now == ShizukuStatus.READY && was != ShizukuStatus.READY) scope.launch { Shell.grantMissing(app) }
    }

    private fun status(context: Context): ShizukuStatus {
        val alive = runCatching { Shizuku.pingBinder() && !Shizuku.isPreV11() }.getOrDefault(false)
        if (!alive) return if (installed(context)) ShizukuStatus.STOPPED else ShizukuStatus.MISSING
        val granted = runCatching { Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) ShizukuStatus.READY else ShizukuStatus.DENIED
    }

    fun installed(context: Context) = runCatching { context.packageManager.getPackageInfo(PACKAGE, 0) }.isSuccess

    /** Shizuku's own "Allow Deck?" prompt. */
    fun request() { runCatching { Shizuku.requestPermission(REQUEST) } }

    // Shizuku 13 made newProcess private in favor of user services; it still works and is far
    // simpler for one-off commands (kept by proguard-rules.pro).
    private val newProcess by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        ).apply { isAccessible = true }
    }

    private fun exec(cmd: String): Process =
        newProcess.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process

    suspend fun run(cmd: String): Boolean = withContext(Dispatchers.IO) {
        if (Access.now.shizuku != ShizukuStatus.READY) return@withContext false
        runCatching {
            val p = exec(cmd)
            p.inputStream.readBytes()
            p.errorStream.readBytes()
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    suspend fun output(cmd: String): String? = withContext(Dispatchers.IO) {
        if (Access.now.shizuku != ShizukuStatus.READY) return@withContext null
        runCatching {
            val p = exec(cmd)
            val bytes = p.inputStream.readBytes()
            p.errorStream.readBytes()
            if (p.waitFor() == 0) bytes.toString(Charsets.UTF_8) else null
        }.getOrNull()
    }
}

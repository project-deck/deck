package dev.ryly.deck.sys

import android.Manifest
import android.app.AppOpsManager
import android.content.pm.PackageManager
import android.content.Context
import android.os.Process
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Thin wrapper around Magisk's `su`. Everything here is best effort. */
object Root {
    suspend fun run(cmd: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    suspend fun output(cmd: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("su", "-c", cmd).start()
            val bytes = p.inputStream.readBytes()
            if (p.waitFor() == 0) bytes.toString(Charsets.UTF_8) else null
        }.getOrNull()
    }

    suspend fun readBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val safe = path.replace("'", "'\\''")
            val p = ProcessBuilder("su", "-c", "cat '$safe'").start()
            val bytes = p.inputStream.readBytes()
            if (p.waitFor() == 0 && bytes.isNotEmpty()) bytes else null
        }.getOrNull()
    }

    /** Grants the special access a launcher needs here (app-ops, Bluetooth, notification listener), if missing. */
    suspend fun ensurePermissions(context: Context) {
        val pkg = context.packageName
        val cmds = buildList {
            if (!hasUsageAccess(context)) add("appops set $pkg GET_USAGE_STATS allow")
            if (!Settings.System.canWrite(context)) add("appops set $pkg WRITE_SETTINGS allow")
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                add("pm grant $pkg ${Manifest.permission.BLUETOOTH_CONNECT}")
            }
            if (context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                add("pm grant $pkg ${Manifest.permission.READ_MEDIA_IMAGES}")
            }
            if (!android.provider.MediaStore.canManageMedia(context)) add("appops set $pkg MANAGE_MEDIA allow")
            if (!NotificationService.hasAccess(context)) {
                add("cmd notification allow_listener ${NotificationService.component(context).flattenToString()}")
            }
        }
        if (cmds.isNotEmpty()) run(cmds.joinToString("; "))
    }

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }

    suspend fun forceStop(pkgs: Collection<String>): Boolean {
        val safe = pkgs.filter { PKG_RE.matches(it) }
        if (safe.isEmpty()) return true
        return run(safe.joinToString("; ") { "am force-stop $it" })
    }

    suspend fun startComponent(component: String): Boolean {
        if (!CMP_RE.matches(component)) return false
        return run("am start -n $component")
    }

    suspend fun sleep() = run("input keyevent 223")
    suspend fun reboot() = run("svc power reboot")
    suspend fun shutdown() = run("svc power shutdown")

    private val PKG_RE = Regex("^[a-zA-Z0-9._]+$")
    private val CMP_RE = Regex("^[a-zA-Z0-9._/$]+$")
}

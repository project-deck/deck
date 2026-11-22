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

    /** Grants the two special app-ops a launcher needs here, if they are missing. */
    suspend fun ensurePermissions(context: Context) {
        val pkg = context.packageName
        val cmds = buildList {
            if (!hasUsageAccess(context)) add("appops set $pkg GET_USAGE_STATS allow")
            if (!Settings.System.canWrite(context)) add("appops set $pkg WRITE_SETTINGS allow")
            if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                add("pm grant $pkg ${Manifest.permission.BLUETOOTH_CONNECT}")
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

    suspend fun appSwitcher() = run("input keyevent 187")
    suspend fun sleep() = run("input keyevent 223")
    suspend fun reboot() = run("svc power reboot")
    suspend fun shutdown() = run("svc power shutdown")
}

package dev.ryly.deck.sys

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.provider.Settings

/**
 * Shell commands with the most access available: root first, then Shizuku. Best effort: every
 * call returns false or null when neither is available or the command fails. Check
 * [AccessState.shell] (or a feature getter) to decide whether to show a feature at all.
 */
object Shell {
    suspend fun run(cmd: String): Boolean {
        val a = Access.now
        return when {
            a.root -> Root.run(cmd)
            a.shizuku == ShizukuStatus.READY -> ShizukuShell.run(cmd)
            else -> false
        }
    }

    suspend fun output(cmd: String): String? {
        val a = Access.now
        return when {
            a.root -> Root.output(cmd)
            a.shizuku == ShizukuStatus.READY -> ShizukuShell.output(cmd)
            else -> null
        }
    }

    /** Reads a file only root can see (task snapshots). Shizuku runs as shell, which can't. */
    suspend fun readRootFile(path: String): ByteArray? = if (Access.now.root) Root.readBytes(path) else null

    /** Raw stdout bytes of a root command (e.g. `screencap`). */
    suspend fun rawRootOutput(cmd: String): ByteArray? = if (Access.now.root) Root.rawOutput(cmd) else null

    /**
     * Grants the access a launcher needs (app-ops, Bluetooth, photos, Notification access, Accessibility) when
     * a shell can, from Setup's "All permissions" row. Then re-reads [Access].
     */
    suspend fun grantMissing(context: Context) {
        if (!Access.now.shell) return
        val pkg = context.packageName
        fun granted(p: String) = context.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
        val cmds = buildList {
            if (!Access.hasUsageAccess(context)) add("appops set $pkg GET_USAGE_STATS allow")
            if (!Settings.System.canWrite(context)) add("appops set $pkg WRITE_SETTINGS allow")
            if (!granted(Manifest.permission.BLUETOOTH_CONNECT)) add("pm grant $pkg ${Manifest.permission.BLUETOOTH_CONNECT}")
            if (!granted(Manifest.permission.READ_MEDIA_IMAGES)) add("pm grant $pkg ${Manifest.permission.READ_MEDIA_IMAGES}")
            if (!runCatching { MediaStore.canManageMedia(context) }.getOrDefault(true)) add("appops set $pkg MANAGE_MEDIA allow")
            if (!NotificationService.hasAccess(context)) {
                add("cmd notification allow_listener ${NotificationService.component(context).flattenToString()}")
            }
            // Adds Deck's service to the ones already on, keeping theirs.
            if (!DeckAccessibility.isOn(context)) {
                val me = DeckAccessibility.component(context).flattenToString()
                val key = "enabled_accessibility_services"
                add(
                    "cur=\$(settings get secure $key); " +
                        "case \"\$cur\" in null|'') new='$me';; *) new=\"\$cur:$me\";; esac; " +
                        "settings put secure $key \"\$new\"; settings put secure accessibility_enabled 1",
                )
            }
        }
        if (cmds.isNotEmpty() && run(cmds.joinToString("; "))) Access.refresh(context)
    }

    suspend fun forceStop(pkgs: Collection<String>): Boolean {
        val safe = pkgs.filter { PKG_RE.matches(it) }
        if (safe.isEmpty()) return true
        return run(safe.joinToString("; ") { "am force-stop $it" })
    }

    /** Removes tasks from recents, closing their activities without stopping the app. */
    suspend fun removeTasks(taskIds: Collection<Int>): Boolean {
        if (taskIds.isEmpty()) return true
        return run(taskIds.joinToString("; ") { "am stack remove $it" })
    }

    suspend fun startComponent(component: String): Boolean {
        if (!CMP_RE.matches(component)) return false
        return run("am start -n $component")
    }

    private val PKG_RE = Regex("^[a-zA-Z0-9._]+$")
    private val CMP_RE = Regex("^[a-zA-Z0-9._/$]+$")
}

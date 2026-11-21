package dev.ryly.deck.data

import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AppEntry(
    val component: ComponentName,
    val label: String,
    val icon: Drawable,
    val lastUsed: Long,
    val usageMs: Long,
    val installed: Long,
    val system: Boolean,
    /** Auto-detected: game category/flag, a home launcher, or a known emulator/streaming app. */
    val autoGame: Boolean,
) {
    val key: String get() = component.flattenToShortString()
    val pkg: String get() = component.packageName
}

/** Lists launchable apps, ordered by most recent use. */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val prefs = context.getSharedPreferences("launches", Context.MODE_PRIVATE)
    private val iconCache = HashMap<String, Drawable>()

    suspend fun load(): List<AppEntry> = withContext(Dispatchers.IO) {
        val user = Process.myUserHandle()
        val stats = usageByPackage()
        val homes = homePackages()
        val density = context.resources.displayMetrics.densityDpi
        launcherApps.getActivityList(null, user)
            .filter { it.componentName.packageName != context.packageName }
            .map { info ->
                val cn = info.componentName
                val key = cn.flattenToShortString()
                val ai = info.applicationInfo
                val label = info.label.toString()
                val installed = runCatching {
                    context.packageManager.getPackageInfo(cn.packageName, 0).firstInstallTime
                }.getOrDefault(0L)
                val s = stats[cn.packageName]
                AppEntry(
                    component = cn,
                    label = label,
                    icon = iconCache.getOrPut(key) { info.getIcon(density * 2) },
                    lastUsed = maxOf(s?.first ?: 0L, prefs.getLong(key, 0L), installed),
                    usageMs = s?.second ?: 0L,
                    installed = installed,
                    system = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                    autoGame = isGameLike(ai, cn.packageName, label, homes),
                )
            }
            .sortedByDescending { it.lastUsed }
    }

    fun invalidate(pkg: String) {
        iconCache.keys.removeAll { it.startsWith("$pkg/") }
    }

    /** package -> (last visible, total foreground ms) */
    private fun usageByPackage(): Map<String, Pair<Long, Long>> {
        val now = System.currentTimeMillis()
        val stats = runCatching { usage.queryAndAggregateUsageStats(now - YEAR, now) }.getOrNull() ?: return emptyMap()
        return stats.mapValues { (_, s) -> s.lastTimeVisible to s.totalTimeVisible }
    }

    private fun homePackages(): Set<String> =
        context.packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }
            .filter { it != context.packageName && it != "com.android.settings" }
            .toSet()

    private fun isGameLike(ai: ApplicationInfo, pkg: String, label: String, homes: Set<String>): Boolean {
        @Suppress("DEPRECATION")
        if (ai.category == ApplicationInfo.CATEGORY_GAME || (ai.flags and ApplicationInfo.FLAG_IS_GAME) != 0) return true
        if (pkg in homes) return true
        val p = pkg.lowercase()
        val l = label.lowercase()
        return GAME_HINTS.any { p.contains(it) || l.contains(it) }
    }

    fun launch(app: AppEntry) {
        prefs.edit { putLong(app.key, System.currentTimeMillis()) }
        runCatching { launcherApps.startMainActivity(app.component, Process.myUserHandle(), null, null) }
    }

    fun launch(component: ComponentName) {
        prefs.edit { putLong(component.flattenToShortString(), System.currentTimeMillis()) }
        runCatching { launcherApps.startMainActivity(component, Process.myUserHandle(), null, null) }
    }

    fun openInfo(app: AppEntry) {
        runCatching { launcherApps.startAppDetailsActivity(app.component, Process.myUserHandle(), null, null) }
    }

    fun uninstall(app: AppEntry) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.pkg}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun registerChanges(onChange: (String) -> Unit): () -> Unit {
        val cb = object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) = onChange(packageName)
            override fun onPackageAdded(packageName: String, user: UserHandle) = onChange(packageName)
            override fun onPackageChanged(packageName: String, user: UserHandle) = onChange(packageName)
            override fun onPackagesAvailable(p: Array<out String>, user: UserHandle, r: Boolean) = onChange("")
            override fun onPackagesUnavailable(p: Array<out String>, user: UserHandle, r: Boolean) = onChange("")
        }
        launcherApps.registerCallback(cb)
        return { launcherApps.unregisterCallback(cb) }
    }

    companion object {
        private const val YEAR = 365L * 24 * 60 * 60 * 1000

        /** Emulators, frontends and game streaming apps rarely declare the game category. */
        private val GAME_HINTS = listOf(
            "retroarch", "dolphin", "cemu", "yuzu", "suyu", "citra", "lime3ds", "azahar", "ppsspp", "duckstation",
            "aethersx2", "nethersx2", "pcsx2", "drastic", "melonds", "mupen", "flycast", "redream", "vita3k",
            "winlator", "eden", "sudachi", "citron", "strato", "skyline", "mgba", "snes9x", "mame", "scummvm",
            "dosbox", "gamehub", "steamlink", "moonlight", "chiaki", "psplay", "xbox", "parsec", "gamenative",
            "emulat", "gamelauncher", "es-de", "esde", "daijisho", "pegasus", "beacon", "droiddeck",
        )

        fun systemIntent(action: String) = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        val FILES = Intent(Intent.ACTION_MAIN)
            .setClassName("com.android.documentsui", "com.android.documentsui.LauncherActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val WIFI = systemIntent(Settings.Panel.ACTION_WIFI)
        val BLUETOOTH = systemIntent(Settings.ACTION_BLUETOOTH_SETTINGS)
        val SETTINGS = systemIntent(Settings.ACTION_SETTINGS)
        val HOME_SETTINGS = systemIntent(Settings.ACTION_HOME_SETTINGS)
    }
}

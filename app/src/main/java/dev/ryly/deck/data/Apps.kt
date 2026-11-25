package dev.ryly.deck.data

import android.app.ActivityOptions
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.provider.Settings
import android.view.View
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class AppEntry(
    val component: ComponentName,
    val label: String,
    /** Decoded only when something draws it (see [Icons]). */
    val icon: IconRef,
    val lastUsed: Long,
    val usageMs: Long,
    val installed: Long,
    val system: Boolean,
    /** Auto-detected: game category/flag, a home launcher, or a known emulator/streaming app. */
    val autoGame: Boolean,
    /** Set for a pinned shortcut (e.g. a game added from a frontend); [component] is then its target activity. */
    val shortcutId: String? = null,
    /** For a shortcut: the icon of the app that pinned it (e.g. the frontend). */
    val hostIcon: IconRef? = null,
    val hostLabel: String? = null,
    /** Name and icon before user overrides (see [AppCustom]). */
    val originalLabel: String = label,
    val customIcon: Boolean = false,
) {
    /** Picture-like icons (shortcut art, custom images) fill the tile instead of sitting inset on it. */
    val fillIcon: Boolean get() = isShortcut || customIcon
    val isShortcut: Boolean get() = shortcutId != null
    val key: String get() = component.flattenToShortString() + (shortcutId?.let { "#$it" } ?: "")
    val pkg: String get() = component.packageName
    /** Key for hide/tab choices: the package for apps, so all its activities move together; per shortcut otherwise. */
    val prefKey: String get() = if (isShortcut) key else pkg
}

/** Lists launchable apps, ordered by most recent use. */
class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val usage = context.getSystemService(UsageStatsManager::class.java)
    private val prefs = context.getSharedPreferences("launches", Context.MODE_PRIVATE)
    val custom = AppCustom(context)

    suspend fun load(): List<AppEntry> = withContext(Dispatchers.IO) {
        val user = Process.myUserHandle()
        val stats = usageByPackage()
        val homes = homePackages()
        val density = context.resources.displayMetrics.densityDpi
        val list = launcherApps.getActivityList(null, user)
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
                    icon = Icons.ref(key, cn.packageName) { info.getIcon(density * 2) },
                    lastUsed = maxOf(s?.first ?: 0L, prefs.getLong(key, 0L), installed),
                    usageMs = s?.second ?: 0L,
                    installed = installed,
                    system = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
                    autoGame = isGameLike(ai, cn.packageName, label, homes),
                )
            }
        creditShortcuts(list + pinnedShortcuts(homes, density)).map(custom::apply).sortedByDescending { it.lastUsed }
    }

    /**
     * A running shortcut shows as its host app in usage stats, so the host's last-visible time
     * passes the shortcut's launch time. When a shortcut was the last thing launched from its
     * package, it takes the package's latest time and sits just ahead of the host.
     */
    private fun creditShortcuts(entries: List<AppEntry>): List<AppEntry> {
        val credited = HashMap<String, AppEntry>()
        entries.groupBy { it.pkg }.values.forEach { group ->
            if (group.none { it.isShortcut }) return@forEach
            val last = group.maxBy { prefs.getLong(it.key, 0L) }
            if (!last.isShortcut || prefs.getLong(last.key, 0L) == 0L) return@forEach
            val top = group.maxOf { it.lastUsed }
            if (top > last.lastUsed) credited[last.key] = last.copy(lastUsed = top + 1)
        }
        return if (credited.isEmpty()) entries else entries.map { credited[it.key] ?: it }
    }

    /** Shortcuts other apps pinned to this launcher; needs Deck to be the default home app. */
    private fun pinnedShortcuts(homes: Set<String>, density: Int): List<AppEntry> {
        val user = Process.myUserHandle()
        val shortcuts = runCatching {
            if (!launcherApps.hasShortcutHostPermission()) return emptyList()
            val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            launcherApps.getShortcuts(q, user).orEmpty()
        }.getOrDefault(emptyList())
        return shortcuts.filter { it.isEnabled }.mapNotNull { sc ->
            val cn = sc.activity ?: context.packageManager.getLaunchIntentForPackage(sc.`package`)?.component
                ?: return@mapNotNull null
            val label = (sc.shortLabel ?: sc.longLabel)?.toString() ?: return@mapNotNull null
            val ai = runCatching { context.packageManager.getApplicationInfo(sc.`package`, 0) }.getOrNull()
            val key = cn.flattenToShortString() + "#" + sc.id
            val icon = Icons.ref(key, sc.`package`) {
                runCatching { launcherApps.getShortcutIconDrawable(sc, density * 2) }.getOrNull()
                    ?: context.packageManager.getApplicationIcon(sc.`package`)
            }
            AppEntry(
                component = cn,
                label = label,
                icon = icon,
                lastUsed = maxOf(prefs.getLong(key, 0L), sc.lastChangedTimestamp),
                usageMs = 0L,
                installed = sc.lastChangedTimestamp,
                system = false,
                autoGame = ai == null || isGameLike(ai, sc.`package`, label, homes),
                shortcutId = sc.id,
                hostIcon = hostIcon(sc.`package`, density),
                hostLabel = ai?.let { context.packageManager.getApplicationLabel(it).toString() },
            )
        }
    }

    private fun hostIcon(pkg: String, density: Int): IconRef = Icons.ref("$pkg/#host", pkg) {
        runCatching { launcherApps.getActivityList(pkg, Process.myUserHandle()).firstOrNull()?.getIcon(density) }.getOrNull()
            ?: context.packageManager.getApplicationIcon(pkg)
    }

    /** Unpins a shortcut (the "Remove" option); other shortcuts pinned by the same app stay. */
    fun unpin(app: AppEntry) {
        val id = app.shortcutId ?: return
        runCatching {
            val user = Process.myUserHandle()
            val q = LauncherApps.ShortcutQuery().setPackage(app.pkg).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
            val keep = launcherApps.getShortcuts(q, user).orEmpty().map(ShortcutInfo::getId).filter { it != id }
            launcherApps.pinShortcuts(app.pkg, keep, user)
        }
    }

    fun invalidate(pkg: String) = Icons.invalidate(pkg)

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

    /**
     * Centered scale-up animation for the incoming app window (Level 1 Stock). Android 13 blocks
     * `makeCustomAnimation` on cross-task launches, whereas `makeScaleUpAnimation` is allowed on
     * task transitions and scales+fades the incoming window up without sliding Deck away.
     */
    private fun launchOptions(host: View?): Bundle? {
        val v = host?.takeIf { it.width > 0 && it.height > 0 } ?: return null
        val sw = (v.width * OPEN_INITIAL_SCALE).roundToInt().coerceAtLeast(1)
        val sh = (v.height * OPEN_INITIAL_SCALE).roundToInt().coerceAtLeast(1)
        val sx = (v.width - sw) / 2
        val sy = (v.height - sh) / 2
        return runCatching { ActivityOptions.makeScaleUpAnimation(v, sx, sy, sw, sh).toBundle() }.getOrNull()
    }

    fun launch(app: AppEntry, host: View? = null): Boolean {
        prefs.edit { putLong(app.key, System.currentTimeMillis()) }
        val opts = launchOptions(host)
        return runCatching {
            val id = app.shortcutId
            if (id != null) launcherApps.startShortcut(app.pkg, id, null, opts, Process.myUserHandle())
            else launcherApps.startMainActivity(app.component, Process.myUserHandle(), null, opts)
        }.isSuccess
    }

    fun launch(component: ComponentName, host: View? = null): Boolean {
        prefs.edit { putLong(component.flattenToShortString(), System.currentTimeMillis()) }
        val opts = launchOptions(host)
        return runCatching { launcherApps.startMainActivity(component, Process.myUserHandle(), null, opts) }.isSuccess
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
            override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) = onChange(packageName)
        }
        launcherApps.registerCallback(cb)
        return { launcherApps.unregisterCallback(cb) }
    }

    companion object {
        private const val YEAR = 365L * 24 * 60 * 60 * 1000
        /** Starting scale of the incoming app window relative to the screen. */
        private const val OPEN_INITIAL_SCALE = 0.88f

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

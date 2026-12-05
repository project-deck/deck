package dev.ryly.deck.tv

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.ResolveInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.core.graphics.scale
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One app the TV can open. One per package: its TV (leanback) activity if it has one. */
@Immutable
class TvApp(
    val pkg: String,
    val label: String,
    val component: ComponentName,
    /** Opened through the TV launcher category, not the phone one. */
    val leanback: Boolean,
    /** The app's 16:9 launcher art, when it has one. */
    val banner: ImageBitmap?,
    val icon: ImageBitmap?,
    /** The icon's main color, for tiles without a banner. */
    val seed: Int,
    /** When the package was last installed or updated, to know when to load it again. */
    val updated: Long,
)

/** Every app on the TV, kept up to date as apps are installed, updated and removed. */
class TvApps(
    private val context: Context,
    private val scope: CoroutineScope,
    /** Called with each new list before it shows, so Home's order is in step with it. */
    private val onChange: (List<TvApp>) -> Unit,
) {
    var all by mutableStateOf<List<TvApp>>(emptyList())
        private set

    /** False until the first list is in, so nothing acts on an empty list at startup. */
    var loaded by mutableStateOf(false)
        private set

    private val pm = context.packageManager
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private var job: Job? = null

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) = reload()
        override fun onPackageAdded(packageName: String, user: UserHandle) = reload()
        override fun onPackageChanged(packageName: String, user: UserHandle) = reload()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = reload()
    }

    fun start() {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        reload()
    }

    fun stop() = launcherApps.unregisterCallback(callback)

    fun reload() {
        job?.cancel()
        job = scope.launch {
            val old = all.associateBy { it.pkg }
            val next = withContext(Dispatchers.IO) { query(old) }
            onChange(next)
            all = next
            loaded = true
        }
    }

    fun launch(app: TvApp) {
        val category = if (app.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER
        val intent = Intent(Intent.ACTION_MAIN).addCategory(category).setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        runCatching { context.startActivity(intent) }
    }

    fun openInfo(app: TvApp) = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", app.pkg, null)))

    fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun query(old: Map<String, TvApp>): List<TvApp> {
        val found = LinkedHashMap<String, Pair<ResolveInfo, Boolean>>()
        for ((category, leanback) in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER to true, Intent.CATEGORY_LAUNCHER to false)) {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).forEach { ri ->
                val p = ri.activityInfo.packageName
                if (p != context.packageName && p !in found) found[p] = ri to leanback
            }
        }
        return found.map { (pkg, v) ->
            val (ri, leanback) = v
            val info = ri.activityInfo
            val component = ComponentName(pkg, info.name)
            val updated = runCatching { pm.getPackageInfo(pkg, 0).lastUpdateTime }.getOrDefault(0L)
            val label = ri.loadLabel(pm).toString()
            val cached = old[pkg]
            if (cached != null && cached.updated == updated && cached.component == component && cached.label == label) cached
            else load(ri, pkg, label, component, leanback, updated)
        }
    }

    private fun load(ri: ResolveInfo, pkg: String, label: String, component: ComponentName, leanback: Boolean, updated: Long): TvApp {
        val banner = runCatching { ri.activityInfo.loadBanner(pm)?.toBitmap(BANNER_W, BANNER_H, Bitmap.Config.ARGB_8888) }.getOrNull()
        val icon = runCatching { ri.loadIcon(pm)?.toBitmap(ICON, ICON, Bitmap.Config.ARGB_8888) }.getOrNull()
        return TvApp(pkg, label, component, leanback, banner?.asImageBitmap(), icon?.asImageBitmap(), icon?.let(::seedOf) ?: FALLBACK_SEED, updated)
    }

    private companion object {
        const val BANNER_W = 480
        const val BANNER_H = 270
        const val ICON = 192
    }
}

/** The color Material You would pick from this image (an app icon, a recommendation's art); gray if it has none. */
fun seedOf(image: Bitmap): Int {
    val small = image.scale(32, 32)
    val px = IntArray(32 * 32).also { small.getPixels(it, 0, 32, 0, 0, 32, 32) }
    val opaque = px.filter { (it ushr 24) > 128 }.toIntArray()
    if (opaque.isEmpty()) return FALLBACK_SEED
    return Score.score(QuantizerCelebi.quantize(opaque, 64), 1, FALLBACK_SEED, true).firstOrNull() ?: FALLBACK_SEED
}

private const val FALLBACK_SEED = 0xFF8A8A8A.toInt()

/**
 * Which apps are on Home, in order, saved on the TV. New apps go at the end; apps taken off Home
 * stay off, until they're uninstalled and installed again.
 */
class HomeOrder(context: Context) {
    private val prefs = context.getSharedPreferences("home", Context.MODE_PRIVATE)

    var keys by mutableStateOf(prefs.getString(ORDER, null)?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList())
        private set

    private var known: Set<String> = prefs.getStringSet(KNOWN, null)?.toSet() ?: emptySet()

    /** Brings the order up to date with what's installed. */
    fun sync(installed: List<TvApp>) {
        val pkgs = installed.map { it.pkg }.toSet()
        val next = if (!prefs.contains(ORDER)) {
            // First start: TV apps first, then the rest, each by name.
            installed.sortedWith(compareBy<TvApp> { !it.leanback }.thenBy { it.label.lowercase() }).map { it.pkg }
        } else {
            keys.filter { it in pkgs } + installed.map { it.pkg }.filter { it !in known && it !in keys }
        }
        known = pkgs
        if (next != keys || !prefs.contains(ORDER)) keys = next
        save()
    }

    fun add(pkg: String) {
        if (pkg !in keys) { keys = keys + pkg; save() }
    }

    fun remove(pkg: String) {
        if (pkg in keys) { keys = keys - pkg; save() }
    }

    /** Moves the app at [from] to [to], without saving: [save] once it's dropped. */
    fun move(from: Int, to: Int) {
        if (from == to || from !in keys.indices || to !in keys.indices) return
        keys = keys.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun save() {
        prefs.edit().putString(ORDER, keys.joinToString("\n")).putStringSet(KNOWN, known).apply()
    }

    private companion object {
        const val ORDER = "order"
        const val KNOWN = "known"
    }
}

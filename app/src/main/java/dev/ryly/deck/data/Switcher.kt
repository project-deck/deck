package dev.ryly.deck.data

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.provider.Settings
import dev.ryly.deck.sys.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One running/loaded app or active background-service app shown in the in-app switcher. */
data class SwitcherApp(
    val pkg: String,
    val label: String,
    val icon: Drawable,
    val taskId: Int? = null,
    val component: String? = null,
    val isBackground: Boolean = false,
    val rssKb: Long = 0L,
    val cpuPct: Float = 0f,
    val preview: Bitmap? = null,
)

/** Memory snapshot taken when the switcher loads; closing apps moves their memory to free. */
data class SwitcherMemory(
    val totalKb: Long = 1L,
    val availKb: Long = 0L,
    /** PSS of cached (reclaimable) processes not already listed as apps in the switcher. */
    val cachedKb: Long = 0L,
    val initialAppsKb: Long = 0L,
)

data class SwitcherSnapshot(
    val apps: List<SwitcherApp>,
    val memory: SwitcherMemory,
)

object SwitcherRepository {
    private val RECENT_HEADER = Regex("""\* Recent #\d+: Task\{\S+ #(\d+) type=(\w+)""")
    private val ACTIVITY_CMP = Regex("""mActivityComponent=([^\s}]+)""")
    private val ORIG_CMP = Regex("""origActivity=([^\s}]+)""")
    private val INTENT_CMP = Regex("""\bcmp=([^\s}]+)""")
    private val SERVICE_HEADER = Regex("""\* ServiceRecord\{\S+ u\d+ ([^/\s]+)/""")
    private val WS = Regex("""\s+""")

    private val SKIP_BG_PKGS = setOf(
        "android",
        "com.android.systemui",
        "com.android.phone",
        "com.android.bluetooth",
        "com.android.nfc",
        "com.android.se",
    )

    /**
     * Closes [apps]: force-stops each one, except the app of the keyboard in use. Android
     * forgets the chosen keyboard when its app is force-stopped, so that app only loses its
     * task: its window closes and the keyboard keeps running.
     */
    suspend fun close(context: Context, apps: Collection<SwitcherApp>) {
        val keyboard = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
        val (keep, stop) = apps.partition { it.pkg == keyboard }
        Shell.forceStop(stop.map { it.pkg })
        Shell.removeTasks(keep.mapNotNull { it.taskId })
    }

    fun readMemoryInfo(context: Context): Pair<Long, Long> {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(info)
        val totalKb = (info.totalMem / 1024L).coerceAtLeast(1L)
        val availKb = (info.availMem / 1024L).coerceIn(0L, totalKb)
        return totalKb to availKb
    }

    /**
     * Loads running/loaded recent tasks, active foreground-service ("X apps are active") apps,
     * per-package RSS/CPU usage, and cached-app PSS via one shell call (root or Shizuku). Previews are loaded
     * afterwards with [loadPreview] so the list can appear immediately.
     *
     * The four parts run at the same time, each into its own temp file: about 140 ms on the RP5
     * (the cached-app scan), against about 260 ms one after another.
     */
    suspend fun load(context: Context): SwitcherSnapshot = withContext(Dispatchers.IO) {
        val raw = Shell.output(
            "d=\$(mktemp -d /data/local/tmp/deck-sw.XXXXXX) || exit 1; " +
                "dumpsys activity recents > \$d/r & dumpsys activity services > \$d/s & ps -A -o PID,RSS,PCPU,NAME > \$d/p & " +
                "files=\"\"; for p in /proc/[0-9]*; do read a < \"\$p/oom_score_adj\" 2>/dev/null || continue; [ \"\$a\" -ge 900 ] && files=\"\$files \$p/smaps_rollup\"; done; " +
                "[ -n \"\$files\" ] && awk 'FNR==1{f=FILENAME; sub(/^\\/proc\\//,\"\",f); sub(/\\/.*/,\"\",f)} /^Pss:/{print f, \$2; nextfile}' \$files > \$d/c 2>/dev/null; " +
                "wait; cat \$d/r; echo __FGS_SPLIT__; cat \$d/s; echo __PS_SPLIT__; cat \$d/p; echo __CACHED_SPLIT__; cat \$d/c 2>/dev/null; rm -r \$d; true",
        )
        val (totalKb, availKb) = readMemoryInfo(context)
        if (raw == null) {
            return@withContext SwitcherSnapshot(emptyList(), SwitcherMemory(totalKb = totalKb, availKb = availKb))
        }
        val fgsParts = raw.split("__FGS_SPLIT__", limit = 2)
        val recentsText = fgsParts.getOrElse(0) { "" }
        val rest = fgsParts.getOrElse(1) { "" }
        val psParts = rest.split("__PS_SPLIT__", limit = 2)
        val servicesText = psParts.getOrElse(0) { "" }
        val psAndCached = psParts.getOrElse(1) { "" }
        val cachedParts = psAndCached.split("__CACHED_SPLIT__", limit = 2)
        val psText = cachedParts.getOrElse(0) { "" }
        val cachedText = cachedParts.getOrElse(1) { "" }

        val selfPkg = context.packageName
        val pm = context.packageManager

        val bgPkgs = parseForegroundServicePackages(servicesText, selfPkg)
        val recents = parseLoadedRecents(recentsText, selfPkg)
        val (usage, pidToPkg) = parseProcessUsage(psText)

        fun resolve(pkg: String, taskId: Int?, component: String?, bg: Boolean): SwitcherApp? = runCatching {
            val ai = pm.getApplicationInfo(pkg, 0)
            val u = usage[pkg]
            SwitcherApp(
                pkg = pkg,
                label = pm.getApplicationLabel(ai).toString(),
                icon = pm.getApplicationIcon(ai),
                taskId = taskId,
                component = component,
                isBackground = bg,
                rssKb = u?.rssKb ?: 0L,
                cpuPct = u?.cpuPct ?: 0f,
            )
        }.getOrNull()

        val seen = HashSet<String>()
        val result = ArrayList<SwitcherApp>()

        for (r in recents) {
            if (!seen.add(r.pkg)) continue
            resolve(r.pkg, r.taskId, r.component, bg = r.pkg in bgPkgs)?.let(result::add)
        }
        for (pkg in bgPkgs) {
            if (!seen.add(pkg)) continue
            resolve(pkg, taskId = null, component = null, bg = true)?.let(result::add)
        }
        val cachedKb = parseCachedRamKb(cachedText, pidToPkg, seen)
        val initialAppsKb = result.sumOf { it.rssKb }
        SwitcherSnapshot(
            apps = result,
            memory = SwitcherMemory(
                totalKb = totalKb,
                availKb = availKb,
                cachedKb = cachedKb,
                initialAppsKb = initialAppsKb,
            ),
        )
    }

    /** Loads the saved Android task snapshot for [taskId], preferring the smaller reduced copy. */
    suspend fun loadPreview(taskId: Int): Bitmap? = withContext(Dispatchers.IO) {
        val bytes = Shell.readRootFile("/data/system_ce/0/snapshots/${taskId}_reduced.jpg")
            ?: Shell.readRootFile("/data/system_ce/0/snapshots/$taskId.jpg")
            ?: return@withContext null
        runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
    }

    /** Switches to [app]: prefers its launcher intent (resumes existing task), falls back to root `am start`. */
    suspend fun switchTo(context: Context, app: SwitcherApp) {
        val launch = context.packageManager.getLaunchIntentForPackage(app.pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            if (runCatching { context.startActivity(launch) }.isSuccess) return
        }
        app.component?.let { Shell.startComponent(it) }
    }

    private data class RawRecent(val taskId: Int, val pkg: String, val component: String?)
    private data class ProcUsage(var rssKb: Long = 0L, var cpuPct: Float = 0f)

    private fun parseProcessUsage(text: String): Pair<Map<String, ProcUsage>, Map<Int, String>> {
        val map = HashMap<String, ProcUsage>()
        val pidToPkg = HashMap<Int, String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = line.split(WS, limit = 4)
            if (cols.size < 4) continue
            val pid = cols[0].toIntOrNull() ?: continue
            val rss = cols[1].toLongOrNull() ?: continue
            val cpu = cols[2].toFloatOrNull() ?: 0f
            val pkg = cols[3].substringBefore(':')
            if ('.' !in pkg) continue
            pidToPkg[pid] = pkg
            val acc = map.getOrPut(pkg) { ProcUsage() }
            acc.rssKb += rss
            acc.cpuPct += cpu
        }
        return map to pidToPkg
    }

    private fun parseCachedRamKb(text: String, pidToPkg: Map<Int, String>, listedPkgs: Set<String>): Long {
        var total = 0L
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = line.split(WS, limit = 2)
            if (cols.size < 2) continue
            val pid = cols[0].toIntOrNull() ?: continue
            val pssKb = cols[1].toLongOrNull() ?: continue
            val pkg = pidToPkg[pid]
            if (pkg != null && pkg in listedPkgs) continue
            total += pssKb
        }
        return total
    }

    private fun parseLoadedRecents(text: String, selfPkg: String): List<RawRecent> {
        val out = ArrayList<RawRecent>()
        var taskId = -1
        var isStandard = false
        var hasProcess = false
        var activityCmp: String? = null
        var origCmp: String? = null
        var intentCmp: String? = null

        fun flush() {
            if (taskId < 0 || !isStandard || !hasProcess) return
            val cmp = origCmp ?: intentCmp ?: activityCmp ?: return
            val pkg = cmp.substringBefore('/')
            if (pkg.isBlank() || pkg == selfPkg) return
            out += RawRecent(taskId, pkg, cmp)
        }

        for (line in text.lineSequence()) {
            val m = if (line.contains("* Recent #")) RECENT_HEADER.find(line) else null
            if (m != null) {
                flush()
                taskId = m.groupValues[1].toIntOrNull() ?: -1
                isStandard = m.groupValues[2] == "standard"
                hasProcess = false
                activityCmp = null
                origCmp = null
                intentCmp = null
                continue
            }
            if (taskId < 0 || !isStandard) continue
            if (line.contains("mRootProcess=ProcessRecord{")) hasProcess = true
            if (activityCmp == null && "mActivityComponent=" in line) ACTIVITY_CMP.find(line)?.let { activityCmp = it.groupValues[1] }
            if (origCmp == null && "origActivity=" in line) ORIG_CMP.find(line)?.let { origCmp = it.groupValues[1] }
            if (intentCmp == null && "cmp=" in line) INTENT_CMP.find(line)?.let { intentCmp = it.groupValues[1] }
        }
        flush()
        return out
    }

    private fun parseForegroundServicePackages(text: String, selfPkg: String): LinkedHashSet<String> {
        val out = LinkedHashSet<String>()
        var curPkg: String? = null
        var hasProcess = false
        var isFg = false

        fun flush() {
            val pkg = curPkg ?: return
            if (hasProcess && isFg && pkg != selfPkg && pkg !in SKIP_BG_PKGS) out += pkg
        }

        for (line in text.lineSequence()) {
            // The dump is ~170 KB: run the regex only on lines that can be a header.
            val m = if (line.contains("* ServiceRecord{")) SERVICE_HEADER.find(line) else null
            if (m != null) {
                flush()
                curPkg = m.groupValues[1]
                hasProcess = false
                isFg = false
                continue
            }
            if (curPkg == null) continue
            if (line.contains("app=ProcessRecord{")) hasProcess = true
            if (line.contains("isForeground=true")) isFg = true
        }
        flush()
        return out
    }
}

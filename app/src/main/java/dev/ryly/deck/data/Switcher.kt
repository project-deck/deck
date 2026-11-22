package dev.ryly.deck.data

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import dev.ryly.deck.sys.Root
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
     * Loads running/loaded recent tasks, active foreground-service ("X apps are active") apps,
     * and per-package RSS/CPU usage via one root shell call. Previews are loaded afterwards with
     * [loadPreview] so the list can appear immediately.
     */
    suspend fun load(context: Context): List<SwitcherApp> = withContext(Dispatchers.IO) {
        val raw = Root.output(
            "dumpsys activity recents; echo __FGS_SPLIT__; dumpsys activity services; echo __PS_SPLIT__; ps -A -o RSS,PCPU,NAME",
        ) ?: return@withContext emptyList()
        val fgsParts = raw.split("__FGS_SPLIT__", limit = 2)
        val recentsText = fgsParts.getOrElse(0) { "" }
        val rest = fgsParts.getOrElse(1) { "" }
        val psParts = rest.split("__PS_SPLIT__", limit = 2)
        val servicesText = psParts.getOrElse(0) { "" }
        val psText = psParts.getOrElse(1) { "" }

        val selfPkg = context.packageName
        val pm = context.packageManager

        val bgPkgs = parseForegroundServicePackages(servicesText, selfPkg)
        val recents = parseLoadedRecents(recentsText, selfPkg)
        val usage = parseProcessUsage(psText)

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
        result
    }

    /** Loads the saved Android task snapshot for [taskId], preferring the smaller reduced copy. */
    suspend fun loadPreview(taskId: Int): Bitmap? = withContext(Dispatchers.IO) {
        val bytes = Root.readBytes("/data/system_ce/0/snapshots/${taskId}_reduced.jpg")
            ?: Root.readBytes("/data/system_ce/0/snapshots/$taskId.jpg")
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
        app.component?.let { Root.startComponent(it) }
    }

    private data class RawRecent(val taskId: Int, val pkg: String, val component: String?)
    private data class ProcUsage(var rssKb: Long = 0L, var cpuPct: Float = 0f)

    private fun parseProcessUsage(text: String): Map<String, ProcUsage> {
        val map = HashMap<String, ProcUsage>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            val cols = line.split(WS, limit = 3)
            if (cols.size < 3) continue
            val rss = cols[0].toLongOrNull() ?: continue
            val cpu = cols[1].toFloatOrNull() ?: 0f
            val pkg = cols[2].substringBefore(':')
            if ('.' !in pkg) continue
            val acc = map.getOrPut(pkg) { ProcUsage() }
            acc.rssKb += rss
            acc.cpuPct += cpu
        }
        return map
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
            val m = RECENT_HEADER.find(line)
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
            if (activityCmp == null) ACTIVITY_CMP.find(line)?.let { activityCmp = it.groupValues[1] }
            if (origCmp == null) ORIG_CMP.find(line)?.let { origCmp = it.groupValues[1] }
            if (intentCmp == null) INTENT_CMP.find(line)?.let { intentCmp = it.groupValues[1] }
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
            val m = SERVICE_HEADER.find(line)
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

package dev.ryly.deck.tv

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * When each app was last opened, and how long it's been used. With Usage access these come from
 * Android, and count apps opened from anywhere. Without it, only what DeckTV opened counts, and
 * nothing knows how long an app was used.
 */
class TvUsage(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("opened", Context.MODE_PRIVATE)
    private val usage = context.getSystemService(UsageStatsManager::class.java)

    /** Usage access is allowed, in Setup. Recently opened and Most used need it. */
    var hasAccess by mutableStateOf(false)
        private set

    /** Package -> when it was last opened (ms). */
    var lastOpened by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** Package -> time on screen over the last year (ms). Empty without Usage access. */
    var timeUsed by mutableStateOf<Map<String, Long>>(emptyMap())
        private set

    /** Reads Android's usage again. Called whenever DeckTV comes back on screen. */
    fun refresh() {
        scope.launch {
            val access = checkAccess()
            val (last, total) = withContext(Dispatchers.IO) { query(access) }
            hasAccess = access
            lastOpened = last
            timeUsed = total
        }
    }

    /**
     * DeckTV opened [pkg]: it's the most recent, with or without Usage access. Saved only, so
     * Home doesn't reorder as the app opens; [refresh] picks it up when DeckTV comes back.
     */
    fun opened(pkg: String) = prefs.edit().putLong(pkg, System.currentTimeMillis()).apply()

    private fun query(access: Boolean): Pair<Map<String, Long>, Map<String, Long>> {
        val own = prefs.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap()
        if (!access) return own to emptyMap()
        val now = System.currentTimeMillis()
        val stats = runCatching { usage.queryAndAggregateUsageStats(now - YEAR, now) }.getOrNull().orEmpty()
        val last = HashMap(own)
        stats.forEach { (pkg, s) -> if (s.lastTimeVisible > (last[pkg] ?: 0L)) last[pkg] = s.lastTimeVisible }
        return last to stats.mapValues { it.value.totalTimeVisible }.filterValues { it > 0 }
    }

    private fun checkAccess() = runCatching {
        context.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName,
        ) == AppOpsManager.MODE_ALLOWED
    }.getOrDefault(false)

    private companion object {
        const val YEAR = 365L * 24 * 60 * 60 * 1000
    }
}

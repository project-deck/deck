package dev.ryly.deck.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.ryly.deck.data.Series
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.AiState
import dev.ryly.deck.protocol.aiWindowFallbackTitle
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_ai_antigravity
import dev.ryly.deck.res.ic_ai_claude
import dev.ryly.deck.res.ic_ai_codex
import dev.ryly.deck.res.ic_g_auto_awesome
import dev.ryly.deck.res.ic_restart_alt
import dev.ryly.deck.web.ViewState
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource

// What AI usage widgets show, from a desktop's AI state (protocol/Ai.kt). Shared by the deck and
// the desktop editor: a progress widget with the percent used, the window's name, and when it resets.

/** Monochrome logo for an AI usage provider. */
fun aiProviderIcon(provider: String?): DrawableResource = when (provider) {
    "claude" -> Res.drawable.ic_ai_claude
    "codex" -> Res.drawable.ic_ai_codex
    "antigravity" -> Res.drawable.ic_ai_antigravity
    else -> Res.drawable.ic_g_auto_awesome
}

/** Usage read longer ago than this is stale: the widget dims. */
private const val STALE_MS = 10 * 60_000L

@Composable
fun aiLive(w: Widget, ai: AiState?, online: Boolean, failedAt: Long? = null): WidgetLive {
    val win = ai?.find(w.opt("ai"), w.opt("win"), w.opt("acct"))?.second
    val now = rememberMinuteTicker(win?.resetsAt)
    if (win == null) return WidgetLive(
        label = w.opt("title") ?: aiWindowFallbackTitle(w.opt("ai"), w.opt("win")),
        hasValue = false,
        online = false,
        failedAt = failedAt,
    )
    val reset = win.resetsAt?.takeIf { it > now }
    val span = win.spanMs
    val whole = reset != null && span != null
    val showPace = w.opt("pace") == "1"
    // Percent left by default (like the providers' own pages), or used ("show" = "used").
    val left = w.opt("show") != "used"
    val value = if (left) 100f - win.used else win.used
    val history = if (left) Series(win.history.t, win.history.v.map { 100f - it }) else win.history
    return WidgetLive(
        level = (value / 100f).coerceIn(0f, 1f),
        label = win.title,
        view = ViewState(value = value.toDouble(), min = 0.0, max = 100.0, step = 1.0, unit = if (left) "% left" else "% used"),
        caption = reset?.let { formatLeft(it - now) },
        captionIcon = if (reset != null) Res.drawable.ic_restart_alt else null,
        graph = GraphData(
            series = history,
            from = if (whole) reset!! - span!! else history.t.firstOrNull() ?: now,
            to = if (whole) reset!! else now,
            now = now,
            // An even pace: everything left at the start, nothing at the reset (opt-in via "pace" = "1").
            pace = if (!whole || !showPace) null else if (left) 100f to 0f else 0f to 100f,
        ),
        online = online && now - ai.checkedAt < STALE_MS,
        failedAt = failedAt,
    )
}

/** "45m", "2h 13m", "3d 4h". */
fun formatLeft(ms: Long): String {
    val m = (ms.coerceAtLeast(0L) + 59_999L) / 60_000L
    return when {
        m < 60 -> "${m}m"
        m < 24 * 60 -> "${m / 60}h ${m % 60}m"
        else -> "${m / (24 * 60)}d ${m % (24 * 60) / 60}h"
    }
}

/**
 * The time, ticking each minute: just after each whole minute left until [reset] when there is one,
 * so the countdown is never a minute behind, and always, so stale usage dims on time.
 */
@Composable
private fun rememberMinuteTicker(reset: Long?): Long {
    val now by produceState(nowMs(), reset) {
        while (true) {
            value = nowMs()
            delay(60_000L - (value - (reset ?: 0L)).mod(60_000L) + 5)
        }
    }
    return now
}

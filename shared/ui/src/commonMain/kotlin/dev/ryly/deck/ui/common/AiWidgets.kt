package dev.ryly.deck.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.Series
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.protocol.AiState
import dev.ryly.deck.protocol.aiWindowFallbackTitle
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_ai_antigravity
import dev.ryly.deck.res.ic_ai_claude
import dev.ryly.deck.res.ic_ai_codex
import dev.ryly.deck.res.ic_g_auto_awesome
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource

// Live state mapping for Source.Ai, shared by the deck and the desktop editor.

fun aiProviderIcon(provider: String?): DrawableResource = when (provider) {
    "claude" -> Res.drawable.ic_ai_claude
    "codex" -> Res.drawable.ic_ai_codex
    "antigravity" -> Res.drawable.ic_ai_antigravity
    else -> Res.drawable.ic_g_auto_awesome
}

private const val STALE_MS = 10 * 60_000L

@Composable
fun aiLiveFor(
    source: Source.Ai,
    ai: AiState?,
    online: Boolean,
    showUsed: Boolean = false,
    showPace: Boolean = true,
): LiveState {
    val win = ai?.find(source.provider, source.window, source.account)?.second
    val now = rememberMinuteTicker(win?.resetsAt)
    if (win == null) {
        return LiveState(
            label = source.fallbackTitle?.takeIf { it.isNotBlank() }
                ?: aiWindowFallbackTitle(source.provider, source.window)
                ?: "AI usage",
            icon = source.provider.takeIf { it.isNotBlank() },
            hasValue = false,
            online = false,
        )
    }
    val reset = win.resetsAt?.takeIf { it > now }
    val span = win.spanMs?.takeIf { reset != null }
    val left = !showUsed
    val value = if (left) 100f - win.used else win.used
    val history = if (left) Series(win.history.t, win.history.v.map { 100f - it }) else win.history
    val paceNow = if (showPace && span != null && reset != null) {
        val f = ((now - (reset - span)).toFloat() / span.coerceAtLeast(1L)).coerceIn(0f, 1f)
        if (left) 1f - f else f
    } else null
    val pacePair = if (span != null && showPace) {
        if (left) 100f to 0f else 0f to 100f
    } else null
    return LiveState(
        online = online && ai != null && (now - ai.checkedAt < STALE_MS),
        hasValue = true,
        level = (value / 100f).coerceIn(0f, 1f),
        value = value.toDouble(),
        min = 0.0,
        max = 100.0,
        step = 1.0,
        unit = if (left) "% left" else "% used",
        label = win.title,
        icon = source.provider,
        caption = reset?.let { "{until:short}" },
        captionIcon = if (reset != null) "restart_alt" else null,
        until = reset,
        history = history.takeIf { it.size > 0 },
        spanMs = span,
        marker = paceNow,
        pace = pacePair,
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

package dev.ryly.deck.protocol

import dev.ryly.deck.data.Series
import kotlinx.serialization.Serializable

// AI subscription usage, as a desktop reads it from a CLIProxyAPI hub (desktop/.../link/AiUsage.kt).
// The desktop sends the whole state ([PcMsg.Ai]) after each read; AI usage widgets pick one limit
// window by opts "ai" (provider), "win" (window id) and optionally "acct" (the account's email).

@Serializable
data class AiState(
    /** The desktop knows a hub to read (AI usage is on and set up). */
    val configured: Boolean = false,
    /** Why the last read failed, if it did (the accounts are then the last ones read). */
    val error: String? = null,
    val accounts: List<AiAccount> = emptyList(),
    /** When the hub was last read (epoch ms). */
    val checkedAt: Long = 0L,
) {
    fun find(provider: String?, window: String?, email: String? = null): Pair<AiAccount, AiWindow>? {
        val accts = accounts.filter { it.provider == provider }
        val acct = accts.find { email != null && it.email == email } ?: accts.firstOrNull() ?: return null
        val win = acct.windows.find { it.id == window } ?: return null
        return acct to win
    }
}

@Serializable
data class AiAccount(
    /** "claude", "codex" or "antigravity" (the hub's provider names). */
    val provider: String,
    val email: String? = null,
    val plan: String? = null,
    val windows: List<AiWindow> = emptyList(),
    /** The provider couldn't be read this time; [windows] are the last ones that were. */
    val error: String? = null,
)

@Serializable
data class AiWindow(
    /** Stable within the provider: "5h", "week", "month", "week:Opus", "3p-5h"… */
    val id: String,
    /** Short, for the widget's label: "Claude 5h", "Codex month", "Gemini week". */
    val title: String,
    /** Percent of the limit used, 0..100. */
    val used: Float,
    /** When the window resets (epoch ms), if known. */
    val resetsAt: Long? = null,
    /** The window's length, if known: the graph then spans the whole window and shows the pace. */
    val spanMs: Long? = null,
    /** Used percent over this window (or the last week, without a span). */
    val history: Series = Series(),
)

/** One selected AI usage limit in a multi-series AI overview widget (stored in opts["items"]). */
data class AiLimitRef(
    val provider: String,
    val window: String,
    val acct: String? = null,
    val title: String? = null,
) {
    fun matches(provider: String, window: String, acct: String?): Boolean =
        this.provider == provider && this.window == window && (this.acct == null || this.acct == acct)
}

/** Parses newline-separated `provider|window|acct|title` entries from opts["items"]. */
fun parseAiLimits(raw: String?): List<AiLimitRef> {
    if (raw.isNullOrBlank()) return emptyList()
    return raw.lines().mapNotNull { line ->
        val parts = line.split('|')
        val provider = parts.getOrNull(0)?.trim().orEmpty()
        val window = parts.getOrNull(1)?.trim().orEmpty()
        if (provider.isEmpty() || window.isEmpty()) return@mapNotNull null
        val acct = parts.getOrNull(2)?.trim()?.takeIf { it.isNotEmpty() }
        val title = parts.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
        AiLimitRef(provider, window, acct, title)
    }
}

/** Encodes selected AI limits for opts["items"], or null when empty (Auto). */
fun encodeAiLimits(list: List<AiLimitRef>): String? {
    if (list.isEmpty()) return null
    fun clean(s: String?) = s.orEmpty().replace("|", "").replace("\n", " ").trim()
    return list.joinToString("\n") { "${clean(it.provider)}|${clean(it.window)}|${clean(it.acct)}|${clean(it.title)}" }
}

/** A provider's name as shown. */
fun aiProviderName(provider: String) = when (provider) {
    "claude" -> "Claude"
    "codex" -> "Codex"
    "antigravity" -> "Antigravity"
    else -> provider.replaceFirstChar { it.uppercase() }
}

/** Fallback limit title from widget opts when the desktop is offline and hasn't sent [AiWindow.title]. */
fun aiWindowFallbackTitle(provider: String?, window: String?): String? {
    if (provider.isNullOrBlank() || window.isNullOrBlank()) return null
    return when (provider) {
        "claude" -> when {
            window.startsWith("week:") -> {
                val name = window.removePrefix("week:")
                (if (name.startsWith("Claude")) name else "Claude $name") + " week"
            }
            else -> "Claude $window"
        }
        "codex" -> "Codex $window"
        "antigravity" -> {
            val short = when {
                window.endsWith("-5h") -> "5h"
                window.endsWith("-weekly") || window.endsWith("-week") -> "week"
                else -> window.substringAfterLast('-')
            }
            val family = when {
                window.startsWith("3p-") -> "Claude (AG)"
                window.startsWith("gemini-argon-") -> "Argon"
                window.startsWith("gemini-carbon-") -> "Carbon"
                window.startsWith("gemini-") -> "Gemini"
                else -> "Antigravity"
            }
            "$family $short"
        }
        else -> "${aiProviderName(provider)} $window"
    }
}

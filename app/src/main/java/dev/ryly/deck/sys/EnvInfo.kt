package dev.ryly.deck.sys

import android.app.ActivityManager
import android.app.role.RoleManager
import android.content.Context
import android.os.Build
import android.view.WindowManager
import dev.ryly.deck.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** One line of environment info: shown in Settings → About, and copied for bug reports. */
data class EnvLine(val label: String, val value: String)

/** Deck's build and the device it runs on, for Settings → About and bug reports. */
data class EnvInfo(val deck: List<EnvLine>, val device: List<EnvLine>, val extra: List<EnvLine>) {
    /** Plain text for pasting into a bug report: everything shown, plus [extra]. */
    fun asText(): String = (deck + device + extra).joinToString("\n") { "${it.label}: ${it.value}" }

    companion object {
        fun read(context: Context, uiScale: Float): EnvInfo {
            val pkg = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
            val version = "${pkg?.versionName ?: "?"} (${pkg?.longVersionCode ?: "?"}) ${BuildConfig.BUILD_TYPE}"
            val updated = pkg?.lastUpdateTime?.let { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(it)) } ?: "?"

            val mem = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val display = runCatching { context.display }.getOrNull()
            val hz = display?.supportedModes?.maxOfOrNull { it.refreshRate }?.roundToInt()
            val dpi = context.resources.displayMetrics.densityDpi
            val chip = listOf(Build.SOC_MANUFACTURER, Build.SOC_MODEL)
                .filter { it.isNotBlank() && it != Build.UNKNOWN }.joinToString(" ").ifEmpty { Build.HARDWARE }
            val isHome = runCatching {
                context.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
            }.getOrNull()

            return EnvInfo(
                deck = listOf(
                    EnvLine("Version", version),
                    EnvLine("Updated", updated),
                ),
                device = listOf(
                    EnvLine("Device", "${Build.MANUFACTURER} ${Build.MODEL}".trim()),
                    EnvLine("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), patch ${Build.VERSION.SECURITY_PATCH}"),
                    EnvLine("Build", Build.DISPLAY),
                    EnvLine("Kernel", System.getProperty("os.version") ?: "?"),
                    EnvLine("Chip", "$chip, ${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"}"),
                    EnvLine("Memory", "%.1f GB".format(Locale.ROOT, mem.totalMem / 1_073_741_824f)),
                    EnvLine("Screen", "${bounds.width()}×${bounds.height()}, ${dpi} dpi" + (hz?.let { ", $it Hz" } ?: "")),
                ),
                extra = listOf(
                    EnvLine("Fingerprint", Build.FINGERPRINT),
                    EnvLine("UI scale", "${(uiScale * 100).roundToInt()}%"),
                    EnvLine("Default home app", when (isHome) { true -> "yes"; false -> "no"; null -> "?" }),
                    EnvLine("Access", Access.now.summary()),
                ),
            )
        }
    }
}

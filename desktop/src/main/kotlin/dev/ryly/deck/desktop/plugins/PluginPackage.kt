package dev.ryly.deck.desktop.plugins

import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.web.PLUGIN_ID
import dev.ryly.deck.web.PluginOption
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** The plugin API this desktop runs: plugins asking for a newer one are left out until Deck is updated. */
const val PLUGIN_API = 1

/**
 * An installed plugin's `plugin.json`: what it is, how to run it, and its settings. The plugin is an
 * HTTP server; its widgets come from the manifest it serves (web/Manifest.kt) once it runs.
 *
 *   {"id": "printer", "name": "3D printer", "version": "1.2.0", "icon": "print",
 *    "run": {"any": ["python3", "server.py"], "windows-x64": ["printer.exe"]},
 *    "settings": [{"key": "moonraker", "title": "Printer address", "default": "http://printer.local"}]}
 *
 * It's started with DECK_PORT (listen on 127.0.0.1 there), DECK_SETTINGS (a JSON file of the
 * settings' values), DECK_DATA (a folder of its own) and DECK_PLUGIN_ID set, and should exit when
 * its stdin closes.
 */
@Serializable
data class PluginPackage(
    val id: String,
    val name: String = id,
    val version: String = "",
    val description: String? = null,
    /** Material Symbols name. */
    val icon: String? = null,
    /** The plugin API it needs ([PLUGIN_API]). */
    val api: Int = 1,
    /** The command per platform ("linux-x64", "linux-arm64", "macos-arm64", "macos-x64", "windows-x64"), or "any". */
    val run: Map<String, List<String>> = emptyMap(),
    /** Where its server serves the widget manifest. */
    val manifest: String = "/",
    val settings: List<PluginOption> = emptyList(),
    /** Settings changes are POSTed to it (`settings`, next to the manifest) instead of restarting it. */
    val liveSettings: Boolean = false,
) {
    /** What's wrong with it, or null when it can be run here. */
    fun problem(): String? = when {
        !PLUGIN_ID.matches(id) -> "Its id \"$id\" isn't lowercase letters, digits and dashes"
        api > PLUGIN_API -> "It needs a newer Deck"
        command() == null -> "It doesn't run on ${platformKey()}"
        else -> null
    }

    /** The command for this computer. */
    fun command(): List<String>? = (run[platformKey()] ?: run["any"])?.takeIf { it.isNotEmpty() }
}

val PackageJson = Json { ignoreUnknownKeys = true; isLenient = true; prettyPrint = true; encodeDefaults = true }

fun readPackage(text: String): PluginPackage = PackageJson.decodeFromString(PluginPackage.serializer(), text)

fun readPackage(dir: File): PluginPackage {
    val f = File(dir, "plugin.json")
    if (!f.isFile) throw IllegalArgumentException("No plugin.json in ${dir.path}")
    return readPackage(f.readText())
}

/** This computer as plugin.json and release assets name it: "linux-x64", "macos-arm64", "windows-x64". */
fun platformKey(): String {
    val arch = System.getProperty("os.arch").lowercase().let { if (it == "aarch64" || it == "arm64") "arm64" else "x64" }
    return "${Platform.os}-$arch"
}

/** Version strings compared number by number ("1.10.0" > "1.9.2"); a leading "v" is ignored. */
fun compareVersions(a: String, b: String): Int {
    fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V").split('.', '-', '+').map { p -> p.toIntOrNull() ?: -1 }
    val x = parts(a)
    val y = parts(b)
    for (i in 0 until maxOf(x.size, y.size)) {
        val c = (x.getOrNull(i) ?: 0).compareTo(y.getOrNull(i) ?: 0)
        if (c != 0) return c
    }
    return 0
}

package dev.ryly.deck.desktop.link

import dev.ryly.deck.desktop.sys.HostExec
import dev.ryly.deck.desktop.sys.Platform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * For decks plugged in over USB: keeps `adb reverse tcp:PORT tcp:PORT` set, so the deck reaches
 * this desktop at 127.0.0.1 with no network at all. Only USB devices (not adb over Wi-Fi). Quietly
 * does nothing if adb isn't installed.
 */
class AdbReverse {
    private var job: Job? = null

    fun start(scope: CoroutineScope, port: Int) {
        if (job?.isActive == true) return
        job = scope.launch {
            val adb = findAdb() ?: return@launch
            while (isActive) {
                val devices = HostExec.run(adb, "devices").stdout.lineSequence()
                    .map { it.trim().split(Regex("\\s+")) }
                    .filter { it.size >= 2 && it[1] == "device" }
                    .map { it[0] }
                    // Wi-Fi adb serials are host:port or mDNS names.
                    .filter { ':' !in it && "._tcp" !in it }
                    .toList()
                for (serial in devices) {
                    val list = HostExec.run(adb, "-s", serial, "reverse", "--list").stdout
                    if ("tcp:$port tcp:$port" !in list) HostExec.run(adb, "-s", serial, "reverse", "tcp:$port", "tcp:$port")
                }
                delay(5_000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private suspend fun findAdb(): String? {
        if (HostExec.run("adb", "version").code == 0) return "adb"
        val home = System.getProperty("user.home")
        val sdks = listOfNotNull(
            System.getenv("ANDROID_HOME"), System.getenv("ANDROID_SDK_ROOT"), "$home/Android/Sdk", "$home/Library/Android/sdk",
            System.getenv("LOCALAPPDATA")?.let { "$it/Android/Sdk" }, // Windows
        )
        val exe = if (Platform.os == "windows") "adb.exe" else "adb"
        // An app started from Finder has no Homebrew on its PATH (HostExec.EXTRA_PATH).
        return (sdks.map { "$it/platform-tools/$exe" } + HostExec.EXTRA_PATH.map { "$it/adb" })
            .firstOrNull { File(it).canExecute() }
    }
}

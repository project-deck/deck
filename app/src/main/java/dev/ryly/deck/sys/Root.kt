package dev.ryly.deck.sys

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Thin wrapper around `su` (Magisk). Everything here is best effort. Features don't call this
 * directly: they go through [Shell], which uses root or Shizuku, whichever is available.
 */
object Root {
    /** An `su` binary is on the PATH. Says nothing about whether it lets Deck in; runs no process. */
    fun installed(): Boolean = runCatching {
        System.getenv("PATH").orEmpty().split(':').any { it.isNotEmpty() && java.io.File(it, "su").exists() }
    }.getOrDefault(false)

    /** `su` exists and lets Deck in. May wait for a root manager's prompt, so never on the main thread. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("su", "-c", "id -u").redirectErrorStream(true).start()
            // Wait first: reading blocks until su exits, which would make the timeout useless.
            // The output is a few bytes, so it can't fill the pipe meanwhile.
            if (!p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) { p.destroy(); return@runCatching false }
            val out = p.inputStream.bufferedReader().readText()
            p.exitValue() == 0 && out.trim() == "0"
        }.getOrDefault(false)
    }

    suspend fun run(cmd: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { Proc.finish(ProcessBuilder("su", "-c", cmd).start())?.ok == true }.getOrDefault(false)
    }

    suspend fun output(cmd: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            Proc.finish(ProcessBuilder("su", "-c", cmd).start())?.takeIf { it.ok }?.out?.toString(Charsets.UTF_8)
        }.getOrNull()
    }

    suspend fun readBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val safe = path.replace("'", "'\\''")
            Proc.finish(ProcessBuilder("su", "-c", "cat '$safe'").start())?.takeIf { it.ok }?.out?.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }
}

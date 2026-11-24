package dev.ryly.deck.sys

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Thin wrapper around `su` (Magisk). Everything here is best effort. Features don't call this
 * directly: they go through [Shell], which uses root or Shizuku, whichever is available.
 */
object Root {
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
        runCatching {
            val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            p.inputStream.readBytes()
            p.waitFor() == 0
        }.getOrDefault(false)
    }

    suspend fun output(cmd: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val p = ProcessBuilder("su", "-c", cmd).start()
            val bytes = p.inputStream.readBytes()
            if (p.waitFor() == 0) bytes.toString(Charsets.UTF_8) else null
        }.getOrNull()
    }

    suspend fun readBytes(path: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val safe = path.replace("'", "'\\''")
            val p = ProcessBuilder("su", "-c", "cat '$safe'").start()
            val bytes = p.inputStream.readBytes()
            if (p.waitFor() == 0 && bytes.isNotEmpty()) bytes else null
        }.getOrNull()
    }
}

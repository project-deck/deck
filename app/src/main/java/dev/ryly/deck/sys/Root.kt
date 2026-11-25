package dev.ryly.deck.sys

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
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

    suspend fun run(cmd: String): Boolean = exec(cmd)?.ok == true

    suspend fun output(cmd: String): String? = exec(cmd)?.takeIf { it.ok }?.out?.toString(Charsets.UTF_8)

    suspend fun rawOutput(cmd: String): ByteArray? = exec(cmd)?.takeIf { it.ok }?.out?.takeIf { it.isNotEmpty() }

    suspend fun readBytes(path: String): ByteArray? {
        val safe = path.replace("'", "'\\''")
        return rawOutput("cat '$safe'")
    }

    private val shell = RootShell()
    private val shellLock = Mutex()

    /**
     * Runs [cmd] in the shared root shell. When another command is using it, starts a new `su`
     * instead of waiting, so a slow command never holds up a quick one.
     */
    private suspend fun exec(cmd: String): Proc.Done? = withContext(Dispatchers.IO) {
        if (shellLock.tryLock()) {
            try { runCatching { shell.exec(cmd) }.getOrNull() } finally { shellLock.unlock() }
        } else {
            runCatching { Proc.finish(ProcessBuilder("su", "-c", cmd).start()) }.getOrNull()
        }
    }
}

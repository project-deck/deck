package dev.ryly.deck.sys

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.concurrent.thread

/**
 * Waits for a shell process without ever blocking for good: stdout and stderr drain on their
 * own threads (so neither pipe can fill and stall the command), and a command that runs past
 * [timeoutMs] is destroyed. Works for any [Process], including Shizuku's remote ones.
 */
internal object Proc {
    class Done(val ok: Boolean, val out: ByteArray)

    /** The exit status and stdout of [p], or null when it ran too long (it's destroyed). */
    fun finish(p: Process, timeoutMs: Long = 30_000): Done? {
        val out = ByteArrayOutputStream()
        val readers = listOf(drain(p.inputStream, out), drain(p.errorStream, null))
        var code = -1
        val waiter = thread(isDaemon = true, name = "deck-proc-wait") { code = runCatching { p.waitFor() }.getOrDefault(-1) }
        waiter.join(timeoutMs)
        if (waiter.isAlive) {
            runCatching { p.destroy() }
            return null
        }
        // A background child can keep a pipe open after the command exits: don't wait on it long.
        readers.forEach { it.join(2_000) }
        return Done(code == 0, out.toByteArray())
    }

    private fun drain(from: InputStream, to: ByteArrayOutputStream?) = thread(isDaemon = true, name = "deck-proc-read") {
        runCatching {
            from.use { s ->
                val buf = ByteArray(8192)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    to?.write(buf, 0, n)
                }
            }
        }
    }
}

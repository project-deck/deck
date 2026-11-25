package dev.ryly.deck.sys

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.random.Random

/**
 * One long-lived `su` shell that runs commands one at a time. Starting `su` costs 20 to 60 ms
 * (Magisk's daemon forks a new root shell each time), which adds up when a screen runs several
 * commands, like the App switcher loading one preview per app. Not thread-safe: [Root] holds a
 * lock around [exec].
 *
 * Each command runs in its own `sh -c` with stdin and stderr closed, so a command that fails to
 * parse, reads stdin or calls `exit` can't break the shell. Its stdout is followed by a line
 * with a random end marker and the exit status. A command must not leave a background process
 * writing to stdout: that output would land in the next command's.
 */
internal class RootShell {
    @Volatile private var proc: Process? = null

    /** Runs [cmd]: its exit status and stdout, or null when `su` is denied, dies, or [timeoutMs] passes. */
    suspend fun exec(cmd: String, timeoutMs: Long = 30_000): Proc.Done? = coroutineScope {
        val tag = "__deck_end_${Random.nextLong().toULong().toString(36)}__"
        val p = send(cmd, tag) ?: return@coroutineScope null
        // Reads block and can't be cancelled; killing the shell ends them.
        val watchdog = launch { delay(timeoutMs); kill(p) }
        try { read(p, tag) } finally { watchdog.cancel() }
    }

    /** Writes [cmd] to the shell, starting a new one when there is none or the old one died. */
    private fun send(cmd: String, tag: String): Process? {
        val safe = cmd.replace("'", "'\\''")
        val line = "sh -c '$safe' </dev/null 2>/dev/null; printf '\\n$tag %d\\n' \$?\n".toByteArray()
        repeat(2) {
            val p = proc?.takeIf { it.isAlive } ?: start() ?: return null
            try {
                p.outputStream.write(line)
                p.outputStream.flush()
                return p
            } catch (_: IOException) {
                // The shell went away (su revoked, Magisk restarted) before it read anything: try a new one.
                kill(p)
            }
        }
        return null
    }

    private fun start(): Process? = runCatching {
        ProcessBuilder("su").start().also { p ->
            thread(isDaemon = true, name = "deck-su-err") { runCatching { p.errorStream.use { it.copyTo(NullOut) } } }
            proc = p
        }
    }.getOrNull()

    private fun read(p: Process, tag: String): Proc.Done? {
        val marker = "\n$tag ".toByteArray()
        val out = Buf()
        val chunk = ByteArray(16 * 1024)
        var from = 0
        try {
            while (true) {
                val n = p.inputStream.read(chunk)
                if (n < 0) break
                out.write(chunk, 0, n)
                val at = out.indexOf(marker, from)
                if (at < 0) { from = (out.size() - marker.size).coerceAtLeast(0); continue }
                val end = out.indexOf(NEWLINE, at + marker.size)
                if (end < 0) { from = at; continue }
                val code = String(out.bytes(), at + marker.size, end - at - marker.size).trim().toIntOrNull()
                return Proc.Done(code == 0, out.bytes().copyOf(at))
            }
        } catch (_: IOException) {}
        kill(p)
        return null
    }

    private fun kill(p: Process) {
        runCatching { p.destroy() }
        if (proc === p) proc = null
    }

    /** Searches its own buffer, without copying it on every read. */
    private class Buf : ByteArrayOutputStream() {
        fun bytes(): ByteArray = buf
        fun indexOf(needle: ByteArray, from: Int): Int {
            outer@ for (i in from..count - needle.size) {
                for (j in needle.indices) if (buf[i + j] != needle[j]) continue@outer
                return i
            }
            return -1
        }
    }

    private object NullOut : java.io.OutputStream() {
        override fun write(b: Int) {}
        override fun write(b: ByteArray, off: Int, len: Int) {}
    }

    private companion object { val NEWLINE = byteArrayOf('\n'.code.toByte()) }
}

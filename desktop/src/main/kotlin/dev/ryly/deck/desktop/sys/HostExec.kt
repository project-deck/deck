package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit

data class ExecResult(val code: Int, val stdout: String, val stderr: String) {
    val ok: Boolean get() = code == 0
}

/** [code] is null while the process is still running (it was left running, detached). */
data class LaunchResult(val code: Int?, val stderr: String)

/**
 * Runs processes on the host. Inside a Flatpak sandbox argv is wrapped in `flatpak-spawn --host`.
 * Nothing here throws (except cancellation): failures to start come back as code -1 with the error.
 */
object HostExec {
    val inFlatpak: Boolean = File("/.flatpak-info").exists()

    /**
     * Added to PATH for what we run on macOS: an app opened from Finder or at login gets only
     * /usr/bin:/bin:/usr/sbin:/sbin, without Homebrew's tools.
     */
    val EXTRA_PATH: List<String> = if (Platform.os == "macos") listOf("/opt/homebrew/bin", "/usr/local/bin") else emptyList()

    private val path: String? = System.getenv("PATH").orEmpty().split(File.pathSeparator).let { dirs ->
        val missing = EXTRA_PATH.filter { it !in dirs }
        if (missing.isEmpty()) null else (dirs.filter { it.isNotEmpty() } + missing).joinToString(File.pathSeparator)
    }

    /** Output kept per stream; anything past this is read and dropped. */
    private const val MAX_OUTPUT = 1 shl 20

    /**
     * Runs [argv] to completion (or [timeoutMs], then it's killed and code is -1). [env] is added to
     * the inherited environment. Output from children that outlive the process (`cmd &`) isn't waited for.
     */
    suspend fun run(
        vararg argv: String,
        timeoutMs: Long = 5000,
        env: Map<String, String> = emptyMap(),
    ): ExecResult = withContext(Dispatchers.IO) {
        val p = start(argv, env).getOrElse { return@withContext ExecResult(-1, "", startError(argv, it)) }
        val out = Collector(p.inputStream)
        val err = Collector(p.errorStream)
        try {
            val exited = runInterruptible { p.waitFor(timeoutMs, TimeUnit.MILLISECONDS) }
            if (!exited) {
                p.destroyForcibly()
                return@withContext ExecResult(-1, out.take(), "Timed out after $timeoutMs ms: ${argv.joinToString(" ")}")
            }
            ExecResult(p.exitValue(), out.take(), err.take())
        } catch (e: CancellationException) {
            p.destroyForcibly()
            throw e
        } catch (e: Exception) {
            p.destroyForcibly()
            ExecResult(-1, out.take(), e.message ?: e.toString())
        }
    }

    /**
     * Runs a long-lived [argv] (e.g. `pactl subscribe`), calling [onLine] for each stdout line on an
     * IO thread, until it exits. Cancelling the caller kills the process. Returns its exit code and
     * stderr (-1 if it couldn't start).
     */
    suspend fun lines(
        vararg argv: String,
        env: Map<String, String> = emptyMap(),
        onLine: (String) -> Unit,
    ): ExecResult = withContext(Dispatchers.IO) {
        val p = start(argv, env).getOrElse { return@withContext ExecResult(-1, "", startError(argv, it)) }
        val err = Collector(p.errorStream)
        // A blocking read can't be interrupted; killing the process ends it with EOF.
        val reader = Thread({
            try {
                p.inputStream.bufferedReader().forEachLine { line ->
                    try {
                        onLine(line)
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }, "host-exec-lines").apply { isDaemon = true; start() }
        try {
            runInterruptible { p.waitFor() }
            reader.join(500)
            ExecResult(p.exitValue(), "", err.take())
        } catch (e: CancellationException) {
            kill(p)
            throw e
        } catch (e: Exception) {
            kill(p)
            ExecResult(-1, "", e.message ?: e.toString())
        }
    }

    /**
     * Starts [argv] and leaves it running: stdout is discarded, stderr kept (first ~4 KB). Waits up
     * to [waitMs] for it to exit and returns its code, or null if it's still running. A process
     * still running is not killed (it's e.g. an app the user launched). Start failure: code -1.
     */
    suspend fun launch(vararg argv: String, waitMs: Long): LaunchResult = withContext(Dispatchers.IO) {
        val p = start(argv, emptyMap(), stdout = ProcessBuilder.Redirect.DISCARD)
            .getOrElse { return@withContext LaunchResult(-1, startError(argv, it)) }
        val err = Collector(p.errorStream, limit = 4096)
        try {
            val exited = runInterruptible { p.waitFor(waitMs.coerceAtLeast(0), TimeUnit.MILLISECONDS) }
            if (exited) LaunchResult(p.exitValue(), err.take()) else LaunchResult(null, err.peek())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LaunchResult(null, e.message ?: e.toString())
        }
    }

    /**
     * Starts a long-lived [argv] in [dir] that Deck runs and stops itself (an installed plugin).
     * stdout and stderr are merged into its input stream; stdin stays open as a pipe, and closing it
     * asks the process to exit. Throws when it can't start.
     */
    fun spawn(argv: List<String>, dir: File, env: Map<String, String>): Process {
        val full = if (inFlatpak) {
            listOf("flatpak-spawn", "--host", "--directory=${dir.path}") + env.map { (k, v) -> "--env=$k=$v" } + argv
        } else {
            argv
        }
        return ProcessBuilder(full)
            .directory(dir)
            .redirectErrorStream(true)
            .apply {
                if (!inFlatpak) {
                    path?.let { environment()["PATH"] = it }
                    environment().putAll(env)
                }
            }
            .start()
    }

    private fun start(
        argv: Array<out String>,
        env: Map<String, String>,
        stdout: ProcessBuilder.Redirect = ProcessBuilder.Redirect.PIPE,
    ): Result<Process> {
        val full = if (inFlatpak) {
            listOf("flatpak-spawn", "--host") + env.map { (k, v) -> "--env=$k=$v" } + argv
        } else {
            argv.toList()
        }
        return try {
            Result.success(
                ProcessBuilder(full)
                    .redirectInput(ProcessBuilder.Redirect.from(File(if (Platform.os == "windows") "NUL" else "/dev/null")))
                    .redirectOutput(stdout)
                    .apply {
                        if (!inFlatpak) {
                            path?.let { environment()["PATH"] = it }
                            environment().putAll(env)
                        }
                    }
                    .start(),
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun startError(argv: Array<out String>, e: Throwable) =
        e.message ?: "Couldn't start ${argv.firstOrNull()}: $e"

    private fun kill(p: Process) {
        p.destroy()
        try {
            if (!p.waitFor(1, TimeUnit.SECONDS)) p.destroyForcibly()
        } catch (_: InterruptedException) {
            p.destroyForcibly()
        }
    }

    /** Drains a stream on a daemon thread so the process never blocks on a full pipe. */
    private class Collector(stream: InputStream, private val limit: Int = MAX_OUTPUT) {
        private val buf = StringBuilder()
        private val thread = Thread({
            try {
                stream.bufferedReader().use { r ->
                    val chunk = CharArray(8192)
                    while (true) {
                        val n = r.read(chunk)
                        if (n < 0) break
                        synchronized(buf) { if (buf.length < limit) buf.appendRange(chunk, 0, minOf(n, limit - buf.length)) }
                    }
                }
            } catch (_: Exception) {
            }
        }, "host-exec-out").apply { isDaemon = true; start() }

        /** What has been read so far; waits briefly for the tail after the process exits. */
        fun take(): String {
            thread.join(200)
            return peek()
        }

        /** What has been read so far, without waiting. */
        fun peek(): String = synchronized(buf) { buf.toString() }
    }
}

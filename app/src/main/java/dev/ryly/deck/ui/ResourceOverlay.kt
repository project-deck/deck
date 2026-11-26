package dev.ryly.deck.ui

import dev.ryly.deck.ui.common.*

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** One sample of Deck's own resource use (this process only), plus the device's free RAM. */
private data class Usage(
    /** Share of all CPU cores used by Deck since the last sample, 0..100. */
    val cpuPercent: Float,
    /** Proportional set size: Deck's share of RAM, as Android counts it. */
    val pssBytes: Long,
    val javaUsed: Long,
    val javaMax: Long,
    val nativeUsed: Long,
    val threads: Int,
    val freeRam: Long,
    val totalRam: Long,
    val lowMemory: Boolean,
    /** Frames Deck drew in the last second; 0 while nothing changes on screen. */
    val frames: Int,
    /** Frames that missed their deadline in the last second. */
    val slowFrames: Int,
    val worstFrameMs: Float,
)

private const val SAMPLE_MS = 1000L

/**
 * Settings → About → Show resource usage. A small, non-interactive panel in the corner with
 * Deck's CPU, memory, threads and frame stats, sampled once a second while it's shown.
 */
@Composable
fun ResourceOverlay(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val frames = remember { FrameCounter() }
    DisposableEffect(context) {
        val window = context.findActivity()?.window
        window?.let(frames::attach)
        onDispose { window?.let(frames::detach) }
    }

    var usage by remember { mutableStateOf<Usage?>(null) }
    LaunchedEffect(Unit) {
        val am = context.getSystemService(ActivityManager::class.java)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val mem = ActivityManager.MemoryInfo()
        var lastCpu = Process.getElapsedCpuTime()
        var lastWall = SystemClock.elapsedRealtime()
        frames.reset()
        while (isActive) {
            delay(SAMPLE_MS)
            usage = withContext(Dispatchers.Default) {
                val cpu = Process.getElapsedCpuTime()
                val wall = SystemClock.elapsedRealtime()
                val cpuPercent = if (wall > lastWall) (cpu - lastCpu) * 100f / ((wall - lastWall) * cores) else 0f
                lastCpu = cpu; lastWall = wall
                am.getMemoryInfo(mem)
                val rt = Runtime.getRuntime()
                val f = frames.takeSecond()
                Usage(
                    cpuPercent = cpuPercent.coerceIn(0f, 100f),
                    pssBytes = Debug.getPss() * 1024,
                    javaUsed = rt.totalMemory() - rt.freeMemory(),
                    javaMax = rt.maxMemory(),
                    nativeUsed = Debug.getNativeHeapAllocatedSize(),
                    threads = threadCount(),
                    freeRam = mem.availMem,
                    totalRam = mem.totalMem,
                    lowMemory = mem.lowMemory,
                    frames = f.count,
                    slowFrames = f.slow,
                    worstFrameMs = f.worstNanos / 1_000_000f,
                )
            }
        }
    }

    val u = usage ?: return
    val c = MaterialTheme.colorScheme
    val text = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
    Column(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(c.surfaceContainerHigh.copy(alpha = 0.85f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        @Composable
        fun Line(label: String, value: String) = Row {
            Text(label, style = text, color = c.onSurfaceVariant, modifier = Modifier.width(76.dp))
            Text(value, style = text, color = c.onSurface, textAlign = TextAlign.End, modifier = Modifier.width(112.dp))
        }
        Line("CPU", "%.1f%%".format(u.cpuPercent))
        Line("Memory", mb(u.pssBytes))
        Line("Java heap", "${mb(u.javaUsed)} / ${mb(u.javaMax)}")
        Line("Native heap", mb(u.nativeUsed))
        Line("Threads", u.threads.toString())
        Line("Free RAM", "${gb(u.freeRam)} / ${gb(u.totalRam)}" + if (u.lowMemory) " low" else "")
        Line("Frames", "${u.frames}/s")
        Line("Slow frames", if (u.frames == 0) "0" else "${u.slowFrames} · %.0f ms".format(u.worstFrameMs))
    }
}

private fun mb(bytes: Long) = "%.0f MB".format(bytes / 1_048_576f)
private fun gb(bytes: Long) = "%.1f GB".format(bytes / 1_073_741_824f)

private fun threadCount(): Int = runCatching {
    File("/proc/self/status").useLines { lines ->
        lines.firstOrNull { it.startsWith("Threads:") }?.substringAfter(':')?.trim()?.toIntOrNull()
    }
}.getOrNull() ?: Thread.activeCount()

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Counts the frames the window actually draws, from its frame metrics, on a background thread. */
private class FrameCounter : Window.OnFrameMetricsAvailableListener {
    data class Second(val count: Int, val slow: Int, val worstNanos: Long)

    private val count = AtomicInteger()
    private val slow = AtomicInteger()
    private val worst = AtomicLong()
    private var thread: HandlerThread? = null

    fun attach(window: Window) {
        val t = HandlerThread("deck-frame-metrics").also { it.start() }
        thread = t
        window.addOnFrameMetricsAvailableListener(this, Handler(t.looper))
    }

    fun detach(window: Window) {
        runCatching { window.removeOnFrameMetricsAvailableListener(this) }
        thread?.quitSafely()
        thread = null
    }

    fun reset() { takeSecond() }

    fun takeSecond() = Second(count.getAndSet(0), slow.getAndSet(0), worst.getAndSet(0))

    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropCount: Int) {
        val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
        val deadline = metrics.getMetric(FrameMetrics.DEADLINE)
        count.addAndGet(1 + dropCount)
        if (deadline > 0 && total > deadline) slow.incrementAndGet()
        worst.accumulateAndGet(total) { a, b -> maxOf(a, b) }
    }
}

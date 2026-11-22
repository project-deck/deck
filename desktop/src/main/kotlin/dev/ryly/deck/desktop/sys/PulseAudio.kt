package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Default sink/source volume through `pactl` (works with PulseAudio and PipeWire's pipewire-pulse).
 * Plain-text output is parsed because `pactl -f json` ignores the format for get-sink-volume.
 */
class PulseAudio : AudioBackend {
    private inner class Dev(val kind: AudioDev) {
        val target = if (kind == AudioDev.SINK) "@DEFAULT_SINK@" else "@DEFAULT_SOURCE@"
        val noun = if (kind == AudioDev.SINK) "sink" else "source"
        val state = MutableStateFlow<AudioLevel?>(null)

        /** Latest requested volume; [seq] bumps on every request so equal values still emit. */
        val wanted = MutableStateFlow<Pending?>(null)

        /** Seq of the last request pactl has finished applying. */
        @Volatile var appliedSeq = 0L
        var nextSeq = 0L

        /** True when no volume write is queued or running, so a read reflects what we set. */
        fun idle() = (wanted.value?.seq ?: 0L) == appliedSeq
    }

    data class Pending(val seq: Long, val percent: Int)

    private val sinkDev = Dev(AudioDev.SINK)
    private val sourceDev = Dev(AudioDev.SOURCE)
    private fun dev(d: AudioDev) = if (d == AudioDev.SINK) sinkDev else sourceDev

    override val sink: StateFlow<AudioLevel?> = sinkDev.state.asStateFlow()
    override val source: StateFlow<AudioLevel?> = sourceDev.state.asStateFlow()

    /** Bit 1 = sink dirty, bit 2 = source dirty. */
    private val dirty = AtomicInteger(0)
    private val wake = Channel<Unit>(Channel.CONFLATED)

    /** Used for calls made before [start]; replaced by the caller's scope once started. */
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        this.scope = scope
        scope.launch { readLoop() }
        scope.launch { subscribeLoop() }
        scope.launch { writeLoop(sinkDev) }
        scope.launch { writeLoop(sourceDev) }
        markDirty(SINK or SOURCE)
    }

    override fun setVolume(dev: AudioDev, volume: Float) {
        val d = dev(dev)
        val percent = (volume.coerceIn(0f, 1f) * 100f).roundToInt()
        synchronized(d) {
            d.nextSeq++
            d.wanted.value = Pending(d.nextSeq, percent)
        }
        d.state.value = (d.state.value ?: AudioLevel(0f, false)).copy(volume = percent / 100f)
    }

    override fun toggleMute(dev: AudioDev) {
        val d = dev(dev)
        d.state.value?.let { d.state.value = it.copy(muted = !it.muted) }
        scope.launch {
            pactl("set-${d.noun}-mute", d.target, "toggle")
            markDirty(bit(d))
        }
    }

    /** One pactl at a time per device; a slow collector of a StateFlow only sees the latest value. */
    private suspend fun writeLoop(d: Dev) {
        d.wanted.filterNotNull().collect { p ->
            pactl("set-${d.noun}-volume", d.target, "${p.percent}%")
            d.appliedSeq = p.seq
            if (d.idle()) markDirty(bit(d))
        }
    }

    private suspend fun readLoop() {
        while (true) {
            wake.receive()
            delay(DEBOUNCE_MS)
            val bits = dirty.getAndSet(0)
            if (bits and SINK != 0) read(sinkDev)
            if (bits and SOURCE != 0) read(sourceDev)
        }
    }

    private suspend fun read(d: Dev) {
        if (!d.idle()) return // the write loop marks it dirty again when it's done
        val seq = d.wanted.value?.seq ?: 0L
        val level = query(d)
        // Drop the result if a new volume was requested meanwhile; it would make the slider jump back.
        if (d.idle() && (d.wanted.value?.seq ?: 0L) == seq) d.state.value = level
    }

    private suspend fun query(d: Dev): AudioLevel? = coroutineScope {
        val vol = async { pactl("get-${d.noun}-volume", d.target) }
        val mute = async { pactl("get-${d.noun}-mute", d.target) }
        val v = vol.await()
        val m = mute.await()
        if (!v.ok || !m.ok) return@coroutineScope null
        val raw = VOLUME_RE.find(v.stdout)?.groupValues?.get(1)?.toLongOrNull() ?: return@coroutineScope null
        AudioLevel(raw / NORM_VOLUME, muted = MUTE_RE.containsMatchIn(m.stdout))
    }

    private suspend fun subscribeLoop() {
        var backoff = MIN_BACKOFF_MS
        while (true) {
            val startedAt = System.currentTimeMillis()
            // The server may have restarted or the default device changed while we weren't listening.
            markDirty(SINK or SOURCE)
            HostExec.lines("pactl", "subscribe", env = C_LOCALE) { line ->
                // "Event 'change' on sink #56"; ignore sink-input / source-output (per-app streams).
                val facility = EVENT_RE.find(line)?.groupValues?.get(1) ?: return@lines
                when (facility) {
                    "sink" -> markDirty(SINK)
                    "source" -> markDirty(SOURCE)
                    "server" -> markDirty(SINK or SOURCE)
                }
            }
            if (System.currentTimeMillis() - startedAt > 10_000) backoff = MIN_BACKOFF_MS
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(MAX_BACKOFF_MS)
        }
    }

    private fun bit(d: Dev) = if (d.kind == AudioDev.SINK) SINK else SOURCE

    private fun markDirty(bits: Int) {
        dirty.getAndUpdate { it or bits }
        wake.trySend(Unit)
    }

    private suspend fun pactl(vararg args: String) = HostExec.run("pactl", *args, timeoutMs = 3000, env = C_LOCALE)

    private companion object {
        const val SINK = 1
        const val SOURCE = 2
        const val DEBOUNCE_MS = 50L
        const val MIN_BACKOFF_MS = 500L
        const val MAX_BACKOFF_MS = 30_000L
        const val NORM_VOLUME = 65536f // PA_VOLUME_NORM

        /** pactl's labels ("Volume:", "Mute: yes") are translated, so force the C locale. */
        val C_LOCALE = mapOf("LC_ALL" to "C")

        /** First channel's raw value: "Volume: front-left: 18994 /  29% / -32.27 dB, ...". */
        val VOLUME_RE = Regex("""Volume:\s*[^:\n]+:\s*(\d+)\s*/""")
        val MUTE_RE = Regex("""Mute:\s*yes""")
        val EVENT_RE = Regex("""^Event '[^']+' on ([a-z-]+) #""")
    }
}

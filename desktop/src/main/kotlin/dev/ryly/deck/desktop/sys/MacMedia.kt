package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.math.roundToLong

/**
 * The system's Now Playing app (Music, Spotify, a browser tab...) on macOS.
 *
 * Since macOS 15.4 only Apple's own apps can read Now Playing directly, so state and seeking go
 * through `media-control` (`brew install media-control`), which streams it as JSON lines. Without
 * it, play/pause, next and previous still work as media keys (they need Accessibility access, like
 * keystrokes), but the deck shows no progress and seeking does nothing.
 */
class MacMedia : MediaBackend {
    private val _state = MutableStateFlow(MediaState())
    override val state: StateFlow<MediaState> = _state.asStateFlow()

    @Volatile private var tool: String? = findTool()
    private val _missing = MutableStateFlow(tool == null)
    override val needsTool: StateFlow<Boolean> = _missing.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }

    /** Now Playing as last streamed: the keys of [KEYS] only (the artwork is large and unused). */
    @Volatile private var info: Map<String, JsonElement> = emptyMap()

    private data class PendingSeek(val seq: Long, val fraction: Float)
    private val wantedSeek = MutableStateFlow<PendingSeek?>(null)
    @Volatile private var appliedSeq = 0L
    private var nextSeq = 0L
    @Volatile private var optimisticPlaying: Boolean? = null
    @Volatile private var optimisticUntilMs = 0L

    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        this.scope = scope
        val bin = tool ?: run { System.err.println("Media: media-control not found; playback keys only"); return }
        startLoops(bin)
    }

    /** Looks for media-control again (just installed) and starts reading Now Playing if it's there now. */
    override fun retry() {
        if (tool != null || !started) return
        val bin = findTool() ?: return
        tool = bin
        _missing.value = false
        startLoops(bin)
    }

    private fun startLoops(bin: String) {
        scope.launch { streamLoop(bin) }
        scope.launch { tickLoop() }
        scope.launch { seekLoop(bin) }
    }

    override fun playPause() {
        if (tool == null) { command("toggle-play-pause", MacNative.NX_KEYTYPE_PLAY); return }
        val target = !_state.value.playing
        optimisticPlaying = target
        optimisticUntilMs = System.currentTimeMillis() + OPTIMISTIC_HOLD_MS
        _state.value = _state.value.copy(playing = target)
        command("toggle-play-pause", MacNative.NX_KEYTYPE_PLAY)
    }

    override fun next() = command("next-track", MacNative.NX_KEYTYPE_NEXT)

    override fun previous() = command("previous-track", MacNative.NX_KEYTYPE_PREVIOUS)

    override fun seek(fraction: Float) {
        if (tool == null) return
        val f = fraction.coerceIn(0f, 1f)
        synchronized(this) {
            nextSeq++
            wantedSeek.value = PendingSeek(nextSeq, f)
        }
        val dur = _state.value.durationMs
        if (dur > 0L) _state.value = _state.value.copy(positionMs = (f * dur).roundToLong())
    }

    private fun command(name: String, nxKey: Int) {
        scope.launch {
            val bin = tool
            if (bin != null && HostExec.run(bin, name, timeoutMs = 3000).ok) return@launch
            // No media-control (or it failed): press the media key instead.
            if (MacNative.coreGraphics?.CGPreflightPostEventAccess() != 0.toByte()) return@launch
            MacNative.postMediaKey(nxKey, true)
            MacNative.postMediaKey(nxKey, false)
        }
    }

    /** `media-control stream`, restarted if it exits. Each line is a full or partial update. */
    private suspend fun streamLoop(bin: String) {
        while (scope.isActive) {
            val r = HostExec.lines(bin, "stream", "--micros", "--debounce=50") { line -> onLine(line) }
            if (r.code != 0 && r.stderr.isNotBlank()) System.err.println("Media: media-control exited ${r.code}: ${r.stderr.take(300)}")
            info = emptyMap()
            publish()
            delay(5_000)
        }
    }

    private fun onLine(line: String) {
        val msg = runCatching { json.parseToJsonElement(line).jsonObject }.getOrNull() ?: return
        if ((msg["type"] as? JsonPrimitive)?.content != "data") return
        val payload = msg["payload"] as? JsonObject ?: return
        val diff = (msg["diff"] as? JsonPrimitive)?.booleanOrNull == true
        val next = if (diff) info.toMutableMap() else mutableMapOf()
        for (k in KEYS) {
            val v = payload[k] ?: continue
            if (v is JsonNull) next.remove(k) else next[k] = v
        }
        info = next
        publish()
    }

    /** While playing, the position moves on its own: publish it every second, as MPRIS polling does. */
    private suspend fun tickLoop() {
        while (scope.isActive) {
            delay(1000)
            if (_state.value.playing) publish()
        }
    }

    private suspend fun seekLoop(bin: String) {
        wantedSeek.filterNotNull().collect { p ->
            val durUs = num("durationMicros") ?: 0.0
            if (durUs > 0) {
                val seconds = p.fraction * durUs / 1_000_000.0
                HostExec.run(bin, "seek", "%.3f".format(java.util.Locale.ROOT, seconds), timeoutMs = 3000)
            }
            appliedSeq = p.seq
        }
    }

    private fun num(k: String): Double? = (info[k] as? JsonPrimitive)?.doubleOrNull

    @Synchronized
    private fun publish() {
        if ((wantedSeek.value?.seq ?: 0L) != appliedSeq) return
        var playing = (info["playing"] as? JsonPrimitive)?.booleanOrNull == true
        val opt = optimisticPlaying
        if (opt != null) {
            if (opt == playing || System.currentTimeMillis() >= optimisticUntilMs) optimisticPlaying = null else playing = opt
        }
        val durUs = num("durationMicros") ?: 0.0
        var posUs = num("elapsedTimeMicros") ?: 0.0
        // The elapsed time is as of the timestamp; move it on by the time since, at the playback rate.
        val at = num("timestampEpochMicros")
        if (playing && at != null) {
            val rate = num("playbackRate") ?: 1.0
            posUs += (System.currentTimeMillis() * 1000.0 - at) * rate
        }
        if (durUs > 0) posUs = posUs.coerceIn(0.0, durUs)
        val s = MediaState(playing, (posUs / 1000).roundToLong().coerceAtLeast(0L), (durUs / 1000).roundToLong())
        if (s != _state.value) _state.value = s
    }

    private fun findTool(): String? {
        val dirs = System.getenv("PATH").orEmpty().split(File.pathSeparator) + HostExec.EXTRA_PATH
        return dirs.filter { it.isNotBlank() }.map { File(it, "media-control") }.firstOrNull { it.canExecute() }?.path
    }

    private companion object {
        const val OPTIMISTIC_HOLD_MS = 3000L
        val KEYS = listOf("playing", "durationMicros", "elapsedTimeMicros", "timestampEpochMicros", "playbackRate")
    }
}

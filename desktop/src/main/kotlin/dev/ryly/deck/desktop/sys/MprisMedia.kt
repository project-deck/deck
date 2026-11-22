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
import kotlin.math.roundToLong

/**
 * Linux MPRIS2 media control over the session D-Bus using `busctl` and `gdbus` (both standard on
 * Linux desktops, no extra packages needed). Picks a playing player first, otherwise the first
 * available `org.mpris.MediaPlayer2.*` bus name.
 */
class MprisMedia : MediaBackend {
    private val _state = MutableStateFlow(MediaState())
    override val state: StateFlow<MediaState> = _state.asStateFlow()

    private data class PendingSeek(val seq: Long, val fraction: Float)
    private val wantedSeek = MutableStateFlow<PendingSeek?>(null)
    @Volatile private var appliedSeq = 0L
    private var nextSeq = 0L

    @Volatile private var activeBus: String? = null
    @Volatile private var activeTrackId: String? = null
    @Volatile private var activeDurationUs: Long = 0L
    @Volatile private var activePosUs: Long = 0L
    @Volatile private var optimisticPlaying: Boolean? = null
    @Volatile private var optimisticUntilMs: Long = 0L

    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun start(scope: CoroutineScope) {
        if (started) return
        started = true
        this.scope = scope
        scope.launch { pollLoop() }
        scope.launch { seekLoop() }
    }

    override fun playPause() {
        val prev = _state.value
        val target = !prev.playing
        optimisticPlaying = target
        optimisticUntilMs = System.currentTimeMillis() + OPTIMISTIC_HOLD_MS
        _state.value = prev.copy(playing = target)
        scope.launch {
            callPlayer("PlayPause")
            delay(200)
            refresh()
        }
    }

    override fun next() {
        scope.launch {
            callPlayer("Next")
            delay(200)
            refresh()
        }
    }

    override fun previous() {
        scope.launch {
            callPlayer("Previous")
            delay(200)
            refresh()
        }
    }

    override fun seek(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        synchronized(this) {
            nextSeq++
            wantedSeek.value = PendingSeek(nextSeq, f)
        }
        val dur = _state.value.durationMs
        if (dur > 0L) {
            _state.value = _state.value.copy(positionMs = (f * dur).roundToLong())
        }
    }

    private fun seekIdle() = (wantedSeek.value?.seq ?: 0L) == appliedSeq

    private suspend fun seekLoop() {
        wantedSeek.filterNotNull().collect { p ->
            val bus = activeBus ?: findPlayers().firstOrNull()
            val durUs = activeDurationUs
            if (bus != null && durUs > 0L) {
                val targetUs = (p.fraction * durUs).roundToLong().coerceIn(0L, durUs)
                val trackId = activeTrackId
                if (trackId != null) {
                    HostExec.run(
                        "gdbus", "call", "--session",
                        "--dest", bus,
                        "--object-path", MPRIS_PATH,
                        "--method", "$PLAYER_IFACE.SetPosition",
                        trackId, "$targetUs",
                        timeoutMs = 2000,
                    )
                } else {
                    val offsetUs = targetUs - activePosUs
                    HostExec.run(
                        "gdbus", "call", "--session",
                        "--dest", bus,
                        "--object-path", MPRIS_PATH,
                        "--method", "$PLAYER_IFACE.Seek",
                        "$offsetUs",
                        timeoutMs = 2000,
                    )
                }
                activePosUs = targetUs
            }
            appliedSeq = p.seq
        }
    }

    private suspend fun pollLoop() {
        while (scope.isActive) {
            refresh()
            delay(if (activeBus != null) 1000L else 2000L)
        }
    }

    private suspend fun callPlayer(method: String) {
        val bus = activeBus ?: findPlayers().firstOrNull() ?: return
        HostExec.run(
            "gdbus", "call", "--session",
            "--dest", bus,
            "--object-path", MPRIS_PATH,
            "--method", "$PLAYER_IFACE.$method",
            timeoutMs = 2000,
        )
    }

    private suspend fun findPlayers(): List<String> {
        val r = HostExec.run("busctl", "--user", "list", "--no-legend", timeoutMs = 2000)
        if (!r.ok) return emptyList()
        return r.stdout.lineSequence()
            .mapNotNull { line -> line.trim().substringBefore(' ').takeIf { it.startsWith(MPRIS_PREFIX) } }
            .toList()
    }

    private suspend fun refresh() {
        val players = findPlayers()
        if (players.isEmpty()) {
            activeBus = null
            activeTrackId = null
            activeDurationUs = 0L
            activePosUs = 0L
            if (_state.value != MediaState()) _state.value = MediaState()
            return
        }
        // Prefer a playing player; otherwise keep the current one if still present, else first.
        var pickedBus: String? = null
        var pickedPlaying = false
        var pickedPosUs = 0L
        var pickedDurUs = 0L
        var pickedTrackId: String? = null

        val ordered = buildList {
            activeBus?.let { if (it in players) add(it) }
            players.forEach { if (it !in this) add(it) }
        }
        for (bus in ordered) {
            val info = queryPlayer(bus) ?: continue
            if (info.playing) {
                pickedBus = bus
                pickedPlaying = true
                pickedPosUs = info.posUs
                pickedDurUs = info.durUs
                pickedTrackId = info.trackId
                break
            }
            if (pickedBus == null) {
                pickedBus = bus
                pickedPlaying = false
                pickedPosUs = info.posUs
                pickedDurUs = info.durUs
                pickedTrackId = info.trackId
            }
        }
        activeBus = pickedBus
        activeTrackId = pickedTrackId
        activeDurationUs = pickedDurUs
        activePosUs = pickedPosUs
        if (seekIdle()) {
            val now = System.currentTimeMillis()
            val opt = optimisticPlaying
            val effectivePlaying = if (opt != null && now < optimisticUntilMs) {
                if (pickedPlaying == opt) {
                    optimisticPlaying = null
                    pickedPlaying
                } else {
                    opt
                }
            } else {
                optimisticPlaying = null
                pickedPlaying
            }
            _state.value = MediaState(
                playing = effectivePlaying,
                positionMs = (pickedPosUs / 1000L).coerceAtLeast(0L),
                durationMs = (pickedDurUs / 1000L).coerceAtLeast(0L),
            )
        }
    }

    private data class PlayerInfo(val playing: Boolean, val posUs: Long, val durUs: Long, val trackId: String?)

    private suspend fun queryPlayer(bus: String): PlayerInfo? {
        val r = HostExec.run(
            "gdbus", "call", "--session",
            "--dest", bus,
            "--object-path", MPRIS_PATH,
            "--method", "org.freedesktop.DBus.Properties.GetAll",
            PLAYER_IFACE,
            timeoutMs = 2000,
        )
        if (!r.ok) return null
        val out = r.stdout
        val playing = STATUS_RE.find(out)?.groupValues?.get(1) == "Playing"
        val posUs = POSITION_RE.find(out)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val durUs = LENGTH_RE.find(out)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val trackId = TRACKID_RE.find(out)?.groupValues?.get(1)
        return PlayerInfo(playing, posUs, durUs, trackId)
    }

    private companion object {
        const val MPRIS_PREFIX = "org.mpris.MediaPlayer2."
        const val MPRIS_PATH = "/org/mpris/MediaPlayer2"
        const val PLAYER_IFACE = "org.mpris.MediaPlayer2.Player"
        const val OPTIMISTIC_HOLD_MS = 3000L

        val STATUS_RE = Regex("""'PlaybackStatus':\s*<'([^']+)'>""")
        val POSITION_RE = Regex("""'Position':\s*<(?:int64\s+)?(-?\d+)>""")
        val LENGTH_RE = Regex("""'mpris:length':\s*<(?:(?:u?int64)\s+)?(\d+)>""")
        val TRACKID_RE = Regex("""'mpris:trackid':\s*<objectpath\s+'([^']+)'>""")
    }
}

package dev.ryly.deck.desktop.sys

import dev.ryly.deck.desktop.sys.WinNative.Com
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

/**
 * The app Windows shows in its media controls (Spotify, a browser tab, Media Player...), through
 * WinRT's GlobalSystemMediaTransportControlsSessionManager: state, play/pause, next, previous and
 * seeking. Polled on one thread. With no media session, play/pause, next and previous are sent as
 * media keys, which some players still answer.
 */
class WinMedia : MediaBackend {
    private val _state = MutableStateFlow(MediaState())
    override val state: StateFlow<MediaState> = _state.asStateFlow()

    private val thread = Executors.newSingleThreadExecutor { Thread(it, "gsmtc").apply { isDaemon = true } }.asCoroutineDispatcher()
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    // Only touched on the media thread.
    private var manager: Com? = null
    private var retryAtMs = 0L

    /** Latest seek asked for (0..1), applied by the media thread; latest wins. */
    private val wantedSeek = AtomicReference<Float?>(null)
    @Volatile private var optimisticPlaying: Boolean? = null
    @Volatile private var optimisticUntilMs = 0L
    /** Shown while the player catches up with a seek: (position ms, until when). */
    @Volatile private var seekHold: Pair<Long, Long>? = null

    override fun start(scope: CoroutineScope) {
        if (started || WinNative.combase == null) return
        started = true
        this.scope = scope
        scope.launch(thread) {
            WinNative.combase!!.RoInitialize(RO_INIT_MULTITHREADED)
            while (isActive) {
                runCatching { applySeek(); poll() }.onFailure { System.err.println("Media: ${it.message}") }
                delay(if (_state.value.playing) POLL_MS else IDLE_POLL_MS)
            }
        }
    }

    override fun playPause() {
        val target = !_state.value.playing
        optimisticPlaying = target
        optimisticUntilMs = System.currentTimeMillis() + OPTIMISTIC_HOLD_MS
        _state.value = _state.value.copy(playing = target)
        command(TOGGLE_PLAY_PAUSE, VK_MEDIA_PLAY_PAUSE)
    }

    override fun next() = command(SKIP_NEXT, VK_MEDIA_NEXT_TRACK)

    override fun previous() = command(SKIP_PREVIOUS, VK_MEDIA_PREV_TRACK)

    override fun seek(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        val dur = _state.value.durationMs
        if (dur <= 0L) return
        wantedSeek.set(f)
        val pos = (f * dur).toLong()
        seekHold = pos to System.currentTimeMillis() + SEEK_HOLD_MS
        _state.value = _state.value.copy(positionMs = pos)
        scope.launch(thread) { runCatching { applySeek() } }
    }

    private fun command(method: Int, vk: Int) {
        scope.launch(thread) {
            val sent = runCatching {
                session()?.use { s -> s.out(method)?.also { it.release() } != null } ?: false
            }.getOrDefault(false)
            if (!sent) {
                WinNative.sendKey(vk, 0, WinNative.KEYEVENTF_EXTENDEDKEY)
                WinNative.sendKey(vk, 0, WinNative.KEYEVENTF_EXTENDEDKEY or WinNative.KEYEVENTF_KEYUP)
            }
            delay(150)
            runCatching { poll() }
        }
    }

    // --- media thread -----------------------------------------------------------------------

    private fun session(): Com? {
        val m = manager ?: run {
            // Opening it failed: try again now and then, not on every poll.
            if (System.currentTimeMillis() < retryAtMs) return null
            createManager().also { manager = it; if (it == null) retryAtMs = System.currentTimeMillis() + 30_000 }
        } ?: return null
        return m.out(GET_CURRENT_SESSION)
    }

    private fun createManager(): Com? {
        val statics = WinNative.activationFactory(MANAGER_CLASS, IID_MANAGER_STATICS) ?: return null
        return statics.use { f -> f.out(REQUEST_ASYNC)?.let { WinNative.awaitObject(it) } }
            .also { if (it == null) System.err.println("Media: can't open Windows' media controls") }
    }

    private fun applySeek() {
        val f = wantedSeek.getAndSet(null) ?: return
        session()?.use { s ->
            val (start, end) = s.out(GET_TIMELINE)?.use { t -> (t.long(TL_START) ?: 0L) to (t.long(TL_END) ?: 0L) } ?: return
            if (end <= start) return
            s.out(CHANGE_POSITION, start + (f * (end - start)).toLong())?.release()
        }
    }

    private fun poll() {
        val s = session() ?: run { publish(MediaState()); return }
        s.use {
            val status = it.out(GET_PLAYBACK_INFO)?.use { info -> info.int(PI_STATUS) } ?: 0
            var playing = status == STATUS_PLAYING
            val opt = optimisticPlaying
            if (opt != null) {
                if (opt == playing || System.currentTimeMillis() >= optimisticUntilMs) optimisticPlaying = null else playing = opt
            }
            var posMs = 0L
            var durMs = 0L
            it.out(GET_TIMELINE)?.use { t ->
                val start = t.long(TL_START) ?: 0L
                val end = t.long(TL_END) ?: 0L
                var pos = (t.long(TL_POSITION) ?: 0L) - start
                // The position is as of the last update: move it on by the time since, while playing.
                val at = t.long(TL_LAST_UPDATED) ?: 0L
                if (playing && at > 0L) pos += (WinNative.nowTicks() - at).coerceAtLeast(0L)
                if (end > start) {
                    durMs = (end - start) / TICKS_PER_MS
                    posMs = pos.coerceIn(0L, end - start) / TICKS_PER_MS
                }
            }
            seekHold?.let { (target, until) ->
                if (System.currentTimeMillis() < until && abs(posMs - target) > 2000) posMs = target else seekHold = null
            }
            publish(MediaState(playing, posMs, durMs))
        }
    }

    private fun publish(s: MediaState) {
        if (wantedSeek.get() != null) return
        if (s != _state.value) _state.value = s
    }

    private companion object {
        const val POLL_MS = 500L
        const val IDLE_POLL_MS = 1000L
        const val OPTIMISTIC_HOLD_MS = 3000L
        const val SEEK_HOLD_MS = 1500L
        const val TICKS_PER_MS = 10_000L
        const val RO_INIT_MULTITHREADED = 1

        const val MANAGER_CLASS = "Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager"
        const val IID_MANAGER_STATICS = "2050C4EE-11A0-57DE-AED7-C97C70338245"

        // Vtable indexes (IInspectable's six methods come first).
        const val REQUEST_ASYNC = 6 // ManagerStatics.RequestAsync
        const val GET_CURRENT_SESSION = 6 // Manager.GetCurrentSession
        // Session.
        const val GET_TIMELINE = 8
        const val GET_PLAYBACK_INFO = 9
        const val SKIP_NEXT = 16
        const val SKIP_PREVIOUS = 17
        const val TOGGLE_PLAY_PAUSE = 20
        const val CHANGE_POSITION = 24
        // TimelineProperties: StartTime, EndTime, MinSeekTime, MaxSeekTime, Position, LastUpdatedTime.
        const val TL_START = 6
        const val TL_END = 7
        const val TL_POSITION = 10
        const val TL_LAST_UPDATED = 11
        // PlaybackInfo: Controls, PlaybackStatus.
        const val PI_STATUS = 7
        const val STATUS_PLAYING = 4

        const val VK_MEDIA_NEXT_TRACK = 0xB0
        const val VK_MEDIA_PREV_TRACK = 0xB1
        const val VK_MEDIA_PLAY_PAUSE = 0xB3
    }
}

package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow

/**
 * OS integrations behind the deck's PC actions. Each OS gets its own implementation; [Platform]
 * picks one at startup. Every call is best effort: failures are reported, never thrown.
 */

enum class AudioDev { SINK, SOURCE }

/** Volume 0..1 (can exceed 1 when the OS volume is boosted past 100%) and mute. */
data class AudioLevel(val volume: Float, val muted: Boolean)

interface AudioBackend {
    /** Current default output and input. Null until first read, or if there is no such device. */
    val sink: StateFlow<AudioLevel?>
    val source: StateFlow<AudioLevel?>

    /** Starts watching for changes (including default device switches); runs until [scope] ends. */
    fun start(scope: CoroutineScope)

    /** Sets the default device's volume (0..1, clamped). Fast repeated calls must coalesce, latest wins. */
    fun setVolume(dev: AudioDev, volume: Float)

    fun toggleMute(dev: AudioDev)
}

interface KeyBackend {
    /** Null when ready, otherwise why keystrokes can't be sent (shown in the desktop UI). */
    val problem: StateFlow<String?>

    /** Opens the device. Safe to call again after a failure (retries), and re-checks access. */
    fun start()

    /** Asks the OS for access where it has a prompt for it (macOS adds Deck to Accessibility). */
    fun requestAccess() {}

    /**
     * [combo] uses protocol KeyNames ("ctrl+shift+m"). [press] holds modifiers then keys down,
     * [release] lets them go in reverse order, [tap] does both.
     */
    fun press(combo: String)
    fun release(combo: String)
    fun tap(combo: String)

    /** Types [text] as keystrokes, independent of held modifiers. */
    suspend fun type(text: String)

    fun close()
}

/** Active media player state (MPRIS on Linux). */
data class MediaState(val playing: Boolean = false, val positionMs: Long = 0L, val durationMs: Long = 0L) {
    val progress: Float get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

interface MediaBackend {
    val state: StateFlow<MediaState>
    /** True while a helper tool for Now Playing is missing (macOS: media-control). */
    val needsTool: StateFlow<Boolean> get() = NO_SETUP
    /** Looks for the helper tool again, after it was installed. */
    fun retry() {}
    fun start(scope: CoroutineScope)
    fun playPause()
    fun next()
    fun previous()
    /** Seeks to [fraction] (0..1) of the current track's duration. */
    fun seek(fraction: Float)
}

private val NO_SETUP: StateFlow<Boolean> = kotlinx.coroutines.flow.MutableStateFlow(false)

package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Picks the OS backends. Linux is the only one implemented; elsewhere actions do nothing. */
object Platform {
    /** "linux", "windows", "macos" or the raw os.name lowercased. */
    val os: String = System.getProperty("os.name").orEmpty().lowercase().let {
        when {
            it.startsWith("linux") -> "linux"
            it.startsWith("windows") -> "windows"
            it.startsWith("mac") -> "macos"
            else -> it
        }
    }

    fun audio(): AudioBackend = if (os == "linux") PulseAudio() else NoAudio

    fun keys(): KeyBackend = if (os == "linux") UinputKeyboard() else NoKeys(os)

    fun media(): MediaBackend = if (os == "linux") MprisMedia() else NoMedia

    private object NoAudio : AudioBackend {
        override val sink: StateFlow<AudioLevel?> = MutableStateFlow(null)
        override val source: StateFlow<AudioLevel?> = MutableStateFlow(null)
        override fun start(scope: CoroutineScope) {}
        override fun setVolume(dev: AudioDev, volume: Float) {}
        override fun toggleMute(dev: AudioDev) {}
    }

    private class NoKeys(os: String) : KeyBackend {
        override val problem: StateFlow<String?> = MutableStateFlow("Not supported on $os yet")
        override fun start() {}
        override fun press(combo: String) {}
        override fun release(combo: String) {}
        override fun tap(combo: String) {}
        override suspend fun type(text: String) {}
        override fun close() {}
    }

    private object NoMedia : MediaBackend {
        override val state: StateFlow<MediaState> = MutableStateFlow(MediaState())
        override fun start(scope: CoroutineScope) {}
        override fun playPause() {}
        override fun next() {}
        override fun previous() {}
        override fun seek(fraction: Float) {}
    }
}

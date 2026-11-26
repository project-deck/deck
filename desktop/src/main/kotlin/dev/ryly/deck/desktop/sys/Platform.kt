package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Picks the OS backends: Linux and macOS. Elsewhere actions do nothing. */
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

    fun audio(): AudioBackend = when (os) {
        "linux" -> PulseAudio()
        "macos" -> MacAudio()
        else -> NoAudio
    }

    fun keys(): KeyBackend = when (os) {
        "linux" -> UinputKeyboard()
        "macos" -> MacKeyboard()
        else -> NoKeys(os)
    }

    fun media(): MediaBackend = when (os) {
        "linux" -> MprisMedia()
        "macos" -> MacMedia()
        else -> NoMedia
    }

    /** Opens a folder or URL in the user's default app. Best effort. */
    fun open(target: String) {
        if (os == "macos") { runCatching { ProcessBuilder("open", target).start() }; return }
        // URLs try AWT first (it knows the desktop's browser); folders go straight to xdg-open.
        val viaAwt = "://" in target && runCatching {
            val d = java.awt.Desktop.getDesktop()
            if (!d.isSupported(java.awt.Desktop.Action.BROWSE)) error("unsupported")
            d.browse(java.net.URI(target))
        }.isSuccess
        if (!viaAwt) runCatching { ProcessBuilder("xdg-open", target).start() }
    }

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

package dev.ryly.deck.desktop.sys

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Picks the OS backends: Linux, macOS and Windows. Elsewhere actions do nothing. */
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
        "windows" -> WinAudio()
        else -> NoAudio
    }

    fun keys(): KeyBackend = when (os) {
        "linux" -> UinputKeyboard()
        "macos" -> MacKeyboard()
        "windows" -> WinKeyboard()
        else -> NoKeys(os)
    }

    fun media(): MediaBackend = when (os) {
        "linux" -> MprisMedia()
        "macos" -> MacMedia()
        "windows" -> WinMedia()
        else -> NoMedia
    }

    /** Opens a folder or URL in the user's default app. Best effort. */
    fun open(target: String) {
        if (os == "macos") { runCatching { ProcessBuilder("open", target).start() }; return }
        // URLs try AWT first (it knows the desktop's browser); folders go straight to xdg-open or Explorer.
        val viaAwt = "://" in target && runCatching {
            val d = java.awt.Desktop.getDesktop()
            if (!d.isSupported(java.awt.Desktop.Action.BROWSE)) error("unsupported")
            d.browse(java.net.URI(target))
        }.isSuccess
        if (!viaAwt) runCatching { ProcessBuilder(if (os == "windows") "explorer.exe" else "xdg-open", target).start() }
    }

    /**
     * How a command widget's command line runs: `sh -c`, or `cmd /c` on Windows. cmd's /s takes off
     * the quotes put around the line, so it runs exactly as typed (Java passes an argument that's
     * already quoted as it is).
     */
    fun shell(command: String): Array<String> =
        if (os == "windows") arrayOf("cmd.exe", "/d", "/s", "/c", "\"$command\"") else arrayOf("sh", "-c", command)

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

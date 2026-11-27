package dev.ryly.deck.desktop.sys

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.ptr.PointerByReference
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

/**
 * Default output and input volume through Core Audio (IAudioEndpointVolume): the volume the
 * taskbar's slider shows, on Windows' default device. Reads are in-process calls, so the devices
 * are polled a few times a second; that also picks up default device switches. Every call runs on
 * one COM thread, so a write is always applied before the next read.
 */
class WinAudio : AudioBackend {
    private inner class Dev(val kind: AudioDev) {
        val flow = if (kind == AudioDev.SINK) 0 else 1 // eRender, eCapture
        val state = MutableStateFlow<AudioLevel?>(null)
        /** Latest requested volume, taken by the audio thread; latest wins. */
        val wanted = AtomicReference<Float?>(null)
        var id: String? = null
        var volume: Com? = null
    }

    private val sinkDev = Dev(AudioDev.SINK)
    private val sourceDev = Dev(AudioDev.SOURCE)
    private fun dev(d: AudioDev) = if (d == AudioDev.SINK) sinkDev else sourceDev

    override val sink: StateFlow<AudioLevel?> = sinkDev.state.asStateFlow()
    override val source: StateFlow<AudioLevel?> = sourceDev.state.asStateFlow()

    private val thread = Executors.newSingleThreadExecutor { Thread(it, "coreaudio").apply { isDaemon = true } }.asCoroutineDispatcher()
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false
    /** IMMDeviceEnumerator, made on the audio thread. */
    private var enumerator: Com? = null

    override fun start(scope: CoroutineScope) {
        if (started || WinNative.ole32 == null) return
        started = true
        this.scope = scope
        scope.launch(thread) {
            WinNative.ole32!!.CoInitializeEx(null, COINIT_MULTITHREADED)
            while (isActive) {
                for (d in listOf(sinkDev, sourceDev)) {
                    runCatching { applyWanted(d); read(d) }.onFailure { System.err.println("Core Audio: ${it.message}"); drop(d) }
                }
                delay(POLL_MS)
            }
        }
    }

    override fun setVolume(dev: AudioDev, volume: Float) {
        val d = dev(dev)
        val v = volume.coerceIn(0f, 1f)
        d.wanted.set(v)
        d.state.value = (d.state.value ?: AudioLevel(0f, false)).copy(volume = v)
        scope.launch(thread) { runCatching { applyWanted(d) } }
    }

    override fun toggleMute(dev: AudioDev) {
        val d = dev(dev)
        d.state.value?.let { d.state.value = it.copy(muted = !it.muted) }
        scope.launch(thread) {
            runCatching {
                val v = endpoint(d) ?: return@runCatching
                val muted = v.int(GET_MUTE) ?: return@runCatching
                v.call(SET_MUTE, if (muted != 0) 0 else 1, null)
                read(d)
            }
        }
    }

    // --- audio thread ---------------------------------------------------------------------

    private fun applyWanted(d: Dev) {
        val v = d.wanted.getAndSet(null) ?: return
        endpoint(d)?.call(SET_SCALAR, v, null)
    }

    private fun read(d: Dev) {
        val v = endpoint(d) ?: run { d.state.value = null; return }
        val vol = v.float(GET_SCALAR) ?: run { drop(d); return }
        val level = AudioLevel(vol, (v.int(GET_MUTE) ?: 0) != 0)
        // A write still queued wins over what the device says, so the slider doesn't jump back.
        if (d.wanted.get() == null && level != d.state.value) d.state.value = level
    }

    /** The default device's volume control, reopened when the default device changes. Null if there's none. */
    private fun endpoint(d: Dev): Com? {
        val e = enumerator ?: createEnumerator()?.also { enumerator = it } ?: return null
        val device = e.out(GET_DEFAULT_ENDPOINT, d.flow, ROLE_CONSOLE) ?: run { drop(d); return null }
        device.use {
            val id = deviceId(it)
            if (id == d.id && d.volume != null) return d.volume
            drop(d)
            val out = PointerByReference()
            if (!WinNative.ok(it.call(ACTIVATE, IID_ENDPOINT_VOLUME, CLSCTX_ALL, null, out)) || out.value == null) return null
            d.id = id
            d.volume = Com(out.value)
            return d.volume
        }
    }

    private fun drop(d: Dev) {
        d.volume?.release()
        d.volume = null
        d.id = null
    }

    private fun deviceId(device: Com): String? {
        val out = PointerByReference()
        if (!WinNative.ok(device.call(GET_ID, out))) return null
        val p: Pointer = out.value ?: return null
        return try { p.getWideString(0) } finally { WinNative.ole32?.CoTaskMemFree(p) }
    }

    private fun createEnumerator(): Com? {
        val out = PointerByReference()
        val hr = WinNative.ole32?.CoCreateInstance(CLSID_ENUMERATOR, null, CLSCTX_ALL, IID_ENUMERATOR, out) ?: return null
        if (!WinNative.ok(hr)) { System.err.println("Core Audio: no device enumerator (0x%08x)".format(hr)); return null }
        return out.value?.let(::Com)
    }

    private companion object {
        const val POLL_MS = 250L
        const val COINIT_MULTITHREADED = 0
        const val CLSCTX_ALL = 0x17
        const val ROLE_CONSOLE = 0 // eConsole: Sound settings' default device
        val CLSID_ENUMERATOR: Memory = WinNative.guid("BCDE0395-E52F-467C-8E3D-C4579291692E")
        val IID_ENUMERATOR: Memory = WinNative.guid("A95664D2-9614-4F35-A746-DE8DB63617E6")
        val IID_ENDPOINT_VOLUME: Memory = WinNative.guid("5CDF2C82-841E-4546-9722-0CF74078229A")

        // Vtable indexes. IMMDeviceEnumerator: GetDefaultAudioEndpoint. IMMDevice: Activate, GetId.
        const val GET_DEFAULT_ENDPOINT = 4
        const val ACTIVATE = 3
        const val GET_ID = 5
        // IAudioEndpointVolume.
        const val SET_SCALAR = 7 // SetMasterVolumeLevelScalar
        const val GET_SCALAR = 9 // GetMasterVolumeLevelScalar
        const val SET_MUTE = 14
        const val GET_MUTE = 15
    }
}

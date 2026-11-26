package dev.ryly.deck.desktop.sys

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.ptr.ByteByReference
import com.sun.jna.ptr.IntByReference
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
 * Default output and input volume through CoreAudio. Reads are in-process calls (no subprocess),
 * so the devices are polled a few times a second; that also picks up default device switches.
 * Every call runs on one thread, so a write is always applied before the next read.
 *
 * Volume is the "virtual main volume" (what the menu bar slider shows), falling back to the
 * device's main or per-channel volume. Inputs without a mute control are muted by setting their
 * volume to 0 and restoring it.
 */
class MacAudio : AudioBackend {
    private inner class Dev(val kind: AudioDev) {
        val default = if (kind == AudioDev.SINK) "dOut" else "dIn "
        val scope = if (kind == AudioDev.SINK) "outp" else "inpt"
        val state = MutableStateFlow<AudioLevel?>(null)
        /** Latest requested volume, taken by the audio thread; latest wins. */
        val wanted = AtomicReference<Float?>(null)
        /** Volume to restore, while muted by volume (the device has no mute control). */
        var softMuted: Float? = null
        var device = 0
    }

    private val sinkDev = Dev(AudioDev.SINK)
    private val sourceDev = Dev(AudioDev.SOURCE)
    private fun dev(d: AudioDev) = if (d == AudioDev.SINK) sinkDev else sourceDev

    override val sink: StateFlow<AudioLevel?> = sinkDev.state.asStateFlow()
    override val source: StateFlow<AudioLevel?> = sourceDev.state.asStateFlow()

    private val ca = MacNative.coreAudio
    private val tb = MacNative.audioToolbox
    private val thread = Executors.newSingleThreadExecutor { Thread(it, "coreaudio").apply { isDaemon = true } }.asCoroutineDispatcher()
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var started = false

    override fun start(scope: CoroutineScope) {
        if (started || ca == null) return
        started = true
        this.scope = scope
        scope.launch(thread) {
            while (isActive) {
                for (d in listOf(sinkDev, sourceDev)) {
                    runCatching { applyWanted(d); read(d) }.onFailure { System.err.println("CoreAudio: ${it.message}") }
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
                val id = defaultDevice(d).takeIf { it != 0 } ?: return@runCatching
                val muted = mute(id, d.scope)
                when {
                    muted != null && setMute(id, d.scope, !muted) -> {}
                    d.softMuted != null -> { setVolumeOn(id, d.scope, d.softMuted!!); d.softMuted = null }
                    else -> { d.softMuted = volume(id, d.scope)?.takeIf { it > 0f } ?: 0.5f; setVolumeOn(id, d.scope, 0f) }
                }
                read(d)
            }
        }
    }

    // --- audio thread ---------------------------------------------------------------------

    private fun applyWanted(d: Dev) {
        val v = d.wanted.getAndSet(null) ?: return
        val id = defaultDevice(d).takeIf { it != 0 } ?: return
        d.softMuted = null
        setVolumeOn(id, d.scope, v)
    }

    private fun read(d: Dev) {
        val id = defaultDevice(d)
        if (id != d.device) { d.device = id; d.softMuted = null }
        if (id == 0) { d.state.value = null; return }
        val vol = volume(id, d.scope) ?: 1f
        // Volume raised elsewhere while muted by volume: it's not muted any more.
        if (d.softMuted != null && vol > 0f) d.softMuted = null
        val level = AudioLevel(vol, mute(id, d.scope) ?: (d.softMuted != null))
        // A write still queued wins over what the device says, so the slider doesn't jump back.
        if (d.wanted.get() == null && level != d.state.value) d.state.value = level
    }

    private fun defaultDevice(d: Dev): Int = getInt(SYSTEM_OBJECT, MacNative.address(d.default, "glob", MAIN)) ?: 0

    private fun volume(id: Int, scope: String): Float? {
        val virtual = MacNative.address("vmvc", scope, MAIN)
        if (tb != null && tb.AudioHardwareServiceHasProperty(id, virtual) != 0.toByte()) {
            val out = Memory(4)
            if (tb.AudioHardwareServiceGetPropertyData(id, virtual, 0, null, IntByReference(4), out) == 0) return out.getFloat(0)
        }
        getFloat(id, MacNative.address("volm", scope, MAIN))?.let { return it }
        val channels = listOf(1, 2).mapNotNull { getFloat(id, MacNative.address("volm", scope, it)) }
        return if (channels.isEmpty()) null else channels.average().toFloat()
    }

    private fun setVolumeOn(id: Int, scope: String, v: Float) {
        val data = Memory(4).apply { setFloat(0, v) }
        val virtual = MacNative.address("vmvc", scope, MAIN)
        if (tb != null && tb.AudioHardwareServiceHasProperty(id, virtual) != 0.toByte() && tbSettable(id, virtual)) {
            if (tb.AudioHardwareServiceSetPropertyData(id, virtual, 0, null, 4, data) == 0) return
        }
        val main = MacNative.address("volm", scope, MAIN)
        if (settable(id, main) && ca!!.AudioObjectSetPropertyData(id, main, 0, null, 4, data) == 0) return
        for (ch in listOf(1, 2)) {
            val a = MacNative.address("volm", scope, ch)
            if (settable(id, a)) ca!!.AudioObjectSetPropertyData(id, a, 0, null, 4, data)
        }
    }

    private fun mute(id: Int, scope: String): Boolean? = getInt(id, MacNative.address("mute", scope, MAIN))?.let { it != 0 }

    private fun setMute(id: Int, scope: String, on: Boolean): Boolean {
        val a = MacNative.address("mute", scope, MAIN)
        if (!settable(id, a)) return false
        return ca!!.AudioObjectSetPropertyData(id, a, 0, null, 4, Memory(4).apply { setInt(0, if (on) 1 else 0) }) == 0
    }

    private fun has(id: Int, a: Pointer) = ca!!.AudioObjectHasProperty(id, a) != 0.toByte()

    private fun settable(id: Int, a: Pointer): Boolean {
        if (!has(id, a)) return false
        val out = ByteByReference()
        return ca!!.AudioObjectIsPropertySettable(id, a, out) == 0 && out.value != 0.toByte()
    }

    private fun tbSettable(id: Int, a: Pointer): Boolean {
        val out = ByteByReference()
        return tb!!.AudioHardwareServiceIsPropertySettable(id, a, out) == 0 && out.value != 0.toByte()
    }

    private fun get4(id: Int, a: Pointer): Memory? {
        if (!has(id, a)) return null
        val out = Memory(4)
        return out.takeIf { ca!!.AudioObjectGetPropertyData(id, a, 0, null, IntByReference(4), out) == 0 }
    }

    private fun getInt(id: Int, a: Pointer): Int? = get4(id, a)?.getInt(0)
    private fun getFloat(id: Int, a: Pointer): Float? = get4(id, a)?.getFloat(0)

    private companion object {
        const val SYSTEM_OBJECT = 1 // kAudioObjectSystemObject
        const val MAIN = 0 // kAudioObjectPropertyElementMain
        const val POLL_MS = 250L
    }
}

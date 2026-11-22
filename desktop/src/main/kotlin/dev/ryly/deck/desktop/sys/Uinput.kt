package dev.ryly.deck.desktop.sys

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import dev.ryly.deck.protocol.KeyNames
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

/**
 * A virtual keyboard through /dev/uinput (needs write access: the `input` group plus a udev rule on
 * most distros). Keys go through the compositor like a real keyboard, so this works on Wayland and X11.
 *
 * All events are written from one thread, in call order, so concurrent calls never interleave and
 * callers never wait for the small delays between events.
 */
class UinputKeyboard : KeyBackend {
    private val _problem = MutableStateFlow<String?>("Not started")
    override val problem: StateFlow<String?> = _problem.asStateFlow()

    private val executor = Executors.newSingleThreadExecutor { Thread(it, "uinput").apply { isDaemon = true } }
    private val dispatcher = executor.asCoroutineDispatcher()

    // Only touched on the executor thread.
    private var fd = -1
    private val event = Memory(EVENT_SIZE * 2L)

    /** How many presses hold each key down: it goes up at 0, so overlapping holds share a key. */
    private val held = HashMap<Int, Int>()

    override fun start() {
        submit { open() }
    }

    override fun press(combo: String) {
        val codes = parse(combo) ?: return
        submit { codes.forEach { down(it); pause(STEP_MS) } }
    }

    override fun release(combo: String) {
        val codes = parse(combo) ?: return
        submit { codes.asReversed().forEach { up(it); pause(STEP_MS) } }
    }

    override fun tap(combo: String) {
        val codes = parse(combo) ?: return
        submit { tapCodes(codes) }
    }

    override suspend fun type(text: String) {
        withContext(dispatcher) {
            if (fd < 0) return@withContext
            // Let go of modifiers held by press() so they don't change what's typed, then restore them.
            // They leave the refcount while typing so typed shift/ctrl actually go down and up.
            val mods = held.filterKeys { it in MODIFIER_CODES }
            mods.keys.forEach { held.remove(it); emit(it, 0) }
            if (mods.isNotEmpty()) pause(STEP_MS)
            try {
                var i = 0
                while (i < text.length) {
                    coroutineContext.ensureActive()
                    val cp = text.codePointAt(i)
                    i += Character.charCount(cp)
                    if (cp == '\r'.code) {
                        if (i < text.length && text[i] == '\n') continue
                        typeChar('\n')
                    } else if (cp < 0x10000 && KeyMap.stroke(cp.toChar()) != null) {
                        typeChar(cp.toChar())
                    } else {
                        typeUnicode(cp)
                    }
                    pause(CHAR_MS)
                }
            } finally {
                if (fd >= 0) mods.forEach { (code, n) -> down(code); held[code] = (held[code] ?: 0) + n - 1 }
            }
        }
    }

    override fun close() {
        try {
            executor.submit { destroy() }.get()
        } catch (_: Exception) {
        }
        _problem.value = "Closed"
    }

    // --- executor thread ---

    private fun submit(block: () -> Unit) {
        try {
            executor.execute {
                try {
                    block()
                } catch (e: Throwable) {
                    _problem.value = "Virtual keyboard error: ${e.message ?: e}"
                }
            }
        } catch (_: Exception) {
            // Executor shut down; nothing to do.
        }
    }

    private fun open() {
        if (fd >= 0) return
        val c = libc ?: run {
            _problem.value = "Can't load libc for /dev/uinput: $libcError"
            return
        }
        val f = c.open("/dev/uinput", O_WRONLY or O_CLOEXEC)
        if (f < 0) {
            _problem.value = openError(Native.getLastError())
            return
        }
        val setupFailed = setup(c, f)
        if (setupFailed != null) {
            c.close(f)
            _problem.value = setupFailed
            return
        }
        fd = f
        // The compositor needs a moment to notice the new device; events before that are lost.
        pause(SETTLE_MS)
        _problem.value = null
    }

    /** Returns an error message, or null when the device was created. */
    private fun setup(c: LibC, f: Int): String? {
        fun ioctl(req: Long, arg: Int, what: String): String? =
            if (c.ioctl(f, NativeLong(req), arg.toLong()) < 0) "$what failed: ${errnoText(Native.getLastError())}" else null

        ioctl(UI_SET_EVBIT, EV_KEY, "UI_SET_EVBIT")?.let { return it }
        for (code in KeyMap.codes.values.toSortedSet()) {
            ioctl(UI_SET_KEYBIT, code, "UI_SET_KEYBIT $code")?.let { return it }
        }
        val setup = Memory(UINPUT_SETUP_SIZE.toLong()).apply { clear() }
        setup.setShort(0, BUS_VIRTUAL.toShort()) // input_id.bustype
        setup.setShort(2, 0x1209.toShort()) // vendor (pid.codes, used only to tell the device apart)
        setup.setShort(4, 0x0dec.toShort()) // product
        setup.setShort(6, 1.toShort()) // version
        val name = DEVICE_NAME.toByteArray(Charsets.US_ASCII)
        setup.write(8, name, 0, minOf(name.size, UINPUT_MAX_NAME_SIZE - 1))
        // ff_effects_max at 88 stays 0.
        if (c.ioctl(f, NativeLong(UI_DEV_SETUP), setup) < 0) {
            return "UI_DEV_SETUP failed: ${errnoText(Native.getLastError())} (kernel older than 4.5?)"
        }
        if (c.ioctl(f, NativeLong(UI_DEV_CREATE), 0L) < 0) {
            return "UI_DEV_CREATE failed: ${errnoText(Native.getLastError())}"
        }
        return null
    }

    private fun destroy() {
        if (fd < 0) return
        held.keys.toList().forEach { emit(it, 0) }
        held.clear()
        if (fd < 0) return
        libc?.let {
            it.ioctl(fd, NativeLong(UI_DEV_DESTROY), 0L)
            it.close(fd)
        }
        fd = -1
    }

    private fun tapCodes(codes: List<Int>) {
        val mods = codes.dropLast(1)
        val key = codes.last()
        mods.forEach { down(it); pause(STEP_MS) }
        down(key)
        pause(TAP_MS)
        up(key)
        mods.asReversed().forEach { pause(STEP_MS); up(it) }
    }

    private fun typeChar(c: Char) {
        val s = KeyMap.stroke(c) ?: return
        tapCodes(if (s.shift) listOf(KeyMap.KEY_LEFTSHIFT, s.code) else listOf(s.code))
    }

    /** GTK / IBus Unicode entry: ctrl+shift+u, hex digits, space. */
    private fun typeUnicode(cp: Int) {
        tapCodes(listOf(KeyMap.KEY_LEFTCTRL, KeyMap.KEY_LEFTSHIFT, KeyMap.KEY_U))
        pause(CHAR_MS)
        for (h in Integer.toHexString(cp)) {
            typeChar(h)
            pause(CHAR_MS)
        }
        typeChar(' ')
    }

    private fun down(code: Int) {
        val n = held[code] ?: 0
        held[code] = n + 1
        if (n == 0) emit(code, 1)
    }

    private fun up(code: Int) {
        val n = held[code] ?: return
        if (n > 1) held[code] = n - 1 else {
            held.remove(code)
            emit(code, 0)
        }
    }

    /** Writes one EV_KEY event and its SYN_REPORT. */
    private fun emit(code: Int, value: Int) {
        val c = libc ?: return
        if (fd < 0) return
        event.clear()
        // struct input_event (64-bit): timeval (16, left 0: the kernel stamps it), u16 type, u16 code, s32 value.
        event.setShort(16, EV_KEY.toShort())
        event.setShort(18, code.toShort())
        event.setInt(20, value)
        event.setShort(EVENT_SIZE + 16L, EV_SYN.toShort())
        event.setShort(EVENT_SIZE + 18L, SYN_REPORT.toShort())
        event.setInt(EVENT_SIZE + 20L, 0)
        val n = c.write(fd, event, NativeLong(EVENT_SIZE * 2L)).toLong()
        if (n != EVENT_SIZE * 2L) {
            val err = Native.getLastError()
            _problem.value = "Writing to /dev/uinput failed: ${errnoText(err)}"
            // The device is gone (e.g. ENODEV); let start() create a new one.
            c.close(fd)
            fd = -1
            held.clear()
        }
    }

    private fun pause(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun parse(combo: String): List<Int>? =
        KeyNames.normalize(combo)?.split('+')?.mapNotNull { KeyMap.codes[it] }?.takeIf { it.isNotEmpty() }

    private fun openError(errno: Int): String = when (errno) {
        EACCES, EPERM -> buildString {
            append("Can't open /dev/uinput (permission denied). Add a udev rule: ")
            append("KERNEL==\"uinput\", GROUP=\"input\", MODE=\"0660\", OPTIONS+=\"static_node=uinput\" ")
            append("in /etc/udev/rules.d/60-uinput.rules, add yourself to the input group, then log out and back in.")
            if (HostExec.inFlatpak) append(" The Flatpak also needs --device=all.")
        }
        ENOENT, ENODEV, ENXIO ->
            if (HostExec.inFlatpak) "Can't see /dev/uinput from the Flatpak sandbox; it needs --device=all."
            else "/dev/uinput doesn't exist. Load the module: sudo modprobe uinput (and add it to /etc/modules-load.d)."
        else -> "Can't open /dev/uinput: ${errnoText(errno)}"
    }

    private fun errnoText(errno: Int): String =
        try {
            libc?.strerror(errno)?.let { "$it (errno $errno)" } ?: "errno $errno"
        } catch (_: Throwable) {
            "errno $errno"
        }

    @Suppress("FunctionName")
    private interface LibC : Library {
        fun open(path: String, flags: Int): Int
        fun ioctl(fd: Int, request: NativeLong, arg: Long): Int
        fun ioctl(fd: Int, request: NativeLong, arg: Pointer): Int
        fun write(fd: Int, buf: Pointer, count: NativeLong): NativeLong
        fun close(fd: Int): Int
        fun strerror(errnum: Int): String
    }

    private companion object {
        var libcError: String? = null
        val libc: LibC? by lazy {
            try {
                Native.load("c", LibC::class.java)
            } catch (e: Throwable) {
                libcError = e.message ?: e.toString()
                null
            }
        }

        const val DEVICE_NAME = "Deck virtual keyboard"

        // linux/uinput.h (ioctl numbers for x86_64 / arm64 / most arches: _IOW = dir 1 << 30).
        const val UI_DEV_CREATE = 0x5501L // _IO('U', 1)
        const val UI_DEV_DESTROY = 0x5502L // _IO('U', 2)
        const val UI_DEV_SETUP = 0x405c5503L // _IOW('U', 3, struct uinput_setup) (92 bytes)
        const val UI_SET_EVBIT = 0x40045564L // _IOW('U', 100, int)
        const val UI_SET_KEYBIT = 0x40045565L // _IOW('U', 101, int)
        const val UINPUT_MAX_NAME_SIZE = 80
        const val UINPUT_SETUP_SIZE = 92 // input_id (8) + name (80) + u32 ff_effects_max

        // linux/input.h, linux/input-event-codes.h
        const val BUS_VIRTUAL = 0x06
        const val EV_SYN = 0x00
        const val EV_KEY = 0x01
        const val SYN_REPORT = 0
        const val EVENT_SIZE = 24 // struct input_event with a 64-bit timeval

        // fcntl.h / errno.h (Linux generic)
        const val O_WRONLY = 0x1
        const val O_CLOEXEC = 0x80000
        const val EPERM = 1
        const val ENOENT = 2
        const val ENXIO = 6
        const val EACCES = 13
        const val ENODEV = 19

        const val SETTLE_MS = 200L
        const val STEP_MS = 8L
        const val TAP_MS = 20L
        const val CHAR_MS = 6L

        val MODIFIER_CODES = setOf(KeyMap.KEY_LEFTCTRL, KeyMap.KEY_LEFTSHIFT, KeyMap.KEY_LEFTALT, KeyMap.KEY_LEFTMETA)
    }
}

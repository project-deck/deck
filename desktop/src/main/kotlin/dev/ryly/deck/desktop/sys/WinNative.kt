package dev.ryly.deck.desktop.sys

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary

/**
 * Windows system calls through JNA: user32 for keystrokes, the registry for start at login and the
 * taskbar theme, COM for Core Audio, and WinRT for the system media controls. Each library is null
 * when it can't be loaded (and on other systems); callers treat that as "not available".
 */
internal object WinNative {
    @Suppress("FunctionName")
    interface User32 : StdCallLibrary {
        fun SendInput(count: Int, inputs: Pointer, size: Int): Int
    }

    @Suppress("FunctionName")
    interface Ole32 : StdCallLibrary {
        fun CoInitializeEx(reserved: Pointer?, flags: Int): Int
        fun CoCreateInstance(clsid: Pointer, outer: Pointer?, context: Int, iid: Pointer, out: PointerByReference): Int
        fun CoTaskMemFree(p: Pointer?)
        fun CoUninitialize()
    }

    @Suppress("FunctionName")
    interface Combase : StdCallLibrary {
        fun RoInitialize(type: Int): Int
        fun RoGetActivationFactory(classId: Pointer, iid: Pointer, out: PointerByReference): Int
        fun WindowsCreateString(s: WString, length: Int, out: PointerByReference): Int
        fun WindowsDeleteString(s: Pointer?): Int
        fun WindowsGetStringRawBuffer(s: Pointer?, length: IntByReference?): Pointer?
    }

    @Suppress("FunctionName")
    interface Advapi32 : StdCallLibrary {
        fun RegGetValueW(key: Pointer, subKey: WString, value: WString, flags: Int, type: IntByReference?, data: Pointer?, size: IntByReference?): Int
        fun RegSetKeyValueW(key: Pointer, subKey: WString, value: WString, type: Int, data: Pointer?, size: Int): Int
        fun RegDeleteKeyValueW(key: Pointer, subKey: WString, value: WString): Int
    }

    private inline fun <reified T : StdCallLibrary> load(name: String): T? =
        if (Platform.os != "windows") null
        else runCatching { Native.load(name, T::class.java) }
            .onFailure { System.err.println("Windows: can't load $name: ${it.message}") }
            .getOrNull()

    val user32: User32? by lazy { load("user32") }
    val ole32: Ole32? by lazy { load("ole32") }
    val combase: Combase? by lazy { load("combase") }
    val advapi32: Advapi32? by lazy { load("advapi32") }

    fun ok(hr: Int) = hr >= 0

    // --- Keyboard input -----------------------------------------------------------------------

    const val KEYEVENTF_EXTENDEDKEY = 0x1
    const val KEYEVENTF_KEYUP = 0x2
    const val KEYEVENTF_UNICODE = 0x4
    const val KEYEVENTF_SCANCODE = 0x8

    // INPUT is a DWORD type and a union, the union aligned to a pointer; KEYBDINPUT is
    // WORD vk, WORD scan, DWORD flags, DWORD time, ULONG_PTR extra.
    private val INPUT_SIZE = if (Native.POINTER_SIZE == 8) 40 else 28
    private val KI = Native.POINTER_SIZE.toLong()

    /** Sends one keyboard event; false if Windows didn't take it. */
    fun sendKey(vk: Int, scan: Int, flags: Int): Boolean {
        val u = user32 ?: return false
        val m = Memory(INPUT_SIZE.toLong()).apply { clear() }
        m.setInt(0, 1) // INPUT_KEYBOARD
        m.setShort(KI, vk.toShort())
        m.setShort(KI + 2, scan.toShort())
        m.setInt(KI + 4, flags)
        return u.SendInput(1, m, INPUT_SIZE) == 1
    }

    // --- Registry -----------------------------------------------------------------------------

    /** HKEY_CURRENT_USER: (HKEY)(ULONG_PTR)(LONG)0x80000001, so sign-extended on 64-bit. */
    private val HKCU = Pointer(0x80000001.toInt().toLong())
    private const val REG_SZ = 1
    private const val RRF_RT_REG_SZ = 0x2
    private const val RRF_RT_REG_DWORD = 0x10

    fun regString(subKey: String, value: String): String? {
        val a = advapi32 ?: return null
        val size = IntByReference(0)
        if (a.RegGetValueW(HKCU, WString(subKey), WString(value), RRF_RT_REG_SZ, null, null, size) != 0 || size.value <= 0) return null
        val buf = Memory(size.value.toLong())
        if (a.RegGetValueW(HKCU, WString(subKey), WString(value), RRF_RT_REG_SZ, null, buf, size) != 0) return null
        return buf.getWideString(0)
    }

    fun regDword(subKey: String, value: String): Int? {
        val a = advapi32 ?: return null
        val buf = Memory(4)
        val size = IntByReference(4)
        return if (a.RegGetValueW(HKCU, WString(subKey), WString(value), RRF_RT_REG_DWORD, null, buf, size) == 0) buf.getInt(0) else null
    }

    fun setRegString(subKey: String, value: String, data: String): Boolean {
        val a = advapi32 ?: return false
        val bytes = (data + "\u0000").toByteArray(Charsets.UTF_16LE)
        val buf = Memory(bytes.size.toLong()).apply { write(0, bytes, 0, bytes.size) }
        return a.RegSetKeyValueW(HKCU, WString(subKey), WString(value), REG_SZ, buf, bytes.size) == 0
    }

    fun deleteRegValue(subKey: String, value: String): Boolean {
        val a = advapi32 ?: return false
        val r = a.RegDeleteKeyValueW(HKCU, WString(subKey), WString(value))
        return r == 0 || r == 2 // ERROR_FILE_NOT_FOUND: already gone
    }

    // --- COM ----------------------------------------------------------------------------------

    /** A GUID from its usual text form, as the 16 bytes COM expects. */
    fun guid(s: String): Memory {
        val h = s.replace("-", "")
        require(h.length == 32) { "Bad GUID $s" }
        return Memory(16).apply {
            setInt(0, h.substring(0, 8).toLong(16).toInt())
            setShort(4, h.substring(8, 12).toInt(16).toShort())
            setShort(6, h.substring(12, 16).toInt(16).toShort())
            for (i in 0 until 8) setByte(8L + i, h.substring(16 + i * 2, 18 + i * 2).toInt(16).toByte())
        }
    }

    /**
     * A COM interface pointer: methods are called by their index in the vtable (IUnknown's three
     * come first, then IInspectable's three on WinRT objects). Release it when done.
     */
    class Com(val p: Pointer) {
        private fun fn(index: Int): Function =
            Function.getFunction(p.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION)

        /** Calls method [index] with this object first; returns the HRESULT. */
        fun call(index: Int, vararg args: Any?): Int = fn(index).invokeInt(arrayOf(p, *args))

        /** Calls a method whose last argument is an out pointer; null if it failed or returned null. */
        fun out(index: Int, vararg args: Any?): Com? {
            val ref = PointerByReference()
            if (!ok(call(index, *args, ref))) return null
            return ref.value?.let(::Com)
        }

        fun int(index: Int): Int? = IntByReference().let { if (ok(call(index, it))) it.value else null }
        fun long(index: Int): Long? = LongByReference().let { if (ok(call(index, it))) it.value else null }
        fun float(index: Int): Float? = Memory(4).let { if (ok(call(index, it))) it.getFloat(0) else null }

        fun query(iid: Pointer): Com? = out(0, iid)

        fun release() { runCatching { fn(2).invokeInt(arrayOf(p)) } }

        /** Runs [block] with this object, then releases it. */
        inline fun <T> use(block: (Com) -> T): T = try { block(this) } finally { release() }
    }

    // --- WinRT --------------------------------------------------------------------------------

    /** The WinRT activation factory for [className], as [iid]. Needs RoInitialize on this thread. */
    fun activationFactory(className: String, iid: String): Com? {
        val rt = combase ?: return null
        val name = PointerByReference()
        if (!ok(rt.WindowsCreateString(WString(className), className.length, name))) return null
        try {
            val out = PointerByReference()
            val hr = rt.RoGetActivationFactory(name.value, guid(iid), out)
            if (!ok(hr)) { System.err.println("Windows: no factory for $className (0x%08x)".format(hr)); return null }
            return out.value?.let(::Com)
        } finally {
            rt.WindowsDeleteString(name.value)
        }
    }

    /** An HSTRING's text (and frees it). */
    fun takeHString(h: Pointer?): String? {
        val rt = combase ?: return null
        if (h == null) return ""
        try {
            val len = IntByReference()
            val buf = rt.WindowsGetStringRawBuffer(h, len) ?: return ""
            return String(buf.getCharArray(0, len.value))
        } finally {
            rt.WindowsDeleteString(h)
        }
    }

    private val IID_IASYNC_INFO = guid("00000036-0000-0000-C000-000000000046")

    /**
     * Waits for a WinRT IAsyncOperation to finish (polling, up to [timeoutMs]) and returns its
     * result as an object (GetResults with an out pointer). Releases [op].
     */
    fun awaitObject(op: Com, timeoutMs: Long = 3000): Com? {
        try {
            if (!awaitDone(op, timeoutMs)) return null
            return op.out(8) // IAsyncOperation<T>::GetResults
        } finally {
            op.release()
        }
    }

    private fun awaitDone(op: Com, timeoutMs: Long): Boolean {
        val info = op.query(IID_IASYNC_INFO) ?: return false
        try {
            val until = System.nanoTime() + timeoutMs * 1_000_000
            while (true) {
                // IAsyncInfo: Id 6, Status 7 (Started 0, Completed 1, Canceled 2, Error 3).
                when (info.int(7)) {
                    0 -> if (System.nanoTime() > until) return false else Thread.sleep(5)
                    1 -> return true
                    else -> return false
                }
            }
        } finally {
            info.release()
        }
    }

    /** 100 ns ticks since 1601, as WinRT's DateTime, for now. */
    fun nowTicks(): Long = (System.currentTimeMillis() + 11_644_473_600_000L) * 10_000L
}

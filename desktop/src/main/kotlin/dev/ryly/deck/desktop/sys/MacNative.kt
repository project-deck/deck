package dev.ryly.deck.desktop.sys

import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.ptr.ByteByReference
import com.sun.jna.ptr.IntByReference

/**
 * macOS system calls through JNA: CoreAudio for volume, CoreGraphics for posted keyboard events,
 * and the Objective-C runtime for the media keys (NSEvent). Each library is null when it can't be
 * loaded (and on other systems); callers treat that as "not available".
 */
internal object MacNative {
    @Suppress("FunctionName")
    interface CoreAudio : Library {
        fun AudioObjectHasProperty(id: Int, address: Pointer): Byte
        fun AudioObjectIsPropertySettable(id: Int, address: Pointer, settable: ByteByReference): Int
        fun AudioObjectGetPropertyData(id: Int, address: Pointer, qualifierSize: Int, qualifier: Pointer?, size: IntByReference, data: Pointer): Int
        fun AudioObjectSetPropertyData(id: Int, address: Pointer, qualifierSize: Int, qualifier: Pointer?, size: Int, data: Pointer): Int
    }

    /** AudioToolbox's AudioHardwareService: the "virtual main volume" the menu bar slider uses. */
    @Suppress("FunctionName")
    interface AudioToolbox : Library {
        fun AudioHardwareServiceHasProperty(id: Int, address: Pointer): Byte
        fun AudioHardwareServiceIsPropertySettable(id: Int, address: Pointer, settable: ByteByReference): Int
        fun AudioHardwareServiceGetPropertyData(id: Int, address: Pointer, qualifierSize: Int, qualifier: Pointer?, size: IntByReference, data: Pointer): Int
        fun AudioHardwareServiceSetPropertyData(id: Int, address: Pointer, qualifierSize: Int, qualifier: Pointer?, size: Int, data: Pointer): Int
    }

    /** C `bool` arguments and results are mapped as Byte: JNA's boolean is a 4-byte int. */
    @Suppress("FunctionName")
    interface CoreGraphics : Library {
        fun CGEventCreateKeyboardEvent(source: Pointer?, key: Short, down: Byte): Pointer?
        fun CGEventSetFlags(event: Pointer, flags: Long)
        fun CGEventKeyboardSetUnicodeString(event: Pointer, length: NativeLong, chars: ShortArray)
        fun CGEventPost(tap: Int, event: Pointer)
        fun CGPreflightPostEventAccess(): Byte
        fun CGRequestPostEventAccess(): Byte
        fun CFRelease(ref: Pointer)
    }

    @Suppress("FunctionName")
    interface ObjC : Library {
        fun objc_getClass(name: String): Pointer?
        fun sel_registerName(name: String): Pointer
        fun objc_autoreleasePoolPush(): Pointer
        fun objc_autoreleasePoolPop(pool: Pointer)
    }

    private inline fun <reified T : Library> load(name: String): T? =
        if (Platform.os != "macos") null
        else runCatching { Native.load(name, T::class.java) }
            .onFailure { System.err.println("macOS: can't load $name: ${it.message}") }
            .getOrNull()

    val coreAudio: CoreAudio? by lazy { load("CoreAudio") }
    val audioToolbox: AudioToolbox? by lazy { load("AudioToolbox") }
    val coreGraphics: CoreGraphics? by lazy { load("CoreGraphics") }
    private val objc: ObjC? by lazy { load("objc") }
    private val msgSend: Function? by lazy { runCatching { Function.getFunction("objc", "objc_msgSend") }.getOrNull() }

    /** A four-character code ('dOut') as CoreAudio's UInt32. */
    fun fourCC(s: String): Int = s.fold(0) { acc, c -> (acc shl 8) or (c.code and 0xFF) }

    /** An AudioObjectPropertyAddress: selector, scope, element. */
    fun address(selector: String, scope: String, element: Int): Memory = Memory(12).apply {
        setInt(0, fourCC(selector))
        setInt(4, fourCC(scope))
        setInt(8, element)
    }

    // --- Media keys -------------------------------------------------------------------------

    /**
     * Posts a media key (NX_KEYTYPE_*: volume, brightness, play/pause...) the way the keyboard's
     * top row does, as an NSSystemDefined event. Needs the same Accessibility access as keystrokes.
     */
    fun postMediaKey(nxKey: Int, down: Boolean): Boolean {
        val cg = coreGraphics ?: return false
        val rt = objc ?: return false
        val send = msgSend ?: return false
        val pool = rt.objc_autoreleasePoolPush()
        try {
            val cls = rt.objc_getClass("NSEvent")
                ?: run { NativeLibrary.getInstance("AppKit"); rt.objc_getClass("NSEvent") }
                ?: return false
            val state = if (down) 0xA else 0xB
            // +[NSEvent otherEventWithType:location:modifierFlags:timestamp:windowNumber:context:subtype:data1:data2:]
            // NSPoint is two doubles, passed in float registers like two double arguments.
            val event = send.invokePointer(
                arrayOf(
                    cls, rt.sel_registerName("otherEventWithType:location:modifierFlags:timestamp:windowNumber:context:subtype:data1:data2:"),
                    NS_SYSTEM_DEFINED, 0.0, 0.0, (state shl 8).toLong(), 0.0, 0L, null,
                    NX_SUBTYPE_AUX_CONTROL_BUTTONS, ((nxKey shl 16) or (state shl 8)).toLong(), -1L,
                ),
            ) ?: return false
            val cgEvent = send.invokePointer(arrayOf(event, rt.sel_registerName("CGEvent"))) ?: return false
            cg.CGEventPost(HID_EVENT_TAP, cgEvent)
            return true
        } finally {
            rt.objc_autoreleasePoolPop(pool)
        }
    }

    const val HID_EVENT_TAP = 0 // kCGHIDEventTap
    private const val NS_SYSTEM_DEFINED = 14L // NSEventTypeSystemDefined
    private const val NX_SUBTYPE_AUX_CONTROL_BUTTONS: Short = 8

    // IOKit/hidsystem/ev_keymap.h
    const val NX_KEYTYPE_SOUND_UP = 0
    const val NX_KEYTYPE_SOUND_DOWN = 1
    const val NX_KEYTYPE_BRIGHTNESS_UP = 2
    const val NX_KEYTYPE_BRIGHTNESS_DOWN = 3
    const val NX_KEYTYPE_MUTE = 7
    const val NX_KEYTYPE_PLAY = 16
    const val NX_KEYTYPE_NEXT = 17
    const val NX_KEYTYPE_PREVIOUS = 18
}

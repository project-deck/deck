package dev.ryly.deck.desktop.sys

import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.PointerByReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.DBusSigHandler
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.net.URI
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors

/**
 * The system's own folder chooser: the desktop portal on Linux (GNOME's or KDE's dialog), the
 * Finder panel on macOS, and the Explorer dialog on Windows. Falls back to Swing's when the system
 * one isn't available.
 */
object FolderPicker {
    /** The chosen folder's path, or null when cancelled. */
    suspend fun choose(title: String): String? {
        val native = runCatching {
            when (Platform.os) {
                "linux" -> runInterruptible(Dispatchers.IO) { portal(title) }
                "macos" -> withContext(Dispatchers.Swing) { mac(title) }
                // A fresh thread, so COM's single-threaded apartment the dialog needs is its own.
                "windows" -> Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { withContext(it) { windows(title) } }
                else -> throw UnsupportedOperationException()
            }
        }
        return native.getOrElse {
            System.err.println("Folder picker: using Swing's (${it.message ?: it})")
            withContext(Dispatchers.Swing) { swing(title) }
        }
    }

    /** org.freedesktop.portal.FileChooser: ask, then wait for the request's Response signal. */
    private fun portal(title: String): String? = DBusConnectionBuilder.forSessionBus().build().use { conn ->
        val token = "deck${System.nanoTime()}"
        val sender = conn.uniqueName.removePrefix(":").replace('.', '_')
        val request = "/org/freedesktop/portal/desktop/request/$sender/$token"
        val answer = CompletableFuture<PortalRequest.Response>()
        conn.addSigHandler(PortalRequest.Response::class.java, DBusSigHandler { if (it.path == request) answer.complete(it) })
        conn.getRemoteObject("org.freedesktop.portal.Desktop", "/org/freedesktop/portal/desktop", PortalFileChooser::class.java)
            .OpenFile("", title, mapOf("directory" to Variant(true), "modal" to Variant(true), "handle_token" to Variant(token)))
        val r = answer.get()
        if (r.response.toInt() != 0) return@use null // 1: cancelled, 2: closed some other way
        val uris = when (val v = r.results["uris"]?.value) {
            is List<*> -> v
            is Array<*> -> v.toList()
            else -> emptyList()
        }
        uris.firstOrNull()?.let { File(URI(it.toString())).path }
    }

    private fun mac(title: String): String? {
        System.setProperty("apple.awt.fileDialogForDirectories", "true")
        try {
            val d = FileDialog(null as Frame?, title, FileDialog.LOAD)
            d.isVisible = true
            return d.file?.let { File(d.directory, it).path }
        } finally {
            System.clearProperty("apple.awt.fileDialogForDirectories")
        }
    }

    /** IFileOpenDialog with FOS_PICKFOLDERS. Methods by vtable index ([WinNative.Com]). */
    private fun windows(title: String): String? {
        val ole = WinNative.ole32 ?: error("No ole32")
        val init = ole.CoInitializeEx(null, 2) // COINIT_APARTMENTTHREADED
        try {
            val ref = PointerByReference()
            val clsid = WinNative.guid("DC1C5A9C-E88A-4DDE-A5A1-60F82A20AEF7") // FileOpenDialog
            val iid = WinNative.guid("D57C7288-D4AD-4768-BE02-9D969532D960") // IFileOpenDialog
            check(WinNative.ok(ole.CoCreateInstance(clsid, null, 1, iid, ref))) { "No FileOpenDialog" }
            return WinNative.Com(ref.value).use { d ->
                d.call(9, (d.int(10) ?: 0) or 0x20 or 0x40) // SetOptions(GetOptions | PICKFOLDERS | FORCEFILESYSTEM)
                d.call(17, WString(title)) // SetTitle
                val shown = d.call(3, null as Pointer?) // Show, with no owner window
                if (shown == 0x800704C7L.toInt()) return null // ERROR_CANCELLED
                check(WinNative.ok(shown)) { "Show failed" }
                d.out(20)?.use { item -> // GetResult: an IShellItem
                    val path = PointerByReference()
                    check(WinNative.ok(item.call(5, 0x80058000L.toInt(), path))) // GetDisplayName(SIGDN_FILESYSPATH)
                    path.value.getWideString(0).also { ole.CoTaskMemFree(path.value) }
                }
            }
        } finally {
            if (WinNative.ok(init)) ole.CoUninitialize()
        }
    }

    private fun swing(title: String): String? {
        val chooser = javax.swing.JFileChooser(File(System.getProperty("user.home"))).apply {
            fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
            dialogTitle = title
        }
        return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile?.path else null
    }
}

@DBusInterfaceName("org.freedesktop.portal.FileChooser")
@JvmSuppressWildcards
interface PortalFileChooser : DBusInterface {
    fun OpenFile(parentWindow: String, title: String, options: Map<String, Variant<*>>): DBusPath
}

@DBusInterfaceName("org.freedesktop.portal.Request")
interface PortalRequest : DBusInterface {
    @JvmSuppressWildcards
    class Response(path: String, val response: UInt32, val results: Map<String, Variant<*>>) : DBusSignal(path, response, results)
}

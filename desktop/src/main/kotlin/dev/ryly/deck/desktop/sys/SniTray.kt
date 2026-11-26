@file:Suppress("FunctionName", "unused")

package dev.ryly.deck.desktop.sys

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import dev.ryly.deck.desktop.link.Paths
import java.io.File
import javax.swing.SwingUtilities

/**
 * A native tray icon: a StatusNotifierItem with a com.canonical.dbusmenu menu on the session bus,
 * so the shell draws the menu itself (GNOME's AppIndicator extension, KDE, ...). AWT's XEmbed
 * tray menu is a Swing popup that doesn't look or behave like the system's.
 *
 * The icon is the monochrome tray glyph as a symbolic icon, which the shell recolors to match the
 * panel ([AppIcon.traySymbolicSvg]). Shells that can't load it by name fall back to the pixmaps,
 * the glyph on a green or red square.
 *
 * Menu clicks and activation run on the Swing thread (Compose's main thread).
 */
class SniTray private constructor(
    private val conn: DBusConnection,
    private val items: List<NativeTray.Item>,
    private val onActivate: () -> Unit,
    private val iconDir: File?,
) : NativeTray {
    @Volatile private var connected = false
    private val item = ItemObj()
    private val menu = MenuObj()

    override var isConnected: Boolean
        get() = connected
        set(v) {
            if (v == connected) return
            connected = v
            runCatching {
                conn.sendMessage(StatusNotifierItem.NewIcon(ITEM_PATH))
                conn.sendMessage(StatusNotifierItem.NewToolTip(ITEM_PATH))
            }
        }

    override fun close() { runCatching { conn.close() } }

    companion object {
        private const val ITEM_PATH = "/StatusNotifierItem"
        private const val MENU_PATH = "/MenuBar"
        private const val SNI = "org.kde.StatusNotifierItem"
        private const val MENU = "com.canonical.dbusmenu"

        /** Registers with the shell's StatusNotifierWatcher; null when there is none (fall back to AWT). */
        fun create(items: List<NativeTray.Item>, onActivate: () -> Unit): SniTray? = runCatching {
            val conn = DBusConnectionBuilder.forSessionBus().build()
            try {
                val tray = SniTray(conn, items, onActivate, writeIcons())
                val name = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
                conn.requestBusName(name)
                conn.exportObject(ITEM_PATH, tray.item)
                conn.exportObject(MENU_PATH, tray.menu)
                conn.getRemoteObject("org.kde.StatusNotifierWatcher", "/StatusNotifierWatcher", StatusNotifierWatcher::class.java)
                    .RegisterStatusNotifierItem(name)
                tray
            } catch (e: Throwable) {
                runCatching { conn.close() }
                throw e
            }
        }.onFailure { System.err.println("Tray: no StatusNotifierWatcher (${it.message}); using the AWT tray") }.getOrNull()

        private fun iconName(connected: Boolean) = "dev.ryly.deck-tray-${if (connected) "connected" else "disconnected"}-symbolic"

        /**
         * Writes the symbolic icons where the shell can read them: in the settings folder (a host
         * path even in the Flatpak), both as a theme (hicolor/scalable/status) and unthemed at the
         * top, since shells search IconThemePath either way. Null if they can't be written.
         */
        private fun writeIcons(): File? = runCatching {
            val dir = File(Paths.dir, "tray-icons")
            val themed = File(dir, "hicolor/scalable/status").apply { mkdirs() }
            for (connected in listOf(true, false)) {
                val svg = AppIcon.traySymbolicSvg(connected)
                for (d in listOf(dir, themed)) {
                    val f = File(d, iconName(connected) + ".svg")
                    if (!f.isFile || f.readText() != svg) f.writeText(svg)
                }
            }
            dir
        }.onFailure { System.err.println("Tray: can't write the icons (${it.message}); using pixmaps") }.getOrNull()

        private fun pixmaps(connected: Boolean) = listOf(22, 32, 48, 64).map { size ->
            val img = AppIcon.tray(size, connected)
            val bytes = ByteArray(size * size * 4)
            var i = 0
            for (y in 0 until size) for (x in 0 until size) {
                val argb = img.getRGB(x, y) // network byte order ARGB
                bytes[i++] = (argb ushr 24).toByte(); bytes[i++] = (argb ushr 16).toByte()
                bytes[i++] = (argb ushr 8).toByte(); bytes[i++] = argb.toByte()
            }
            Pixmap(size, size, bytes)
        }
    }

    // --- StatusNotifierItem ------------------------------------------------------------------

    private inner class ItemObj : StatusNotifierItem, Properties {
        override fun getObjectPath() = ITEM_PATH
        override fun Activate(x: Int, y: Int) = SwingUtilities.invokeLater(onActivate)
        override fun SecondaryActivate(x: Int, y: Int) = SwingUtilities.invokeLater(onActivate)
        override fun ContextMenu(x: Int, y: Int) {}
        override fun Scroll(delta: Int, orientation: String) {}

        private fun props(): Map<String, Variant<*>> {
            val title = if (connected) "Deck: connected" else "Deck: not connected"
            return mapOf(
                "Category" to Variant("ApplicationStatus"),
                "Id" to Variant("dev.ryly.deck"),
                "Title" to Variant("Deck"),
                "Status" to Variant("Active"),
                "IconName" to Variant(if (iconDir != null) iconName(connected) else ""),
                "IconThemePath" to Variant(iconDir?.path ?: ""),
                "IconPixmap" to Variant(pixmaps(connected), "a(iiay)"),
                "ToolTip" to Variant(ToolTip("", emptyList(), title, ""), "(sa(iiay)ss)"),
                "ItemIsMenu" to Variant(false),
                "Menu" to Variant(DBusPath(MENU_PATH)),
            )
        }

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, prop: String): A = props()[prop] as A
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == SNI) props() else emptyMap()
        override fun <A : Any?> Set(iface: String, prop: String, value: A) {}
    }

    // --- dbusmenu (list results are arrays: dbus-java introspects some return types by raw class) ----------------------------------------------------------------------------

    private inner class MenuObj : DbusMenu, Properties {
        override fun getObjectPath() = MENU_PATH

        private fun itemProps(id: Int): Map<String, Variant<*>> = when (id) {
            0 -> mapOf("children-display" to Variant("submenu"))
            else -> items.getOrNull(id - 1)?.label
                ?.let { mapOf("label" to Variant(it), "enabled" to Variant(true), "visible" to Variant(true)) }
                ?: mapOf("type" to Variant("separator"), "visible" to Variant(true))
        }

        private fun layout(id: Int): MenuLayout = MenuLayout(
            id, itemProps(id),
            if (id == 0) items.indices.map { Variant(layout(it + 1), "(ia{sv}av)") } else emptyList(),
        )

        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>) =
            Reply2(UInt32(1), layout(if (parentId in 0..items.size) parentId else 0))

        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): Array<ItemProps> =
            (ids.ifEmpty { (0..items.size).toList() }).filter { it in 0..items.size }.map { ItemProps(it, itemProps(it)) }.toTypedArray()

        override fun GetProperty(id: Int, name: String): Variant<*> = itemProps(id)[name] ?: Variant("")

        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            if (eventId == "clicked") items.getOrNull(id - 1)?.let { SwingUtilities.invokeLater(it.onClick) }
        }

        override fun EventGroup(events: List<MenuEvent>): IntArray {
            events.forEach { Event(it.id, it.eventId, it.data, it.timestamp) }
            return IntArray(0)
        }

        override fun AboutToShow(id: Int) = false
        override fun AboutToShowGroup(ids: List<Int>) = Reply2(IntArray(0), IntArray(0))

        private fun props(): Map<String, Variant<*>> = mapOf(
            "Version" to Variant(UInt32(3)),
            "TextDirection" to Variant("ltr"),
            "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as"),
        )

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, prop: String): A = props()[prop] as A
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == MENU) props() else emptyMap()
        override fun <A : Any?> Set(iface: String, prop: String, value: A) {}
    }
}

// --- D-Bus types -------------------------------------------------------------------------------

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

@DBusInterfaceName("org.kde.StatusNotifierItem")
interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)

    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
}

@JvmSuppressWildcards
@DBusInterfaceName("com.canonical.dbusmenu")
interface DbusMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): Reply2<UInt32, MenuLayout>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): Array<ItemProps>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun EventGroup(events: List<MenuEvent>): IntArray
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): Reply2<IntArray, IntArray>
}

class Pixmap(
    @field:Position(0) @JvmField val width: Int,
    @field:Position(1) @JvmField val height: Int,
    @field:Position(2) @JvmField val data: ByteArray,
) : Struct()

@JvmSuppressWildcards
class ToolTip(
    @field:Position(0) @JvmField val iconName: String,
    @field:Position(1) @JvmField val pixmaps: List<Pixmap>,
    @field:Position(2) @JvmField val title: String,
    @field:Position(3) @JvmField val text: String,
) : Struct()

@JvmSuppressWildcards
class MenuLayout(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val props: Map<String, Variant<*>>,
    @field:Position(2) @JvmField val children: List<Variant<*>>,
) : Struct()

@JvmSuppressWildcards
class ItemProps(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val props: Map<String, Variant<*>>,
) : Struct()

class MenuEvent(
    @field:Position(0) @JvmField val id: Int,
    @field:Position(1) @JvmField val eventId: String,
    @field:Position(2) @JvmField val data: Variant<*>,
    @field:Position(3) @JvmField val timestamp: UInt32,
) : Struct()

/** Two out values. dbus-java reads a reply's types from the Tuple's type arguments. */
class Reply2<A, B>(
    @field:Position(0) @JvmField val a: A,
    @field:Position(1) @JvmField val b: B,
) : Tuple()

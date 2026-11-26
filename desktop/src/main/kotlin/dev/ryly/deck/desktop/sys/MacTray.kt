package dev.ryly.deck.desktop.sys

import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.image.BaseMultiResolutionImage

/**
 * The menu bar icon on macOS: the monochrome tray glyph as a template image, so macOS colors it
 * like its own icons (light or dark menu bar, highlighted while the menu is open). The menu is a
 * native NSMenu. Create and use it on the Swing thread.
 */
class MacTray private constructor(private val icon: TrayIcon) : NativeTray {
    private var connected = false

    override var isConnected: Boolean
        get() = connected
        set(v) {
            if (v == connected) return
            connected = v
            icon.image = image(v)
            icon.toolTip = tooltip(v)
        }

    override fun close() { runCatching { SystemTray.getSystemTray().remove(icon) } }

    companion object {
        /** Menu bar icons are drawn in an 18 pt square; the glyph is 14 pt of it. */
        private const val SIZE = 18
        private const val GLYPH = 14.0

        fun create(items: List<NativeTray.Item>, onActivate: () -> Unit): MacTray? = runCatching {
            if (!SystemTray.isSupported()) return null
            // Read once, when the first TrayIcon is made (sun.lwawt.macosx.CTrayIcon).
            System.setProperty("apple.awt.enableTemplateImages", "true")
            val menu = PopupMenu()
            for (item in items) {
                if (item.label == null) menu.addSeparator()
                else menu.add(MenuItem(item.label).apply { addActionListener { item.onClick() } })
            }
            val icon = TrayIcon(image(false), tooltip(false), menu).apply {
                isImageAutoSize = false
                addActionListener { onActivate() }
            }
            SystemTray.getSystemTray().add(icon)
            MacTray(icon)
        }.onFailure { System.err.println("Tray: ${it.message}") }.getOrNull()

        /** 1x and 2x (Retina): macOS picks the one for the display. */
        private fun image(connected: Boolean) = BaseMultiResolutionImage(
            AppIcon.trayMono(SIZE, GLYPH, connected),
            AppIcon.trayMono(SIZE * 2, GLYPH * 2, connected),
        )

        private fun tooltip(connected: Boolean) = if (connected) "Deck: connected" else "Deck: not connected"
    }
}

/** A tray icon drawn by the system (SniTray on Linux, MacTray on macOS), not Compose's AWT tray. */
interface NativeTray {
    /** A menu entry; [label] null makes a separator. */
    class Item(val label: String?, val onClick: () -> Unit = {})

    var isConnected: Boolean
    fun close()
}

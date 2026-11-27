package dev.ryly.deck.desktop.sys

import java.awt.Color
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.image.BaseMultiResolutionImage
import javax.swing.Timer

/**
 * The tray icon on Windows: the monochrome tray glyph, white on a dark taskbar and black on a
 * light one (Windows doesn't recolor tray icons itself), following the setting when it changes.
 * A click opens Deck; the menu is Windows' own. Create and use it on the Swing thread.
 */
class WinTray private constructor(private val icon: TrayIcon) : NativeTray {
    private var connected = false
    private var light = lightTaskbar()
    // The taskbar theme has no event AWT passes on: check it now and then.
    private val themeWatch = Timer(3000) {
        val now = lightTaskbar()
        if (now != light) { light = now; icon.image = image(connected, light) }
    }.apply { start() }

    init {
        icon.image = image(connected, light)
    }

    override var isConnected: Boolean
        get() = connected
        set(v) {
            if (v == connected) return
            connected = v
            icon.image = image(v, light)
            icon.toolTip = tooltip(v)
        }

    override fun close() {
        themeWatch.stop()
        runCatching { SystemTray.getSystemTray().remove(icon) }
    }

    companion object {
        fun create(items: List<NativeTray.Item>, onActivate: () -> Unit): WinTray? = runCatching {
            if (!SystemTray.isSupported()) return null
            val menu = PopupMenu()
            for (item in items) {
                if (item.label == null) menu.addSeparator()
                else menu.add(MenuItem(item.label).apply { addActionListener { item.onClick() } })
            }
            val icon = TrayIcon(image(false, lightTaskbar()), tooltip(false), menu).apply {
                isImageAutoSize = true
                // A left click opens Deck, as most Windows tray icons do (AWT's action is a double click).
                addMouseListener(object : MouseAdapter() {
                    override fun mouseClicked(e: MouseEvent) { if (e.button == MouseEvent.BUTTON1) onActivate() }
                })
            }
            SystemTray.getSystemTray().add(icon)
            WinTray(icon)
        }.onFailure { System.err.println("Tray: ${it.message}") }.getOrNull()

        /** Windows' "Choose your default Windows mode": light puts dark icons on the taskbar. */
        private fun lightTaskbar(): Boolean =
            WinNative.regDword("Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize", "SystemUsesLightTheme") == 1

        /** The tray is 16 px at 100% scale; one image per common scale, and Windows picks. */
        private fun image(connected: Boolean, light: Boolean): BaseMultiResolutionImage {
            val color = if (light) Color(0x1A, 0x1A, 0x1A) else Color.WHITE
            val sizes = listOf(16, 20, 24, 32, 40, 48)
            return BaseMultiResolutionImage(*sizes.map { AppIcon.trayMono(it, it * 14.0 / 16, connected, color) }.toTypedArray())
        }

        private fun tooltip(connected: Boolean) = if (connected) "Deck: connected" else "Deck: not connected"
    }
}

package dev.ryly.deck.desktop.sys

import java.io.File

/**
 * Starting Deck at login, hidden in the tray or menu bar. Writes the same things as
 * `./deck install desktop` (scripts/deck/Deck.java): a LaunchAgent on macOS, an XDG autostart entry
 * on Linux, a Run value in the registry on Windows. Points at the installed app when there is one,
 * otherwise at the running launcher.
 */
object Autostart {
    private const val LABEL = "dev.ryly.deck.desktop"
    private val home = System.getProperty("user.home")

    private fun xdg(variable: String, fallback: String): File =
        System.getenv(variable)?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, fallback)

    private val macAgent = File(home, "Library/LaunchAgents/$LABEL.plist")
    private val macInstalled = File(home, "Applications/Deck.app")
    private val linuxEntry = File(xdg("XDG_CONFIG_HOME", ".config"), "autostart/$LABEL.desktop")
    private val linuxInstalled = File(xdg("XDG_DATA_HOME", ".local/share"), "deck-desktop/Deck/bin/Deck")
    private val linuxIcon = File(xdg("XDG_DATA_HOME", ".local/share"), "icons/hicolor/scalable/apps/dev.ryly.deck.svg")
    private val winInstalled = File(System.getenv("LOCALAPPDATA") ?: "$home/AppData/Local", "Programs/Deck/Deck.exe")
    /** HKCU's Run key: Task Manager's Startup apps lists it, and can turn it off. */
    private const val WIN_RUN = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
    private const val WIN_VALUE = "Deck"

    /** The running launcher: jpackage sets this. Null when run from Gradle or an IDE. */
    private val launcher: File? = System.getProperty("jpackage.app-path")?.let(::File)?.takeIf { it.exists() }

    /** What to start at login: Deck.app on macOS, the launcher binary on Linux and Windows. */
    private val target: File?
        get() = when (Platform.os) {
            "macos" -> macInstalled.takeIf { it.exists() }
                // .../Deck.app/Contents/MacOS/Deck
                ?: launcher?.parentFile?.parentFile?.parentFile?.takeIf { it.name.endsWith(".app") }
            "linux" -> if (HostExec.inFlatpak) null else linuxInstalled.takeIf { it.exists() } ?: launcher
            "windows" -> winInstalled.takeIf { it.exists() } ?: launcher
            else -> null
        }

    /** Whether this build can start at login (an installed or packaged app). */
    val available: Boolean get() = target != null

    val enabled: Boolean
        get() = when (Platform.os) {
            "macos" -> macAgent.exists()
            "linux" -> linuxEntry.exists()
            "windows" -> WinNative.regString(WIN_RUN, WIN_VALUE) != null
            else -> false
        }

    /** Turns starting at login on or off. Returns false if it couldn't. */
    fun set(on: Boolean): Boolean = runCatching {
        when (Platform.os) {
            "macos" -> if (on) writeMac(target ?: return false) else macAgent.delete()
            "linux" -> if (on) writeLinux(target ?: return false) else linuxEntry.delete()
            "windows" -> if (on) WinNative.setRegString(WIN_RUN, WIN_VALUE, "\"${(target ?: return false).path}\" --hidden")
                else WinNative.deleteRegValue(WIN_RUN, WIN_VALUE)
            else -> return false
        }
        enabled == on
    }.getOrDefault(false)

    // Started through `open`, so macOS sees Deck.app itself (its own Accessibility entry).
    private fun writeMac(app: File) {
        macAgent.parentFile.mkdirs()
        macAgent.writeText(
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
            <plist version="1.0">
            <dict>
                <key>Label</key>
                <string>$LABEL</string>
                <key>ProgramArguments</key>
                <array>
                    <string>/usr/bin/open</string>
                    <string>-a</string>
                    <string>${xml(app.path)}</string>
                    <string>--args</string>
                    <string>--hidden</string>
                </array>
                <key>RunAtLoad</key>
                <true/>
            </dict>
            </plist>
            """.trimIndent() + "\n",
        )
    }

    private fun writeLinux(bin: File) {
        linuxEntry.parentFile.mkdirs()
        linuxEntry.writeText(
            """
            [Desktop Entry]
            Type=Application
            Name=Deck
            Comment=Desktop companion for the Deck macro pad
            Exec=${exec(bin.path)} --hidden
            Icon=${if (linuxIcon.exists()) linuxIcon.path else "dev.ryly.deck"}
            Categories=Utility;
            StartupWMClass=dev-ryly-deck-desktop-MainKt
            X-GNOME-Autostart-enabled=true
            """.trimIndent() + "\n",
        )
    }

    private fun xml(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Quotes a path for a desktop entry's Exec line when it needs it. */
    private fun exec(path: String) =
        if (path.none { it == ' ' || it == '"' || it == '\\' }) path
        else "\"" + path.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

package dev.ryly.deck.desktop.link

import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.protocol.DEFAULT_PORT
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.util.UUID

/** A deck that finished pairing. Only a hash of its token is kept. */
@Serializable
data class PairedDeck(val id: String, val name: String, val tokenHash: String, val pairedAt: Long)

@Serializable
data class DesktopConfig(
    val pcId: String = UUID.randomUUID().toString(),
    val name: String = defaultName(),
    val port: Int = DEFAULT_PORT,
    val decks: List<PairedDeck> = emptyList(),
    val commands: List<CommandDto> = emptyList(),
    /** Off = command widgets do nothing (a kill switch for running shell commands from the deck). */
    val allowCommands: Boolean = true,
    /** Keep `adb reverse` set up for decks plugged in over USB. */
    val adbReverse: Boolean = true,
    /** OBS Studio (obs-websocket), for OBS widgets. */
    val obs: ObsConfig = ObsConfig(),
    /** AI usage from a CLIProxyAPI hub, for AI usage widgets. */
    val ai: AiConfig = AiConfig(),
    /** The first-start wizard is done (or was skipped because a deck was already paired). */
    val onboarded: Boolean = false,
)

private fun defaultName(): String =
    runCatching { InetAddress.getLocalHost().hostName.substringBefore('.') }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }
        ?: System.getenv("HOSTNAME")?.takeIf { it.isNotBlank() }
        ?: "Desktop"

fun sha256Hex(s: String): String = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

/**
 * `$XDG_CONFIG_HOME/deck-desktop` (Flatpak maps this into the sandbox), on macOS
 * `~/Library/Application Support/deck-desktop`, on Windows `%LOCALAPPDATA%\deck-desktop` (local,
 * not roaming: the pairing and certificate belong to this PC).
 */
object Paths {
    val dir: File by lazy {
        val home = System.getProperty("user.home")
        val base = when (Platform.os) {
            "macos" -> "$home/Library/Application Support"
            "windows" -> System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() } ?: "$home/AppData/Local"
            else -> System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.config"
        }
        File(base, "deck-desktop").apply { mkdirs(); restrict(this, dir = true) }
    }

    fun restrict(f: File, dir: Boolean = false) {
        runCatching { Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString(if (dir) "rwx------" else "rw-------")) }
    }
}

object ConfigStore {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val file get() = File(Paths.dir, "config.json")

    fun load(): DesktopConfig {
        val f = file
        if (!f.exists()) return DesktopConfig().also(::save)
        return runCatching { json.decodeFromString(DesktopConfig.serializer(), f.readText()) }.getOrElse {
            // Unreadable: keep a copy (paired decks, commands) before starting over.
            runCatching { Files.copy(f.toPath(), File(Paths.dir, "config.json.broken").toPath(), StandardCopyOption.REPLACE_EXISTING) }
            DesktopConfig().also(::save)
        }
    }

    /** Atomic: written next to the target, then moved over it. */
    @Synchronized
    fun save(c: DesktopConfig) {
        val tmp = File(Paths.dir, "config.json.tmp")
        tmp.writeText(json.encodeToString(DesktopConfig.serializer(), c))
        Paths.restrict(tmp)
        Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}

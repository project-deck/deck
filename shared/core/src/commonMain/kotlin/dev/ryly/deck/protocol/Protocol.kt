package dev.ryly.deck.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.HaStatus
import dev.ryly.deck.web.InstalledPlugin
import dev.ryly.deck.web.PluginDto
import dev.ryly.deck.web.ViewState
import kotlinx.serialization.json.Json

/**
 * Wire protocol between the deck (Android, WebSocket client) and a desktop companion (server).
 *
 * The deck owns the layout: it sends [DeckMsg.Layout] snapshots, and desktops ask for changes with
 * [PcMsg.Edit]. Desktops own their actions (audio, commands, keystrokes): the deck sends
 * [DeckMsg.Invoke] and desktops push live [PcMsg.State] back. Every frame is one JSON object with a
 * "t" type field; unknown fields are ignored so either side can add fields without breaking the other.
 */
const val PROTOCOL_VERSION = 1

/** TCP port the desktop listens on (TLS WebSocket at [WS_PATH]). Also used for `adb reverse`. */
const val DEFAULT_PORT = 47811
const val WS_PATH = "/deck"

/**
 * The desktop relays requests to its installed plugins at RELAY_PATH/<plugin>/<path> (HTTP) and
 * RELAY_WS_PATH/<plugin>/<path> (WebSocket) on the same TLS port, for paired decks only: they send
 * their id and pairing token in these headers.
 */
const val RELAY_PATH = "/p"
const val RELAY_WS_PATH = "/pws"
const val RELAY_DECK_HEADER = "X-Deck-Id"
const val RELAY_TOKEN_HEADER = "X-Deck-Token"

/** mDNS / DNS-SD service type (Android NsdManager form; JmDNS appends ".local."). */
const val MDNS_TYPE = "_deck._tcp"

val DeckJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = false
    explicitNulls = false
    classDiscriminator = "t"
}

// --- deck -> desktop ---------------------------------------------------------------------------

@Serializable
sealed interface DeckMsg {
    /**
     * First frame. With a [token] from an earlier pairing the desktop answers [PcMsg.Welcome];
     * without one (or with a stale one) it starts pairing and answers [PcMsg.PairPending].
     */
    @Serializable @SerialName("hello")
    data class Hello(
        val deviceId: String,
        val name: String,
        val version: Int = PROTOCOL_VERSION,
        val token: String? = null,
        /** Random per attempt; mixed into the pairing code. */
        val nonce: String? = null,
    ) : DeckMsg

    /** Facts about the deck (screen size, system color, clock). Sent after Welcome and when they change. */
    @Serializable @SerialName("info")
    data class Info(val info: DeckInfo) : DeckMsg

    /** The whole layout, sent after Info and again on every change. */
    @Serializable @SerialName("layout")
    data class Layout(
        val layout: LayoutDto,
        /** Colors pages inherit when their own look is null. */
        val home: LookDto,
        /** Page the deck is showing. */
        val page: Int = 0,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
    ) : DeckMsg

    /**
     * Whether the deck's widgets are live: Deck mode is on screen or was a minute ago, or a
     * desktop's window is open. Desktops send meter levels only to a live deck. Older decks never
     * send it, so a desktop treats them as live.
     */
    @Serializable @SerialName("active")
    data class Active(val on: Boolean = true) : DeckMsg

    /** The deck's own live state, so editors draw its widgets exactly as the deck shows them. Sent on change. */
    @Serializable @SerialName("live")
    data class Live(val live: DeckLive) : DeckMsg

    /** Runs an action on the desktop. [event] separates press and release for hold-to-press. */
    @Serializable @SerialName("invoke")
    data class Invoke(
        val id: Long,
        val action: String,
        val params: Map<String, String> = emptyMap(),
        val event: Event = Event.PRESS,
        /** For [Event.VALUE]: 0..1. */
        val value: Float? = null,
    ) : DeckMsg

    /** Adds or replaces a command stored on the desktop. */
    @Serializable @SerialName("cmd.save")
    data class SaveCommand(val command: CommandDto) : DeckMsg

    @Serializable @SerialName("cmd.delete")
    data class DeleteCommand(val id: String) : DeckMsg

    /** What every web widget shows now, by widget id (sent whole on change). */
    @Serializable @SerialName("web")
    data class Web(
        val states: Map<Long, ViewState> = emptyMap(),
        val offline: Set<Long> = emptySet(),
        /** What was wrong with each widget's last answer (fields left out, an error). */
        val problems: Map<Long, List<String>> = emptyMap(),
    ) : DeckMsg

    /** A picture widget's image as a small JPEG (base64) for the editor's preview; null = none. */
    @Serializable @SerialName("image")
    data class Image(val id: Long, val data: String? = null) : DeckMsg

    /** The plugins added on the deck, with their manifests. */
    @Serializable @SerialName("plugins")
    data class Plugins(val plugins: List<PluginDto> = emptyList()) : DeckMsg

    /** Names of the secrets stored on the deck (never their values). */
    @Serializable @SerialName("secrets")
    data class Secrets(val names: List<String> = emptyList()) : DeckMsg

    /** The deck's Home Assistant connection. */
    @Serializable @SerialName("ha")
    data class Ha(val status: HaStatus = HaStatus()) : DeckMsg

    /** Home Assistant's entities, answering [PcMsg.HaListEntities] ([error] if they couldn't be fetched). Hidden and config entities are left out. */
    @Serializable @SerialName("ha.entities")
    data class HaEntities(val entities: List<HaEntity> = emptyList(), val error: String? = null, val instanceId: String? = null) : DeckMsg

    /**
     * Asks the desktop to come to the front and walk the user through setting up [id] ([SetupNeed.id]),
     * or show installed plugin <x>'s page for "[PLUGIN_SETUP_PREFIX]<x>".
     */
    @Serializable @SerialName("setup.open")
    data class OpenSetup(val id: String) : DeckMsg
}

@Serializable
enum class Event {
    /** A tap, or the start of a hold. */
    @SerialName("press") PRESS,
    @SerialName("release") RELEASE,
    @SerialName("value") VALUE,
}

// --- desktop -> deck ---------------------------------------------------------------------------

@Serializable
sealed interface PcMsg {
    /** Pairing started: both sides now show [pairingCode] and the user confirms on the desktop. */
    @Serializable @SerialName("pair.pending")
    data class PairPending(val nonce: String, val pcId: String, val name: String) : PcMsg

    /** The user accepted; keep [token] and send it in every later Hello. Welcome follows. */
    @Serializable @SerialName("pair.ok")
    data class Paired(val token: String) : PcMsg

    /**
     * Pairing refused, timed out, or the token is no longer valid. The socket closes after this.
     * [unpaired]: the user unpaired this deck on the desktop, so the deck forgets it. Older
     * desktops don't send it; their reason starts with "Unpaired".
     */
    @Serializable @SerialName("denied")
    data class Denied(val reason: String, val unpaired: Boolean = false) : PcMsg

    @Serializable @SerialName("welcome")
    data class Welcome(
        val pcId: String,
        val name: String,
        val os: String,
        val version: Int = PROTOCOL_VERSION,
        val actions: List<ActionSpec> = emptyList(),
        val commands: List<CommandDto> = emptyList(),
    ) : PcMsg

    @Serializable @SerialName("commands")
    data class Commands(val commands: List<CommandDto>) : PcMsg

    /** Live state for a key such as [StateKeys.SINK]: a 0..1 [value], an [on] flag, and optional [extra] (e.g. duration ms). */
    @Serializable @SerialName("state")
    data class State(val key: String, val value: Float? = null, val on: Boolean? = null, val extra: Long? = null) : PcMsg

    /**
     * The desktop's window is open (or closed), so the deck keeps its widgets live for the editor
     * even when Deck mode isn't on screen. Older desktops never send it.
     */
    @Serializable @SerialName("watching")
    data class Watching(val on: Boolean = false) : PcMsg

    /** Outcome of an [DeckMsg.Invoke] (commands report failure; the deck flashes it). */
    @Serializable @SerialName("result")
    data class Result(val id: Long, val ok: Boolean, val message: String? = null) : PcMsg

    /** A change to the deck layout from the desktop editor. The deck applies it and sends a new Layout. */
    @Serializable @SerialName("edit")
    data class Edit(val op: EditOp) : PcMsg

    /** Stores a secret on the deck (null [value] deletes it). The deck answers with Secrets. */
    @Serializable @SerialName("secret.set")
    data class SetSecret(val name: String, val value: String? = null) : PcMsg

    @Serializable @SerialName("plugin.add")
    data class AddPlugin(val url: String) : PcMsg

    @Serializable @SerialName("plugin.remove")
    data class RemovePlugin(val url: String) : PcMsg

    /** Fetches every plugin manifest again. */
    @Serializable @SerialName("plugin.refresh")
    data object RefreshPlugins : PcMsg

    /**
     * Sets picture widget [id]'s image: [data] is the encoded image (base64 PNG/JPEG/WebP). The deck
     * stores it and points the widget at it (an ordinary, undoable widget change).
     */
    @Serializable @SerialName("image.set")
    data class SetImage(val id: Long, val data: String) : PcMsg

    /** Fetches a web widget's state now. */
    @Serializable @SerialName("web.refresh")
    data class RefreshWidget(val id: Long) : PcMsg

    /** Connects the deck to Home Assistant at [url] with a long-lived [token] (updates [id] if set, else adds). */
    @Serializable @SerialName("ha.set")
    data class SetHa(val url: String, val token: String? = null, val id: String? = null) : PcMsg

    /**
     * Finishes a sign-in done in the desktop's browser: the deck exchanges [code] (from HA's login
     * page, for [clientId]) for its own tokens (updates [id] if set, else adds).
     */
    @Serializable @SerialName("ha.login")
    data class HaLogin(val url: String, val clientId: String, val code: String, val id: String? = null) : PcMsg

    /** Disconnects the deck from Home Assistant instance [id] (or the first if null) and forgets its credentials. */
    @Serializable @SerialName("ha.signout")
    data class HaSignOut(val id: String? = null) : PcMsg

    /** Asks for Home Assistant's entities for instance [id] (or the first if null); the deck answers with [DeckMsg.HaEntities]. */
    @Serializable @SerialName("ha.list")
    data class HaListEntities(val id: String? = null) : PcMsg

    /** This desktop's OBS (see Obs.kt), sent on connect and on change. */
    @Serializable @SerialName("obs")
    data class Obs(val state: ObsState = ObsState()) : PcMsg

    /**
     * Audio levels of OBS inputs that a Mixer widget shows a meter for, about 20 times a second
     * while they change: input name -> [level, peak, peak hold] as fader positions (0..1).
     */
    @Serializable @SerialName("obs.levels")
    data class ObsLevels(val levels: Map<String, List<Float>> = emptyMap()) : PcMsg

    /** AI usage read from a CLIProxyAPI hub (see Ai.kt), sent on connect and after each read. */
    @Serializable @SerialName("ai")
    data class Ai(val state: AiState = AiState()) : PcMsg

    /** What still needs setting up on the desktop, sent on connect and when it changes (empty: nothing). */
    @Serializable @SerialName("setup")
    data class Setup(val needs: List<SetupNeed> = emptyList()) : PcMsg

    /**
     * The plugins installed on this desktop, sent on connect and when they change. The deck reaches
     * them through this desktop ([RELAY_PATH]); their URLs are `desktop://` ones (web/WebConfig.kt).
     */
    @Serializable @SerialName("plugins.installed")
    data class Installed(val plugins: List<InstalledPlugin> = emptyList()) : PcMsg
}

/**
 * Something on a desktop that has to be set up before some of its widgets work, such as
 * Accessibility access on macOS for keystrokes. The desktop decides which widget [types] it holds
 * back, so the deck needs no per-OS rules.
 */
@Serializable
data class SetupNeed(
    /** Stable id the deck sends back in [DeckMsg.OpenSetup] ("keys", "media"). */
    val id: String,
    /** What it's for, as a short name ("Keystrokes"). */
    val title: String,
    /** [dev.ryly.deck.data.WidgetType] names that don't work until it's set up. */
    val types: List<String> = emptyList(),
)

/** [DeckMsg.OpenSetup] for an installed plugin's page on its desktop. */
const val PLUGIN_SETUP_PREFIX = "plugin:"

/** The first setup a widget of [type] (a WidgetType name) still needs on its desktop, if any. */
fun List<SetupNeed>.forType(type: String): SetupNeed? = firstOrNull { type in it.types }

@Serializable
sealed interface EditOp {
    /** Move, resize or restore (from Recently removed) a widget, making room like a drag on the deck. */
    @Serializable @SerialName("place")
    data class Place(val widget: WidgetDto) : EditOp

    /** A new widget of [type] at [x],[y] (or the first free spot) on [page]. */
    @Serializable @SerialName("add")
    data class Add(
        val type: String,
        val page: Int,
        val x: Int? = null,
        val y: Int? = null,
        val opts: Map<String, String> = emptyMap(),
        /** Size, when not the type's default (plugin widgets give theirs). */
        val w: Int? = null,
        val h: Int? = null,
    ) : EditOp

    /** Changes a widget's look and options; geometry in [widget] is ignored. */
    @Serializable @SerialName("update")
    data class Update(val widget: WidgetDto) : EditOp

    @Serializable @SerialName("remove")
    data class Remove(val id: Long) : EditOp

    /** Copies widget [id] (same size, look and options) into the nearest free spot. */
    @Serializable @SerialName("duplicate")
    data class Duplicate(val id: Long) : EditOp

    /** New empty page right after [after] (-1 = first), with that page's colors. */
    @Serializable @SerialName("page.add")
    data class AddPage(val after: Int) : EditOp

    @Serializable @SerialName("page.remove")
    data class RemovePage(val page: Int) : EditOp

    /** Swaps [page] with its neighbor: [dir] -1 = left, +1 = right. */
    @Serializable @SerialName("page.move")
    data class MovePage(val page: Int, val dir: Int) : EditOp

    /** [look] null = inherit Home's colors. */
    @Serializable @SerialName("page.look")
    data class PageLook(val page: Int, val look: LookDto? = null) : EditOp

    /** Shows [page] on the deck. */
    @Serializable @SerialName("page.show")
    data class ShowPage(val page: Int) : EditOp

    @Serializable @SerialName("grid")
    data class Grid(val cols: Int, val rows: Int) : EditOp

    @Serializable @SerialName("undo")
    data object Undo : EditOp

    @Serializable @SerialName("redo")
    data object Redo : EditOp
}

// --- data --------------------------------------------------------------------------------------

/** Same fields as the deck's own `deck.xml` widget JSON. */
@Serializable
data class WidgetDto(
    val id: Long,
    val type: String,
    val page: Int,
    val x: Int,
    val y: Int,
    val w: Int,
    val h: Int,
    val label: String = "",
    val color: String = "primary",
    val shape: Int = 0,
    val showLabel: Boolean = false,
    val opts: Map<String, String> = emptyMap(),
)

@Serializable
data class LookDto(
    /** 0 = the deck's system (Material You) color, see [DeckInfo.systemSeed]; -1 = monochrome white. */
    val seed: Int = 0,
    val style: String = "TonalSpot",
    /** DARK, LIGHT or AUTO. */
    val theme: String = "DARK",
    val pureBlack: Boolean = true,
)

@Serializable
data class PageDto(val id: Long, val look: LookDto? = null)

@Serializable
data class LayoutDto(
    val pages: List<PageDto>,
    val cols: Int,
    val rows: Int,
    val widgets: List<WidgetDto>,
    /** Recently removed, newest first. */
    val parked: List<WidgetDto> = emptyList(),
)

/**
 * Facts about the deck that aren't in the layout. The widget catalogue, glyphs, colors and grid
 * spacing are shared code (shared/), so they aren't sent.
 */
@Serializable
data class DeckInfo(
    /** ARGB of the deck's Material You primary, used for looks with seed 0. */
    val systemSeed: Int,
    /** The deck screen in dp (already divided by the deck's UI scale), landscape. */
    val screenW: Int = 1291,
    val screenH: Int = 726,
    /** The deck's clock format, resolved (its "Auto" follows Android's setting). */
    val clock24: Boolean = true,
    /** Settings → Rounded text. */
    val roundedText: Boolean = false,
    /** Desktops paired with the deck, so any editor can offer widgets targeting any of them. */
    val desktops: List<PairedDesktop> = emptyList(),
)

/** A desktop paired with the deck, identified for widget targets in remote editors. */
@Serializable
data class PairedDesktop(val id: String, val name: String)

/** What the deck's own widgets show right now. */
@Serializable
data class DeckLive(
    /** Deck brightness slider value (perceptual 0..1). */
    val brightness: Float = 0.5f,
    val volume: Float = 0.5f,
    /** Volume steps, for the absolute value format. */
    val volumeMax: Int = 15,
    val wifi: Boolean = false,
    val bluetooth: Boolean = false,
    val dnd: Boolean = false,
    val tapSounds: Boolean = true,
    val playing: Boolean = false,
    val mediaProgress: Float = 0f,
    val mediaDurationMs: Long = 0L,
    val battery: Int = 0,
    val plugged: Boolean = false,
    /** Apps used by App widgets, by component ("pkg/cls"). */
    val apps: Map<String, AppLook> = emptyMap(),
)

/** An app as App widgets show it: its label and icon (PNG, base64, drawn full-bleed). */
@Serializable
data class AppLook(val label: String, val icon: String? = null)

/** A shell command stored on a desktop. */
@Serializable
data class CommandDto(
    val id: String,
    val name: String,
    val command: String,
    /** Glyph name, optional. */
    val icon: String? = null,
)

@Serializable
data class ActionSpec(val id: String, val title: String)

/** Action ids for [DeckMsg.Invoke]. */
object Actions {
    /** params: dev = "sink" | "source"; event VALUE with value 0..1. */
    const val VOLUME = "audio.volume"
    /** params: dev; PRESS toggles. */
    const val MUTE = "audio.mute"
    /** params: id = command id. */
    const val COMMAND = "command.run"
    /** params: keys = "ctrl+shift+m"; hold = "1" to send PRESS/RELEASE separately, else PRESS taps. */
    const val KEYS = "keys.combo"
    /** params: text. */
    const val TEXT = "keys.text"
    /** Playback controls (MPRIS on Linux). */
    const val MEDIA_PLAY_PAUSE = "media.play_pause"
    const val MEDIA_NEXT = "media.next"
    const val MEDIA_PREVIOUS = "media.previous"
    /** event VALUE with value 0..1. */
    const val MEDIA_SEEK = "media.seek"
    /** OBS (obs-websocket). params: scene. */
    const val OBS_SCENE = "obs.scene"
    /** params: scene, source; PRESS toggles its visibility. */
    const val OBS_SOURCE = "obs.source"
    /** params: input; event VALUE with a fader position 0..1 (see obsFaderToDb). */
    const val OBS_VOLUME = "obs.volume"
    /** params: input; PRESS toggles mute. */
    const val OBS_MUTE = "obs.mute"
    /** PRESS starts or stops. */
    const val OBS_STREAM = "obs.stream"
    const val OBS_RECORD = "obs.record"
    const val OBS_VCAM = "obs.vcam"
}

object StateKeys {
    /** Default output: value = volume 0..1 (may exceed 1 when boosted, clamp for display), on = muted. */
    const val SINK = "audio.sink"
    /** Default input (microphone). */
    const val SOURCE = "audio.source"
    /** Active media player: value = progress 0..1, on = playing, extra = duration ms. */
    const val MEDIA = "media.player"
}

/**
 * Key names for [Actions.KEYS], joined with "+" (modifiers first): "ctrl+shift+m", "super+1",
 * "volumeup". Each desktop maps them to its own key codes.
 */
object KeyNames {
    val MODIFIERS = listOf("ctrl", "shift", "alt", "super")
    val KEYS: List<String> = buildList {
        addAll(('a'..'z').map { "$it" })
        addAll(('0'..'9').map { "$it" })
        addAll((1..24).map { "f$it" })
        addAll(
            listOf(
                "enter", "esc", "tab", "space", "backspace", "delete", "insert", "home", "end", "pageup", "pagedown",
                "up", "down", "left", "right", "minus", "equal", "leftbrace", "rightbrace", "backslash", "semicolon",
                "apostrophe", "grave", "comma", "dot", "slash", "capslock", "printscreen", "pause", "menu",
                "volumeup", "volumedown", "mute", "micmute", "playpause", "nextsong", "previoussong", "stopcd",
                "brightnessup", "brightnessdown",
            ),
        )
    }

    /** Normalizes "Ctrl + Shift + M" to "ctrl+shift+m", modifiers first; null if a name is unknown. */
    fun normalize(combo: String): String? {
        val parts = combo.lowercase().split('+').map { it.trim() }.filter { it.isNotEmpty() }
            .map { ALIASES[it] ?: it }
        if (parts.isEmpty() || parts.any { it !in MODIFIERS && it !in KEYS }) return null
        val mods = MODIFIERS.filter { it in parts }
        val keys = parts.filter { it !in MODIFIERS }.distinct()
        return (mods + keys).joinToString("+")
    }

    private val ALIASES = mapOf(
        "control" to "ctrl", "ctl" to "ctrl", "meta" to "super", "win" to "super", "cmd" to "super",
        "option" to "alt", "return" to "enter", "escape" to "esc", "del" to "delete", "pgup" to "pageup",
        "pgdn" to "pagedown", "period" to "dot", "spacebar" to "space",
    )
}

/**
 * The 6-digit code both sides show while pairing. It mixes the desktop's TLS certificate
 * fingerprint with both nonces, so a machine in the middle (with its own certificate) would make
 * the two screens show different codes.
 */
fun pairingCode(fingerprint: String, deckNonce: String, pcNonce: String): String {
    val d = sha256("$fingerprint|$deckNonce|$pcNonce".encodeToByteArray())
    val n = ((d[0].toLong() and 0xFF) shl 24) or ((d[1].toLong() and 0xFF) shl 16) or
        ((d[2].toLong() and 0xFF) shl 8) or (d[3].toLong() and 0xFF)
    return (n % 1_000_000).toString().padStart(6, '0')
}

/** SHA-256 of a certificate's DER bytes, uppercase hex: how both sides name a desktop's certificate. */
fun certFingerprint(der: ByteArray): String =
    sha256(der).joinToString("") { (it.toInt() and 0xFF).toString(16).uppercase().padStart(2, '0') }

/** SHA-256 (java.security on both Android and the JVM). */
expect fun sha256(data: ByteArray): ByteArray

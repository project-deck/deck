package dev.ryly.deck.desktop.link

import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.protocol.SetupNeed

/** Things on this desktop that need setting up before some widgets work. Sent to decks as [SetupNeed]s. */
object SetupIds {
    /** Sending keystrokes: Accessibility on macOS, /dev/uinput on Linux. */
    const val KEYS = "keys"
    /** Now Playing state and seeking on macOS: the media-control tool. */
    const val MEDIA = "media"
}

/**
 * What still needs setting up, from the backends' state: [keyProblem] (null when keystrokes work)
 * and [mediaMissing] (media-control isn't installed). Only on macOS and Linux, where it can be fixed.
 */
fun neededSetup(keyProblem: String?, mediaMissing: Boolean): List<SetupNeed> = buildList {
    val mac = Platform.os == "macos"
    if (keyProblem != null && (mac || Platform.os == "linux")) {
        // Without media-control, macOS media widgets press media keys, which need the same access.
        val mediaKeys = if (mac && mediaMissing) listOf(WidgetType.PC_MEDIA, WidgetType.PC_PLAY_PAUSE, WidgetType.PC_NEXT, WidgetType.PC_PREV) else emptyList()
        add(SetupNeed(SetupIds.KEYS, "Keyboard control", (listOf(WidgetType.PC_KEYS) + mediaKeys).map { it.name }))
    }
    if (mac && mediaMissing) add(SetupNeed(SetupIds.MEDIA, "Now playing", listOf(WidgetType.PC_SCRUBBER.name)))
}

/**
 * Lets the signed-in user open /dev/uinput, without a group or logging out: a udev rule tags it
 * `uaccess` (logind gives the active session's user access, as Steam's rules do), the module loads
 * at boot, and the rule is applied now.
 */
object UinputSetup {
    private const val RULE = """KERNEL=="uinput", SUBSYSTEM=="misc", TAG+="uaccess", OPTIONS+="static_node=uinput""""

    /** As the user would type them. */
    val commands: List<String> = listOf(
        "echo '$RULE' | sudo tee /etc/udev/rules.d/60-deck-uinput.rules",
        "echo uinput | sudo tee /etc/modules-load.d/deck-uinput.conf",
        "sudo modprobe uinput",
        "sudo udevadm control --reload-rules",
        "sudo udevadm trigger --action=change /sys/devices/virtual/misc/uinput",
    )

    /** The same, as one script for `pkexec sh -c` (already root). */
    val script: String = commands.joinToString(" && ") { it.replace("sudo ", "") }
}

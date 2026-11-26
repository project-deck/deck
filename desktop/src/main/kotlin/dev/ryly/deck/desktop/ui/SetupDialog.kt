package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.link.SetupIds
import dev.ryly.deck.desktop.link.UinputSetup
import dev.ryly.deck.desktop.sys.HostExec
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.DrawableResource
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File

// Setup popups: what a feature needs on this OS, a way to do it from here, and a live check.
// Opened from a widget's Set up (in the editor or on a deck), which brings the window to the front.

/** The popup for [id] ([SetupIds]); closes itself once that setup is done and the user says Done. */
@Composable
fun SetupDialog(hub: Hub, id: String, onClose: () -> Unit) {
    when {
        id == SetupIds.KEYS && Platform.os == "macos" -> MacKeysSetup(hub, onClose)
        id == SetupIds.KEYS -> LinuxKeysSetup(hub, onClose)
        id == SetupIds.MEDIA -> MediaSetup(hub, onClose)
        else -> LaunchedEffect(Unit) { onClose() }
    }
}

@Composable
private fun MacKeysSetup(hub: Hub, onClose: () -> Unit) {
    val problem by hub.keys.problem.collectAsState()
    val ready = problem == null
    // Access granted in System Settings works without a restart: keep checking while this is open.
    LaunchedEffect(Unit) { while (true) { hub.keys.start(); delay(1000) } }
    SetupFrame(
        Res.drawable.ic_g_keyboard, "Keyboard control",
        "Deck needs Accessibility access to send keystrokes and media keys.",
        ready, onClose,
        primary = if (ready) null else "Open System Settings" to {
            // Asking first puts Deck in the list, so there's only a switch to turn on.
            hub.keys.requestAccess()
            Platform.open("x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility")
        },
    ) {
        if (!ready) Text("Turn on Deck in the list.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun LinuxKeysSetup(hub: Hub, onClose: () -> Unit) {
    val problem by hub.keys.problem.collectAsState()
    val ready = problem == null
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun check() { error = null; hub.keys.start() }

    if (HostExec.inFlatpak) {
        SetupFrame(Res.drawable.ic_g_keyboard, "Keyboard control", "The Flatpak needs device access to type: run it with --device=all.", ready, onClose) {}
        return
    }
    SetupFrame(
        Res.drawable.ic_g_keyboard, "Keyboard control",
        "Deck types through a virtual keyboard, which needs access to /dev/uinput. These commands give it that:",
        ready, onClose,
        primary = if (ready) null else "Run and apply" to {
            running = true
            error = null
            scope.launch {
                // pkexec shows the system's own password prompt.
                val r = HostExec.run("pkexec", "sh", "-c", UinputSetup.script, timeoutMs = 120_000)
                running = false
                if (r.code == 0) check()
                else error = if (r.code == 126 || r.code == 127) "Cancelled" else r.stderr.lineSequence().lastOrNull { it.isNotBlank() } ?: "Failed (${r.code})"
            }
        },
        secondary = if (ready) null else "I ran them myself" to ::check,
        busy = running,
    ) {
        if (!ready) {
            CommandList(UinputSetup.commands)
            Status(false, error ?: "No access yet", ::check)
        }
    }
}

@Composable
private fun MediaSetup(hub: Hub, onClose: () -> Unit) {
    val missing by hub.media.needsTool.collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val brew = remember { listOf("/opt/homebrew/bin/brew", "/usr/local/bin/brew").firstOrNull { File(it).canExecute() } }
    val ready = !missing
    fun check() { error = null; hub.media.retry() }

    SetupFrame(
        Res.drawable.ic_play_arrow, "Now playing",
        "Deck uses media-control to show what's playing and to seek. Install it with Homebrew:",
        ready, onClose,
        primary = when {
            ready -> null
            brew == null -> "Get Homebrew" to { Platform.open("https://brew.sh") }
            else -> "Install" to {
                running = true
                error = null
                scope.launch {
                    val r = HostExec.run(brew, "install", "media-control", timeoutMs = 600_000)
                    running = false
                    if (r.code == 0) check() else error = r.stderr.lineSequence().lastOrNull { it.isNotBlank() } ?: "Failed (${r.code})"
                }
            }
        },
        secondary = if (ready) null else "I installed it" to ::check,
        busy = running,
    ) {
        if (!ready) {
            CommandList(listOf("brew install media-control"))
            Status(false, error ?: "Not installed", ::check)
        }
    }
}

/**
 * The popup's frame: icon, title, one line, [content], and the buttons. Skip closes it; once
 * [ready], only Done is left.
 */
@Composable
private fun SetupFrame(
    icon: DrawableResource,
    title: String,
    line: String,
    ready: Boolean,
    onClose: () -> Unit,
    primary: Pair<String, () -> Unit>? = null,
    secondary: Pair<String, () -> Unit>? = null,
    busy: Boolean = false,
    content: @Composable () -> Unit,
) = AlertDialog(
    onDismissRequest = onClose,
    icon = { Ico(icon) },
    title = { Text(title) },
    text = {
        Column(Modifier.widthIn(min = 420.dp, max = 560.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(line, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
            if (ready) Status(true, null) {}
        }
    },
    confirmButton = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (ready) Button(onClose, shapes = ButtonDefaults.shapes()) { Text("Done") }
            else {
                secondary?.let { (label, act) -> TextButton(act, enabled = !busy) { Text(label) } }
                primary?.let { (label, act) ->
                    Spacer(Modifier.width(8.dp))
                    Button(act, enabled = !busy, shapes = ButtonDefaults.shapes()) {
                        if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                        Text(label)
                    }
                }
            }
        }
    },
    dismissButton = { if (!ready) TextButton(onClose) { Text("Skip") } },
)

/** Commands to run, as they'd be typed, scrollable both ways, with Copy for all of them. */
@Composable
private fun CommandList(commands: List<String>) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHighest)) {
        Column(
            Modifier.heightIn(max = 180.dp).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 56.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            commands.forEach { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false) }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            IconAction(Res.drawable.ic_g_content_copy, "Copy") {
                runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(commands.joinToString("\n")), null) }
            }
        }
    }
}

/** Ready, or what's still wrong, with Check to look again. */
@Composable
private fun Status(ready: Boolean, problem: String?, onCheck: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Ico(if (ready) Res.drawable.ic_check else Res.drawable.ic_g_warning, tint = if (ready) c.primary else c.error, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(if (ready) "Ready" else problem ?: "Not set up", style = MaterialTheme.typography.bodyMedium, maxLines = 3, modifier = Modifier.weight(1f))
        if (!ready) IconAction(Res.drawable.ic_g_refresh, "Check", onClick = onCheck)
    }
}

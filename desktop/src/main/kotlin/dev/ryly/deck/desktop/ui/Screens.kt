package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.sys.Autostart
import dev.ryly.deck.protocol.CommandDto
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.FieldNote
import dev.ryly.deck.ui.common.Ico
import org.jetbrains.compose.resources.DrawableResource
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID

@Composable
private fun Page(title: String, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 16.dp).widthIn(max = 900.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        Spacer(Modifier.size(20.dp))
        content()
    }
}

/** A group of settings rows on a rounded surface. */
@Composable
internal fun Card(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }

@Composable
private fun Row2(icon: DrawableResource, title: String, detail: String? = null, iconBg: Color = MaterialTheme.colorScheme.secondaryContainer, trailing: @Composable () -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(iconBg), contentAlignment = Alignment.Center) {
            Ico(icon, tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

@Composable
fun CommandsScreen(hub: Hub) {
    var editing by remember { mutableStateOf<CommandDto?>(null) }
    Page("Commands", action = {
        Button({ editing = CommandDto(UUID.randomUUID().toString(), "", "") }, shapes = ButtonDefaults.shapes()) {
            Ico(Res.drawable.ic_add, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("New command")
        }
    }) {
        if (!hub.config.allowCommands) {
            Card { Row2(Res.drawable.ic_g_warning, "Commands are turned off", iconBg = MaterialTheme.colorScheme.errorContainer) }
            Spacer(Modifier.size(12.dp))
        }
        if (hub.config.commands.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { Ico(Res.drawable.ic_g_terminal, Modifier.alpha(0.3f), size = 56.dp) }
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(hub.config.commands, key = { it.id }) { cmd ->
                Card {
                    Row2(Res.drawable.ic_g_terminal, cmd.name) {
                        IconAction(Res.drawable.ic_play_arrow, "Run now") { hub.testCommand(cmd) }
                        IconAction(Res.drawable.ic_g_edit, "Edit") { editing = cmd }
                        IconAction(Res.drawable.ic_delete, "Delete") { hub.deleteCommand(cmd.id) }
                    }
                    Text(cmd.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
    editing?.let { e -> CommandDialog(e, onDismiss = { editing = null }) { hub.saveCommand(it); editing = null } }
}

@Composable
fun SettingsScreen(hub: Hub) {
    val keyProblem by hub.keys.problem.collectAsState()
    val sink by hub.audio.sink.collectAsState()
    var name by remember { mutableStateOf(hub.config.name) }
    val fmt = remember { SimpleDateFormat("HH:mm:ss") }
    Page("Settings") {
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            hub.serverProblem?.let { problem ->
                item { Card { Row2(Res.drawable.ic_g_warning, problem, iconBg = MaterialTheme.colorScheme.errorContainer) } }
            }
            item {
                Card {
                    Field("Name on the deck") {
                        OutlinedTextField(
                            name, { name = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp),
                            trailingIcon = if (name != hub.config.name && name.isNotBlank()) { { IconAction(Res.drawable.ic_check, "Save") { hub.rename(name) } } } else null,
                        )
                    }
                }
            }
            item {
                Card {
                    SwitchLine("Allow commands", hub.config.allowCommands) { on -> hub.updateConfig { it.copy(allowCommands = on) } }
                    SwitchLine("Connect over USB", hub.config.adbReverse) { hub.setAdbReverse(it) }
                    StartAtLogin()
                }
            }
            item {
                Card {
                    Row2(Res.drawable.ic_g_keyboard, "Keystrokes", keyProblem ?: "Ready", iconBg = if (keyProblem == null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer)
                    Row2(Res.drawable.ic_volume_up, "Audio", if (sink == null) "No output device found" else "Ready")
                    Row2(Res.drawable.ic_lan, "Port ${hub.config.port}", "Certificate ${hub.tls.fingerprint.take(16).chunked(4).joinToString(" ")}")
                }
            }
            if (hub.log.isNotEmpty()) {
                item {
                    Text(
                        "Activity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                items(hub.log) { e ->
                    Row(Modifier.padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (e.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error))
                        Spacer(Modifier.width(12.dp))
                        Text(fmt.format(Date(e.time)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(12.dp))
                        Text(e.text, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** On when the OS has Deck's login entry. Disabled in a build that isn't installed or packaged. */
@Composable
fun StartAtLogin() {
    var on by remember { mutableStateOf(Autostart.enabled) }
    SwitchLine(
        "Start at login", on, enabled = Autostart.available,
        description = if (Autostart.available) null else "Install Deck to use this",
    ) { v -> if (Autostart.set(v)) on = v }
}

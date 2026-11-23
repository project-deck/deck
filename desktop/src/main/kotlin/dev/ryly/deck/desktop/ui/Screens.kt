package dev.ryly.deck.desktop.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import org.jetbrains.compose.resources.DrawableResource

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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.CommandDto
import java.text.SimpleDateFormat
import java.util.Date
import java.util.UUID

@Composable
private fun Page(title: String, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp).widthIn(max = 900.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            action?.invoke()
        }
        Spacer(Modifier.size(24.dp))
        content()
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }

@Composable
private fun Row2(icon: DrawableResource, title: String, detail: String? = null, iconBg: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.secondaryContainer, trailing: @Composable () -> Unit = {}) {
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
            Ico(Res.drawable.ic_add, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("New")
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
fun DevicesScreen(hub: Hub) {
    val fmt = remember { SimpleDateFormat("HH:mm:ss") }
    Page("Devices") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            hub.serverProblem?.let { Card { Row2(Res.drawable.ic_g_warning, it, iconBg = MaterialTheme.colorScheme.errorContainer) } }
            Card {
                if (hub.config.decks.isEmpty()) Row2(Res.drawable.ic_g_phone_android, "No decks paired", "On the deck: Settings → Integrations")
                hub.config.decks.forEach { d ->
                    val conn = hub.decks.find { it.id == d.id }
                    Row2(
                        Res.drawable.ic_sports_esports, d.name,
                        when { conn == null -> "Offline"; conn.viaUsb -> "Connected over USB"; else -> "Connected · ${conn.address}" },
                        iconBg = if (conn != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) { IconAction(Res.drawable.ic_delete, "Unpair") { hub.unpair(d.id) } }
                }
            }
            Text("Activity", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 4.dp, top = 12.dp))
            LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(hub.log) { e ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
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

@Composable
fun SettingsScreen(hub: Hub) {
    val keyProblem by hub.keys.problem.collectAsState()
    val sink by hub.audio.sink.collectAsState()
    var name by remember { mutableStateOf(hub.config.name) }
    Page("Settings") {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Card {
                Field("Name on the deck") {
                    OutlinedTextField(
                        name, { name = it.take(32) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp),
                        trailingIcon = if (name != hub.config.name && name.isNotBlank()) { { IconAction(Res.drawable.ic_check, "Save") { hub.rename(name) } } } else null,
                    )
                }
            }
            Card {
                SwitchLine("Allow commands", hub.config.allowCommands) { on -> hub.updateConfig { it.copy(allowCommands = on) } }
                SwitchLine("Connect over USB (adb reverse)", hub.config.adbReverse) { hub.setAdbReverse(it) }
            }
            Card {
                Row2(Res.drawable.ic_g_keyboard, "Keystrokes", keyProblem ?: "Ready", iconBg = if (keyProblem == null) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.errorContainer)
                Row2(Res.drawable.ic_volume_up, "Audio", if (sink == null) "No output device found" else "Ready")
                Row2(Res.drawable.ic_lan, "Port ${hub.config.port}", "Certificate ${hub.tls.fingerprint.take(16).chunked(4).joinToString(" ")}")
            }
            ObsCard(hub)
            AiCard(hub)
        }
    }
}

/** OBS: on or off, and where it is (from OBS's own obs-websocket settings by default). */
@Composable
private fun ObsCard(hub: Hub) {
    val cfg = hub.config.obs
    val obs by hub.obs.state.collectAsState()
    val problem by hub.obs.problem.collectAsState()
    var host by remember { mutableStateOf(cfg.host) }
    var port by remember { mutableStateOf(cfg.port.toString()) }
    var password by remember { mutableStateOf(cfg.password) }
    val status = when {
        !cfg.enabled -> "Off"
        obs.connected -> "Connected"
        else -> problem ?: "Connecting"
    }
    Card {
        Row2(
            Res.drawable.ic_g_videocam, "OBS", status,
            iconBg = if (cfg.enabled && !obs.connected && problem != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ) { androidx.compose.material3.Switch(cfg.enabled, { hub.setObs(cfg.copy(enabled = it)) }) }
        if (cfg.enabled) {
            SwitchLine("Settings from OBS", cfg.auto) { hub.setObs(cfg.copy(auto = it)) }
            if (!cfg.auto) {
                val changed = host != cfg.host || port != cfg.port.toString() || password != cfg.password
                val portOk = port.toIntOrNull()?.let { it in 1..65535 } == true
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(host, { host = it.trim().take(253) }, Modifier.weight(2f), singleLine = true, label = { Text("Host") }, shape = RoundedCornerShape(20.dp))
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true, isError = !portOk, label = { Text("Port") }, shape = RoundedCornerShape(20.dp))
                }
                OutlinedTextField(
                    password, { password = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") }, shape = RoundedCornerShape(20.dp),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = if (changed && portOk && host.isNotBlank()) {
                        { IconAction(Res.drawable.ic_check, "Save") { hub.setObs(cfg.copy(host = host, port = port.toInt(), password = password)) } }
                    } else null,
                )
            }
        }
    }
}

/** AI usage: on or off, and which CLIProxyAPI hub (T3 Code's usage source by default). */
@Composable
private fun AiCard(hub: Hub) {
    val cfg = hub.config.ai
    val ai by hub.ai.state.collectAsState()
    var url by remember { mutableStateOf(cfg.url) }
    var key by remember { mutableStateOf(cfg.key) }
    val failed = ai.error != null || ai.accounts.any { it.error != null }
    val status = when {
        !cfg.enabled -> "Off"
        ai.error != null -> ai.error!!
        !ai.configured -> "Reading"
        else -> ai.accounts.joinToString { a -> dev.ryly.deck.protocol.aiProviderName(a.provider) + if (a.error != null) " (${a.error})" else "" }.ifEmpty { "No accounts" }
    }
    Card {
        Row2(
            Res.drawable.ic_g_auto_awesome, "AI usage", status,
            iconBg = if (cfg.enabled && failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
        ) {
            if (cfg.enabled) IconAction(Res.drawable.ic_g_refresh, "Refresh") { hub.ai.refresh() }
            androidx.compose.material3.Switch(cfg.enabled, { hub.setAi(cfg.copy(enabled = it)) })
        }
        if (cfg.enabled) {
            SwitchLine("Hub from T3 Code", cfg.auto) { hub.setAi(cfg.copy(auto = it)) }
            if (!cfg.auto) {
                val changed = url != cfg.url || key != cfg.key
                OutlinedTextField(url, { url = it.trim().take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("CLIProxyAPI address") }, shape = RoundedCornerShape(20.dp))
                OutlinedTextField(
                    key, { key = it.trim().take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Management key") }, shape = RoundedCornerShape(20.dp),
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = if (changed && url.isNotBlank() && key.isNotBlank()) {
                        { IconAction(Res.drawable.ic_check, "Save") { hub.setAi(cfg.copy(url = url, key = key)) } }
                    } else null,
                )
            }
        }
    }
}

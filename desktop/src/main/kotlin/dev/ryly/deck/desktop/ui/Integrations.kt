package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.AiState
import dev.ryly.deck.protocol.ObsState
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.protocol.aiProviderName
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Glyph
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.glyph

// The Integrations tab: everything that gives widgets something to control or show, listed with
// its status on the left and set up on the right. The deck's own (Home Assistant, plugins,
// secrets) live on the deck being edited; OBS and AI usage run on this desktop.

internal enum class Health { OK, OFF, ERROR }

private class Status(val text: String, val health: Health)

@Composable
fun IntegrationsScreen(hub: Hub, deck: DeckConn?, nav: AppNav) {
    // Without a deck, its integrations can't be shown: open on this desktop's.
    val selected = nav.integration.takeIf { deck != null || !it.onDeck } ?: Integration.OBS
    val plugin = nav.plugin?.takeIf { id -> hub.plugins.entry(id) != null }
    // Collected here so the list's status lines follow OBS and the hub as they change.
    val obs by hub.obs.state.collectAsState()
    val obsProblem by hub.obs.problem.collectAsState()
    val ai by hub.ai.state.collectAsState()
    fun statusOf(i: Integration) = status(hub, deck, i, obs, obsProblem, ai)
    Row(Modifier.fillMaxSize().padding(start = 16.dp, top = 8.dp, end = 32.dp, bottom = 32.dp)) {
        Column(Modifier.width(340.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            ListLabel(deck?.let { "On ${it.name}" } ?: "On the deck")
            Integration.entries.filter { it.onDeck }.forEach { i ->
                Item(i, if (deck == null) Status("No deck connected", Health.OFF) else statusOf(i), plugin == null && i == selected, enabled = deck != null) { nav.open(i) }
            }
            Spacer(Modifier.height(16.dp))
            ListLabel("On this desktop")
            Integration.entries.filter { !it.onDeck && it != Integration.INSTALL }.forEach { i -> Item(i, statusOf(i), plugin == null && i == selected) { nav.open(i) } }
            // Installed plugins, each with its own page, then installing another.
            hub.plugins.entries.forEach { e ->
                val s = pluginStatus(hub, e.id)
                ItemRow(pluginGlyph(hub, e.id), pluginTitle(hub, e.id), Status(s.first, s.second), plugin == e.id) { nav.openPlugin(e.id) }
            }
            Item(Integration.INSTALL, Status("From GitHub or a folder", Health.OFF), plugin == null && selected == Integration.INSTALL) { nav.open(Integration.INSTALL) }
        }
        Spacer(Modifier.width(24.dp))
        Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (plugin != null) PluginPage(hub, plugin) { nav.plugin = null; nav.integration = Integration.INSTALL } else when (selected) {
                    Integration.HA -> deck?.let { Detail(selected, "The deck signs in to each server itself.") { HaSetup(hub, it) } }
                    Integration.PLUGINS -> deck?.let { d ->
                        Detail(selected, "Plugins the deck reaches itself, at an address on your network.", trailing = {
                            if (d.plugins.any { it.desktop == null }) IconAction(Res.drawable.ic_g_refresh, "Reload plugins") { hub.send(d, PcMsg.RefreshPlugins) }
                        }) { PluginsSetup(hub, d) }
                    }
                    Integration.SECRETS -> deck?.let { Detail(selected, "Kept only on the deck. Use one in a web widget as {secret:name}.") { SecretsSetup(hub, it) } }
                    Integration.OBS -> ObsSetup(hub)
                    Integration.AI -> AiSetup(hub)
                    Integration.INSTALL -> Detail(selected, "Plugins this desktop runs: their widgets work on every paired deck.") { InstallPlugin(hub, nav, deck) }
                }
            }
        }
    }
}

@Composable
private fun ListLabel(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 8.dp),
)

@Composable
private fun Item(i: Integration, s: Status, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) =
    ItemRow(i.icon.glyph, i.title, s, selected, enabled, onClick)

@Composable
private fun ItemRow(icon: Glyph, title: String, s: Status, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(if (selected) c.secondaryContainer else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(44.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(if (selected) c.onSecondaryContainer else c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Ico(icon, tint = if (selected) c.secondaryContainer else c.onSurfaceVariant) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (selected) c.onSecondaryContainer else c.onSurface, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (s.health != Health.OFF) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (s.health == Health.OK) c.primary else c.error))
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    s.text, style = MaterialTheme.typography.bodyMedium, color = if (selected) c.onSecondaryContainer else c.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun status(hub: Hub, deck: DeckConn?, i: Integration, obs: ObsState, obsProblem: String?, ai: AiState): Status = when (i) {
    Integration.HA -> {
        val all = deck!!.ha.allInstances
        val failed = all.filter { it.state == "error" }
        when {
            all.isEmpty() -> Status("Not connected", Health.OFF)
            failed.isNotEmpty() -> Status(failed.first().error ?: "Not connected", Health.ERROR)
            all.size == 1 -> Status(if (all[0].state == "connecting") "Connecting" else all[0].url.substringAfter("://"), Health.OK)
            else -> Status("${all.size} servers", Health.OK)
        }
    }
    Integration.INSTALL -> Status("", Health.OFF)
    Integration.PLUGINS -> {
        val all = deck!!.plugins.filter { it.desktop == null }
        val failed = all.count { it.error != null }
        when {
            all.isEmpty() -> Status("None", Health.OFF)
            failed > 0 -> Status(if (all.size == 1) "Can't connect" else "$failed of ${all.size} can't connect", Health.ERROR)
            else -> Status(all.joinToString { pluginName(it) }, Health.OK)
        }
    }
    Integration.SECRETS -> deck!!.secrets.size.let { Status(if (it == 0) "None" else "$it stored", Health.OFF) }
    Integration.OBS -> {
        val cfg = hub.config.obs
        when {
            !cfg.enabled -> Status("Off", Health.OFF)
            obs.connected -> Status("Connected", Health.OK)
            else -> obsProblem?.let { Status(it, Health.ERROR) } ?: Status("Connecting", Health.OFF)
        }
    }
    Integration.AI -> {
        val cfg = hub.config.ai
        when {
            !cfg.enabled -> Status("Off", Health.OFF)
            ai.error != null -> Status(ai.error!!, Health.ERROR)
            ai.accounts.any { it.error != null } -> Status(ai.accounts.map { aiProviderName(it.provider) }.distinct().joinToString(), Health.ERROR)
            ai.accounts.isEmpty() -> Status(if (ai.configured) "No accounts" else "Reading", Health.OFF)
            else -> Status(ai.accounts.map { aiProviderName(it.provider) }.distinct().joinToString(), Health.OK)
        }
    }
}

/** The right side's title, its one line of explanation, and actions beside the title. */
@Composable
internal fun Detail(i: Integration, description: String?, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) =
    Detail(i.title, description, trailing, content)

@Composable
internal fun Detail(title: String, description: String?, trailing: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (description != null) {
                Spacer(Modifier.height(4.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
    Spacer(Modifier.height(4.dp))
    content()
}

/** A row in a detail page: a name, a detail line (red when it's an error), and actions. */
@Composable
internal fun DetailRow(title: String, detail: String?, error: Boolean = false, mono: Boolean = false, actions: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontFamily = if (mono) FontFamily.Monospace else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (error) c.error else c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Plugins added on the deck by address: each with its URL or error, and a field to add one. */
@Composable
private fun PluginsSetup(hub: Hub, deck: DeckConn) {
    var url by remember(deck.id) { mutableStateOf("") }
    var removing by remember(deck.id) { mutableStateOf<dev.ryly.deck.web.PluginDto?>(null) }
    deck.plugins.filter { it.desktop == null }.forEach { p ->
        DetailRow(pluginName(p), p.error ?: p.url, error = p.error != null) {
            IconAction(Res.drawable.ic_delete, "Remove") { removing = p }
        }
    }
    removing?.let { p -> ConfirmDialog("Remove ${pluginName(p)}?", "Remove", { removing = null }) { hub.send(deck, PcMsg.RemovePlugin(p.url)) } }
    SectionHeader("Add a plugin")
    val ok = url.startsWith("http://") || url.startsWith("https://")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(url, { url = it.trim() }, Modifier.weight(1f), singleLine = true, placeholder = { Text("https://…/deck") }, shape = RoundedCornerShape(20.dp))
        Spacer(Modifier.width(8.dp))
        FilledTonalButton({ hub.send(deck, PcMsg.AddPlugin(url)); url = "" }, enabled = ok, shapes = ButtonDefaults.shapes()) { Text("Add") }
    }
}

/** Secrets on the deck: names only come back, values only go to it. */
@Composable
private fun SecretsSetup(hub: Hub, deck: DeckConn) {
    var name by remember(deck.id) { mutableStateOf("") }
    var value by remember(deck.id) { mutableStateOf("") }
    var editing by remember(deck.id) { mutableStateOf<String?>(null) }
    var editValue by remember(deck.id) { mutableStateOf("") }
    var deleting by remember(deck.id) { mutableStateOf<String?>(null) }
    val c = MaterialTheme.colorScheme
    deleting?.let { s -> ConfirmDialog("Delete {secret:$s}?", "Delete", { deleting = null }) { hub.send(deck, PcMsg.SetSecret(s, null)) } }
    deck.secrets.forEach { s ->
        if (editing == s) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("{secret:$s}", style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    IconAction(Res.drawable.ic_close, "Cancel") { editing = null; editValue = "" }
                }
                Row(Modifier.padding(end = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        editValue, { editValue = it }, Modifier.weight(1f), singleLine = true,
                        placeholder = { Text("New value") }, visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(20.dp),
                    )
                    FilledTonalButton(
                        { hub.send(deck, PcMsg.SetSecret(s, editValue)); editing = null; editValue = "" },
                        enabled = editValue.isNotEmpty(), shapes = ButtonDefaults.shapes(),
                    ) { Text("Save") }
                }
            }
        } else {
            DetailRow("{secret:$s}", null, mono = true) {
                IconAction(Res.drawable.ic_g_edit, "Edit") { editing = s; editValue = "" }
                IconAction(Res.drawable.ic_delete, "Delete") { deleting = s }
            }
        }
    }
    SectionHeader("Add a secret")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(name, { name = it.filter { ch -> ch.isLetterOrDigit() || ch in "_-." }.take(64) }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Name") }, shape = RoundedCornerShape(20.dp))
        OutlinedTextField(value, { value = it }, Modifier.weight(1f), singleLine = true, placeholder = { Text("Value") }, visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(20.dp))
        FilledTonalButton(
            { hub.send(deck, PcMsg.SetSecret(name, value)); name = ""; value = "" },
            enabled = name.isNotBlank() && value.isNotEmpty(), shapes = ButtonDefaults.shapes(),
        ) { Text("Save") }
    }
}

/** OBS: on or off, and where it is (from OBS's own obs-websocket settings by default). */
@Composable
private fun ObsSetup(hub: Hub) {
    val cfg = hub.config.obs
    val obs by hub.obs.state.collectAsState()
    val problem by hub.obs.problem.collectAsState()
    var host by remember { mutableStateOf(cfg.host) }
    var port by remember { mutableStateOf(cfg.port.toString()) }
    var password by remember { mutableStateOf(cfg.password) }
    val status = when {
        !cfg.enabled -> null
        obs.connected -> "Connected"
        else -> problem ?: "Connecting"
    }
    Detail(Integration.OBS, status, trailing = { Switch(cfg.enabled, { hub.setObs(cfg.copy(enabled = it)) }) }) {
        if (cfg.enabled) {
            SwitchLine("Custom OBS endpoint", !cfg.auto) { hub.setObs(cfg.copy(auto = !it)) }
            if (!cfg.auto) {
                val changed = host != cfg.host || port != cfg.port.toString() || password != cfg.password
                val portOk = port.toIntOrNull()?.let { it in 1..65535 } == true
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(host, { host = it.trim().take(253) }, Modifier.weight(2f), singleLine = true, label = { Text("Host") }, shape = RoundedCornerShape(20.dp))
                    OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(1f), singleLine = true, isError = !portOk, label = { Text("Port") }, shape = RoundedCornerShape(20.dp))
                }
                OutlinedTextField(
                    password, { password = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Password") }, shape = RoundedCornerShape(20.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    trailingIcon = if (changed && portOk && host.isNotBlank()) {
                        { IconAction(Res.drawable.ic_check, "Save") { hub.setObs(cfg.copy(host = host, port = port.toInt(), password = password)) } }
                    } else null,
                )
            }
        }
    }
}

/** AI usage: on or off, which CLIProxyAPI hub (T3 Code's usage source by default), and each account. */
@Composable
private fun AiSetup(hub: Hub) {
    val cfg = hub.config.ai
    val ai by hub.ai.state.collectAsState()
    var url by remember { mutableStateOf(cfg.url) }
    var key by remember { mutableStateOf(cfg.key) }
    Detail(Integration.AI, "Limits from a CLIProxyAPI hub.", trailing = {
        if (cfg.enabled) IconAction(Res.drawable.ic_g_refresh, "Refresh") { hub.ai.refresh() }
        Switch(cfg.enabled, { hub.setAi(cfg.copy(enabled = it)) })
    }) {
        if (cfg.enabled) {
            SwitchLine(
                "Custom hub",
                !cfg.auto,
                description = if (cfg.auto) "Using your hub from T3 Code" else null,
            ) { hub.setAi(cfg.copy(auto = !it)) }
            if (!cfg.auto) {
                val changed = url != cfg.url || key != cfg.key
                OutlinedTextField(url, { url = it.trim().take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("CLIProxyAPI address") }, shape = RoundedCornerShape(20.dp))
                OutlinedTextField(
                    key, { key = it.trim().take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Management key") }, shape = RoundedCornerShape(20.dp),
                    visualTransformation = PasswordVisualTransformation(),
                    trailingIcon = if (changed && url.isNotBlank() && key.isNotBlank()) {
                        { IconAction(Res.drawable.ic_check, "Save") { hub.setAi(cfg.copy(url = url, key = key)) } }
                    } else null,
                )
            }
            ai.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (ai.accounts.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Detected accounts",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                    )
                    ai.accounts.forEach { a ->
                        DetailRow(aiProviderName(a.provider), a.error ?: a.email ?: a.windows.joinToString { it.title }.ifEmpty { null }, error = a.error != null) {}
                    }
                }
            }
        }
    }
}

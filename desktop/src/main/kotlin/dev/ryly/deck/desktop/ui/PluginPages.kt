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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.plugins.RunState
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Glyph
import dev.ryly.deck.ui.common.glyph
import dev.ryly.deck.ui.common.glyphOf
import dev.ryly.deck.web.PluginChoice
import dev.ryly.deck.web.PluginOption
import kotlinx.coroutines.launch
import java.io.File

// Installed plugins in the Integrations tab: a page for each (status, settings, updates, its log),
// and installing one from GitHub or from a folder.

internal fun pluginTitle(hub: Hub, id: String) = hub.plugins.runs[id]?.pkg?.name ?: id

internal fun pluginGlyph(hub: Hub, id: String): Glyph = glyphOf(hub.plugins.runs[id]?.pkg?.icon, Res.drawable.ic_g_extension) ?: Res.drawable.ic_g_extension.glyph

/** A plugin's status line in the list, and whether it's fine. */
internal fun pluginStatus(hub: Hub, id: String): Pair<String, Health> {
    val e = hub.plugins.entry(id) ?: return "" to Health.OFF
    val r = hub.plugins.runs[id]
    return when {
        !e.enabled -> "Off" to Health.OFF
        e.update != null -> "Update: ${e.update.version}" to Health.OK
        r == null || r.state == RunState.OFF -> "Off" to Health.OFF
        r.state == RunState.STARTING -> (r.error ?: "Starting") to (if (r.error != null) Health.ERROR else Health.OFF)
        r.state == RunState.RUNNING -> (if (r.manifest == null) r.error ?: "Starting" else widgetsText(r.manifest.widgets.size)) to Health.OK
        else -> (r.error ?: "Stopped") to Health.ERROR
    }
}

private fun widgetsText(n: Int) = if (n == 1) "1 widget" else "$n widgets"

/** An installed plugin's page. [onGone]: it was uninstalled. */
@Composable
internal fun PluginPage(hub: Hub, id: String, onGone: () -> Unit) {
    val pm = hub.plugins
    val e = pm.entry(id) ?: return
    val r = pm.runs[id]
    val pkg = r?.pkg
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var confirmRemove by remember(id) { mutableStateOf(false) }
    var working by remember(id) { mutableStateOf<String?>(null) }
    var error by remember(id) { mutableStateOf<String?>(null) }
    fun job(what: String, f: suspend () -> Unit) {
        working = what
        error = null
        scope.launch {
            runCatching { f() }.onFailure { error = it.message ?: it.toString() }
            working = null
        }
    }

    Detail(pluginTitle(hub, id), pkg?.description, trailing = {
        if (e.enabled) IconAction(Res.drawable.ic_restart_alt, "Restart") { pm.restart(id) }
        Switch(e.enabled, { pm.setEnabled(id, it) })
    }) {
        val state = when {
            !e.enabled -> "Off"
            r == null -> "Off"
            r.state == RunState.RUNNING && r.manifest != null -> "Running"
            r.state == RunState.RUNNING || r.state == RunState.STARTING -> "Starting"
            r.state == RunState.RESTARTING -> "Stopped"
            r.state == RunState.FAILED -> "Can't start"
            else -> "Off"
        }
        val problem = r?.error?.takeIf { e.enabled && (r.state != RunState.RUNNING || r.manifest == null) }
        DetailRow(
            state,
            problem ?: listOfNotNull(
                r?.manifest?.widgets?.size?.takeIf { e.enabled }?.let(::widgetsText),
                e.version.ifEmpty { null }?.let { "Version $it" },
                e.repo ?: "From ${e.dir}",
            ).joinToString(" · "),
            error = problem != null && r?.state != RunState.STARTING,
        ) {
            if (e.repo != null) IconAction(Res.drawable.ic_g_refresh, "Check for updates") { job("Checking") { pm.checkUpdates(force = true) } }
            if (e.previousDir != null) IconAction(Res.drawable.ic_g_undo, "Back to ${e.previousVersion?.ifEmpty { null } ?: "the previous version"}") { job("Going back") { pm.rollBack(id) } }
            IconAction(Res.drawable.ic_delete, "Uninstall") { confirmRemove = true }
        }
        e.update?.let { u ->
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.secondaryContainer).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Version ${u.version} is available", style = MaterialTheme.typography.titleMedium, color = c.onSecondaryContainer, modifier = Modifier.weight(1f))
                    FilledTonalButton({ job("Updating") { pm.update(id) } }, enabled = working == null, shapes = ButtonDefaults.shapes()) { Text("Update") }
                }
                if (u.notes.isNotBlank()) {
                    Box(Modifier.heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
                        Text(u.notes, style = MaterialTheme.typography.bodyMedium, color = c.onSecondaryContainer)
                    }
                }
            }
        }
        working?.let { Progress(it) }
        error?.let { Text(it, color = c.error) }
        if (pkg != null && pkg.settings.isNotEmpty()) {
            SectionHeader("Settings")
            val values = remember(id, pm.runs[id], pm.entries) { pm.settings(id) }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                pkg.settings.forEach { o -> SettingField(hub, id, o, values[o.key].orEmpty(), running = r.state == RunState.RUNNING) { pm.setSetting(id, o.key, it) } }
            }
            Text(
                if (pkg.liveSettings) "Changes apply right away." else "Changing a setting restarts the plugin.",
                style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp),
            )
        }
        PluginLogView(hub, id)
    }
    if (confirmRemove) {
        ConfirmDialog("Uninstall ${pluginTitle(hub, id)}?", "Uninstall", { confirmRemove = false }) {
            job("Uninstalling") { pm.uninstall(id); onGone() }
        }
    }
}

@Composable
private fun Progress(text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
    Spacer(Modifier.width(12.dp))
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One setting from the plugin's plugin.json. Text is saved with the check (each save restarts the plugin). */
@Composable
private fun SettingField(hub: Hub, id: String, o: PluginOption, value: String, running: Boolean, set: (String) -> Unit) {
    val c = MaterialTheme.colorScheme
    Column {
        when {
            o.type == "bool" -> SwitchLine(o.title, value == "true" || value == "1", description = o.description) { set(if (it) "true" else "false") }
            o.type == "choice" || o.dynamic -> Field(o.title) {
                var choices by remember(id, o.key) { mutableStateOf(o.choices) }
                var problem by remember(id, o.key) { mutableStateOf<String?>(null) }
                if (o.dynamic) LaunchedEffect(id, o.key, running) {
                    if (running) runCatching { hub.plugins.choices(id, o.key) }.onSuccess { choices = it; problem = null }.onFailure { problem = it.message }
                }
                val shown = if (choices.none { it.value == value } && value.isNotEmpty()) choices + PluginChoice(value) else choices
                Dropdown(shown.map { it.value to it.title }, value, empty = if (o.dynamic && !running) "Start the plugin to choose" else "Choose") { set(it) }
                problem?.let { Text(it, color = c.error, style = MaterialTheme.typography.bodySmall) }
                o.description?.let { Description(it) }
            }
            else -> Field(o.title) {
                var text by remember(id, o.key, value) { mutableStateOf(value) }
                val ok = o.type != "number" || text.isEmpty() || text.toDoubleOrNull() != null
                OutlinedTextField(
                    text, { text = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = true, isError = !ok,
                    shape = RoundedCornerShape(20.dp),
                    visualTransformation = if (o.type == "secret") PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                    trailingIcon = if (text != value && ok) {
                        { IconAction(Res.drawable.ic_check, "Save") { set(text) } }
                    } else null,
                )
                o.description?.let { Description(it) }
            }
        }
    }
}

@Composable
private fun Description(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
)

/** What the plugin printed lately, newest at the bottom. */
@Composable
private fun PluginLogView(hub: Hub, id: String) {
    val log = hub.plugins.log(id)
    val version by log.version.collectAsState()
    val text = remember(version) { log.text().lines().takeLast(300).joinToString("\n") }
    val clipboard = LocalClipboardManager.current
    val scroll = rememberScrollState()
    LaunchedEffect(version) { scroll.scrollTo(scroll.maxValue) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionHeader("Log")
        Spacer(Modifier.weight(1f))
        IconAction(Res.drawable.ic_g_content_copy, "Copy the log") { clipboard.setText(AnnotatedString(log.text())) }
    }
    Box(
        Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 320.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).verticalScroll(scroll).horizontalScroll(rememberScrollState()).padding(16.dp),
    ) {
        SelectionContainer {
            Text(
                text.ifEmpty { "Nothing yet" }, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Installing a plugin: from GitHub, or from a folder on this PC while making one. Also links to adding one by address. */
@Composable
internal fun InstallPlugin(hub: Hub, nav: AppNav, deck: DeckConn?) {
    val pm = hub.plugins
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var repo by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var step by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun run(f: suspend () -> String) {
        error = null
        step = "Installing"
        scope.launch {
            runCatching { f() }.onSuccess { id -> repo = ""; folder = ""; nav.openPlugin(id) }.onFailure { error = it.message ?: it.toString() }
            step = null
        }
    }
    SectionHeader("From GitHub")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            repo, { repo = it.trim().take(200); error = null }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text("owner/repo") }, shape = RoundedCornerShape(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton(
            { run { pm.installFromGitHub(repo) { step = it } } },
            enabled = step == null && dev.ryly.deck.desktop.plugins.parseRepo(repo) != null, shapes = ButtonDefaults.shapes(),
        ) { Text("Install") }
    }
    Description("Installs its latest release. Plugins run on this computer with your account's access: install only ones you trust.")
    SectionHeader("From a folder")
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            folder, { folder = it.take(1000); error = null }, Modifier.weight(1f), singleLine = true,
            placeholder = { Text("Folder with a plugin.json") }, shape = RoundedCornerShape(20.dp),
            trailingIcon = { IconAction(Res.drawable.ic_folder, "Choose a folder") { chooseFolder()?.let { folder = it } } },
        )
        Spacer(Modifier.width(8.dp))
        FilledTonalButton({ run { pm.installFromFolder(folder) } }, enabled = step == null && folder.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text("Add") }
    }
    Description("For making a plugin: it runs from that folder, and Restart picks up your changes.")
    step?.let { Progress(it) }
    error?.let { Text(it, color = c.error) }
    if (deck != null) {
        SectionHeader("By address")
        DetailRow("A plugin running elsewhere", "The deck reaches it itself, at its address on your network.") {
            IconAction(Res.drawable.ic_open_in_new, "Plugins by address") { nav.open(Integration.PLUGINS) }
        }
    }
}

/** The system's folder picker. */
private fun chooseFolder(): String? {
    val chooser = javax.swing.JFileChooser(File(System.getProperty("user.home"))).apply {
        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
        dialogTitle = "Plugin folder"
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile?.path else null
}

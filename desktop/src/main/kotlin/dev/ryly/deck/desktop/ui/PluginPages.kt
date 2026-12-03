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
import dev.ryly.deck.desktop.sys.FolderPicker
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.FieldNote
import dev.ryly.deck.ui.common.Glyph
import dev.ryly.deck.ui.common.glyph
import dev.ryly.deck.ui.common.glyphOf
import dev.ryly.deck.web.PluginChoice
import dev.ryly.deck.web.PluginOption
import kotlinx.coroutines.launch

// Installed plugins in the Integrations tab: a page for each (status, settings, updates, its log),
// and the Add plugin popup (from GitHub, a folder, or by address).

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
                o.description?.let { FieldNote(it) }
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
                o.description?.let { FieldNote(it) }
            }
        }
    }
}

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

/** Where a new plugin comes from: installed from GitHub or a folder (this desktop runs it), or reached by the deck at its address. */
enum class PluginSource(val label: String) { GITHUB("GitHub"), FOLDER("Folder"), ADDRESS("Address") }

/**
 * Adding a plugin: installing one from GitHub, from a folder on this PC while making one, or (with a
 * deck connected) adding one by address. Opened with [AppNav.addPlugin]; [App] shows it.
 */
@Composable
internal fun AddPluginDialog(hub: Hub, nav: AppNav, deck: DeckConn?, start: PluginSource, onDismiss: () -> Unit) {
    val pm = hub.plugins
    val scope = rememberCoroutineScope()
    val sources = PluginSource.entries.filter { it != PluginSource.ADDRESS || deck != null }
    var source by remember { mutableStateOf(start.takeIf { it in sources } ?: PluginSource.GITHUB) }
    var repo by remember { mutableStateOf("") }
    var folder by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var step by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Installing runs in this popup's scope: closing it stops the install.
    fun install(f: suspend () -> String) {
        error = null
        step = "Installing"
        scope.launch {
            runCatching { f() }
                .onSuccess { id -> onDismiss(); if (nav.tab == Tab.INTEGRATIONS) nav.openPlugin(id) }
                .onFailure { error = it.message ?: it.toString(); step = null }
        }
    }
    val ok = when (source) {
        PluginSource.GITHUB -> dev.ryly.deck.desktop.plugins.parseRepo(repo) != null
        PluginSource.FOLDER -> folder.isNotBlank()
        PluginSource.ADDRESS -> url.startsWith("http://") || url.startsWith("https://")
    }
    FormDialog(
        "Add plugin", { if (step == null) onDismiss() },
        action = if (source == PluginSource.GITHUB) "Install" else "Add",
        enabled = ok, busy = step != null,
        onAction = {
            when (source) {
                PluginSource.GITHUB -> install { pm.installFromGitHub(repo) { step = it } }
                PluginSource.FOLDER -> install { pm.installFromFolder(folder) }
                PluginSource.ADDRESS -> deck?.let { d ->
                    hub.send(d, PcMsg.AddPlugin(url))
                    onDismiss()
                    if (nav.tab == Tab.INTEGRATIONS) nav.open(Integration.PLUGINS)
                }
            }
        },
    ) {
        if (sources.size > 1) Choice(sources.map { it to it.label }, source) { if (step == null) { source = it; error = null } }
        when (source) {
            PluginSource.GITHUB -> {
                Field("Repository", note = "Its link, or owner/repo") {
                    OutlinedTextField(
                        repo, { repo = it.trim().take(200); error = null }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, enabled = step == null,
                        shape = RoundedCornerShape(20.dp),
                    )
                }
                FormNote("Installs its latest release. Plugins run on this computer with your account's access: install only ones you trust.")
            }
            PluginSource.FOLDER -> {
                Field("Folder", note = "The one with its plugin.json") {
                    OutlinedTextField(
                        folder, { folder = it.take(1000); error = null }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, enabled = step == null,
                        shape = RoundedCornerShape(20.dp),
                        trailingIcon = { IconAction(Res.drawable.ic_folder, "Choose a folder", enabled = step == null) {
                            scope.launch { FolderPicker.choose("Plugin folder")?.let { folder = it; error = null } }
                        } },
                    )
                }
                FormNote("For making a plugin: it runs from that folder, and Restart picks up your changes.")
            }
            PluginSource.ADDRESS -> {
                Field("Address") {
                    OutlinedTextField(
                        url, { url = it.trim() }, Modifier.fillMaxWidth().autoFocus(), singleLine = true,
                        shape = RoundedCornerShape(20.dp),
                    )
                }
                FormNote("A plugin running elsewhere. The deck reaches it itself, at its address on your network.")
            }
        }
        step?.let { FormNote(it) }
        error?.let { FormNote(it, error = true) }
    }
}


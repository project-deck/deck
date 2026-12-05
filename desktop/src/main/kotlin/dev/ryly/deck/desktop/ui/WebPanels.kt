package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.FieldNote
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.web.PluginDto
import dev.ryly.deck.web.PluginOption
import dev.ryly.deck.web.PluginWidget
import java.awt.FileDialog
import java.awt.Frame
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import javax.imageio.ImageIO

// Web widgets are set up here: endpoints, actions, headers,
// plugin options, secrets and pictures. Everything is stored on the deck; this only edits it.

private val METHODS = listOf("GET", "POST", "PUT")

/** A widget's plugin and its manifest entry, when it came from one the deck knows. */
private fun pluginOf(deck: DeckConn, w: Widget): Pair<PluginDto, PluginWidget>? {
    val url = w.opt("plugin") ?: return null
    val p = deck.plugins.find { it.url == url } ?: return null
    val pw = p.manifest?.widgets?.find { it.id == w.opt("pw") } ?: return null
    return p to pw
}

/**
 * Settings of a web widget. A plugin's widget shows only the plugin's options: its state URL,
 * actions, refresh and headers come from the plugin's manifest. Custom web widgets use summary
 * rows that open centered popups so the inspector stays compact.
 */
@Composable
fun WebFields(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    fun opt(key: String, v: String?) = set(w.withOpt(key, v?.takeIf { it.isNotBlank() }))
    val c = MaterialTheme.colorScheme
    val fromPlugin = w.opt("plugin") != null
    val plugin = pluginOf(deck, w)
    var stateDialog by remember(w.id) { mutableStateOf(false) }
    var actionDialog by remember(w.id) { mutableStateOf<Pair<String, String>?>(null) }

    deck.web.problems[w.id]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
    if (plugin != null) {
        val (p, pw) = plugin
        for (o in pw.options) OptionField(deck, w, o) { opt("o.${o.key}", it) }
        if (pw.options.isEmpty()) Text(p.manifest?.name?.ifBlank { null } ?: p.url, color = c.onSurfaceVariant)
    } else if (fromPlugin && deck.plugins.find { it.url == w.opt("plugin") }?.manifest != null) {
        Text("The plugin no longer has this widget", color = c.onSurfaceVariant)
    }

    if (!fromPlugin) {
        val url = w.opt("url")
        val stateSummary = if (url == null) {
            "Optional · JSON state source"
        } else {
            val short = url.substringAfter("://").take(36)
            val poll = w.opt("poll")
            if (poll != null) "$short · $poll" else short
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InspectorNavRow("State URL", stateSummary) { stateDialog = true }
            val kind = w.type.kind
            if (kind == Kind.BUTTON || kind == Kind.TOGGLE || kind == Kind.PROGRESS || kind == Kind.DRAWING) {
                InspectorNavRow("On press", actionSummary("press", w)) { actionDialog = "On press" to "press" }
            }
            if (w.type == WidgetType.WEB_BUTTON || w.type == WidgetType.WEB_DRAWING) {
                InspectorNavRow("On release", actionSummary("release", w)) { actionDialog = "On release" to "release" }
            }
            if (kind == Kind.SLIDER || kind == Kind.PROGRESS) {
                InspectorNavRow("On change", actionSummary("value", w)) { actionDialog = "On change" to "value" }
            }
            if (w.type == WidgetType.WEB_SLIDER || w.type == WidgetType.WEB_PROGRESS) {
                InspectorNavRow("On icon press", actionSummary("icon", w)) { actionDialog = "On icon press" to "icon" }
            }
        }
    }
    SecretsRow(deck)

    if (stateDialog) {
        WebStateDialog(w, onDismiss = { stateDialog = false }) { updated -> set(updated); stateDialog = false }
    }
    actionDialog?.let { (title, prefix) ->
        WebActionDialog(title, prefix, w, onDismiss = { actionDialog = null }) { updated -> set(updated); actionDialog = null }
    }
}

private fun actionSummary(prefix: String, w: Widget): String {
    val url = w.opt("${prefix}Url")?.takeIf { it.isNotBlank() } ?: return "Not set"
    val method = w.opt("${prefix}Method") ?: "POST"
    return "$method ${url.substringAfter("://")}"
}

@Composable
private fun WebStateDialog(w: Widget, onDismiss: () -> Unit, onSave: (Widget) -> Unit) {
    var url by remember(w.id) { mutableStateOf(w.opt("url").orEmpty()) }
    var key by remember(w.id) { mutableStateOf(w.opt("key").orEmpty()) }
    var poll by remember(w.id) { mutableStateOf(w.opt("poll").orEmpty()) }
    var headers by remember(w.id) { mutableStateOf(w.opt("headers").orEmpty()) }

    fun save() {
        val next = w
            .withOpt("url", url.trim().takeIf { it.isNotEmpty() })
            .withOpt("key", key.trim().takeIf { it.isNotEmpty() })
            .withOpt("poll", poll.trim().takeIf { it.isNotEmpty() })
            .withOpt("headers", headers.takeIf { it.isNotBlank() })
        onSave(next)
    }

    FormDialog(
        title = "State URL",
        onDismiss = onDismiss,
        action = "Save",
        enterSubmits = false,
        onAction = ::save,
    ) {
        FormNote("Optional. Polls or streams JSON state for this widget.")
        Field("State URL") {
            OutlinedTextField(url, { url = it.take(2000) }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, shape = RoundedCornerShape(20.dp))
        }
        if (url.isNotBlank()) {
            Field("Key") {
                OutlinedTextField(key, { key = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("The whole answer") }, shape = RoundedCornerShape(20.dp))
            }
            Field("Refresh every", note = "Like 30s or 5m") {
                OutlinedTextField(poll, { poll = it.take(16) }, Modifier.fillMaxWidth(), singleLine = true, shape = RoundedCornerShape(20.dp))
            }
        }
        Field("Headers", note = HEADERS_NOTE) {
            OutlinedTextField(headers, { headers = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 4, shape = RoundedCornerShape(20.dp))
        }
    }
}

@Composable
private fun WebActionDialog(title: String, prefix: String, w: Widget, onDismiss: () -> Unit, onSave: (Widget) -> Unit) {
    var method by remember(w.id, prefix) { mutableStateOf(w.opt("${prefix}Method") ?: "POST") }
    var url by remember(w.id, prefix) { mutableStateOf(w.opt("${prefix}Url").orEmpty()) }
    var body by remember(w.id, prefix) { mutableStateOf(w.opt("${prefix}Body").orEmpty()) }

    fun save() {
        val next = w
            .withOpt("${prefix}Method", if (method == "POST" || url.isBlank()) null else method)
            .withOpt("${prefix}Url", url.trim().takeIf { it.isNotEmpty() })
            .withOpt("${prefix}Body", if (method == "GET" || url.isBlank()) null else body.takeIf { it.isNotBlank() })
        onSave(next)
    }

    FormDialog(
        title = title,
        onDismiss = onDismiss,
        action = "Save",
        enterSubmits = false,
        onAction = ::save,
        secondary = {
            if (url.isNotBlank()) {
                TextButton({
                    onSave(w.withOpt("${prefix}Method", null).withOpt("${prefix}Url", null).withOpt("${prefix}Body", null))
                }) { Text("Clear") }
            }
        },
    ) {
        Field("Method") {
            Choice(METHODS.map { it to it }, method) { method = it }
        }
        Field("URL", note = if (prefix == "value") "{value} becomes the new value" else null) {
            OutlinedTextField(url, { url = it.take(2000) }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, shape = RoundedCornerShape(20.dp))
        }
        if (method != "GET") {
            Field("Body") {
                OutlinedTextField(body, { body = it.take(4000) }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 5, shape = RoundedCornerShape(20.dp))
            }
        }
    }
}

/** A source's problems, one per line, in the error color. */
@Composable
fun ProblemList(problems: List<String>) {
    val c = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.Top) {
        Ico(Res.drawable.ic_g_warning, tint = c.error, size = 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            problems.forEach { Text(it, color = c.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

private const val HEADERS_NOTE = "One per line, like Authorization: Bearer {secret:token}"

/** One plugin option, as its manifest describes it. */
@Composable
private fun OptionField(deck: DeckConn, w: Widget, o: PluginOption, set: (String?) -> Unit) {
    val value = w.opt("o.${o.key}") ?: o.default.orEmpty()
    when (o.type) {
        "bool" -> SwitchLine(o.title, value == "true" || value == "1") { set(if (it) "true" else "false") }
        "choice" -> Field(o.title) { Dropdown(o.choices.map { it.value to it.title }, value) { set(it) } }
        "secret" -> Field(o.title) {
            Dropdown(deck.secrets.map { "secret:$it" to it }, value, empty = "Choose a secret") { set(it) }
        }
        else -> LocalText(o.title, w.id, value, 500) { set(it) }
    }
}

@Composable
internal fun Dropdown(options: List<Pair<String, String>>, selected: String, empty: String = "Choose", onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Column {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { open = true }.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(options.find { it.first == selected }?.second ?: empty, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Ico(Res.drawable.ic_g_expand_more)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp)) {
            options.forEach { (value, title) -> DropdownMenuItem({ Text(title) }, { onPick(value); open = false }) }
        }
    }
}

/** Secrets stored on the deck, as a link to where they're managed (Integrations). */
@Composable
private fun SecretsRow(deck: DeckConn) {
    val nav = LocalAppNav.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { nav.open(Integration.SECRETS) }.padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Res.drawable.ic_g_lock)
        Spacer(Modifier.width(12.dp))
        Text("Secrets", modifier = Modifier.weight(1f))
        Text("${deck.secrets.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A picture: an uploaded image, or a URL (an image, or JSON with an `image`), and how it fits. */
@Composable
fun PictureFields(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    fun opt(key: String, v: String?) = set(w.withOpt(key, v?.takeIf { it.isNotBlank() }))
    var error by remember(w.id) { mutableStateOf<String?>(null) }
    val src = w.opt("src").orEmpty()
    deck.web.problems[w.id]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
    // A plugin's picture: the plugin decides what it shows, the user only how it fits.
    if (w.opt("plugin") != null) {
        pluginOf(deck, w)?.let { (p, pw) -> for (o in pw.options) OptionField(deck, w, o) { opt("o.${o.key}", it) } }
        Field("Fit") { Choice(listOf("cover" to "Cover", "contain" to "Contain", "fill" to "Fill"), w.opt("fit") ?: "cover") { opt("fit", if (it == "cover") null else it) } }
        return
    }
    FilledTonalButton(
        {
            error = null
            val bytes = chooseImage() ?: return@FilledTonalButton
            if (bytes.isEmpty()) error = "Not an image the deck can show" else hub.send(deck, PcMsg.SetImage(w.id, Base64.getEncoder().encodeToString(bytes)))
        },
        shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth(),
    ) { Ico(Res.drawable.ic_g_upload, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Upload image") }
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    LocalText("Image URL", w.id, if (src.startsWith("file:")) "" else src, 2000) { opt("src", it) }
    Field("Fit") { Choice(listOf("cover" to "Cover", "contain" to "Contain", "fill" to "Fill"), w.opt("fit") ?: "cover") { opt("fit", if (it == "cover") null else it) } }
    if (!src.startsWith("file:") && src.isNotBlank()) {
        var extraDialog by remember(w.id) { mutableStateOf(false) }
        val extraSummary = buildList {
            w.opt("poll")?.let { add("Every $it") }
            if (w.opt("headers") != null) add("Headers")
        }.ifEmpty { listOf("Default") }.joinToString(" · ")
        InspectorNavRow("Refresh & headers", extraSummary) { extraDialog = true }
        SecretsRow(deck)
        if (extraDialog) {
            var poll by remember(w.id) { mutableStateOf(w.opt("poll").orEmpty()) }
            var headers by remember(w.id) { mutableStateOf(w.opt("headers").orEmpty()) }
            FormDialog(
                title = "Refresh & headers",
                onDismiss = { extraDialog = false },
                action = "Save",
                enterSubmits = false,
                onAction = {
                    set(
                        w.withOpt("poll", poll.trim().takeIf { it.isNotEmpty() })
                            .withOpt("headers", headers.takeIf { it.isNotBlank() }),
                    )
                    extraDialog = false
                },
            ) {
                Field("Refresh every", note = "Like 10s or 5m") {
                    OutlinedTextField(poll, { poll = it.take(16) }, Modifier.fillMaxWidth().autoFocus(), singleLine = true, shape = RoundedCornerShape(20.dp))
                }
                Field("Headers", note = HEADERS_NOTE) {
                    OutlinedTextField(headers, { headers = it.take(2000) }, Modifier.fillMaxWidth(), singleLine = false, maxLines = 4, shape = RoundedCornerShape(20.dp))
                }
            }
        }
    }
}

/**
 * Asks for an image file. Null if cancelled, empty if it isn't one. Big images are scaled down to
 * 1920 px (the deck's screen) before they're sent.
 */
private fun chooseImage(): ByteArray? {
    val d = FileDialog(null as Frame?, "Choose image", FileDialog.LOAD)
    d.setFilenameFilter { _, n -> n.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") }
    d.isVisible = true
    val f = d.files.firstOrNull() ?: return null
    return runCatching { prepareImage(f) }.getOrNull() ?: ByteArray(0)
}

private const val MAX_SEND = 6 * 1024 * 1024

private fun prepareImage(f: File): ByteArray? {
    val bytes = f.readBytes()
    val img = ImageIO.read(f)
    if (img == null) return bytes.takeIf { it.size <= MAX_SEND && f.extension.lowercase() == "webp" } // ImageIO can't read WebP; the deck can
    if (bytes.size <= MAX_SEND && maxOf(img.width, img.height) <= 1920) return bytes
    val scale = minOf(1.0, 1920.0 / maxOf(img.width, img.height))
    val out = java.awt.image.BufferedImage((img.width * scale).toInt().coerceAtLeast(1), (img.height * scale).toInt().coerceAtLeast(1), if (img.colorModel.hasAlpha()) java.awt.image.BufferedImage.TYPE_INT_ARGB else java.awt.image.BufferedImage.TYPE_INT_RGB)
    out.createGraphics().apply {
        setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        drawImage(img, 0, 0, out.width, out.height, null)
        dispose()
    }
    return ByteArrayOutputStream().also { ImageIO.write(out, if (img.colorModel.hasAlpha()) "png" else "jpg", it) }.toByteArray()
}

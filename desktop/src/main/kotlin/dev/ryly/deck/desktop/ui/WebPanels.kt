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
import dev.ryly.deck.data.PictureFit
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.WebAction
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Field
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
private fun pluginOf(deck: DeckConn, src: Source?): Pair<PluginDto, PluginWidget>? {
    val (url, wid) = when (src) {
        is Source.Web -> (src.plugin ?: return null) to (src.pluginWidget ?: return null)
        is Source.Picture -> (src.plugin ?: return null) to (src.pluginWidget ?: return null)
        else -> return null
    }
    val p = deck.plugins.find { it.url == url } ?: return null
    val pw = p.manifest?.widgets?.find { it.id == wid } ?: return null
    return p to pw
}

private enum class WebActionSlot(val title: String) {
    PRESS("On press"),
    RELEASE("On release"),
    VALUE("On change"),
    ICON("On icon press"),
}

/**
 * Settings of a web widget. A plugin's widget shows only the plugin's options: its state URL,
 * actions, refresh and headers come from the plugin's manifest. Custom web widgets use summary
 * rows that open centered popups so the inspector stays compact.
 */
@Composable
fun WebFields(hub: Hub, deck: DeckConn, w: Widget, set: (Widget) -> Unit) {
    val src = w.visual.primarySource as? Source.Web ?: return
    fun updateSrc(next: Source.Web) = set(w.copy(visual = w.visual.withPrimarySource(next)))
    val c = MaterialTheme.colorScheme
    val fromPlugin = src.plugin != null
    val plugin = pluginOf(deck, src)
    var stateDialog by remember(w.id) { mutableStateOf(false) }
    var actionDialog by remember(w.id) { mutableStateOf<WebActionSlot?>(null) }

    deck.web.problems[src.stateKey()]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
    if (plugin != null) {
        val (p, pw) = plugin
        for (o in pw.options) OptionField(deck, w.id, src.options[o.key], o) { v ->
            val nextOpts = if (v.isNullOrBlank()) src.options - o.key else src.options + (o.key to v)
            updateSrc(src.copy(options = nextOpts))
        }
        if (pw.options.isEmpty()) Text(p.manifest?.name?.ifBlank { null } ?: p.url, color = c.onSurfaceVariant)
    } else if (fromPlugin && deck.plugins.find { it.url == src.plugin }?.manifest != null) {
        Text("The plugin no longer has this widget", color = c.onSurfaceVariant)
    }

    if (!fromPlugin) {
        val url = src.url.takeIf { it.isNotBlank() }
        val stateSummary = if (url == null) {
            "Optional · JSON state source"
        } else {
            val short = url.substringAfter("://").take(36)
            val poll = src.poll
            if (poll != null) "$short · $poll" else short
        }
        val v = w.visual
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            InspectorNavRow("State URL", stateSummary) { stateDialog = true }
            if (v is Visual.Button || v is Visual.Toggle || v is Visual.Meter || v is Visual.Drawing) {
                InspectorNavRow("On press", actionSummary(src.onPress)) { actionDialog = WebActionSlot.PRESS }
            }
            if (v is Visual.Button || v is Visual.Drawing) {
                InspectorNavRow("On release", actionSummary(src.onRelease)) { actionDialog = WebActionSlot.RELEASE }
            }
            if (v is Visual.Slider || v is Visual.Meter) {
                InspectorNavRow("On change", actionSummary(src.onValue)) { actionDialog = WebActionSlot.VALUE }
                InspectorNavRow("On icon press", actionSummary(src.onIconPress)) { actionDialog = WebActionSlot.ICON }
            }
        }
    }
    SecretsRow(deck)

    if (stateDialog) {
        WebStateDialog(w.id, src, onDismiss = { stateDialog = false }) { updated -> updateSrc(updated); stateDialog = false }
    }
    actionDialog?.let { slot ->
        val existing = when (slot) {
            WebActionSlot.PRESS -> src.onPress
            WebActionSlot.RELEASE -> src.onRelease
            WebActionSlot.VALUE -> src.onValue
            WebActionSlot.ICON -> src.onIconPress
        }
        WebActionDialog(slot, w.id, existing, onDismiss = { actionDialog = null }) { updated ->
            val next = when (slot) {
                WebActionSlot.PRESS -> src.copy(onPress = updated)
                WebActionSlot.RELEASE -> src.copy(onRelease = updated)
                WebActionSlot.VALUE -> src.copy(onValue = updated)
                WebActionSlot.ICON -> src.copy(onIconPress = updated)
            }
            updateSrc(next)
            actionDialog = null
        }
    }
}

private fun actionSummary(a: WebAction?): String {
    if (a == null || a.url.isBlank()) return "Not set"
    return "${a.method} ${a.url.substringAfter("://")}"
}

@Composable
private fun WebStateDialog(wid: Long, src: Source.Web, onDismiss: () -> Unit, onSave: (Source.Web) -> Unit) {
    var url by remember(wid) { mutableStateOf(src.url) }
    var key by remember(wid) { mutableStateOf(src.key.orEmpty()) }
    var poll by remember(wid) { mutableStateOf(src.poll.orEmpty()) }
    var headers by remember(wid) { mutableStateOf(src.headers.orEmpty()) }

    fun save() {
        onSave(
            src.copy(
                url = url.trim(),
                key = key.trim().takeIf { it.isNotEmpty() },
                poll = poll.trim().takeIf { it.isNotEmpty() },
                headers = headers.takeIf { it.isNotBlank() },
            ),
        )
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
private fun WebActionDialog(slot: WebActionSlot, wid: Long, existing: WebAction?, onDismiss: () -> Unit, onSave: (WebAction?) -> Unit) {
    var method by remember(wid, slot) { mutableStateOf(existing?.method ?: "POST") }
    var url by remember(wid, slot) { mutableStateOf(existing?.url.orEmpty()) }
    var body by remember(wid, slot) { mutableStateOf(existing?.body.orEmpty()) }

    fun save() {
        val trimmed = url.trim()
        val next = if (trimmed.isEmpty()) null else WebAction(
            method = method,
            url = trimmed,
            body = if (method == "GET") null else body.takeIf { it.isNotBlank() },
        )
        onSave(next)
    }

    FormDialog(
        title = slot.title,
        onDismiss = onDismiss,
        action = "Save",
        enterSubmits = false,
        onAction = ::save,
        secondary = {
            if (url.isNotBlank()) {
                TextButton({ onSave(null) }) { Text("Clear") }
            }
        },
    ) {
        Field("Method") {
            Choice(METHODS.map { it to it }, method) { method = it }
        }
        Field("URL", note = if (slot == WebActionSlot.VALUE) "{value} becomes the new value" else null) {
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
private fun OptionField(deck: DeckConn, wid: Long, current: String?, o: PluginOption, set: (String?) -> Unit) {
    val value = current ?: o.default.orEmpty()
    when (o.type) {
        "bool" -> SwitchLine(o.title, value == "true" || value == "1") { set(if (it) "true" else "false") }
        "choice" -> Field(o.title) { Dropdown(o.choices.map { it.value to it.title }, value) { set(it) } }
        "secret" -> Field(o.title) {
            Dropdown(deck.secrets.map { "secret:$it" to it }, value, empty = "Choose a secret") { set(it) }
        }
        else -> LocalText(o.title, wid, value, 500) { set(it) }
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
    val v = w.visual as? Visual.Picture ?: return
    val src = v.source
    fun update(next: Visual.Picture) = set(w.copy(visual = next))
    var error by remember(w.id) { mutableStateOf<String?>(null) }
    deck.web.problems[src.stateKey()]?.takeIf { it.isNotEmpty() }?.let { ProblemList(it) }
    // A plugin's picture: the plugin decides what it shows, the user only how it fits.
    if (src.plugin != null) {
        pluginOf(deck, src)?.let { (_, pw) ->
            for (o in pw.options) OptionField(deck, w.id, src.options[o.key], o) { valStr ->
                val nextOpts = if (valStr.isNullOrBlank()) src.options - o.key else src.options + (o.key to valStr)
                update(v.copy(source = src.copy(options = nextOpts)))
            }
        }
        Field("Fit") { Choice(PictureFit.entries.map { it to it.title }, v.fit) { update(v.copy(fit = it)) } }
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
    LocalText("Image URL", w.id, if (src.src.startsWith("file:")) "" else src.src, 2000) { update(v.copy(source = src.copy(src = it))) }
    Field("Fit") { Choice(PictureFit.entries.map { it to it.title }, v.fit) { update(v.copy(fit = it)) } }
    if (!src.src.startsWith("file:") && src.src.isNotBlank()) {
        var extraDialog by remember(w.id) { mutableStateOf(false) }
        val extraSummary = buildList {
            src.poll?.let { add("Every $it") }
            if (src.headers != null) add("Headers")
        }.ifEmpty { listOf("Default") }.joinToString(" · ")
        InspectorNavRow("Refresh & headers", extraSummary) { extraDialog = true }
        SecretsRow(deck)
        if (extraDialog) {
            var poll by remember(w.id) { mutableStateOf(src.poll.orEmpty()) }
            var headers by remember(w.id) { mutableStateOf(src.headers.orEmpty()) }
            FormDialog(
                title = "Refresh & headers",
                onDismiss = { extraDialog = false },
                action = "Save",
                enterSubmits = false,
                onAction = {
                    update(
                        v.copy(
                            source = src.copy(
                                poll = poll.trim().takeIf { it.isNotEmpty() },
                                headers = headers.takeIf { it.isNotBlank() },
                            ),
                        ),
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

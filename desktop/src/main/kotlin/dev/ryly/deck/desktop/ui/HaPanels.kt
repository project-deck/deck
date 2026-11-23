package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.Widget
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.GLYPHS
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.iconRes
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.haAuthorizeUrl
import dev.ryly.deck.web.haBaseUrl
import dev.ryly.deck.web.haEntity
import dev.ryly.deck.web.haIcon
import dev.ryly.deck.web.haInstance
import dev.ryly.deck.web.haView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.security.SecureRandom

// Home Assistant in the desktop editor: connecting one or more instances on the deck (found on the
// network or typed, then a sign-in in the browser or a token), HA widget settings, and entity picker.
// The deck keeps the connections and credentials; this only sets them up.

private sealed interface HaStep {
    data object Manage : HaStep
    data class Choose(val targetId: String? = null) : HaStep
    data class SignIn(val url: String, val targetId: String? = null) : HaStep
    data class Token(val url: String, val targetId: String? = null) : HaStep
    data class Waiting(val url: String, val targetId: String?, val prevCount: Int) : HaStep
}

/** Managing and adding Home Assistant instances on the deck. */
@Composable
fun HaSetupDialog(hub: Hub, deck: DeckConn, onDismiss: () -> Unit) {
    val s = deck.ha
    val instances = s.allInstances
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var step by remember { mutableStateOf<HaStep>(if (instances.isNotEmpty()) HaStep.Manage else HaStep.Choose()) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }

    fun next(input: String, targetId: String?) {
        val base = haBaseUrl(input) ?: run { error = "That isn't an address"; return }
        error = null; busy = true
        scope.launch {
            probe(base).onSuccess { step = HaStep.SignIn(base, targetId) }.onFailure { error = it.message }
            busy = false
        }
    }

    // While waiting for the deck to finish signing in, watch for the new/updated instance or an error.
    LaunchedEffect(step, s) {
        val w = step as? HaStep.Waiting ?: return@LaunchedEffect
        val matched = if (w.targetId != null) {
            instances.find { it.id == w.targetId && it.state != "error" }
        } else {
            instances.find { it.url.equals(w.url, ignoreCase = true) }?.takeIf { instances.size > w.prevCount || it.connected }
        }
        when {
            matched != null -> { error = null; step = HaStep.Manage }
            s.error != null -> { error = s.error; step = HaStep.Choose(w.targetId) }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Home Assistant") },
        text = {
            Column(Modifier.width(440.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val st = step) {
                    HaStep.Manage -> {
                        if (instances.isEmpty()) {
                            Text("No Home Assistant servers connected.", color = c.onSurfaceVariant)
                        } else {
                            instances.forEach { inst ->
                                Row(
                                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Ico(Res.drawable.ic_home)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(inst.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            when (inst.state) {
                                                "connected" -> inst.url.substringAfter("://")
                                                "connecting" -> "Connecting"
                                                else -> inst.error ?: "Not connected"
                                            },
                                            color = if (inst.state == "error") c.error else c.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (inst.state == "error") {
                                        IconAction(Res.drawable.ic_g_sync, "Sign in again") {
                                            address = inst.url.substringAfter("://")
                                            error = null
                                            step = HaStep.SignIn(inst.url, inst.id)
                                        }
                                    }
                                    IconAction(Res.drawable.ic_delete, "Sign out") {
                                        hub.send(deck, PcMsg.HaSignOut(inst.id))
                                    }
                                }
                            }
                        }
                        FilledTonalButton(
                            { address = ""; error = null; step = HaStep.Choose() },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Ico(Res.drawable.ic_add, size = 18.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Add Home Assistant")
                        }
                    }
                    is HaStep.Choose -> {
                        val configuredUrls = instances.map { it.url.lowercase() }.toSet()
                        s.found.filter { it.url.lowercase() !in configuredUrls }.forEach { f ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable(enabled = !busy) { next(f.url, st.targetId) }.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Ico(Res.drawable.ic_home)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(f.name)
                                    Text(f.url, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        OutlinedTextField(
                            address, { address = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("homeassistant.local:8123") }, shape = RoundedCornerShape(20.dp),
                        )
                    }
                    is HaStep.SignIn -> {
                        Text(st.url.substringAfter("://"), style = MaterialTheme.typography.titleMedium)
                        if (busy) Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(12.dp))
                            Text("Sign in in your browser", color = c.onSurfaceVariant)
                        }
                    }
                    is HaStep.Token -> {
                        Text(st.url.substringAfter("://"), style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(
                            token, { token = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
                            placeholder = { Text("Long-lived access token") },
                            visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(20.dp),
                        )
                    }
                    is HaStep.Waiting -> Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                error?.let { Text(it, color = c.error) }
            }
        },
        confirmButton = {
            when (val st = step) {
                HaStep.Manage -> TextButton(onDismiss) { Text("Done") }
                is HaStep.Choose -> TextButton({ next(address, st.targetId) }, enabled = address.isNotBlank() && !busy) { Text("Next") }
                is HaStep.SignIn -> {
                    FilledTonalButton(
                        {
                            error = null; busy = true
                            scope.launch {
                                runCatching { browserSignIn(st.url) }
                                    .onSuccess { (client, code) ->
                                        step = HaStep.Waiting(st.url, st.targetId, instances.size)
                                        hub.send(deck, PcMsg.HaLogin(st.url, client, code, st.targetId))
                                    }
                                    .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = it.message }
                                busy = false
                            }
                        },
                        enabled = !busy, shapes = ButtonDefaults.shapes(),
                    ) { Text("Sign in with browser") }
                }
                is HaStep.Token -> TextButton(
                    {
                        hub.send(deck, PcMsg.SetHa(st.url, token, st.targetId))
                        token = ""; error = null
                        step = HaStep.Waiting(st.url, st.targetId, instances.size)
                    },
                    enabled = token.isNotEmpty(),
                ) { Text("Connect") }
                is HaStep.Waiting -> {}
            }
        },
        dismissButton = {
            Row {
                when (val st = step) {
                    HaStep.Manage -> {}
                    is HaStep.Choose -> {
                        if (instances.isNotEmpty()) TextButton({ error = null; step = HaStep.Manage }) { Text("Back") }
                        else TextButton(onDismiss) { Text("Cancel") }
                    }
                    is HaStep.SignIn -> {
                        TextButton({ step = HaStep.Token(st.url, st.targetId) }) { Text("Use a token") }
                        TextButton({ step = if (st.targetId != null) HaStep.Manage else HaStep.Choose(st.targetId); busy = false }) { Text("Back") }
                    }
                    is HaStep.Token -> TextButton({ step = HaStep.SignIn(st.url, st.targetId) }) { Text("Back") }
                    is HaStep.Waiting -> TextButton(onDismiss) { Text("Cancel") }
                }
            }
        },
    )
}

/** Checks from here that [base] is a Home Assistant (its login providers answer). */
private suspend fun probe(base: String): Result<Unit> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URI("$base/auth/providers").toURL().openConnection() as HttpURLConnection
        conn.connectTimeout = 5000; conn.readTimeout = 5000
        try {
            if (conn.responseCode != 200) throw java.io.IOException("Not Home Assistant (HTTP ${conn.responseCode})")
        } finally { conn.disconnect() }
    }.recoverCatching {
        val host = base.substringAfter("://").substringBefore('/')
        throw java.io.IOException(
            when (it) {
                is java.net.UnknownHostException -> "Can't find $host"
                is java.net.ConnectException, is SocketTimeoutException -> "Can't reach $host"
                is javax.net.ssl.SSLException -> "$host's certificate isn't trusted"
                else -> it.message ?: "Can't reach $host"
            },
        )
    }
}

/**
 * Opens HA's login page in the browser with a redirect to a port on this machine, and waits for it.
 * Returns the client id used and the code, which the deck exchanges for its own tokens.
 */
private suspend fun browserSignIn(base: String): Pair<String, String> = withContext(Dispatchers.IO) {
    ServerSocket(0, 4, InetAddress.getLoopbackAddress()).use { server ->
        val client = "http://127.0.0.1:${server.localPort}/"
        val redirect = "http://127.0.0.1:${server.localPort}/signed-in"
        val state = ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
        openBrowser(haAuthorizeUrl(base, client, redirect, state))
        server.soTimeout = 500
        val deadline = System.currentTimeMillis() + 10 * 60_000
        while (isActive && System.currentTimeMillis() < deadline) {
            val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
            socket.use { sock ->
                sock.soTimeout = 5000
                val line = sock.getInputStream().bufferedReader().readLine().orEmpty() // GET /signed-in?code=…&state=… HTTP/1.1
                val target = line.split(' ').getOrNull(1).orEmpty()
                val query = target.substringAfter('?', "").split('&').filter { '=' in it }
                    .associate { URLDecoder.decode(it.substringBefore('='), "UTF-8") to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                val ok = target.startsWith("/signed-in") && query["state"] == state && query["code"] != null
                val body = if (ok) "<!doctype html><meta charset=utf-8><title>Deck</title><body style=\"font:16px sans-serif;background:#111;color:#eee;padding:48px\">Signed in. You can close this tab.</body>" else "Not found"
                val out = sock.getOutputStream()
                out.write("HTTP/1.1 ${if (ok) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
                out.flush()
                if (ok) return@withContext client to query.getValue("code")
            }
        }
        throw java.io.IOException("The sign-in timed out")
    }
}

private fun openBrowser(url: String) {
    val viaAwt = runCatching {
        val d = java.awt.Desktop.getDesktop()
        if (!d.isSupported(java.awt.Desktop.Action.BROWSE)) error("unsupported")
        d.browse(URI(url))
    }.isSuccess
    if (!viaAwt) ProcessBuilder("xdg-open", url).start()
}

// --- widget settings ---------------------------------------------------------------------------

/** An HA widget's settings: its entity (with a picker), a meter's range, and advanced overrides. */
@Composable
fun HaFields(hub: Hub, deck: DeckConn, w: Widget, st: EditorState, set: (Widget) -> Unit) {
    fun opt(key: String, v: String?) = set(w.withOpt(key, v?.takeIf { it.isNotBlank() }))
    val c = MaterialTheme.colorScheme
    val view = w.type.haView ?: return
    var setup by remember { mutableStateOf(false) }
    var picking by remember(w.id) { mutableStateOf(false) }
    LaunchedEffect(st.pickEntity) { if (st.pickEntity == w.id) { st.pickEntity = null; if (deck.ha.configured) picking = true else setup = true } }
    if (!deck.ha.configured) {
        FilledTonalButton({ setup = true }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Ico(Res.drawable.ic_home, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Connect Home Assistant")
        }
    } else {
        val inst = deck.ha.instance(w.haInstance)
        val entity = w.haEntity
        val known = deck.haEntitiesFor(inst?.id).entities.find { it.id == entity }
        // Until the entity list arrives, the name HA sent with the widget's state.
        val name = known?.name ?: deck.web.states[w.id]?.label?.takeIf { view != dev.ryly.deck.web.HaView.VALUE && entity != null }
        LaunchedEffect(entity, inst?.id, inst?.connected) {
            if (entity != null && known == null && inst?.connected == true) hub.send(deck, PcMsg.HaListEntities(inst.id))
        }
        Field("Entity") {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh).clickable { picking = true }.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(entity?.let { GLYPHS[haIcon(it, view)] } ?: Res.drawable.ic_add, tint = c.onSurface)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name ?: entity ?: "Choose entity", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = buildList {
                        if (deck.ha.allInstances.size > 1 && inst != null) add(inst.displayName)
                        if (entity != null && name != null) add(entity)
                    }.joinToString(" · ")
                    if (subtitle.isNotEmpty()) Text(subtitle, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Ico(Res.drawable.ic_g_expand_more, tint = c.onSurfaceVariant)
            }
        }
        if (w.id in deck.web.offline) {
            Text(
                when {
                    inst == null -> "Home Assistant instance removed"
                    inst.connected -> "Not available in Home Assistant"
                    else -> inst.error ?: "Not connected"
                },
                color = c.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    if (w.type.kind == Kind.PROGRESS) {
        Field("Range") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((key, hint) in listOf("min" to "Min", "max" to "Max", "unit" to "Unit")) {
                    Column(Modifier.weight(1f)) { LocalText(null, w.id, w.opt(key).orEmpty(), 8, placeholder = hint) { opt(key, it) } }
                }
            }
        }
    }
    // Advanced: a service call of your own instead of the default, and a template over the state.
    var advanced by remember(w.id) { mutableStateOf(w.opt("service") != null || w.opt("template") != null) }
    SwitchLine("Advanced", advanced) { advanced = it }
    if (advanced) {
        if (view.type.kind != Kind.LABEL && view.type.kind != Kind.PROGRESS) {
            LocalText("Service", w.id, w.opt("service").orEmpty(), 200, placeholder = "Default") { opt("service", it.trim()) }
            if (w.opt("service") != null) {
                LocalText("Data", w.id, w.opt("data").orEmpty(), 4000, placeholder = "{\"entity_id\": \"${w.haEntity ?: "light.x"}\"}", singleLine = false) { opt("data", it) }
            }
        }
        LocalText("Template", w.id, w.opt("template").orEmpty(), 4000, placeholder = "{{ {\"label\": states('sensor.x')} | tojson }}", singleLine = false) { opt("template", it) }
    }
    if (setup) HaSetupDialog(hub, deck) { setup = false }
    if (picking) EntityPickerDialog(hub, deck, w, onDismiss = { picking = false }) { instanceId, e ->
        val updated = w.let { if (instanceId != null) it.withOpt("ha", instanceId) else it }
            .withOpt("entity", e.id)
            .withOpt("defIcon", haIcon(e.id, view))
        set(updated)
        picking = false
    }
}

/** The entities that suit [w]'s type, by area, with search (and instance selector when >1 HA). */
@Composable
private fun EntityPickerDialog(hub: Hub, deck: DeckConn, w: Widget, onDismiss: () -> Unit, onPick: (String?, HaEntity) -> Unit) {
    val view = w.type.haView ?: return
    val c = MaterialTheme.colorScheme
    val instances = deck.ha.allInstances
    var activeId by remember(w.id) {
        mutableStateOf(w.haInstance?.takeIf { id -> instances.any { it.id == id } } ?: instances.firstOrNull()?.id)
    }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    val list = deck.haEntitiesFor(activeId)
    LaunchedEffect(activeId) {
        loading = true
        hub.send(deck, PcMsg.HaListEntities(activeId))
    }
    LaunchedEffect(list, activeId) { if (list.entities.isNotEmpty() || list.error != null) loading = false }
    LaunchedEffect(activeId) { kotlinx.coroutines.delay(15_000); loading = false }
    val q = query.trim()
    val results = list.entities.filter { view.key in it.views && (q.isEmpty() || q.split(' ').all { p -> "${it.name} ${it.id} ${it.area.orEmpty()}".contains(p, ignoreCase = true) }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose entity") },
        text = {
            Column(Modifier.width(520.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (instances.size > 1) {
                    Choice(instances.map { it.id to it.displayName }, activeId ?: instances.first().id) { activeId = it }
                }
                OutlinedTextField(
                    query, { query = it.take(40) }, Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search") }, leadingIcon = { Ico(Res.drawable.ic_search) }, shape = CircleShape,
                )
                Box(Modifier.fillMaxWidth().height(440.dp)) {
                    when {
                        results.isEmpty() && loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        results.isEmpty() && list.error != null -> Text(list.error!!, color = c.error, modifier = Modifier.align(Alignment.Center))
                        results.isEmpty() -> Ico(Res.drawable.ic_search, Modifier.align(Alignment.Center), tint = c.onSurfaceVariant, size = 48.dp)
                        else -> LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            var area: String? = "\u0000"
                            results.forEach { e ->
                                if (e.area != area) {
                                    area = e.area
                                    item(key = "area:${e.area}") {
                                        Text(e.area ?: "No area", style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp))
                                    }
                                }
                                item(key = "${activeId}:${e.id}") {
                                    val sel = e.id == w.haEntity && (w.haInstance == null || w.haInstance == activeId)
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (sel) c.secondaryContainer else c.surfaceContainerHigh)
                                            .clickable { onPick(activeId, e) }.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(GLYPHS[haIcon(e.id, view)] ?: view.type.iconRes, tint = c.onSurfaceVariant)
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(e.id, color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(e.state, color = c.onSurfaceVariant, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

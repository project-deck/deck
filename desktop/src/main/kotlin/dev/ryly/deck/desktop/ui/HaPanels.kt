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
import androidx.compose.foundation.lazy.items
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
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.Item
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.minH
import dev.ryly.deck.data.minW
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.toLiveState
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.protocol.PcMsg
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Field
import dev.ryly.deck.ui.common.GLYPHS
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.PresetEditorContent
import dev.ryly.deck.ui.common.aiProviderIcon
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.bestVisualForHa
import dev.ryly.deck.web.haAuthorizeUrl
import dev.ryly.deck.web.haBaseUrl
import dev.ryly.deck.web.haIcon
import dev.ryly.deck.web.suggestItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

// Home Assistant in the desktop editor: the deck's servers, adding one in a popup (found on the
// network or typed, then a sign-in in the browser or a token), HA widget settings, and entity picker.
// The deck keeps the connections and credentials; this only sets them up.

private sealed interface HaStep {
    data class Choose(val targetId: String? = null) : HaStep
    data class SignIn(val url: String, val targetId: String? = null) : HaStep
    data class Token(val url: String, val targetId: String? = null) : HaStep
    data class Waiting(val url: String, val targetId: String?, val prevCount: Int) : HaStep
}

/** The Integrations tab's Home Assistant page: each server on the deck, and Add server. */
@Composable
fun HaSetup(hub: Hub, deck: DeckConn) {
    val instances = deck.ha.allInstances
    val c = MaterialTheme.colorScheme
    // The Add server popup, open on this step (a sign-in again starts at its sign-in).
    var adding by remember(deck.id) { mutableStateOf<HaStep?>(null) }
    var signingOut by remember(deck.id) { mutableStateOf<dev.ryly.deck.web.HaInstanceStatus?>(null) }

    signingOut?.let { inst ->
        ConfirmDialog("Sign out of ${inst.displayName}?", "Sign out", { signingOut = null }) { hub.send(deck, PcMsg.HaSignOut(inst.id)) }
    }
    adding?.let { start -> HaAddDialog(hub, deck, start) { adding = null } }
    instances.forEach { inst ->
        DetailRow(
            inst.displayName,
            when (inst.state) {
                "connected" -> inst.url.substringAfter("://")
                "connecting" -> "Connecting"
                else -> inst.error ?: "Not connected"
            },
            error = inst.state == "error",
        ) {
            if (inst.state == "error") IconAction(Res.drawable.ic_g_sync, "Sign in again") { adding = HaStep.SignIn(inst.url, inst.id) }
            IconAction(Res.drawable.ic_delete, "Sign out") { signingOut = inst }
        }
    }
    Row { AddButton("Add server") { adding = HaStep.Choose() } }
}

/**
 * Adding a Home Assistant server to the deck, in a popup: found on the network or typed, checked
 * from here, then a sign-in in the browser or a token, which the deck finishes itself.
 */
@Composable
private fun HaAddDialog(hub: Hub, deck: DeckConn, start: HaStep, onDismiss: () -> Unit) {
    val s = deck.ha
    val instances = s.allInstances
    // Runs in this popup's scope, so closing it stops a check or a browser sign-in (which would
    // otherwise keep its loopback server listening for 10 minutes).
    val scope = rememberCoroutineScope()
    val c = MaterialTheme.colorScheme
    var step by remember { mutableStateOf(start) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf((start as? HaStep.SignIn)?.url?.substringAfter("://").orEmpty()) }
    var token by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    fun stop() { job?.cancel(); job = null; busy = false }
    fun go(to: HaStep) { stop(); error = null; step = to }

    fun next(input: String, targetId: String?) {
        val base = haBaseUrl(input) ?: run { error = "That isn't an address"; return }
        stop()
        error = null; busy = true
        job = scope.launch {
            probe(base).onSuccess { step = HaStep.SignIn(base, targetId) }.onFailure { error = it.message }
            if (isActive) busy = false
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
            matched != null -> onDismiss()
            s.error != null -> { error = s.error; step = HaStep.Choose(w.targetId) }
        }
    }

    val errorNote: @Composable () -> Unit = { error?.let { FormNote(it, error = true) } }
    when (val st = step) {
        is HaStep.Choose -> FormDialog(
            "Add server", onDismiss, action = "Next", enabled = address.isNotBlank(), busy = busy,
            onAction = { next(address, st.targetId) },
        ) {
            val configuredUrls = instances.map { it.url.lowercase() }.toSet()
            s.found.filter { it.url.lowercase() !in configuredUrls }.forEach { f ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHighest).clickable(enabled = !busy) { next(f.url, st.targetId) }.padding(14.dp),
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
            Field("Address", note = "Usually homeassistant.local:8123") {
                OutlinedTextField(
                    address, { address = it.trim(); error = null }, Modifier.fillMaxWidth().autoFocus(), singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                )
            }
            errorNote()
        }
        is HaStep.SignIn -> FormDialog(
            st.url.substringAfter("://"), onDismiss, action = "Sign in with browser", busy = busy, enterSubmits = false,
            onAction = {
                stop()
                error = null; busy = true
                job = scope.launch {
                    runCatching { browserSignIn(st.url) }
                        .onSuccess { (client, code) ->
                            step = HaStep.Waiting(st.url, st.targetId, instances.size)
                            hub.send(deck, PcMsg.HaLogin(st.url, client, code, st.targetId))
                        }
                        .onFailure { if (it !is kotlinx.coroutines.CancellationException) error = it.message }
                    if (isActive) busy = false
                }
            },
            secondary = {
                if (st.targetId == null) TextButton({ go(HaStep.Choose()) }) { Text("Back") }
                TextButton({ go(HaStep.Token(st.url, st.targetId)) }) { Text("Use a token") }
            },
        ) {
            if (busy) FormNote("Sign in in your browser")
            errorNote()
        }
        is HaStep.Token -> FormDialog(
            st.url.substringAfter("://"), onDismiss, action = "Connect", enabled = token.isNotEmpty(),
            onAction = {
                hub.send(deck, PcMsg.SetHa(st.url, token, st.targetId))
                token = ""; error = null
                step = HaStep.Waiting(st.url, st.targetId, instances.size)
            },
            secondary = { TextButton({ go(HaStep.SignIn(st.url, st.targetId)) }) { Text("Back") } },
        ) {
            Field("Long-lived access token") {
                OutlinedTextField(
                    token, { token = it.trim() }, Modifier.fillMaxWidth().autoFocus(), singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), shape = RoundedCornerShape(20.dp),
                )
            }
            errorNote()
        }
        is HaStep.Waiting -> FormDialog(st.url.substringAfter("://"), onDismiss) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
                Text("The deck is signing in", color = c.onSurfaceVariant)
            }
        }
    }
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

private fun openBrowser(url: String) = dev.ryly.deck.desktop.sys.Platform.open(url)

// --- widget settings ---------------------------------------------------------------------------

/** An HA widget's settings: its entity (with a picker). */
@Composable
fun HaFields(
    hub: Hub,
    deck: DeckConn,
    layout: DeckLayout,
    w: Widget,
    st: EditorState,
    set: (Widget) -> Unit,
    place: (Widget) -> Unit,
) {
    val src = w.visual.primarySource as? Source.Ha ?: return
    val c = MaterialTheme.colorScheme
    val nav = LocalAppNav.current
    var picking by remember(w.id) { mutableStateOf<PendingHaPick?>(null) }
    LaunchedEffect(st.pickEntity) {
        val req = st.pickEntity
        if (req != null && req.first == w.id) {
            st.pickEntity = null
            if (deck.ha.configured) picking = req.second
        }
    }
    if (!deck.ha.configured) {
        FilledTonalButton({ nav.open(Integration.HA) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.fillMaxWidth()) {
            Ico(Res.drawable.ic_home, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Connect Home Assistant")
        }
    } else {
        val inst = deck.ha.instance(src.instance)
        val entity = src.entity.takeIf { it.isNotBlank() }
        val entities = deck.haEntitiesFor(inst?.id).entities
        val known = entities.find { it.id == entity }
        val stateKey = src.stateKey()
        val name = known?.name ?: deck.web.states[stateKey]?.label?.takeIf { w.visual !is Visual.Value && entity != null }
        LaunchedEffect(entity, inst?.id, inst?.connected) {
            if (entity != null && known == null && inst?.connected == true) hub.send(deck, PcMsg.HaListEntities(inst.id))
        }
        Field("Entity") {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
                    .clickable { picking = PendingHaPick(domainFilter = if (w.visual is Visual.Panel && entity == null) "light" else null) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Ico(entity?.let { GLYPHS[haIcon(it)] } ?: Res.drawable.ic_add, tint = c.onSurface)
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
        if (entity != null && stateKey in deck.web.offline) {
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
    picking?.let { req ->
        HaEntityPickerDialog(
            hub = hub,
            deck = deck,
            initialInstance = src.instance,
            currentEntity = src.entity,
            domainFilter = req.domainFilter,
            onDismiss = { picking = null },
        ) { instanceId, e ->
            val updatedSrc = src.copy(instance = instanceId, entity = e.id)
            val catalog = deck.haEntitiesFor(instanceId).entities
            val next = when {
                req.autoPickVisual -> {
                    val best = bestVisualForHa(e, instanceId)
                    val nw = w.w.coerceIn(best.minW, layout.maxW(best))
                    val nh = w.h.coerceIn(best.minH, layout.maxH(best))
                    w.copy(visual = best, w = nw, h = nh)
                }
                w.visual is Visual.Panel -> {
                    val p = w.visual as Visual.Panel
                    val items = if (p.items.isEmpty()) suggestItems(updatedSrc, emptyList(), catalog, null) else p.items
                    w.copy(visual = p.copy(main = updatedSrc, items = items))
                }
                else -> w.copy(visual = w.visual.withPrimarySource(updatedSrc))
            }
            if (next.w != w.w || next.h != w.h) place(next) else set(next)
            picking = null
        }
    }
}

/** Summary row inside Behavior that opens a centered popup for custom HA service/data/template overrides. */
@Composable
fun HaAdvancedRow(w: Widget, set: (Widget) -> Unit) {
    val src = w.visual.primarySource as? Source.Ha ?: return
    var open by remember(w.id) { mutableStateOf(false) }
    val summary = buildList {
        src.service?.let { add(it) }
        if (src.template != null) add("Template")
    }.ifEmpty { listOf("Default") }.joinToString(" · ")

    InspectorNavRow("Advanced", summary) { open = true }

    if (open) {
        var service by remember(w.id) { mutableStateOf(src.service.orEmpty()) }
        var data by remember(w.id) { mutableStateOf(src.data.orEmpty()) }
        var template by remember(w.id) { mutableStateOf(src.template.orEmpty()) }
        val hasService = w.visual !is Visual.Value && w.visual !is Visual.Meter
        FormDialog(
            title = "Advanced",
            onDismiss = { open = false },
            action = "Save",
            enterSubmits = false,
            onAction = {
                val nextSrc = src.copy(
                    service = if (hasService) service.trim().takeIf { it.isNotEmpty() } else null,
                    data = if (hasService && service.isNotBlank()) data.takeIf { it.isNotBlank() } else null,
                    template = template.takeIf { it.isNotBlank() },
                )
                set(w.copy(visual = w.visual.withPrimarySource(nextSrc)))
                open = false
            },
            secondary = {
                if (src.service != null || src.template != null) {
                    TextButton({
                        set(w.copy(visual = w.visual.withPrimarySource(src.copy(service = null, data = null, template = null))))
                        open = false
                    }) { Text("Clear") }
                }
            },
        ) {
            if (hasService) {
                Field("Service") {
                    OutlinedTextField(
                        service, { service = it.take(200) }, Modifier.fillMaxWidth().autoFocus(),
                        singleLine = true, placeholder = { Text("Default") }, shape = RoundedCornerShape(20.dp),
                    )
                }
                if (service.isNotBlank()) {
                    Field("Data", note = "JSON, like {\"entity_id\": \"${src.entity.ifBlank { "light.x" }}\"}") {
                        OutlinedTextField(
                            data, { data = it.take(4000) }, Modifier.fillMaxWidth(),
                            singleLine = false, maxLines = 4, shape = RoundedCornerShape(20.dp),
                        )
                    }
                }
            }
            Field("Template", note = "Returns state JSON, like {{ {\"label\": states('sensor.x')} | tojson }}") {
                OutlinedTextField(
                    template, { template = it.take(4000) },
                    if (hasService) Modifier.fillMaxWidth() else Modifier.fillMaxWidth().autoFocus(),
                    singleLine = false, maxLines = 5, shape = RoundedCornerShape(20.dp),
                )
            }
        }
    }
}

/** Searchable HA entity picker dialog, grouped by area (with instance selector when >1 HA). */
@Composable
fun HaEntityPickerDialog(
    hub: Hub,
    deck: DeckConn,
    initialInstance: String? = null,
    currentEntity: String? = null,
    domainFilter: String? = null,
    requiredView: String? = null,
    onDismiss: () -> Unit,
    onPick: (String?, HaEntity) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val instances = deck.ha.allInstances
    var activeId by remember(initialInstance) {
        mutableStateOf(initialInstance?.takeIf { id -> instances.any { it.id == id } } ?: instances.firstOrNull()?.id)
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
    val results = list.entities.filter { e ->
        val domainOk = domainFilter == null || e.id.startsWith("$domainFilter.")
        val viewOk = requiredView == null || requiredView in e.views
        val match = q.isEmpty() || q.split(' ').all { p -> "${e.name} ${e.id} ${e.area.orEmpty()}".contains(p, ignoreCase = true) }
        domainOk && viewOk && match
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (domainFilter == "light") "Choose light" else "Choose entity") },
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
                            results.groupBy { it.area }.forEach { (area, entities) ->
                                item(key = "area:$area") {
                                    Text(area ?: "No area", style = MaterialTheme.typography.labelLarge, color = c.primary, modifier = Modifier.padding(start = 8.dp, top = 10.dp, bottom = 4.dp))
                                }
                                items(entities, key = { e -> "${activeId}:${e.id}" }) { e ->
                                    val sel = e.id == currentEntity && (initialInstance == null || initialInstance == activeId)
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(if (sel) c.secondaryContainer else c.surfaceContainerHigh)
                                            .clickable { onPick(activeId, e) }.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Ico(GLYPHS[haIcon(e.id)] ?: Res.drawable.ic_home, tint = c.onSurfaceVariant)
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

/** Shared Preset editor dialog for Desktop, backed by shared/ui [PresetEditorContent]. */
@Composable
fun PresetEditorDialog(
    initial: Item.Preset,
    target: Source?,
    currentLive: LiveState?,
    onDismiss: () -> Unit,
    onSave: (Item.Preset) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val caps = target?.let { dev.ryly.deck.data.Caps(
        level = true,
        color = it is Source.Ha && it.entity.startsWith("light."),
        kelvin = it is Source.Ha && it.entity.startsWith("light."),
    ) } ?: dev.ryly.deck.data.Caps(level = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = null,
        text = {
            Box(Modifier.width(440.dp)) {
                PresetEditorContent(
                    initial = initial,
                    targetCaps = caps,
                    liveState = currentLive,
                    onSave = onSave,
                    onCancel = onDismiss,
                    onDelete = onDelete,
                )
            }
        },
        confirmButton = {},
    )
}

/** Centered dialog to add an item to a Panel or Meters composite widget on Desktop. */
@Composable
fun AddCompositeItemDialog(
    hub: Hub,
    deck: DeckConn,
    w: Widget,
    onDismiss: () -> Unit,
    onAddItem: (Item) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val isMeters = w.visual is Visual.Meters
    var sub by remember { mutableStateOf<String?>(null) }

    when (sub) {
        "ha" -> {
            HaEntityPickerDialog(
                hub = hub,
                deck = deck,
                requiredView = if (isMeters) "meter" else null,
                onDismiss = { sub = null },
            ) { instanceId, e ->
                val src = Source.Ha(instance = instanceId, entity = e.id)
                onAddItem(Item.Slot("slot:${System.nanoTime()}", src, SlotOp.DEFAULT, e.name.take(18), haIcon(e.id)))
                onDismiss()
            }
            return
        }
        "ai" -> {
            val ai = hub.ai.state.value
            val providers = ai.accounts.groupingBy { it.provider }.eachCount()
            val all = ai.accounts.flatMap { a ->
                val multi = (providers[a.provider] ?: 0) > 1
                a.windows.map { win -> Triple(a, win, multi) }
            }
            AlertDialog(
                onDismissRequest = { sub = null },
                title = { Text("Add AI limit") },
                text = {
                    LazyColumn(Modifier.width(440.dp).height(360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(all, key = { (a, win, _) -> "${a.provider}:${a.email}:${win.id}" }) { (a, win, multi) ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)
                                    .clickable {
                                        val src = Source.Ai(hub.config.pcId, a.provider, win.id, if (multi) a.email else null, fallbackTitle = win.title)
                                        onAddItem(Item.Slot("ai:${System.nanoTime()}", src, SlotOp.DEFAULT, win.title.take(18), a.provider))
                                        onDismiss()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Ico(aiProviderIcon(a.provider), tint = c.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Text(win.title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
                confirmButton = { TextButton({ sub = null }) { Text("Back") } },
            )
            return
        }
        "obs" -> {
            val obs = hub.obs.state.value
            AlertDialog(
                onDismissRequest = { sub = null },
                title = { Text("Add OBS scene") },
                text = {
                    LazyColumn(Modifier.width(440.dp).height(340.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(obs.scenes, key = { it.name }) { s ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh)
                                    .clickable {
                                        val src = Source.Obs(hub.config.pcId, ObsControl.SCENE, scene = s.name)
                                        onAddItem(Item.Slot("obs:${System.nanoTime()}", src, SlotOp.DEFAULT, s.name.take(18), "slideshow"))
                                        onDismiss()
                                    }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Ico(Res.drawable.ic_g_slideshow, tint = c.onSurfaceVariant)
                                Spacer(Modifier.width(12.dp))
                                Text(s.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                },
                confirmButton = { TextButton({ sub = null }) { Text("Back") } },
            )
            return
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isMeters) "Add meter" else "Add item") },
        text = {
            Column(Modifier.width(420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isMeters) {
                    val panel = w.visual as? Visual.Panel
                    if (panel?.main != null) {
                        val isLight = panel.main is Source.Ha && (panel.main as Source.Ha).entity.startsWith("light.")
                        AddItemOption(Res.drawable.ic_g_lightbulb, "Preset", if (isLight) "Brightness, warmth, or color" else "Jump to a target level") {
                            onAddItem(
                                Item.Preset(
                                    id = "p:${System.nanoTime()}",
                                    label = if (isLight) "Warm" else "50%",
                                    level = if (isLight) 0.8f else 0.5f,
                                    kelvin = if (isLight) 2700 else null,
                                ),
                            )
                            onDismiss()
                        }
                    }
                    if (deck.ha.configured) {
                        AddItemOption(Res.drawable.ic_home, "Home Assistant", "Entity, toggle, scene, or script") { sub = "ha" }
                    }
                    if (hub.obs.state.value.scenes.isNotEmpty()) {
                        AddItemOption(Res.drawable.ic_g_slideshow, "OBS scene", "Switch to an OBS scene") { sub = "obs" }
                    }
                    AddItemOption(Res.drawable.ic_volume_off, "Mute desktop", "Toggle this desktop's mute") {
                        onAddItem(Item.Slot("pc:${System.nanoTime()}", Source.Desktop(hub.config.pcId, DesktopControl.VOLUME), SlotOp.TOGGLE, "Mute", "volume_off"))
                        onDismiss()
                    }
                    AddItemOption(Res.drawable.ic_g_mic_off, "Mute mic", "Toggle this desktop's microphone") {
                        onAddItem(Item.Slot("mic:${System.nanoTime()}", Source.Desktop(hub.config.pcId, DesktopControl.MIC), SlotOp.TOGGLE, "Mic", "mic_off"))
                        onDismiss()
                    }
                } else {
                    if (hub.ai.state.value.accounts.any { it.windows.isNotEmpty() }) {
                        AddItemOption(Res.drawable.ic_g_auto_awesome, "AI limit", "Claude, Codex, or Gemini window") { sub = "ai" }
                    }
                    if (deck.ha.configured) {
                        AddItemOption(Res.drawable.ic_home, "Home Assistant sensor", "Numeric entity or meter") { sub = "ha" }
                    }
                    AddItemOption(Res.drawable.ic_battery_full, "Deck battery", "Battery percentage") {
                        onAddItem(Item.Slot("bat:${System.nanoTime()}", Source.Deck(DeckControl.BATTERY), SlotOp.DEFAULT, "Battery", "battery_full"))
                        onDismiss()
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Close") } },
    )
}

@Composable
private fun AddItemOption(
    icon: org.jetbrains.compose.resources.DrawableResource,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = c.primary, size = 22.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Ico(Res.drawable.ic_chevron_right, tint = c.onSurfaceVariant, size = 18.dp)
    }
}

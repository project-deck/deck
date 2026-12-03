package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.Widget
import dev.ryly.deck.web.HA_DECK_CLIENT
import dev.ryly.deck.web.HA_DECK_REDIRECT
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.haAuthorizeUrl
import dev.ryly.deck.web.haBaseUrl
import dev.ryly.deck.web.haEntity
import dev.ryly.deck.web.haIcon
import dev.ryly.deck.web.haInstance
import dev.ryly.deck.web.haView
import kotlinx.coroutines.launch
import java.security.SecureRandom

// Home Assistant on the deck: connecting one or more instances (found on the network or typed, then
// HA's own login page), and picking an HA widget's entity. Desktops offer the same steps (desktop ui/HaPanels.kt).

/** Panel.HaSetup: wizard to add a Home Assistant instance or re-authenticate an existing one. */
@Composable
fun HaSetupPanel(vm: MainViewModel, p: Panel.HaSetup) {
    Column(Modifier.width(860.dp)) {
        HaSetup(
            vm = vm,
            height = 420.dp,
            instanceId = p.instanceId,
            url = p.url,
            onDone = { vm.panel = if (p.returnToAddWidget) Panel.AddWidget() else null },
        )
    }
}

private sealed interface Step {
    data object Find : Step
    data class SignIn(val url: String, val state: String) : Step
    data object Finishing : Step
}

/**
 * Connecting a Home Assistant instance: pick one found on the network or type its address, then
 * sign in on HA's own page (shown here). [url]: prefill / re-authenticate an existing instance.
 */
@Composable
private fun HaSetup(
    vm: MainViewModel,
    height: Dp,
    instanceId: String? = null,
    url: String? = null,
    onDone: () -> Unit,
) {
    val ha = vm.web.ha
    val scope = rememberCoroutineScope()
    var step by remember { mutableStateOf<Step>(Step.Find) }
    var error by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme

    fun begin(address: String) {
        val base = haBaseUrl(address) ?: run { error = "That isn't an address"; return }
        error = null
        checking = true
        scope.launch {
            ha.probe(base)
                .onSuccess { step = Step.SignIn(base, randomState()) }
                .onFailure { error = it.message }
            checking = false
        }
    }

    val stepIndex = when (step) {
        Step.Find -> 0
        is Step.SignIn, Step.Finishing -> 1
    }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Ico(Res.drawable.ic_home, tint = c.primary, size = 28.dp)
            Text(
                if (instanceId != null) "Sign in to Home Assistant" else "Add Home Assistant",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            WizardSteps(listOf("Server", "Sign in"), stepIndex)
        }

        when (val st = step) {
            Step.Find -> Column(
                Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (url == null) Group("Found") {
                    val configuredUrls = ha.status.allInstances.map { it.url.lowercase() }.toSet()
                    val found = ha.status.found.filter { it.url.lowercase() !in configuredUrls }
                    if (found.isEmpty()) {
                        SettingRow("Searching", icon = Res.drawable.ic_search, description = "Home Assistant on this network shows up here") {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        }
                    }
                    found.forEachIndexed { i, f ->
                        SettingRow(
                            f.name, icon = Res.drawable.ic_home, description = f.url.substringAfter("://"), enabled = !checking,
                            modifier = if (i == 0) Modifier.focusRequester(autoFocus()) else Modifier,
                            onClick = { begin(f.url) },
                        ) {
                            Ico(Res.drawable.ic_g_arrow_forward, tint = c.onSurfaceVariant, size = 20.dp)
                        }
                    }
                }
                Group(if (url == null) "Address" else "Home Assistant") {
                    var text by remember { mutableStateOf(url?.substringAfter("://").orEmpty()) }
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        InlineKeyboard {
                            KeyboardField("Address") {
                                OutlinedTextField(
                                    text, { text = it.take(200).trim() }, Modifier.weight(1f),
                                    singleLine = true, shape = RoundedCornerShape(20.dp),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { begin(text) }),
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        FilledTonalButton({ begin(text) }, ButtonDefaults.shapes(), enabled = text.isNotBlank() && !checking) {
                            if (checking) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Sign in")
                        }
                    }
                    if (url == null) FieldNote("Usually homeassistant.local:8123", Modifier.padding(start = 8.dp, bottom = 8.dp))
                    val instError = instanceId?.let { ha.status.instance(it)?.error }
                    (error ?: instError?.takeIf { url != null })?.let {
                        Text(it, color = c.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp))
                    }
                }
            }
            is Step.SignIn -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BackHandler { step = Step.Find }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ step = Step.Find }, IconButtonDefaults.shapes(), modifier = Modifier.noFocus()) { Ico(Res.drawable.ic_arrow_back) }
                    Spacer(Modifier.width(8.dp))
                    Text(st.url.substringAfter("://"), style = MaterialTheme.typography.titleMedium)
                }
                Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(24.dp))) {
                    HaLoginPage(haAuthorizeUrl(st.url, HA_DECK_CLIENT, HA_DECK_REDIRECT, st.state), st.state) { code ->
                        step = Step.Finishing
                        scope.launch {
                            ha.signIn(st.url, HA_DECK_CLIENT, code, id = instanceId)
                                .onSuccess { onDone() }
                                .onFailure { error = it.message; step = Step.Find }
                        }
                    }
                }
            }
            Step.Finishing -> Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
    }
}

private fun randomState(): String = ByteArray(12).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }

/** HA's login page; stops at the redirect back and hands over its code (when [state] matches). */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HaLoginPage(url: String, state: String, onCode: (String) -> Unit) {
    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // A fresh login every time: nothing from an earlier session.
                CookieManager.getInstance().removeAllCookies(null)
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        val u = request.url
                        if (!u.toString().startsWith(HA_DECK_REDIRECT)) return false
                        val code = u.getQueryParameter("code")
                        if (code != null && u.getQueryParameter("state") == state) onCode(code)
                        return true
                    }
                }
                loadUrl(url)
            }
        },
        modifier = Modifier.fillMaxSize(),
        onRelease = { it.destroy() },
    )
}

// --- entity picker -----------------------------------------------------------------------------

/** Panel.PickEntity: the entities that suit [w]'s type, by area, with search. */
@Composable
fun EntityPickerPanel(vm: MainViewModel, w: Widget) {
    val ha = vm.web.ha
    val view = w.type.haView ?: return
    val instances = ha.status.allInstances
    var activeId by remember(w.id) {
        mutableStateOf(w.haInstance?.takeIf { id -> instances.any { it.id == id } } ?: instances.firstOrNull()?.id)
    }
    val inst = ha.status.instance(activeId)
    var query by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(activeId, inst?.connected) {
        if (inst == null || !inst.connected) {
            loading = false
            error = inst?.error ?: "Not connected"
            return@LaunchedEffect
        }
        loading = true
        ha.entities(inst.id).onSuccess { error = null }.onFailure { error = it.message }
        loading = false
    }
    val results = ha.catalogFor(activeId).filter { view.key in it.views && (query.isBlank() || matches(query, "${it.name} ${it.id} ${it.area.orEmpty()}")) }
    val selected = w.haEntity?.takeIf { w.haInstance == null || w.haInstance == activeId }
    fun pick(e: HaEntity) {
        val updated = w.let { if (activeId != null) it.withOpt("ha", activeId) else it }
            .withOpt("entity", e.id)
            .withOpt("defIcon", haIcon(e.id, view))
        vm.updateWidget(updated)
        vm.panel = null
    }
    PickerFrame(query, { query = it }, empty = results.isEmpty() && !loading && error == null) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (instances.size > 1) {
                Choice(
                    options = instances.map { it.id to it.displayName },
                    selected = activeId ?: instances.first().id,
                    onSelect = { activeId = it },
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    results.isEmpty() && loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    results.isEmpty() && error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.align(Alignment.Center))
                    else -> {
                        val start = results.indexOfFirst { it.id == selected }.coerceAtLeast(0)
                        LazyColumn(contentPadding = PaddingValues(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            var area: String? = "\u0000"
                            results.forEachIndexed { i, e ->
                                if (e.area != area) {
                                    area = e.area
                                    item(key = "area:${e.area}") {
                                        Text(
                                            e.area ?: "No area", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 4.dp),
                                        )
                                    }
                                }
                                item(key = "${activeId}:${e.id}") {
                                    EntityRow(e, view, e.id == selected, if (i == start) Modifier.focusRequester(autoFocus(key = "$activeId:$query")) else Modifier) { pick(e) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntityRow(e: HaEntity, view: dev.ryly.deck.web.HaView, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(shape)
            .background(if (selected) c.secondaryContainer else c.surfaceContainerHigh)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(GLYPHS[haIcon(e.id, view)] ?: view.type.iconRes, tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.id, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(e.state, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, maxLines = 1)
    }
}

/** The HA part of a widget's sidebar: which entity it shows. */
@Composable
fun HaEntityField(vm: MainViewModel, w: Widget) {
    val ha = vm.web.ha
    val c = MaterialTheme.colorScheme
    val entity = w.haEntity
    val view = w.type.haView ?: return
    if (!ha.status.configured) {
        PickerButton("Connect Home Assistant", isDefault = false, onClick = { vm.panel = Panel.HaSetup() }) { Ico(Res.drawable.ic_home, tint = c.onSurface) }
        return
    }
    val inst = ha.status.instance(w.haInstance)
    val known = ha.catalogFor(inst?.id).find { it.id == entity }
    LaunchedEffect(entity, inst?.id, inst?.connected) {
        if (entity != null && known == null && inst?.connected == true) ha.entities(inst.id)
    }
    PickerButton(
        title = known?.name ?: vm.web.views[w.id]?.label?.takeIf { entity != null && view != dev.ryly.deck.web.HaView.VALUE } ?: entity ?: "Choose entity",
        isDefault = false,
        onClick = { vm.panel = Panel.PickEntity(w.id) },
    ) {
        Ico(entity?.let { GLYPHS[haIcon(it, view)] } ?: Res.drawable.ic_add, tint = c.onSurface)
    }
}

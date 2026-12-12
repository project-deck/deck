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
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.Item
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defH
import dev.ryly.deck.data.defW
import dev.ryly.deck.data.kind
import dev.ryly.deck.data.minH
import dev.ryly.deck.data.minW
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.stateKey
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.data.withPrimarySource
import dev.ryly.deck.web.HA_DECK_CLIENT
import dev.ryly.deck.web.HA_DECK_REDIRECT
import dev.ryly.deck.web.HaEntity
import dev.ryly.deck.web.HaView
import dev.ryly.deck.web.bestVisualForHa
import dev.ryly.deck.web.haAuthorizeUrl
import dev.ryly.deck.web.haBaseUrl
import dev.ryly.deck.web.haDomain
import dev.ryly.deck.web.haIcon
import dev.ryly.deck.web.suggestItems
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

/** Panel.PickEntity: Home Assistant entities grouped by area, with search. */
@Composable
fun EntityPickerPanel(vm: MainViewModel, w: Widget, p: Panel.PickEntity) {
    val ha = vm.web.ha
    val instances = ha.status.allInstances
    val primaryHa = w.visual.primarySource as? Source.Ha
    var activeId by remember(w.id) {
        mutableStateOf(primaryHa?.instance?.takeIf { id -> instances.any { it.id == id } } ?: instances.firstOrNull()?.id)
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
    val catalog = ha.catalogFor(activeId)
    val results = catalog.filter { e ->
        val domainOk = p.domainFilter == null || haDomain(e.id) == p.domainFilter
        val viewOk = when {
            p.autoPickVisual || p.domainFilter != null -> true
            p.addToComposite && w.visual is Visual.Meters -> HaView.METER.key in e.views || HaView.VALUE.key in e.views
            p.addToComposite && w.visual is Visual.Panel -> HaView.BUTTON.key in e.views
            w.visual is Visual.Slider -> HaView.SLIDER.key in e.views
            w.visual is Visual.Meter -> HaView.METER.key in e.views
            w.visual is Visual.Button || w.visual is Visual.Toggle -> HaView.BUTTON.key in e.views
            w.visual is Visual.Panel -> HaView.CONTROL.key in e.views || HaView.SLIDER.key in e.views || HaView.BUTTON.key in e.views
            else -> true
        }
        domainOk && viewOk && (query.isBlank() || matches(query, "${e.name} ${e.id} ${e.area.orEmpty()}"))
    }
    val selected = primaryHa?.entity?.takeIf { it.isNotBlank() && (primaryHa.instance == null || primaryHa.instance == activeId) }

    fun pick(e: HaEntity) {
        val nextSrc = Source.Ha(instance = activeId, entity = e.id)
        val updated: Widget = when {
            p.addToComposite && w.visual is Visual.Panel -> {
                val panel = w.visual as Visual.Panel
                val slot = Item.Slot("ha:${System.nanoTime()}", nextSrc, op = SlotOp.DEFAULT, label = e.name.take(18))
                w.copy(visual = panel.copy(items = panel.items + slot))
            }
            p.addToComposite && w.visual is Visual.Meters -> {
                val m = w.visual as Visual.Meters
                val slot = Item.Slot("ha:${System.nanoTime()}", nextSrc, op = SlotOp.DEFAULT, label = e.name.take(18))
                w.copy(visual = m.copy(items = m.items + slot))
            }
            p.autoPickVisual -> {
                val best = bestVisualForHa(e, activeId)
                val nw = best.defW.coerceIn(best.minW, vm.layout.maxW(best))
                val nh = best.defH.coerceIn(best.minH, vm.layout.maxH(best))
                w.copy(
                    w = nw,
                    h = nh,
                    x = w.x.coerceAtMost((vm.layout.cols - nw).coerceAtLeast(0)),
                    y = w.y.coerceAtMost((vm.layout.rows - nh).coerceAtLeast(0)),
                    visual = best,
                )
            }
            w.visual is Visual.Panel -> {
                val panel = w.visual as Visual.Panel
                val suggested = suggestItems(nextSrc, panel.items, catalog, ha.stateOf(activeId, e.id))
                w.copy(visual = panel.copy(main = nextSrc, items = panel.items + suggested))
            }
            else -> w.copy(visual = w.visual.withPrimarySource(nextSrc))
        }
        if (vm.layout.fits(updated)) vm.updateWidget(updated) else vm.placeWidget(updated)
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
                                    EntityRow(e, w.visual.kind, e.id == selected, if (i == start) Modifier.focusRequester(autoFocus(key = "$activeId:$query")) else Modifier) { pick(e) }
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
private fun EntityRow(e: HaEntity, visualKind: dev.ryly.deck.data.VisualKind, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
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
        Ico(GLYPHS[haIcon(e.id, visualKind)] ?: Res.drawable.ic_g_mode_off_on, tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(e.id, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(e.state, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant, maxLines = 1)
    }
}

/** The HA entity chooser row inside the Inspector. */
@Composable
fun HaEntityField(vm: MainViewModel, w: Widget, haSrc: Source.Ha) {
    val ha = vm.web.ha
    val c = MaterialTheme.colorScheme
    val entity = haSrc.entity.takeIf { it.isNotBlank() }
    if (!ha.status.configured) {
        PickerButton("Connect Home Assistant", isDefault = false, onClick = { vm.panel = Panel.HaSetup() }) { Ico(Res.drawable.ic_home, tint = c.onSurface) }
        return
    }
    val inst = ha.status.instance(haSrc.instance)
    val known = ha.catalogFor(inst?.id).find { it.id == entity }
    LaunchedEffect(entity, inst?.id, inst?.connected) {
        if (entity != null && known == null && inst?.connected == true) ha.entities(inst.id)
    }
    PickerButton(
        title = known?.name ?: vm.web.views[haSrc.stateKey()]?.label?.takeIf { entity != null } ?: entity ?: "Choose entity",
        isDefault = false,
        onClick = { vm.panel = Panel.PickEntity(w.id) },
    ) {
        Ico(entity?.let { GLYPHS[haIcon(it, w.visual.kind)] } ?: Res.drawable.ic_add, tint = c.onSurface)
    }
}

/** Panel.EditPreset: shared Preset editor popup on the deck with live "Use current" and "Try". */
@Composable
fun PresetEditorPanel(vm: MainViewModel, w: Widget, itemId: String?) {
    val panel = w.visual as? Visual.Panel ?: return
    val existing = itemId?.let { id -> panel.items.filterIsInstance<Item.Preset>().find { it.id == id } }
    val initial = existing ?: Item.Preset(id = "p:${System.nanoTime()}")
    val target = initial.target ?: panel.main
    val env = rememberDeckEnv(vm)
    val live = target?.let { env.live(it) }
    val caps = live?.caps ?: target?.staticCaps() ?: dev.ryly.deck.data.Caps(level = true, kelvin = true, color = true)

    Column(Modifier.width(560.dp).heightIn(max = 520.dp)) {
        Text(
            if (existing != null) "Edit preset" else "New preset",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(bottom = 12.dp),
        )
        PresetEditorContent(
            initial = initial,
            targetCaps = caps,
            liveState = live,
            onTry = if (target != null) { preset -> env.act(w.id, target, SourceAction.SetPreset(preset)) } else null,
            onDelete = if (existing != null) {
                {
                    vm.updateWidget(w.copy(visual = panel.copy(items = panel.items.filterNot { it.id == existing.id })))
                    vm.panel = null
                }
            } else null,
            onCancel = { vm.panel = null },
            onSave = { saved ->
                val next = if (existing != null) {
                    panel.items.map { if (it.id == existing.id) saved else it }
                } else {
                    panel.items + saved
                }
                vm.updateWidget(w.copy(visual = panel.copy(items = next)))
                vm.panel = null
            },
        )
    }
}

/** Panel.AddCompositeItem: choose what kind of item to add to a Panel or Meters card. */
@Composable
fun AddCompositeItemPanel(vm: MainViewModel, w: Widget) {
    val isPanel = w.visual is Visual.Panel
    val isMeters = w.visual is Visual.Meters
    Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Add item", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 10.dp))
        if (isPanel) {
            val panel = w.visual as Visual.Panel
            if (panel.main != null) {
                MenuItem(Res.drawable.ic_g_lightbulb, "Preset (brightness / color / level)") {
                    vm.panel = Panel.EditPreset(w.id, itemId = null)
                }
            }
            if (vm.web.ha.status.configured) {
                MenuItem(Res.drawable.ic_home, "Home Assistant entity or scene") {
                    vm.panel = Panel.PickEntity(w.id, addToComposite = true)
                }
            }
            val pc = vm.link.pcs.firstOrNull()
            if (pc != null) {
                MenuItem(Res.drawable.ic_volume_off, "${pc.pc.name}: Mute speaker") {
                    val slot = Item.Slot("pc:${System.nanoTime()}", Source.Desktop(pc.pc.id, DesktopControl.VOLUME), SlotOp.TOGGLE, "Mute")
                    vm.updateWidget(w.copy(visual = panel.copy(items = panel.items + slot)))
                    vm.panel = null
                }
                MenuItem(Res.drawable.ic_g_mic_off, "${pc.pc.name}: Mute mic") {
                    val slot = Item.Slot("pc:${System.nanoTime()}", Source.Desktop(pc.pc.id, DesktopControl.MIC), SlotOp.TOGGLE, "Mic")
                    vm.updateWidget(w.copy(visual = panel.copy(items = panel.items + slot)))
                    vm.panel = null
                }
            }
            MenuItem(Res.drawable.ic_do_not_disturb_on, "This deck: Do not disturb") {
                val slot = Item.Slot("deck:${System.nanoTime()}", Source.Deck(DeckControl.DND), SlotOp.TOGGLE, "DND")
                vm.updateWidget(w.copy(visual = panel.copy(items = panel.items + slot)))
                vm.panel = null
            }
        }
        if (isMeters) {
            val m = w.visual as Visual.Meters
            if (vm.link.pcs.any { it.ai.accounts.isNotEmpty() }) {
                MenuItem(Res.drawable.ic_g_auto_awesome, "AI usage limit") {
                    vm.panel = Panel.PickAiLimit(w.id, addToComposite = true)
                }
            }
            if (vm.web.ha.status.configured) {
                MenuItem(Res.drawable.ic_home, "Home Assistant sensor") {
                    vm.panel = Panel.PickEntity(w.id, addToComposite = true)
                }
            }
            MenuItem(Res.drawable.ic_battery_full, "Deck battery") {
                val slot = Item.Slot("bat:${System.nanoTime()}", Source.Deck(DeckControl.BATTERY), label = "Battery", glyph = "battery_full")
                vm.updateWidget(w.copy(visual = m.copy(items = m.items + slot)))
                vm.panel = null
            }
        }
    }
}

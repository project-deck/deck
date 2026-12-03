package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.web.PluginDto
import dev.ryly.deck.web.host
import dev.ryly.deck.web.title

// Plugins on the deck: adding one by its address (Settings → Integrations, or Add widget), the
// same as from a desktop's Integrations tab.

/** A plugin's name: its manifest's, else its desktop's name for it, else its host. */
fun pluginName(p: PluginDto) = p.title()
fun pluginHost(p: PluginDto) = p.host()

/** An address as typed, with http:// added when it has no scheme. */
private fun pluginUrl(text: String): String? {
    val t = text.trim()
    if (t.isEmpty()) return null
    return if ("://" in t) t.takeIf { it.startsWith("http://", true) || it.startsWith("https://", true) } else "http://$t"
}

/** Panel.AddPlugin: type a plugin's address; the deck loads its manifest and says what it found. */
@Composable
fun AddPluginPanel(vm: MainViewModel, p: Panel.AddPlugin) {
    val reg = vm.plugins
    val c = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    // The address being added, while its manifest loads; then the result.
    var adding by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var added by remember { mutableStateOf<PluginDto?>(null) }
    // Already there before (adding it again just reloads it): not removed if it fails.
    var existed by remember { mutableStateOf(false) }

    fun add() {
        val url = pluginUrl(text) ?: run { error = "Use an http:// or https:// address"; return }
        error = null
        added = null
        existed = reg.plugins.any { it.url == url }
        adding = url
        reg.add(url)
    }
    LaunchedEffect(adding, reg.loading, reg.plugins) {
        val url = adding ?: return@LaunchedEffect
        if (url in reg.loading) return@LaunchedEffect
        val dto = reg.plugins.find { it.url == url } ?: return@LaunchedEffect
        adding = null
        if (dto.error != null || dto.manifest == null) {
            error = dto.error ?: "Not a plugin"
            // A wrong address shouldn't stay in the list.
            if (!existed) reg.remove(url)
        } else {
            added = dto
        }
    }
    fun done() { vm.panel = if (p.returnToAddWidget) Panel.AddWidget() else null }

    Column(Modifier.width(720.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Ico(Res.drawable.ic_g_extension, tint = c.primary, size = 28.dp)
            Text("Add plugin by address", style = MaterialTheme.typography.headlineSmall)
        }
        val ok = added
        if (ok != null) {
            Group("Added") {
                val n = ok.manifest?.widgets?.size ?: 0
                SettingRow(pluginName(ok), icon = Res.drawable.ic_g_extension, description = if (n == 1) "1 widget" else "$n widgets", modifier = Modifier.focusRequester(autoFocus()), onClick = ::done) {
                    Ico(Res.drawable.ic_check, tint = c.primary, size = 20.dp)
                }
            }
        } else {
            Group("Address") {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InlineKeyboard {
                        KeyboardField("Address") {
                            OutlinedTextField(
                                text, { text = it.take(500).trim(); error = null }, Modifier.weight(1f),
                                singleLine = true, shape = RoundedCornerShape(20.dp),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                keyboardActions = KeyboardActions(onGo = { add() }),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    FilledTonalButton(::add, ButtonDefaults.shapes(), enabled = text.isNotBlank() && adding == null) {
                        if (adding != null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text("Add")
                    }
                }
                FieldNote("Like 192.168.1.20:8787/deck", Modifier.padding(start = 8.dp, bottom = 8.dp))
                error?.let { Text(it, color = c.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)) }
            }
        }
    }
}

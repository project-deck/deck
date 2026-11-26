package dev.ryly.deck.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.link.lanAddresses
import dev.ryly.deck.protocol.DEFAULT_PORT
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.WizardSteps
import org.jetbrains.compose.resources.DrawableResource
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

// Add deck: pairing starts on the deck (Settings > Integrations > Add desktop), so this page says
// how to get there and which way to connect, then waits. The code to confirm still comes up as the
// usual pairing dialog.

private val STEPS = listOf("Install", "Connect", "Done")

@Composable
fun AddDeckScreen(hub: Hub, onBack: () -> Unit, onOpen: (String) -> Unit) {
    // A deck paired while this is open is the one it added.
    val before = remember { hub.config.decks.map { it.id }.toSet() }
    val added = hub.config.decks.firstOrNull { it.id !in before }
    var step by remember { mutableStateOf(if (hub.config.decks.isEmpty()) 0 else 1) }
    LaunchedEffect(added) { if (added != null) step = 2 }
    val c = MaterialTheme.colorScheme

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(Res.drawable.ic_arrow_back, "Back", onClick = onBack)
            Spacer(Modifier.width(8.dp))
            Text("Add a deck", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            WizardSteps(STEPS, step)
        }
        Spacer(Modifier.height(24.dp))
        when (step) {
            0 -> {
                Text(
                    "Install Deck on the Android device you want to use, open it and finish its setup.",
                    style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant,
                )
                Spacer(Modifier.height(24.dp))
                Button({ step = 1 }, shapes = ButtonDefaults.shapes()) { Text("Next") }
            }
            1 -> {
                Text("Pairing starts on the deck. Use whichever way it can reach this desktop.", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                Spacer(Modifier.height(20.dp))
                ConnectWays(hub)
                Spacer(Modifier.height(28.dp))
                WaitingForDeck()
                Spacer(Modifier.height(16.dp))
                TextButton({ step = 0 }) { Text("No Deck app on it yet?") }
            }
            else -> Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val conn = hub.decks.find { it.id == added?.id }
                DeckBadge(conn, 88.dp)
                Spacer(Modifier.height(20.dp))
                Text("${added?.name ?: "The deck"} is paired", style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Button({ added?.let { onOpen(it.id) } }, enabled = conn != null, shapes = ButtonDefaults.shapes()) { Text("Open in editor") }
            }
        }
    }
}

/** The ways a deck can reach this desktop, as three cards side by side. */
@Composable
fun ConnectWays(hub: Hub) {
    val addresses = remember { lanAddresses().mapNotNull { it.hostAddress }.sorted() }
    val port = hub.config.port
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Way(Res.drawable.ic_wifi, "Same network", Modifier.weight(1f)) {
            Path()
            Hint("It finds this desktop by itself. Under Nearby, pick:")
            Code(hub.config.name)
        }
        Way(Res.drawable.ic_g_cable, "USB cable", Modifier.weight(1f)) {
            Hint("Plug the deck in with USB debugging on, then follow the same steps. Under Nearby it says Connected over USB.")
            Spacer(Modifier.weight(1f))
            SwitchLine("Connect over USB", hub.config.adbReverse) { hub.setAdbReverse(it) }
        }
        Way(Res.drawable.ic_lan, "Address", Modifier.weight(1f)) {
            Hint(if (addresses.isEmpty()) "This desktop isn't on a local network." else "If it doesn't find this desktop, type one of these under Connect by address:")
            addresses.forEach { a -> Code(if (port == DEFAULT_PORT) a else "$a:$port", copy = true) }
        }
    }
}

@Composable
fun WaitingForDeck() = Row(verticalAlignment = Alignment.CenterVertically) {
    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
    Spacer(Modifier.width(12.dp))
    Text("Waiting for a deck", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** One way to connect, as a card. */
@Composable
private fun Way(icon: DrawableResource, title: String, modifier: Modifier, content: @Composable () -> Unit) {
    Surface(modifier.fillMaxHeight(), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(20.dp).widthIn(min = 200.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Ico(icon, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

/** Where Add desktop is on the deck. */
@Composable
private fun Path() {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    // One text, so it wraps between words like any other line (and the cards' heights stay right).
    Text(
        buildAnnotatedString {
            withStyle(SpanStyle(color = dim)) { append("On the deck: ") }
            listOf("Settings", "Integrations", "Add desktop").forEachIndexed { i, p ->
                if (i > 0) withStyle(SpanStyle(color = dim)) { append(" › ") }
                append(p.replace(' ', '\u00A0'))
            }
        },
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Hint(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** A name or address to find or type on the deck, with a copy button for addresses. */
@Composable
private fun Code(text: String, copy: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(start = 14.dp, end = 4.dp).height(44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (copy) IconAction(Res.drawable.ic_g_content_copy, "Copy") {
            runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
        }
    }
}

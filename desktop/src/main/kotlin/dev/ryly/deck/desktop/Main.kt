package dev.ryly.deck.desktop

import dev.ryly.deck.res.*
import dev.ryly.deck.protocol.toLook
import org.jetbrains.compose.resources.painterResource
import dev.ryly.deck.ui.common.Ico
import org.jetbrains.compose.resources.DrawableResource

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.toShape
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
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.ui.CommandsScreen
import dev.ryly.deck.desktop.ui.DEFAULT_LOOK
import dev.ryly.deck.desktop.ui.DeckTheme
import dev.ryly.deck.desktop.ui.DevicesScreen
import dev.ryly.deck.desktop.ui.EditorScreen
import dev.ryly.deck.desktop.ui.EditorState
import dev.ryly.deck.desktop.ui.SettingsScreen

enum class Tab(val icon: DrawableResource, val label: String) {
    DECK(Res.drawable.ic_dashboard, "Deck"),
    COMMANDS(Res.drawable.ic_g_terminal, "Commands"),
    DEVICES(Res.drawable.ic_g_phone_android, "Devices"),
    SETTINGS(Res.drawable.ic_settings, "Settings"),
}

fun main(args: Array<String>) {
    // Started at login (or from a menu with --hidden): stay in the tray.
    val startHidden = "--hidden" in args
    // Dev aid: `--snapshot out.png` renders the window offscreen to a PNG every 2 s (no screen capture).
    val snapshot = args.indexOf("--snapshot").takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    application {
        val scope = rememberCoroutineScope()
        val hub = remember { Hub(scope).also { it.start() } }
        var visible by remember { mutableStateOf(!startHidden) }
        fun quit() { hub.stop(); exitApplication() }

        if (snapshot != null) LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(2000)
                runCatching {
                    val scene = androidx.compose.ui.ImageComposeScene(1360, 860, androidx.compose.ui.unit.Density(1f)) { App(hub) }
                    try {
                        scene.render(0)
                        java.io.File(snapshot).writeBytes(scene.render(1_000_000_000).encodeToData()!!.bytes)
                    } finally {
                        scene.close()
                    }
                }
            }
        }

        // A deck asking to pair brings the window back.
        LaunchedEffect(hub.attention) { if (hub.attention > 0) visible = true }

        run {
            Tray(
                icon = painterResource(Res.drawable.ic_launcher_fg),
                tooltip = "Deck",
                onAction = { visible = true },
                menu = {
                    Item("Open Deck", onClick = { visible = true })
                    Item("Quit", onClick = ::quit)
                },
            )
        }

        val state = rememberWindowState(size = DpSize(1360.dp, 860.dp))
        Window(
            onCloseRequest = { visible = false }, // keeps running in the tray
            visible = visible,
            state = state,
            title = "Deck",
            icon = painterResource(Res.drawable.ic_launcher_fg),
        ) {
            window.minimumSize = java.awt.Dimension(960, 600)
            App(hub)
        }
    }
}

@Composable
private fun App(hub: Hub) {
    var tab by remember { mutableStateOf(Tab.DECK) }
    var selectedDeck by remember { mutableStateOf<String?>(null) }
    val deck = hub.decks.find { it.id == selectedDeck } ?: hub.decks.firstOrNull()
    val editor = remember(deck?.id) { EditorState() }
    // The window wears the connected deck's Home colors.
    val look = deck?.layout?.home?.toLook() ?: DEFAULT_LOOK

    DeckTheme(look, deck?.info?.systemSeed ?: 0, deck?.info?.roundedText == true) {
        Row(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
            NavigationRail(containerColor = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxHeight().padding(vertical = 12.dp)) {
                Tab.entries.forEach { t ->
                    NavigationRailItem(t == tab, { tab = t }, icon = { Ico(t.icon) }, label = { Text(t.label) }, alwaysShowLabel = false)
                }
                Spacer(Modifier.weight(1f))
                DeckSwitcher(hub, deck?.id) { selectedDeck = it; tab = Tab.DECK }
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when (tab) {
                    Tab.DECK -> if (deck != null) EditorScreen(hub, deck, editor) else NoDeck()
                    Tab.COMMANDS -> CommandsScreen(hub)
                    Tab.DEVICES -> DevicesScreen(hub)
                    Tab.SETTINGS -> SettingsScreen(hub)
                }
            }
        }
        hub.pairing.firstOrNull()?.let { req ->
            AlertDialog(
                onDismissRequest = {},
                icon = { Ico(Res.drawable.ic_g_link) },
                title = { Text("Pair ${req.deckName}?") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Check the deck shows the same code.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(req.code.chunked(3).joinToString(" "), fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 4.sp)
                    }
                },
                confirmButton = { TextButton({ req.answer(true) }) { Text("Pair") } },
                dismissButton = { TextButton({ req.answer(false) }) { Text("Decline") } },
            )
        }
    }
}

/** Connected decks at the bottom of the rail; with several, pick which one the editor shows. */
@Composable
private fun DeckSwitcher(hub: Hub, current: String?, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    if (hub.decks.isEmpty()) return
    Box {
        Box(
            Modifier.size(48.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer)
                .then(if (hub.decks.size > 1) Modifier.clickableNoRipple { open = true } else Modifier),
            contentAlignment = Alignment.Center,
        ) { Ico(if (hub.decks.find { it.id == current }?.viaUsb == true) Res.drawable.ic_g_link else Res.drawable.ic_sports_esports, tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp)) {
            hub.decks.forEach { d -> DropdownMenuItem({ Text(d.name) }, { onPick(d.id); open = false }, leadingIcon = { Ico(Res.drawable.ic_sports_esports) }) }
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit) = this.clickable(onClick = onClick)

@Composable
private fun NoDeck() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.size(120.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                Ico(Res.drawable.ic_sports_esports, size = 52.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("No deck connected", style = MaterialTheme.typography.titleLarge)
            Text("On the deck: Settings → Computers", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

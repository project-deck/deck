package dev.ryly.deck.desktop.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.DeckConn
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import org.jetbrains.compose.resources.DrawableResource

// The window's frame: the tabs along the top, and the deck menu that picks which deck the Deck and
// Integrations tabs show (and pairs new ones).

enum class Tab(val icon: DrawableResource, val label: String) {
    DECK(Res.drawable.ic_dashboard, "Deck"),
    INTEGRATIONS(Res.drawable.ic_g_extension, "Integrations"),
    COMMANDS(Res.drawable.ic_g_terminal, "Commands"),
    SETTINGS(Res.drawable.ic_settings, "Settings"),
}

/** The integrations the Integrations tab lists: the deck's, then this desktop's. */
enum class Integration(val icon: DrawableResource, val title: String, val onDeck: Boolean) {
    HA(Res.drawable.ic_home, "Home Assistant", true),
    PLUGINS(Res.drawable.ic_g_extension, "Plugins by address", true),
    SECRETS(Res.drawable.ic_g_lock, "Secrets", true),
    OBS(Res.drawable.ic_g_videocam, "OBS", false),
    AI(Res.drawable.ic_g_auto_awesome, "AI usage", false),
}

/** Where the window is: a tab, the integration it shows, or the Add deck wizard over them, and the Add plugin popup. */
class AppNav {
    var tab by mutableStateOf(Tab.DECK)
    var integration by mutableStateOf(Integration.HA)
    /** An installed plugin's page, shown instead of [integration] while set. */
    var plugin by mutableStateOf<String?>(null)
    var addingDeck by mutableStateOf(false)
    /** The Add plugin popup is open, on this source. */
    var addingPlugin by mutableStateOf<PluginSource?>(null)

    fun show(t: Tab) { tab = t; addingDeck = false }
    fun open(i: Integration) { integration = i; plugin = null; show(Tab.INTEGRATIONS) }
    fun openPlugin(id: String) { plugin = id; show(Tab.INTEGRATIONS) }
    fun addPlugin(from: PluginSource = PluginSource.GITHUB) { addingPlugin = from }
}

/** For screens that link elsewhere (an inspector's Connect, Add widget's Set up). */
val LocalAppNav = compositionLocalOf { AppNav() }

@Composable
fun TopBar(hub: Hub, nav: AppNav, deck: DeckConn?, onPickDeck: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Tab.entries.forEach { t -> TabPill(t, t == nav.tab && !nav.addingDeck) { nav.show(t) } }
        Spacer(Modifier.weight(1f))
        DeckMenu(hub, deck, onPickDeck) { nav.addingDeck = true }
    }
}

@Composable
private fun TabPill(t: Tab, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (selected) c.secondaryContainer else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "tab")
    val fg = if (selected) c.onSecondaryContainer else c.onSurfaceVariant
    Row(
        Modifier.height(40.dp).clip(CircleShape).background(bg).clickable(onClick = onClick).padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(t.icon, tint = fg, size = 20.dp)
        Spacer(Modifier.width(8.dp))
        Text(t.label, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/** A deck's round badge: how it's connected (Wi-Fi or USB cable), or gray when offline. */
@Composable
fun DeckBadge(conn: DeckConn?, size: Dp = 32.dp) {
    val c = MaterialTheme.colorScheme
    val icon = when {
        conn == null -> Res.drawable.ic_sports_esports
        conn.viaUsb -> Res.drawable.ic_g_cable
        else -> Res.drawable.ic_wifi
    }
    Box(
        Modifier.size(size).clip(CircleShape).background(if (conn != null) c.primaryContainer else c.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Ico(icon, tint = if (conn != null) c.onPrimaryContainer else c.onSurfaceVariant, size = size * 0.6f)
    }
}

fun deckStatus(conn: DeckConn?): String = when {
    conn == null -> "Offline"
    conn.viaUsb -> "Connected over USB"
    else -> "Connected · ${conn.address}"
}

/** The deck being edited; opens a menu of every paired deck, with Unpair on hover, and Add deck. */
@Composable
private fun DeckMenu(hub: Hub, current: DeckConn?, onPick: (String) -> Unit, onAdd: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var unpairing by remember { mutableStateOf<Pair<String, String>?>(null) }
    val c = MaterialTheme.colorScheme
    Box {
        Row(
            Modifier.height(44.dp).clip(CircleShape).background(c.surfaceContainerHigh).clickable { open = true }.padding(start = 6.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeckBadge(current)
            Spacer(Modifier.width(10.dp))
            Text(
                current?.name ?: if (hub.config.decks.isEmpty()) "Add deck" else "No deck connected",
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp),
            )
            Spacer(Modifier.width(6.dp))
            Ico(if (open) Res.drawable.ic_g_expand_less else Res.drawable.ic_g_expand_more, tint = c.onSurfaceVariant, size = 20.dp)
        }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(20.dp), modifier = Modifier.width(340.dp)) {
            hub.config.decks.forEach { d ->
                val conn = hub.decks.find { it.id == d.id }
                DeckItem(d.name, conn, selected = conn != null && conn.id == current?.id, onUnpair = { open = false; unpairing = d.id to d.name }) { onPick(d.id); open = false }
            }
            if (hub.config.decks.isNotEmpty()) HorizontalDivider(Modifier.padding(vertical = 6.dp))
            DropdownMenuItem(
                { Text("Add deck", color = c.primary, style = MaterialTheme.typography.labelLarge) },
                { open = false; onAdd() },
                leadingIcon = { Ico(Res.drawable.ic_add, tint = c.primary) },
            )
        }
    }
    unpairing?.let { (id, name) -> ConfirmDialog("Unpair $name?", "Unpair", { unpairing = null }) { hub.unpair(id) } }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun DeckItem(name: String, conn: DeckConn?, selected: Boolean, onUnpair: () -> Unit, onPick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    var hovered by remember { mutableStateOf(false) }
    DropdownMenuItem(
        text = {
            Column(Modifier.padding(vertical = 6.dp)) {
                Text(name, style = MaterialTheme.typography.titleSmall, color = if (conn != null) c.onSurface else c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(deckStatus(conn), style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        // An offline deck can't be picked: its layout and integrations live on it.
        onClick = onPick,
        enabled = conn != null,
        leadingIcon = { DeckBadge(conn) },
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hovered) IconAction(Res.drawable.ic_delete, "Unpair", onClick = onUnpair)
                else if (selected) Ico(Res.drawable.ic_check, tint = c.primary)
            }
        },
        modifier = Modifier
            .onPointerEvent(PointerEventType.Enter) { hovered = true }
            .onPointerEvent(PointerEventType.Exit) { hovered = false },
    )
}

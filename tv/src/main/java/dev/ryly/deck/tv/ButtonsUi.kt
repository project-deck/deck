package dev.ryly.deck.tv

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_apps
import dev.ryly.deck.res.ic_bluetooth
import dev.ryly.deck.res.ic_close
import dev.ryly.deck.res.ic_dashboard
import dev.ryly.deck.res.ic_delete
import dev.ryly.deck.res.ic_g_arrow_forward
import dev.ryly.deck.res.ic_g_do_not_touch
import dev.ryly.deck.res.ic_g_home_iot_device
import dev.ryly.deck.res.ic_g_landscape
import dev.ryly.deck.res.ic_g_tv
import dev.ryly.deck.res.ic_home
import dev.ryly.deck.res.ic_home_app_logo
import dev.ryly.deck.res.ic_play_arrow
import dev.ryly.deck.res.ic_settings
import dev.ryly.deck.res.ic_swap_horiz
import dev.ryly.deck.res.ic_volume_off
import dev.ryly.deck.res.ic_volume_up
import dev.ryly.deck.res.ic_wifi
import dev.ryly.deck.ui.common.Group
import dev.ryly.deck.ui.common.MenuItem
import dev.ryly.deck.ui.common.SettingRow
import dev.ryly.deck.ui.common.SetupRow
import dev.ryly.deck.ui.common.autoFocus
import dev.ryly.deck.ui.common.innerFocusRing
import dev.ryly.deck.ui.common.rememberShowAhead
import org.jetbrains.compose.resources.DrawableResource

/** Settings' Buttons tab: remap shortcut buttons on the remote to apps, Home or Quick bar panels. */
@Composable
fun ButtonsPage(state: TvState) {
    val serviceOn = state.device.homeButtonOn
    val mappings = state.buttons.mappings
    if (!serviceOn) {
        Group("Access") {
            SetupRow(
                Res.drawable.ic_home_app_logo,
                "Home button",
                false,
                "Required to remap remote buttons.",
            ) { state.homeButtonHelp = true }
        }
    }
    Group(if (serviceOn) "" else "Buttons") {
        mappings.forEach { m ->
            val extras = buildList {
                m.longPress?.let { add("Hold: ${state.actionLabel(it)}") }
                m.doublePress?.let { add("Double: ${state.actionLabel(it)}") }
            }.joinToString(" · ").ifEmpty { null }
            SettingRow(
                title = m.label,
                description = extras,
                enabled = serviceOn,
                onClick = { state.editingButton = m.key },
            ) {
                Text(
                    state.actionLabel(m.single),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp),
                )
            }
        }
        SettingRow(
            title = "Add button",
            description = when {
                !serviceOn -> "Turn on the Home button service to capture remote buttons."
                mappings.isEmpty() -> "Remap a shortcut button on your remote."
                else -> null
            },
            enabled = serviceOn,
            onClick = { state.capturingButton = true },
        )
    }
}

/**
 * Waits for the user to press a button on the remote, captured directly by [HomeService] before
 * the system can launch its stock app. Back cancels.
 */
@Composable
fun CaptureButtonPanel(state: TvState) {
    var rejected by remember(state.capturingButton) { mutableStateOf(false) }
    val holdFocus = autoFocus(active = state.capturingButton)

    DisposableEffect(state.capturingButton) {
        if (!state.capturingButton) return@DisposableEffect onDispose {}
        HomeService.captureListener = { captured ->
            if (captured.reserved) {
                rejected = true
            } else {
                HomeService.captureListener = null
                val added = state.buttons.addOrGet(captured.key, captured.label)
                state.capturingButton = false
                state.editingButton = added.key
            }
        }
        onDispose { HomeService.captureListener = null }
    }

    Column(
        Modifier
            .width(420.dp)
            .focusRequester(holdFocus)
            .focusable(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Press a button", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Press the button on your remote you want to remap. Press Back to cancel.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (rejected) {
            Text(
                "That button can't be remapped.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

/** Edits single, long and double press actions for one remapped button, or removes it. */
@Composable
fun ButtonEditorPanel(state: TvState, key: ButtonKey) {
    val last = remember(key) { arrayOfNulls<ButtonMapping>(1) }
    state.buttons.find(key)?.let { last[0] = it }
    val mapping = last[0] ?: return
    val first = autoFocus(key = key)
    Column(Modifier.width(460.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            mapping.label,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 18.dp, bottom = 14.dp),
        )
        val kinds = PressKind.entries.filter {
            it != PressKind.DOUBLE || mapping.single != ButtonAction.Normal
        }
        kinds.forEachIndexed { i, kind ->
            ButtonEditorRow(
                label = kind.label,
                value = state.actionLabel(mapping.action(kind)),
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            ) { state.pickingAction = kind }
        }
        Spacer(Modifier.height(8.dp))
        MenuItem(Res.drawable.ic_delete, "Remove", danger = true) {
            state.editingButton = null
            state.buttons.remove(key)
        }
    }
}

@Composable
private fun ButtonEditorRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (focused) c.secondaryContainer else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val fg = if (focused) c.onSecondaryContainer else c.onSurface
    val sub = if (focused) c.onSecondaryContainer.copy(alpha = 0.8f) else c.onSurfaceVariant
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(bg)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg, modifier = Modifier.weight(1f))
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = sub,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp),
        )
    }
}

private class ActionEntry(
    val icon: DrawableResource,
    val label: String,
    val selected: Boolean,
    val onPick: () -> Unit,
)

/** Picks the action for one gesture ([kind]) of a remapped button. */
@Composable
fun ButtonActionPicker(state: TvState, key: ButtonKey, kind: PressKind) {
    val current = state.buttons.find(key)?.action(kind)
    val pick: (ButtonAction?) -> Unit = { action ->
        state.buttons.setAction(key, kind, action)
        state.pickingAction = null
    }
    val entries = buildList {
        when (kind) {
            PressKind.SINGLE -> {
                add(ActionEntry(Res.drawable.ic_g_arrow_forward, "Normal", current == ButtonAction.Normal) { pick(ButtonAction.Normal) })
                add(ActionEntry(Res.drawable.ic_g_do_not_touch, "Do nothing", current == ButtonAction.DoNothing) { pick(ButtonAction.DoNothing) })
            }
            PressKind.LONG -> {
                add(ActionEntry(Res.drawable.ic_close, "Off", current == null) { pick(null) })
            }
            PressKind.DOUBLE -> {
                add(ActionEntry(Res.drawable.ic_close, "Off", current == null) { pick(null) })
                add(ActionEntry(Res.drawable.ic_g_arrow_forward, "Normal", current == ButtonAction.Normal) { pick(ButtonAction.Normal) })
            }
        }
        add(ActionEntry(Res.drawable.ic_apps, "Open app", current is ButtonAction.OpenApp) { state.pickingApp = kind })
        add(ActionEntry(Res.drawable.ic_home, "Home", current == ButtonAction.Home) { pick(ButtonAction.Home) })
        add(ActionEntry(Res.drawable.ic_swap_horiz, "Last app", current == ButtonAction.LastApp) { pick(ButtonAction.LastApp) })
        add(ActionEntry(Res.drawable.ic_dashboard, "Dashboard", current == ButtonAction.Dashboard) { pick(ButtonAction.Dashboard) })
        add(ActionEntry(Res.drawable.ic_g_landscape, "Screen saver", current == ButtonAction.ScreenSaver) { pick(ButtonAction.ScreenSaver) })
        add(ActionEntry(Res.drawable.ic_g_landscape, "Pick screen saver", current == ButtonAction.ScreenSaverPicker) { pick(ButtonAction.ScreenSaverPicker) })
        if (state.device.googleHome != null) {
            add(ActionEntry(Res.drawable.ic_g_home_iot_device, "Google Home", current == ButtonAction.GoogleHome) { pick(ButtonAction.GoogleHome) })
        }
        add(ActionEntry(Res.drawable.ic_volume_up, "Sound", current == ButtonAction.Sound) { pick(ButtonAction.Sound) })
        add(ActionEntry(Res.drawable.ic_bluetooth, "Bluetooth", current == ButtonAction.Bluetooth) { pick(ButtonAction.Bluetooth) })
        add(ActionEntry(Res.drawable.ic_wifi, "Wi-Fi", current == ButtonAction.Wifi) { pick(ButtonAction.Wifi) })
        add(ActionEntry(Res.drawable.ic_settings, "DeckTV settings", current == ButtonAction.DeckSettings) { pick(ButtonAction.DeckSettings) })
        add(ActionEntry(Res.drawable.ic_g_tv, "TV settings", current == ButtonAction.TvSettings) { pick(ButtonAction.TvSettings) })
        add(ActionEntry(Res.drawable.ic_play_arrow, "Play / Pause", current == ButtonAction.PlayPause) { pick(ButtonAction.PlayPause) })
        add(ActionEntry(Res.drawable.ic_volume_off, "Mute", current == ButtonAction.Mute) { pick(ButtonAction.Mute) })
    }
    val selectedIndex = entries.indexOfFirst { it.selected }.coerceAtLeast(0)
    val focus = autoFocus(key = key to kind)

    Column(Modifier.width(400.dp)) {
        Text(
            kind.label,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(84.dp)) {
            Column(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                entries.forEachIndexed { i, e ->
                    MenuItem(
                        e.icon,
                        e.label,
                        selected = e.selected,
                        modifier = if (i == selectedIndex) Modifier.focusRequester(focus) else Modifier,
                        onClick = e.onPick,
                    )
                }
            }
        }
    }
}

/** Picks an installed app for a remapped button's Open app action. */
@Composable
fun ButtonAppPicker(state: TvState, key: ButtonKey, kind: PressKind) {
    val currentPkg = (state.buttons.find(key)?.action(kind) as? ButtonAction.OpenApp)?.pkg
    val apps = remember(state.apps.all) { state.apps.all.sortedBy { it.label.lowercase() } }
    val selectedIndex = apps.indexOfFirst { it.pkg == currentPkg }.coerceAtLeast(0)
    val focus = autoFocus(key = key to kind)

    Column(Modifier.width(440.dp)) {
        Text(
            "Open app",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(84.dp)) {
            Column(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                apps.forEachIndexed { i, app ->
                    AppPickerItem(
                        app = app,
                        selected = app.pkg == currentPkg,
                        modifier = if (i == selectedIndex) Modifier.focusRequester(focus) else Modifier,
                    ) {
                        state.buttons.setAction(key, kind, ButtonAction.OpenApp(app.pkg))
                        state.pickingApp = null
                        state.pickingAction = null
                    }
                }
            }
        }
    }
}

@Composable
private fun AppPickerItem(
    app: TvApp,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        if (focused) c.secondaryContainer else Color.Transparent,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val fg = if (focused) c.onSecondaryContainer else c.onSurface
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(bg)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TileArt(app, Modifier.size(48.dp, 27.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(14.dp))
        Text(
            app.label,
            style = MaterialTheme.typography.titleMedium,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(22.dp)
                .border(2.dp, if (selected) c.primary else c.outline, CircleShape)
                .padding(5.dp)
                .clip(CircleShape)
                .background(if (selected) c.primary else Color.Transparent),
        )
    }
}

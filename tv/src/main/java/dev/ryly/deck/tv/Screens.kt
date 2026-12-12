package dev.ryly.deck.tv

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_add
import dev.ryly.deck.res.ic_bluetooth
import dev.ryly.deck.res.ic_bluetooth_connected
import dev.ryly.deck.res.ic_bluetooth_disabled
import dev.ryly.deck.res.ic_g_headphones
import dev.ryly.deck.res.ic_g_home_iot_device
import dev.ryly.deck.res.ic_g_landscape
import dev.ryly.deck.res.ic_g_volume_down
import dev.ryly.deck.res.ic_sports_esports
import dev.ryly.deck.res.ic_volume_off
import dev.ryly.deck.res.ic_volume_up
import dev.ryly.deck.res.ic_g_edit
import dev.ryly.deck.res.ic_info
import dev.ryly.deck.res.ic_remove
import dev.ryly.deck.res.ic_visibility
import dev.ryly.deck.res.ic_visibility_off
import dev.ryly.deck.res.ic_settings
import dev.ryly.deck.res.ic_wifi
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.ChoicePopupHost
import dev.ryly.deck.ui.common.openChoice
import dev.ryly.deck.ui.common.FocusLayer
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.MenuItem
import dev.ryly.deck.ui.common.Overlay
import dev.ryly.deck.ui.common.UpdatePopup
import dev.ryly.deck.ui.common.WhatsNewPopup
import dev.ryly.deck.update.AppRelease
import dev.ryly.deck.res.ic_g_download
import dev.ryly.deck.ui.common.autoFocus
import dev.ryly.deck.ui.common.focusRing
import dev.ryly.deck.ui.common.noFocus
import dev.ryly.deck.ui.common.rememberShowAhead
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.roundToInt
import kotlin.random.Random

/** Layout size: every TV is drawn as a 960 × 540 dp screen, whatever it reports. */
private const val SCREEN_W = 960f
private const val SCREEN_H = 540f

/** Keeps the last non-null value, so a popup's content survives its exit animation. */
private class Last<T> { var value: T? = null }

@Composable
fun TvRoot(state: TvState) {
    val window = LocalWindowInfo.current.containerSize
    val density = if (window.width > 0 && window.height > 0) {
        Density(minOf(window.width / SCREEN_W, window.height / SCREEN_H), fontScale = 1f)
    } else LocalDensity.current
    CompositionLocalProvider(LocalDensity provides density) {
        AppTheme(dark = true, look = state.settings.look, roundedText = true) {
            val motion = MaterialTheme.motionScheme
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                val popup = state.options != null || state.saverPicker != null || openChoice != null ||
                    state.homeButtonHelp || state.capturingButton || state.editingButton != null ||
                    state.updatePopup || state.whatsNew != null
                // Not drawn while an opaque screen saver covers it: drawing it unseen costs the
                // screen saver frames.
                var covered by remember { mutableStateOf(false) }
                FocusLayer(
                    blocked = state.layer != Layer.HOME || popup,
                    Modifier.fillMaxSize().graphicsLayer { alpha = if (covered) 0f else 1f },
                ) {
                    Home(state)
                }

                val settingsAlpha by animateFloatAsState(
                    if (state.dimPreview != null) 0f else 1f,
                    motion.fastEffectsSpec(),
                    label = "settingsAlpha",
                )
                AnimatedVisibility(
                    state.layer == Layer.SETTINGS,
                    enter = fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultEffectsSpec(), initialScale = 0.96f),
                    exit = fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f),
                ) {
                    FocusLayer(
                        blocked = state.layer != Layer.SETTINGS || popup || state.saversOpen,
                        Modifier.fillMaxSize().graphicsLayer { alpha = settingsAlpha },
                    ) {
                        SettingsScreen(state)
                    }
                }

                DimPreview(state.dimPreview)

                // Over Settings, which stays under it.
                AnimatedVisibility(
                    state.saversOpen,
                    enter = fadeIn(motion.slowEffectsSpec()) + scaleIn(motion.slowEffectsSpec(), initialScale = 0.96f),
                    exit = fadeOut(motion.defaultEffectsSpec()) + scaleOut(motion.defaultEffectsSpec(), targetScale = 0.96f),
                ) {
                    FocusLayer(blocked = !state.saversOpen || popup, Modifier.fillMaxSize()) { SaversScreen(state) }
                }

                val lastOptions = remember { Last<Options>() }
                state.options?.let { lastOptions.value = it }
                Overlay(state.options != null, onDismiss = { state.options = null }) {
                    lastOptions.value?.let { OptionsPanel(state, it) }
                }

                val lastSaverPicker = remember { Last<SaverPicker>() }
                state.saverPicker?.let { lastSaverPicker.value = it }
                Overlay(state.saverPicker != null, onDismiss = { state.saverPicker = null }) {
                    lastSaverPicker.value?.let { SaverPickerPanel(state, it) }
                }

                Overlay(state.homeButtonHelp, onDismiss = { state.homeButtonHelp = false }) { HomeButtonHelp(state) }

                Overlay(state.updatePopup, onDismiss = { state.updatePopup = false }) {
                    val context = LocalContext.current
                    val updates by TvUpdates.get(context).state.collectAsState()
                    UpdatePopup(updates) { TvUpdates.get(context).install() }
                }

                val lastWhatsNew = remember { Last<List<AppRelease>>() }
                state.whatsNew?.let { lastWhatsNew.value = it }
                Overlay(state.whatsNew != null, onDismiss = { state.whatsNew = null }) {
                    lastWhatsNew.value?.let { WhatsNewPopup(it) }
                }

                Overlay(state.capturingButton, onDismiss = { state.capturingButton = false }) { CaptureButtonPanel(state) }

                val lastEditButton = remember { Last<ButtonKey>() }
                state.editingButton?.let { lastEditButton.value = it }
                Overlay(
                    state.editingButton != null,
                    blocked = state.pickingAction != null || state.pickingApp != null,
                    onDismiss = {
                        state.pickingApp = null
                        state.pickingAction = null
                        state.editingButton = null
                    },
                ) {
                    lastEditButton.value?.let { ButtonEditorPanel(state, it) }
                }

                val lastActionPick = remember { Last<Pair<ButtonKey, PressKind>>() }
                val activeActionPick = state.editingButton?.let { k -> state.pickingAction?.let { k to it } }
                activeActionPick?.let { lastActionPick.value = it }
                Overlay(
                    activeActionPick != null,
                    blocked = state.pickingApp != null,
                    onDismiss = { state.pickingAction = null },
                ) {
                    lastActionPick.value?.let { (k, kind) -> ButtonActionPicker(state, k, kind) }
                }

                val lastAppPick = remember { Last<Pair<ButtonKey, PressKind>>() }
                val activeAppPick = state.editingButton?.let { k -> state.pickingApp?.let { k to it } }
                activeAppPick?.let { lastAppPick.value = it }
                Overlay(
                    activeAppPick != null,
                    onDismiss = { state.pickingApp = null },
                ) {
                    lastAppPick.value?.let { (k, kind) -> ButtonAppPicker(state, k, kind) }
                }

                ChoicePopupHost()

                Blank(state.blank, state.blankSaver, state, onCovers = { covered = it })
            }
        }
    }
}

// --- Home ---------------------------------------------------------------------------------

@Composable
private fun Home(state: TvState) {
    val grid = rememberLazyGridState()
    val bar = remember { FocusRequester() }
    val gridEntry = remember { FocusRequester() }
    // A new order, or an automatic one reshuffling, moves the tiles under the focused one, and the
    // lazy grid keeps its scroll, so the focused row can end up under the Quick bar. Start again
    // from the first tile. (Manual order only changes in edit mode, which keeps its own focus.)
    val keys = state.homeApps.map { it.pkg }
    val lastOrder = remember { arrayOf(state.order) }
    LaunchedEffect(keys, state.order) {
        val newOrder = state.order != lastOrder[0]
        lastOrder[0] = state.order
        if (state.order == AppOrder.MANUAL && !newOrder) return@LaunchedEffect
        grid.scrollToItem(0)
        // At startup, Home's start. Not from the recommendations: their row keeps its own focus
        // (TvState.applyRecs).
        when (state.focused) {
            null -> state.focus(state.homeStart)
            RECS_KEY -> Unit
            else -> keys.firstOrNull()?.let(state::focus)
        }
    }
    // The recommendations come and go (as apps change them, and with edit mode). Coming in above
    // the first row, the grid would keep its first app at the top and leave them above the
    // screen: show them, if it was at the top.
    val hasRecs = state.homeCells.firstOrNull() is RecsCell
    LaunchedEffect(hasRecs) {
        if (hasRecs && grid.firstVisibleItemIndex == 1 && grid.firstVisibleItemScrollOffset == 0) grid.scrollToItem(0)
    }
    Box(Modifier.fillMaxSize()) {
        if (state.recsReady) TvGrid(
            cells = state.homeCells,
            grid = grid,
            focusTarget = state.focusTarget,
            lifted = state.lifted,
            entry = gridEntry,
            onFocused = {
                state.focused = it
                state.inBar = false
            },
            recsReset = state.recsReset,
            onRecFocused = { state.recIndex = it },
            recsGoTo = state.recsGoTo,
            onRecsGoneTo = { state.recsGoTo = null },
            onClick = { cell ->
                when (cell) {
                    is MoreCell -> state.openHidden()
                    is AppCell -> if (state.editing) state.toggleLift(cell.app) else state.launch(cell.app)
                    // Its cards open themselves (onRecClick).
                    is RecsCell -> Unit
                }
            },
            onLongClick = { app -> if (state.lifted == null) state.options = Options(app, Layer.HOME) },
            onRecClick = state::openRec,
            onRecLongClick = { card -> state.options = Options(card.app, Layer.HOME, fromRec = true) },
            onMoveLifted = state::moveLifted,
            onTopEdge = {
                if (!state.editing) runCatching { bar.requestFocus() }
                state.inBar = true
            },
        )
        val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        // No fade behind the bar, so the tiles stay in sight as they scroll under it.
        TopBar(fade = false) {
            AnimatedContent(
                state.editing to (state.lifted != null),
                // Unclipped, so the Quick bar's focus ring shows in full.
                transitionSpec = { fadeIn(fast) togetherWith fadeOut(fast) using SizeTransform(clip = false) },
                label = "bar",
            ) { (editing, carrying) ->
                when {
                    carrying -> Hints("OK" to "Drop", "Back" to "Cancel")
                    editing -> Hints("OK" to "Move", "Hold OK" to "Options", "Back" to "Done")
                    else -> QuickBar(state, bar, down = gridEntry)
                }
            }
        }
    }
    // Home is the bottom screen: Back only leaves edit mode, or hides the hidden apps.
    BackHandler {
        when {
            state.lifted != null -> state.cancelLift()
            state.editing -> state.stopEditing()
            state.showHidden -> state.closeHidden()
        }
    }
}

/**
 * The bar over the top of a screen, with the clock on a pill at its end. With [fade], a fade
 * behind it hides what scrolls under it (for a plain title); pass it only once the screen has
 * scrolled, so it never covers the first row's focus ring.
 */
@Composable
private fun TopBar(fade: Boolean, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shade by animateFloatAsState(if (fade) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "shade")
    Box(
        Modifier
            .fillMaxWidth()
            .height(GRID_TOP - 8.dp)
            .graphicsLayer { alpha = shade }
            .background(Brush.verticalGradient(0f to c.background, 0.75f to c.background, 1f to c.background.copy(alpha = 0f))),
    )
    Row(
        Modifier.fillMaxWidth().padding(start = SIDE, end = SIDE, top = TOP).height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
        Spacer(Modifier.weight(1f))
        // On a pill of the screen's own background (black with pure black), to stay readable over the tiles under it.
        Box(
            Modifier.height(48.dp).barPill(c.background).padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) { Clock() }
    }
}

private class BarAction(
    val icons: List<DrawableResource>,
    val label: String? = null,
    val onLongClick: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

/**
 * Home's Quick bar: the buttons Settings leaves on, then Settings. Down goes back to the tile it
 * was reached from.
 */
@Composable
private fun QuickBar(state: TvState, first: FocusRequester, down: FocusRequester) {
    val s = state.settings
    val d = state.device
    val updates by TvUpdates.get(LocalContext.current).state.collectAsState()
    val buttons = buildList {
        if (s.shows(QuickButton.SCREEN_SAVER)) add(
            BarAction(
                listOf(Res.drawable.ic_g_landscape),
                onLongClick = { state.saverPicker = SaverPicker.ALL },
                onClick = { state.pressScreenSaver() },
            ),
        )
        if (s.shows(QuickButton.GOOGLE_HOME) && d.googleHome != null) add(BarAction(listOf(Res.drawable.ic_g_home_iot_device)) { d.openGoogleHome() })
        if (s.shows(QuickButton.SOUND)) {
            val volume = when {
                d.volume <= 0f -> Res.drawable.ic_volume_off
                d.volume < 0.5f -> Res.drawable.ic_g_volume_down
                else -> Res.drawable.ic_volume_up
            }
            add(BarAction(listOfNotNull(volume, Res.drawable.ic_g_headphones.takeIf { d.bluetoothAudio })) { d.openSoundOutput() })
        }
        if (s.shows(QuickButton.BLUETOOTH)) {
            // Connected: earbuds or other Bluetooth audio, or a gamepad, which also shows beside it.
            val icon = when {
                !d.bluetoothOn -> Res.drawable.ic_bluetooth_disabled
                d.bluetoothAudio || d.gamepad -> Res.drawable.ic_bluetooth_connected
                else -> Res.drawable.ic_bluetooth
            }
            add(BarAction(listOfNotNull(icon, Res.drawable.ic_sports_esports.takeIf { d.gamepad })) { d.openBluetooth() })
        }
        if (s.shows(QuickButton.WIFI)) add(BarAction(listOf(Res.drawable.ic_wifi)) { state.apps.open(Intent(Settings.ACTION_WIFI_SETTINGS)) })
        if (updates.updates.isNotEmpty()) add(BarAction(listOf(Res.drawable.ic_g_download), label = "Update") { state.updatePopup = true })
        add(BarAction(listOf(Res.drawable.ic_settings)) { state.openSettings() })
    }
    Row(
        Modifier
            .onPreviewKeyEvent {
                if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) runCatching { down.requestFocus() }
                true
            }
            // Not clipped, so the buttons' focus rings can reach past the pill.
            .barPill(MaterialTheme.colorScheme.surfaceContainer)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        buttons.forEachIndexed { i, b ->
            // Settings, last, says when setup isn't finished; it then opens on Setup.
            val label = b.label ?: "Finish setup".takeIf { i == buttons.lastIndex && state.needsSetup }
            BarButton(b.icons, if (i == 0) Modifier.focusRequester(first) else Modifier, label, b.onLongClick, b.onClick)
        }
    }
}

/** A round Quick bar button, or a pill when it shows a second icon (what's connected) or a [label]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BarButton(
    icons: List<DrawableResource>,
    modifier: Modifier = Modifier,
    label: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val click = if (onLongClick != null) {
        Modifier
            .onKeyEvent {
                if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) { onLongClick(); true } else false
            }
            .combinedClickable(interaction, null, onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(interaction, null, onClick = onClick)
    }
    Row(
        modifier
            .height(40.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            // Inside the ring: it clips to its bounds, which would cut the ring off.
            .animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
            .clip(CircleShape)
            // A label asks for something, so it stands out without focus too.
            .background(if (focused || label != null) c.secondaryContainer else Color.Transparent)
            .then(click)
            .padding(start = 9.dp, end = if (label != null) 14.dp else 9.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (focused || label != null) c.onSecondaryContainer else c.onSurfaceVariant
        icons.forEach { Ico(it, tint = fg, size = 22.dp) }
        if (label != null) Text(label, style = MaterialTheme.typography.labelLarge, color = fg)
    }
}

/**
 * A pill in the top bar: [color], over a soft shadow of the screen's background that sets it off
 * from the tiles scrolling under it. The shadow stops short of the first row when Home is at the top.
 */
@Composable
private fun Modifier.barPill(color: Color): Modifier {
    val bg = MaterialTheme.colorScheme.background
    return dropShadow(CircleShape, Shadow(radius = 24.dp, color = bg.copy(alpha = 0.8f))).background(color, CircleShape)
}

/** Button hints (edit mode, Screen savers): each button, then what it does. */
@Composable
fun Hints(vararg hints: Pair<String, String>) {
    val c = MaterialTheme.colorScheme
    // On a pill like the Quick bar's, to stay readable over the tiles under it.
    Row(
        Modifier.height(48.dp).barPill(c.surfaceContainer).padding(start = 6.dp, end = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        hints.forEach { (button, action) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    button, style = MaterialTheme.typography.labelLarge, color = c.onSurface,
                    modifier = Modifier.clip(CircleShape).background(c.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(action, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
            }
        }
    }
}

// --- Options popup -------------------------------------------------------------------------

@Composable
private fun OptionsPanel(state: TvState, o: Options) {
    val app = o.app
    val first = Modifier.focusRequester(autoFocus())
    // Edit Home only moves tiles, so it goes with Manual order.
    val edit = o.from == Layer.HOME && !state.editing && state.isOnHome(app) && state.order == AppOrder.MANUAL
    Column(Modifier.width(400.dp)) {
        Row(Modifier.padding(start = 18.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TileArt(app, Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(10.dp)))
            Spacer(Modifier.width(16.dp))
            Text(app.label, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (edit) MenuItem(Res.drawable.ic_g_edit, "Edit Home", first) { state.startEditing(app) }
        if (state.isOnHome(app)) {
            MenuItem(Res.drawable.ic_remove, "Remove from Home", if (edit) Modifier else first) { state.removeFromHome(app) }
        } else {
            MenuItem(Res.drawable.ic_add, "Add to Home", first) { state.addToHome(app) }
        }
        if (state.hasRecs(app)) {
            val shown = state.recs.shows(app.pkg)
            MenuItem(
                if (shown) Res.drawable.ic_visibility_off else Res.drawable.ic_visibility,
                if (shown) "Hide recommendations" else "Show recommendations",
            ) { state.setRecsShown(app, !shown) }
        }
        MenuItem(Res.drawable.ic_info, "App info") {
            state.options = null
            state.apps.openInfo(app)
        }
    }
}

/** Live preview of Background dim over Home while the slider in Settings is being adjusted. */
@Composable
private fun BoxScope.DimPreview(dim: Float?) {
    val last = remember { Last<Float>() }
    dim?.let { last.value = it }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        dim != null,
        enter = fadeIn(motion.fastEffectsSpec()),
        exit = fadeOut(motion.fastEffectsSpec()),
    ) {
        val value = last.value ?: 0f
        val c = MaterialTheme.colorScheme
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = value))) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = TOP)
                    .width(560.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.surfaceContainer)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .noFocus(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Dim background", style = MaterialTheme.typography.titleMedium, color = c.onSurface)
                Slider(
                    value = value,
                    onValueChange = {},
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f).focusRing(true, CircleShape, gap = 2.dp, width = 3.dp),
                )
                Text(
                    if (value < 0.005f) "Off" else "${(value * 100f).roundToInt()}%",
                    style = MaterialTheme.typography.bodyLarge,
                    color = c.onSurfaceVariant,
                    modifier = Modifier.width(48.dp),
                    textAlign = TextAlign.End,
                )
            }
        }
    }
}

/** Picks a screen saver from the Home Quick bar and starts it at once. */
@Composable
private fun SaverPickerPanel(state: TvState, mode: SaverPicker) {
    val savers = when (mode) {
        SaverPicker.FAVORITES -> Saver.entries.filter { it in state.settings.savers }
        SaverPicker.ALL -> Saver.entries
    }
    val title = if (mode == SaverPicker.FAVORITES) "Favorite screen savers" else "Screen savers"
    val first = autoFocus(key = mode)
    Column(Modifier.width(360.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
        )
        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(84.dp)) {
            Column(
                Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                savers.forEachIndexed { i, saver ->
                    MenuItem(
                        saver.icon,
                        saver.label,
                        modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    ) { state.pickScreenSaver(saver) }
                }
            }
        }
    }
}

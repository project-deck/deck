package dev.ryly.deck.tv

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_add
import dev.ryly.deck.res.ic_g_edit
import dev.ryly.deck.res.ic_info
import dev.ryly.deck.res.ic_remove
import dev.ryly.deck.res.ic_settings
import dev.ryly.deck.res.ic_wifi
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.FocusLayer
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.MenuItem
import dev.ryly.deck.ui.common.Overlay
import dev.ryly.deck.ui.common.autoFocus
import dev.ryly.deck.ui.common.focusRing
import dev.ryly.deck.ui.common.hueSeed
import kotlinx.coroutines.delay
import kotlin.random.Random

/** Layout size: every TV is drawn as a 960 × 540 dp screen, whatever it reports. */
private const val SCREEN_W = 960f
private const val SCREEN_H = 540f

/** Deck's look, until DeckTV has a theme setting. */
private val LOOK = Look(seed = hueSeed(25f), theme = ThemeMode.DARK)

/** Keeps the last non-null value, so a popup's content survives its exit animation. */
private class Last<T> { var value: T? = null }

@Composable
fun TvRoot(state: TvState) {
    val window = LocalWindowInfo.current.containerSize
    val density = if (window.width > 0 && window.height > 0) {
        Density(minOf(window.width / SCREEN_W, window.height / SCREEN_H), fontScale = 1f)
    } else LocalDensity.current
    CompositionLocalProvider(LocalDensity provides density) {
        AppTheme(dark = true, look = LOOK, roundedText = false) {
            val motion = MaterialTheme.motionScheme
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                FocusLayer(blocked = state.layer != Layer.HOME || state.options != null, Modifier.fillMaxSize()) {
                    Home(state)
                }

                AnimatedVisibility(
                    state.layer != Layer.HOME,
                    enter = fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultEffectsSpec(), initialScale = 0.96f),
                    exit = fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f),
                ) {
                    FocusLayer(blocked = state.layer == Layer.HOME || state.options != null, Modifier.fillMaxSize()) {
                        AddAppsScreen(state)
                    }
                }

                val lastOptions = remember { Last<Options>() }
                state.options?.let { lastOptions.value = it }
                Overlay(state.options != null, onDismiss = { state.options = null }) {
                    lastOptions.value?.let { OptionsPanel(state, it) }
                }

                Blank(state.blank)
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
    Box(Modifier.fillMaxSize()) {
        if (state.apps.loaded) TvGrid(
            cells = state.homeCells,
            grid = grid,
            focusTarget = state.focusTarget,
            lifted = state.lifted,
            entry = gridEntry,
            onFocused = { state.focused = it },
            onClick = { cell ->
                when (cell) {
                    AddCell -> state.layer = Layer.ADD_APPS
                    is MoreCell -> state.openHidden()
                    is AppCell -> if (state.editing) state.toggleLift(cell.app) else state.apps.launch(cell.app)
                }
            },
            onLongClick = { app -> if (state.lifted == null) state.options = Options(app, Layer.HOME) },
            onMoveLifted = state::moveLifted,
            onTopEdge = { if (!state.editing) runCatching { bar.requestFocus() } },
        )
        val fast = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        TopBar(grid) {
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
 * The bar over the top of a grid screen. A fade behind it hides the rows that scroll under it,
 * and shows only once the grid has scrolled, so it never covers the first row's focus ring.
 */
@Composable
private fun TopBar(grid: LazyGridState, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    val scrolled by remember { derivedStateOf { grid.firstVisibleItemIndex > 0 || grid.firstVisibleItemScrollOffset > 0 } }
    val shade by animateFloatAsState(if (scrolled) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "shade")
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
        Clock()
    }
}

/** Home's Quick bar: Wi-Fi, Settings. Down goes back to the tile it was reached from. */
@Composable
private fun QuickBar(state: TvState, first: FocusRequester, down: FocusRequester) {
    Row(
        Modifier
            .onPreviewKeyEvent {
                if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) runCatching { down.requestFocus() }
                true
            }
            // Not clipped, so the buttons' focus rings can reach past the pill.
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        QuickButton(Res.drawable.ic_wifi, Modifier.focusRequester(first)) { state.apps.open(Intent(Settings.ACTION_WIFI_SETTINGS)) }
        QuickButton(Res.drawable.ic_settings) { state.apps.open(Intent(Settings.ACTION_SETTINGS)) }
    }
}

@Composable
private fun QuickButton(icon: org.jetbrains.compose.resources.DrawableResource, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier
            .size(40.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            .clip(CircleShape)
            .background(if (focused) c.secondaryContainer else Color.Transparent)
            .clickable(interaction, null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Ico(icon, tint = if (focused) c.onSecondaryContainer else c.onSurfaceVariant, size = 22.dp)
    }
}

/** Button hints for edit mode: each button, then what it does. */
@Composable
private fun Hints(vararg hints: Pair<String, String>) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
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

// --- Add apps ------------------------------------------------------------------------------

/** Every app, to pick which are on Home. */
@Composable
private fun AddAppsScreen(state: TvState) {
    val grid = rememberLazyGridState()
    val c = MaterialTheme.colorScheme
    Box(Modifier.fillMaxSize().background(c.background)) {
        val apps = state.allApps
        if (state.apps.loaded && apps.isEmpty()) {
            Text("No apps", Modifier.align(Alignment.Center), style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
        } else TvGrid(
            cells = apps.map(::AppCell),
            grid = grid,
            dim = { !state.isOnHome(it) },
            checked = { state.isOnHome(it) },
            onClick = { cell ->
                val app = (cell as? AppCell)?.app ?: return@TvGrid
                if (state.isOnHome(app)) state.home.remove(app.pkg) else state.home.add(app.pkg)
            },
            onLongClick = { state.options = Options(it, Layer.ADD_APPS) },
        )
        TopBar(grid) {
            Text("Add apps", style = MaterialTheme.typography.headlineSmall)
        }
    }
    BackHandler { state.layer = Layer.HOME }
}

// --- Options popup -------------------------------------------------------------------------

@Composable
private fun OptionsPanel(state: TvState, o: Options) {
    val app = o.app
    val first = Modifier.focusRequester(autoFocus())
    val edit = o.from == Layer.HOME && !state.editing && state.isOnHome(app)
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
        MenuItem(Res.drawable.ic_info, "App info") {
            state.options = null
            state.apps.openInfo(app)
        }
    }
}

// --- Blank ---------------------------------------------------------------------------------

/**
 * The idle screen: black, with a faint clock that moves every minute so it doesn't burn in.
 * Any button wakes it (MainActivity), and that press does nothing else.
 */
@Composable
private fun BoxScope.Blank(visible: Boolean) {
    AnimatedVisibility(visible, enter = fadeIn(tween(1000)), exit = fadeOut(tween(200))) {
        var spot by remember { mutableStateOf(randomSpot()) }
        LaunchedEffect(Unit) {
            while (true) {
                delay(60_000 - System.currentTimeMillis() % 60_000)
                spot = randomSpot()
            }
        }
        Box(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = SIDE, vertical = TOP)) {
            AnimatedContent(
                spot,
                Modifier.fillMaxSize(),
                transitionSpec = { fadeIn(tween(1500)) togetherWith fadeOut(tween(1500)) },
                label = "clock",
            ) { s ->
                Box(Modifier.fillMaxSize()) {
                    Clock(Modifier.align(s), big = 44.sp, small = 22.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f))
                }
            }
        }
    }
}

private fun randomSpot() = BiasAlignment(Random.nextFloat() * 2f - 1f, Random.nextFloat() * 2f - 1f)

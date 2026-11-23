package dev.ryly.deck.ui

import dev.ryly.deck.ui.common.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.launch
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import dev.ryly.deck.Idle
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Screen

/** Short side of the screen in dp at 100% UI scale (the RP5's 1080px at its stock 238dpi). */
private const val REFERENCE_SHORT_DP = 726f

/**
 * The app sizes itself from the screen's pixels and its own UI scale setting, ignoring the
 * system display size and font size, so system DPI tweaks don't reflow the launcher.
 */
@Composable
fun ScaledDensity(scale: Float, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val shortPx = remember(context) {
        val b = context.getSystemService(android.view.WindowManager::class.java).maximumWindowMetrics.bounds
        minOf(b.width(), b.height()).toFloat()
    }
    val density = remember(shortPx, scale) { Density(shortPx / REFERENCE_SHORT_DP * scale, 1f) }
    CompositionLocalProvider(LocalDensity provides density, content = content)
}

@Composable
fun App(vm: MainViewModel) = ScaledDensity(vm.settings.uiScale) {
    InlineKeyboard { AppContent(vm) }
}

/** Home <-> Deck: critically damped, so the long slide reads as one smooth move. */
private val SCREEN_SPRING = spring<Float>(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.0005f)

/** Ease for the cross-fade, so neither screen lingers half-transparent. */
private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

@Composable
private fun AppContent(vm: MainViewModel) {
    val s = vm.settings
    val motion = MotionScheme.expressive()
    val panelOpen = vm.panel != null || openChoice != null
    val overlay = vm.allApps || vm.galleryOpen || vm.switcherOpen || vm.notificationsOpen || vm.settingsOpen || panelOpen

    @Composable
    fun Themed(deck: Boolean, content: @Composable () -> Unit) =
        if (deck) PageTheme(vm, vm.deckPage, content) else AppTheme(s.home.theme.isDark(), s.home, s.roundedText, content)

    // Compose plays click sounds through the view; the deck can turn them off (e.g. while streaming).
    val view = LocalView.current
    val sounds = vm.screen != Screen.DECK || s.tapSounds
    SideEffect { view.isSoundEffectsEnabled = sounds }

    val inputMode = LocalInputModeManager.current
    LaunchedEffect(vm.gamepadTick) {
        if (vm.gamepadTick > 0) inputMode.requestInputMode(InputMode.Keyboard)
    }

    // 0 = Home, 1 = Deck. Home sits above the deck, so the deck slides up into view and back down.
    val progress = remember { Animatable(if (vm.screen == Screen.DECK) 1f else 0f, visibilityThreshold = 0.0005f) }
    // Speed (progress per second) a swipe was released at, handed to the animation that finishes it.
    val fling = remember { FloatArray(1) }
    LaunchedEffect(vm.screen) {
        val v = fling[0]
        fling[0] = 0f
        progress.animateTo(if (vm.screen == Screen.DECK) 1f else 0f, SCREEN_SPRING, initialVelocity = v)
    }
    val scope = rememberCoroutineScope()

    // Notifications panel: 0 hidden, 1 open. Swiping down on Home pulls it in 1:1.
    val notif = remember { Animatable(0f, visibilityThreshold = 0.0005f) }
    val notifFling = remember { FloatArray(1) }
    LaunchedEffect(vm.notificationsOpen) {
        val v = notifFling[0]
        notifFling[0] = 0f
        notif.animateTo(if (vm.notificationsOpen) 1f else 0f, SCREEN_SPRING, initialVelocity = v)
    }
    /** Finishes a drag of the panel; [v] is progress per second (positive = opening). */
    fun releaseNotif(v: Float) {
        val target = if (v > 1.2f) true else if (v < -1.2f) false else notif.value > 0.4f
        notifFling[0] = v
        if (target == vm.notificationsOpen) {
            notifFling[0] = 0f
            scope.launch { notif.animateTo(if (target) 1f else 0f, SCREEN_SPRING, initialVelocity = v) }
        } else vm.notificationsOpen = target
    }
    val showHome by remember { derivedStateOf { progress.value < 1f } }
    val showDeck by remember { derivedStateOf { progress.value > 0f } }
    // Swiping up on Home pulls the deck up 1:1. There's no swipe back down.
    val swipe = vm.screen == Screen.LAUNCHER && !overlay

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(swipe) {
                if (!swipe) return@pointerInput
                val tracker = VelocityTracker()
                val h = size.height.toFloat()
                // Direction is locked by the first movement: down = notifications, up = deck.
                var mode = 0
                detectVerticalDragGestures(
                    onDragStart = { tracker.resetTracking(); mode = 0 },
                    onDragEnd = {
                        if (mode > 0) { releaseNotif(tracker.calculateVelocity().y / (h * 0.6f)); return@detectVerticalDragGestures }
                        val v = -tracker.calculateVelocity().y / h
                        if (progress.value > 0.35f || (v > 1.2f && progress.value > 0.02f)) {
                            fling[0] = v.coerceAtLeast(0f)
                            vm.openDeck()
                        } else {
                            scope.launch { progress.animateTo(0f, SCREEN_SPRING, initialVelocity = v.coerceAtMost(0f)) }
                        }
                    },
                    onDragCancel = {
                        if (mode > 0) releaseNotif(0f) else scope.launch { progress.animateTo(0f, SCREEN_SPRING) }
                    },
                ) { change, dy ->
                    tracker.addPosition(change.uptimeMillis, change.position)
                    change.consume()
                    if (mode == 0) mode = if (dy > 0 && progress.value == 0f) 1 else -1
                    if (mode > 0) {
                        scope.launch { notif.snapTo((notif.value + dy / (h * 0.6f)).coerceIn(0f, 1f)) }
                        return@detectVerticalDragGestures
                    }
                    scope.launch { progress.snapTo((progress.value - dy / h).coerceIn(0f, 1f)) }
                }
            },
    ) {
        val h = constraints.maxHeight.toFloat()
        if (showHome || vm.screen == Screen.LAUNCHER) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val p = progress.value
                    translationY = -p * h
                    alpha = smooth(1f - p)
                },
            ) {
                Themed(false) {
                    FocusLayer(blocked = overlay || vm.screen != Screen.LAUNCHER, Modifier.fillMaxSize()) { LauncherScreen(vm) }
                }
            }
        }
        if (showDeck || vm.screen == Screen.DECK) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val p = progress.value
                    translationY = (1f - p) * h
                    alpha = smooth(p)
                },
            ) {
                Themed(true) {
                    FocusLayer(blocked = overlay || vm.screen != Screen.DECK, Modifier.fillMaxSize()) { DeckScreen(vm) }
                }
            }
        }

        Themed(vm.screen == Screen.DECK) {
            Box(Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    vm.allApps,
                    enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                    exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    FocusLayer(blocked = !vm.allApps || vm.switcherOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) { AllAppsScreen(vm) }
                }

                AnimatedVisibility(
                    vm.galleryOpen,
                    enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                    exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    FocusLayer(blocked = !vm.galleryOpen || vm.switcherOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) { GalleryScreen(vm) }
                }

                AnimatedVisibility(
                    vm.switcherOpen,
                    enter = fadeIn(motion.fastEffectsSpec()),
                    exit = fadeOut(motion.fastEffectsSpec()),
                ) {
                    FocusLayer(blocked = !vm.switcherOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) {
                        SwitcherScreen(vm, this@AnimatedVisibility)
                    }
                }

                AnimatedVisibility(
                    vm.settingsOpen,
                    enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                    exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
                ) {
                    FocusLayer(blocked = !vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) { SettingsScreen(vm) }
                }

                if (notif.value > 0f || vm.notificationsOpen) {
                    FocusLayer(blocked = !vm.notificationsOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) {
                        NotificationsPanel(vm, notif, ::releaseNotif)
                    }
                }

                Panels(vm)
                ChoicePopupHost()
            }
        }

        // Dimming darkens pixels as well as the backlight (helps OLED); OFF is pure black.
        val shade by animateFloatAsState(
            when (vm.idle) { Idle.AWAKE -> 0f; Idle.DIM -> 0.5f; Idle.OFF -> 1f },
            if (vm.idle == Idle.AWAKE) motion.fastEffectsSpec() else motion.slowEffectsSpec(),
            label = "shade",
        )
        if (shade > 0f) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = shade }.background(Color.Black))
        }
    }
}

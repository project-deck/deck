package dev.ryly.deck.ui

import dev.ryly.deck.ui.common.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.SoundEffectOnInteraction
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import dev.ryly.deck.Idle
import dev.ryly.deck.data.SwipeDown
import dev.ryly.deck.data.SwipeUp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Screen

/**
 * The app sizes itself from the screen's pixels and its own UI scale setting ([UiScale]),
 * ignoring the system display size and font size, so system DPI tweaks don't reflow the launcher.
 */
@Composable
fun ScaledDensity(scale: Float, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val px = remember(context) { UiScale.screenPx(context) }
    // A scale saved on a bigger screen (or before the limit) is held to this screen's range.
    val range = remember(context) { UiScale.range(context) }
    val fit = scale.coerceIn(range)
    val density = remember(px, fit) { Density(UiScale.density(px.first, px.second, fit), 1f) }
    val edge = remember(px, fit) { edgeFor(px.first, px.second, fit) }
    CompositionLocalProvider(LocalDensity provides density, LocalEdge provides edge, content = content)
}

@Composable
fun App(vm: MainViewModel) = ScaledDensity(vm.settings.uiScale) {
    InlineKeyboard { AppContent(vm) }
}

/** Home <-> Deck: critically damped, so the long slide reads as one smooth move. */
private val SCREEN_SPRING = spring<Float>(dampingRatio = 1f, stiffness = 720f, visibilityThreshold = 0.0005f)
/** Launcher exit when opening an app: scale down, fade out and blur in parallel with the incoming window. */
private const val LAUNCH_EXIT_MS = 240
private const val LAUNCH_EXIT_SCALE = 0.90f
private val LAUNCH_BLUR = 18.dp
private val LAUNCH_EASING = CubicBezierEasing(0.10f, 0.70f, 0.15f, 1.0f)

/** Which gesture a Home swipe turned into. SYSTEM_RECENTS: swipe up opens Android's recents, when Deck can't show its own App switcher. */
private enum class Swipe { NONE, IGNORED, NOTIFICATIONS, QUICK_SETTINGS, SWITCHER, SYSTEM_RECENTS, DECK }

internal fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

@Composable
private fun AppContent(vm: MainViewModel) {
    val s = vm.settings
    val motion = MotionScheme.expressive()
    val panelOpen = vm.panel != null || openChoice != null
    val overlay = vm.allApps || vm.galleryOpen || vm.switcherOpen || vm.notificationsOpen || vm.settingsOpen || vm.onboarding || panelOpen

    @Composable
    fun Themed(deck: Boolean, content: @Composable () -> Unit) =
        if (deck) PageTheme(vm, vm.deckPage, content) else AppTheme(s.home.theme.isDark(), s.home, s.roundedText, content)

    // Compose plays click sounds through the view; the deck can turn them off (e.g. while streaming).
    val view = LocalView.current
    // With Deck sounds, widgets play their own sounds instead (edit mode keeps the system ones).
    val sounds = vm.screen != Screen.DECK || (s.tapSounds && (!s.deckSounds || vm.editing))
    SideEffect {
        view.isSoundEffectsEnabled = sounds
        if (vm.hostView?.get() !== view) vm.hostView = java.lang.ref.WeakReference(view)
    }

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
    // App switcher. Swiping up on Home can pull it in 1:1.
    val switcher = rememberSwitcherMotion(vm.switcher)
    val sw = switcher.progress
    val switcherBlur = with(LocalDensity.current) { SWITCHER_BLUR.toPx() }
    val launchExit = remember { Animatable(0f) }
    val launchBlurPx = with(LocalDensity.current) { LAUNCH_BLUR.toPx() }
    LaunchedEffect(vm.launching, vm.launchTick) {
        if (vm.launching) {
            launchExit.snapTo(0f)
            launchExit.animateTo(1f, tween(LAUNCH_EXIT_MS, easing = LAUNCH_EASING))
            // Safety reset if the launched activity never stopped Deck (e.g. a translucent dialog).
            delay(400)
            launchExit.animateTo(0f, tween(160, easing = LAUNCH_EASING))
            vm.finishLaunch()
        } else {
            launchExit.snapTo(0f)
        }
    }

    // Home swipes, per the Swipe up and Swipe down settings. Up pulls the deck or the App switcher in 1:1;
    // down pulls the Notifications panel in 1:1, or opens Android's Quick Settings. There's no swipe back.
    val swipe = vm.screen == Screen.LAUNCHER && !overlay
    val up = s.swipeUp
    val down = s.swipeDown

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(swipe, up, down) {
                if (!swipe) return@pointerInput
                val tracker = VelocityTracker()
                val h = size.height.toFloat()
                val swH = h * 0.6f
                // Locked by the first movement.
                var mode = Swipe.NONE
                // Quick Settings: how far down the finger has gone, and whether the shade was pulled yet.
                var pulled = 0f
                var fired = false
                detectVerticalDragGestures(
                    onDragStart = { tracker.resetTracking(); mode = Swipe.NONE; pulled = 0f; fired = false },
                    onDragEnd = {
                        val vy = tracker.calculateVelocity().y
                        when (mode) {
                            Swipe.NOTIFICATIONS -> releaseNotif(vy / (h * 0.6f))
                            Swipe.QUICK_SETTINGS -> if (!fired && vy / h > 1.2f) vm.openQuickSettings()
                            Swipe.SWITCHER -> {
                                val v = -vy / swH
                                if (sw.value > 0.35f || (v > 1.2f && sw.value > 0.02f)) {
                                    switcher.fling(v.coerceAtLeast(0f))
                                    vm.openSwitcher()
                                } else {
                                    vm.switcher.cancel()
                                    switcher.settle(open = false, v.coerceAtMost(0f))
                                }
                            }
                            Swipe.DECK -> {
                                val v = -vy / h
                                if (progress.value > 0.35f || (v > 1.2f && progress.value > 0.02f)) {
                                    fling[0] = v.coerceAtLeast(0f)
                                    vm.openDeck()
                                } else {
                                    scope.launch { progress.animateTo(0f, SCREEN_SPRING, initialVelocity = v.coerceAtMost(0f)) }
                                }
                            }
                            Swipe.SYSTEM_RECENTS -> if (!fired && -vy / h > 1.2f) vm.openSwitcher()
                            Swipe.NONE, Swipe.IGNORED -> {}
                        }
                    },
                    onDragCancel = {
                        when (mode) {
                            Swipe.NOTIFICATIONS -> releaseNotif(0f)
                            Swipe.SWITCHER -> { vm.switcher.cancel(); switcher.settle(open = false) }
                            Swipe.DECK -> scope.launch { progress.animateTo(0f, SCREEN_SPRING) }
                            else -> {}
                        }
                    },
                ) { change, dy ->
                    tracker.addPosition(change.uptimeMillis, change.position)
                    change.consume()
                    if (mode == Swipe.NONE) {
                        mode = when {
                            dy > 0 && progress.value == 0f -> when (down) {
                                SwipeDown.NOTIFICATIONS -> Swipe.NOTIFICATIONS
                                SwipeDown.QUICK_SETTINGS -> Swipe.QUICK_SETTINGS
                                SwipeDown.NONE -> Swipe.IGNORED
                            }
                            else -> when (up) {
                                SwipeUp.SWITCHER -> when {
                                    vm.access.ownSwitcher -> Swipe.SWITCHER.also { vm.switcher.load() }
                                    vm.access.hasSwitcher -> Swipe.SYSTEM_RECENTS
                                    else -> Swipe.IGNORED
                                }
                                SwipeUp.DECK -> Swipe.DECK
                                SwipeUp.NONE -> Swipe.IGNORED
                            }
                        }
                    }
                    when (mode) {
                        Swipe.NOTIFICATIONS -> scope.launch { notif.snapTo((notif.value + dy / (h * 0.6f)).coerceIn(0f, 1f)) }
                        Swipe.QUICK_SETTINGS -> {
                            // Android's shade can't follow the finger, so it opens once the swipe is clearly meant.
                            pulled += dy
                            if (!fired && pulled > h * 0.12f) { fired = true; vm.openQuickSettings() }
                        }
                        Swipe.SWITCHER -> scope.launch { sw.snapTo((sw.value - dy / swH).coerceIn(0f, 1f)) }
                        // Like Quick Settings: Android's recents can't follow the finger.
                        Swipe.SYSTEM_RECENTS -> {
                            pulled -= dy
                            if (!fired && pulled > h * 0.12f) { fired = true; vm.openSwitcher() }
                        }
                        Swipe.DECK -> scope.launch { progress.snapTo((progress.value - dy / h).coerceIn(0f, 1f)) }
                        else -> {}
                    }
                }
            },
    ) {
        val h = constraints.maxHeight.toFloat()
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val t = if (vm.launching) launchExit.value else 0f
                val sc = 1f - (1f - LAUNCH_EXIT_SCALE) * t
                scaleX = sc
                scaleY = sc
                alpha = 1f - t
                val r = t * launchBlurPx
                renderEffect = if (r >= 1f) BlurEffect(r, r, TileMode.Clamp) else null
            },
        ) {
            if (showHome || vm.screen == Screen.LAUNCHER) {
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val p = progress.value
                        translationY = -p * h
                        alpha = smooth(1f - p)
                        // Blurred under the App switcher, which is see-through.
                        val r = sw.value.coerceIn(0f, 1f) * switcherBlur
                        renderEffect = if (r >= 1f) BlurEffect(r, r, TileMode.Decal) else null
                    },
                ) {
                    Themed(false) {
                        FocusLayer(blocked = overlay || vm.screen != Screen.LAUNCHER, Modifier.fillMaxSize()) {
                            LauncherScreen(vm)
                        }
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
                        FocusLayer(blocked = overlay || vm.screen != Screen.DECK, Modifier.fillMaxSize()) {
                            // Compose's own click sounds for widgets; the view flag above doesn't reach them.
                            SoundEffectOnInteraction(s.tapSounds && (!s.deckSounds || vm.editing)) { HoldToEditTimeout(vm) { DeckScreen(vm) } }
                        }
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
                        FocusLayer(blocked = !vm.allApps || vm.switcherOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize().ownTouches()) {
                            AllAppsScreen(vm)
                        }
                    }

                    AnimatedVisibility(
                        vm.galleryOpen,
                        enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                        exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        FocusLayer(blocked = !vm.galleryOpen || vm.switcherOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize().ownTouches()) {
                            GalleryScreen(vm)
                        }
                    }

                    SwitcherLayer(vm.switcher, switcher, blocked = vm.settingsOpen || panelOpen)

                    AnimatedVisibility(
                        vm.settingsOpen,
                        enter = scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) + fadeIn(motion.defaultEffectsSpec()),
                        exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.96f) + fadeOut(motion.fastEffectsSpec()),
                    ) {
                        FocusLayer(blocked = !vm.settingsOpen || panelOpen, Modifier.fillMaxSize().ownTouches()) {
                            SettingsScreen(vm)
                        }
                    }

                    if (notif.value > 0f || vm.notificationsOpen) {
                        FocusLayer(blocked = !vm.notificationsOpen || vm.settingsOpen || panelOpen, Modifier.fillMaxSize()) {
                            NotificationsPanel(vm, notif, ::releaseNotif)
                        }
                    }

                    // Over everything but popups, which its steps open (Add desktop, Home Assistant).
                    if (vm.onboarding) Themed(false) {
                        FocusLayer(blocked = panelOpen, Modifier.fillMaxSize().ownTouches()) { OnboardingScreen(vm) }
                    }

                    Panels(vm)
                    ChoicePopupHost()
                }
            }
        }

        // Settings → About → Show resource usage. Not focusable and ignores touches.
        if (s.showResourceUsage) {
            Themed(vm.screen == Screen.DECK) {
                ResourceOverlay(Modifier.align(Alignment.BottomStart).padding(12.dp))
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

/** Hold to edit: Long makes a hold in Deck mode take longer before edit mode opens. */
@Composable
private fun HoldToEditTimeout(vm: MainViewModel, content: @Composable () -> Unit) {
    val base = androidx.compose.ui.platform.LocalViewConfiguration.current
    // Always provided (only the timeout changes) so Deck mode's state survives entering edit mode.
    val long = !vm.editing && vm.settings.holdToEdit == dev.ryly.deck.data.HoldToEdit.LONG
    val config = remember(base, long) {
        object : androidx.compose.ui.platform.ViewConfiguration by base {
            override val longPressTimeoutMillis = if (long) dev.ryly.deck.data.HoldToEdit.LONG.ms else base.longPressTimeoutMillis
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalViewConfiguration provides config, content = content)
}

/**
 * Takes every touch on a full screen opened over Home (All apps, Gallery, Settings, the wizard),
 * so a tap that just misses one of its buttons never reaches Home under it.
 */
private fun Modifier.ownTouches() = pointerInput(Unit) {
    awaitEachGesture { awaitFirstDown(requireUnconsumed = false) }
}

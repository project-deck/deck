package dev.ryly.deck.ui

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.MotionDurationScale
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.compositionContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.res.*
import dev.ryly.deck.sys.DeviceState
import dev.ryly.deck.ui.common.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The Quick sidebar: brightness and volume over whatever is running, opened by holding the Home
 * button ([dev.ryly.deck.sys.HomeButton]). It's an accessibility overlay window, not an activity,
 * so the app under it keeps running. While open it takes the gamepad: Left and Right move between
 * the sliders, Up and Down change them, and B, Home or a tap outside closes it.
 */
class QuickSidebar(private val service: AccessibilityService) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private var window: Window? = null

    val isOpen: Boolean get() = window?.shown?.targetState == true

    fun show() {
        if (window != null) { window?.shown?.targetState = true; return }
        val w = runCatching { Window(SettingsStore(service).load()) }.getOrNull() ?: return
        window = w
        if (runCatching { wm.addView(w.view, layoutParams()) }.isFailure) { w.dispose(); window = null }
    }

    /** Slides it out, then removes the window; [now] removes it at once. */
    fun close(now: Boolean = false) {
        val w = window ?: return
        if (now) remove(w) else w.shown.targetState = false
    }

    private fun remove(w: Window) {
        if (window === w) window = null
        runCatching { wm.removeViewImmediate(w.view) }
        w.dispose()
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // Focusable (no FLAG_NOT_FOCUSABLE), so the gamepad comes here while it's open.
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = "Deck Quick sidebar"
    }

    /** One open sidebar: its view, and the lifecycle and live device state behind it. */
    private inner class Window(settings: Settings) : LifecycleOwner, SavedStateRegistryOwner {
        private val registry = LifecycleRegistry(this)
        private val saved = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry

        val shown = MutableTransitionState(false).apply { targetState = true }
        /** Brightness needs Modify system settings; without it its slider is grayed out. */
        private val canBrightness = android.provider.Settings.System.canWrite(service)
        private val device = DeviceState(service).apply { setMediaPolling(false); start() }
        private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + FixedMotion)
        private val recomposer = Recomposer(scope.coroutineContext)

        private val screenOff = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = close(now = true)
        }

        val view = ComposeView(service).apply {
            setViewTreeLifecycleOwner(this@Window)
            setViewTreeSavedStateRegistryOwner(this@Window)
            compositionContext = recomposer
            // Focused windows decide whether the system bars show: keep them hidden, as the game had them.
            addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: android.view.View) {
                    v.windowInsetsController?.apply {
                        systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        hide(android.view.WindowInsets.Type.systemBars())
                    }
                }
                override fun onViewDetachedFromWindow(v: android.view.View) {}
            })
            setContent {
                ScaledDensity(settings.uiScale) {
                    AppTheme(settings.home.theme.isDark(), settings.home, settings.roundedText) {
                        SidebarContent(shown, device, canBrightness, onClose = { close() })
                    }
                }
            }
        }

        init {
            saved.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            // Removed once it has slid out.
            scope.launch {
                snapshotFlow { shown.isIdle && !shown.currentState && !shown.targetState }.first { it }
                remove(this@Window)
            }
            service.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        }

        fun dispose() {
            runCatching { service.unregisterReceiver(screenOff) }
            view.disposeComposition()
            registry.currentState = Lifecycle.State.DESTROYED
            recomposer.cancel()
            scope.cancel()
            device.stop()
        }
    }

    private object FixedMotion : MotionDurationScale {
        override val scaleFactor = 1f
    }
}

@Composable
private fun SidebarContent(shown: MutableTransitionState<Boolean>, device: DeviceState, canBrightness: Boolean, onClose: () -> Unit) {
    val motion = MaterialTheme.motionScheme
    val scrim by animateFloatAsState(if (shown.targetState) 0.45f else 0f, motion.defaultEffectsSpec(), label = "scrim")
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { first.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = scrim))
            .pointerInput(Unit) { detectTapGestures { onClose() } }
            // B (Back) closes it on release, so the release doesn't reach the app below.
            .onPreviewKeyEvent { e ->
                if (e.key != Key.Back && e.key != Key.ButtonB && e.key != Key.Escape) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) onClose()
                true
            },
    ) {
        AnimatedVisibility(
            shown,
            Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally(motion.defaultSpatialSpec()) { it / 2 } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutHorizontally(motion.fastSpatialSpec()) { it / 2 } + fadeOut(motion.fastEffectsSpec()),
        ) {
            val edge = LocalEdge.current
            val c = MaterialTheme.colorScheme
            val colors = AccentColors(c.surfaceContainerHighest, c.onSurface, c.primary, c.onPrimary)
            val brightness by device.brightness.collectAsState()
            val volume by device.volume.collectAsState()
            Row(
                Modifier
                    .padding(end = edge.h(24.dp), top = edge.v(24.dp), bottom = edge.v(24.dp))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(36.dp))
                    .background(c.surfaceContainer)
                    // Taps between the sliders stay here instead of closing it.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val slider = Modifier.width(96.dp).fillMaxHeight()
                BigSlider(
                    brightness, device::setBrightness, Res.drawable.ic_brightness_high, colors,
                    if (canBrightness) slider.focusRequester(first) else slider,
                    enabled = canBrightness,
                    corner = 28.dp,
                    track = c.surfaceContainerHighest,
                )
                BigSlider(
                    volume, device::setVolume, if (volume <= 0f) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up, colors,
                    if (canBrightness) slider else slider.focusRequester(first),
                    corner = 28.dp,
                    track = c.surfaceContainerHighest,
                )
            }
        }
    }
}

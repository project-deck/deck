package dev.ryly.deck.ui

import android.accessibilityservice.AccessibilityService
import androidx.activity.compose.BackHandler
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.res.*
import dev.ryly.deck.sys.DeviceState
import dev.ryly.deck.ui.common.glyph
import dev.ryly.deck.ui.common.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The Quick sidebar: brightness and volume over whatever is running, opened by holding the Home
 * button ([dev.ryly.deck.sys.HomeButton]) or Home's Brightness and Volume buttons. It's an
 * accessibility overlay window ([OverlayWindow]), not an activity, so the app under it keeps
 * running. With the gamepad, Left and Right move between the sliders, Up and Down change them,
 * and B, Home or a tap outside closes it.
 */
class QuickSidebar(private val service: AccessibilityService) {
    enum class Slider { BRIGHTNESS, VOLUME }

    private var window: Window? = null
    /** The slider focused last, which the next opening focuses unless it's asked for another. */
    private var last = Slider.BRIGHTNESS

    val isOpen: Boolean get() = window?.shown?.targetState == true

    /**
     * Opens it with [slider] focused (the last one when null). With [gamepad] false (opened by
     * touch), nothing is focused until the gamepad is used.
     */
    fun show(slider: Slider? = null, gamepad: Boolean = true) {
        window?.let(::remove)
        val w = runCatching { Window(SettingsStore(service).load(), slider ?: last, gamepad) }.getOrNull() ?: return
        window = w
        if (!w.overlay.add()) remove(w)
    }

    /** Slides it out, then removes the window; [now] removes it at once. */
    fun close(now: Boolean = false) {
        val w = window ?: return
        if (now) remove(w) else {
            w.shown.targetState = false
            // The app under it gets the gamepad and touches back at once, not after the animation.
            w.overlay.interactive = false
        }
    }

    private fun remove(w: Window) {
        if (window === w) window = null
        w.overlay.remove()
        w.device.stop()
    }

    /** One open sidebar: its window, and the live device state behind it. */
    private inner class Window(settings: Settings, slider: Slider, gamepad: Boolean) {
        val shown = MutableTransitionState(false).apply { targetState = true }
        /** Brightness needs Modify system settings; without it its slider is grayed out. */
        private val canBrightness = android.provider.Settings.System.canWrite(service)
        val device = DeviceState(service).apply { setMediaPolling(false); start() }

        val overlay = OverlayWindow(service, "Deck Quick sidebar", onScreenOff = { remove(this) }) {
            ScaledDensity(settings.uiScale) {
                AppTheme(settings.home.theme.isDark(), settings.home, settings.roundedText) {
                    SidebarContent(
                        shown, device, canBrightness,
                        focus = if (canBrightness) slider else Slider.VOLUME,
                        gamepad = gamepad,
                        onFocused = { last = it },
                        onClose = { close() },
                    )
                    // Removed once it has slid out.
                    LaunchedEffect(Unit) {
                        snapshotFlow { shown.isIdle && !shown.currentState && !shown.targetState }.first { it }
                        remove(this@Window)
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarContent(
    shown: MutableTransitionState<Boolean>,
    device: DeviceState,
    canBrightness: Boolean,
    focus: QuickSidebar.Slider,
    gamepad: Boolean,
    onFocused: (QuickSidebar.Slider) -> Unit,
    onClose: () -> Unit,
) {
    val motion = MaterialTheme.motionScheme
    val scrim by animateFloatAsState(if (shown.targetState) 0.45f else 0f, motion.defaultEffectsSpec(), label = "scrim")
    val brightnessFocus = remember { FocusRequester() }
    val volumeFocus = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    // Until the gamepad has focused [focus]: the window gaining focus puts it on the first slider by itself.
    var placed by remember { mutableStateOf(false) }
    val input = LocalInputModeManager.current
    // Opened with a button (Home, or Home's Quick bar with the gamepad): gamepad focus from the start.
    LaunchedEffect(Unit) { if (gamepad) input.requestInputMode(InputMode.Keyboard) }
    // Opened by touch, nothing is focused until the gamepad is used.
    LaunchedEffect(input.inputMode) {
        if (input.inputMode != InputMode.Keyboard) return@LaunchedEffect
        delay(50)
        if (!placed || !hasFocus) {
            placed = true
            runCatching { (if (focus == QuickSidebar.Slider.VOLUME) volumeFocus else brightnessFocus).requestFocus() }
        }
    }
    // B, Back or Escape with nothing focused (opened by touch) reach the window, not the sliders.
    BackHandler { onClose() }
    // Only where the gamepad puts focus counts as the last slider.
    fun focused(slider: QuickSidebar.Slider) { if (placed && input.inputMode == InputMode.Keyboard) onFocused(slider) }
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
            }
            .onFocusChanged { hasFocus = it.hasFocus },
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
                    brightness, device::setBrightness, Res.drawable.ic_brightness_high.glyph, colors,
                    slider.focusRequester(brightnessFocus).onFocusChanged { if (it.hasFocus) focused(QuickSidebar.Slider.BRIGHTNESS) },
                    enabled = canBrightness,
                    corner = 28.dp,
                    showValueOnTouch = true,
                    track = c.surfaceContainerHighest,
                )
                BigSlider(
                    volume, device::setVolume, (if (volume <= 0f) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up).glyph, colors,
                    slider.focusRequester(volumeFocus).onFocusChanged { if (it.hasFocus) focused(QuickSidebar.Slider.VOLUME) },
                    corner = 28.dp,
                    showValueOnTouch = true,
                    track = c.surfaceContainerHighest,
                )
            }
        }
    }
}

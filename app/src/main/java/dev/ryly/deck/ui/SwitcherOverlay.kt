package dev.ryly.deck.ui

import android.accessibilityservice.AccessibilityService
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import dev.ryly.deck.data.Settings
import dev.ryly.deck.data.SettingsStore
import dev.ryly.deck.data.SwitcherRepository
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.sys.Access
import dev.ryly.deck.ui.common.*
import androidx.compose.ui.platform.LocalDensity
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Deck's App switcher over another app, opened by pressing the Home button twice
 * ([dev.ryly.deck.sys.HomeButton]). The same switcher as Home's, in an accessibility overlay
 * window ([OverlayWindow]): the app stays in front under it, and closing the switcher (B, a tap
 * outside, a swipe down) shows it again as it was. Choosing an app switches to it.
 *
 * The system bars stay as the app had them, so it doesn't move. The app shows through the
 * switcher's background, blurred. It shows once the list is fresh, so the apps don't move around after it opens: the first Home
 * press already starts loading it ([prefetch]).
 */
class SwitcherOverlay(private val service: AccessibilityService) {
    private val scope: CoroutineScope = MainScope()
    private var settings = Settings()
    private val model = SwitcherModel(service, scope, { settings }, { Access.now })
    private var window: OverlayWindow? = null
    /** Waiting for the list before it shows. */
    private var opening: Job? = null

    val isOpen: Boolean get() = model.open || opening?.isActive == true

    /** Starts loading the list, for a [show] that may follow. */
    fun prefetch() = model.load()

    /** Drops a [prefetch] that turned out to be a single Home press, not a double press. */
    fun cancelPrefetch() = model.cancel()

    fun show() {
        if (opening?.isActive == true) return
        // Still sliding out: a new one starts over, with the new list.
        window?.let(::remove)
        settings = SettingsStore(service).load()
        model.load()
        opening = scope.launch {
            withTimeoutOrNull(LIST_WAIT_MS) { model.awaitList() }
            // Capture the live foreground app before adding the overlay window: an app opened for
            // the first time has no saved Android task snapshot yet, and an older one is stale.
            val fgTaskId = model.foregroundTaskId
            if (model.previews && fgTaskId != null) {
                val bmp = withTimeoutOrNull(CAPTURE_WAIT_MS) { SwitcherRepository.captureScreen() }
                if (bmp != null) model.setLivePreview(fgTaskId, bmp)
            }
            model.open = true
            val s = settings
            lateinit var w: OverlayWindow
            w = OverlayWindow(service, "Deck App switcher", onScreenOff = { remove(w) }, lightBars = !dark(s)) {
                ScaledDensity(s.uiScale) {
                    AppTheme(s.home.theme.isDark(), s.home, s.roundedText) {
                        Content(onGone = { remove(w) }, onOpen = { w.interactive = it }, blur = if (w.canBlur) { r -> w.blurBehind = r } else null)
                    }
                }
            }
            window = w
            if (!w.add()) remove(w)
        }
    }

    /** [isDark] outside composition, for the system bars' icons. */
    private fun dark(s: Settings) = when (s.home.theme) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.AUTO -> service.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    /** Slides it out, then removes the window; [now] removes it at once. */
    fun close(now: Boolean = false) {
        opening?.cancel()
        model.open = false
        // The app under it gets the gamepad and touches back at once, not after the animation.
        window?.interactive = false
        if (now) window?.let(::remove)
    }

    /** The service is going away. */
    fun destroy() {
        close(now = true)
        scope.cancel()
    }

    private fun remove(w: OverlayWindow) {
        if (window === w) window = null
        model.open = false
        model.onClosed()
        w.remove()
        model.dropPreviews()
    }

    @androidx.compose.runtime.Composable
    private fun Content(onGone: () -> Unit, onOpen: (Boolean) -> Unit, blur: ((Int) -> Unit)?) {
        val motion = rememberSwitcherMotion(model)
        // Opened with the Home button, which the window never sees: gamepad focus from the start,
        // as Home takes it at any button press.
        val input = LocalInputModeManager.current
        LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
        LaunchedEffect(Unit) { snapshotFlow { model.open }.collect(onOpen) }
        // The blur comes and goes with the switcher.
        val blurPx = with(LocalDensity.current) { SWITCHER_BLUR.roundToPx() }
        if (blur != null) LaunchedEffect(Unit) {
            snapshotFlow { (motion.progress.value.coerceIn(0f, 1f) * blurPx).roundToInt() }.collect(blur)
        }
        // Removed once it has faded out.
        LaunchedEffect(Unit) {
            snapshotFlow { !model.open && motion.progress.value == 0f && !motion.progress.isRunning }.first { it }
            onGone()
        }
        // Without blur, more of the background, so the app under it doesn't get in the way.
        SwitcherLayer(model, motion, backgroundAlpha = if (blur != null) SWITCHER_BACKGROUND_ALPHA else 0.92f)
    }
    private companion object {
        /** The longest it waits for the list before showing the last one. */
        const val LIST_WAIT_MS = 800L
        /** The longest it waits for a live foreground screen capture before showing the overlay. */
        const val CAPTURE_WAIT_MS = 500L
    }
}

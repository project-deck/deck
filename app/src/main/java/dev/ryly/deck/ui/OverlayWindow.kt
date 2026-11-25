package dev.ryly.deck.ui

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.OnBackPressedDispatcherOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.setViewTreeOnBackPressedDispatcherOwner
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.compositionContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * A full-screen accessibility overlay window that draws [content] over whatever is running,
 * for the [QuickSidebar] and the [SwitcherOverlay]. It isn't an activity, so the app under it
 * keeps its task and comes back as it was when the window goes.
 *
 * It takes the gamepad and touches while it's [interactive]. B, Back or Escape that nothing in
 * [content] used goes to its OnBackPressedDispatcher, so BackHandler works as in an activity. The
 * screen turning off calls [onScreenOff].
 *
 * The system bars stay as the app had them: a focused window decides whether they show, and
 * changing that would make the app under it shift. [content] draws under them, ignoring them, and
 * [lightBars] gives the bars dark icons, for a light [content].
 */
class OverlayWindow(
    private val service: AccessibilityService,
    private val title: String,
    private val onScreenOff: () -> Unit,
    private val lightBars: Boolean = false,
    content: @Composable () -> Unit,
) : LifecycleOwner, SavedStateRegistryOwner, OnBackPressedDispatcherOwner {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val registry = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = saved.savedStateRegistry
    override val onBackPressedDispatcher = OnBackPressedDispatcher()

    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main + FixedMotion)
    private val recomposer = Recomposer(scope.coroutineContext)
    private var removed = false
    private var added = false
    /** The system bars the app under it shows, read just before the window is added. */
    private var shownBars = 0
    /** The device can blur what's behind the window now (not in battery saver, for one). */
    val canBlur: Boolean get() = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)

    /** Blurs what's behind the window by this radius in px; 0 for none. Needs [canBlur]. */
    var blurBehind = 0
        set(r) {
            if (field == r) return
            field = r
            params.blurBehindRadius = r
            params.flags = if (r > 0) params.flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
            else params.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND.inv()
            update()
        }
    private val params = layoutParams()

    /**
     * Takes the gamepad and touches. Turned off as soon as it starts to close, so input goes back
     * to the app under it while it animates out.
     */
    var interactive = true
        set(on) {
            if (field == on) return
            field = on
            val off = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            params.flags = if (on) params.flags and off.inv() else params.flags or off
            update()
        }

    private fun update() {
        if (added && !removed) runCatching { wm.updateViewLayout(root, params) }
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onScreenOff()
    }

    private val compose = ComposeView(service).apply {
        compositionContext = recomposer
        setContent {
            CompositionLocalProvider(LocalOnBackPressedDispatcherOwner provides this@OverlayWindow, content = content)
        }
    }

    private val root = object : FrameLayout(service) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (super.dispatchKeyEvent(event)) return true
            if (event.keyCode != KeyEvent.KEYCODE_BACK && event.keyCode != KeyEvent.KEYCODE_BUTTON_B &&
                event.keyCode != KeyEvent.KEYCODE_ESCAPE) return false
            // On release, as in an activity, so the release doesn't reach the app below.
            if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
            return true
        }
    }.apply {
        setViewTreeLifecycleOwner(this@OverlayWindow)
        setViewTreeSavedStateRegistryOwner(this@OverlayWindow)
        setViewTreeOnBackPressedDispatcherOwner(this@OverlayWindow)
        addView(compose)
        // A focused window decides whether the system bars show: ask for the ones the app showed,
        // so nothing under it changes.
        addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                val c = v.windowInsetsController ?: return
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                for (type in intArrayOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars())) {
                    if (shownBars and type != 0) c.show(type) else c.hide(type)
                }
                if (lightBars) {
                    val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    c.setSystemBarsAppearance(light, light)
                }
            }
            override fun onViewDetachedFromWindow(v: View) {}
        })
    }

    init {
        saved.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        scope.launch { recomposer.runRecomposeAndApplyChanges() }
        service.registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
    }

    /** Puts the window on screen; false (and the window is gone) when the system refused it. */
    fun add(): Boolean {
        // This window sits above the bars, so its own insets never show them. The window metrics
        // still do: they're what an app's window gets now.
        runCatching {
            val insets = wm.currentWindowMetrics.windowInsets
            shownBars = intArrayOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars())
                .filter { insets.isVisible(it) }.fold(0) { a, t -> a or t }
        }
        val ok = runCatching { wm.addView(root, params) }.isSuccess
        added = ok
        if (!ok) remove()
        return ok
    }

    /** Takes the window off the screen at once and ends its composition. */
    fun remove() {
        if (removed) return
        removed = true
        runCatching { wm.removeViewImmediate(root) }
        runCatching { service.unregisterReceiver(screenOff) }
        compose.disposeComposition()
        registry.currentState = Lifecycle.State.DESTROYED
        recomposer.cancel()
        scope.cancel()
    }

    private fun layoutParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // Focusable (no FLAG_NOT_FOCUSABLE), so the gamepad comes here while it's shown.
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        title = this@OverlayWindow.title
    }

    // The window has no activity to take the system's animation scale from.
    private object FixedMotion : MotionDurationScale {
        override val scaleFactor = 1f
    }
}

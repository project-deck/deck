package dev.ryly.deck.ui.common

import androidx.compose.ui.unit.Dp
import android.provider.Settings
import android.view.inputmethod.EditorInfo
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.WindowInfo
import kotlinx.coroutines.delay

// Moved unchanged from app/ (Focus.kt), so Deck and DeckTV share them.

/** Whether anything inside the enclosing [FocusLayer] has focus. */
class FocusLayerState {
    var hasFocus by mutableStateOf(false)
    /** Optional screen-owned focus restore when this layer unblocks; returns true if handled. */
    var restoreFocus: (() -> Boolean)? = null
}

val LocalFocusLayer = staticCompositionLocalOf<FocusLayerState?> { null }

/**
 * One stacked layer of UI (a screen, a full-screen menu, a popup). While [blocked], focus can't
 * move into it, so the gamepad can't wander behind whatever is on top. Focus already inside is
 * dropped when it becomes blocked, and put back on the last focused item when it's unblocked.
 */
@Composable
fun FocusLayer(blocked: Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val state = remember { FocusLayerState() }
    val requester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val inputModes = LocalInputModeManager.current
    var wasBlocked by remember { mutableStateOf(blocked) }
    LaunchedEffect(blocked) {
        val previouslyBlocked = wasBlocked
        wasBlocked = blocked
        if (blocked) {
            // Wait a moment: whatever opened on top usually takes focus itself.
            delay(80)
            if (state.hasFocus) {
                // Not forced first: that runs each focusRestorer's onExit, which saves where focus
                // was, so unblocking puts it back there. A forced clear skips them, and focus
                // would come back to the restorer's fallback instead.
                focus.clearFocus(force = false)
                if (state.hasFocus) focus.clearFocus(force = true)
            }
        } else if (previouslyBlocked) {
            delay(80)
            if (inputModes.inputMode == InputMode.Keyboard && !state.hasFocus && state.restoreFocus?.invoke() != true) {
                runCatching { requester.requestFocus() }
            }
        }
    }
    CompositionLocalProvider(LocalFocusLayer provides state) {
        Box(
            modifier
                .onFocusChanged { state.hasFocus = it.hasFocus }
                .focusProperties { onEnter = { if (blocked) cancelFocusChange() } }
                .focusGroup(),
            propagateMinConstraints = true,
        ) {
            // Separate focusGroup so focusRestorer's onEnter isn't overwritten by the blocker above.
            Box(
                Modifier
                    .focusRequester(requester)
                    .focusRestorer()
                    .focusGroup(),
                propagateMinConstraints = true,
                content = content,
            )
        }
    }
}

/** Never lets focus into this subtree (touch-only areas). */
fun Modifier.noFocus() = focusProperties { onEnter = { cancelFocusChange() } }.focusGroup()

/**
 * Initial focus for a menu: requested when it appears, when [active] turns on (e.g. a tab
 * becomes the visible one) and when [key] changes (e.g. the first item changed).
 *
 * Touch mode can't focus clickables, so a menu opened by touch has nothing focused. The first
 * d-pad press then makes Android focus whatever comes first in the tree (in All apps, the tabs),
 * so on the switch back to the gamepad this is requested again, unless the layer already had
 * focus before touch took over (the user had picked something with the d-pad).
 */
@Composable
fun autoFocus(active: Boolean = true, key: Any? = null): FocusRequester {
    val r = remember { FocusRequester() }
    val layer = LocalFocusLayer.current
    val mode = LocalInputModeManager.current.inputMode
    val isActive by rememberUpdatedState(active)
    val hadFocus = remember { BooleanArray(1) }
    LaunchedEffect(active, key) {
        if (!active) return@LaunchedEffect
        delay(50)
        runCatching { r.requestFocus() }
    }
    LaunchedEffect(mode) {
        if (mode == InputMode.Touch) {
            hadFocus[0] = layer?.hasFocus == true
            return@LaunchedEffect
        }
        if (!isActive || hadFocus[0]) return@LaunchedEffect
        delay(50)
        runCatching { r.requestFocus() }
    }
    return r
}

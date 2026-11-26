package dev.ryly.deck.ui

import androidx.compose.ui.unit.Dp
import dev.ryly.deck.ui.common.*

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

/**
 * Gboard ignores IME_FLAG_NO_FULLSCREEN (which Compose sets) and switches to its full-screen
 * extract editor on this short landscape screen. IME_FLAG_NO_EXTRACT_UI keeps it inline.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun InlineKeyboard(content: @Composable () -> Unit) {
    InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(
                PlatformTextInputMethodRequest { info ->
                    request.createInputConnection(info).also {
                        info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
                    }
                },
            )
        },
        content = content,
    )
}

/**
 * Wraps a text field so Deck Keyboard receives its [hint] (Compose doesn't set
 * EditorInfo.hintText) and Compose hides its touch cursor handle while Deck Keyboard is open
 * (otherwise its sub-panel popup draws on top of the keyboard).
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun KeyboardField(hint: String? = null, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val imeOpen = WindowInsets.isImeVisible
    val hideHandles = imeOpen && remember(imeOpen) {
        Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/') == "dev.ryly.deck.keyboard"
    }
    val real = LocalWindowInfo.current
    val info = remember(real, hideHandles) {
        if (!hideHandles) real else object : WindowInfo by real {
            override val isWindowFocused: Boolean get() = false
        }
    }
    val body: @Composable () -> Unit = {
        CompositionLocalProvider(LocalWindowInfo provides info, content = content)
    }
    if (hint.isNullOrEmpty()) body()
    else InterceptPlatformTextInput(
        interceptor = { request, next ->
            next.startInputMethod(
                PlatformTextInputMethodRequest { ei ->
                    request.createInputConnection(ei).also { ei.hintText = hint }
                },
            )
        },
        content = body,
    )
}

/**
 * Scrolls focus into view with [ahead] of room past it, so the next item (and a group header
 * before it) shows too (gamepad guide, rule 6). Capped so the focused item stays fully visible.
 */
@Composable
fun rememberShowAhead(ahead: Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density, ahead) {
        val m = with(density) { ahead.toPx() }
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val margin = m.coerceAtMost((containerSize - size) / 2f).coerceAtLeast(0f)
                val start = offset - margin
                val end = offset + size + margin - containerSize
                return when { start < 0f -> start; end > 0f -> end; else -> 0f }
            }
        }
    }
}

/** Scrolls a lazy list so the focused item sits in the middle, as far as the list's padding allows. */
@Composable
fun rememberCentered(): androidx.compose.foundation.gestures.BringIntoViewSpec = remember {
    object : androidx.compose.foundation.gestures.BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
            offset + size / 2f - containerSize / 2f
    }
}

package dev.ryly.deck.keyboard

import android.content.ComponentCallbacks2
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * Deck Keyboard: a full-screen, gamepad-first keyboard. It types into its own text field, and
 * by default replaces the app's text only on OK ([KbSettings.liveTyping] sends each key instead).
 */
class KeyboardService : InputMethodService(), LifecycleOwner, SavedStateRegistryOwner, EditSink {
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedState = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry

    private lateinit var suggest: Suggest
    private lateinit var feedback: Feedback
    val settings: KbSettings get() = Store.settings
    val state = KeyboardState(this)

    /** Counts openings (the window coming on screen), so the UI plays its open animation each time. */
    val opened = mutableIntStateOf(0)
    /** Closing: the UI plays the open animation in reverse, then calls [hideNow]. */
    val closingAnim = mutableStateOf(false)
    private var live = false
    /** Where the app's text starts in its field, or -1 when the app doesn't share its text. */
    private var appStart = -1
    private var appLength = 0
    private var lastShift = 0L
    private var closing = false
    private val handler = Handler(Looper.getMainLooper())
    private var hold: Hold? = null

    override fun onCreate() {
        super.onCreate()
        savedState.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        Store.load(this)
        feedback = Feedback(this)
        suggest = Suggest(this) { words, showOffensive ->
            state.suggestions = words
            state.offerShowOffensive = showOffensive
            state.clampTopFocus()
        }
    }

    override fun onDestroy() {
        suggest.close()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    // ---- Window: a full-screen overlay that doesn't resize the app ----------------------------
    //
    // The window covers the screen, but tells Android the keyboard is only a few pixels tall
    // (REPORTED_PX), so the app underneath keeps its size. Android animates a keyboard window
    // itself as it shows (InsetsController, in the app):
    // - With a height of 0 it counts as floating, and slides up 80dp from below while fading in.
    // - Otherwise it slides up by its height, and stays hidden while the animated height rounds
    //   to 0px. At 1px that's the whole animation (about 285ms); at 4px, only its first moments.
    // So 4px: hardly any slide or delay, and the keyboard's own animation shows (KeyboardUi).

    private var view: View? = null

    /** The UI was let go while hidden ([releaseUi]); it's composed again before the next showing. */
    private var uiReleased = false

    override fun onCreateInputView(): View {
        window.window?.decorView?.let {
            it.setViewTreeLifecycleOwner(this)
            it.setViewTreeSavedStateRegistryOwner(this)
        }
        uiReleased = false
        return ComposeView(this).apply {
            setContent { KeyboardUi(this@KeyboardService) }
        }.also { view = it }
    }

    // ---- Memory while hidden ---------------------------------------------------------------------
    //
    // The keyboard's process stays alive between uses, so it holds as little as it can while
    // hidden: the spell checker session (which keeps the spell checker's app running) closes at
    // once, and the UI is let go when memory runs low or after a while unused.

    override fun onWindowHidden() {
        super.onWindowHidden()
        suggest.idle()
        handler.removeCallbacks(releaseUiLater)
        handler.postDelayed(releaseUiLater, RELEASE_UI_MS)
    }

    private val releaseUiLater = Runnable { releaseUi() }

    private fun releaseUi() {
        val v = view as? ComposeView ?: return
        if (isInputViewShown || uiReleased) return
        v.disposeComposition()
        uiReleased = true
    }

    private fun restoreUi() {
        handler.removeCallbacks(releaseUiLater)
        if (!uiReleased) return
        (view as? ComposeView)?.setContent { KeyboardUi(this@KeyboardService) }
        uiReleased = false
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (isInputViewShown) return
        // UI_HIDDEN (closing Deck Keyboard's Settings) and BACKGROUND aren't memory pressure.
        val critical = level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE
        if (critical || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            suggest.idle()
            releaseUi()
        }
        if (critical) suggest.dropWords()
    }

    override fun onEvaluateFullscreenMode() = false

    /** Show even when a hardware keyboard is attached; gamepads often count as one. */
    override fun onEvaluateInputViewShown() = true

    /** Never Android's own extract field: the keyboard has its own text field. */
    override fun onUpdateExtractingVisibility(ei: EditorInfo) = setExtractViewShown(false)

    /**
     * Full height from the start, over the status bar too, so the window's top never moves
     * (Android would animate that). The UI pads for the system bars itself.
     */
    @Suppress("DEPRECATION")
    override fun onConfigureWindow(win: android.view.Window, isFullscreen: Boolean, isCandidatesOnly: Boolean) {
        win.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        win.attributes = win.attributes.apply { setFitInsetsTypes(0) }
        WindowCompat.setDecorFitsSystemWindows(win, false)
        win.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        win.navigationBarColor = Color.TRANSPARENT
        win.statusBarColor = Color.TRANSPARENT
        // No system slide: the keyboard animates itself, in and out (KeyboardUi).
        win.setWindowAnimations(0)
    }

    private fun fillScreen() {
        val w = window.window ?: return
        onConfigureWindow(w, false, false)
        w.findViewById<View>(android.R.id.inputArea)?.let { area ->
            area.layoutParams = area.layoutParams?.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
                (this as? LinearLayout.LayoutParams)?.gravity = Gravity.BOTTOM
                (this as? FrameLayout.LayoutParams)?.gravity = Gravity.BOTTOM
            }
        }
        view?.let { v -> v.layoutParams = v.layoutParams?.apply { height = ViewGroup.LayoutParams.MATCH_PARENT } }
        if (blurs()) {
            w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            setBlur(1f) // Faded out on close (setBlur), back to full here.
        } else w.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
    }

    /** The blur behind: [f] is 0 (none) to 1 (full). */
    fun setBlur(f: Float) {
        val w = window.window ?: return
        if (w.attributes.flags and WindowManager.LayoutParams.FLAG_BLUR_BEHIND == 0) return
        val r = (f.coerceIn(0f, 1f) * BLUR_DP * resources.displayMetrics.density).toInt()
        if (w.attributes.blurBehindRadius != r) w.attributes = w.attributes.apply { blurBehindRadius = r }
    }

    /** Blur is on in Settings and works on this device right now (it turns off in battery saver, for example). */
    fun blurs(): Boolean = settings.blur && getSystemService(WindowManager::class.java)?.isCrossWindowBlurEnabled == true

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val screen = getSystemService(WindowManager::class.java)?.currentWindowMetrics?.bounds?.height() ?: 0
        val h = maxOf(window.window?.decorView?.height ?: 0, screen)
        outInsets.contentTopInsets = h - REPORTED_PX
        outInsets.visibleTopInsets = h - REPORTED_PX
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_FRAME
    }

    /** The window is on screen: play the open animation. */
    override fun onWindowShown() {
        super.onWindowShown()
        restoreUi()
        opened.intValue++
    }

    // ---- Starting and finishing ---------------------------------------------------------------

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        restoreUi()
        fillScreen()
        // A restart skips onFinishInputView: don't let the next composing text replace the last.
        if (live && state.composing.isNotEmpty()) currentInputConnection?.finishComposingText()
        live = settings.liveTyping
        closing = false
        closingAnim.value = false
        handler.removeCallbacks(hideFallback)
        endHold(tap = false)
        KeyboardShown.shown = true
        val et = currentInputConnection?.getExtractedText(ExtractedTextRequest(), 0)
        appStart = et?.startOffset ?: -1
        appLength = et?.text?.length ?: 0
        val text = et?.text?.toString().orEmpty()
        // Tell native EditText/TextView fields we're full-screen so they hide touch caret handles.
        currentInputConnection?.reportFullscreenMode(true)
        // Without the app's text (games, terminals), start empty and insert at its cursor.
        state.recentEmojis = Store.recentEmojis
        state.start(Field.of(info), if (et != null) text else "", Grid.of(settings), settings.layouts.firstOrNull() ?: KeyboardLayout.ENGLISH)
        if (et != null && live) moveAppCursor(et, state.cursor)
        refreshSuggestions()
    }

    private fun moveAppCursor(et: ExtractedText, cursor: Int) {
        currentInputConnection?.setSelection(et.startOffset + cursor, et.startOffset + cursor)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        endHold(tap = false)
        // Typing live, the composing syllable is already in the app: keep it there as plain text.
        if (live && state.composing.isNotEmpty()) currentInputConnection?.finishComposingText()
        KeyboardShown.shown = false
        currentInputConnection?.reportFullscreenMode(false)
        state.closeAccents()
        state.closeLayoutPicker()
        state.clearFlashes()
        super.onFinishInputView(finishingInput)
    }

    // ---- Edits, mirrored into the app when typing live -----------------------------------------

    override fun inserted(text: String) {
        if (live) currentInputConnection?.commitText(text, 1)
        refreshSuggestions()
    }

    override fun deleted(before: Int) {
        if (live) currentInputConnection?.deleteSurroundingText(before, 0)
        refreshSuggestions()
    }

    override fun moved(cursor: Int, delta: Int) {
        if (live) {
            val ic = currentInputConnection
            if (appStart >= 0) ic?.setSelection(appStart + cursor, appStart + cursor)
            else repeat(kotlin.math.abs(delta)) { sendDownUpKeyEvents(if (delta < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT) }
        }
        refreshSuggestions()
    }

    override fun composed(text: String) {
        if (live) currentInputConnection?.setComposingText(text, 1)
        refreshSuggestions()
    }

    private fun refreshSuggestions() {
        val locale = state.activeLayout.locale
        if (!state.field.suggestions || locale == null) {
            state.suggestions = emptyList()
            state.offerShowOffensive = false
            state.clampTopFocus()
            return
        }
        val query = state.composing.ifEmpty { state.currentWord() }
        suggest.request(query, locale)
    }

    // ---- Closing -----------------------------------------------------------------------------

    /** OK: hand the text to the app, run its action (Search, Go...), and close. */
    fun submit() {
        if (closing) return
        state.commitComposing()
        val ic = currentInputConnection
        if (ic != null && !live) {
            ic.beginBatchEdit()
            if (appStart >= 0) {
                ic.setSelection(appStart, appStart + appLength)
                ic.commitText(state.text, 1)
                ic.setSelection(appStart + state.cursor, appStart + state.cursor)
            } else if (state.text.isNotEmpty()) {
                ic.commitText(state.text, 1)
            }
            ic.endBatchEdit()
        }
        val field = state.field
        if (ic != null && !field.multiLine) {
            when (field.action) {
                EditorInfo.IME_ACTION_NONE -> {}
                EditorInfo.IME_ACTION_UNSPECIFIED -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                else -> ic.performEditorAction(field.action)
            }
        }
        close()
    }

    /** Cancel: close without changing the app's text. */
    fun cancel() {
        if (closing) return
        close()
    }

    private fun close() {
        closing = true
        state.closeAccents()
        state.closeLayoutPicker()
        endHold(tap = false)
        if (!settings.animations) {
            hideNow()
            return
        }
        closingAnim.value = true
        // In case the UI can't run its animation (not drawn), hide anyway.
        handler.postDelayed(hideFallback, 500)
    }

    private val hideFallback = Runnable { hideNow() }

    /** The close animation finished: hide the window. */
    fun hideNow() {
        handler.removeCallbacks(hideFallback)
        if (closing && isInputViewShown) requestHideSelf(0)
    }

    // ---- Key presses, from the gamepad or touch -----------------------------------------------

    /** Presses a key: touch taps and A both come here. */
    fun press(key: Key) {
        if (!state.enabled(key)) return
        state.flash(key)
        feedback.press(settings, key.fn)
        when (key.fn) {
            Fn.CHAR -> state.typeChar(state.charOf(key))
            Fn.BACKSPACE -> state.backspace()
            Fn.RETURN -> state.insert("\n")
            Fn.OK -> submit()
            Fn.SHIFT -> state.toggleShift()
            Fn.SYMBOLS -> state.toggleLayer(Layer.SYMBOLS)
            Fn.ACCENTS -> state.toggleLayer(Layer.ACCENTS)
            Fn.GLOBE -> openLayoutPicker()
            Fn.LEFT -> state.moveCursor(-1)
            Fn.RIGHT -> state.moveCursor(1)
            Fn.SPACE -> pressSpace()
        }
    }

    private fun pressSpace() {
        if (state.composing.isNotEmpty() && (state.activeLayout == KeyboardLayout.JAPANESE || state.activeLayout == KeyboardLayout.CHINESE)) {
            val top = state.allSuggestions.firstOrNull()
            if (top != null) state.pickSuggestion(top) else state.commitComposing()
        } else {
            state.insert(" ")
        }
    }

    fun openLayoutPicker() {
        val layouts = settings.layouts
        when {
            layouts.size <= 1 -> return
            layouts.size == 2 -> {
                val next = if (state.activeLayout == layouts[0]) layouts[1] else layouts[0]
                state.switchLayout(next)
                refreshSuggestions()
            }
            else -> state.openLayoutPicker(layouts)
        }
    }

    fun pickLayout(layout: KeyboardLayout) {
        feedback.press(settings, Fn.SYMBOLS)
        state.switchLayout(layout)
        refreshSuggestions()
    }

    fun pickEmoji(emoji: String) {
        Store.recordEmoji(this, emoji)
        state.recentEmojis = Store.recentEmojis
        state.flashEmoji(emoji)
        feedback.press(settings, Fn.CHAR)
        state.insert(emoji)
    }

    fun jumpEmojiCategory(categoryIndex: Int) {
        feedback.press(settings, Fn.SYMBOLS)
        state.jumpEmojiCategory(categoryIndex, enterGrid = false)
    }

    fun pressEmojiAction(fn: Fn) {
        state.flashEmojiAction(fn)
        feedback.press(settings, fn)
        when (fn) {
            Fn.BACKSPACE -> state.backspace()
            Fn.SPACE -> state.insert(" ")
            Fn.GLOBE -> openLayoutPicker()
            Fn.OK -> submit()
            else -> {}
        }
    }

    /** Whether holding [key] repeats it. Letters repeat only when Hold for is set to Repeat. */
    fun repeats(key: Key): Boolean = key.fn in REPEATING || (key.fn == Fn.CHAR && settings.holdFor == HoldFor.REPEAT)

    /** Whether holding [key] shows its accents. */
    fun holdsAccents(key: Key): Boolean =
        settings.holdFor == HoldFor.ACCENTS && key.fn == Fn.CHAR && Grid.variants(state.activeLayout, state.charOf(key)).isNotEmpty()

    fun openAccents(key: Key) {
        if (state.openAccents(key)) feedback.vibrate(settings.vibration)
    }

    fun pickAccent(c: Char) {
        state.closeAccents()
        feedback.press(settings, Fn.CHAR)
        state.insert(c.toString())
    }

    fun pickSuggestion(word: String) {
        feedback.press(settings, Fn.SPACE)
        state.pickSuggestion(word)
    }

    fun showOffensiveWords() {
        feedback.press(settings, Fn.SHIFT)
        Store.update(this) { it.copy(hideOffensiveWords = false) }
        refreshSuggestions()
    }

    /** The row above the keys: a suggestion (or the show-password toggle), or the close button. */
    fun pressTop(index: Int) {
        if (index == state.leftTopCount) {
            cancel()
            return
        }
        when {
            state.field.password && !state.field.visiblePassword -> {
                feedback.press(settings, Fn.SHIFT)
                state.togglePasswordShown()
            }
            state.activeLayout == KeyboardLayout.EMOJI -> state.recentEmojis.getOrNull(index)?.let(::pickEmoji)
            state.offerShowOffensive && index == 0 -> showOffensiveWords()
            else -> state.allSuggestions.getOrNull(index)?.let(::pickSuggestion)
        }
    }

    /** Shift: once for one letter, twice quickly for caps lock, once more turns it off. */
    fun pressShift() {
        state.grid.key(Fn.SHIFT)?.let(state::flash)
        feedback.press(settings, Fn.SHIFT)
        val now = SystemClock.uptimeMillis()
        if (state.shift == Shift.ONCE && now - lastShift < DOUBLE_PRESS_MS) state.capsLock() else state.toggleShift()
        lastShift = now
    }

    // ---- Holding a button: repeat, or accents ---------------------------------------------------

    /**
     * A held gamepad button. [onTap] runs on release when nothing else ran, [onLong] once after
     * the repeat delay, and [onRepeat] after the delay and then at the repeat rate.
     */
    private class Hold(
        val keyCode: Int,
        val onTap: (() -> Unit)?,
        val onLong: (() -> Unit)?,
        val onLongRelease: (() -> Unit)?,
        val onRepeat: (() -> Unit)?,
    ) {
        var fired = false
        var tick: Runnable? = null
    }

    private fun startHold(
        keyCode: Int,
        onDown: (() -> Unit)? = null,
        onTap: (() -> Unit)? = null,
        onLong: (() -> Unit)? = null,
        onLongRelease: (() -> Unit)? = null,
        onRepeat: (() -> Unit)? = null,
    ) {
        endHold(tap = false)
        onDown?.invoke()
        if (onTap == null && onLong == null && onRepeat == null) return
        val h = Hold(keyCode, onTap, onLong, onLongRelease, onRepeat)
        hold = h
        val interval = 1000L / settings.repeatRate.coerceAtLeast(1)
        val tick = object : Runnable {
            override fun run() {
                if (hold !== h) return
                h.fired = true
                if (h.onLong != null) { h.onLong.invoke(); return }
                h.onRepeat?.invoke()
                handler.postDelayed(this, interval)
            }
        }
        h.tick = tick
        handler.postDelayed(tick, settings.repeatDelay.toLong())
    }

    private fun endHold(tap: Boolean) {
        val h = hold ?: return
        hold = null
        h.tick?.let(handler::removeCallbacks)
        if (tap) {
            if (!h.fired) h.onTap?.invoke()
            else h.onLongRelease?.invoke()
        }
    }

    // ---- Gamepad ---------------------------------------------------------------------------------

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown) return super.onKeyDown(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_BACK) return true
        if (keyCode in PASS_THROUGH) return super.onKeyDown(keyCode, event)
        if (closing) return true
        val pad = Pad.of(keyCode)
        val gamepad = pad != null || keyCode in FIXED_KEYS
        if (gamepad) state.usingPad = true
        // Holds repeat on their own timer, at the speed set in Settings.
        if (event.repeatCount > 0 && keyCode !in DPAD) return gamepad || super.onKeyDown(keyCode, event)
        val picker = state.layoutPickerIndex
        if (picker != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> state.moveLayoutPicker(-1, settings.layouts.size)
                KeyEvent.KEYCODE_DPAD_DOWN -> state.moveLayoutPicker(1, settings.layouts.size)
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {}
                KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> settings.layouts.getOrNull(picker)?.let(::pickLayout)
                else -> {
                    if (pad == null) return super.onKeyDown(keyCode, event)
                    val act = settings.actionFor(pad)
                    if (act == Action.BACKSPACE || act == Action.CANCEL) state.closeLayoutPicker()
                }
            }
            return true
        }
        val accents = state.accents
        val emoji = state.activeLayout == KeyboardLayout.EMOJI
        val hasGlobe = settings.layouts.size > 1
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> when {
                accents != null -> {}
                emoji -> state.moveEmoji(-1, 0, hasGlobe)
                else -> state.move(-1, 0)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> when {
                accents != null -> {}
                emoji -> state.moveEmoji(1, 0, hasGlobe)
                else -> state.move(1, 0)
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> when {
                accents != null -> state.moveAccent(-1)
                emoji -> state.moveEmoji(0, -1, hasGlobe)
                else -> state.move(0, -1)
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> when {
                accents != null -> state.moveAccent(1)
                emoji -> state.moveEmoji(0, 1, hasGlobe)
                else -> state.move(0, 1)
            }
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER -> if (emoji) pressAEmoji(keyCode, hasGlobe) else pressA(keyCode)
            else -> {
                if (pad == null) return typeHardware(keyCode, event) || super.onKeyDown(keyCode, event)
                settings.actionFor(pad)?.let { doAction(it, keyCode) }
            }
        }
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (!isInputViewShown) return super.onKeyUp(keyCode, event)
        if (keyCode in PASS_THROUGH) return super.onKeyUp(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (!event.isCanceled) {
                when {
                    state.layoutPickerIndex != null -> state.closeLayoutPicker()
                    state.accents != null -> state.closeAccents()
                    else -> cancel()
                }
            }
            return true
        }
        if (hold?.keyCode == keyCode) endHold(tap = true)
        return Pad.of(keyCode) != null || keyCode in FIXED_KEYS || super.onKeyUp(keyCode, event)
    }

    /** A on the emoji layout: picks a sidebar bookmark, inserts an emoji, or runs a right-column action. */
    private fun pressAEmoji(keyCode: Int, hasGlobe: Boolean) {
        if (state.topFocus >= 0) { pressTop(state.topFocus); return }
        when (state.emojiZone) {
            EmojiZone.SIDEBAR -> {
                feedback.press(settings, Fn.SYMBOLS)
                state.jumpEmojiCategory(state.emojiCategory, enterGrid = true)
            }
            EmojiZone.GRID -> {
                val emoji = state.focusedEmoji() ?: return
                if (settings.holdFor == HoldFor.REPEAT) {
                    startHold(keyCode, onDown = { pickEmoji(emoji) }, onRepeat = { pickEmoji(emoji) })
                } else {
                    pickEmoji(emoji)
                }
            }
            EmojiZone.ACTIONS -> {
                val fn = state.focusedEmojiAction(hasGlobe) ?: return
                if (fn in REPEATING) startHold(keyCode, onDown = { pressEmojiAction(fn) }, onRepeat = { pressEmojiAction(fn) })
                else pressEmojiAction(fn)
            }
        }
    }

    /** A presses the focused key, picks the focused accent, or the focused suggestion. */
    private fun pressA(keyCode: Int) {
        state.accents?.let { a -> pickAccent(a.chars[a.index]); return }
        if (state.topFocus >= 0) { pressTop(state.topFocus); return }
        val key = state.focusedKey ?: return
        when {
            holdsAccents(key) -> startHold(
                keyCode,
                onTap = { press(key) },
                onLong = { openAccents(key) },
                onLongRelease = { state.accents?.let { a -> pickAccent(a.chars[a.index]) } },
            )
            repeats(key) -> startHold(keyCode, onDown = { press(key) }, onRepeat = { press(key) })
            else -> press(key)
        }
    }

    /** Holds a shortcut that maps to a repeating key on the grid, flashing it on each tap and repeat. */
    private fun holdKey(keyCode: Int, fn: Fn, act: (() -> Unit)? = null) {
        val gridKey = state.grid.key(fn)
        val run = act?.let { { gridKey?.let(state::flash); it() } } ?: { press(gridKey ?: Key(fn, 0, 0)) }
        startHold(keyCode, onDown = run, onRepeat = run)
    }

    private fun doAction(action: Action, keyCode: Int) {
        val emoji = state.activeLayout == KeyboardLayout.EMOJI
        when (action) {
            Action.BACKSPACE -> when {
                state.layoutPickerIndex != null -> state.closeLayoutPicker()
                state.accents != null -> state.closeAccents()
                state.cursor == 0 && state.composing.isEmpty() -> cancel()
                emoji -> startHold(keyCode, onDown = { pressEmojiAction(Fn.BACKSPACE) }, onRepeat = { pressEmojiAction(Fn.BACKSPACE) })
                else -> holdKey(keyCode, Fn.BACKSPACE)
            }
            Action.SPACE -> if (state.accents == null) {
                if (emoji) startHold(keyCode, onDown = { pressEmojiAction(Fn.SPACE) }, onRepeat = { pressEmojiAction(Fn.SPACE) })
                else holdKey(keyCode, Fn.SPACE)
            }
            Action.OK -> {
                if (emoji) state.flashEmojiAction(Fn.OK) else state.grid.key(Fn.OK)?.let(state::flash)
                feedback.press(settings, Fn.OK)
                submit()
            }
            Action.CANCEL -> cancel()
            Action.SUGGESTIONS -> if (state.accents == null) {
                // Pressed again on a suggestion: pick it, and focus goes back to the keys.
                val picked = state.topFocus
                state.toggleTopFocus()
                when {
                    picked >= 0 -> pressTop(picked)
                    state.topFocus >= 0 -> feedback.press(settings, Fn.CHAR)
                }
            }
            Action.PICK_TOP_SUGGESTION -> if (state.accents == null) {
                when {
                    emoji -> state.recentEmojis.firstOrNull()?.let(::pickEmoji)
                    state.offerShowOffensive -> showOffensiveWords()
                    else -> state.allSuggestions.firstOrNull()?.let(::pickSuggestion)
                }
            }
            Action.CURSOR_LEFT -> holdKey(keyCode, Fn.LEFT) { feedback.press(settings, Fn.LEFT); state.moveCursor(-1) }
            Action.CURSOR_RIGHT -> holdKey(keyCode, Fn.RIGHT) { feedback.press(settings, Fn.RIGHT); state.moveCursor(1) }
            Action.TO_START -> state.placeCursor(0)
            Action.TO_END -> state.placeCursor(Int.MAX_VALUE) // Clamped after any composing text commits.
            Action.SHIFT -> if (!emoji && state.layer != Layer.SYMBOLS && Languages.of(state.activeLayout).supportsShift) pressShift()
            Action.SYMBOLS -> if (!emoji) {
                state.grid.key(Fn.SYMBOLS)?.let(state::flash)
                feedback.press(settings, Fn.SYMBOLS)
                state.toggleLayer(Layer.SYMBOLS)
            }
        }
    }

    /** A hardware keyboard types into the keyboard's own field too. */
    private fun typeHardware(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_DEL -> state.backspace()
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (state.field.multiLine) state.insert("\n") else submit()
            KeyEvent.KEYCODE_ESCAPE -> cancel()
            KeyEvent.KEYCODE_MOVE_HOME -> state.placeCursor(0)
            KeyEvent.KEYCODE_MOVE_END -> state.placeCursor(Int.MAX_VALUE)
            else -> {
                val c = event.getUnicodeChar(event.metaState)
                if (c == 0 || c and android.view.KeyCharacterMap.COMBINING_ACCENT != 0) return false
                state.insert(String(Character.toChars(c)))
            }
        }
        return true
    }

    override fun onKeyLongPress(keyCode: Int, event: KeyEvent?) = isInputViewShown && keyCode != KeyEvent.KEYCODE_HOME

    companion object {
        private const val DOUBLE_PRESS_MS = 400L
        private const val BLUR_DP = 32
        /** The keyboard's height as far as apps know (see the Window section). */
        private const val REPORTED_PX = 4
        /** How long the keyboard stays hidden before it lets go of its UI. */
        private const val RELEASE_UI_MS = 60_000L
        private val REPEATING = setOf(Fn.BACKSPACE, Fn.LEFT, Fn.RIGHT, Fn.SPACE)

        /** Keys the system handles: volume, power, Home. */
        private val PASS_THROUGH = setOf(
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_BUTTON_MODE,
            KeyEvent.KEYCODE_APP_SWITCH, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        )

        private val DPAD = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)

        /** A and the d-pad: not rebindable. */
        private val FIXED_KEYS = DPAD + setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A)
    }
}

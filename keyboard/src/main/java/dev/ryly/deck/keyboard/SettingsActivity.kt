package dev.ryly.deck.keyboard

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.Look
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.innerFocusRing
import kotlinx.coroutines.delay

/**
 * Deck Keyboard's settings, with setup (turn it on, switch to it) at the top. X, Y or + opens
 * the keyboard on an empty field to try the settings.
 */
class SettingsActivity : ComponentActivity() {
    /** Bumped when the status may have changed: back from Android settings, or the picker closed. */
    private val tick = mutableIntStateOf(0)
    /** Bumped by X, Y or +: open the keyboard to try it. */
    private val tryRequests = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Store.load(this)
        setContent {
            AppTheme(dark = true, look = Look(), roundedText = false) {
                tick.intValue
                Screen(enabled = isEnabled(), selected = isSelected())
            }
        }
    }

    override fun onResume() {
        super.onResume()
        tick.intValue++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) tick.intValue++
    }

    /** Gamepad A acts like a click and B goes back, as in Deck. X, Y and + try the keyboard. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val mapped = when (event.keyCode) {
            KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_DPAD_CENTER
            KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_START -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) tryRequests.intValue++
                return true
            }
            else -> return super.dispatchKeyEvent(event)
        }
        return super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, event.action, mapped, event.repeatCount, event.metaState, event.deviceId, event.scanCode, event.flags, event.source))
    }

    private fun isEnabled(): Boolean =
        getSystemService(InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == packageName }

    private fun isSelected(): Boolean = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        ?.substringBefore('/') == packageName

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Screen(enabled: Boolean, selected: Boolean) {
        val scheme = MaterialTheme.colorScheme
        val popups = remember { Popups() }
        val last = remember { LastRow() }
        val keyboardMode = LocalInputModeManager.current.inputMode == InputMode.Keyboard

        // Trying the keyboard: an invisible field takes focus and opens it. When the keyboard
        // closes, focus goes back to the row it was opened from.
        var trying by remember { mutableStateOf(false) }
        var tryShown by remember { mutableStateOf(false) }
        var tryFocused by remember { mutableStateOf(false) }
        val tryField = remember { FocusRequester() }
        val tryText = rememberTextFieldState()
        val softKeyboard = LocalSoftwareKeyboardController.current
        fun openTry() {
            if (!selected || popups.open != null || trying) return
            tryText.clearText()
            trying = true
        }
        LaunchedEffect(tryRequests.intValue) { if (tryRequests.intValue > 0) openTry() }
        LaunchedEffect(trying) {
            if (!trying) return@LaunchedEffect
            tryShown = false
            delay(30)
            runCatching { tryField.requestFocus() }
            softKeyboard?.show()
        }
        LaunchedEffect(KeyboardShown.shown) {
            if (KeyboardShown.shown) tryShown = true
            else if (trying && tryShown) trying = false
        }
        BackHandler(enabled = trying) { trying = false }
        RestoreFocus(covered = trying, last = last)
        LaunchedEffect(Unit) { delay(50); if (keyboardMode) runCatching { last.first?.requestFocus() } }

        Box(Modifier.fillMaxSize().background(scheme.background)) {
            InterceptPlatformTextInput(
                interceptor = { request, next ->
                    next.startInputMethod(
                        PlatformTextInputMethodRequest { info ->
                            request.createInputConnection(info).also {
                                info.inputType = info.inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                                info.hintText = "Type here"
                            }
                        },
                    )
                },
            ) {
                BasicTextField(
                    tryText,
                    modifier = Modifier.size(1.dp).alpha(0f).focusRequester(tryField)
                        .onFocusChanged { tryFocused = it.isFocused }
                        // Focusable only while trying, but it keeps focus until the row it was
                        // opened from takes it back; otherwise focus lands on the first row for a moment.
                        .focusProperties { canFocus = trying || tryFocused },
                    lineLimits = TextFieldLineLimits.MultiLine(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            FocusLayer(blocked = { popups.open != null }, Modifier.fillMaxSize()) {
                ProvideLastRow(last) {
                    // Scroll a row and a half ahead of focus (gamepad guide, rule 6).
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(140.dp)) {
                        Column(
                            // System bars and cutout only (not IME), so opening the keyboard to try it never shifts the page.
                            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))
                                .verticalScroll(rememberScrollState()),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Column(
                                Modifier.widthIn(max = 820.dp).fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 48.dp),
                                verticalArrangement = Arrangement.spacedBy(28.dp),
                            ) {
                                Header(tryEnabled = selected, hint = rememberGamepadConnected()) { openTry() }
                                Sections(enabled, selected, popups)
                            }
                        }
                    }
                }
            }
            PopupHost(popups)
        }
    }

    @Composable
    private fun Header(tryEnabled: Boolean, hint: Boolean, onTry: () -> Unit) {
        val scheme = MaterialTheme.colorScheme
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 20.dp)) {
            Text("Deck Keyboard", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            // Focus comes back here when the keyboard it opened closes.
            val self = remember { FocusRequester() }
            val last = LocalLastRow.current
            LaunchedEffect(focused) { if (focused) last?.row = self }
            val bg by animateColorAsState(if (focused) scheme.primary else scheme.secondaryContainer, label = "bg")
            val fg = if (focused) scheme.onPrimary else scheme.onSecondaryContainer
            Row(
                Modifier.focusRequester(self).height(48.dp).clip(CircleShape).background(bg)
                    .innerFocusRing(focused, CircleShape)
                    .clickable(interaction, ripple(), enabled = tryEnabled, onClick = onTry)
                    .alpha(if (tryEnabled) 1f else 0.4f)
                    .padding(start = 18.dp, end = if (hint) 10.dp else 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.ic_keyboard), null, tint = fg, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("Try it", style = MaterialTheme.typography.titleSmall, color = fg)
                if (hint) {
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.heightIn(min = 20.dp).clip(CircleShape).background(fg.copy(alpha = 0.16f)).padding(horizontal = 7.dp), contentAlignment = Alignment.Center) {
                        Text("X", style = MaterialTheme.typography.labelSmall, color = fg)
                    }
                }
            }
        }
    }

    @Composable
    private fun Sections(enabled: Boolean, selected: Boolean, popups: Popups) {
        val context = LocalContext.current
        val s = Store.settings
        val feedback = remember { Feedback(context) }
        fun update(change: (KbSettings) -> KbSettings) = Store.update(context, change)

        Group("Setup") {
            LinkRow("Turn on Deck Keyboard", R.drawable.ic_settings, done = enabled) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
            LinkRow("Switch to Deck Keyboard", R.drawable.ic_keyboard, done = selected) {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
        }
        Group("Layouts") {
            val last = LocalLastRow.current
            val canRemove = s.layouts.size > 1
            s.layouts.forEach { layout ->
                SettingRow(
                    layout.label,
                    onClick = if (canRemove) {
                        {
                            popups.open(Popup("Remove ${layout.label}?", listOf("Remove"), -1) {
                                runCatching { last?.first?.requestFocus() }
                                update { it.removeLayout(layout) }
                            }, last?.row)
                        }
                    } else null,
                )
            }
            val available = s.availableLayouts()
            SettingRow(
                "Add layout",
                enabled = available.isNotEmpty(),
                onClick = {
                    popups.open(Popup("Add layout", available.map { it.label }, -1) { i ->
                        update { it.addLayout(available[i]) }
                    }, last?.row)
                },
            ) {
                if (available.isEmpty()) ValueText("All added")
            }
        }
        Group("Typing") {
            ChoiceRow("Send text", listOf(false to "On submit", true to "As you type"), s.liveTyping, popups) { v -> update { it.copy(liveTyping = v) } }
            ChoiceRow("Hold for", HoldFor.entries.map { it to it.label }, s.holdFor, popups) { v -> update { it.copy(holdFor = v) } }
            StepRow("Repeat delay", REPEAT_DELAYS.size, REPEAT_DELAYS.indexOf(s.repeatDelay).coerceAtLeast(0), "${s.repeatDelay} ms") { i ->
                update { it.copy(repeatDelay = REPEAT_DELAYS[i]) }
            }
            StepRow("Repeat speed", REPEAT_RATES.size, REPEAT_RATES.indexOf(s.repeatRate).coerceAtLeast(0), "${s.repeatRate}/s") { i ->
                update { it.copy(repeatRate = REPEAT_RATES[i]) }
            }
            SwitchRow("Hide offensive words", s.hideOffensiveWords) { v -> update { it.copy(hideOffensiveWords = v) } }
        }
        Group("Feedback") {
            // A slider only where the motor can do strengths; otherwise on or off.
            if (feedback.hasLevels) StepRow("Vibration", VIBRATION_LEVELS.size, s.vibration, VIBRATION_LEVELS[s.vibration]) { i ->
                update { it.copy(vibration = i) }
                feedback.vibrate(i)
            } else SwitchRow("Vibration", s.vibration > 0) { on ->
                val level = if (on) KbSettings().vibration else 0
                update { it.copy(vibration = level) }
                feedback.vibrate(level)
            }
            StepRow("Sound", 11, s.sound, if (s.sound == 0) "Off" else "${s.sound * 10}%", onDone = { feedback.click(Store.settings.sound) }) { i ->
                update { it.copy(sound = i) }
            }
            SwitchRow("Open and close animation", s.animations) { v -> update { it.copy(animations = v) } }
        }
        Group("Keys and buttons") {
            val last = LocalLastRow.current
            val keys = listOfNotNull("Symbols".takeIf { s.showSymbols }, "Accents".takeIf { s.showAccents }, "Cursor".takeIf { s.showArrows })
            SettingRow("Keys", onClick = { popups.open(Popup("Keys", content = { KeysPopup(::update) }), last?.row) }) {
                ValueText(keys.joinToString().ifEmpty { "None" })
            }
            val custom = Action.entries.any { s.padFor(it) != it.default }
            SettingRow("Buttons", onClick = { popups.open(Popup("Buttons", content = { ButtonsPopup(popups, ::update) }), last?.row) }) {
                ValueText(if (custom) "Custom" else "Default")
            }
        }
    }

    /** The optional keys at the right of the bottom row. */
    @Composable
    private fun KeysPopup(update: ((KbSettings) -> KbSettings) -> Unit) {
        val s = Store.settings
        SwitchRow("Symbols key", s.showSymbols) { v -> update { it.copy(showSymbols = v) } }
        SwitchRow("Accents key", s.showAccents) { v -> update { it.copy(showAccents = v) } }
        SwitchRow("Cursor keys", s.showArrows) { v -> update { it.copy(showArrows = v) } }
    }

    /** Which gamepad button does each shortcut. */
    @Composable
    private fun ButtonsPopup(popups: Popups, update: ((KbSettings) -> KbSettings) -> Unit) {
        val s = Store.settings
        val last = LocalLastRow.current
        val options = listOf<Pad?>(null) + Pad.entries
        Action.entries.forEach { action ->
            ChoiceRow(action.label, options.map { it to (it?.label ?: "None") }, s.padFor(action), popups) { pad ->
                update { it.bind(action, pad) }
            }
        }
        SettingRow("Reset buttons", enabled = Action.entries.any { s.padFor(it) != it.default }, onClick = {
            popups.open(Popup("Reset buttons?", listOf("Reset"), -1) {
                // Move focus off Reset before it disables itself.
                runCatching { last?.first?.requestFocus() }
                update { it.copy(bindings = KbSettings().bindings) }
            }, last?.row)
        })
    }
}

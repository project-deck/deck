package dev.ryly.deck.keyboard

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.NarrowPageHeader
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_chevron_right
import dev.ryly.deck.ui.common.SettingsPanes
import dev.ryly.deck.ui.common.rememberSettingsPanes
import androidx.compose.foundation.layout.fillMaxWidth
import dev.ryly.deck.ui.common.isDark
import dev.ryly.deck.update.Product
import dev.ryly.deck.update.releasesPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Deck: when it's installed, it keeps the keyboard up to date. */
private const val DECK_PACKAGE = "dev.ryly.deck"

private enum class SettingsSection(val icon: Int, val label: String) {
    SETUP(R.drawable.ic_settings, "Setup"),
    TYPING(R.drawable.ic_keyboard, "Typing"),
    LOOK(R.drawable.ic_palette, "Look"),
    LAYOUTS(R.drawable.ic_globe, "Layouts"),
}

private class LastSetting {
    var section: SettingsSection? = null
    var row: FocusRequester? = null
    fun forSection(sec: SettingsSection): (FocusRequester) -> Unit = { section = sec; row = it }
}

/**
 * Deck Keyboard's settings, laid out with a sidebar like Deck's Settings. X, Y or + opens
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
            val theme = rememberDeckTheme(tick.intValue)
            AppTheme(dark = theme.look.theme.isDark(), look = theme.look.copy(pureBlack = false), roundedText = theme.roundedText) {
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
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        val popups = remember { Popups() }
        val last = remember { LastRow() }
        val inputMode = LocalInputModeManager.current.inputMode
        val keyboardMode = inputMode == InputMode.Keyboard

        var section by remember { mutableStateOf(if (enabled && selected) SettingsSection.TYPING else SettingsSection.SETUP) }
        val railFocus = remember { FocusRequester() }
        val initialTabFocus = remember { FocusRequester() }
        val sectionFirst = remember { SettingsSection.entries.associateWith { FocusRequester() } }
        val sectionScrolls = remember { SettingsSection.entries.associateWith { ScrollState(0) } }
        val lastSetting = remember { LastSetting() }

        LaunchedEffect(section) {
            if (lastSetting.section != section) {
                lastSetting.section = null
                lastSetting.row = null
                sectionScrolls[section]?.scrollTo(0)
            }
        }

        fun focusSectionTop() {
            sectionScrolls[section]?.let { sc -> scope.launch { sc.animateScrollTo(0) } }
            sectionFirst[section]?.let { r -> runCatching { r.requestFocus() } }
        }

        fun focusSection() {
            val row = lastSetting.row.takeIf { lastSetting.section == section }
            if (row != null && runCatching { row.requestFocus() }.getOrDefault(false)) return
            focusSectionTop()
        }

        fun update(change: (KbSettings) -> KbSettings) = Store.update(context, change)

        // On a narrow screen, one level at a time: the tabs, or one tab's page.
        val panes = rememberSettingsPanes()
        fun leavePage() {
            if (!panes.back()) return
            // Back on the tab that opened the page (gamepad rule 3).
            if (keyboardMode) scope.launch { delay(60); runCatching { initialTabFocus.requestFocus() } }
        }

        // Trying the keyboard: an invisible field takes focus and opens it. When the keyboard
        // closes, focus goes back to the control it was opened from.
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
        BackHandler(enabled = !trying && panes.showingPage) { leavePage() }
        RestoreFocus(covered = trying, last = last)
        /** Where the gamepad starts: the selected tab, or the open page's top. */
        fun focusStart() {
            if (panes.showingPage) focusSection() else runCatching { initialTabFocus.requestFocus() }
        }
        // Read the input mode once the window is up: when it opens, it still says touch, even
        // when it was opened with the gamepad.
        val inputModes = LocalInputModeManager.current
        LaunchedEffect(Unit) { delay(50); if (inputModes.inputMode == InputMode.Keyboard) focusStart() }

        Box(
            Modifier
                .fillMaxSize()
                .background(scheme.background)
                // Focus coming in from nothing (the first D-pad press after touch, which Android
                // spends leaving touch mode) starts there too, not on the first tab.
                .focusProperties { onEnter = { focusStart() } }
                .focusGroup(),
        ) {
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
                        // Focusable only while trying, but it keeps focus until the control it was
                        // opened from takes it back; otherwise focus lands elsewhere for a moment.
                        .focusProperties { canFocus = trying || tryFocused },
                    lineLimits = TextFieldLineLimits.MultiLine(),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
            }
            FocusLayer(blocked = { popups.open != null }, Modifier.fillMaxSize()) {
                ProvideLastRow(last) {
                    // System bars and cutout only (not IME), so opening the keyboard to try it never shifts the page.
                    SettingsPanes(
                        panes,
                        tabsWidth = 300.dp,
                        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
                        tabs = { narrow ->
                            // Scrolls when the tabs don't fit (a small or wide screen).
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(start = if (narrow) 16.dp else 28.dp, top = 28.dp, end = if (narrow) 16.dp else 12.dp, bottom = 28.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    "Deck Keyboard",
                                    style = MaterialTheme.typography.headlineSmall,
                                    modifier = Modifier.padding(start = 20.dp, bottom = 20.dp),
                                )
                                Column(
                                    Modifier
                                        .focusRequester(railFocus)
                                        .focusRestorer()
                                        .focusGroup(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    SettingsSection.entries.forEach { sec ->
                                        NavItem(
                                            icon = sec.icon,
                                            label = sec.label,
                                            // One level at a time: no tab looks picked, and focus never opens one (gamepad rule 1).
                                            selected = !narrow && section == sec,
                                            selectOnFocus = !narrow,
                                            modifier = (if (sec == section) Modifier.focusRequester(initialTabFocus) else Modifier)
                                                .onKeyEvent {
                                                    if (!narrow && it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                                        focusSection()
                                                        true
                                                    } else false
                                                },
                                            trailing = {
                                                if (sec == SettingsSection.SETUP && enabled && selected) {
                                                    Icon(
                                                        painterResource(R.drawable.ic_check),
                                                        null,
                                                        tint = scheme.primary,
                                                        modifier = Modifier.size(20.dp),
                                                    )
                                                } else if (narrow) {
                                                    Ico(Res.drawable.ic_chevron_right, tint = scheme.onSurfaceVariant, size = 20.dp)
                                                }
                                            },
                                        ) {
                                            section = sec
                                            if (narrow) panes.pageOpen = true
                                            if (inputMode != InputMode.Touch) {
                                                if (narrow) scope.launch { delay(60); focusSectionTop() } else focusSectionTop()
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    val hints = rememberGamepadConnected()
                                    NavItem(
                                        icon = R.drawable.ic_keyboard,
                                        label = "Try it",
                                        selected = false,
                                        selectOnFocus = false,
                                        enabled = selected,
                                        modifier = Modifier.onKeyEvent {
                                            if (!narrow && it.type == KeyEventType.KeyDown && it.key == Key.DirectionRight) {
                                                focusSection()
                                                true
                                            } else false
                                        },
                                        trailing = {
                                            if (hints) {
                                                Box(
                                                    Modifier.heightIn(min = 20.dp).clip(CircleShape)
                                                        .background(scheme.onSurfaceVariant.copy(alpha = 0.16f))
                                                        .padding(horizontal = 7.dp),
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text("X", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
                                                }
                                            }
                                        },
                                    ) { openTry() }
                                }
                            }
                        },
                        page = { narrow ->
                            val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                            AnimatedContent(
                                section,
                                transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
                                modifier = Modifier.fillMaxSize(),
                                label = "section",
                            ) { sec ->
                                val layoutsKey = if (sec == SettingsSection.LAYOUTS) Store.settings.layouts else Unit
                                val slot = remember(sec, layoutsKey) { FirstSettingSlot(sectionFirst.getValue(sec)) }
                                val scroll = sectionScrolls.getValue(sec)
                                // Scroll a row and a half ahead of focus (gamepad guide, rule 6).
                                CompositionLocalProvider(
                                    LocalFirstSetting provides slot,
                                    LocalLastSetting provides lastSetting.forSection(sec),
                                    LocalBringIntoViewSpec provides rememberShowAhead(140.dp),
                                ) {
                                    Column(Modifier.fillMaxSize()) {
                                        if (narrow) NarrowPageHeader(sec.label, onBack = ::leavePage, Modifier.padding(top = 12.dp))
                                        Column(
                                            Modifier
                                                .weight(1f)
                                                .fillMaxWidth()
                                                .focusProperties {
                                                    if (!narrow) left = railFocus
                                                    onExit = {
                                                        // Narrow, there's nothing beside the page either.
                                                        val d = requestedFocusDirection
                                                        if (d == FocusDirection.Up || d == FocusDirection.Down || (narrow && (d == FocusDirection.Left || d == FocusDirection.Right))) {
                                                            cancelFocusChange()
                                                        }
                                                    }
                                                }
                                                .focusGroup()
                                                .verticalScroll(scroll)
                                                .padding(
                                                    start = if (narrow) 16.dp else 24.dp,
                                                    end = if (narrow) 16.dp else 56.dp,
                                                    top = if (narrow) 20.dp else 40.dp,
                                                    bottom = 48.dp,
                                                )
                                                .widthIn(max = 820.dp),
                                            verticalArrangement = Arrangement.spacedBy(28.dp),
                                        ) {
                                            when (sec) {
                                                SettingsSection.SETUP -> SetupSection(enabled, selected)
                                                SettingsSection.TYPING -> TypingSection(popups, ::update)
                                                SettingsSection.LOOK -> LookSection(::update)
                                                SettingsSection.LAYOUTS -> LayoutsSection(popups, ::update) {
                                                    if (keyboardMode) scope.launch { delay(50); focusSectionTop() }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        },
                    )
                }
            }
            PopupHost(popups)
        }
    }

    @Composable
    private fun SetupSection(enabled: Boolean, selected: Boolean) {
        Group("Setup") {
            LinkRow("Turn on Deck Keyboard", R.drawable.ic_settings, done = enabled) {
                startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            }
            LinkRow("Switch to Deck Keyboard", R.drawable.ic_keyboard, done = selected) {
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            }
        }
        // The keyboard has no internet access, so it never checks for updates itself: Deck
        // updates it, or without Deck, the user gets them from GitHub.
        Group("About") {
            SettingRow("Version") { ValueText(BuildConfig.VERSION_NAME) }
            if (BuildConfig.UPDATES) {
                val deck = remember { runCatching { packageManager.getPackageInfo(DECK_PACKAGE, 0) }.isSuccess }
                if (deck) SettingRow("Updates") { ValueText("From Deck") }
                else LinkRow("Get updates", R.drawable.ic_open_in_new, done = false) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(releasesPage(Product.KEYBOARD)))) }
                }
            }
        }
    }

    @Composable
    private fun TypingSection(popups: Popups, update: ((KbSettings) -> KbSettings) -> Unit) {
        val context = LocalContext.current
        val s = Store.settings
        val feedback = remember { Feedback(context) }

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
        Group("Controls") {
            val last = LocalLastRow.current
            val keys = listOfNotNull("Symbols".takeIf { s.showSymbols }, "Accents".takeIf { s.showAccents }, "Cursor".takeIf { s.showArrows })
            SettingRow("Keys", onClick = { popups.open(Popup("Keys", content = { KeysPopup(update) }), last?.row) }) {
                ValueText(keys.joinToString().ifEmpty { "None" })
            }
            val custom = Action.entries.any { s.padFor(it) != it.default }
            SettingRow("Buttons", onClick = { popups.open(Popup("Buttons", content = { ButtonsPopup(popups, update) }), last?.row) }) {
                ValueText(if (custom) "Custom" else "Default")
            }
        }
    }

    /** Blur and transparency. Changes show on the next opening, so X tries them right here. */
    @Composable
    private fun LookSection(update: ((KbSettings) -> KbSettings) -> Unit) {
        val s = Store.settings
        val canBlur = remember { getSystemService(android.view.WindowManager::class.java)?.isCrossWindowBlurEnabled == true }
        fun percent(v: Int) = "${v * 10}%"
        Group("Look") {
            SwitchRow("Blur behind", s.blur && canBlur, enabled = canBlur) { v -> update { it.copy(blur = v) } }
            SwitchRow("Transparent keyboard", s.transparent) { v -> update { it.copy(transparent = v) } }
        }
        if (s.transparent) Group("Opacity") {
            StepRow("Backdrop", 11, s.backdropOpacity, percent(s.backdropOpacity)) { i -> update { it.copy(backdropOpacity = i) } }
            // Never fully invisible: at least 10%.
            StepRow("Keyboard", 10, s.keyboardOpacity - 1, percent(s.keyboardOpacity)) { i -> update { it.copy(keyboardOpacity = i + 1) } }
            StepRow("Frame", 11, s.frameOpacity, percent(s.frameOpacity)) { i -> update { it.copy(frameOpacity = i) } }
            StepRow("Keys and input", 11, s.keysOpacity, percent(s.keysOpacity)) { i -> update { it.copy(keysOpacity = i) } }
        }
    }

    @Composable
    private fun LayoutsSection(popups: Popups, update: ((KbSettings) -> KbSettings) -> Unit, onRemoved: () -> Unit) {
        val s = Store.settings
        val last = LocalLastRow.current
        val inputMode = LocalInputModeManager.current
        Group("Layouts") {
            val multi = s.layouts.size > 1
            s.layouts.forEachIndexed { idx, layout ->
                key(layout) {
                    SettingRow(
                        layout.label,
                        onClick = if (multi) {
                            {
                                val opener = last?.row
                                popups.open(
                                    Popup(
                                        layout.label,
                                        content = {
                                            if (idx > 0) {
                                                MenuItem("Move up") {
                                                    popups.close(restoreFocus = inputMode.inputMode == InputMode.Keyboard)
                                                    update { it.moveLayout(layout, -1) }
                                                }
                                            }
                                            if (idx < s.layouts.lastIndex) {
                                                MenuItem("Move down") {
                                                    popups.close(restoreFocus = inputMode.inputMode == InputMode.Keyboard)
                                                    update { it.moveLayout(layout, 1) }
                                                }
                                            }
                                            MenuItem("Remove", danger = true) {
                                                popups.close(restoreFocus = false)
                                                popups.open(
                                                    Popup("Remove ${layout.label}?", listOf("Remove"), danger = true) {
                                                        update { it.removeLayout(layout) }
                                                        onRemoved()
                                                    },
                                                    opener,
                                                )
                                            }
                                        },
                                    ),
                                    opener,
                                )
                            }
                        } else null,
                    ) {
                        if (multi && idx == 0) ValueText("Default")
                    }
                }
            }
            val available = s.availableLayouts()
            SettingRow(
                "Add layout",
                enabled = available.isNotEmpty(),
                onClick = {
                    popups.open(Popup("Add layout", available.map { it.label }) { i ->
                        update { it.addLayout(available[i]) }
                    }, last?.row)
                },
            ) {
                if (available.isEmpty()) ValueText("All added")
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
            popups.open(Popup("Reset buttons?", listOf("Reset"), danger = true) {
                // Move focus off Reset before it disables itself.
                runCatching { last?.first?.requestFocus() }
                update { it.copy(bindings = KbSettings().bindings) }
            }, last?.row)
        })
    }
}

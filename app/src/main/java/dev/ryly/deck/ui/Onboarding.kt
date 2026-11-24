package dev.ryly.deck.ui

import android.content.Context
import android.view.InputDevice
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.DeckLayout
import dev.ryly.deck.data.RunMode
import dev.ryly.deck.data.StartScreen
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import kotlinx.coroutines.flow.drop
import org.jetbrains.compose.resources.DrawableResource

/** What Deck is for. Each one decides which steps and settings follow. */
private enum class Use { LAUNCHER, STREAM_DECK, CONTROL }

private enum class WizardStep { WELCOME, SIZE, USES, MODE, ACCESS, GRID, CONNECT, KEYBOARD, DONE }

/** Steps that scroll, on under the bottom bar. */
private val LIST_STEPS = setOf(WizardStep.ACCESS, WizardStep.CONNECT)

/** Steps with nothing to focus: the screen itself takes the gamepad (A is Next; Size and Grid use the d-pad). */
private val PAD_STEPS = setOf(WizardStep.WELCOME, WizardStep.SIZE, WizardStep.GRID, WizardStep.DONE)

private val GRID_COLS = DeckLayout.COLS
private val GRID_ROWS = DeckLayout.ROWS

/** The bottom bar's height and its margins, at 100% (the bar keeps one size at any UI scale). */
private val BAR_H = 48.dp
private val BAR_SIDE = 40.dp
private val BAR_BOTTOM = 20.dp

/** Room after a list's last row, past the bar, so the fade behind the bar never covers it. */
private val LIST_END = 32.dp

/** The Size step's zoom between scales. */
private val ZOOM = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)

/**
 * The first-start wizard: size, what Deck is for, how it opens, device setup, the Deck mode grid,
 * connections and Deck Keyboard. Each step sets its settings as it goes, so Done only marks the
 * wizard finished. Things only one screen needs (Gallery's albums) are asked there instead.
 *
 * Gamepad: + (Start) is Next on every step and A on the steps with nothing to focus; B goes back.
 * Back and Next are touch only.
 */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val fresh = vm.onboardingFresh
    var uses by remember {
        mutableStateOf(if (fresh) emptySet() else setOfNotNull(Use.LAUNCHER.takeIf { vm.settings.useHome }, Use.STREAM_DECK))
    }
    val gamepad = remember { hasGamepad() }
    val keyboardStep = remember { !installed(context, KEYBOARD_PACKAGE) && gamepad }
    val deckUse = Use.STREAM_DECK in uses || Use.CONTROL in uses
    val steps = buildList {
        addAll(listOf(WizardStep.WELCOME, WizardStep.SIZE, WizardStep.USES, WizardStep.MODE, WizardStep.ACCESS))
        if (deckUse) addAll(listOf(WizardStep.GRID, WizardStep.CONNECT))
        if (keyboardStep) add(WizardStep.KEYBOARD)
        add(WizardStep.DONE)
    }
    var step by remember { mutableStateOf(WizardStep.WELCOME) }
    val index = steps.indexOf(step)
    var grid by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val range = remember(context) { UiScale.range(context) }

    fun setGrid(g: Pair<Int, Int>) {
        grid = g
        vm.setOnboardingGrid(g.first, g.second)
    }

    fun moveGrid(dc: Int, dr: Int) {
        val (cols, rows) = grid ?: (vm.layout.cols to vm.layout.rows)
        if (cols + dc in GRID_COLS && rows + dr in GRID_ROWS) setGrid((cols + dc) to (rows + dr))
    }

    fun zoom(d: Int) {
        UiScale.step(vm.settings.uiScale.coerceIn(range), d, range)?.let { vm.updateSettings(vm.settings.copy(uiScale = it)) }
    }

    fun applyUses() {
        val home = Use.LAUNCHER in uses
        val s = vm.settings
        vm.updateSettings(
            s.copy(
                useHome = home,
                startScreen = if (!home) StartScreen.DECK else if (s.useHome) s.startScreen else StartScreen.HOME,
            ),
        )
    }

    fun finish() {
        // A fresh install always gets its starter layout, laid out for the final choices.
        if (fresh) (grid ?: vm.suggestedGrid(vm.settings.uiScale)).let { vm.setOnboardingGrid(it.first, it.second) }
        vm.finishOnboarding()
    }

    val canNext = step != WizardStep.USES || uses.isNotEmpty()
    fun next() {
        if (!canNext) return
        when (step) {
            WizardStep.USES -> applyUses()
            WizardStep.DONE -> { finish(); return }
            else -> {}
        }
        step = steps[(index + 1).coerceAtMost(steps.lastIndex)]
    }

    fun back() { if (index > 0) step = steps[index - 1] }

    // B goes back one step; on the first one it does nothing.
    BackHandler { back() }

    // + (Start) is Next. Only presses from now on: the count carries over from an earlier run.
    val onNext by rememberUpdatedState({ next() })
    LaunchedEffect(Unit) { snapshotFlow { vm.onboardingNextTick }.drop(1).collect { onNext() } }

    LaunchedEffect(step) {
        if (step == WizardStep.GRID && grid == null) {
            setGrid(if (fresh) vm.suggestedGrid(vm.settings.uiScale) else vm.layout.cols to vm.layout.rows)
        }
    }

    val connected = vm.link.pcs.isNotEmpty() || vm.web.ha.status.allInstances.isNotEmpty()
    val nextLabel = when (step) {
        WizardStep.WELCOME -> "Start"
        WizardStep.CONNECT -> if (connected) "Next" else "Later"
        WizardStep.KEYBOARD -> "Not now"
        WizardStep.DONE -> "Done"
        else -> "Next"
    }
    // Dots count from What's Deck for; the steps before it don't depend on any choice.
    val counted = steps.drop(steps.indexOf(WizardStep.USES))
    val dot = counted.indexOf(step)

    val edge = LocalEdge.current
    val padStep = step in PAD_STEPS
    val screenFocus = autoFocus(padStep, key = step)
    // The step leaving can take focus on its way out (a list's first row, after touch) and drop it
    // when it's gone. On a d-pad step, the screen takes it back, so the d-pad always works.
    val inputMode = LocalInputModeManager.current.inputMode
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(padStep, inputMode, holding) {
        if (padStep && inputMode == InputMode.Keyboard && !holding) {
            delay(50)
            runCatching { screenFocus.requestFocus() }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(c.background)
            .focusRequester(screenFocus)
            .focusProperties { canFocus = padStep }
            .onFocusChanged { holding = it.hasFocus }
            .focusable()
            .onKeyEvent { e ->
                if (!padStep || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { if (step == WizardStep.SIZE) zoom(-1) else if (step == WizardStep.GRID) moveGrid(-1, 0); true }
                    Key.DirectionRight -> { if (step == WizardStep.SIZE) zoom(1) else if (step == WizardStep.GRID) moveGrid(1, 0); true }
                    // The grid grows down and to the right, so Down and Right add.
                    Key.DirectionUp -> { if (step == WizardStep.GRID) moveGrid(0, -1); true }
                    Key.DirectionDown -> { if (step == WizardStep.GRID) moveGrid(0, 1); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { next(); true }
                    else -> false
                }
            },
    ) {
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val barRoom = edge.v(BAR_BOTTOM) + edge.fixed(BAR_H + 16.dp)
        AnimatedContent(
            step,
            transitionSpec = {
                val dir = if (steps.indexOf(targetState) >= steps.indexOf(initialState)) 1 else -1
                (slideInHorizontally { it / 8 * dir } + fadeIn(fade)) togetherWith (slideOutHorizontally { -it / 8 * dir } + fadeOut(fade))
            },
            modifier = Modifier.fillMaxSize(),
            label = "step",
        ) { st ->
            // Size shows Home itself, full screen, zooming smoothly between steps; the other
            // steps sit above the bottom bar. Lists scroll on under the bar, to the screen's edge.
            if (st == WizardStep.SIZE) {
                val zoomed by animateFloatAsState(vm.settings.uiScale.coerceIn(range), ZOOM, label = "zoom")
                ScaledDensity(zoomed) { HomePreview(vm) }
            }
            else Column(
                Modifier.fillMaxSize().padding(
                    start = edge.h(BAR_SIDE), end = edge.h(BAR_SIDE), top = edge.v(28.dp),
                    bottom = if (st in LIST_STEPS) 0.dp else barRoom,
                ),
            ) {
                when (st) {
                    WizardStep.WELCOME -> Hero(Res.drawable.ic_home_app_logo, "Welcome to Deck", null)
                    WizardStep.SIZE -> {}
                    WizardStep.USES -> UsesStep(uses) { uses = it }
                    WizardStep.MODE -> ModeStep(vm)
                    WizardStep.ACCESS -> AccessStep(vm, Use.LAUNCHER in uses, barRoom)
                    WizardStep.GRID -> GridStep(vm, grid) { dc, dr -> moveGrid(dc, dr) }
                    WizardStep.CONNECT -> ConnectStep(vm, Use.CONTROL in uses, barRoom)
                    WizardStep.KEYBOARD -> KeyboardStep()
                    WizardStep.DONE -> Hero(Res.drawable.ic_check, "All set", "You can change all of this in Settings.")
                }
            }
        }

        // Lists fade out under the bar, so its dots never sit on a row's text.
        val shade by animateFloatAsState(if (step in LIST_STEPS) 1f else 0f, fade, label = "shade")
        if (shade > 0f) Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(barRoom + 24.dp)
                .alpha(shade)
                .background(Brush.verticalGradient(0f to c.background.copy(alpha = 0f), 0.4f to c.background)),
        )

        // The bottom bar floats over every step and keeps one size at any UI scale, so the
        // buttons don't move under a finger while Size changes the scale.
        val d = LocalDensity.current
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(start = edge.h(BAR_SIDE), end = edge.h(BAR_SIDE), bottom = edge.v(BAR_BOTTOM)),
        ) {
            CompositionLocalProvider(LocalDensity provides Density(d.density * edge.k, d.fontScale)) {
                Box(Modifier.fillMaxWidth().height(BAR_H), contentAlignment = Alignment.Center) {
                    if (index > 0) WizardButton("Back", primary = false, modifier = Modifier.align(Alignment.CenterStart)) { back() }
                    when {
                        step == WizardStep.SIZE -> Stepper(
                            vertical = false,
                            size = BAR_H,
                            minus = vm.settings.uiScale > range.start,
                            plus = vm.settings.uiScale < range.endInclusive,
                            onStep = { zoom(it) },
                            label = {
                                Text(
                                    UiScale.label(vm.settings.uiScale.coerceIn(range)),
                                    style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center, modifier = Modifier.width(96.dp),
                                )
                            },
                        )
                        dot >= 0 -> PageDots(counted.size, dot)
                    }
                    WizardButton(
                        nextLabel,
                        primary = true,
                        enabled = canNext,
                        hint = if (gamepad) "+" else null,
                        modifier = Modifier.align(Alignment.CenterEnd),
                    ) { next() }
                }
            }
        }
    }
}

// --- steps ---------------------------------------------------------------

@Composable
private fun Title(text: String) = Text(
    text,
    style = MaterialTheme.typography.headlineMedium,
    textAlign = TextAlign.Center,
    modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp),
)

/** A big icon and a title, centered: the first and last steps. */
@Composable
private fun ColumnScope.Hero(icon: DrawableResource, title: String, line: String?) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().weight(1f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(112.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
            Ico(icon, tint = c.onPrimaryContainer, size = 56.dp)
        }
        Spacer(Modifier.height(28.dp))
        Text(title, style = MaterialTheme.typography.displaySmall)
        if (line != null) {
            Spacer(Modifier.height(12.dp))
            Text(line, style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun ColumnScope.UsesStep(uses: Set<Use>, onChange: (Set<Use>) -> Unit) {
    Title("What's Deck for?")
    Row(
        Modifier.fillMaxWidth().weight(1f),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        fun toggle(u: Use) = onChange(if (u in uses) uses - u else uses + u)
        ChoiceCard(
            Res.drawable.ic_sports_esports, "Game launcher", "Your games and apps, made for a gamepad.",
            Use.LAUNCHER in uses, Modifier.focusRequester(autoFocus()),
        ) { toggle(Use.LAUNCHER) }
        ChoiceCard(Res.drawable.ic_dashboard, "Stream deck", "Buttons and sliders for your desktop and OBS.", Use.STREAM_DECK in uses) {
            toggle(Use.STREAM_DECK)
        }
        ChoiceCard(Res.drawable.ic_tune, "Control panel", "Home Assistant, AI usage and more, at a glance.", Use.CONTROL in uses) {
            toggle(Use.CONTROL)
        }
    }
}

@Composable
private fun ColumnScope.ModeStep(vm: MainViewModel) {
    val mode = vm.settings.runMode
    val homeRole = rememberHomeRole(vm)
    fun pick(m: RunMode) {
        vm.updateSettings(vm.settings.copy(runMode = m))
        homeRole(m)
    }
    Title("How should Deck open?")
    Row(
        Modifier.fillMaxWidth().weight(1f),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ChoiceCard(
            Res.drawable.ic_apps, "App", "From your app list. Your home screen stays.",
            mode == RunMode.APP, Modifier.focusRequester(autoFocus(mode == RunMode.APP)),
        ) { pick(RunMode.APP) }
        ChoiceCard(
            Res.drawable.ic_home, "Home app", "Replaces your home screen.",
            mode == RunMode.HOME_APP, Modifier.focusRequester(autoFocus(mode == RunMode.HOME_APP)),
        ) { pick(RunMode.HOME_APP) }
    }
}

/** The access level, and only the permissions that matter for what Deck is for. */
@Composable
private fun ColumnScope.AccessStep(vm: MainViewModel, launcher: Boolean, end: Dp) {
    Title("Device setup")
    val grants = buildSet {
        addAll(listOf(Grant.ACCESSIBILITY, Grant.NOTIFICATIONS, Grant.WRITE_SETTINGS))
        if (launcher) add(Grant.USAGE)
    }
    CenteredList(end) {
        AccessLevelGroup(vm)
        PermissionsGroup(vm, grants)
    }
}

/**
 * A scrolling column of setting groups, centered, as wide as a fixed share of the box (so it
 * looks the same at any UI scale). It runs on under the bottom bar, with [end] of room after its
 * last row, and keeps the focused row clear of the bar. Focus starts on its first row.
 */
@Composable
private fun ColumnScope.CenteredList(end: Dp, content: @Composable ColumnScope.() -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(end + LIST_END + 16.dp)) {
        Column(
            Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.fillMaxWidth(0.8f).focusRequester(autoFocus()).focusGroup(),
                verticalArrangement = Arrangement.spacedBy(28.dp),
                content = content,
            )
            Spacer(Modifier.height(end + LIST_END))
        }
    }
}

/**
 * Deck mode's grid, drawn as empty cells on the whole screen, with steppers hugging the preview:
 * rows on its right, columns under it. They're for touch; the d-pad changes the grid directly.
 */
@Composable
private fun ColumnScope.GridStep(vm: MainViewModel, grid: Pair<Int, Int>?, onMove: (Int, Int) -> Unit) {
    val (cols, rows) = grid ?: (vm.layout.cols to vm.layout.rows)
    val context = LocalContext.current
    val (sw, sh) = remember(vm.settings.uiScale) { UiScale.screenDp(context, vm.settings.uiScale) }
    Title("Deck grid")
    BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
        val button = 56.dp
        val gap = 16.dp
        // Room for the rows stepper on each side (so the preview stays centered) and the columns one below.
        val k = minOf((maxWidth - (button + gap) * 2).value / sw, (maxHeight - button - gap).value / sh)
        val w = (sw * k).dp
        val h = (sh * k).dp
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(button + gap))
                GridPreview(sw, sh, cols, rows, Modifier.size(w, h))
                Spacer(Modifier.width(gap))
                Stepper(vertical = true, minus = rows > GRID_ROWS.first, plus = rows < GRID_ROWS.last) { onMove(0, it) }
            }
            Spacer(Modifier.height(gap))
            Stepper(vertical = false, minus = cols > GRID_COLS.first, plus = cols < GRID_COLS.last) { onMove(it, 0) }
        }
    }
}

/**
 * The whole screen ([sw] × [sh] dp) as Deck mode lays it out, scaled down, with its cells empty.
 * A change of grid moves and resizes the cells into place; cells that come or go fade.
 */
@Composable
private fun GridPreview(sw: Float, sh: Float, cols: Int, rows: Int, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val frame = RoundedCornerShape(20.dp)
    // In the deck's own dp, then scaled down to the frame.
    val g = remember(cols, rows, sw, sh) { DeckGrid.compute(Density(1f), sw, sh, cols, rows) }
    val move = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
    val cell by animateFloatAsState(g.cell.toFloat(), move, label = "cell")
    val gap by animateFloatAsState(g.gap.toFloat(), move, label = "gap")
    val ox by animateFloatAsState(g.origin.x, move, label = "x")
    val oy by animateFloatAsState(g.origin.y, move, label = "y")
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val shown = (0 until GRID_COLS.last * GRID_ROWS.last).map { i ->
        animateFloatAsState(if (i % GRID_COLS.last < cols && i / GRID_COLS.last < rows) 1f else 0f, fade, label = "cell$i")
    }
    val color = c.surfaceContainerHigh
    Box(modifier.clip(frame).background(c.surfaceContainerLowest).border(2.dp, c.outlineVariant, frame)) {
        Canvas(Modifier.fillMaxSize()) {
            val f = size.width / sw
            val side = cell * f
            val r = CornerRadius(side * 0.215f)
            shown.forEachIndexed { i, a ->
                val alpha = a.value
                if (alpha <= 0f) return@forEachIndexed
                val x = i % GRID_COLS.last
                val y = i / GRID_COLS.last
                drawRoundRect(
                    color.copy(alpha = color.alpha * alpha),
                    Offset((ox + x * (cell + gap)) * f, (oy + y * (cell + gap)) * f),
                    Size(side, side),
                    r,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.ConnectStep(vm: MainViewModel, control: Boolean, end: Dp) {
    val c = MaterialTheme.colorScheme
    Title("Connect")
    CenteredList(end) {
        Group("Desktop") {
            vm.link.pcs.forEach { p ->
                SettingRow(p.pc.name, icon = Res.drawable.ic_g_computer, description = p.pc.host, onClick = {}) {
                    if (p.status == LinkStatus.ONLINE) Ico(Res.drawable.ic_check, tint = c.primary)
                }
            }
            SettingRow(
                "Add desktop", icon = Res.drawable.ic_add,
                description = if (vm.link.pcs.isEmpty()) "Open Deck on your desktop, then pair it here." else null,
                onClick = { vm.panel = Panel.AddDesktop },
            )
        }
        if (control) Group("Home Assistant") {
            vm.web.ha.status.allInstances.forEach { inst ->
                SettingRow(inst.displayName, icon = Res.drawable.ic_home, description = inst.url.substringAfter("://"), onClick = {}) {
                    if (inst.state == "connected") Ico(Res.drawable.ic_check, tint = c.primary)
                }
            }
            SettingRow("Add Home Assistant", icon = Res.drawable.ic_add, onClick = { vm.panel = Panel.HaSetup() })
        }
    }
}

@Composable
private fun ColumnScope.KeyboardStep() {
    val context = LocalContext.current
    Hero(Res.drawable.ic_g_keyboard, "Deck Keyboard", "A keyboard made for gamepads.")
    Box(Modifier.fillMaxWidth().padding(bottom = 24.dp), contentAlignment = Alignment.Center) {
        // No build to link to yet.
        WizardButton("Get", primary = false, focus = true, modifier = Modifier.focusRequester(autoFocus())) {
            Toast.makeText(context, "Coming soon", Toast.LENGTH_SHORT).show()
        }
    }
}

// --- parts ---------------------------------------------------------------

/** One choice on a step: an icon, a name and one line. Selected is bright, with a check. */
@Composable
private fun ChoiceCard(
    icon: DrawableResource,
    title: String,
    line: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fast = MaterialTheme.motionScheme.fastEffectsSpec<Color>()
    val bg by animateColorAsState(if (selected) c.primaryContainer else c.surfaceContainer, fast, label = "bg")
    val fg by animateColorAsState(if (selected) c.onPrimaryContainer else c.onSurface, fast, label = "fg")
    val shape = RoundedCornerShape(32.dp)
    Column(
        modifier
            .size(width = 240.dp, height = 240.dp)
            .focusRing(focused, shape)
            .clip(shape)
            .background(bg)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(24.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(if (selected) c.primary else c.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) { Ico(icon, tint = if (selected) c.onPrimary else c.onSurfaceVariant, size = 28.dp) }
            Spacer(Modifier.weight(1f))
            Ico(Res.drawable.ic_check, tint = fg, modifier = Modifier.alpha(if (selected) 1f else 0f))
        }
        Spacer(Modifier.weight(1f))
        Text(title, style = MaterialTheme.typography.titleLarge, color = fg)
        Spacer(Modifier.height(6.dp))
        Text(line, style = MaterialTheme.typography.bodyMedium, color = fg.copy(alpha = 0.8f), minLines = 2)
    }
}

/**
 * Minus and plus as a connected pair, around an optional [label]. Vertical puts plus on top.
 * Touch only: where it's used, the d-pad changes the value directly.
 */
@Composable
private fun Stepper(
    vertical: Boolean,
    minus: Boolean,
    plus: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 56.dp,
    label: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    val outer = size / 2 - 2.dp
    val inner = 8.dp
    val first = if (vertical) RoundedCornerShape(outer, outer, inner, inner) else RoundedCornerShape(outer, inner, inner, outer)
    val last = if (vertical) RoundedCornerShape(inner, inner, outer, outer) else RoundedCornerShape(inner, outer, outer, inner)
    val gap = ButtonGroupDefaults.ConnectedSpaceBetween
    if (vertical) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
            // Minus on top, like Up on the d-pad.
            StepButton(Res.drawable.ic_remove, first, minus, size) { onStep(-1) }
            StepButton(Res.drawable.ic_add, last, plus, size) { onStep(1) }
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            StepButton(Res.drawable.ic_remove, first, minus, size) { onStep(-1) }
            if (label != null) Box(
                Modifier.height(size).clip(RoundedCornerShape(inner)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { label() }
            StepButton(Res.drawable.ic_add, last, plus, size) { onStep(1) }
        }
    }
}

@Composable
private fun StepButton(icon: DrawableResource, shape: Shape, enabled: Boolean, size: Dp, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(size)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(shape)
            .background(c.secondaryContainer)
            .focusProperties { canFocus = false }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = c.onSecondaryContainer) }
}

/**
 * A pill button. [primary] is filled; the rest are tonal. Touch only unless [focus] (the gamepad
 * has + for Next and B for Back). [hint] shows the gamepad button that presses it.
 */
@Composable
private fun WizardButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focus: Boolean = false,
    hint: String? = null,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (primary) c.onPrimary else c.onSecondaryContainer
    Row(
        modifier
            .height(BAR_H)
            .widthIn(min = 120.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(if (primary) c.primary else c.secondaryContainer)
            .focusProperties { canFocus = focus }
            .clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
            .padding(start = 28.dp, end = if (hint != null) 14.dp else 28.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg)
        if (hint != null) Box(
            Modifier.heightIn(min = 26.dp).widthIn(min = 26.dp).clip(CircleShape).background(fg.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) { Text(hint, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = fg) }
    }
}

/** A real gamepad is connected (or built in, like the RP5's). */
private fun hasGamepad() = InputDevice.getDeviceIds().any { id ->
    InputDevice.getDevice(id)?.let { !it.isVirtual && (it.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD } == true
}

package dev.ryly.deck.ui

import android.content.Context
import android.view.InputDevice
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.data.RunMode
import dev.ryly.deck.data.StartScreen
import dev.ryly.deck.data.UI_SCALE_MAX
import dev.ryly.deck.data.UI_SCALE_MIN
import dev.ryly.deck.data.UI_SCALE_STEP
import dev.ryly.deck.link.LinkStatus
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import org.jetbrains.compose.resources.DrawableResource

/** What Deck is for. Each one decides which steps and settings follow. */
private enum class Use { LAUNCHER, STREAM_DECK, CONTROL }

private enum class WizardStep { WELCOME, SIZE, USES, MODE, ACCESS, GRID, CONNECT, KEYBOARD, DONE }

private const val KEYBOARD_PACKAGE = "dev.ryly.deck.keyboard"

/**
 * The first-start wizard: size, what Deck is for, how it opens, access, the Deck mode grid,
 * connections and Deck Keyboard. Each step sets its settings as it goes, so Done only marks the
 * wizard finished. Things only one screen needs (Gallery's albums) are asked there instead.
 */
@Composable
fun OnboardingScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val fresh = vm.onboardingFresh
    var uses by remember {
        mutableStateOf(if (fresh) emptySet() else setOfNotNull(Use.LAUNCHER.takeIf { vm.settings.useHome }, Use.STREAM_DECK))
    }
    val keyboardStep = remember { !installed(context, KEYBOARD_PACKAGE) && hasGamepad() }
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

    fun setGrid(g: Pair<Int, Int>) {
        grid = g
        vm.setOnboardingGrid(g.first, g.second)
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
        if (fresh) grid.let { g -> (g ?: vm.suggestedGrid(vm.settings.uiScale)).let { vm.setOnboardingGrid(it.first, it.second) } }
        vm.finishOnboarding()
    }

    fun next() {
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
    // Steps that are about one choice start on it; the rest start on Next.
    val nextFirst = step !in setOf(WizardStep.USES, WizardStep.MODE)

    Letterbox(background = c.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 28.dp)) {
            val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            AnimatedContent(
                step,
                transitionSpec = {
                    val dir = if (steps.indexOf(targetState) >= steps.indexOf(initialState)) 1 else -1
                    (slideInHorizontally { it / 8 * dir } + fadeIn(fade)) togetherWith (slideOutHorizontally { -it / 8 * dir } + fadeOut(fade))
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "step",
            ) { st ->
                Column(Modifier.fillMaxSize()) {
                    when (st) {
                        WizardStep.WELCOME -> Hero(Res.drawable.ic_home_app_logo, "Welcome to Deck", null)
                        WizardStep.SIZE -> SizeStep(vm)
                        WizardStep.USES -> UsesStep(uses) { uses = it }
                        WizardStep.MODE -> ModeStep(vm)
                        WizardStep.ACCESS -> AccessStep(vm, Use.LAUNCHER in uses)
                        WizardStep.GRID -> GridStep(vm, grid) { setGrid(it) }
                        WizardStep.CONNECT -> ConnectStep(vm, Use.CONTROL in uses)
                        WizardStep.KEYBOARD -> KeyboardStep()
                        WizardStep.DONE -> Hero(Res.drawable.ic_check, "All set", "You can change all of this in Settings.")
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                // Touch only: the gamepad goes back with B.
                if (index > 0) WizardButton("Back", primary = false, modifier = Modifier.align(Alignment.CenterStart).noFocus()) { back() }
                PageDots(steps.size, index)
                WizardButton(
                    nextLabel,
                    primary = true,
                    enabled = step != WizardStep.USES || uses.isNotEmpty(),
                    modifier = Modifier.align(Alignment.CenterEnd).focusRequester(autoFocus(nextFirst, key = step)),
                ) { next() }
            }
        }
    }
}

// --- steps ---------------------------------------------------------------

@Composable
private fun ColumnScope.Title(text: String) =
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 24.dp))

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

/** UI scale. Each step applies at once, so the wizard itself is the preview. */
@Composable
private fun ColumnScope.SizeStep(vm: MainViewModel) {
    val c = MaterialTheme.colorScheme
    val scale = vm.settings.uiScale
    fun step(d: Int) {
        val v = UiScale.snap(scale + d * UI_SCALE_STEP).coerceIn(UI_SCALE_MIN, UI_SCALE_MAX)
        if (v != scale) vm.updateSettings(vm.settings.copy(uiScale = v))
    }
    Title("Size")
    Column(
        Modifier.fillMaxWidth().weight(1f),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        // A few app-sized tiles, to judge the size by.
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf(
                Res.drawable.ic_sports_esports to (c.primaryContainer to c.onPrimaryContainer),
                Res.drawable.ic_dashboard to (c.secondaryContainer to c.onSecondaryContainer),
                Res.drawable.ic_tune to (c.tertiaryContainer to c.onTertiaryContainer),
            ).forEach { (icon, colors) ->
                Box(
                    Modifier.size(120.dp).clip(RoundedCornerShape(32.dp)).background(colors.first),
                    contentAlignment = Alignment.Center,
                ) { Ico(icon, tint = colors.second, size = 48.dp) }
            }
        }
        Spacer(Modifier.height(36.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Stepper(
                vertical = false, minus = scale > UI_SCALE_MIN, plus = scale < UI_SCALE_MAX, onStep = ::step,
                label = {
                    Text(
                        UiScale.label(scale), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center, modifier = Modifier.width(96.dp),
                    )
                },
            )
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
            Res.drawable.ic_apps, "App", "Opens like any other app. Your home screen stays.",
            mode == RunMode.APP, Modifier.focusRequester(autoFocus(mode == RunMode.APP)),
        ) { pick(RunMode.APP) }
        ChoiceCard(
            Res.drawable.ic_home, "Kiosk", "Replaces your home screen, and opens on start.",
            mode == RunMode.KIOSK, Modifier.focusRequester(autoFocus(mode == RunMode.KIOSK)),
        ) { pick(RunMode.KIOSK) }
    }
}

/** The access level, and only the permissions that matter for what Deck is for. */
@Composable
private fun ColumnScope.AccessStep(vm: MainViewModel, launcher: Boolean) {
    Title("Access")
    val grants = buildSet {
        addAll(listOf(Grant.ACCESSIBILITY, Grant.NOTIFICATIONS, Grant.WRITE_SETTINGS))
        if (launcher) add(Grant.USAGE)
    }
    Column(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            AccessLevelGroup(vm)
            PermissionsGroup(vm, grants)
        }
    }
}

/**
 * Deck mode's grid, drawn as empty cells on the whole screen, with steppers hugging the preview:
 * rows on its right, columns under it.
 */
@Composable
private fun ColumnScope.GridStep(vm: MainViewModel, grid: Pair<Int, Int>?, onChange: (Pair<Int, Int>) -> Unit) {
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
                Stepper(vertical = true, minus = rows > 2, plus = rows < 5) { d -> if (rows + d in 2..5) onChange(cols to (rows + d)) }
            }
            Spacer(Modifier.height(gap))
            Stepper(vertical = false, minus = cols > 3, plus = cols < 8) { d -> if (cols + d in 3..8) onChange((cols + d) to rows) }
        }
    }
}

/** The whole screen ([sw] × [sh] dp) as Deck mode lays it out, scaled down, with its cells empty. */
@Composable
private fun GridPreview(sw: Float, sh: Float, cols: Int, rows: Int, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val frame = RoundedCornerShape(20.dp)
    Box(modifier.clip(frame).background(c.surfaceContainerLowest).border(2.dp, c.outlineVariant, frame)) {
        Crossfade(cols to rows, animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(), label = "grid") { (gc, gr) ->
            // In the deck's own dp, then scaled down to the frame.
            val g = remember(gc, gr, sw, sh) { DeckGrid.compute(Density(1f), sw, sh, gc, gr) }
            val cell = c.surfaceContainerHigh
            Canvas(Modifier.fillMaxSize()) {
                val f = size.width / sw
                val side = g.cell * f
                val r = CornerRadius(side * 0.215f)
                for (y in 0 until gr) for (x in 0 until gc) {
                    drawRoundRect(
                        cell,
                        Offset(g.origin.x * f + x * (g.cell + g.gap) * f, g.origin.y * f + y * (g.cell + g.gap) * f),
                        Size(side, side),
                        r,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ConnectStep(vm: MainViewModel, control: Boolean) {
    val c = MaterialTheme.colorScheme
    Title("Connect")
    Column(
        Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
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
}

@Composable
private fun ColumnScope.KeyboardStep() {
    val context = LocalContext.current
    Hero(Res.drawable.ic_g_keyboard, "Deck Keyboard", "A keyboard made for gamepads.")
    Box(Modifier.fillMaxWidth().padding(bottom = 24.dp), contentAlignment = Alignment.Center) {
        // No build to link to yet.
        WizardButton("Get", primary = false) { Toast.makeText(context, "Coming soon", Toast.LENGTH_SHORT).show() }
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

/** Minus and plus as a connected pair, around an optional [label]. Vertical puts plus on top. */
@Composable
private fun Stepper(
    vertical: Boolean,
    minus: Boolean,
    plus: Boolean,
    modifier: Modifier = Modifier,
    label: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    val outer = 26.dp
    val inner = 8.dp
    val first = if (vertical) RoundedCornerShape(outer, outer, inner, inner) else RoundedCornerShape(outer, inner, inner, outer)
    val last = if (vertical) RoundedCornerShape(inner, inner, outer, outer) else RoundedCornerShape(inner, outer, outer, inner)
    val gap = ButtonGroupDefaults.ConnectedSpaceBetween
    if (vertical) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(gap)) {
            StepButton(Res.drawable.ic_add, first, plus) { onStep(1) }
            StepButton(Res.drawable.ic_remove, last, minus) { onStep(-1) }
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            StepButton(Res.drawable.ic_remove, first, minus) { onStep(-1) }
            if (label != null) Box(
                Modifier.height(56.dp).clip(RoundedCornerShape(inner)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) { label() }
            StepButton(Res.drawable.ic_add, last, plus) { onStep(1) }
        }
    }
}

@Composable
private fun StepButton(icon: DrawableResource, shape: Shape, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier
            .size(56.dp)
            .focusRing(focused, shape, gap = 3.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(shape)
            .background(c.secondaryContainer)
            .clickable(interaction, ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = c.onSecondaryContainer) }
}

/** A pill button with the shared focus ring. [primary] is filled; the rest are tonal. */
@Composable
private fun WizardButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        modifier
            .height(52.dp)
            .widthIn(min = 120.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(if (primary) c.primary else c.secondaryContainer)
            .clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
            .padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = if (primary) c.onPrimary else c.onSecondaryContainer)
    }
}

private fun installed(context: Context, pkg: String) =
    runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

/** A real gamepad is connected (or built in, like the RP5's). */
private fun hasGamepad() = InputDevice.getDeviceIds().any { id ->
    InputDevice.getDevice(id)?.let { !it.isVirtual && (it.sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD } == true
}

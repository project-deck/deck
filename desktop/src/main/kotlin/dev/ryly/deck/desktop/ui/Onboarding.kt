package dev.ryly.deck.desktop.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.ryly.deck.desktop.link.Hub
import dev.ryly.deck.desktop.sys.Platform
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.WizardSteps
import org.jetbrains.compose.resources.DrawableResource

// The first-start wizard, shown once: pair a deck, name this desktop, decide whether it starts at
// login. Keystrokes and other access are set up later, when a widget first needs them.

private enum class Step(val label: String) { PAIR("Pair"), NAME("Name"), BACKGROUND("Background"), DONE("Done") }

/** [onDone] gets the deck paired here, if any, to open in the editor. */
@Composable
fun OnboardingScreen(hub: Hub, onDone: (String?) -> Unit) {
    val before = remember { hub.config.decks.map { it.id }.toSet() }
    val added = hub.config.decks.firstOrNull { it.id !in before }
    var step by remember { mutableStateOf(Step.PAIR) }
    var name by remember { mutableStateOf(hub.config.name) }
    // Pairing finishes on its own (the code dialog): move on once it has.
    LaunchedEffect(added) { if (added != null && step == Step.PAIR) step = Step.NAME }

    fun next() {
        when (step) {
            Step.NAME -> hub.rename(name)
            Step.DONE -> { hub.updateConfig { it.copy(onboarded = true) }; onDone(added?.id); return }
            else -> {}
        }
        step = Step.entries[step.ordinal + 1]
    }
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { WizardSteps(Step.entries.map { it.label }, step.ordinal) }
        AnimatedContent(
            step,
            transitionSpec = {
                val dir = if (targetState >= initialState) 1 else -1
                (slideInHorizontally { it / 8 * dir } + fadeIn(fade)) togetherWith (slideOutHorizontally { -it / 8 * dir } + fadeOut(fade))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "step",
        ) { st ->
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (st) {
                    Step.PAIR -> PairStep(hub)
                    Step.NAME -> NameStep(name, { name = it.take(32) }) { if (name.isNotBlank()) next() }
                    Step.BACKGROUND -> BackgroundStep()
                    Step.DONE -> Hero(Res.drawable.ic_check, "All set", "You can change all of this in Settings.")
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(56.dp)) {
            if (step != Step.PAIR && step != Step.DONE) {
                TextButton({ step = Step.entries[step.ordinal - 1] }, Modifier.align(Alignment.CenterStart)) { Text("Back") }
            }
            val primary = when (step) {
                Step.PAIR -> null
                Step.DONE -> if (added != null) "Open editor" else "Done"
                else -> "Next"
            }
            Row(Modifier.align(Alignment.CenterEnd), verticalAlignment = Alignment.CenterVertically) {
                if (step == Step.PAIR) TextButton(::next) { Text("Later") }
                if (primary != null) Button(::next, enabled = step != Step.NAME || name.isNotBlank(), shapes = ButtonDefaults.shapes()) { Text(primary) }
            }
        }
    }
}

@Composable
private fun PairStep(hub: Hub) {
    Logo(Res.drawable.ic_home_app_logo)
    Spacer(Modifier.height(24.dp))
    Text("Welcome to Deck", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text(
        "Open Deck on your Android device, then pair it with this desktop.",
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(32.dp))
    Box(Modifier.widthIn(max = 1000.dp)) { ConnectWays(hub) }
    Spacer(Modifier.height(28.dp))
    WaitingForDeck()
}

@Composable
private fun NameStep(name: String, onChange: (String) -> Unit, onSubmit: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Logo(Res.drawable.ic_g_computer)
    Spacer(Modifier.height(24.dp))
    Text("Name this desktop", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text("Decks show it by this name.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(32.dp))
    OutlinedTextField(
        name, onChange, Modifier.widthIn(min = 360.dp, max = 420.dp).focusRequester(focus),
        singleLine = true, shape = RoundedCornerShape(20.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSubmit() }),
    )
}

@Composable
private fun BackgroundStep() {
    val where = if (Platform.os == "macos") "menu bar" else "tray"
    Logo(Res.drawable.ic_power_settings_new)
    Spacer(Modifier.height(24.dp))
    Text("Runs in the background", style = MaterialTheme.typography.displaySmall, textAlign = TextAlign.Center)
    Spacer(Modifier.height(12.dp))
    Text(
        "Closing the window keeps Deck in the $where, so your decks stay connected.",
        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
    Spacer(Modifier.height(32.dp))
    Box(Modifier.widthIn(min = 360.dp, max = 420.dp)) { Card { StartAtLogin() } }
}

/** A big icon and a title, centered: the last step. */
@Composable
private fun Hero(icon: DrawableResource, title: String, line: String) {
    Logo(icon)
    Spacer(Modifier.height(28.dp))
    Text(title, style = MaterialTheme.typography.displaySmall)
    Spacer(Modifier.height(12.dp))
    Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Logo(icon: DrawableResource) {
    val c = MaterialTheme.colorScheme
    Box(Modifier.size(112.dp).clip(CircleShape).background(c.primaryContainer), contentAlignment = Alignment.Center) {
        Ico(icon, tint = c.onPrimaryContainer, size = 56.dp)
    }
}

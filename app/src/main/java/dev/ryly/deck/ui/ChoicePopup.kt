package dev.ryly.deck.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.*
import org.jetbrains.compose.resources.DrawableResource

/** One option in a [ChoicePopup]. [color] (fill to check color) makes it a swatch. */
data class ChoiceOption(
    val label: String,
    val color: Pair<Color, Color>? = null,
    val icon: DrawableResource? = null,
)

/** A setting's options, shown in a popup over Settings or over the current panel. */
class ChoicePopup(
    val title: String,
    val options: List<ChoiceOption>,
    val selected: Int,
    val swatches: Boolean = false,
    val onSelect: (Int) -> Unit,
)

/** The open [ChoicePopup], if any. UI-only state, so it lives here rather than in the view model. */
var openChoice by mutableStateOf<ChoicePopup?>(null)

/** Opens a [ChoicePopup] from a row, and puts focus back on [row] when it closes. */
class ChoiceOpener(val row: FocusRequester) {
    internal var opened by mutableStateOf<ChoicePopup?>(null)
    fun open(p: ChoicePopup) { opened = p; openChoice = p }
}

@Composable
fun rememberChoiceOpener(): ChoiceOpener {
    val o = remember { ChoiceOpener(FocusRequester()) }
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    // Without this, the screen's own focus restore can land elsewhere (the back button).
    LaunchedEffect(openChoice) {
        val mine = o.opened ?: return@LaunchedEffect
        if (openChoice === mine) return@LaunchedEffect
        o.opened = null
        if (keyboard) {
            delay(50)
            runCatching { o.row.requestFocus() }
        }
    }
    return o
}

/** Keeps the last popup so its content survives the exit animation. */
private val lastChoice = arrayOfNulls<ChoicePopup>(1)

@Composable
fun androidx.compose.foundation.layout.BoxScope.ChoicePopupHost() {
    openChoice?.let { lastChoice[0] = it }
    Overlay(openChoice != null, onDismiss = { openChoice = null }, closeButton = false) {
        val p = lastChoice[0] ?: return@Overlay
        val pick = { i: Int -> openChoice = null; p.onSelect(i) }
        Column(Modifier.widthIn(min = 320.dp, max = 560.dp)) {
            Text(
                p.title, style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(start = 18.dp, bottom = 16.dp),
            )
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides rememberShowAhead(84.dp),
            ) { if (p.swatches) SwatchGrid(p, pick) else OptionList(p, pick) }
        }
    }
}

@Composable
private fun OptionList(p: ChoicePopup, pick: (Int) -> Unit) {
    val first = autoFocus()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        p.options.forEachIndexed { i, o ->
            MenuItem(
                o.icon, o.label,
                selected = i == p.selected,
                modifier = if (i == p.selected.coerceAtLeast(0)) Modifier.focusRequester(first) else Modifier,
            ) { pick(i) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchGrid(p: ChoicePopup, pick: (Int) -> Unit) {
    val first = autoFocus()
    FlowRow(
        Modifier.width(56.dp * 7 + 12.dp * 6),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        p.options.forEachIndexed { i, o ->
            val (fill, check) = o.color ?: (Color.Gray to Color.White)
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Box(contentAlignment = Alignment.Center) {
                Swatch(
                    fill, i == p.selected, check, size = 56.dp, focused = focused,
                    interaction = interaction,
                    modifier = if (i == p.selected.coerceAtLeast(0)) Modifier.focusRequester(first) else Modifier,
                ) { pick(i) }
                if (o.icon != null && i != p.selected) Ico(o.icon, tint = MaterialTheme.colorScheme.onSurfaceVariant, size = 24.dp)
            }
        }
    }
}

/** A swatch for showing a color, not choosing one (the current value at the end of a row). */
@Composable
fun SwatchDot(color: Color, edge: Color, size: Dp) = Box(
    Modifier
        .size(size)
        .clip(CircleShape)
        .background(color)
        .then(if (color.luminance() < 0.06f) Modifier.border(1.dp, edge.copy(alpha = 0.25f), CircleShape) else Modifier),
)

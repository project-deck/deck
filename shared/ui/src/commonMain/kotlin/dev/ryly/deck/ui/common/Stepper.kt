package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_add
import dev.ryly.deck.res.ic_remove
import org.jetbrains.compose.resources.DrawableResource

/**
 * Minus and plus as a connected button group, around an optional [label] (the value). Vertical
 * puts minus on top. The buttons are touch only: the gamepad changes the value with the d-pad
 * once it's in the control, and then [ring] puts the focus ring around the whole group.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun JoinedStepper(
    minus: Boolean,
    plus: Boolean,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    size: Dp = 40.dp,
    ring: Boolean = false,
    label: (@Composable () -> Unit)? = null,
    onStep: (Int) -> Unit,
) {
    val outer = size / 2 - 2.dp
    val inner = 8.dp
    val first = if (vertical) RoundedCornerShape(outer, outer, inner, inner) else RoundedCornerShape(outer, inner, inner, outer)
    val last = if (vertical) RoundedCornerShape(inner, inner, outer, outer) else RoundedCornerShape(inner, outer, outer, inner)
    val gap = ButtonGroupDefaults.ConnectedSpaceBetween
    val ringed = modifier.focusRing(ring, RoundedCornerShape(outer), gap = 3.dp)
    if (vertical) {
        Column(ringed, verticalArrangement = Arrangement.spacedBy(gap)) {
            StepButton(Res.drawable.ic_remove, first, minus, size) { onStep(-1) }
            if (label != null) Value(size, inner, label)
            StepButton(Res.drawable.ic_add, last, plus, size) { onStep(1) }
        }
    } else {
        Row(ringed, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
            StepButton(Res.drawable.ic_remove, first, minus, size) { onStep(-1) }
            if (label != null) Value(size, inner, label)
            StepButton(Res.drawable.ic_add, last, plus, size) { onStep(1) }
        }
    }
}

@Composable
private fun Value(size: Dp, corner: Dp, label: @Composable () -> Unit) = Box(
    Modifier.height(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
    contentAlignment = Alignment.Center,
) { label() }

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
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = c.onSecondaryContainer, size = if (size < 48.dp) 20.dp else 24.dp) }
}

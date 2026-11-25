package dev.ryly.deck.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Narrower than this (inside its padding), a setting row puts a slider below its name instead of beside it. */
val SETTING_STACK_BELOW = 480.dp

/** What a setting row's control knows about where it sits: [stacked] below the name, the row's full width. */
class SettingControlScope private constructor(val stacked: Boolean) {
    companion object {
        val Beside = SettingControlScope(false)
        val Below = SettingControlScope(true)
        fun of(stacked: Boolean) = if (stacked) Below else Beside
    }
}

/**
 * The inside of a setting row: [leading] icon, [label] (name and description), and [control].
 * - **Side by side:** the label takes the room left by the control. With [wide], the control takes it instead.
 * - **Stacked:** with [stackable] (a slider, or anything else that needs width), and the row narrower
 *   than [SETTING_STACK_BELOW], the control goes on its own line below the label, the row's full width,
 *   so it never squeezes the name. [control] learns which (`stacked`) so it can fill that width.
 *
 * The row itself (focus, click, background, padding) is the caller's, in [modifier].
 * [controlModifier] goes on the control's box, e.g. to keep focus out of it.
 */
@Composable
fun SettingRowLayout(
    modifier: Modifier = Modifier,
    stackable: Boolean = false,
    wide: Boolean = false,
    controlModifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    label: @Composable () -> Unit,
    control: @Composable (stacked: Boolean) -> Unit,
) {
    // Only rows that can stack pay for BoxWithConstraints (it can't answer intrinsic sizes).
    if (!stackable) {
        SideBySide(modifier, wide, controlModifier, leading, label, control)
        return
    }
    BoxWithConstraints(modifier) {
        if (maxWidth >= SETTING_STACK_BELOW) {
            SideBySide(Modifier, wide, controlModifier, leading, label, control)
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Leading(leading)
                    Box(Modifier.weight(1f)) { label() }
                }
                Box(controlModifier.fillMaxWidth()) { control(true) }
            }
        }
    }
}

@Composable
private fun SideBySide(
    modifier: Modifier,
    wide: Boolean,
    controlModifier: Modifier,
    leading: (@Composable () -> Unit)?,
    label: @Composable () -> Unit,
    control: @Composable (stacked: Boolean) -> Unit,
) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Leading(leading)
    Box((if (wide) Modifier else Modifier.weight(1f)).padding(end = 16.dp)) { label() }
    Box((if (wide) Modifier.weight(1f) else Modifier).then(controlModifier), contentAlignment = Alignment.CenterEnd) {
        control(false)
    }
}

@Composable
private fun Leading(leading: (@Composable () -> Unit)?) {
    if (leading == null) return
    leading()
    Spacer(Modifier.width(16.dp))
}

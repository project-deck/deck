package dev.ryly.deck.desktop.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.widgetShape
import org.jetbrains.compose.resources.DrawableResource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A titled group of controls (the deck sidebar's Field). */
@Composable
fun Field(title: String, content: @Composable () -> Unit) {
    Column {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 10.dp))
        content()
    }
}

/** A titled on/off row; the whole row toggles. */
@Composable
fun SwitchLine(title: String, checked: Boolean, enabled: Boolean = true, description: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(enabled) { onChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (description != null) {
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked, null, enabled = enabled)
    }
}

@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (value, label) ->
            SegmentedButton(
                selected = value == selected,
                onClick = { onPick(value) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                icon = {},
                label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
}

/** A color swatch; [dot] shows the content color inside (dim tone preview). */
@Composable
fun Swatch(color: Color, selected: Boolean, dotColor: Color = Color.Transparent, size: Dp = 36.dp, dot: Boolean = false, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.size(size)
            .border(if (selected) 3.dp else 1.dp, if (selected) c.primary else c.outlineVariant, CircleShape)
            .padding(if (selected) 5.dp else 1.dp)
            .clip(CircleShape).background(color).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { if (dot) Box(Modifier.size(size * 0.28f).clip(CircleShape).background(dotColor)) }
}

@Composable
fun ShapePicker(count: Int, selected: Int, fill: Color, onPick: (Int) -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(count) { i ->
            val shape = widgetShape(i, preview = true)
            Box(
                Modifier.size(40.dp)
                    .then(if (i == selected) Modifier.border(3.dp, c.primary, shape) else Modifier)
                    .padding(if (i == selected) 5.dp else 0.dp)
                    .clip(shape).background(if (i == selected) fill else c.surfaceContainerHighest)
                    .clickable { onPick(i) },
            )
        }
    }
}

@Composable
fun Stepper(title: String, value: Int, min: Int, max: Int, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        FilledTonalIconButton({ onChange(value - 1) }, enabled = value > min, shapes = IconButtonDefaults.shapes()) { Ico(Res.drawable.ic_remove, size = 20.dp) }
        Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(36.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        FilledTonalIconButton({ onChange(value + 1) }, enabled = value < max, shapes = IconButtonDefaults.shapes()) { Ico(Res.drawable.ic_add, size = 20.dp) }
    }
}

/** Icon-only button with its label as a tooltip (labels show on hover/focus, not as text). */
@Composable
fun IconAction(icon: DrawableResource, label: String, enabled: Boolean = true, tonal: Boolean = false, onClick: () -> Unit) {
    TooltipBox(
        TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState(),
    ) {
        if (tonal) {
            FilledTonalIconButton(onClick, enabled = enabled, shapes = IconButtonDefaults.shapes()) { Ico(icon) }
        } else {
            androidx.compose.material3.IconButton(onClick, enabled = enabled, shapes = IconButtonDefaults.shapes()) { Ico(icon) }
        }
    }
}

/** Asks before something that can't be undone. [action] is the confirm button's label ("Unpair"). */
@Composable
fun ConfirmDialog(title: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    confirmButton = { TextButton({ onDismiss(); onConfirm() }) { Text(action) } },
    dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
)

@Composable
fun SectionHeader(text: String) = Text(
    text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 10.dp),
)

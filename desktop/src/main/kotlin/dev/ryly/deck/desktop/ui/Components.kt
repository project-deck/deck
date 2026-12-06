package dev.ryly.deck.desktop.ui

import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.JoinedStepper
import dev.ryly.deck.ui.common.widgetShape
import org.jetbrains.compose.resources.DrawableResource

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Surface
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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

/** Connected single-select button group for tab-like choices (Tone, Align, Auto/Own). */
@Composable
fun <T> Choice(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        options.forEachIndexed { i, (value, label) ->
            val checked = value == selected
            val shapes = when (i) {
                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
            }
            ToggleButton(
                checked = checked,
                onCheckedChange = { onPick(value) },
                modifier = Modifier.weight(1f),
                contentPadding = if (options.size >= 4) PaddingValues(horizontal = 8.dp, vertical = 8.dp) else ButtonDefaults.ContentPadding,
                colors = ToggleButtonDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                shapes = shapes,
            ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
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
        JoinedStepper(value > min, value < max, size = 36.dp, label = {
            Text("$value", style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }) { d -> (value + d).takeIf { it in min..max }?.let(onChange) }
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

/** The button that opens a [FormDialog] to add one thing ("Add server"). */
@Composable
fun AddButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
    FilledTonalButton(onClick, enabled = enabled, shapes = ButtonDefaults.shapes()) {
        Ico(Res.drawable.ic_add, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(label)
    }

/**
 * A popup that adds or changes one thing: its title with a close (X) at the top right, [content]
 * (the fields), and [action] at the bottom right. Enter does [action] when [enterSubmits]. With no
 * [action], only the close is left (a step that's waiting). [busy] shows progress on the action.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FormDialog(
    title: String,
    onDismiss: () -> Unit,
    action: String? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    enterSubmits: Boolean = true,
    onAction: () -> Unit = {},
    secondary: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) = BasicAlertDialog(onDismiss) {
    val ready = action != null && enabled && !busy
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            Modifier.widthIn(min = 420.dp, max = 520.dp)
                .onPreviewKeyEvent { e ->
                    if (enterSubmits && ready && e.type == KeyEventType.KeyDown && (e.key == Key.Enter || e.key == Key.NumPadEnter)) { onAction(); true } else false
                }
                .padding(start = 24.dp, end = 12.dp, top = 12.dp, bottom = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconAction(Res.drawable.ic_close, "Close", onClick = onDismiss)
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth().padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                secondary()
                if (action != null) Button(onAction, enabled = enabled && !busy, shapes = ButtonDefaults.shapes()) {
                    if (busy) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
                    Text(action)
                }
            }
        }
    }
}

/** A line under a popup's fields saying what something does, or (with [error]) what went wrong. */
@Composable
fun FormNote(text: String, error: Boolean = false) = Text(
    text, style = MaterialTheme.typography.bodySmall,
    color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 4.dp),
)

/** Focuses this field when it first appears, so a popup's first field can be typed in right away. */
@Composable
fun Modifier.autoFocus(): Modifier {
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { r.requestFocus() } }
    return focusRequester(r)
}

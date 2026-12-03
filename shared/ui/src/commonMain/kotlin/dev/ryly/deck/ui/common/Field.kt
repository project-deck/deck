package dev.ryly.deck.ui.common

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * A labeled control: [title] above it, and an optional [note] below (what to type, an example).
 * Text fields are labeled with this, never with a label or example inside the field.
 * [small] is for a field inside another labeled group (Range: Min, Max).
 */
@Composable
fun Field(title: String, modifier: Modifier = Modifier, note: String? = null, small: Boolean = false, content: @Composable () -> Unit) {
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        Text(
            title,
            style = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
            color = if (small) c.onSurfaceVariant else c.primary,
            modifier = Modifier.padding(bottom = if (small) 6.dp else 10.dp),
        )
        content()
        if (note != null) FieldNote(note)
    }
}

/** Small text under a field: what to type, or an example. */
@Composable
fun FieldNote(text: String, modifier: Modifier = Modifier) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = modifier.padding(start = 4.dp, top = 4.dp),
)

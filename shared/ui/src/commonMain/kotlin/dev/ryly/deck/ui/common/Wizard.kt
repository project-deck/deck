package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_check

/** Compact step pills for setup wizards (Add desktop and Home Assistant on the deck, Add deck on the desktop). */
@Composable
fun WizardSteps(labels: List<String>, active: Int) {
    val c = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { i, label ->
            val current = i == active
            val done = i < active
            val bg = when {
                current -> c.primaryContainer
                done -> c.secondaryContainer
                else -> c.surfaceContainerHighest
            }
            val fg = when {
                current -> c.onPrimaryContainer
                done -> c.onSecondaryContainer
                else -> c.onSurfaceVariant
            }
            Row(
                Modifier.clip(CircleShape).background(bg).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (done) Ico(Res.drawable.ic_check, tint = fg, size = 14.dp)
                else Text("${i + 1}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = fg)
                Text(label, style = MaterialTheme.typography.labelMedium, color = fg)
            }
        }
    }
}

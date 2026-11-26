package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import dev.ryly.deck.protocol.SetupNeed
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_warning

/**
 * Says a widget won't work until something is set up on its desktop, with a button that opens
 * that setup on the desktop. The same on the deck (inspector, Add widget) and in the desktop's editor.
 */
@Composable
fun SetupNotice(need: SetupNeed, desktop: String, modifier: Modifier = Modifier, onSetUp: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.errorContainer).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(Res.drawable.ic_g_warning, tint = c.onErrorContainer, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text("${need.title} isn't set up on $desktop", style = MaterialTheme.typography.bodyMedium, color = c.onErrorContainer, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        TextButton(onSetUp) { Text("Set up", color = c.onErrorContainer) }
    }
}

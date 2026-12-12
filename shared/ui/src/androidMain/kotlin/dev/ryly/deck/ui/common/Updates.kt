package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_download
import dev.ryly.deck.update.AppRelease
import dev.ryly.deck.update.Updater
import kotlinx.coroutines.launch

// The update popups and Settings' Updates group, for Deck and DeckTV (update/Updater.kt).

/** The updates' notes, and Update (every update at once, this app's own last). */
@Composable
fun UpdatePopup(state: Updater.State, onUpdate: () -> Unit) {
    val updates = state.updates
    Column(Modifier.width(560.dp)) {
        val title = when (updates.size) {
            0 -> "Up to date"
            1 -> "${updates[0].product.title} ${updates[0].release.version}"
            else -> "Updates"
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp))
        if (updates.isEmpty()) return@Column
        // Each version under its name when there's more than one; under the app's too when there's more than one app.
        val sections = updates.flatMap { u ->
            u.newer.map { r ->
                val label = when {
                    updates.size > 1 -> "${u.product.title} ${r.version}"
                    u.newer.size > 1 -> r.version
                    else -> null
                }
                label to r.notes
            }
        }
        NotesScroller(sections, Modifier.padding(bottom = 12.dp))
        when (state.phase) {
            Updater.Phase.DOWNLOADING, Updater.Phase.INSTALLING -> Column(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                val what = state.working?.title?.takeIf { updates.size > 1 }
                val doing = if (state.phase == Updater.Phase.DOWNLOADING) "Downloading" else "Installing"
                Text(if (what != null) "$doing $what" else doing, style = MaterialTheme.typography.titleMedium)
                if (state.phase == Updater.Phase.DOWNLOADING) LinearWavyProgressIndicator({ state.progress }, Modifier.fillMaxWidth())
                else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> {
                state.error?.let { ErrorLine(it) }
                MenuItem(Res.drawable.ic_g_download, "Update", Modifier.focusRequester(autoFocus()), onClick = onUpdate)
            }
        }
    }
}

/** What changed: once after an update ([releases] since the old version), or this version's from Settings. */
@Composable
fun WhatsNewPopup(releases: List<AppRelease>) {
    Column(Modifier.width(560.dp)) {
        Text("What's new", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp))
        val sections = releases.map { r -> r.version.takeIf { releases.size > 1 } to r.notes }
        NotesScroller(sections, Modifier, Modifier.focusRequester(autoFocus()))
    }
}

/**
 * Settings' Updates group: check or update, What's new, and Check automatically. [more] adds rows
 * at its end (Deck's Install when idle).
 */
@Composable
fun UpdatesGroup(
    state: Updater.State,
    notes: AppRelease?,
    autoChecks: Boolean,
    onCheck: () -> Unit,
    onOpenUpdate: () -> Unit,
    onWhatsNew: (AppRelease) -> Unit,
    onAutoChecks: (Boolean) -> Unit,
    more: @Composable ColumnScope.() -> Unit = {},
) {
    Group("Updates") {
        val updates = state.updates
        val working = state.phase == Updater.Phase.DOWNLOADING || state.phase == Updater.Phase.INSTALLING
        if (updates.isNotEmpty()) {
            val own = LocalContext.current.packageName
            val u = updates[0]
            val title = when {
                updates.size > 1 -> "Install updates"
                u.packageName == own -> "Update to ${u.release.version}"
                else -> "Update ${u.product.title} to ${u.release.version}"
            }
            SettingRow(title, description = state.error, onClick = onOpenUpdate) {
                if (working) ValueText(if (state.phase == Updater.Phase.DOWNLOADING) "Downloading" else "Installing")
            }
        } else {
            SettingRow("Check for updates", description = state.error, onClick = onCheck) {
                when {
                    state.phase == Updater.Phase.CHECKING -> ValueText("Checking")
                    state.checkedAt > 0 && state.error == null -> ValueText("Up to date")
                }
            }
        }
        if (notes != null) SettingRow("What's new", onClick = { onWhatsNew(notes) })
        SwitchRow("Check automatically", autoChecks, onChange = onAutoChecks)
        if (autoChecks) more()
    }
}

/**
 * Release notes, each under its label when it has one. One focus stop: Up and Down scroll it,
 * and move on at its ends.
 */
@Composable
private fun NotesScroller(sections: List<Pair<String?, String>>, modifier: Modifier = Modifier, focus: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val step = with(LocalDensity.current) { 160.dp.toPx() }
    Box(
        modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp)
            .clip(shape)
            .background(c.surfaceContainer)
            .innerFocusRing(focused, shape)
            .then(focus)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val by = when (e.key) {
                    Key.DirectionDown -> step.takeIf { scroll.canScrollForward }
                    Key.DirectionUp -> (-step).takeIf { scroll.canScrollBackward }
                    else -> null
                } ?: return@onKeyEvent false
                scope.launch { scroll.animateScrollBy(by) }
                true
            }
            .focusable(interactionSource = interaction)
            .verticalScroll(scroll)
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for ((label, notes) in sections) Column {
                if (label != null) Text(
                    label, style = MaterialTheme.typography.labelLarge, color = c.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (notes.isBlank()) Text("No notes for this version", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                else ReleaseNotes(notes)
            }
        }
    }
}

@Composable
private fun ErrorLine(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
)

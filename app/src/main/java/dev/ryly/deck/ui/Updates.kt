package dev.ryly.deck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.res.*
import dev.ryly.deck.sys.Updates
import dev.ryly.deck.ui.common.*
import dev.ryly.deck.update.AppRelease
import kotlinx.coroutines.launch

/**
 * Home's update notice, beside the notifications button: shown while there's an update. Opens the
 * update popup ([UpdatePanel]).
 */
@Composable
fun UpdateButton(vm: MainViewModel, left: FocusRequester?, onDown: (() -> Unit)?, modifier: Modifier = Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when { pressed -> 0.92f; focused -> 1.06f; else -> 1f }, MaterialTheme.motionScheme.fastSpatialSpec(), label = "s",
    )
    val c = MaterialTheme.colorScheme
    Row(
        modifier
            .height(40.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(c.primaryContainer)
            .focusProperties {
                this.left = left ?: FocusRequester.Cancel
                right = FocusRequester.Cancel
                up = FocusRequester.Cancel
            }
            .then(
                if (onDown == null) Modifier else Modifier.onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) { onDown(); true } else false
                },
            )
            .clickable(interaction, ripple()) { vm.panel = Panel.Update }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ico(Res.drawable.ic_g_download, tint = c.onPrimaryContainer, size = 22.dp)
        Text("Update", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = c.onPrimaryContainer)
    }
}

/** The update's notes (and every version's since this one), and Update. */
@Composable
fun UpdatePanel(vm: MainViewModel) {
    val context = LocalContext.current
    val st by Updates.state.collectAsState()
    val release = st.update
    Column(Modifier.width(560.dp)) {
        Text(
            if (release != null) "Deck ${release.version}" else "Deck is up to date",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, bottom = 16.dp),
        )
        if (release == null) return@Column
        NotesScroller(st.newer, Modifier.padding(bottom = 12.dp))
        when (st.phase) {
            Updates.Phase.DOWNLOADING, Updates.Phase.INSTALLING -> Column(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
            ) {
                Text(
                    if (st.phase == Updates.Phase.DOWNLOADING) "Downloading" else "Installing",
                    style = MaterialTheme.typography.titleMedium,
                )
                if (st.phase == Updates.Phase.DOWNLOADING) LinearWavyProgressIndicator({ st.progress }, Modifier.fillMaxWidth())
                else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
            }
            else -> {
                st.error?.let { ErrorLine(it) }
                MenuItem(Res.drawable.ic_g_download, "Update", Modifier.focusRequester(autoFocus())) { Updates.install(context) }
            }
        }
    }
}

/** What changed: once after an update ([releases] since the old version), or this version's from About. */
@Composable
fun WhatsNewPanel(releases: List<AppRelease>) {
    Column(Modifier.width(560.dp)) {
        Text("What's new", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 16.dp, bottom = 16.dp))
        NotesScroller(releases, Modifier, Modifier.focusRequester(autoFocus()))
    }
}

/**
 * Release notes, newest first, each under its version when there are several. One focus stop:
 * Up and Down scroll it, and move on at its ends.
 */
@Composable
private fun NotesScroller(releases: List<AppRelease>, modifier: Modifier = Modifier, focus: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val step = with(androidx.compose.ui.platform.LocalDensity.current) { 160.dp.toPx() }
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
            // Only worth a stop when there's something to scroll, or nothing else to focus.
            .focusable(interactionSource = interaction)
            .verticalScroll(scroll)
            .padding(20.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
            for (r in releases) Column {
                if (releases.size > 1) Text(
                    r.version, style = MaterialTheme.typography.labelLarge, color = c.primary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                if (r.notes.isBlank()) Text("No notes for this version", style = MaterialTheme.typography.bodyLarge, color = c.onSurfaceVariant)
                else ReleaseNotes(r.notes)
            }
        }
    }
}

@Composable
private fun ErrorLine(text: String) = Text(
    text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
)

/** Settings › About › Updates. Not in dev builds, which never update. */
@Composable
fun UpdatesGroup(vm: MainViewModel) {
    if (!Updates.enabled) return
    val context = LocalContext.current
    val st by Updates.state.collectAsState()
    val s = vm.settings
    val notes = remember(st.checkedAt) { Updates.currentNotes(context) }
    Group("Updates") {
        val update = st.update
        if (update != null) {
            SettingRow("Update to ${update.version}", description = st.error, onClick = { vm.panel = Panel.Update }) {
                if (st.phase == Updates.Phase.DOWNLOADING || st.phase == Updates.Phase.INSTALLING) ValueText(if (st.phase == Updates.Phase.DOWNLOADING) "Downloading" else "Installing")
            }
        } else {
            SettingRow("Check for updates", description = st.error, onClick = { Updates.checkNow(context) }) {
                when {
                    st.phase == Updates.Phase.CHECKING -> ValueText("Checking")
                    st.checkedAt > 0 && st.error == null -> ValueText("Up to date")
                }
            }
        }
        if (notes != null) SettingRow("What's new", onClick = { vm.panel = Panel.WhatsNew(listOf(notes)) })
        SwitchRow("Check automatically", s.updateChecks) { vm.updateSettings(s.copy(updateChecks = it)) }
        if (s.updateChecks) SwitchRow(
            "Install when idle", s.updateWhenIdle,
            description = "While docked, when the screen is blank or locked.",
        ) { vm.updateSettings(s.copy(updateWhenIdle = it)) }
    }
}

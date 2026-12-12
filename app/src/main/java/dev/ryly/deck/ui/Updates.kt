package dev.ryly.deck.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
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

/** The updates' notes, and Update. */
@Composable
fun UpdatePanel() {
    val context = LocalContext.current
    val st by Updates.state.collectAsState()
    UpdatePopup(st) { Updates.install(context) }
}

/** What changed: once after an update, or this version's from About. */
@Composable
fun WhatsNewPanel(releases: List<AppRelease>) = WhatsNewPopup(releases)

/** Settings › About › Updates. Not in dev builds, which never update. */
@Composable
fun UpdatesGroup(vm: MainViewModel) {
    if (!Updates.enabled) return
    val context = LocalContext.current
    val st by Updates.state.collectAsState()
    val s = vm.settings
    val notes = remember(st.checkedAt) { Updates.currentNotes() }
    UpdatesGroup(
        st, notes, s.updateChecks,
        onCheck = { Updates.checkNow(context) },
        onOpenUpdate = { vm.panel = Panel.Update },
        onWhatsNew = { vm.panel = Panel.WhatsNew(listOf(it)) },
        onAutoChecks = { vm.updateSettings(s.copy(updateChecks = it)) },
    ) {
        SwitchRow(
            "Install when idle", s.updateWhenIdle,
            description = "While docked, when the screen is blank or locked.",
        ) { vm.updateSettings(s.copy(updateWhenIdle = it)) }
    }
}

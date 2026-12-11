package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import android.text.format.DateUtils
import android.media.AudioManager
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sign
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.sys.Notif
import dev.ryly.deck.sys.NotificationService
import kotlinx.coroutines.launch

/** Top-left of Home: bell (or DND) with the notification count. Opens the notifications panel. */
@Composable
fun NotificationsButton(
    vm: MainViewModel,
    still: Boolean = false,
    onDown: (() -> Unit)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    /** What Right goes to: Home's update notice, when it shows. */
    right: FocusRequester? = null,
    modifier: Modifier = Modifier,
) {
    val live by NotificationService.items.collectAsState()
    val liveDnd by vm.device.dnd.collectAsState()
    // Still: as on a device with no notifications (the wizard's preview of Home).
    val items = if (still) emptyList() else live
    val dnd = !still && liveDnd
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(when { pressed -> 0.92f; focused -> 1.06f; else -> 1f }, motion.fastSpatialSpec(), label = "s")
    val c = MaterialTheme.colorScheme
    val count = items.size
    val fg = if (count > 0 || dnd) c.onSurface else c.onSurfaceVariant
    Row(
        modifier
            .height(40.dp)
            .onFocusChanged { onFocusChange?.invoke(it.isFocused) }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(if (count > 0) c.surfaceContainerHigh else Color.Transparent)
            .focusProperties {
                left = FocusRequester.Cancel
                this.right = right ?: FocusRequester.Cancel
                up = FocusRequester.Cancel
            }
            .then(
                if (onDown == null) Modifier else Modifier.onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown) {
                        onDown()
                        true
                    } else false
                },
            )
            .then(if (still) Modifier else Modifier.clickable(interaction, ripple()) { vm.homeButton = null; vm.notificationsOpen = true })
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AnimatedContent(dnd, transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) }, label = "bell") { on ->
            Ico(if (on) Res.drawable.ic_do_not_disturb_on else Res.drawable.ic_g_notifications, tint = fg, size = 24.dp)
        }
        if (count > 0) {
            Text("$count", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = fg)
        }
    }
}

/**
 * Notifications list that slides down from the top of the screen. [progress] (0 hidden, 1 open)
 * is owned by App so the Home swipe-down can drive it 1:1; dragging the panel up closes it.
 */
@Composable
fun NotificationsPanel(vm: MainViewModel, progress: Animatable<Float, AnimationVector1D>, onRelease: (velocity: Float) -> Unit) {
    val items by NotificationService.items.collectAsState()
    val dnd by vm.device.dnd.collectAsState()
    val scope = rememberCoroutineScope()
    val open = vm.notificationsOpen
    val c = MaterialTheme.colorScheme
    var panelPx by remember { mutableIntStateOf(1) }

    BackHandler(open) { vm.notificationsOpen = false }

    // The drag lives on this full-screen box, which doesn't move: on the panel itself, the panel sliding
    // under the finger skewed each step, so it didn't track 1:1. Lists inside scroll first.
    Box(
        Modifier.fillMaxSize().pointerInput(Unit) {
            val tracker = VelocityTracker()
            val travel = { panelPx + 24.dp.toPx() }
            detectVerticalDragGestures(
                onDragStart = { tracker.resetTracking() },
                onDragEnd = { onRelease(tracker.calculateVelocity().y / travel()) },
                onDragCancel = { onRelease(0f) },
            ) { change, dy ->
                tracker.addPosition(change.uptimeMillis, change.position)
                change.consume()
                scope.launch { progress.snapTo((progress.value + dy / travel()).coerceIn(0f, 1f)) }
            }
        },
    ) {
        // Scrim: tap to close.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                .background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) { detectTapGestures { vm.notificationsOpen = false } },
        )
        BoxWithConstraints(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            val maxH = maxHeight
            Column(
                Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 760.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .onSizeChanged { panelPx = it.height.coerceAtLeast(1) }
                    .graphicsLayer {
                        val p = progress.value.coerceIn(0f, 1f)
                        translationY = -(1f - p) * (panelPx + 24.dp.toPx())
                    }
                    .clip(RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp))
                    .background(if (c.isDark) c.surfaceContainer else c.surfaceContainerLowest)
                    .padding(top = 20.dp, bottom = 12.dp),
            ) {
                // Header: DND, sound, vibration, Clear all.
                val first = autoFocus(open)
                val ringer by vm.device.ringer.collectAsState()
                val vibration by vm.device.vibration.collectAsState()
                // DND is its own toggle; while it's on, sound and vibration read as off and are locked.
                val soundOn = !dnd && ringer == AudioManager.RINGER_MODE_NORMAL
                val vibrateOn = !dnd && vibration
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp).focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill(
                        if (dnd) Res.drawable.ic_do_not_disturb_on else Res.drawable.ic_do_not_disturb_off,
                        "Do not disturb", selected = dnd,
                        modifier = if (items.isEmpty()) Modifier.focusRequester(first) else Modifier,
                    ) {
                        // Without access, it opens Setup, where Deck can be allowed to.
                        if (vm.access.canSetDnd) scope.launch { vm.device.setDnd(!dnd) }
                        else { vm.notificationsOpen = false; vm.openSettings(dev.ryly.deck.SettingsSection.SETUP) }
                    }
                    Pill(if (soundOn) Res.drawable.ic_volume_up else Res.drawable.ic_volume_off, "Sound", selected = soundOn, enabled = !dnd) {
                        vm.device.setSound(!soundOn)
                    }
                    // Only a shell (root or Shizuku) can change it.
                    if (vm.access.canSetVibration) Pill(Res.drawable.ic_vibration, "Vibration", selected = vibrateOn, enabled = !dnd) {
                        scope.launch { vm.device.setVibration(!vibrateOn) }
                    }
                    Spacer(Modifier.weight(1f))
                    Pill(Res.drawable.ic_close, "Clear all", enabled = items.any { it.clearable }) {
                        NotificationService.dismissAll()
                        // Clear all turns disabled and drops focus: move it to the first card, or Do not disturb.
                        scope.launch { delay(32); runCatching { first.requestFocus() } }
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (items.isEmpty()) {
                    Column(
                        Modifier.fillMaxWidth().height(140.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Ico(Res.drawable.ic_g_notifications, Modifier.alpha(0.28f), size = 56.dp)
                        if (!vm.access.notifications) Text(
                            "Allow Notification access in Settings, under Setup",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                } else {
                    val cardFocus = remember { HashMap<String, FocusRequester>() }
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = maxH * 0.72f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items, key = { it.key }) { n ->
                            val req = cardFocus.getOrPut(n.key) { FocusRequester() }
                            NotifCard(
                                n,
                                focusRequester = req,
                                modifier = Modifier.animateItem().then(if (n.key == items.first().key) Modifier.focusRequester(first) else Modifier),
                                onOpen = { vm.notificationsOpen = false; NotificationService.open(n) },
                                onDismiss = { byPad ->
                                    // Keep gamepad focus in the list: move to the next card (or the previous one).
                                    val i = items.indexOfFirst { it.key == n.key }
                                    val next = items.getOrNull(i + 1) ?: items.getOrNull(i - 1)
                                    NotificationService.dismiss(n)
                                    cardFocus.remove(n.key)
                                    if (byPad) scope.launch {
                                        delay(32)
                                        runCatching { (next?.let { cardFocus[it.key] } ?: first).requestFocus() }
                                    }
                                },
                            )
                        }
                    }
                }
                // Grab handle.
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 10.dp)
                        .size(width = 40.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(c.onSurfaceVariant.copy(alpha = 0.4f)),
                )
            }
        }
    }
}

/**
 * One notification. Clearable ones follow a horizontal swipe 1:1 and fly off when released far or
 * fast enough; Left/Right on the gamepad does the same. With buttons, A first moves focus onto
 * them (Open + the notification's actions), A again picks one, B goes back to the card.
 */
@Composable
private fun NotifCard(
    n: Notif,
    focusRequester: FocusRequester,
    modifier: Modifier,
    onOpen: () -> Unit,
    onDismiss: (byPad: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val shape = RoundedCornerShape(20.dp)
    val scope = rememberCoroutineScope()
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val offset = remember { Animatable(0f) }
    var widthPx by remember { mutableIntStateOf(1) }
    var gone by remember { mutableStateOf(false) }
    var actionsMode by remember { mutableStateOf(false) }
    val firstAction = remember { FocusRequester() }
    val hasActions = n.actions.isNotEmpty()

    fun flyOff(dir: Float, velocity: Float = 0f, byPad: Boolean = false) {
        if (gone) return
        gone = true
        scope.launch {
            offset.animateTo(dir * widthPx * 1.05f, motion.fastEffectsSpec(), initialVelocity = velocity)
            onDismiss(byPad)
        }
    }

    fun leaveActions() {
        actionsMode = false
        runCatching { focusRequester.requestFocus() }
    }

    Column(
        modifier
            .fillMaxWidth()
            .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
            .then(
                if (!n.clearable) Modifier else Modifier.pointerInput(n.key) {
                    val tracker = VelocityTracker()
                    detectHorizontalDragGestures(
                        onDragStart = { tracker.resetTracking() },
                        onDragEnd = {
                            val v = tracker.calculateVelocity().x
                            val x = offset.value
                            when {
                                abs(x) > widthPx * 0.35f && (v == 0f || sign(v) == sign(x) || abs(v) < 600f) -> flyOff(sign(x), v)
                                abs(v) > 1500f && sign(v) == sign(x) -> flyOff(sign(v), v)
                                else -> scope.launch { offset.animateTo(0f, motion.defaultEffectsSpec(), initialVelocity = v) }
                            }
                        },
                        onDragCancel = { scope.launch { offset.animateTo(0f, motion.defaultEffectsSpec()) } },
                    ) { change, dx ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        change.consume()
                        if (!gone) scope.launch { offset.snapTo(offset.value + dx) }
                    }
                },
            )
            .graphicsLayer {
                translationX = offset.value
                alpha = 1f - (abs(offset.value) / widthPx).coerceIn(0f, 1f) * 0.7f
            }
            .focusRing(focused, shape, gap = 3.dp, width = 3.dp)
            .clip(shape)
            .background(c.surfaceContainerHigh)
            .onFocusChanged { if (!it.hasFocus) actionsMode = false }
            .onKeyEvent {
                if (actionsMode) {
                    return@onKeyEvent when (it.key) {
                        Key.Back -> { if (it.type == KeyEventType.KeyUp) leaveActions(); true }
                        // Stay on the buttons until one is picked or B is pressed.
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                }
                if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (it.key) {
                    Key.DirectionLeft -> { if (n.clearable) flyOff(-1f, byPad = true); true }
                    Key.DirectionRight -> { if (n.clearable) flyOff(1f, byPad = true); true }
                    else -> false
                }
            }
            .focusRequester(focusRequester)
            .clickable(interaction, ripple()) {
                if (keyboard && hasActions) {
                    actionsMode = true
                    scope.launch { delay(16); runCatching { firstAction.requestFocus() } }
                } else onOpen()
            }
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))) {
                n.icon?.let { AppIcon(it, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        n.app, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                    )
                    Text(
                        "  ·  " + System.currentTimeMillis().let { now ->
                            if (now - n.time < DateUtils.MINUTE_IN_MILLIS) "now"
                            else DateUtils.getRelativeTimeSpanString(n.time, now, DateUtils.MINUTE_IN_MILLIS)
                        },
                        style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant, maxLines = 1,
                    )
                }
                if (n.title.isNotBlank()) {
                    Text(n.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (n.text.isNotBlank()) {
                    Text(n.text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (hasActions) {
            Row(
                Modifier.padding(start = 48.dp, top = 4.dp).horizontalScroll(rememberScrollState()).padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionChip("Open", actionsMode, Modifier.focusRequester(firstAction)) { actionsMode = false; onOpen() }
                n.actions.forEach { a ->
                    ActionChip(a.title, actionsMode) {
                        NotificationService.runAction(a)
                        if (actionsMode) leaveActions()
                    }
                }
            }
        }
    }
}

/** A notification button; only reachable by the gamepad while the card's buttons are active. */
@Composable
private fun ActionChip(label: String, focusable: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    Box(
        modifier
            .height(36.dp)
            .focusProperties { canFocus = focusable }
            .focusRing(focused, CircleShape, gap = 2.dp, width = 3.dp)
            .clip(CircleShape)
            .background(c.surfaceContainerHighest)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = c.primary, maxLines = 1)
    }
}

@Composable
private fun Pill(
    icon: DrawableResource,
    label: String,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when { !enabled -> c.surfaceContainerHigh.copy(alpha = 0.45f); selected -> c.primaryContainer; else -> c.surfaceContainerHigh },
        MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg",
    )
    val fg = when { !enabled -> c.onSurfaceVariant.copy(alpha = 0.45f); selected -> c.onPrimaryContainer; else -> c.onSurface }
    Row(
        modifier
            .height(44.dp)
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ico(icon, tint = fg, size = 20.dp)
        Text(label, style = MaterialTheme.typography.titleSmall, color = fg)
    }
}

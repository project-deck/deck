package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import dev.ryly.deck.data.IconRef
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.draw.drawBehind
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.launch

/**
 * An app icon that may not be decoded yet ([IconRef]): a faint tile stands in until it is, then
 * the icon fades in. An icon that's decoded already draws at once.
 */
@Composable
fun AppIcon(icon: IconRef, modifier: Modifier = Modifier, fill: Boolean = false) {
    val epoch = dev.ryly.deck.data.Icons.epoch
    val loaded = remember(icon, epoch) { mutableStateOf(icon.peek()) }
    val shown = remember(icon, epoch) { Animatable(if (loaded.value != null) 1f else 0f) }
    val spec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    LaunchedEffect(icon, epoch) {
        if (loaded.value != null) return@LaunchedEffect
        loaded.value = icon.get() ?: return@LaunchedEffect
        shown.animateTo(1f, spec)
    }
    val placeholder = MaterialTheme.colorScheme.surfaceContainerHigh
    Box(modifier.drawBehind { (1f - shown.value).let { if (it > 0f) drawRect(placeholder, alpha = it) } }) {
        loaded.value?.let { AppIcon(it, Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, fill) }
    }
}

/**
 * Draws an app icon. Adaptive icons are drawn full-bleed (both layers, no system
 * mask) so the caller's clip shape becomes the icon shape, like console tiles.
 */
@Composable
/** [fill]: draw a plain icon edge to edge (shortcut art) instead of inset on a tile. */
fun AppIcon(icon: Drawable, modifier: Modifier = Modifier, fill: Boolean = false) {
    val fallbackBg = MaterialTheme.colorScheme.surfaceContainerHighest
    Canvas(modifier) {
        val s = size.minDimension
        if (icon is AdaptiveIconDrawable) {
            // Layers are 108dp with the visible 72dp in the middle: extend 25% past each edge.
            val ext = (s * 0.25f).roundToInt()
            val n = s.roundToInt()
            drawIntoCanvas { c ->
                icon.background?.apply { setBounds(-ext, -ext, n + ext, n + ext); draw(c.nativeCanvas) }
                icon.foreground?.apply { setBounds(-ext, -ext, n + ext, n + ext); draw(c.nativeCanvas) }
            }
        } else if (fill) {
            val n = s.roundToInt()
            drawIntoCanvas { c -> icon.setBounds(0, 0, n, n); icon.draw(c.nativeCanvas) }
        } else {
            drawRect(fallbackBg)
            val inset = (s * 0.18f).roundToInt()
            drawIntoCanvas { c ->
                icon.setBounds(inset, inset, s.roundToInt() - inset, s.roundToInt() - inset)
                icon.draw(c.nativeCanvas)
            }
        }
    }
}

/** One row of a vertical option menu; highlights on focus for the gamepad. */
@Composable
fun MenuItem(
    icon: DrawableResource?,
    label: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.secondaryContainer else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val fg = when { danger -> c.error; focused -> c.onSecondaryContainer; else -> c.onSurface }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(bg)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Ico(icon, tint = if (danger) c.error else if (focused) c.onSecondaryContainer else c.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg, modifier = Modifier.weight(1f))
        if (selected != null) {
            Box(
                Modifier
                    .size(22.dp)
                    .border(2.dp, if (selected) c.primary else c.outline, CircleShape)
                    .padding(5.dp)
                    .clip(CircleShape)
                    .background(if (selected) c.primary else Color.Transparent),
            )
        }
    }
}

/**
 * Modal panel floating over a scrim; back / B or tapping outside dismisses. No close button:
 * popups leave enough backdrop to tap (deck-design popups guide).
 * [hidden] makes it invisible but keeps it alive (a widget is being dragged out of it).
 * [sheet] slides up from the bottom instead, nearly as tall as the screen, with a close (X)
 * button at its top right; dragging it down closes it too (both for touch).
 */
@Composable
fun BoxScope.Overlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    hidden: Boolean = false,
    bare: Boolean = false,
    sheet: Boolean = false,
    blocked: Boolean = false,
    /** Back / B, when it should go back one level inside the panel instead of closing it. */
    onBack: () -> Unit = onDismiss,
    content: @Composable () -> Unit,
) {
    val spatial = MaterialTheme.motionScheme
    val show by animateFloatAsState(if (hidden) 0f else 1f, spatial.fastEffectsSpec(), label = "hide")
    AnimatedVisibility(visible, enter = fadeIn(spatial.defaultEffectsSpec()), exit = fadeOut(spatial.fastEffectsSpec())) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = show }
                .background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
    if (sheet) AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer { alpha = show },
        enter = slideInVertically(spatial.defaultEffectsSpec()) { it },
        exit = slideOutVertically(spatial.fastEffectsSpec()) { it },
    ) {
        Sheet(onDismiss) { FocusLayer(blocked = !visible || blocked, Modifier.fillMaxSize()) { content() } }
    } else AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = show },
        enter = scaleIn(spatial.defaultSpatialSpec(), initialScale = 0.85f) + fadeIn(spatial.defaultEffectsSpec()),
        exit = scaleOut(spatial.fastEffectsSpec(), targetScale = 0.9f) + fadeOut(spatial.fastEffectsSpec()),
    ) {
        if (bare) {
            FocusLayer(
                blocked = !visible || blocked,
                Modifier.pointerInput(Unit) { detectTapGestures { } },
            ) { content() }
        } else {
            Surface(
                shape = RoundedCornerShape(36.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                // Swallow taps so they don't reach the scrim.
                modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
            ) {
                FocusLayer(blocked = !visible || blocked, Modifier.padding(28.dp)) { content() }
            }
        }
    }
    if (visible) BackHandler(enabled = !blocked, onBack = onBack)
}

/**
 * [Overlay]'s bottom sheet. It follows a drag down, from anywhere on it or from a list already at
 * its top, and closes when let go far or fast enough; otherwise it goes back up.
 */
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    val edge = LocalEdge.current
    val scope = rememberCoroutineScope()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    var offset by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableIntStateOf(1) }
    val close by rememberUpdatedState(onDismiss)
    fun settle(velocity: Float) {
        if (offset > height * 0.25f || velocity > 1500f) close()
        else scope.launch { animate(offset, 0f, animationSpec = effects) { v, _ -> offset = v } }
    }
    val pull = remember {
        object : NestedScrollConnection {
            // Pulled down, then up again: the sheet goes back up before the list scrolls.
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0f || offset <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                val used = maxOf(available.y, -offset)
                offset += used
                return Offset(0f, used)
            }
            // A list at its top passes the rest of a downward drag to the sheet.
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0f || source != NestedScrollSource.UserInput) return Offset.Zero
                offset += available.y
                return Offset(0f, available.y)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset <= 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }
    val drag = Modifier.draggable(
        rememberDraggableState { d -> offset = (offset + d).coerceAtLeast(0f) },
        Orientation.Vertical,
        onDragStopped = { v -> settle(v) },
    )
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Surface(
        shape = shape,
        color = c.surfaceContainer,
        modifier = Modifier
            .fillMaxSize()
            .padding(top = edge.v(48.dp))
            .onSizeChanged { height = it.height }
            .graphicsLayer { translationY = offset }
            .nestedScroll(pull)
            .then(drag)
            // Swallow taps so they don't reach the scrim.
            .pointerInput(Unit) { detectTapGestures { } },
    ) {
        Box(Modifier.fillMaxSize()) {
            // No margin at the top or bottom: lists scroll on to the sheet's edges, and add their
            // own room inside.
            Box(Modifier.fillMaxSize().padding(horizontal = edge.h(28.dp))) { content() }
            // The handle's strip drags the sheet even where a list scrolls under it.
            Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(28.dp).then(drag), contentAlignment = Alignment.Center) {
                Box(Modifier.size(32.dp, 4.dp).clip(CircleShape).background(c.onSurfaceVariant.copy(alpha = 0.4f)))
            }
            // Touch only: B closes it.
            FilledTonalIconButton(
                onDismiss, IconButtonDefaults.shapes(),
                Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = edge.h(16.dp)).noFocus(),
            ) { Ico(Res.drawable.ic_close) }
        }
    }
}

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
 * [full] fills the screen instead, with a floating close (X) button at its top right, for touch.
 */
@Composable
fun BoxScope.Overlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    hidden: Boolean = false,
    bare: Boolean = false,
    full: Boolean = false,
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
    AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.Center).graphicsLayer { alpha = show },
        // A full panel opens like a screen: it grows less.
        enter = scaleIn(spatial.defaultSpatialSpec(), initialScale = if (full) 0.94f else 0.85f) + fadeIn(spatial.defaultEffectsSpec()),
        exit = scaleOut(spatial.fastEffectsSpec(), targetScale = if (full) 0.96f else 0.9f) + fadeOut(spatial.fastEffectsSpec()),
    ) {
        if (full) {
            val edge = LocalEdge.current
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { } },
            ) {
                Box(Modifier.fillMaxSize()) {
                    // No margin at the top or bottom: lists scroll on to the screen's edges, and add
                    // their own room inside.
                    FocusLayer(
                        blocked = !visible || blocked,
                        Modifier.fillMaxSize().padding(horizontal = edge.h(28.dp)),
                    ) { content() }
                    // Touch only: B closes it.
                    FilledTonalIconButton(
                        onDismiss, IconButtonDefaults.shapes(),
                        Modifier.align(Alignment.TopEnd).padding(top = edge.v(16.dp), end = edge.h(16.dp)).noFocus(),
                    ) { Ico(Res.drawable.ic_close) }
                }
            }
        } else if (bare) {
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

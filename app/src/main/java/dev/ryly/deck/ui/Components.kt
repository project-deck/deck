package dev.ryly.deck.ui

import dev.ryly.deck.res.*
import org.jetbrains.compose.resources.DrawableResource
import dev.ryly.deck.ui.common.*

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.IconButton
import android.graphics.Matrix
import android.graphics.SweepGradient
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ripple
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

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
 * Modal panel floating over a scrim; the close button, back / B or tapping outside dismisses.
 * [hidden] makes it invisible but keeps it alive (a widget is being dragged out of it).
 */
@Composable
fun BoxScope.Overlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    hidden: Boolean = false,
    bare: Boolean = false,
    closeButton: Boolean = true,
    blocked: Boolean = false,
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
                Column(horizontalAlignment = Alignment.End) {
                    // Touch-only; the gamepad closes with B.
                    if (closeButton) IconButton(onDismiss, Modifier.padding(top = 12.dp, end = 12.dp).noFocus()) {
                        Ico(Res.drawable.ic_close, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FocusLayer(
                        blocked = !visible || blocked,
                        Modifier.padding(start = 28.dp, end = 28.dp, bottom = 28.dp, top = if (closeButton) 0.dp else 28.dp),
                    ) { content() }
                }
            }
        }
    }
    if (visible) BackHandler(enabled = !blocked, onBack = onDismiss)
}

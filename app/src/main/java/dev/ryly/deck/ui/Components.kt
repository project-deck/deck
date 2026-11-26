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

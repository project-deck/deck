package dev.ryly.deck.ui

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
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
import androidx.compose.material3.ripple
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.runtime.mutableIntStateOf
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
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun Ico(@DrawableRes res: Int, modifier: Modifier = Modifier, tint: Color = Color.Unspecified, size: Dp = 24.dp) {
    Icon(
        painterResource(res), contentDescription = null,
        modifier = modifier.size(size),
        tint = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint,
    )
}

/**
 * Draws an app icon. Adaptive icons are drawn full-bleed (both layers, no system
 * mask) so the caller's clip shape becomes the icon shape, like console tiles.
 */
@Composable
fun AppIcon(icon: Drawable, modifier: Modifier = Modifier) {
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

/**
 * Selection ring drawn outside the bounds, with a gap (console-style focus).
 * For rounded-corner shapes the ring's radius grows by the gap so the curves stay concentric.
 */
fun Modifier.ring(alpha: Float, brush: Brush, shape: Shape, gap: Dp = 5.dp, width: Dp = 3.dp) = drawBehind {
    if (alpha <= 0.01f) return@drawBehind
    val g = gap.toPx() + width.toPx() / 2
    val outer = Size(size.width + 2 * g, size.height + 2 * g)
    val ringShape = if (shape is CornerBasedShape) RoundedCornerShape(shape.topStart.toPx(size, this) + g) else shape
    val outline = ringShape.createOutline(outer, layoutDirection, this)
    translate(-g, -g) { drawOutline(outline, brush, alpha = alpha, style = Stroke(width.toPx())) }
}

fun Modifier.ring(alpha: Float, color: Color, shape: Shape, gap: Dp = 5.dp, width: Dp = 3.dp) =
    ring(alpha, SolidColor(color), shape, gap, width)

/**
 * Focus ring drawn just inside the bounds, for stacked rows where an outside ring would
 * overlap the neighbours or be clipped by the container.
 */
fun Modifier.innerRing(alpha: Float, brush: Brush, shape: Shape, width: Dp = 3.dp) = drawWithContent {
    drawContent()
    if (alpha <= 0.01f) return@drawWithContent
    val w = width.toPx()
    val inner = Size(size.width - w, size.height - w)
    val ringShape = if (shape is CornerBasedShape) RoundedCornerShape((shape.topStart.toPx(size, this) - w / 2).coerceAtLeast(0f)) else shape
    val outline = ringShape.createOutline(inner, layoutDirection, this)
    translate(w / 2, w / 2) { drawOutline(outline, brush, alpha = alpha, style = Stroke(w)) }
}

/** Focus highlight brush: primary into tertiary. */
@Composable
fun focusBrush(): Brush {
    val c = MaterialTheme.colorScheme
    return remember(c.primary, c.tertiary) { Brush.linearGradient(listOf(c.primary, c.tertiary)) }
}

data class AccentColors(val container: Color, val onContainer: Color, val fill: Color, val onFill: Color)

/** One row of a vertical option menu; highlights on focus for the gamepad. */
@Composable
fun MenuItem(
    @DrawableRes icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    selected: Boolean? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.secondaryContainer else Color.Transparent, label = "bg")
    val ring by animateFloatAsState(if (focused) 1f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "ring")
    val fg = when { danger -> c.error; focused -> c.onSecondaryContainer; else -> c.onSurface }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .clip(shape)
            .background(bg)
            .innerRing(ring, focusBrush(), shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Ico(icon, tint = if (danger) c.error else if (focused) c.onSecondaryContainer else c.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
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
 * Chunky expressive slider (Android 16 QS style). Drag is relative, a tap jumps.
 * Focusable for the gamepad: the d-pad along its axis nudges the value.
 *
 * The value shows big in the middle while touched and for a moment after, or always with
 * [alwaysShowValue]. It's a percentage unless [absolute] maps the value to a raw number.
 */
@Composable
fun BigSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    @DrawableRes icon: Int,
    colors: AccentColors,
    modifier: Modifier = Modifier,
    vertical: Boolean = true,
    enabled: Boolean = true,
    corner: Dp = 28.dp,
    showIcon: Boolean = true,
    alwaysShowValue: Boolean = false,
    absolute: ((Float) -> Int)? = null,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    handle: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var dragging by remember { mutableStateOf(false) }
    // Finger down, and a counter bumped on every release or nudge to restart the linger timer.
    var touching by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }
    var lingering by remember { mutableStateOf(false) }
    LaunchedEffect(poke, touching) {
        if (touching) { lingering = true; return@LaunchedEffect }
        if (poke == 0) return@LaunchedEffect
        lingering = true
        delay(VALUE_LINGER_MS)
        lingering = false
    }
    val valueAlpha by animateFloatAsState(
        if (alwaysShowValue || touching || lingering) 1f else 0f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "value",
    )
    val current by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(onValueChange)
    val shown by animateFloatAsState(
        value,
        if (dragging) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "slider",
    )
    val ringAlpha by animateFloatAsState(if (focused) 1f else 0f, label = "ring")
    val shape = RoundedCornerShape(corner)
    val slop = LocalViewConfiguration.current.touchSlop

    BoxWithConstraints(
        modifier
            .ring(ringAlpha, MaterialTheme.colorScheme.primary, shape)
            .clip(shape)
            .background(track)
            .focusable(enabled, interaction)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val step = when (e.key) {
                    if (vertical) Key.DirectionUp else Key.DirectionRight -> 0.05f
                    if (vertical) Key.DirectionDown else Key.DirectionLeft -> -0.05f
                    else -> return@onKeyEvent false
                }
                onChange((current + step).coerceIn(0f, 1f))
                poke++
                true
            }
            .pointerInput(enabled, vertical) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val along = (if (vertical) size.height else size.width).toFloat()
                    val cross = (if (vertical) size.width else size.height).toFloat()
                    val minFill = min(cross, along * MIN_FILL)
                    val span = (along - minFill).coerceAtLeast(1f)
                    var v = current
                    var travel = 0f
                    var dragged = false
                    touching = true
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) {
                                if (!dragged) {
                                    val pos = if (vertical) size.height - ch.position.y else ch.position.x
                                    onChange(((pos - minFill / 2) / span).coerceIn(0f, 1f))
                                }
                                break
                            }
                            if (ch.isConsumed) break // e.g. the pager took a sideways swipe
                            val d = ch.positionChange()
                            val along = if (vertical) -d.y else d.x
                            travel += along
                            if (!dragged && abs(travel) > slop) { dragged = true; dragging = true }
                            if (dragged) {
                                v = (v + along / span).coerceIn(0f, 1f)
                                onChange(v)
                                ch.consume()
                            }
                        }
                    } finally {
                        dragging = false
                        touching = false
                        poke++
                    }
                }
            },
    ) {
        val along = if (vertical) maxHeight else maxWidth
        val cross = if (vertical) maxWidth else maxHeight
        val minFill = min(cross.value, along.value * MIN_FILL).dp
        val fillExtent = minFill + (along - minFill) * shown
        Box(
            Modifier
                .align(if (vertical) Alignment.BottomCenter else Alignment.CenterStart)
                .then(if (vertical) Modifier.fillMaxWidth().height(fillExtent) else Modifier.fillMaxHeight().width(fillExtent))
                .clip(shape)
                .background(colors.fill),
        ) {
            if (handle) {
                val handleLength = (cross * 0.32f).coerceIn(28.dp, 68.dp)
                val handleAlpha by animateFloatAsState(
                    if (touching) 0.75f else 0.45f,
                    MaterialTheme.motionScheme.fastEffectsSpec(),
                    label = "handle",
                )
                Box(
                    Modifier
                        .align(if (vertical) Alignment.TopCenter else Alignment.CenterEnd)
                        .padding(if (vertical) PaddingValues(top = 12.dp) else PaddingValues(end = 12.dp))
                        .then(if (vertical) Modifier.width(handleLength).height(5.dp) else Modifier.width(5.dp).height(handleLength))
                        .clip(CircleShape)
                        .background(colors.onFill.copy(alpha = handleAlpha)),
                )
            }
        }
        val iconSize = (minFill * 0.36f).coerceIn(20.dp, 40.dp)
        if (showIcon) {
            Box(
                Modifier
                    .align(if (vertical) Alignment.BottomCenter else Alignment.CenterStart)
                    .then(if (vertical) Modifier.fillMaxWidth().height(minFill) else Modifier.fillMaxHeight().width(minFill)),
                contentAlignment = Alignment.Center,
            ) { Ico(icon, tint = colors.onFill, size = iconSize) }
        }
        if (valueAlpha > 0.01f) {
            val d = LocalDensity.current
            val fontSize = with(d) {
                (if (vertical) min(cross.toPx() * 0.34f, along.toPx() * 0.16f) else min(cross.toPx() * 0.46f, along.toPx() * 0.12f))
                    .toSp()
            }
            val text = buildAnnotatedString {
                if (absolute != null) {
                    append("${absolute(value)}")
                } else {
                    append("${(value * 100).roundToInt()}")
                    withStyle(SpanStyle(fontSize = fontSize * 0.5f)) { append("%") }
                }
            }
            val fillPx = with(d) { fillExtent.toPx() }
            // Drawn twice: in the track's content color, then in the fill's, clipped to the filled
            // part, so the number inverts exactly where the fill crosses it.
            @Composable
            fun ValueText(color: Color, clip: Modifier) = Box(
                Modifier.matchParentSize().graphicsLayer { alpha = valueAlpha }.then(clip),
                contentAlignment = Alignment.Center,
            ) { Text(text, fontSize = fontSize, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1) }
            ValueText(MaterialTheme.colorScheme.onSurface, Modifier)
            ValueText(
                colors.onFill,
                Modifier.drawWithContent {
                    if (vertical) clipRect(top = size.height - fillPx) { this@drawWithContent.drawContent() }
                    else clipRect(right = fillPx) { this@drawWithContent.drawContent() }
                },
            )
        }
    }
}

private const val MIN_FILL = 0.3f
private const val VALUE_LINGER_MS = 1800L

/** Modal panel floating over a scrim; back / B / tapping outside dismisses. */
@Composable
fun BoxScope.Overlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.6f))
                .pointerInput(Unit) { detectTapGestures { onDismiss() } },
        )
    }
    val spatial = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible,
        modifier = Modifier.align(Alignment.Center),
        enter = scaleIn(spatial.defaultSpatialSpec(), initialScale = 0.85f) + fadeIn(spatial.defaultEffectsSpec()),
        exit = scaleOut(spatial.fastSpatialSpec(), targetScale = 0.9f) + fadeOut(spatial.fastEffectsSpec()),
    ) {
        Surface(
            shape = RoundedCornerShape(36.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            // Swallow taps so they don't reach the scrim.
            modifier = Modifier.pointerInput(Unit) { detectTapGestures { } },
        ) { FocusLayer(blocked = !visible, Modifier.padding(28.dp)) { content() } }
    }
    if (visible) BackHandler(onBack = onDismiss)
}

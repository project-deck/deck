package dev.ryly.deck.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

// Shared visual building blocks: icons, focus rings, the big slider.

@Composable
fun Ico(res: DrawableResource, modifier: Modifier = Modifier, tint: Color = Color.Unspecified, size: Dp = 24.dp) {
    Icon(
        painterResource(res), contentDescription = null,
        modifier = modifier.size(size),
        tint = if (tint == Color.Unspecified) androidx.compose.material3.LocalContentColor.current else tint,
    )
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

/** Focus highlight brush: primary into tertiary (used for static selection outlines). */
@Composable
fun focusBrush(): Brush {
    val c = MaterialTheme.colorScheme
    return remember(c.primary, c.tertiary) { Brush.linearGradient(listOf(c.primary, c.tertiary)) }
}

/** Entry angle (top-left) so the initial shine sweeps left-to-right across the top edge. */
internal const val FOCUS_START_ANGLE = 205f
/** Calm steady-state rotation speed (degrees/sec, ~6 s per full revolution). */
private const val FOCUS_BASE_DEG_PER_SEC = 60f
/** Extra rotation speed on newly gaining focus, decaying smoothly into steady rotation. */
private const val FOCUS_BOOST_DEG_PER_SEC = 280f
/** Decay time constant (seconds) for the initial speed boost and bright shine crest. */
private const val FOCUS_SHINE_TAU_SEC = 0.42f
internal val FOCUS_STOPS = floatArrayOf(0f, 0.14f, 0.32f, 0.56f, 0.80f, 0.90f, 1f)
/** After this long on one item, the rotation eases to a stop, so a still screen stops redrawing. */
private const val FOCUS_REST_AFTER_SEC = 60f
/** The slowdown covers at least this many degrees, so it's gentle (about 3 to 7 s). */
private const val FOCUS_SETTLE_MIN_DEG = 60f

/**
 * Where the rotation comes to rest: the gradient's start on a corner. The sweep is drawn in a
 * unit circle scaled to the ring's bounds, so 45° plus a multiple of 90° points at a corner, and
 * the colors then sit around the corners.
 */
private fun focusRestAngle(from: Float): Float {
    val min = from + FOCUS_SETTLE_MIN_DEG
    return 45f + 90f * kotlin.math.ceil((min - 45f) / 90f)
}

private class FocusRingAnim {
    var angle by mutableFloatStateOf(FOCUS_START_ANGLE)
    var shine by mutableFloatStateOf(0f)
}

@Composable
private fun rememberFocusRingAnim(focused: Boolean): Pair<State<Float>, FocusRingAnim> {
    val alpha = animateFloatAsState(
        if (focused) 1f else 0f,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "focusRing",
    )
    val anim = remember { FocusRingAnim() }
    val alphaVisible by remember { derivedStateOf { alpha.value > 0.01f } }
    val active = focused || alphaVisible
    LaunchedEffect(focused) {
        if (focused) {
            anim.angle = FOCUS_START_ANGLE
            anim.shine = 1f
        }
    }
    // Restarts on every focus change, so the rotation (and its time to rest) starts over.
    LaunchedEffect(focused, active) {
        if (!active) return@LaunchedEffect
        var prev = 0L
        var elapsed = 0f
        // The slowdown: from angle [settleFrom], [settleBy] degrees over [settleSec], easing out.
        var settleFrom = 0f
        var settleBy = 0f
        var settleSec = 0f
        var settleT = -1f
        var rested = false
        while (!rested) {
            withFrameNanos { now ->
                if (prev != 0L) {
                    val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    elapsed += dt
                    val speed = FOCUS_BASE_DEG_PER_SEC + anim.shine * FOCUS_BOOST_DEG_PER_SEC
                    if (focused && elapsed >= FOCUS_REST_AFTER_SEC) {
                        if (settleT < 0f) {
                            settleFrom = anim.angle
                            settleBy = focusRestAngle(settleFrom) - settleFrom
                            // A cubic ease-out starts at 3 × distance / duration: match the current speed.
                            settleSec = 3f * settleBy / speed
                            settleT = 0f
                        }
                        settleT = (settleT + dt).coerceAtMost(settleSec)
                        val f = 1f - settleT / settleSec
                        anim.angle = (settleFrom + settleBy * (1f - f * f * f)) % 360f
                        rested = settleT >= settleSec
                    } else {
                        anim.angle = (anim.angle + speed * dt) % 360f
                    }
                    if (anim.shine > 0.001f) {
                        anim.shine *= exp(-dt / FOCUS_SHINE_TAU_SEC)
                        if (anim.shine < 0.001f) anim.shine = 0f
                    }
                }
                prev = now
            }
        }
    }
    return alpha to anim
}

/** Animated Switch-style outside focus ring: subtle rotating gradient with a shine burst on focus. */
@Composable
fun Modifier.focusRing(focused: Boolean, shape: Shape, gap: Dp = 5.dp, width: Dp = 3.dp): Modifier {
    val (alpha, anim) = rememberFocusRingAnim(focused)
    val scheme = MaterialTheme.colorScheme
    return drawBehind {
        val a = alpha.value
        if (a <= 0.01f) return@drawBehind
        val g = gap.toPx() + width.toPx() / 2
        val outer = Size(size.width + 2 * g, size.height + 2 * g)
        // Each corner grows by the gap, so mixed corners (connected buttons) keep their shape.
        val ringShape = if (shape is CornerBasedShape) RoundedCornerShape(
            shape.topStart.toPx(size, this) + g, shape.topEnd.toPx(size, this) + g,
            shape.bottomEnd.toPx(size, this) + g, shape.bottomStart.toPx(size, this) + g,
        ) else shape
        val outline = ringShape.createOutline(outer, layoutDirection, this)
        val brush = focusSweepBrush(scheme, anim.angle, anim.shine, outer)
        translate(-g, -g) { drawOutline(outline, brush, alpha = a, style = Stroke(width.toPx())) }
    }
}

/** Animated Switch-style inside focus ring, for stacked rows and grid pickers. */
@Composable
fun Modifier.innerFocusRing(focused: Boolean, shape: Shape, width: Dp = 3.dp): Modifier {
    val (alpha, anim) = rememberFocusRingAnim(focused)
    val scheme = MaterialTheme.colorScheme
    return drawWithContent {
        drawContent()
        val a = alpha.value
        if (a <= 0.01f) return@drawWithContent
        val w = width.toPx()
        val inner = Size(size.width - w, size.height - w)
        val ringShape = if (shape is CornerBasedShape) RoundedCornerShape((shape.topStart.toPx(size, this) - w / 2).coerceAtLeast(0f)) else shape
        val outline = ringShape.createOutline(inner, layoutDirection, this)
        val brush = focusSweepBrush(scheme, anim.angle, anim.shine, inner)
        translate(w / 2, w / 2) { drawOutline(outline, brush, alpha = a, style = Stroke(w)) }
    }
}

data class AccentColors(val container: Color, val onContainer: Color, val fill: Color, val onFill: Color)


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
    icon: Glyph,
    colors: AccentColors,
    modifier: Modifier = Modifier,
    vertical: Boolean = true,
    enabled: Boolean = true,
    corner: Dp = 28.dp,
    showIcon: Boolean = true,
    alwaysShowValue: Boolean = false,
    absolute: ((Float) -> Int)? = null,
    format: ((Float) -> String)? = null,
    track: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    handle: Boolean = false,
    commitOnRelease: Boolean = false,
    /** A tap on the icon calls this instead of setting the value there (e.g. mute). */
    onIconTap: (() -> Unit)? = null,
    /** An audio meter along the edge: [level, peak, hold] as 0..1 positions, read while drawing. */
    meter: (() -> List<Float>?)? = null,
    /** A small name at the far end from the icon (Add widget's previews). */
    label: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val iconTap by rememberUpdatedState(if (showIcon) onIconTap else null)
    val focused by interaction.collectIsFocusedAsState()
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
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
        dragValue ?: value,
        if (dragging) snap() else tween(180),
        label = "slider",
    )
    val shape = RoundedCornerShape(corner)
    val slop = LocalViewConfiguration.current.touchSlop

    BoxWithConstraints(
        modifier
            .focusRing(focused, shape)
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
            .pointerInput(enabled, vertical, commitOnRelease) {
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
                                if (!ch.isConsumed) {
                                    if (!dragged) {
                                        val pos = if (vertical) size.height - ch.position.y else ch.position.x
                                        val tap = iconTap
                                        if (tap != null && pos < minFill) tap()
                                        else onChange(((pos - minFill / 2) / span).coerceIn(0f, 1f))
                                    } else if (commitOnRelease) {
                                        onChange(v)
                                    }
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
                                // Drawn where the finger is, whatever the value's source reports meanwhile.
                                dragValue = v
                                if (!commitOnRelease) onChange(v)
                                ch.consume()
                            }
                        }
                    } finally {
                        dragValue = null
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
        if (meter != null) {
            val onTrack = MaterialTheme.colorScheme.onSurface
            val clipColor = MaterialTheme.colorScheme.error
            Canvas(Modifier.matchParentSize()) {
                val m = meter() ?: return@Canvas
                val thick = 4.dp.toPx()
                val inset = 14.dp.toPx()
                val edge = 9.dp.toPx()
                val len = (if (vertical) size.height else size.width) - inset * 2
                if (len <= 0f) return@Canvas
                val fillPx = fillExtent.toPx()
                // A bar from the start of the meter to position p (0..1) of its length.
                fun bar(from: Float, to: Float, color: Color) {
                    if (to <= from) return
                    val a = inset + len * from
                    val b = inset + len * to
                    if (vertical) {
                        drawRoundRect(color, Offset(size.width - edge - thick, size.height - b), Size(thick, b - a), CornerRadius(thick / 2))
                    } else {
                        drawRoundRect(color, Offset(a, size.height - edge - thick), Size(b - a, thick), CornerRadius(thick / 2))
                    }
                }
                val level = m.getOrNull(0)?.coerceIn(0f, 1f) ?: 0f
                val peak = (m.getOrNull(1) ?: level).coerceIn(level, 1f)
                val hold = (m.getOrNull(2) ?: peak).coerceIn(0f, 1f)
                // Drawn in the track's content color, and in the fill's where the fill is.
                fun meterIn(c: Color) {
                    bar(0f, level, c.copy(alpha = 0.9f))
                    bar(level, peak, c.copy(alpha = 0.35f))
                    if (hold > 0.005f) {
                        val tick = 2.dp.toPx() / len
                        bar((hold - tick).coerceAtLeast(0f), hold.coerceAtLeast(tick), if (hold >= 0.999f) clipColor else c)
                    }
                }
                if (vertical) {
                    clipRect(bottom = size.height - fillPx) { meterIn(onTrack) }
                    clipRect(top = size.height - fillPx) { meterIn(colors.onFill) }
                } else {
                    clipRect(left = fillPx) { meterIn(onTrack) }
                    clipRect(right = fillPx) { meterIn(colors.onFill) }
                }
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
        if (label != null) {
            val fillPx = with(LocalDensity.current) { fillExtent.toPx() }
            // Like the value below: drawn twice, so it inverts where the fill crosses it.
            @Composable
            fun LabelText(color: Color, clip: Modifier) = Box(
                Modifier.matchParentSize().then(clip),
                contentAlignment = if (vertical) Alignment.TopCenter else Alignment.CenterEnd,
            ) {
                PreviewLabel(
                    label, color,
                    Modifier.padding(if (vertical) PaddingValues(top = 12.dp, start = 6.dp, end = 6.dp) else PaddingValues(end = 16.dp)),
                )
            }
            LabelText(MaterialTheme.colorScheme.onSurface, Modifier)
            LabelText(
                colors.onFill,
                Modifier.drawWithContent {
                    if (vertical) clipRect(top = size.height - fillPx) { this@drawWithContent.drawContent() }
                    else clipRect(right = fillPx) { this@drawWithContent.drawContent() }
                },
            )
        }
        if (valueAlpha > 0.01f) {
            val d = LocalDensity.current
            val fontSize = with(d) {
                (if (vertical) min(cross.toPx() * 0.34f, along.toPx() * 0.16f) else min(cross.toPx() * 0.46f, along.toPx() * 0.12f))
                    .toSp()
            }
            // While dragging, the number follows the finger like the fill does.
            val v = dragValue ?: value
            val text = formatSliderValue(v, format, absolute)
            val fillPx = with(d) { fillExtent.toPx() }
            // Drawn twice: in the track's content color, then in the fill's, clipped to the filled
            // part, so the number inverts exactly where the fill crosses it.
            @Composable
            fun ValueText(color: Color, clip: Modifier) = Box(
                Modifier.matchParentSize().graphicsLayer { alpha = valueAlpha }.then(clip),
                contentAlignment = Alignment.Center,
            ) {
                // Shrinks to fit narrow sliders; both copies lay out the same way.
                androidx.compose.foundation.text.BasicText(
                    text, Modifier.padding(horizontal = 8.dp),
                    style = androidx.compose.ui.text.TextStyle(fontSize = fontSize, fontWeight = FontWeight.SemiBold, color = color),
                    maxLines = 1, softWrap = false,
                    autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(maxFontSize = fontSize),
                )
            }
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

private fun formatSliderValue(v: Float, format: ((Float) -> String)?, absolute: ((Float) -> Int)?) = buildAnnotatedString {
    if (format != null) {
        // A trailing unit ("-6.2 dB") is drawn small, like the percent sign.
        val f = format(v)
        val unit = f.lastIndexOf(' ')
        if (unit > 0) {
            append(f.substring(0, unit))
            withStyle(SpanStyle(fontSize = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Em))) { append(f.substring(unit + 1)) }
        } else {
            append(f)
        }
    } else if (absolute != null) {
        append("${absolute(v)}")
    } else {
        append("${(v * 100).roundToInt()}")
        withStyle(SpanStyle(fontSize = androidx.compose.ui.unit.TextUnit(0.5f, androidx.compose.ui.unit.TextUnitType.Em))) { append("%") }
    }
}

private fun formatTrackValue(
    v: Float,
    format: ((Float) -> String)?,
    absolute: ((Float) -> Int)?,
    unitColor: Color,
) = buildAnnotatedString {
    if (format != null) {
        val f = format(v)
        val unitIdx = f.lastIndexOf(' ')
        when {
            unitIdx > 0 -> {
                append(f.substring(0, unitIdx))
                withStyle(SpanStyle(color = unitColor)) { append("\u2009${f.substring(unitIdx + 1)}") }
            }
            f.endsWith("%") || f.endsWith("°") -> {
                append(f.dropLast(1))
                withStyle(SpanStyle(color = unitColor)) { append(f.last()) }
            }
            else -> append(f)
        }
    } else if (absolute != null) {
        append("${absolute(v)}")
    } else {
        append("${(v * 100).roundToInt()}")
        withStyle(SpanStyle(color = unitColor)) { append("%") }
    }
}

/**
 * Frameless Material 3 Expressive track slider (horizontal or vertical): pill-capped track,
 * wide split pill thumb handle (5 dp resting -> 3 dp pressed), tinted circular icon pill with
 * optional anchored source badge, and tabular value/label typography.
 */
@Composable
fun TrackSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    icon: Glyph,
    colors: AccentColors,
    modifier: Modifier = Modifier,
    vertical: Boolean = true,
    enabled: Boolean = true,
    showIcon: Boolean = true,
    alwaysShowValue: Boolean = false,
    absolute: ((Float) -> Int)? = null,
    format: ((Float) -> String)? = null,
    commitOnRelease: Boolean = false,
    onIconTap: (() -> Unit)? = null,
    meter: (() -> List<Float>?)? = null,
    label: String? = null,
    muted: Boolean = false,
    badge: DrawableResource? = null,
    badgeUnder: Color = MaterialTheme.colorScheme.background,
    showValueSlot: Boolean = true,
) {
    val c = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableStateOf<Float?>(null) }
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
        label = "trackVal",
    )
    // M3E split thumb: 5 dp at rest, narrowing to 3 dp on press.
    val thumbThick by animateFloatAsState(
        if (touching) 3f else 5f,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "thumb",
    )
    val current by rememberUpdatedState(value)
    val onChange by rememberUpdatedState(onValueChange)
    val shown by animateFloatAsState(
        dragValue ?: value,
        if (dragging) snap() else tween(180),
        label = "trackSlider",
    )
    val slop = LocalViewConfiguration.current.touchSlop
    val activeTrack by animateColorAsState(
        if (muted) colors.fill.copy(alpha = 0.38f) else colors.fill,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "trackActive",
    )
    val inactiveTrack = c.surfaceContainerHighest
    val pillBg by animateColorAsState(
        if (muted) c.surfaceContainerHighest else colors.container,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "pillBg",
    )
    val pillTint by animateColorAsState(
        if (muted) c.onSurfaceVariant else colors.onContainer,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "pillTint",
    )
    val displayVal = formatTrackValue(dragValue ?: value, format, absolute, c.onSurfaceVariant)

    val trackGesture = Modifier.pointerInput(enabled, vertical, commitOnRelease) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val pad = 12.dp.toPx()
            val along = ((if (vertical) size.height else size.width) - pad * 2).coerceAtLeast(1f)
            var v = current
            var travel = 0f
            var dragged = false
            touching = true
            try {
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) {
                        if (!ch.isConsumed) {
                            if (!dragged) {
                                val pos = if (vertical) size.height - pad - ch.position.y else ch.position.x - pad
                                onChange((pos / along).coerceIn(0f, 1f))
                            } else if (commitOnRelease) {
                                onChange(v)
                            }
                        }
                        break
                    }
                    if (ch.isConsumed) break
                    val d = ch.positionChange()
                    val delta = if (vertical) -d.y else d.x
                    travel += delta
                    if (!dragged && abs(travel) > slop) { dragged = true; dragging = true }
                    if (dragged) {
                        v = (v + delta / along).coerceIn(0f, 1f)
                        dragValue = v
                        if (!commitOnRelease) onChange(v)
                        ch.consume()
                    }
                }
            } finally {
                dragValue = null
                dragging = false
                touching = false
                poke++
            }
        }
    }

    val keyModifier = Modifier
        .focusRing(focused, RoundedCornerShape(24.dp))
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

    BoxWithConstraints(modifier.then(keyModifier)) {
        val w = maxWidth
        val h = maxHeight
        if (!vertical) {
            val compact = h < 92.dp
            val pillSize = (h * 0.50f).coerceIn(36.dp, 48.dp)
            val touchSize = if (compact) pillSize else maxOf(pillSize, 48.dp)
            val hasHeaderRow = showValueSlot && (label != null || alwaysShowValue)
            Box(Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 10.dp, vertical = if (compact) 4.dp else 8.dp)) {
                androidx.compose.foundation.layout.Column(
                    Modifier.fillMaxWidth().fillMaxHeight(),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    if (hasHeaderRow) {
                        androidx.compose.foundation.layout.Row(
                            Modifier.fillMaxWidth().padding(start = if (showIcon) touchSize + 10.dp else 4.dp, end = 4.dp, bottom = if (compact) 2.dp else 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (label != null) {
                                androidx.compose.material3.Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = c.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            } else {
                                androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
                            }
                            // Always composed so fading the value in/out never shifts the header or track.
                            androidx.compose.material3.Text(
                                displayVal,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                color = c.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer { alpha = valueAlpha }.padding(start = 8.dp),
                            )
                        }
                    }
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (showIcon) {
                            TrackIconPill(
                                icon = icon,
                                pillSize = pillSize,
                                touchSize = touchSize,
                                container = pillBg,
                                contentTint = pillTint,
                                enabled = enabled,
                                onTap = onIconTap,
                                badge = badge,
                                badgeUnder = badgeUnder,
                            )
                            androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                        }
                        Box(Modifier.weight(1f).height((h * 0.48f).coerceIn(36.dp, 54.dp)).then(trackGesture)) {
                            Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                                drawHorizontalExpressiveTrack(
                                    shown = shown,
                                    active = activeTrack,
                                    inactive = inactiveTrack,
                                    thumbThickPx = thumbThick.dp.toPx(),
                                    meter = meter?.invoke(),
                                    onTrack = c.onSurface,
                                    clipColor = c.error,
                                )
                            }
                        }
                    }
                }
                // When no permanent header row is shown, float value at top-end without resizing or shifting the track.
                if (showValueSlot && !hasHeaderRow && !compact) {
                    androidx.compose.material3.Text(
                        displayVal,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                        color = c.onSurface,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.align(Alignment.TopEnd).graphicsLayer { alpha = valueAlpha }.padding(end = 6.dp),
                    )
                }
            }
        } else {
            // Vertical frameless track slider: fixed top slot (so value fade never resizes the track), track in middle, icon pill at bottom.
            val tight = h < 165.dp
            val pillSize = if (tight) (w * 0.38f).coerceIn(32.dp, 40.dp) else (w * 0.42f).coerceIn(36.dp, 48.dp)
            val touchSize = if (tight) pillSize else maxOf(pillSize, 48.dp)
            val valStyle = (if (tight) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium)
                .copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 6.dp, vertical = if (tight) 6.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (showValueSlot) {
                    androidx.compose.foundation.layout.Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(bottom = if (tight) 4.dp else 8.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (!alwaysShowValue && label != null && !tight) {
                                androidx.compose.material3.Text(
                                    label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    modifier = Modifier.graphicsLayer { alpha = 1f - valueAlpha },
                                )
                            }
                            androidx.compose.material3.Text(
                                displayVal,
                                style = valStyle,
                                color = c.onSurface,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.graphicsLayer { alpha = valueAlpha },
                            )
                        }
                        if (alwaysShowValue && label != null && !tight) {
                            androidx.compose.material3.Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = c.onSurfaceVariant,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth().then(trackGesture)) {
                    Canvas(Modifier.fillMaxWidth().fillMaxHeight()) {
                        drawVerticalExpressiveTrack(
                            shown = shown,
                            active = activeTrack,
                            inactive = inactiveTrack,
                            thumbThickPx = thumbThick.dp.toPx(),
                            meter = meter?.invoke(),
                            onTrack = c.onSurface,
                            clipColor = c.error,
                        )
                    }
                }
                if (showIcon) {
                    androidx.compose.foundation.layout.Spacer(Modifier.height(if (tight) 4.dp else 6.dp))
                    TrackIconPill(
                        icon = icon,
                        pillSize = pillSize,
                        touchSize = touchSize,
                        container = pillBg,
                        contentTint = pillTint,
                        enabled = enabled,
                        onTap = onIconTap,
                        badge = badge,
                        badgeUnder = badgeUnder,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackIconPill(
    icon: Glyph,
    pillSize: Dp,
    touchSize: Dp,
    container: Color,
    contentTint: Color,
    enabled: Boolean,
    onTap: (() -> Unit)?,
    badge: DrawableResource?,
    badgeUnder: Color,
) {
    val c = MaterialTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (pressed) 0.92f else 1f,
        MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "pillScale",
    )
    val tapMod = if (enabled && onTap != null) {
        Modifier.pointerInput(onTap) {
            awaitEachGesture {
                val d = awaitFirstDown()
                pressed = true
                try {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == d.id } ?: break
                        if (!ch.pressed) {
                            if (!ch.isConsumed) onTap()
                            break
                        }
                    }
                } finally {
                    pressed = false
                }
            }
        }
    } else Modifier
    val glyphSize = (pillSize * 0.55f).coerceIn(18.dp, 26.dp)
    Box(
        Modifier.size(touchSize).then(tapMod),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(pillSize)
                .graphicsLayer { scaleX = scale; scaleY = scale },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(pillSize).clip(CircleShape).background(container),
                contentAlignment = Alignment.Center,
            ) {
                Ico(icon, tint = contentTint, size = glyphSize)
            }
            if (badge != null) {
                val badgeBg = c.surfaceContainerHigh
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 4.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(badgeBg)
                        .border(2.dp, badgeUnder, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Ico(badge, tint = c.onSurface, size = 10.dp)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSegment(
    color: Color,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    tl: Float,
    tr: Float,
    br: Float,
    bl: Float,
) {
    if (right <= left || bottom <= top) return
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                left = left,
                top = top,
                right = right,
                bottom = bottom,
                topLeftCornerRadius = CornerRadius(tl),
                topRightCornerRadius = CornerRadius(tr),
                bottomRightCornerRadius = CornerRadius(br),
                bottomLeftCornerRadius = CornerRadius(bl),
            ),
        )
    }
    drawPath(path, color)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHorizontalExpressiveTrack(
    shown: Float,
    active: Color,
    inactive: Color,
    thumbThickPx: Float,
    meter: List<Float>?,
    onTrack: Color,
    clipColor: Color,
) {
    val cy = if (meter != null) size.height * 0.44f else size.height / 2f
    val trackH = (size.height * 0.38f).coerceIn(16.dp.toPx(), 22.dp.toPx())
    val thumbH = (trackH + 20.dp.toPx()).coerceAtMost(size.height - 4.dp.toPx())
    val gap = 6.dp.toPx()
    val endPad = thumbThickPx / 2f + 2.dp.toPx()
    val usable = (size.width - endPad * 2).coerceAtLeast(1f)
    val thumbX = endPad + usable * shown.coerceIn(0f, 1f)
    val outerR = trackH / 2f
    val innerR = 3.dp.toPx()
    val top = cy - trackH / 2f
    val bottom = cy + trackH / 2f

    // Active left segment (pill outer left, expressive 3 dp inner right).
    val activeEnd = (thumbX - thumbThickPx / 2f - gap).coerceAtLeast(0f)
    if (activeEnd > 2.dp.toPx()) {
        val rOut = min(outerR, activeEnd / 2f)
        val rIn = min(innerR, activeEnd / 2f)
        drawSegment(active, 0f, top, activeEnd, bottom, tl = rOut, tr = rIn, br = rIn, bl = rOut)
    }
    // Inactive right segment (expressive 3 dp inner left, pill outer right).
    val inactiveStart = (thumbX + thumbThickPx / 2f + gap).coerceAtMost(size.width)
    val inactiveW = (size.width - inactiveStart).coerceAtLeast(0f)
    if (inactiveW > 2.dp.toPx()) {
        val rOut = min(outerR, inactiveW / 2f)
        val rIn = min(innerR, inactiveW / 2f)
        drawSegment(inactive, inactiveStart, top, size.width, bottom, tl = rIn, tr = rOut, br = rOut, bl = rIn)
        // Subtle M3E end-stop indicator dot on the inactive end.
        if (inactiveW > outerR * 1.6f) {
            drawCircle(active.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = Offset(size.width - outerR, cy))
        }
    }
    // Split pill thumb.
    drawRoundRect(
        active,
        Offset(thumbX - thumbThickPx / 2f, cy - thumbH / 2f),
        Size(thumbThickPx, thumbH),
        CornerRadius(thumbThickPx / 2f),
    )
    // Optional sleek audio meter below the track.
    if (meter != null) {
        val mH = 3.dp.toPx()
        val mY = size.height - mH - 1.dp.toPx()
        val level = meter.getOrNull(0)?.coerceIn(0f, 1f) ?: 0f
        val peak = (meter.getOrNull(1) ?: level).coerceIn(level, 1f)
        val hold = (meter.getOrNull(2) ?: peak).coerceIn(0f, 1f)
        drawRoundRect(inactive, Offset(0f, mY), Size(size.width, mH), CornerRadius(mH / 2f))
        if (level > 0.005f) drawRoundRect(active, Offset(0f, mY), Size(size.width * level, mH), CornerRadius(mH / 2f))
        if (peak > level) drawRoundRect(onTrack.copy(alpha = 0.35f), Offset(size.width * level, mY), Size(size.width * (peak - level), mH), CornerRadius(mH / 2f))
        if (hold > 0.005f) {
            val tick = 2.dp.toPx()
            drawRoundRect(if (hold >= 0.999f) clipColor else onTrack, Offset((size.width * hold - tick).coerceAtLeast(0f), mY), Size(tick, mH), CornerRadius(mH / 2f))
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawVerticalExpressiveTrack(
    shown: Float,
    active: Color,
    inactive: Color,
    thumbThickPx: Float,
    meter: List<Float>?,
    onTrack: Color,
    clipColor: Color,
) {
    val cx = if (meter != null) size.width * 0.44f else size.width / 2f
    val trackW = (size.width * 0.20f).coerceIn(16.dp.toPx(), 24.dp.toPx())
    val thumbW = (size.width * 0.62f).coerceIn(trackW + 24.dp.toPx(), 92.dp.toPx()).coerceAtMost(size.width - 8.dp.toPx())
    val gap = 6.dp.toPx()
    val endPad = thumbThickPx / 2f + 2.dp.toPx()
    val usable = (size.height - endPad * 2).coerceAtLeast(1f)
    val thumbY = size.height - endPad - usable * shown.coerceIn(0f, 1f)
    val outerR = trackW / 2f
    val innerR = 3.dp.toPx()
    val left = cx - trackW / 2f
    val right = cx + trackW / 2f

    // Inactive top segment (pill top, expressive 3 dp inner bottom).
    val inactiveEnd = (thumbY - thumbThickPx / 2f - gap).coerceAtLeast(0f)
    if (inactiveEnd > 2.dp.toPx()) {
        val rOut = min(outerR, inactiveEnd / 2f)
        val rIn = min(innerR, inactiveEnd / 2f)
        drawSegment(inactive, left, 0f, right, inactiveEnd, tl = rOut, tr = rOut, br = rIn, bl = rIn)
        // Subtle M3E end-stop indicator dot on the inactive top end.
        if (inactiveEnd > outerR * 1.6f) {
            drawCircle(active.copy(alpha = 0.55f), radius = 2.dp.toPx(), center = Offset(cx, outerR))
        }
    }
    // Active bottom segment (expressive 3 dp inner top, pill bottom).
    val activeStart = (thumbY + thumbThickPx / 2f + gap).coerceAtMost(size.height)
    val activeH = (size.height - activeStart).coerceAtLeast(0f)
    if (activeH > 2.dp.toPx()) {
        val rOut = min(outerR, activeH / 2f)
        val rIn = min(innerR, activeH / 2f)
        drawSegment(active, left, activeStart, right, size.height, tl = rIn, tr = rIn, br = rOut, bl = rOut)
    }
    // Wide horizontal pill thumb.
    drawRoundRect(
        active,
        Offset(cx - thumbW / 2f, thumbY - thumbThickPx / 2f),
        Size(thumbW, thumbThickPx),
        CornerRadius(thumbThickPx / 2f),
    )
    // Optional sleek vertical meter beside the track.
    if (meter != null) {
        val mW = 3.dp.toPx()
        val mX = (cx + thumbW / 2f + 5.dp.toPx()).coerceAtMost(size.width - mW - 2.dp.toPx())
        val level = meter.getOrNull(0)?.coerceIn(0f, 1f) ?: 0f
        val peak = (meter.getOrNull(1) ?: level).coerceIn(level, 1f)
        val hold = (meter.getOrNull(2) ?: peak).coerceIn(0f, 1f)
        drawRoundRect(inactive, Offset(mX, 0f), Size(mW, size.height), CornerRadius(mW / 2f))
        if (level > 0.005f) drawRoundRect(active, Offset(mX, size.height * (1f - level)), Size(mW, size.height * level), CornerRadius(mW / 2f))
        if (peak > level) drawRoundRect(onTrack.copy(alpha = 0.35f), Offset(mX, size.height * (1f - peak)), Size(mW, size.height * (peak - level)), CornerRadius(mW / 2f))
        if (hold > 0.005f) {
            val tick = 2.dp.toPx()
            drawRoundRect(if (hold >= 0.999f) clipColor else onTrack, Offset(mX, (size.height * (1f - hold)).coerceAtMost(size.height - tick)), Size(mW, tick), CornerRadius(mW / 2f))
        }
    }
}


/** Small battery icon (status bar style), with a bolt while [plugged]. */
@Composable
fun BatteryGlyph(level: Float, plugged: Boolean, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val green = if (c.isDark) Color(0xFF6DD58C) else Color(0xFF1E8E3E)
    val fill = when {
        plugged -> green
        level <= 0.15f -> c.error
        else -> c.onSurface
    }
    val outline = c.onSurfaceVariant
    val bolt = c.onSurface
    val cut = c.background
    Canvas(modifier.size(width = 34.dp, height = 18.dp)) {
        val stroke = 1.8.dp.toPx()
        val tip = 2.6.dp.toPx()
        val body = Size(size.width - tip - stroke, size.height - stroke)
        val r = CornerRadius(body.height * 0.32f)
        drawRoundRect(outline, Offset(stroke / 2, stroke / 2), body, r, style = Stroke(stroke))
        drawRoundRect(
            outline,
            Offset(size.width - tip, size.height * 0.32f),
            Size(tip, size.height * 0.36f),
            CornerRadius(tip)
        )
        val pad = stroke * 1.9f
        drawRoundRect(
            fill, Offset(pad, pad),
            Size((body.width - 2 * pad + stroke) * level.coerceIn(0.06f, 1f), size.height - 2 * pad),
            CornerRadius(body.height * 0.18f),
        )
        if (plugged) {
            val bw = size.height * 0.62f
            val bh = size.height * 0.92f
            val ox = (body.width - bw) / 2 + stroke / 2
            val oy = (size.height - bh) / 2
            val p = Path().apply {
                moveTo(ox + bw * 0.62f, oy)
                lineTo(ox, oy + bh * 0.58f)
                lineTo(ox + bw * 0.45f, oy + bh * 0.58f)
                lineTo(ox + bw * 0.36f, oy + bh)
                lineTo(ox + bw, oy + bh * 0.4f)
                lineTo(ox + bw * 0.55f, oy + bh * 0.4f)
                close()
            }
            drawPath(p, cut, style = Stroke(stroke * 1.6f))
            drawPath(p, bolt)
        }
    }
}

/** Dynamic vertical battery icon tinted with [tint], showing live charge level and a bolt when [plugged]. */
@Composable
fun DynamicBatteryIcon(level: Float, plugged: Boolean, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(
        modifier
            .size(width = size * 0.64f, height = size)
            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen },
    ) {
        val stroke = (this.size.width * 0.12f).coerceAtLeast(1.6.dp.toPx())
        val capH = this.size.height * 0.10f
        val capW = this.size.width * 0.44f
        val bodyTop = capH + stroke * 0.5f
        val bodyH = this.size.height - bodyTop - stroke * 0.5f
        val bodyW = this.size.width - stroke
        val r = CornerRadius(this.size.width * 0.22f)

        // Terminal cap
        drawRoundRect(
            tint,
            Offset((this.size.width - capW) / 2f, 0f),
            Size(capW, capH + stroke * 0.4f),
            CornerRadius(capW * 0.35f),
        )
        // Battery outline
        drawRoundRect(
            tint,
            Offset(stroke / 2f, bodyTop),
            Size(bodyW, bodyH),
            r,
            style = Stroke(stroke),
        )
        // Proportional fill from bottom up
        val pad = stroke * 1.35f
        val innerW = (bodyW - pad * 2f + stroke).coerceAtLeast(0f)
        val innerH = (bodyH - pad * 2f + stroke).coerceAtLeast(0f)
        val fillH = innerH * level.coerceIn(0.05f, 1f)
        drawRoundRect(
            tint,
            Offset(pad, bodyTop + bodyH - pad + stroke * 0.5f - fillH),
            Size(innerW, fillH),
            CornerRadius(innerW * 0.18f),
        )
        if (plugged) {
            val bw = bodyW * 0.58f
            val bh = bodyH * 0.62f
            val ox = (this.size.width - bw) / 2f
            val oy = bodyTop + (bodyH - bh) / 2f
            val p = Path().apply {
                moveTo(ox + bw * 0.60f, oy)
                lineTo(ox, oy + bh * 0.56f)
                lineTo(ox + bw * 0.46f, oy + bh * 0.56f)
                lineTo(ox + bw * 0.38f, oy + bh)
                lineTo(ox + bw, oy + bh * 0.42f)
                lineTo(ox + bw * 0.54f, oy + bh * 0.42f)
                close()
            }
            drawPath(p, Color.Black, style = Stroke(stroke * 1.8f), blendMode = androidx.compose.ui.graphics.BlendMode.Clear)
            drawPath(p, tint)
        }
    }
}

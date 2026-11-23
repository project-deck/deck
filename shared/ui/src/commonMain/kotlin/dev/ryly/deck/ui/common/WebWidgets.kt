package dev.ryly.deck.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.AUTO_COLOR
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_image
import dev.ryly.deck.web.ViewState
import dev.ryly.deck.web.colorKey
import dev.ryly.deck.web.configuredAction
import dev.ryly.deck.web.formatNumber
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.round

// Web widgets and pictures (docs/widgets.md). A web widget is drawn by the same primitives as the
// built-in ones: its endpoint's ViewState is folded into the Widget (under the user's own styling)
// and into WidgetLive (data), so buttons, toggles, sliders and text need nothing of their own.

/**
 * [w] as it should look with its endpoint's state [v]: the user's label, icon, color, tone and
 * fill direction win; the endpoint fills in what the user left unset. A timer replaces the label.
 */
fun Widget.withView(v: ViewState?, now: Long): Widget {
    if (!type.web) return this
    var o = opts
    if (glyph == null) (v?.icon?.takeIf { it in GLYPHS } ?: o["defIcon"]?.takeIf { it in GLYPHS })?.let { o = o + ("glyph" to it) }
    if (o["tone"] == null) when (v?.style?.lowercase()) {
        "bright" -> o = o + ("tone" to "bright")
        "flat" -> o = o + ("tone" to "flat")
    }
    if (o["dir"] == null) v?.fill?.lowercase()?.takeIf { it in FILL_DIRS }?.let { o = o + ("dir" to it) }
    val timer = timerText(v, now)
    return copy(
        color = color.ifEmpty { colorKey(v?.color) ?: "primary" },
        label = timer ?: label.ifBlank { v?.label.orEmpty() },
        opts = o,
    )
}

private val FILL_DIRS = setOf("up", "down", "left", "right")

/** The label for a countdown (`until`) or count-up (`since`), or null without one. */
fun timerText(v: ViewState?, now: Long): String? {
    v ?: return null
    v.until?.let { return formatDuration(((it - now).coerceAtLeast(0) + 999) / 1000 * 1000) }
    v.since?.let { return formatDuration(now - it) }
    return null
}

/**
 * The time for [v]'s timer, ticking once a second while it has one (and stopping once a countdown
 * is done); 0 without a timer, so nothing recomposes.
 */
@Composable
fun rememberTimerNow(v: ViewState?): Long {
    val until = v?.until
    val since = v?.since
    if (until == null && since == null) return 0L
    val now by produceState(nowMs(), until, since) {
        while (true) {
            value = nowMs()
            if (since == null && until != null && value >= until) break
            delay(1000 - value % 1000 + 5)
        }
    }
    return now
}

/** Slider and progress range: the endpoint's, else the widget's opts, else 0..100. */
private fun range(w: Widget, v: ViewState?): Pair<Double, Double> {
    val min = v?.min ?: w.opt("min")?.toDoubleOrNull() ?: 0.0
    val max = v?.max ?: w.opt("max")?.toDoubleOrNull() ?: 100.0
    return min to if (max == min) min + 1 else max
}

/** A 0..1 position as the value it stands for, snapped to the step. */
fun webValue(w: Widget, v: ViewState?, fraction: Float): Double {
    val (min, max) = range(w, v)
    val raw = min + fraction.coerceIn(0f, 1f) * (max - min)
    val step = v?.step ?: w.opt("step")?.toDoubleOrNull()
    return if (step != null && step > 0) round((raw - min) / step) * step + min else raw
}

/** The data side of a web widget's state, for the shared drawing. */
fun webLive(w: Widget, v: ViewState?, online: Boolean = true, failedAt: Long? = null): WidgetLive {
    val (min, max) = range(w, v)
    val value = v?.value ?: min
    val unit = v?.unit ?: w.opt("unit").orEmpty()
    return WidgetLive(
        level = ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f),
        on = v?.on == true,
        format = { f -> formatNumber(webValue(w, v, f)) + unit },
        online = online && v?.enabled != false,
        failedAt = failedAt,
        view = v,
    )
}

/** Progress widgets react to taps when they have somewhere to send them. */
private fun Widget.seekable(v: ViewState?) = v?.onValue != null || configuredAction("value") != null
private fun Widget.pressable(v: ViewState?) = v?.onPress != null || configuredAction("press") != null

/**
 * A fill bar with its value in the middle (like Battery, which it generalizes). Tapping seeks when
 * there's a value action (the tap's position along the fill), else presses when there's a press
 * action, else nothing (long press still edits, through the grid).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProgressWidget(env: WidgetEnv, live: WidgetLive, w: Widget, colors: AccentColors, enabled: Boolean, edit: () -> Unit) {
    val level by animateFloatAsState(live.level, tween(300), label = "lvl")
    val c = MaterialTheme.colorScheme
    val dir = w.opt("dir") ?: "right"
    val v = live.view
    val seek = w.seekable(v)
    val press = !seek && w.pressable(v)
    var down by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val tap = Modifier
        .pointerInput(Unit) {
            // Only watches where the finger went down; the click below does the rest.
            awaitEachGesture { box = size; down = awaitFirstDown(requireUnconsumed = false).position }
        }
        .combinedClickable(
            enabled = enabled, interactionSource = interaction, indication = null, onLongClick = edit,
            onClick = {
                if (seek) {
                    val f = when (dir) {
                        "left" -> 1f - down.x / box.width
                        "up" -> 1f - down.y / box.height
                        "down" -> down.y / box.height
                        else -> down.x / box.width
                    }
                    env.act(w, WidgetAction.Level(f.coerceIn(0f, 1f)))
                } else {
                    env.act(w, WidgetAction.Press)
                }
            },
        )
    BoxWithConstraints(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(c.surfaceContainerHigh).then(if (seek || press) tap else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        // The graph look draws the value over time instead of the fill.
        val graph = live.graph?.takeIf { w.opt("look") == "graph" }
        val paceColor = c.onSurface.copy(alpha = 0.35f)
        val paceOnFillColor = colors.onFill.copy(alpha = 0.45f)
        Canvas(Modifier.fillMaxSize()) {
            if (graph != null) drawGraph(graph, colors.fill, paceColor, paceOnFillColor) else {
                drawBatteryFill(level, dir, false, colors.fill)
                // Where the value should be by now (a usage limit's even pace), on sideways bars.
                live.graph?.paceNow?.takeIf { dir == "right" || dir == "left" }?.let { f ->
                    val x = (if (dir == "left") 1f - f else f) * size.width
                    val covered = if (dir == "left") f > 1f - level else f < level
                    drawLine(
                        (if (covered) colors.onFill else c.onSurface).copy(alpha = 0.7f),
                        Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), strokeWidth = 2.dp.toPx(),
                        cap = androidx.compose.ui.graphics.StrokeCap.Round,
                    )
                }
            }
        }
        val d = LocalDensity.current
        val label = w.label.ifBlank { live.label.orEmpty() }.takeIf { w.showLabel && it.isNotBlank() }
        val caption = live.caption
        val extras = (if (w.showIcon) 1 else 0) + (if (label != null) 1 else 0) + (if (caption != null) 1 else 0)
        val textSize = with(d) { min(maxHeight.toPx() * (0.36f - 0.07f * extras).coerceAtLeast(0.18f), maxWidth.toPx() * 0.22f).toSp() }
        val iconSize = (min(maxWidth.value, maxHeight.value) * if (live.hasValue) 0.22f else 0.28f).dp.coerceIn(20.dp, 48.dp)
        val unit = v?.unit ?: w.opt("unit").orEmpty()
        @Composable
        fun OverlayContent(fg: Color, modifier: Modifier = Modifier) {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (w.showIcon) Ico(w.iconOr(live.icon ?: defaultGlyph(w)), tint = fg, size = iconSize)
                    if (live.hasValue) {
                        Text(
                            buildAnnotatedString {
                                append(formatNumber(webValue(w, v, live.level)))
                                if (unit.isNotEmpty()) withStyle(SpanStyle(fontSize = textSize * 0.5f)) { append(unit) }
                            },
                            fontSize = textSize, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1,
                        )
                    } else if (!w.showIcon && label == null) {
                        Text("—", fontSize = textSize, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                    }
                    if (label != null) {
                        Text(
                            label, style = MaterialTheme.typography.labelLarge, color = fg,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 12.dp).padding(top = if (!live.hasValue && w.showIcon) 6.dp else 0.dp),
                        )
                    }
                    if (caption != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                            live.captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = 14.dp) }
                            Text(
                                caption, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.7f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp),
                            )
                        }
                    }
                }
            }
        }
        // Drawn twice: in the track's content color, then in the fill's, clipped to the filled
        // region (bar or graph area), so text and icons invert cleanly right along the edge.
        OverlayContent(c.onSurface)
        if (graph != null) {
            OverlayContent(
                colors.onFill,
                Modifier.drawWithContent {
                    graphAreaPath(graph, size)?.let { area ->
                        clipPath(area) { this@drawWithContent.drawContent() }
                    }
                },
            )
        } else if (level > 0f) {
            OverlayContent(
                colors.onFill,
                Modifier.drawWithContent {
                    when (dir) {
                        "up" -> clipRect(top = size.height * (1f - level)) { this@drawWithContent.drawContent() }
                        "down" -> clipRect(bottom = size.height * level) { this@drawWithContent.drawContent() }
                        "left" -> clipRect(left = size.width * (1f - level)) { this@drawWithContent.drawContent() }
                        else -> clipRect(right = size.width * level) { this@drawWithContent.drawContent() }
                    }
                },
            )
        }
    }
}

/** How a picture fills its widget: opts["fit"] = cover (default, cropped), contain or fill (stretched). */
fun pictureScale(w: Widget): ContentScale = when (w.opt("fit")) {
    "contain" -> ContentScale.Fit
    "fill" -> ContentScale.FillBounds
    else -> ContentScale.Crop
}

/** An image filling the widget; a faint placeholder until there is one. */
@Composable
internal fun PictureWidget(live: WidgetLive, w: Widget) {
    val img: ImageBitmap? = live.image
    val c = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).then(if (img == null) Modifier.background(c.surfaceContainerHigh) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (img != null) {
            Image(img, w.label.ifBlank { null }, Modifier.fillMaxSize(), contentScale = pictureScale(w))
        } else {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val side = min(maxWidth.value, maxHeight.value)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(Res.drawable.ic_g_image, tint = c.onSurfaceVariant.copy(alpha = 0.5f), size = (side * 0.3f).dp)
                    live.previewLabel?.let { PreviewLabel(it, c.onSurfaceVariant, Modifier.padding(top = 6.dp)) }
                }
            }
        }
    }
}

/** Web widgets that haven't been given a color of their own. */
val Widget.autoColor get() = type.web && color == AUTO_COLOR

/** Web widgets that are just a button (no state endpoint). */
val Widget.isPlainWebButton get() = type == WidgetType.WEB_BUTTON && opt("url").isNullOrBlank()

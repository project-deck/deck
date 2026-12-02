package dev.ryly.deck.ui.common

import androidx.compose.animation.Crossfade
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
import dev.ryly.deck.data.Series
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

// Widgets drawn from a ViewState: web widgets, Home Assistant, AI usage and OBS. The state is
// folded into the Widget (looks, under the user's own styling) and into WidgetLive (data) by the
// functions here, so every source gets every feature, and buttons, toggles, sliders and text need
// nothing of their own.

/**
 * [w] as it should look with its source's state [v]: the user's label, color, tone, fill direction
 * and look win; a web widget's endpoint fills in what the user left unset. Times in the label
 * ({until:time}) are filled in, and a web widget's timer replaces its label when no text uses it.
 */
fun Widget.withView(v: ViewState?, now: Long, h24: Boolean): Widget {
    var o = opts
    var out = this
    if (type.web) {
        if (o["tone"] == null) when (v?.style?.lowercase()) {
            "bright" -> o = o + ("tone" to "bright")
            "flat" -> o = o + ("tone" to "flat")
        }
        if (o["dir"] == null) v?.fill?.lowercase()?.takeIf { it in FILL_DIRS }?.let { o = o + ("dir" to it) }
        if (o["look"] == null) v?.look?.lowercase()?.takeIf { it == "graph" }?.let { o = o + ("look" to it) }
        val timer = if (usesTimes(label, v?.label, v?.caption)) null else timerText(v, now)
        out = copy(color = color.ifEmpty { colorKey(v?.color) ?: "primary" }, label = timer ?: label.ifBlank { v?.label.orEmpty() }, opts = o)
    }
    return if (v != null && TIME_TOKEN.containsMatchIn(out.label)) out.copy(label = expandTimes(out.label, v, now, h24)) else out
}

/** [this] with times in its label and caption filled in for [now]. */
fun WidgetLive.withTimes(now: Long, h24: Boolean): WidgetLive {
    val v = view ?: return this
    fun ex(s: String?) = if (s != null && TIME_TOKEN.containsMatchIn(s)) expandTimes(s, v, now, h24) else s
    return copy(label = ex(label), caption = ex(caption), graph = graph?.let { if (now > it.now) it.copy(now = now) else it })
}

private val FILL_DIRS = setOf("up", "down", "left", "right")

// Times in text: {until} and {since} tick as "m:ss", {until:short} is "2h 13m", {until:time} "3:47 PM".
private val TIME_TOKEN = Regex("""\{(until|since)(?::(time|short))?\}""")
private val TICKING_TOKEN = Regex("""\{(until|since)\}""")

private fun usesTimes(vararg texts: String?) = texts.any { it != null && TIME_TOKEN.containsMatchIn(it) }

private fun expandTimes(text: String, v: ViewState, now: Long, h24: Boolean): String = TIME_TOKEN.replace(text) { m ->
    val until = m.groupValues[1] == "until"
    val t = (if (until) v.until else v.since) ?: return@replace "—"
    when (m.groupValues[2]) {
        "time" -> clockTime(t, now, h24)
        "short" -> formatLeft(if (until) t - now else now - t)
        else -> if (until) formatDuration(((t - now).coerceAtLeast(0) + 999) / 1000 * 1000) else formatDuration(now - t)
    }
}

/** The label for a countdown (`until`) or count-up (`since`), or null without one. */
fun timerText(v: ViewState?, now: Long): String? {
    v ?: return null
    v.until?.let { return formatDuration(((it - now).coerceAtLeast(0) + 999) / 1000 * 1000) }
    v.since?.let { return formatDuration(now - it) }
    return null
}

/** Local clock time: "3:47 PM" or "15:47", with the weekday when it isn't today ("Tue 3:47 PM"). */
expect fun clockTime(ms: Long, now: Long, h24: Boolean): String

/**
 * The time [w]'s text and graph are drawn for: ticking each second while a timer shows, each
 * minute while only coarse times ({until:short}, {until:time}) or a graph do, and 0 (nothing
 * recomposes) otherwise. A countdown stops ticking when it's done.
 */
@Composable
fun rememberViewNow(w: Widget, live: WidgetLive): Long {
    val v = live.view ?: return 0L
    val texts = listOf(w.label, live.label, live.caption)
    val seconds = (v.until != null || v.since != null) &&
        (texts.any { it != null && TICKING_TOKEN.containsMatchIn(it) } || (w.type.web && !usesTimes(*texts.toTypedArray())))
    val minutes = live.graph != null || usesTimes(*texts.toTypedArray())
    if (!seconds && !minutes) return 0L
    val until = v.until
    val since = v.since
    val now by produceState(nowMs(), until, since, seconds, minutes) {
        // Ticks just after each second (or minute) of the timer itself, not of the clock, so none is skipped.
        val origin = since ?: until ?: 0L
        val step = if (seconds) 1000L else 60_000L
        while (true) {
            value = nowMs()
            if (seconds && !minutes && since == null && until != null && value >= until) break
            delay(step - (value - origin).mod(step) + 5)
        }
    }
    return now
}

/** Slider and progress range: the source's, else the widget's opts, else 0..100. */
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

/** A value as the widget writes it: with its unit, or as a duration ("1:23") for format "duration". */
fun formatValue(w: Widget, v: ViewState?, value: Double): String =
    if (v?.format == "duration") formatDuration((value * 1000).toLong()) else formatNumber(value) + (v?.unit ?: w.opt("unit").orEmpty())

/**
 * The data side of a widget with a ViewState, for the shared drawing: every field a source can send
 * becomes what the built-in widgets use. [problem]: its last answer had problems.
 */
fun viewLive(w: Widget, v: ViewState?, online: Boolean = true, failedAt: Long? = null, problem: Boolean = false, now: Long = nowMs()): WidgetLive {
    val (min, max) = range(w, v)
    val value = v?.value ?: min
    fun fraction(x: Double) = ((x - min) / (max - min)).toFloat().coerceIn(0f, 1f)
    val fallback = w.type.iconRes
    return WidgetLive(
        level = fraction(value),
        on = v?.on == true,
        muted = v?.muted == true,
        format = { f -> formatValue(w, v, webValue(w, v, f)) },
        label = v?.label,
        caption = v?.caption,
        captionIcon = glyphOf(v?.captionIcon, null),
        icon = glyphOf(if (v?.on == false && v.iconOff != null) v.iconOff else v?.icon, fallback),
        marker = v?.marker?.let(::fraction),
        meter = v?.meter?.takeIf { it.isNotEmpty() }?.map { it.toFloat() }?.let { m -> { m } },
        graph = v?.let { graphOf(it, min, max, now) },
        hasValue = v?.value != null,
        online = online && v?.enabled != false,
        failedAt = failedAt,
        problem = problem,
        view = v,
    )
}

/** Kept for the callers that predate [viewLive]. */
fun webLive(w: Widget, v: ViewState?, online: Boolean = true, failedAt: Long? = null, problem: Boolean = false): WidgetLive =
    viewLive(w, v, online, failedAt, problem)

/**
 * [v]'s history as a graph: over its span, ending at its `until` (a limit that resets) or now; else
 * from the first sample to now. Null without a history (or with an empty one and no span).
 */
private fun graphOf(v: ViewState, min: Double, max: Double, now: Long): GraphData? {
    val h = v.history?.filter { it.size == 2 } ?: return null
    val series = Series(h.map { it[0].toLong() }, h.map { it[1].toFloat() })
    val span = v.span?.takeIf { it > 0 }
    if (series.isEmpty() && span == null) return null
    val to = v.until?.takeIf { span != null } ?: now
    val from = if (span != null) to - span else series.t.first()
    return GraphData(
        series = series, from = from, to = to, now = now, min = min.toFloat(), max = max.toFloat(),
        pace = v.pace?.takeIf { it.size == 2 }?.let { it[0].toFloat() to it[1].toFloat() },
    )
}

/** Progress widgets react to taps when they have somewhere to send them. */
private fun Widget.seekable(v: ViewState?) = v?.onValue != null || configuredAction("value") != null
private fun Widget.pressable(v: ViewState?) = v?.onPress != null || configuredAction("press") != null

/** Web buttons with a release action act while held (press on the way down, release on the way up). */
fun Widget.holds(v: ViewState?) = (type == WidgetType.WEB_BUTTON || type == WidgetType.WEB_DRAWING) && (v?.onRelease != null || configuredAction("release") != null)

/** Web sliders whose icon does something of its own (mute). */
fun Widget.iconTappable(v: ViewState?) = type == WidgetType.WEB_SLIDER && (v?.onIconPress != null || configuredAction("icon") != null)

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
            if (graph != null) {
                drawGraph(graph, colors.fill, paceColor, paceOnFillColor)
                // A marker (a target) is a line across the graph at its value.
                live.marker?.let { f ->
                    val y = graphY(f, size.height)
                    drawLine(paceColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
                }
            } else {
                drawBatteryFill(level, dir, false, colors.fill)
                // A marker: the source's (a target), else where the value should be by now (a usage limit's even pace).
                (live.marker ?: live.graph?.paceNow)?.let { f ->
                    // Bars grow from their start edge, so the line is covered below the level.
                    val color = (if (f < level) colors.onFill else c.onSurface).copy(alpha = 0.7f)
                    val cap = androidx.compose.ui.graphics.StrokeCap.Round
                    val stroke = 2.dp.toPx()
                    when (dir) {
                        "up", "down" -> {
                            val y = (if (dir == "up") 1f - f else f) * size.height
                            drawLine(color, Offset(size.width * 0.25f, y), Offset(size.width * 0.75f, y), strokeWidth = stroke, cap = cap)
                        }
                        else -> {
                            val x = (if (dir == "left") 1f - f else f) * size.width
                            drawLine(color, Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), strokeWidth = stroke, cap = cap)
                        }
                    }
                }
            }
        }
        val d = LocalDensity.current
        val label = w.label.ifBlank { live.label.orEmpty() }.takeIf { w.showLabel && it.isNotBlank() }
        val caption = live.caption
        val extras = (if (w.showIcon) 1 else 0) + (if (label != null) 1 else 0) + (if (caption != null) 1 else 0)
        val textSize = with(d) { min(maxHeight.toPx() * (0.36f - 0.07f * extras).coerceAtLeast(0.18f), maxWidth.toPx() * 0.22f).toSp() }
        val iconSize = (min(maxWidth.value, maxHeight.value) * if (live.hasValue) 0.22f else 0.28f).dp.coerceIn(20.dp, 48.dp)
        val duration = v?.format == "duration"
        val unit = if (duration) "" else v?.unit ?: w.opt("unit").orEmpty()
        @Composable
        fun OverlayContent(fg: Color, modifier: Modifier = Modifier) {
            Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (w.showIcon) Ico(w.iconOr(live.icon ?: defaultGlyph(w)), tint = fg, size = iconSize)
                    if (live.hasValue) {
                        Text(
                            buildAnnotatedString {
                                append(if (duration) formatValue(w, v, webValue(w, v, live.level)) else formatNumber(webValue(w, v, live.level)))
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

/** An image filling the widget; a faint placeholder until there is one, and the image fades in over it. */
@Composable
internal fun PictureWidget(live: WidgetLive, w: Widget) {
    val c = MaterialTheme.colorScheme
    Crossfade(
        live.image, Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)), MaterialTheme.motionScheme.fastEffectsSpec(), label = "picture",
    ) { img: ImageBitmap? ->
        if (img != null) {
            Image(img, w.label.ifBlank { null }, Modifier.fillMaxSize(), contentScale = pictureScale(w))
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().background(c.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                val side = min(maxWidth.value, maxHeight.value)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(Res.drawable.ic_g_image, tint = c.onSurfaceVariant.copy(alpha = 0.5f), size = (side * 0.3f).dp)
                    live.previewLabel?.let { PreviewLabel(it, c.onSurfaceVariant, Modifier.padding(top = 6.dp)) }
                }
            }
        }
    }
}

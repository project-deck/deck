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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.FillDir
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.PictureFit
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.ValueFormat
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.effectiveFillDir
import dev.ryly.deck.data.effectiveStyle
import dev.ryly.deck.data.formatDurationMs
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_image
import dev.ryly.deck.web.formatNumber
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

// Time template expansion, unified Meter (Fill, Bar, Ring, Arc, Graph), and Picture widgets (v2).

private val TIME_TOKEN = Regex("""\{(until|since)(?::(time|short))?\}""")
private val TICKING_TOKEN = Regex("""\{(until|since)\}""")

private fun usesTimes(vararg texts: String?) = texts.any { it != null && TIME_TOKEN.containsMatchIn(it) }

/** Local clock time: "3:47 PM" or "15:47", with the weekday when it isn't today ("Tue 3:47 PM"). */
expect fun clockTime(ms: Long, now: Long, h24: Boolean): String

fun expandTimeTokens(text: String, until: Long?, since: Long?, now: Long, h24: Boolean): String =
    TIME_TOKEN.replace(text) { m ->
        val isUntil = m.groupValues[1] == "until"
        val t = (if (isUntil) until else since) ?: return@replace "—"
        when (m.groupValues[2]) {
            "time" -> clockTime(t, now, h24)
            "short" -> formatLeft(if (isUntil) t - now else now - t)
            else -> if (isUntil) formatDurationMs(((t - now).coerceAtLeast(0) + 999) / 1000 * 1000) else formatDurationMs(now - t)
        }
    }

fun timerTextFor(until: Long?, since: Long?, now: Long): String? = when {
    until != null -> formatDurationMs(((until - now).coerceAtLeast(0) + 999) / 1000 * 1000)
    since != null -> formatDurationMs(now - since)
    else -> null
}

/** Expands time tokens in [LiveState] for [now] and 24-hour clock [h24]. */
fun LiveState.withTimes(now: Long, h24: Boolean): LiveState {
    if (now == 0L) return this
    fun ex(s: String?) = if (s != null && TIME_TOKEN.containsMatchIn(s)) expandTimeTokens(s, until, since, now, h24) else s
    val nextSeries = if (series.any { it.caption?.let { c -> TIME_TOKEN.containsMatchIn(c) } == true }) {
        series.map { item ->
            val cap = item.caption
            if (cap != null && TIME_TOKEN.containsMatchIn(cap)) {
                item.copy(caption = expandTimeTokens(cap, item.until ?: until, since, now, h24))
            } else item
        }
    } else series
    return copy(
        label = ex(label),
        caption = ex(caption),
        valueText = ex(valueText),
        series = nextSeries,
    )
}

/** Ticks every second while a timer shows, every minute for coarse times or graphs, else 0L. */
@Composable
fun rememberLiveNow(userLabel: String, live: LiveState, isWebSource: Boolean): Long {
    val seriesCaptions = live.series.mapNotNull { it.caption }
    val texts = listOf(userLabel, live.label, live.caption, live.valueText) + seriesCaptions
    val seconds = (live.until != null || live.since != null) &&
        (texts.any { it != null && TICKING_TOKEN.containsMatchIn(it) } || (isWebSource && !usesTimes(*texts.toTypedArray())))
    val minutes = live.history != null || usesTimes(*texts.toTypedArray()) ||
        live.series.any { it.history != null || it.until != null }
    if (!seconds && !minutes) return 0L
    val until = live.until
    val since = live.since
    val now by produceState(nowMs(), until, since, seconds, minutes) {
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

/** Converts a [LiveState]'s history into [GraphData] for [drawGraph]. */
fun LiveState.toGraphData(now: Long, showPace: Boolean = true): GraphData? {
    val s = history ?: return null
    val span = spanMs?.takeIf { it > 0 }
    if (s.isEmpty() && span == null) return null
    val ts = if (now > 0L) now else nowMs()
    val to = until?.takeIf { span != null } ?: ts
    val from = if (span != null) to - span else s.t.first()
    return GraphData(
        series = s,
        from = from,
        to = to,
        now = ts,
        min = min.toFloat(),
        max = max.toFloat(),
        pace = if (showPace) pace else null,
    )
}

/**
 * Unified single-source meter widget (`Visual.Meter`) for Battery, AI usage, HA meter, and Web progress.
 * Supports 5 styles ([ProgressLook]): Fill (dir + wave), Bar, Ring, Arc, and Graph.
 * Bar, Ring, and Arc sit inside a card respecting widget Tone (Bright, Dim, Flat).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MeterWidget(
    env: WidgetEnv,
    w: Widget,
    meter: Visual.Meter,
    live: LiveState,
    colors: AccentColors,
    effectiveTone: Tone,
    now: Long,
    enabled: Boolean,
    edit: () -> Unit,
) {
    // Web endpoints that return ViewState.series render cleanly through StackMetersView.
    if (live.series.isNotEmpty()) {
        StackMetersView(
            env = env,
            w = w,
            items = emptyList(),
            style = if (meter.effectiveStyle(live.progressLook) == ProgressLook.GRAPH) dev.ryly.deck.data.MetersStyle.GRAPH else dev.ryly.deck.data.MetersStyle.BARS,
            showPace = meter.showPace,
            colors = colors,
            effectiveTone = effectiveTone,
            enabled = enabled,
            edit = edit,
            overrideSeries = live.series,
        )
        return
    }

    val deckSrc = meter.source as? Source.Deck
    val isBattery = deckSrc?.what == DeckControl.BATTERY
    val rawLevel = if (isBattery) (live.battery / 100f).coerceIn(0f, 1f) else live.level.coerceIn(0f, 1f)
    val level by animateFloatAsState(rawLevel, tween(300), label = "lvl")
    val c = MaterialTheme.colorScheme
    val lowBattery = isBattery && live.battery <= 15 && !live.plugged
    val look = meter.effectiveStyle(live.progressLook)
    val activeColors = if (lowBattery) {
        val errBase = AccentColors(c.errorContainer, c.onErrorContainer, c.error, c.onError)
        applyTone(errBase, effectiveTone, look.framed)
    } else colors
    val dir = meter.effectiveFillDir(live.fillDir).key
    val wave = meter.wave
    val graph = if (look == ProgressLook.GRAPH) live.toGraphData(now, meter.showPace) else null
    val marker = if (meter.showPace) (live.marker ?: graph?.paceNow) else null
    val seek = live.seekable
    val press = !seek && meter.source is Source.Web
    var down by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val interaction = remember { MutableInteractionSource() }
    val tap = Modifier
        .pointerInput(Unit) {
            awaitEachGesture { box = size; down = awaitFirstDown(requireUnconsumed = false).position }
        }
        .combinedClickable(
            enabled = enabled,
            interactionSource = interaction,
            indication = null,
            onLongClick = edit,
            onClick = {
                if (seek) {
                    val f = when {
                        look == ProgressLook.BAR -> down.x / box.width.coerceAtLeast(1)
                        dir == "left" -> 1f - down.x / box.width.coerceAtLeast(1)
                        dir == "up" -> 1f - down.y / box.height.coerceAtLeast(1)
                        dir == "down" -> down.y / box.height.coerceAtLeast(1)
                        else -> down.x / box.width.coerceAtLeast(1)
                    }
                    env.act(w.id, meter.source, SourceAction.SetLevel(f.coerceIn(0f, 1f)))
                } else {
                    env.act(w.id, meter.source, SourceAction.Press)
                }
            },
        )

    val label = w.look.label.ifBlank { live.label ?: if (isBattery) meter.source.defaultTitle() else "" }
        .takeIf { w.look.showLabel && it.isNotBlank() }
    val caption = live.caption
    val captionIcon = glyphOf(live.captionIcon, null)
    val isDuration = live.valueFormat == ValueFormat.DURATION
    val unit = when {
        isBattery -> "%"
        isDuration -> ""
        else -> live.unit.orEmpty()
    }
    val valueString = when {
        isBattery -> "${live.battery}"
        !live.hasValue -> "—"
        isDuration -> formatDurationMs(((live.value ?: live.denormalize(live.level)) * 1000.0).toLong())
        else -> formatNumber(live.value ?: live.denormalize(live.level))
    }

    @Composable
    fun ValueText(size: TextUnit, fg: Color, modifier: Modifier = Modifier) {
        Text(
            buildAnnotatedString {
                append(valueString)
                if ((live.hasValue || isBattery) && unit.isNotEmpty()) {
                    withStyle(SpanStyle(fontSize = size * 0.5f)) { append(unit) }
                }
            },
            fontSize = size,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
            modifier = modifier,
        )
    }

    @Composable
    fun MeterIcon(fg: Color, size: Dp) {
        val mod = if (enabled && live.hasIconAction) {
            Modifier.clip(CircleShape).combinedClickable(
                enabled = true,
                onLongClick = edit,
                onClick = { env.act(w.id, meter.source, SourceAction.IconTap) },
            )
        } else Modifier
        Box(mod, contentAlignment = Alignment.Center) {
            if (isBattery && w.look.glyph == null) {
                DynamicBatteryIcon(rawLevel, live.plugged, fg, size)
            } else {
                val resolved = w.iconOr(sourceGlyph(meter.source, live.icon))
                Ico(resolved, tint = fg, size = size)
            }
        }
    }

    val tapMod = if (seek || press) tap else Modifier
    when (look) {
        ProgressLook.BAR -> {
            val isBright = effectiveTone == Tone.BRIGHT
            val isFlat = effectiveTone == Tone.FLAT
            val cardBg = activeColors.container
            val fg = if (isFlat) c.onSurface else activeColors.onContainer
            val accent = if (isBright) activeColors.onFill else activeColors.fill
            val trackBg = when {
                isBright -> activeColors.onFill.copy(alpha = 0.22f)
                isFlat -> c.surfaceContainerHighest
                else -> activeColors.onContainer.copy(alpha = 0.16f)
            }
            val markerColor = if (isBright) activeColors.fill else fg
            BoxWithConstraints(
                Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(cardBg).then(tapMod),
                contentAlignment = Alignment.Center,
            ) {
                val compact = maxWidth < 170.dp
                val short = maxHeight < 115.dp
                val ultraShort = maxHeight < 78.dp
                val hPad = if (compact) 14.dp else 18.dp
                val vPad = if (short) 9.dp else hPad
                val inlineCaption = ultraShort && !compact && caption != null
                val d = LocalDensity.current
                val valSize = with(d) {
                    val hMul = if (short) 0.21f else if (compact) 0.22f else 0.26f
                    val wMul = if (compact) 0.20f else 0.15f
                    val maxPx = if (short) 20.dp.toPx() else 34.dp.toPx()
                    min(maxHeight.toPx() * hMul, maxWidth.toPx() * wMul).coerceIn(13.dp.toPx(), maxPx).toSp()
                }
                val iconSize = (min(maxWidth.value, maxHeight.value) * (if (short) 0.20f else 0.18f)).dp.coerceIn(16.dp, if (short) 22.dp else 28.dp)
                val barH = if (short) 8.dp else (maxHeight * 0.12f).coerceIn(10.dp, 16.dp)
                Column(Modifier.fillMaxSize().padding(horizontal = hPad, vertical = vPad), verticalArrangement = Arrangement.Center) {
                    if (compact) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (w.look.showIcon) {
                                MeterIcon(accent, iconSize)
                                Spacer(Modifier.width(6.dp))
                            }
                            ValueText(valSize, fg)
                        }
                        if (label != null) {
                            Text(
                                label, style = if (short) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.8f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            if (w.look.showIcon) {
                                MeterIcon(accent, iconSize)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (label != null) {
                                Text(
                                    label, style = if (short) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium, color = fg,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                                )
                                Spacer(Modifier.width(8.dp))
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            if (inlineCaption) {
                                captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = 12.dp) }
                                Text(
                                    caption, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(start = if (captionIcon != null) 3.dp else 0.dp, end = 8.dp),
                                )
                            }
                            ValueText(valSize, fg)
                        }
                    }
                    Spacer(Modifier.height(if (short) 5.dp else if (compact) 8.dp else 10.dp))
                    Canvas(Modifier.fillMaxWidth().height(barH)) {
                        val r = CornerRadius(size.height / 2f)
                        drawRoundRect(trackBg, Offset.Zero, size, r)
                        val fillW = (size.width * level).coerceAtLeast(if (level > 0.005f) size.height else 0f).coerceAtMost(size.width)
                        if (fillW > 0f) drawRoundRect(accent, Offset.Zero, Size(fillW, size.height), r)
                        marker?.let { f ->
                            val mx = size.width * f.coerceIn(0f, 1f)
                            val mc = (if (f < level && !isBright) activeColors.onFill else markerColor).copy(alpha = 0.8f)
                            drawLine(mc, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        }
                    }
                    if (caption != null && !inlineCaption) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = if (short) 4.dp else 6.dp)) {
                            captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = if (short) 12.dp else 14.dp) }
                            Text(
                                caption, style = if (short) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.7f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (captionIcon != null) 4.dp else 0.dp),
                            )
                        }
                    }
                }
            }
        }

        ProgressLook.RING, ProgressLook.ARC -> {
            val isArc = look == ProgressLook.ARC
            val isBright = effectiveTone == Tone.BRIGHT
            val isFlat = effectiveTone == Tone.FLAT
            val cardBg = activeColors.container
            val fg = if (isFlat) c.onSurface else activeColors.onContainer
            val accent = if (isBright) activeColors.onFill else activeColors.fill
            val trackBg = when {
                isBright -> activeColors.onFill.copy(alpha = 0.22f)
                isFlat -> c.surfaceContainerHighest
                else -> activeColors.onContainer.copy(alpha = 0.16f)
            }
            val startAngle = if (isArc) 135f else -90f
            val totalSweep = if (isArc) 270f else 360f
            BoxWithConstraints(
                Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(cardBg).then(tapMod),
                contentAlignment = Alignment.Center,
            ) {
                val d = LocalDensity.current
                val wide = maxWidth > maxHeight * 1.45f && (label != null || caption != null)
                val pad = if (min(maxWidth.value, maxHeight.value) < 130f) 10.dp else 14.dp
                if (wide) {
                    val gaugeSize = (maxHeight - pad * 2).coerceAtLeast(48.dp)
                    val strokeDp = (gaugeSize * 0.115f).coerceIn(6.dp, 14.dp)
                    val valSize = with(d) { (gaugeSize.toPx() * 0.26f).coerceIn(13.dp.toPx(), 28.dp.toPx()).toSp() }
                    val iconSize = (gaugeSize * 0.22f).coerceIn(14.dp, 26.dp)
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = pad + 4.dp, vertical = pad),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(Modifier.size(gaugeSize), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawGaugeArc(level, marker, startAngle, totalSweep, strokeDp.toPx(), trackBg, accent, fg)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (w.look.showIcon) MeterIcon(accent, iconSize)
                                ValueText(valSize, fg)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                            if (label != null) {
                                Text(label, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (caption != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp)) {
                                    captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = 14.dp) }
                                    Text(
                                        caption, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.7f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (captionIcon != null) 4.dp else 0.dp),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val hasFooter = !isArc && (label != null || caption != null)
                    val footerReserve = if (hasFooter) 24.dp else 0.dp
                    val availW = (maxWidth - pad * 2).coerceAtLeast(40.dp)
                    val availH = (maxHeight - pad * 2 - footerReserve).coerceAtLeast(40.dp)
                    val gaugeSize = min(availW.value, availH.value).dp
                    val strokeDp = (gaugeSize * 0.115f).coerceIn(6.dp, 14.dp)
                    val valSize = with(d) { (gaugeSize.toPx() * 0.25f).coerceIn(13.dp.toPx(), 34.dp.toPx()).toSp() }
                    val iconSize = (gaugeSize * 0.21f).coerceIn(14.dp, 28.dp)
                    Column(
                        Modifier.fillMaxSize().padding(pad),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(Modifier.size(gaugeSize), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                drawGaugeArc(level, marker, startAngle, totalSweep, strokeDp.toPx(), trackBg, accent, fg)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (w.look.showIcon) MeterIcon(accent, iconSize)
                                ValueText(valSize, fg)
                            }
                            if (isArc && (label != null || caption != null)) {
                                Text(
                                    label ?: caption.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = fg.copy(alpha = 0.8f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 6.dp),
                                )
                            }
                        }
                        if (!isArc && label != null) {
                            Text(
                                label, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.85f),
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp, start = 4.dp, end = 4.dp),
                            )
                        } else if (!isArc && caption != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = 12.dp) }
                                Text(
                                    caption, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.7f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = if (captionIcon != null) 3.dp else 0.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        ProgressLook.FILL, ProgressLook.GRAPH -> {
            BoxWithConstraints(
                Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(c.surfaceContainerHigh).then(tapMod),
                contentAlignment = Alignment.Center,
            ) {
                val paceColor = c.onSurface.copy(alpha = 0.35f)
                val paceOnFillColor = activeColors.onFill.copy(alpha = 0.45f)
                Canvas(Modifier.fillMaxSize()) {
                    if (graph != null) {
                        drawGraph(graph, activeColors.fill, paceColor, paceOnFillColor)
                        live.marker?.let { f ->
                            val y = graphY(f, size.height)
                            drawLine(paceColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.5.dp.toPx())
                        }
                    } else {
                        drawBatteryFill(level, dir, wave, activeColors.fill)
                        marker?.let { f ->
                            val color = (if (f < level) activeColors.onFill else c.onSurface).copy(alpha = 0.7f)
                            val stroke = 2.dp.toPx()
                            when (dir) {
                                "up", "down" -> {
                                    val y = (if (dir == "up") 1f - f else f) * size.height
                                    drawLine(color, Offset(size.width * 0.25f, y), Offset(size.width * 0.75f, y), strokeWidth = stroke, cap = StrokeCap.Round)
                                }
                                else -> {
                                    val x = (if (dir == "left") 1f - f else f) * size.width
                                    drawLine(color, Offset(x, size.height * 0.25f), Offset(x, size.height * 0.75f), strokeWidth = stroke, cap = StrokeCap.Round)
                                }
                            }
                        }
                    }
                }
                val d = LocalDensity.current
                val extras = (if (w.look.showIcon) 1 else 0) + (if (label != null) 1 else 0) + (if (caption != null) 1 else 0)
                val textSize = with(d) { min(maxHeight.toPx() * (0.36f - 0.07f * extras).coerceAtLeast(0.18f), maxWidth.toPx() * (if (isBattery) 0.3f else 0.22f)).toSp() }
                val iconSize = (min(maxWidth.value, maxHeight.value) * if (live.hasValue) 0.22f else 0.28f).dp.coerceIn(20.dp, 48.dp)
                @Composable
                fun OverlayContent(fg: Color, modifier: Modifier = Modifier) {
                    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (w.look.showIcon) MeterIcon(fg, iconSize)
                            if (live.hasValue || isBattery) {
                                ValueText(textSize, fg)
                            } else if (!w.look.showIcon && label == null) {
                                Text("—", fontSize = textSize, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1)
                            }
                            if (label != null) {
                                Text(
                                    label, style = MaterialTheme.typography.labelLarge, color = fg,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 12.dp).padding(top = if (!live.hasValue && !isBattery && w.look.showIcon) 6.dp else 0.dp),
                                )
                            }
                            if (caption != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                                    captionIcon?.let { Ico(it, tint = fg.copy(alpha = 0.7f), size = 14.dp) }
                                    Text(
                                        caption, style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.7f),
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                OverlayContent(c.onSurface)
                if (graph != null) {
                    OverlayContent(
                        activeColors.onFill,
                        Modifier.drawWithContent {
                            graphAreaPath(graph, size)?.let { area ->
                                clipPath(area) { this@drawWithContent.drawContent() }
                            }
                        },
                    )
                } else if (level > 0f) {
                    OverlayContent(
                        activeColors.onFill,
                        Modifier.drawWithContent {
                            batteryFillPath(level, dir, wave, size, this)?.let { fill ->
                                clipPath(fill) { this@drawWithContent.drawContent() }
                            }
                        },
                    )
                }
            }
        }
    }
}

internal fun DrawScope.drawGaugeArc(
    level: Float,
    marker: Float?,
    startAngle: Float,
    totalSweep: Float,
    strokePx: Float,
    trackColor: Color,
    activeColor: Color,
    markerColor: Color,
) {
    val inset = strokePx / 2f
    val arcSize = Size((size.width - strokePx).coerceAtLeast(1f), (size.height - strokePx).coerceAtLeast(1f))
    val topLeft = Offset(inset, inset)
    val stroke = Stroke(strokePx, cap = StrokeCap.Round)
    drawArc(trackColor, startAngle, totalSweep, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
    val sweep = totalSweep * level.coerceIn(0f, 1f)
    if (sweep > 0.5f) {
        drawArc(activeColor, startAngle, sweep, useCenter = false, topLeft = topLeft, size = arcSize, style = stroke)
    }
    marker?.let { f ->
        val rad = (startAngle + totalSweep * f.coerceIn(0f, 1f)) * PI / 180.0
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = arcSize.minDimension / 2f
        val inner = r - strokePx * 0.65f
        val outer = r + strokePx * 0.65f
        drawLine(
            markerColor.copy(alpha = 0.85f),
            Offset((cx + inner * cos(rad)).toFloat(), (cy + inner * sin(rad)).toFloat()),
            Offset((cx + outer * cos(rad)).toFloat(), (cy + outer * sin(rad)).toFloat()),
            strokeWidth = 2.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
internal fun PictureWidget(image: ImageBitmap?, previewLabel: String?, pic: Visual.Picture, w: Widget) {
    val c = MaterialTheme.colorScheme
    val scale = if (pic.fit == PictureFit.FIT) ContentScale.Fit else ContentScale.Crop
    Crossfade(
        image, Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)), MaterialTheme.motionScheme.fastEffectsSpec(), label = "picture",
    ) { img: ImageBitmap? ->
        if (img != null) {
            Image(img, w.look.label.ifBlank { null }, Modifier.fillMaxSize(), contentScale = scale)
        } else {
            BoxWithConstraints(Modifier.fillMaxSize().background(c.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                val side = min(maxWidth.value, maxHeight.value)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(Res.drawable.ic_g_image, tint = c.onSurfaceVariant.copy(alpha = 0.5f), size = (side * 0.3f).dp)
                    previewLabel?.let { PreviewLabel(it, c.onSurfaceVariant, Modifier.padding(top = 6.dp)) }
                }
            }
        }
    }
}

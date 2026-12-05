package dev.ryly.deck.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.Series
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.web.ViewChip
import dev.ryly.deck.web.ViewSeries
import dev.ryly.deck.web.colorKey
import dev.ryly.deck.web.formatNumber

// Curated multi-source cards, shared by the deck and the desktop editor:
// - MultiProgressWidget: stacked progress bars or multi-line graph (AI overview, or any web progress sending `series`).
// - ControlCardWidget: header toggle + live value + optional expressive track slider + quick action chips (HA Control, or web widgets sending `chips`).

/** Distinct harmonious accent colors for series index [i], respecting Bright/Dim/Flat tones. */
@Composable
private fun seriesAccent(index: Int, customColor: String?, primaryAccent: Color, isBright: Boolean): Color {
    val c = MaterialTheme.colorScheme
    if (customColor != null) {
        colorKey(customColor)?.let { key ->
            val ac = widgetColors(key)
            return if (isBright) ac.onFill else ac.fill
        }
    }
    if (isBright) {
        // On a bright solid card, vary alpha/tints of onFill so everything keeps clean contrast.
        return when (index % 4) {
            0 -> primaryAccent
            1 -> primaryAccent.copy(alpha = 0.78f)
            2 -> primaryAccent.copy(alpha = 0.6f)
            else -> primaryAccent.copy(alpha = 0.45f)
        }
    }
    return when (index % 5) {
        0 -> primaryAccent
        1 -> c.tertiary
        2 -> c.secondary
        3 -> widgetColors("#00ACC1").fill
        else -> widgetColors("#FB8C00").fill
    }
}

/** Icon for a series item: AI provider logo, Material Symbols glyph, or null. */
private fun seriesIcon(icon: String?): Glyph? = when (icon?.lowercase()) {
    null, "" -> null
    "claude", "codex", "antigravity" -> aiProviderIcon(icon.lowercase()).glyph
    else -> glyphOf(icon, null)
}

/**
 * Multi-series progress card: shows 2–6 related values together as stacked bars ([ProgressLook.BAR])
 * or an overlaid multi-line graph ([ProgressLook.GRAPH]). Respects widget Tone (Bright, Dim, Flat).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MultiProgressWidget(
    env: WidgetEnv,
    live: WidgetLive,
    w: Widget,
    colors: AccentColors,
    enabled: Boolean,
    edit: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val v = live.view
    val items = v?.series.orEmpty()
    val look = w.progressLook(v?.look)
    val isBright = w.tone == Tone.BRIGHT
    val isFlat = w.tone == Tone.FLAT
    val cardBg = colors.container
    val fg = if (isFlat) c.onSurface else colors.onContainer
    val primaryAccent = if (isBright) colors.onFill else colors.fill
    val trackBg = when {
        isBright -> colors.onFill.copy(alpha = 0.22f)
        isFlat -> c.surfaceContainerHighest
        else -> colors.onContainer.copy(alpha = 0.16f)
    }

    val customTitle = w.label.takeIf { w.showLabel && it.isNotBlank() }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(enabled = enabled, onLongClick = edit, onClick = {}),
    ) {
        val compactH = maxHeight < 150.dp
        val compactW = maxWidth < 240.dp
        val pad = if (compactH || compactW) 14.dp else 18.dp

        if (items.isEmpty()) {
            // Empty / disconnected placeholder
            Column(
                Modifier.fillMaxSize().padding(pad),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (w.showIcon) {
                    Ico(w.iconOr(defaultGlyph(w)), tint = fg.copy(alpha = 0.7f), size = 28.dp)
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    customTitle ?: live.previewLabel ?: w.type.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            return@BoxWithConstraints
        }

        if (look == ProgressLook.GRAPH) {
            // Multi-line graph card: compact legend on top + overlaid lines below.
            val now = nowMs()
            val seriesColors = items.mapIndexed { i, item -> seriesAccent(i, item.color, primaryAccent, isBright) }
            val graphData = buildMultiGraphData(items, now)

            Column(
                Modifier.fillMaxSize().padding(pad),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (customTitle != null && !compactH) {
                    Text(
                        customTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                // Compact legend row(s)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.take(if (compactW) 2 else 4).forEachIndexed { i, item ->
                        Row(
                            Modifier.weight(1f, fill = false),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(seriesColors[i]))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = fg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "${formatNumber(item.value)}${item.unit.orEmpty()}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = fg.copy(alpha = 0.8f),
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (graphData != null) {
                    Canvas(Modifier.fillMaxWidth().weight(1f)) {
                        drawMultiGraph(
                            g = graphData,
                            colors = seriesColors,
                            gridColor = fg.copy(alpha = 0.14f),
                        )
                    }
                } else {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("No history yet", style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.6f))
                    }
                }
            }
        } else {
            // Stacked horizontal bars card
            val maxVisible = when {
                maxHeight < 120.dp -> 2
                maxHeight < 185.dp -> 3
                maxHeight < 260.dp -> 4
                else -> 6
            }
            val visible = items.take(maxVisible)
            val barH = if (compactH || visible.size >= 4) 8.dp else 11.dp
            val rowGap = if (compactH || visible.size >= 4) 8.dp else 12.dp

            Column(
                Modifier.fillMaxSize().padding(pad),
                verticalArrangement = Arrangement.Center,
            ) {
                if (customTitle != null && !compactH) {
                    Text(
                        customTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = fg.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(rowGap)) {
                    visible.forEachIndexed { i, item ->
                        val minV = item.min ?: 0.0
                        val maxV = (item.max ?: 100.0).let { if (it == minV) minV + 1.0 else it }
                        val rawFrac = ((item.value - minV) / (maxV - minV)).toFloat().coerceIn(0f, 1f)
                        val level by animateFloatAsState(rawFrac, tween(300), label = "multiLvl$i")
                        val accent = seriesAccent(i, item.color, primaryAccent, isBright)
                        val icon = if (w.showIcon) seriesIcon(item.icon) else null
                        val markerFrac = item.marker?.let { ((it - minV) / (maxV - minV)).toFloat().coerceIn(0f, 1f) }
                        val valueStr = formatNumber(item.value) + item.unit.orEmpty()

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (icon != null) {
                                    Ico(icon, tint = accent, size = if (compactH) 14.dp else 16.dp)
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    item.label,
                                    style = if (compactH) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!compactW && !item.caption.isNullOrBlank()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        item.caption!!,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = fg.copy(alpha = 0.65f),
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    valueStr,
                                    style = if (compactH) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = fg,
                                    maxLines = 1,
                                )
                            }
                            Canvas(Modifier.fillMaxWidth().height(barH)) {
                                val r = CornerRadius(size.height / 2f)
                                drawRoundRect(trackBg, Offset.Zero, size, r)
                                val fillW = (size.width * level)
                                    .coerceAtLeast(if (level > 0.005f) size.height else 0f)
                                    .coerceAtMost(size.width)
                                if (fillW > 0f) {
                                    drawRoundRect(accent, Offset.Zero, Size(fillW, size.height), r)
                                }
                                markerFrac?.let { f ->
                                    val mx = size.width * f
                                    val mc = (if (f < level && !isBright) colors.onFill else fg).copy(alpha = 0.8f)
                                    drawLine(mc, Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildMultiGraphData(items: List<ViewSeries>, now: Long): MultiGraphData? {
    val parsed = items.map { item ->
        val min = (item.min ?: 0.0).toFloat()
        val max = (item.max ?: 100.0).toFloat().let { if (it == min) min + 1f else it }
        val h = item.history?.filter { it.size == 2 }.orEmpty()
        val series = Series(h.map { it[0].toLong() }, h.map { ((it[1].toFloat() - min) / (max - min)).coerceIn(0f, 1f) * 100f })
        Triple(item, series, item.span?.takeIf { it > 0 })
    }
    if (parsed.all { it.second.isEmpty() }) return null
    val allT = parsed.flatMap { it.second.t }
    val maxSpan = parsed.mapNotNull { it.third }.maxOrNull()
    val to = parsed.mapNotNull { it.first.until }.maxOrNull()?.takeIf { maxSpan != null } ?: now
    val from = if (maxSpan != null) to - maxSpan else (allT.minOrNull() ?: (now - 3_600_000L))
    return MultiGraphData(
        items = parsed.map { MultiGraphSeries(it.first.label, it.second) },
        from = from,
        to = to,
        now = now,
        min = 0f,
        max = 100f,
    )
}

/**
 * Control + Quick Actions card: combines a header (tappable icon/power + title + value), an
 * optional expressive horizontal track slider when the entity has a settable level, and a row of
 * tactile quick action chips (presets, scenes, companion switches). Respects widget Tone.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun ControlCardWidget(
    env: WidgetEnv,
    live: WidgetLive,
    w: Widget,
    colors: AccentColors,
    enabled: Boolean,
    edit: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val v = live.view
    val isBright = w.tone == Tone.BRIGHT
    val isFlat = w.tone == Tone.FLAT
    val cardBg = colors.container
    val fg = if (isFlat) c.onSurface else colors.onContainer
    val accent = if (isBright) colors.onFill else colors.fill
    val onAccent = if (isBright) colors.fill else colors.onFill
    val chips: List<ViewChip> = v?.chips.orEmpty()
    val hasSlider = live.hasValue
    val title = w.label.ifBlank { live.label ?: live.previewLabel ?: w.type.title }
    val statusText = when {
        hasSlider && live.on -> live.format?.invoke(live.level) ?: "${(live.level * 100).toInt()}%"
        live.on -> "On"
        else -> "Off"
    }

    // Track slider colors harmonized with the card's Tone.
    val sliderColors = if (isBright) {
        AccentColors(colors.fill, colors.onFill, colors.onFill, colors.fill)
    } else {
        colors
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(enabled = enabled, onLongClick = edit, onClick = {}),
    ) {
        val compact = maxHeight < 180.dp || maxWidth < 260.dp
        val shortCard = maxHeight < 260.dp
        val pad = if (compact) 14.dp else 18.dp
        val iconBtnSize = if (compact) 38.dp else 44.dp
        val toggleBg by animateColorAsState(
            if (live.on) accent else fg.copy(alpha = 0.14f),
            MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "ctrlToggleBg",
        )
        val toggleFg by animateColorAsState(
            if (live.on) onAccent else fg.copy(alpha = 0.85f),
            MaterialTheme.motionScheme.fastEffectsSpec(),
            label = "ctrlToggleFg",
        )

        Column(
            Modifier.fillMaxSize().padding(pad),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top header row: tappable icon pill + title + live value/status
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (w.showIcon) {
                    Box(
                        Modifier
                            .size(iconBtnSize)
                            .clip(CircleShape)
                            .background(toggleBg)
                            .combinedClickable(
                                enabled = enabled,
                                onLongClick = edit,
                                onClick = { env.act(w, WidgetAction.Toggle) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Ico(w.iconOr(live.icon ?: defaultGlyph(w)), tint = toggleFg, size = if (compact) 20.dp else 24.dp)
                    }
                    Spacer(Modifier.width(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (w.showLabel) {
                        Text(
                            title,
                            style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!hasSlider || !w.showLabel) {
                        Text(
                            statusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = fg.copy(alpha = 0.75f),
                            maxLines = 1,
                        )
                    }
                }
                if (hasSlider && w.showLabel) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        statusText,
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = fg,
                        maxLines = 1,
                    )
                }
            }

            // Middle: expressive horizontal track slider when the entity supports a numeric level.
            if (hasSlider) {
                Box(Modifier.fillMaxWidth().height(if (compact) 40.dp else 48.dp)) {
                    TrackSlider(
                        value = live.level.coerceIn(0f, 1f),
                        onValueChange = { env.act(w, WidgetAction.Level(it)) },
                        icon = w.iconOr(live.icon ?: defaultGlyph(w)),
                        colors = if (!live.on) sliderColors.copy(fill = sliderColors.fill.copy(alpha = 0.4f)) else sliderColors,
                        modifier = Modifier.fillMaxSize(),
                        vertical = false,
                        enabled = enabled,
                        showIcon = false,
                        alwaysShowValue = false,
                        format = live.format,
                    )
                }
            }

            // Bottom: quick action chips (auto domain presets or custom companion actions).
            if (chips.isNotEmpty()) {
                val chipH = if (compact) 34.dp else 40.dp
                val useRow = chips.size <= 4 && shortCard
                if (useRow) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        chips.forEach { ch ->
                            QuickActionChip(
                                chip = ch,
                                accent = accent,
                                onAccent = onAccent,
                                inactiveBg = fg.copy(alpha = if (isFlat) 0.12f else 0.14f),
                                inactiveFg = fg,
                                enabled = enabled,
                                modifier = Modifier.weight(1f).height(chipH),
                                onClick = { env.act(w, WidgetAction.Chip(ch.id)) },
                            )
                        }
                    }
                } else {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        chips.take(8).forEach { ch ->
                            QuickActionChip(
                                chip = ch,
                                accent = accent,
                                onAccent = onAccent,
                                inactiveBg = fg.copy(alpha = if (isFlat) 0.12f else 0.14f),
                                inactiveFg = fg,
                                enabled = enabled,
                                modifier = Modifier.height(chipH),
                                onClick = { env.act(w, WidgetAction.Chip(ch.id)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionChip(
    chip: ViewChip,
    accent: Color,
    onAccent: Color,
    inactiveBg: Color,
    inactiveFg: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        if (chip.active) accent else inactiveBg,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "chipBg",
    )
    val fg by animateColorAsState(
        if (chip.active) onAccent else inactiveFg,
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "chipFg",
    )
    val icon = chip.icon?.let { glyphOf(it, null) }
    Row(
        modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Ico(icon, tint = fg, size = 16.dp)
            Spacer(Modifier.width(5.dp))
        }
        Text(
            chip.label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

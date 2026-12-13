package dev.ryly.deck.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.IconTapMode
import dev.ryly.deck.data.LiveSeries
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.StackAxis
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.displayTitle
import dev.ryly.deck.data.kelvinToHex
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_auto_awesome
import dev.ryly.deck.res.ic_grid_view
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

// Unified composable Stack widget (Visual.Stack) & multi-series Meters renderer.
// Replaces both Panel and Meters with one flexible card supporting:
// - Row / Column / Grid layouts + 1-level Group splits
// - Sliders (e.g. Audio Mixer, or Light Card with slider on left or right)
// - Buttons & live toggles (e.g. OBS Scenes / Button Pad)
// - Color/kelvin swatches & labeled presets
// - Meters (Bars / Rings / Graph when all items are meters, or mixed inline with buttons/sliders)

private data class StackPalette(
    val cardBg: Color,
    val fg: Color,
    val accent: Color,
    val onAccent: Color,
    val pillBg: Color,
    val trackBg: Color,
    val isBright: Boolean,
    val isFlat: Boolean,
    val surfaceUnder: Color,
) {
    @Composable
    fun sliderColors(itemColor: String?, fallback: AccentColors): AccentColors {
        val custom = itemColor?.let { widgetColors(it) }
        return when {
            custom != null -> AccentColors(
                container = custom.container,
                onContainer = custom.onContainer,
                fill = custom.fill,
                onFill = custom.onFill,
            )
            isFlat -> AccentColors(
                container = fallback.container,
                onContainer = fallback.fill,
                fill = fallback.fill,
                onFill = fallback.onFill,
            )
            isBright -> AccentColors(
                container = onAccent.copy(alpha = 0.16f),
                onContainer = fg,
                fill = accent,
                onFill = onAccent,
            )
            else -> AccentColors(
                container = pillBg,
                onContainer = fg,
                fill = accent,
                onFill = onAccent,
            )
        }
    }
}

private sealed interface ColumnChunk {
    data class Swatches(val presets: List<StackItem.Preset>) : ColumnChunk
    data class Single(val item: StackItem) : ColumnChunk
}

private fun chunkForColumn(items: List<StackItem>): List<ColumnChunk> {
    val out = mutableListOf<ColumnChunk>()
    val dots = mutableListOf<StackItem.Preset>()
    fun flush() {
        if (dots.isEmpty()) return
        dots.chunked(5).forEach { out += ColumnChunk.Swatches(it) }
        dots.clear()
    }
    for (item in items) {
        if (item is StackItem.Preset && item.isSwatch) {
            dots += item
        } else {
            flush()
            out += ColumnChunk.Single(item)
        }
    }
    flush()
    return out
}

/** Finds the single nearest matching [StackItem.Preset] id for [live], if any. */
private fun activePresetId(presets: List<StackItem.Preset>, live: LiveState?): String? {
    live ?: return null
    var bestId: String? = null
    var bestScore = Float.MAX_VALUE
    for (item in presets) {
        val score: Float? = when {
            item.mode != null -> if (live.hvacMode == item.mode) 0f else null
            item.off -> if (!live.on) 0.01f else null
            !live.on -> null
            else -> {
                var s = 0f
                var matched = false
                item.level?.let { lv ->
                    val diff = abs(live.level - lv)
                    if (diff > 0.08f) continue
                    s += diff
                    matched = true
                }
                item.kelvin?.let { kv ->
                    val k = live.kelvin ?: continue
                    val diff = abs(k - kv) / 3000f
                    if (abs(k - kv) > 350) continue
                    s += diff
                    matched = true
                }
                item.rgb?.let { rHex ->
                    if (!rHex.equals(live.rgb, ignoreCase = true)) continue
                    matched = true
                }
                if (matched) s else null
            }
        }
        if (score != null && score < bestScore) {
            bestScore = score
            bestId = item.id
        }
    }
    return bestId
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StackWidget(
    env: WidgetEnv,
    w: Widget,
    stack: Visual.Stack,
    colors: AccentColors,
    effectiveTone: Tone,
    enabled: Boolean,
    edit: () -> Unit,
) {
    // Pure-meter Stacks unlock Bars, Rings, and Graph styles directly.
    if (stack.isPureMeters) {
        StackMetersView(
            env = env,
            w = w,
            items = stack.leafItems.filterIsInstance<StackItem.Meter>(),
            style = stack.metersStyle,
            showPace = stack.showPace,
            colors = colors,
            effectiveTone = effectiveTone,
            enabled = enabled,
            edit = edit,
        )
        return
    }

    val c = MaterialTheme.colorScheme
    val isBright = effectiveTone == Tone.BRIGHT
    val isFlat = effectiveTone == Tone.FLAT
    val cardBg = if (isFlat) Color.Transparent else colors.container
    val fg = if (isFlat) c.onSurface else colors.onContainer
    val accent = when {
        isBright -> colors.onFill
        isFlat -> colors.fill
        else -> colors.onContainer
    }
    val onAccent = when {
        isBright -> colors.fill
        isFlat -> colors.onFill
        else -> colors.container
    }
    val pillBg = when {
        isBright -> colors.onFill.copy(alpha = 0.14f)
        isFlat -> c.surfaceContainerHigh
        else -> colors.onContainer.copy(alpha = 0.10f)
    }
    val trackBg = when {
        isBright -> colors.onFill.copy(alpha = 0.22f)
        isFlat -> c.surfaceContainerHighest
        else -> colors.onContainer.copy(alpha = 0.16f)
    }
    val palette = StackPalette(
        cardBg = cardBg,
        fg = fg,
        accent = accent,
        onAccent = onAccent,
        pillBg = pillBg,
        trackBg = trackBg,
        isBright = isBright,
        isFlat = isFlat,
        surfaceUnder = if (isFlat) c.background else cardBg,
    )

    val primaryTarget = stack.primaryTarget
    val primaryLive = primaryTarget?.let { env.live(it) }
    val allPresets = remember(stack.items) { stack.leafItems.filterIsInstance<StackItem.Preset>() }
    val matchedPreset = activePresetId(allPresets, primaryLive)
    var showOverflow by remember { mutableStateOf(false) }

    fun fireButton(item: StackItem.Button) {
        val act = when (item.op) {
            SlotOp.ON -> SourceAction.SetOn(true)
            SlotOp.OFF -> SourceAction.SetOn(false)
            SlotOp.TOGGLE -> SourceAction.Toggle
            SlotOp.DEFAULT -> {
                val caps = item.source.staticCaps()
                if (caps.toggle != null) SourceAction.Toggle else SourceAction.Press
            }
        }
        env.act(w.id, item.source, act)
    }

    fun firePreset(item: StackItem.Preset) {
        val target = item.target ?: primaryTarget ?: return
        env.act(w.id, target, SourceAction.SetPreset(item))
    }

    val cardTitle = w.look.label.takeIf { w.look.showLabel && it.isNotBlank() }
        ?: if (w.look.showLabel) w.visual.defaultTitle() else null
    val pad = if (isFlat) 4.dp else 12.dp

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onLongClick = edit,
                onClick = {},
            ),
    ) {
        if (stack.items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(Res.drawable.ic_grid_view, tint = fg.copy(alpha = 0.45f), size = 28.dp)
                    Spacer(Modifier.height(4.dp))
                    Text("Add items", style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.6f))
                }
            }
            return@BoxWithConstraints
        }

        Column(Modifier.fillMaxSize().padding(pad)) {
            if (cardTitle != null) {
                Text(
                    cardTitle,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                    color = fg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
                )
            }
            StackRegion(
                env = env,
                w = w,
                axis = stack.axis,
                items = stack.items,
                showPace = stack.showPace,
                matchedPreset = matchedPreset,
                palette = palette,
                baseColors = colors,
                enabled = enabled,
                onButton = ::fireButton,
                onPreset = ::firePreset,
                onOverflow = { showOverflow = true },
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    if (showOverflow && enabled) {
        val leaves = stack.leafItems
        Dialog(onDismissRequest = { showOverflow = false }) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(20.dp).width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(cardTitle ?: w.displayLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    chunkForColumn(leaves).forEach { chunk ->
                        when (chunk) {
                            is ColumnChunk.Swatches -> Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            ) {
                                chunk.presets.forEach { p ->
                                    SwatchDotButton(
                                        preset = p,
                                        dotSize = 36.dp,
                                        selected = p.id == matchedPreset,
                                        ringCutout = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ringColor = MaterialTheme.colorScheme.primary,
                                        enabled = true,
                                    ) { firePreset(p); showOverflow = false }
                                }
                            }
                            is ColumnChunk.Single -> when (val it = chunk.item) {
                                is StackItem.Button -> StackButtonPill(
                                    env = env,
                                    item = it,
                                    palette = palette.copy(pillBg = MaterialTheme.colorScheme.surfaceContainerHighest, fg = MaterialTheme.colorScheme.onSurface),
                                    enabled = true,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { fireButton(it); showOverflow = false }
                                is StackItem.Preset -> StackPresetPill(
                                    item = it,
                                    active = it.id == matchedPreset,
                                    palette = palette.copy(pillBg = MaterialTheme.colorScheme.surfaceContainerHighest, fg = MaterialTheme.colorScheme.onSurface),
                                    enabled = true,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { firePreset(it); showOverflow = false }
                                is StackItem.Meter -> {
                                    val series = buildMeterSeries(env, it, stack.showPace, nowMs())
                                    MeterBarRow(series, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface, compact = false, showCaption = true)
                                }
                                else -> {}
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StackRegion(
    env: WidgetEnv,
    w: Widget,
    axis: StackAxis,
    items: List<StackItem>,
    showPace: Boolean,
    matchedPreset: String?,
    palette: StackPalette,
    baseColors: AccentColors,
    enabled: Boolean,
    onButton: (StackItem.Button) -> Unit,
    onPreset: (StackItem.Preset) -> Unit,
    onOverflow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    BoxWithConstraints(modifier) {
        val areaW = maxWidth
        val areaH = maxHeight
        val gap = if (min(areaW.value, areaH.value) < 120f) 6.dp else 8.dp

        when (axis) {
            StackAxis.ROW -> {
                val allSliders = items.all { it is StackItem.Slider }
                val hasNonSliders = items.any { it !is StackItem.Slider }
                val verticalSliders = areaH >= 110.dp
                // Pack consecutive swatches if placed directly in a Row.
                val rowChunks = chunkForColumn(items)
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    rowChunks.forEach { chunk ->
                        when (chunk) {
                            is ColumnChunk.Swatches -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    chunk.presets.forEach { p ->
                                        SwatchDotButton(
                                            preset = p,
                                            dotSize = 32.dp,
                                            selected = p.id == matchedPreset,
                                            ringCutout = palette.surfaceUnder,
                                            ringColor = palette.accent,
                                            enabled = enabled,
                                        ) { onPreset(p) }
                                    }
                                }
                            }
                            is ColumnChunk.Single -> {
                                val item = chunk.item
                                val wt = when {
                                    allSliders -> 1f
                                    item is StackItem.Slider && hasNonSliders -> if (areaW < 250.dp) 0.56f else 0.44f
                                    item is StackItem.Group -> 1.15f
                                    else -> 1f
                                }
                                Box(Modifier.weight(wt).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    when (item) {
                                        is StackItem.Group -> StackRegion(
                                            env = env,
                                            w = w,
                                            axis = item.axis,
                                            items = item.items,
                                            showPace = showPace,
                                            matchedPreset = matchedPreset,
                                            palette = palette,
                                            baseColors = baseColors,
                                            enabled = enabled,
                                            onButton = onButton,
                                            onPreset = onPreset,
                                            onOverflow = onOverflow,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        is StackItem.Slider -> StackSliderView(
                                            env = env,
                                            w = w,
                                            item = item,
                                            vertical = verticalSliders,
                                            palette = palette,
                                            baseColors = baseColors,
                                            enabled = enabled,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        is StackItem.Button -> StackButtonTile(
                                            env = env,
                                            item = item,
                                            palette = palette,
                                            enabled = enabled,
                                            compact = areaH < 72.dp,
                                            modifier = Modifier.fillMaxSize(),
                                        ) { onButton(item) }
                                        is StackItem.Preset -> StackPresetPill(
                                            item = item,
                                            active = item.id == matchedPreset,
                                            palette = palette,
                                            enabled = enabled,
                                            modifier = Modifier.fillMaxWidth().fillMaxHeight().let { m -> if (areaH > 54.dp) Modifier.fillMaxWidth().height(44.dp) else m },
                                        ) { onPreset(item) }
                                        is StackItem.Meter -> {
                                            val series = buildMeterSeries(env, item, showPace, nowMs())
                                            val col = item.color?.let { widgetColors(it).fill } ?: palette.accent
                                            MeterBarRow(series, col, palette.trackBg, palette.fg, compact = true, showCaption = areaW >= 220.dp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            StackAxis.COLUMN -> {
                val chunks = remember(items) { chunkForColumn(items) }
                val rowUnit = 42.dp
                val maxRows = ((areaH + gap) / (rowUnit + gap)).toInt().coerceAtLeast(1)
                val hasOverflow = chunks.size > maxRows && chunks.none { it is ColumnChunk.Single && it.item is StackItem.Group }
                val shown = if (hasOverflow) chunks.take((maxRows - 1).coerceAtLeast(1)) else chunks
                val shownLeaves = shown.sumOf { ch -> when (ch) { is ColumnChunk.Swatches -> ch.presets.size; is ColumnChunk.Single -> 1 } }
                val hiddenCount = (items.size - shownLeaves).coerceAtLeast(0)
                val hasFlexible = shown.any { it is ColumnChunk.Single && (it.item is StackItem.Group || it.item is StackItem.Slider) }

                Column(
                    Modifier.fillMaxSize(),
                    verticalArrangement = if (hasFlexible) Arrangement.spacedBy(gap) else Arrangement.spacedBy(gap, Alignment.CenterVertically),
                ) {
                    shown.forEach { chunk ->
                        when (chunk) {
                            is ColumnChunk.Swatches -> {
                                val swatches = chunk.presets
                                val dotSize = ((areaW - gap * (swatches.size - 1)) / swatches.size).coerceIn(26.dp, 36.dp)
                                Row(
                                    Modifier.fillMaxWidth().height(maxOf(dotSize + 6.dp, 38.dp)),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    swatches.forEach { p ->
                                        SwatchDotButton(
                                            preset = p,
                                            dotSize = dotSize,
                                            selected = p.id == matchedPreset,
                                            ringCutout = palette.surfaceUnder,
                                            ringColor = palette.accent,
                                            enabled = enabled,
                                        ) { onPreset(p) }
                                    }
                                }
                            }
                            is ColumnChunk.Single -> when (val item = chunk.item) {
                                is StackItem.Group -> {
                                    val groupH = when (item.axis) {
                                        StackAxis.ROW -> if (item.items.any { it is StackItem.Slider }) 110.dp else 44.dp
                                        else -> null
                                    }
                                    val mod = if (groupH != null && shown.size > 1) Modifier.fillMaxWidth().height(groupH) else Modifier.fillMaxWidth().weight(1f)
                                    StackRegion(
                                        env = env,
                                        w = w,
                                        axis = item.axis,
                                        items = item.items,
                                        showPace = showPace,
                                        matchedPreset = matchedPreset,
                                        palette = palette,
                                        baseColors = baseColors,
                                        enabled = enabled,
                                        onButton = onButton,
                                        onPreset = onPreset,
                                        onOverflow = onOverflow,
                                        modifier = mod,
                                    )
                                }
                                is StackItem.Slider -> StackSliderView(
                                    env = env,
                                    w = w,
                                    item = item,
                                    vertical = false,
                                    palette = palette,
                                    baseColors = baseColors,
                                    enabled = enabled,
                                    modifier = Modifier.fillMaxWidth().height(54.dp),
                                )
                                is StackItem.Button -> StackButtonPill(
                                    env = env,
                                    item = item,
                                    palette = palette,
                                    enabled = enabled,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { onButton(item) }
                                is StackItem.Preset -> StackPresetPill(
                                    item = item,
                                    active = item.id == matchedPreset,
                                    palette = palette,
                                    enabled = enabled,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { onPreset(item) }
                                is StackItem.Meter -> {
                                    val series = buildMeterSeries(env, item, showPace, nowMs())
                                    val col = item.color?.let { widgetColors(it).fill } ?: palette.accent
                                    MeterBarRow(series, col, palette.trackBg, palette.fg, compact = shown.size >= 4, showCaption = areaW >= 180.dp)
                                }
                            }
                        }
                    }
                    if (hasOverflow && hiddenCount > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(34.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(palette.pillBg)
                                .combinedClickable(enabled = enabled, onClick = onOverflow),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "+$hiddenCount more",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                                color = palette.fg.copy(alpha = 0.85f),
                            )
                        }
                    }
                }
            }

            StackAxis.GRID -> {
                val n = items.size
                val cols = when {
                    n <= 1 -> 1
                    n == 2 -> 2
                    areaW > areaH * 1.45f -> min(n, if (areaW >= 320.dp) 4 else 3)
                    n <= 4 -> 2
                    areaW >= 240.dp -> 3
                    else -> 2
                }
                val rowsNeeded = ceil(n.toFloat() / cols).toInt().coerceAtLeast(1)
                val maxRows = ((areaH + gap) / (44.dp + gap)).toInt().coerceAtLeast(1)
                val maxCells = cols * maxRows
                val overflow = n > maxCells
                val visible = if (overflow) items.take((maxCells - 1).coerceAtLeast(1)) else items
                val hiddenCount = n - visible.size
                val cells = visible + if (overflow && hiddenCount > 0) listOf<StackItem?>(null) else emptyList()
                val cellRows = cells.chunked(cols)

                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                    cellRows.forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                            row.forEach { item ->
                                Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    when (item) {
                                        null -> Box(
                                            Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(18.dp))
                                                .background(palette.pillBg)
                                                .combinedClickable(enabled = enabled, onClick = onOverflow),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                "+$hiddenCount",
                                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                                                color = palette.fg,
                                            )
                                        }
                                        is StackItem.Button -> StackButtonTile(
                                            env = env,
                                            item = item,
                                            palette = palette,
                                            enabled = enabled,
                                            compact = rowsNeeded >= 3 || areaH < 120.dp,
                                            modifier = Modifier.fillMaxSize(),
                                        ) { onButton(item) }
                                        is StackItem.Preset -> if (item.isSwatch) {
                                            SwatchDotButton(
                                                preset = item,
                                                dotSize = 34.dp,
                                                selected = item.id == matchedPreset,
                                                ringCutout = palette.surfaceUnder,
                                                ringColor = palette.accent,
                                                enabled = enabled,
                                            ) { onPreset(item) }
                                        } else {
                                            StackPresetTile(
                                                item = item,
                                                active = item.id == matchedPreset,
                                                palette = palette,
                                                enabled = enabled,
                                                modifier = Modifier.fillMaxSize(),
                                            ) { onPreset(item) }
                                        }
                                        is StackItem.Slider -> StackSliderView(
                                            env = env,
                                            w = w,
                                            item = item,
                                            vertical = areaH >= areaW / cols,
                                            palette = palette,
                                            baseColors = baseColors,
                                            enabled = enabled,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        is StackItem.Meter -> {
                                            val series = buildMeterSeries(env, item, showPace, nowMs())
                                            val col = item.color?.let { widgetColors(it).fill } ?: palette.accent
                                            Box(
                                                Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(palette.pillBg).padding(horizontal = 10.dp, vertical = 6.dp),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                MeterBarRow(series, col, palette.trackBg, palette.fg, compact = true, showCaption = false)
                                            }
                                        }
                                        is StackItem.Group -> StackRegion(
                                            env = env,
                                            w = w,
                                            axis = item.axis,
                                            items = item.items,
                                            showPace = showPace,
                                            matchedPreset = matchedPreset,
                                            palette = palette,
                                            baseColors = baseColors,
                                            enabled = enabled,
                                            onButton = onButton,
                                            onPreset = onPreset,
                                            onOverflow = onOverflow,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                            }
                            repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StackSliderView(
    env: WidgetEnv,
    w: Widget,
    item: StackItem.Slider,
    vertical: Boolean,
    palette: StackPalette,
    baseColors: AccentColors,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val live = env.live(item.source)
    val caps = live.caps ?: item.source.staticCaps()
    val isOff = live.muted || (item.source is Source.Ha && !live.on && live.level <= 0.001f)
    val sliderColors = palette.sliderColors(item.color, baseColors)
    val iconTap: (() -> Unit)? = if (item.iconTap != IconTapMode.OFF && (caps.hasIconTap || live.hasIconAction)) {
        { env.act(w.id, item.source, SourceAction.IconTap) }
    } else null
    val icon = glyphOf(item.glyph, null) ?: sliderIconFor(w.copy(look = w.look.copy(glyph = null)), item.source, live)
    val fmt: ((Float) -> String)? = if (live.formatSlider(0.5f, item.absoluteValue) != null) {
        { f -> live.formatSlider(f, item.absoluteValue) ?: "${(f * 100f).roundToInt()}%" }
    } else null
    val meter = if (item.showMeter) env.meter(item.source) else null
    val lbl = item.label.takeIf { it.isNotBlank() }

    if (item.style == SliderLook.TRACK) {
        TrackSlider(
            value = live.level.coerceIn(0f, 1f),
            onValueChange = { env.act(w.id, item.source, SourceAction.SetLevel(it)) },
            icon = icon,
            colors = sliderColors,
            modifier = modifier,
            vertical = vertical,
            enabled = enabled && live.online,
            showIcon = true,
            showValue = item.showValue,
            format = fmt,
            commitOnRelease = caps.horizontalSlider,
            onIconTap = iconTap,
            meter = meter,
            label = lbl,
            muted = isOff,
        )
    } else {
        // Concentric inner corner radius inside a 32 dp card (32 - 12 = 20 dp).
        BigSlider(
            value = live.level.coerceIn(0f, 1f),
            onValueChange = { env.act(w.id, item.source, SourceAction.SetLevel(it)) },
            icon = icon,
            colors = if (isOff) sliderColors.copy(fill = sliderColors.fill.copy(alpha = 0.35f), onFill = palette.fg) else sliderColors,
            modifier = modifier,
            vertical = vertical,
            enabled = enabled && live.online,
            corner = if (palette.isFlat) 28.dp else 20.dp,
            showIcon = true,
            showValue = item.showValue,
            handle = true,
            commitOnRelease = caps.horizontalSlider,
            format = fmt,
            onIconTap = iconTap,
            meter = meter,
            label = lbl,
        )
    }
}

@Composable
private fun SwatchDotButton(
    preset: StackItem.Preset,
    dotSize: Dp,
    selected: Boolean,
    ringCutout: Color,
    ringColor: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val hex = preset.rgb ?: preset.kelvin?.let(::kelvinToHex) ?: "#FFF1E0"
    val color = Color(parseHex(hex) ?: 0xFFFFF1E0.toInt())
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.90f else 1f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "sw")
    val tapMod = if (enabled) {
        Modifier.pointerInput(onClick) {
            awaitEachGesture {
                val d = awaitFirstDown()
                pressed = true
                try {
                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == d.id } ?: break
                        if (!ch.pressed) {
                            if (!ch.isConsumed) onClick()
                            break
                        }
                    }
                } finally {
                    pressed = false
                }
            }
        }
    } else Modifier
    val borderCol = if (color.luminance() < 0.2f) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.14f)
    Box(Modifier.size(maxOf(dotSize + 6.dp, 40.dp)).then(tapMod), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(if (selected) dotSize + 5.dp else dotSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .then(if (selected) Modifier.border(2.dp, ringColor, CircleShape).padding(2.5.dp).border(1.5.dp, ringCutout, CircleShape) else Modifier)
                .clip(CircleShape)
                .background(color)
                .border(1.2.dp, borderCol, CircleShape),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StackButtonPill(
    env: WidgetEnv,
    item: StackItem.Button,
    palette: StackPalette,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val live = env.live(item.source)
    val isActive = live.on
    val custom = item.color?.let { widgetColors(it) }
    val activeBg = custom?.fill ?: palette.accent
    val activeFg = custom?.onFill ?: palette.onAccent
    val bg by animateColorAsState(if (isActive) activeBg else palette.pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "pillBg")
    val textCol by animateColorAsState(if (isActive) activeFg else palette.fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "pillFg")
    val label = item.label.ifBlank { live.label ?: item.source.defaultTitle() }
    val icon = glyphOf(item.glyph, null) ?: sourceGlyph(item.source, live.icon)

    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .combinedClickable(enabled = enabled && live.online, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Ico(icon, tint = textCol, size = 18.dp)
        Spacer(Modifier.width(8.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium),
            color = textCol,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StackButtonTile(
    env: WidgetEnv,
    item: StackItem.Button,
    palette: StackPalette,
    enabled: Boolean,
    compact: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val live = env.live(item.source)
    val isActive = live.on
    val custom = item.color?.let { widgetColors(it) }
    val activeBg = custom?.fill ?: palette.accent
    val activeFg = custom?.onFill ?: palette.onAccent
    val bg by animateColorAsState(if (isActive) activeBg else palette.pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "tileBg")
    val textCol by animateColorAsState(if (isActive) activeFg else palette.fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "tileFg")
    val label = item.label.ifBlank { live.label ?: item.source.defaultTitle() }
    val icon = glyphOf(item.glyph, null) ?: sourceGlyph(item.source, live.icon)

    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .combinedClickable(enabled = enabled && live.online, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Ico(icon, tint = textCol, size = if (compact) 18.dp else 22.dp)
            if (label.isNotBlank()) {
                Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
                Text(
                    label,
                    style = (if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium)
                        .copy(fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium),
                    color = textCol,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StackPresetPill(
    item: StackItem.Preset,
    active: Boolean,
    palette: StackPalette,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (active) palette.accent else palette.pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "prBg")
    val textCol by animateColorAsState(if (active) palette.onAccent else palette.fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "prFg")
    val label = item.displayTitle()
    val dotHex = item.rgb ?: item.kelvin?.let(::kelvinToHex)

    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .combinedClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (dotHex != null) {
            val dotColor = Color(parseHex(dotHex) ?: 0xFFFFF1E0.toInt())
            Box(
                Modifier
                    .size(13.dp)
                    .clip(CircleShape)
                    .background(dotColor)
                    .border(1.dp, textCol.copy(alpha = 0.25f), CircleShape),
            )
            Spacer(Modifier.width(7.dp))
        } else if (item.glyph != null) {
            glyphOf(item.glyph, null)?.let {
                Ico(it, tint = textCol, size = 16.dp)
                Spacer(Modifier.width(6.dp))
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium),
            color = textCol,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StackPresetTile(
    item: StackItem.Preset,
    active: Boolean,
    palette: StackPalette,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (active) palette.accent else palette.pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "ptBg")
    val textCol by animateColorAsState(if (active) palette.onAccent else palette.fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "ptFg")
    val label = item.displayTitle()
    val dotHex = item.rgb ?: item.kelvin?.let(::kelvinToHex)

    Box(
        modifier
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .combinedClickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (dotHex != null) {
                Box(
                    Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(Color(parseHex(dotHex) ?: 0xFFFFF1E0.toInt()))
                        .border(1.dp, textCol.copy(alpha = 0.25f), CircleShape),
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(
                label,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium),
                color = textCol,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// --- Pure-meter Stack renderer (Bars, Rings, Graph) ----------------------------------------------

@Composable
private fun buildMeterSeries(env: WidgetEnv, item: StackItem.Meter, showPace: Boolean, now: Long): LiveSeries {
    val raw = env.live(item.source)
    val live = raw.withTimes(now, env.clock24)
    val deckSrc = item.source as? Source.Deck
    val isBattery = deckSrc?.what == DeckControl.BATTERY
    val level = if (isBattery) (live.battery / 100f).coerceIn(0f, 1f) else live.level.coerceIn(0f, 1f)
    val valueStr = when {
        isBattery -> "${live.battery}%"
        !live.hasValue -> "—"
        live.valueText != null -> live.valueText!!
        else -> "${(level * 100f).roundToInt()}%"
    }
    val title = item.label.ifBlank { live.label ?: item.source.defaultTitle() }
    return LiveSeries(
        label = title,
        level = level,
        valueText = valueStr,
        caption = live.caption,
        captionIcon = live.captionIcon,
        icon = item.glyph ?: live.icon,
        color = item.color ?: live.color,
        marker = if (showPace) live.marker else null,
        history = live.history,
        spanMs = live.spanMs,
        until = live.until,
        pace = if (showPace) live.pace else null,
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun StackMetersView(
    env: WidgetEnv,
    w: Widget,
    items: List<StackItem.Meter>,
    style: MetersStyle,
    showPace: Boolean,
    colors: AccentColors,
    effectiveTone: Tone,
    enabled: Boolean,
    edit: () -> Unit,
    overrideSeries: List<LiveSeries>? = null,
) {
    val c = MaterialTheme.colorScheme
    val isBright = effectiveTone == Tone.BRIGHT
    val isFlat = effectiveTone == Tone.FLAT
    val cardBg = if (isFlat) Color.Transparent else colors.container
    val fg = if (isFlat) c.onSurface else colors.onContainer
    val accent = when {
        isBright -> colors.onFill
        isFlat -> colors.fill
        else -> colors.onContainer
    }
    val trackBg = when {
        isBright -> colors.onFill.copy(alpha = 0.22f)
        isFlat -> c.surfaceContainerHighest
        else -> colors.onContainer.copy(alpha = 0.16f)
    }

    val now = nowMs()
    val series: List<LiveSeries> = overrideSeries ?: items.map { buildMeterSeries(env, it, showPace, now) }

    val palette = listOf(accent, c.secondary, c.tertiary, c.primary)
    var showOverflow by remember { mutableStateOf(false) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(
                enabled = enabled,
                indication = null,
                interactionSource = remember { MutableInteractionSource() },
                onLongClick = edit,
                onClick = {},
            ),
    ) {
        if (series.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Ico(Res.drawable.ic_g_auto_awesome, tint = fg.copy(alpha = 0.45f), size = 28.dp)
                    Spacer(Modifier.height(4.dp))
                    Text("Add meters", style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.6f))
                }
            }
            return@BoxWithConstraints
        }

        val pad = if (isFlat) 8.dp else if (min(maxWidth.value, maxHeight.value) < 160f) 12.dp else 16.dp
        val cardTitle = w.look.label.takeIf { w.look.showLabel && it.isNotBlank() }

        when (style) {
            MetersStyle.GRAPH -> {
                val multiItems = mutableListOf<MultiGraphSeries>()
                val multiColors = mutableListOf<Color>()
                var minFrom = Long.MAX_VALUE
                var maxTo = Long.MIN_VALUE
                series.forEachIndexed { i, s ->
                    val hist = s.history ?: return@forEachIndexed
                    val col = s.color?.let { widgetColors(it).fill } ?: palette[i % palette.size]
                    val to = s.until?.takeIf { s.spanMs != null } ?: now
                    val from = s.spanMs?.let { to - it } ?: hist.t.firstOrNull() ?: now
                    if (from < minFrom) minFrom = from
                    if (to > maxTo) maxTo = to
                    multiItems += MultiGraphSeries(s.label, hist)
                    multiColors += col
                }
                val graphData = if (multiItems.isNotEmpty()) MultiGraphData(
                    items = multiItems,
                    from = if (minFrom == Long.MAX_VALUE) now - 3_600_000L else minFrom,
                    to = if (maxTo == Long.MIN_VALUE) now else maxTo,
                    now = now,
                ) else null
                Column(Modifier.fillMaxSize().padding(pad)) {
                    if (cardTitle != null) {
                        Text(cardTitle, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        series.take(4).forEachIndexed { i, s ->
                            val col = s.color?.let { widgetColors(it).fill } ?: palette[i % palette.size]
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(col))
                                Spacer(Modifier.width(4.dp))
                                Text(s.label, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Canvas(Modifier.fillMaxSize()) {
                            if (graphData != null) drawMultiGraph(graphData, multiColors, gridColor = fg.copy(alpha = 0.14f))
                        }
                    }
                }
            }

            MetersStyle.RINGS -> {
                val cols = if (maxWidth > maxHeight * 1.4f) min(series.size, 4) else min(series.size, 2)
                val rows = ((series.size + cols - 1) / cols).coerceAtMost(2)
                val maxShown = cols * rows
                val visible = series.take(maxShown)
                Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                    if (cardTitle != null) {
                        Text(cardTitle, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    visible.chunked(cols).forEach { row ->
                        Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEachIndexed { i, item ->
                                val col = item.color?.let { widgetColors(it).fill } ?: palette[i % palette.size]
                                val animLvl by animateFloatAsState(item.level, tween(300), label = "ring$i")
                                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                                    val gauge = min(maxWidth.value, (maxHeight.value - 20f).coerceAtLeast(36f)).dp
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                                        Box(Modifier.size(gauge), contentAlignment = Alignment.Center) {
                                            Canvas(Modifier.fillMaxSize()) {
                                                drawGaugeArc(animLvl, item.marker, -90f, 360f, (gauge * 0.12f).coerceIn(5.dp, 10.dp).toPx(), trackBg, col, fg)
                                            }
                                            Text(
                                                item.valueText,
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                                color = fg,
                                                maxLines = 1,
                                            )
                                        }
                                        Text(
                                            item.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = fg.copy(alpha = 0.8f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            MetersStyle.BARS -> {
                val titleReserve = if (cardTitle != null) 24.dp else 0.dp
                val availH = (maxHeight - pad * 2 - titleReserve).coerceAtLeast(36.dp)
                val maxFit = (availH / 38.dp).toInt().coerceAtLeast(1)
                val overflow = series.size > maxFit
                val visible = if (overflow) series.take((maxFit - 1).coerceAtLeast(1)) else series
                val hiddenCount = series.size - visible.size
                val showCaption = maxWidth >= 180.dp

                Column(Modifier.fillMaxSize().padding(pad)) {
                    if (cardTitle != null) {
                        Text(cardTitle, style = MaterialTheme.typography.titleSmall, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 8.dp))
                    }
                    Column(
                        Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
                    ) {
                        visible.forEachIndexed { idx, item ->
                            val col = item.color?.let { widgetColors(it).fill } ?: if (isFlat) palette[idx % palette.size] else accent
                            MeterBarRow(item, col, trackBg, fg, compact = visible.size >= 4, showCaption = showCaption)
                        }
                        if (overflow && hiddenCount > 0) {
                            Text(
                                "+$hiddenCount more",
                                style = MaterialTheme.typography.labelMedium,
                                color = fg.copy(alpha = 0.75f),
                                modifier = Modifier
                                    .align(Alignment.End)
                                    .clip(RoundedCornerShape(8.dp))
                                    .combinedClickable(enabled = enabled, onClick = { showOverflow = true })
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showOverflow && enabled) {
        Dialog(onDismissRequest = { showOverflow = false }) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Column(Modifier.padding(20.dp).width(320.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(w.displayLabel, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    series.forEachIndexed { idx, item ->
                        val col = item.color?.let { widgetColors(it).fill } ?: palette[idx % palette.size]
                        MeterBarRow(item, col, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface, compact = false, showCaption = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun MeterBarRow(item: LiveSeries, barColor: Color, trackBg: Color, fg: Color, compact: Boolean, showCaption: Boolean = true) {
    val animLevel by animateFloatAsState(item.level.coerceIn(0f, 1f), tween(300), label = "mb")
    val barH = if (compact) 7.dp else 10.dp
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val iconRes = when (item.icon) {
                "claude", "codex", "antigravity" -> aiProviderIcon(item.icon).glyph
                null -> null
                else -> glyphOf(item.icon, null)
            }
            if (iconRes != null) {
                Ico(iconRes, tint = barColor, size = if (compact) 14.dp else 16.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(
                item.label,
                style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            val cap = item.caption
            if (cap != null && showCaption) {
                val capIcon = glyphOf(item.captionIcon, null)
                if (capIcon != null) {
                    Ico(capIcon, tint = fg.copy(alpha = 0.65f), size = 12.dp)
                    Spacer(Modifier.width(3.dp))
                }
                Text(
                    cap,
                    style = MaterialTheme.typography.labelSmall,
                    color = fg.copy(alpha = 0.65f),
                    maxLines = 1,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
            Text(
                item.valueText,
                style = (if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
                    .copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = fg,
                maxLines = 1,
            )
        }
        Spacer(Modifier.height(if (compact) 4.dp else 5.dp))
        Canvas(Modifier.fillMaxWidth().height(barH)) {
            val r = CornerRadius(size.height / 2f)
            drawRoundRect(trackBg, Offset.Zero, size, r)
            val fillW = (size.width * animLevel).coerceAtLeast(if (animLevel > 0.005f) size.height else 0f).coerceAtMost(size.width)
            if (fillW > 0f) drawRoundRect(barColor, Offset.Zero, Size(fillW, size.height), r)
            item.marker?.let { f ->
                val mx = size.width * f.coerceIn(0f, 1f)
                drawLine(fg.copy(alpha = 0.75f), Offset(mx, 0f), Offset(mx, size.height), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
            }
        }
    }
}

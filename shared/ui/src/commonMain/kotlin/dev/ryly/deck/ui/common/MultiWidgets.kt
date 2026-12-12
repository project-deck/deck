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
import dev.ryly.deck.data.Item
import dev.ryly.deck.data.LiveSeries
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.MetersStyle
import dev.ryly.deck.data.PanelArrange
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.SlotOp
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.kelvinToHex
import dev.ryly.deck.data.nowMs
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_auto_awesome
import dev.ryly.deck.res.ic_tune
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

// Curated composite widgets (v2):
// 1. PanelWidget  (Visual.Panel):  one optional primary control + concrete editable items (swatches & pills),
//                                  Side (h >= 2) / Strip (h == 1) / Below layouts, +N overflow popup.
// 2. MetersWidget (Visual.Meters): multi-source meter card combining any readable sources as Bars, Rings, or Graph.

private sealed interface PanelRowEntry {
    data class SwatchGroup(val presets: List<Item.Preset>) : PanelRowEntry
    data class Pill(val item: Item) : PanelRowEntry
}

private fun groupPanelItems(items: List<Item>): List<PanelRowEntry> {
    val out = mutableListOf<PanelRowEntry>()
    val swatches = mutableListOf<Item.Preset>()
    fun flushSwatches() {
        if (swatches.isEmpty()) return
        swatches.chunked(4).forEach { out += PanelRowEntry.SwatchGroup(it) }
        swatches.clear()
    }
    for (item in items) {
        if (item is Item.Preset && item.isSwatch) {
            swatches += item
        } else {
            flushSwatches()
            out += PanelRowEntry.Pill(item)
        }
    }
    flushSwatches()
    return out
}

/**
 * Estimates how many items fit in [Visual.Panel] at grid size [w] × [h] so the Inspector can tell
 * the user `"Shows X of Y at this size"` when overflow occurs.
 */
fun panelVisibleItemCount(w: Int, h: Int, items: List<Item>, hasMain: Boolean, arrange: PanelArrange): Int {
    if (items.isEmpty()) return 0
    if (hasMain && arrange == PanelArrange.AUTO && h == 1) {
        val maxTrailing = ((w - 2).coerceAtLeast(1) * 2).coerceAtMost(items.size)
        return if (items.size > maxTrailing) (maxTrailing - 1).coerceAtLeast(1) else items.size
    }
    val rowsAvail = when {
        hasMain && arrange == PanelArrange.BELOW -> ((h - 1).coerceAtLeast(1) * 2)
        else -> (h * 2).coerceAtLeast(2)
    }
    val grouped = groupPanelItems(items)
    val twoCol = (if (hasMain && arrange != PanelArrange.BELOW) w - 1 else w) >= 3
    var usedRows = 0
    var count = 0
    var i = 0
    while (i < grouped.size && usedRows < rowsAvail) {
        when (val g = grouped[i]) {
            is PanelRowEntry.SwatchGroup -> {
                usedRows++
                count += g.presets.size
                i++
            }
            is PanelRowEntry.Pill -> {
                usedRows++
                count++
                i++
                if (twoCol && i < grouped.size && grouped[i] is PanelRowEntry.Pill) {
                    count++
                    i++
                }
            }
        }
    }
    return count.coerceAtMost(items.size)
}

/** Finds the single nearest matching non-swatch [Item.Preset] id for [mainLive], if any. */
private fun activePresetId(items: List<Item>, mainLive: LiveState?): String? {
    mainLive ?: return null
    var bestId: String? = null
    var bestScore = Float.MAX_VALUE
    for (item in items) {
        if (item !is Item.Preset || item.isSwatch) continue
        val score: Float? = when {
            item.mode != null -> if (mainLive.hvacMode == item.mode) 0f else null
            item.off -> if (!mainLive.on) 0.01f else null
            !mainLive.on -> null
            else -> {
                var s = 0f
                var matched = false
                item.level?.let { lv ->
                    val diff = abs(mainLive.level - lv)
                    if (diff > 0.08f) continue
                    s += diff
                    matched = true
                }
                item.kelvin?.let { kv ->
                    val k = mainLive.kelvin ?: continue
                    val diff = abs(k - kv) / 3000f
                    if (abs(k - kv) > 350) continue
                    s += diff
                    matched = true
                }
                item.rgb?.let { rHex ->
                    if (!rHex.equals(mainLive.rgb, ignoreCase = true)) continue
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
internal fun PanelWidget(
    env: WidgetEnv,
    w: Widget,
    panel: Visual.Panel,
    colors: AccentColors,
    effectiveTone: Tone,
    enabled: Boolean,
    edit: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val main = panel.main
    val mainLive = main?.let { env.live(it) }
    val isBright = effectiveTone == Tone.BRIGHT
    val isFlat = effectiveTone == Tone.FLAT
    val cardBg = colors.container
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
        isFlat -> c.surfaceContainerHighest
        else -> colors.onContainer.copy(alpha = 0.10f)
    }
    val innerSliderColors = AccentColors(
        container = pillBg,
        onContainer = fg,
        fill = accent,
        onFill = onAccent,
    )

    val isStrip = main != null && panel.arrange == PanelArrange.AUTO && w.h == 1
    val isBelow = main != null && !isStrip && panel.arrange == PanelArrange.BELOW
    val isSide = main != null && !isStrip && !isBelow

    val matchedPreset = activePresetId(panel.items, mainLive)
    var showOverflow by remember { mutableStateOf(false) }

    fun fireItem(item: Item) {
        when (item) {
            is Item.Slot -> {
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
            is Item.Preset -> {
                val target = item.target ?: main ?: return
                env.act(w.id, target, SourceAction.SetPreset(item))
            }
        }
    }

    val title = w.look.label.ifBlank { mainLive?.label ?: main?.defaultTitle() ?: "Panel" }
    val mainCaps = mainLive?.caps ?: main?.staticCaps()
    val mainIsOff = mainLive != null && (mainLive.muted || (!mainLive.on && mainLive.level <= 0.001f))
    val mainIconTap: (() -> Unit)? = if (main != null && mainCaps?.hasIconTap == true) {
        { env.act(w.id, main, SourceAction.IconTap) }
    } else null
    val mainValueText = if (mainLive != null) {
        mainLive.formatSlider(mainLive.level, false) ?: "${(mainLive.level * 100f).roundToInt()}%"
    } else ""

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(enabled = enabled, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onLongClick = edit, onClick = {}),
    ) {
        when {
            isStrip && main != null && mainLive != null -> {
                val maxTrailing = ((maxWidth.value - 150f) / 48f).toInt().coerceAtLeast(1)
                val needMore = panel.items.size > maxTrailing
                val visible = if (needMore) panel.items.take((maxTrailing - 1).coerceAtLeast(1)) else panel.items
                val rest = if (needMore) panel.items.drop(visible.size) else emptyList()
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val sliderColors = innerSliderColors
                    TrackSlider(
                        value = mainLive.level.coerceIn(0f, 1f),
                        onValueChange = { env.act(w.id, main, SourceAction.SetLevel(it)) },
                        icon = sliderIconFor(w, main, mainLive),
                        colors = sliderColors,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        vertical = false,
                        enabled = enabled && mainLive.online,
                        showIcon = w.look.showIcon,
                        alwaysShowValue = false,
                        format = { f -> mainLive.formatSlider(f, false) ?: "${(f * 100f).roundToInt()}%" },
                        onIconTap = mainIconTap,
                        meter = env.meter(main),
                        label = null,
                        muted = mainIsOff,
                        showValueSlot = false,
                    )
                    if (visible.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            visible.forEach { item ->
                                StripItemButton(
                                    env = env,
                                    item = item,
                                    active = item.id == matchedPreset,
                                    accent = accent,
                                    onAccent = onAccent,
                                    pillBg = pillBg,
                                    fg = fg,
                                    enabled = enabled,
                                    onClick = { fireItem(item) },
                                )
                            }
                            if (rest.isNotEmpty()) {
                                OverflowCircleButton("+${rest.size}", pillBg, fg, enabled) { showOverflow = true }
                            }
                        }
                    }
                }
            }

            isSide && main != null && mainLive != null -> {
                val pad = 12.dp
                val sliderColW = if (w.w <= 2) (maxWidth * 0.36f).coerceIn(72.dp, 108.dp) else (maxWidth * 0.28f).coerceIn(78.dp, 114.dp)
                val showHeaderRow = panel.alwaysShowValue || w.look.showLabel
                val sliderColors = innerSliderColors

                Column(Modifier.fillMaxSize().padding(pad)) {
                    if (showHeaderRow) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.width(sliderColW), contentAlignment = Alignment.Center) {
                                if (panel.alwaysShowValue) {
                                    Text(
                                        mainValueText,
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                        color = fg,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            if (w.look.showLabel) {
                                Text(
                                    title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                                    color = fg,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(start = 2.dp),
                                )
                            }
                        }
                    }
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        Box(Modifier.width(sliderColW).fillMaxHeight()) {
                            if (panel.mainStyle == SliderLook.TRACK) {
                                TrackSlider(
                                    value = mainLive.level.coerceIn(0f, 1f),
                                    onValueChange = { env.act(w.id, main, SourceAction.SetLevel(it)) },
                                    icon = sliderIconFor(w, main, mainLive),
                                    colors = sliderColors,
                                    modifier = Modifier.fillMaxSize(),
                                    vertical = true,
                                    enabled = enabled && mainLive.online,
                                    showIcon = w.look.showIcon,
                                    alwaysShowValue = false,
                                    format = { f -> mainLive.formatSlider(f, false) ?: "${(f * 100f).roundToInt()}%" },
                                    onIconTap = mainIconTap,
                                    meter = env.meter(main),
                                    label = null,
                                    muted = mainIsOff,
                                    showValueSlot = false,
                                )
                            } else {
                                // Concentric inner radius: card 32 dp - 12 dp padding = 20 dp.
                                BigSlider(
                                    value = mainLive.level.coerceIn(0f, 1f),
                                    onValueChange = { env.act(w.id, main, SourceAction.SetLevel(it)) },
                                    icon = sliderIconFor(w, main, mainLive),
                                    colors = sliderColors,
                                    modifier = Modifier.fillMaxSize(),
                                    vertical = true,
                                    enabled = enabled && mainLive.online,
                                    corner = 20.dp,
                                    showIcon = w.look.showIcon,
                                    alwaysShowValue = false,
                                    handle = true,
                                    format = { f -> mainLive.formatSlider(f, false) ?: "${(f * 100f).roundToInt()}%" },
                                    onIconTap = mainIconTap,
                                    meter = env.meter(main),
                                    label = null,
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        PanelItemsArea(
                            env = env,
                            items = panel.items,
                            matchedPreset = matchedPreset,
                            accent = accent,
                            onAccent = onAccent,
                            pillBg = pillBg,
                            fg = fg,
                            cardBg = if (isFlat) c.background else cardBg,
                            enabled = enabled,
                            onFire = ::fireItem,
                            onOverflow = { showOverflow = true },
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                }
            }

            isBelow && main != null && mainLive != null -> {
                val pad = 12.dp
                val sliderColors = innerSliderColors
                Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (w.look.showLabel || panel.alwaysShowValue) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (w.look.showLabel) {
                                Text(title, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            } else Spacer(Modifier.weight(1f))
                            if (panel.alwaysShowValue) {
                                Text(
                                    mainValueText,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                                    color = fg,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(54.dp)) {
                        if (panel.mainStyle == SliderLook.TRACK) {
                            TrackSlider(
                                value = mainLive.level.coerceIn(0f, 1f),
                                onValueChange = { env.act(w.id, main, SourceAction.SetLevel(it)) },
                                icon = sliderIconFor(w, main, mainLive),
                                colors = sliderColors,
                                modifier = Modifier.fillMaxSize(),
                                vertical = false,
                                enabled = enabled && mainLive.online,
                                showIcon = w.look.showIcon,
                                alwaysShowValue = false,
                                format = { f -> mainLive.formatSlider(f, false) ?: "${(f * 100f).roundToInt()}%" },
                                onIconTap = mainIconTap,
                                meter = env.meter(main),
                                label = null,
                                muted = mainIsOff,
                                showValueSlot = false,
                            )
                        } else {
                            BigSlider(
                                value = mainLive.level.coerceIn(0f, 1f),
                                onValueChange = { env.act(w.id, main, SourceAction.SetLevel(it)) },
                                icon = sliderIconFor(w, main, mainLive),
                                colors = sliderColors,
                                modifier = Modifier.fillMaxSize(),
                                vertical = false,
                                enabled = enabled && mainLive.online,
                                corner = 20.dp,
                                showIcon = w.look.showIcon,
                                alwaysShowValue = false,
                                handle = true,
                                format = { f -> mainLive.formatSlider(f, false) ?: "${(f * 100f).roundToInt()}%" },
                                onIconTap = mainIconTap,
                                meter = env.meter(main),
                                label = null,
                            )
                        }
                    }
                    PanelItemsArea(
                        env = env,
                        items = panel.items,
                        matchedPreset = matchedPreset,
                        accent = accent,
                        onAccent = onAccent,
                        pillBg = pillBg,
                        fg = fg,
                        cardBg = if (isFlat) c.background else cardBg,
                        enabled = enabled,
                        onFire = ::fireItem,
                        onOverflow = { showOverflow = true },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            }

            else -> {
                // Main == null: button / scene group panel.
                Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (w.look.showLabel) {
                        Text(title, style = MaterialTheme.typography.titleMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (panel.items.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Ico(Res.drawable.ic_tune, tint = fg.copy(alpha = 0.45f), size = 28.dp)
                                Spacer(Modifier.height(4.dp))
                                Text("Add items", style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.6f))
                            }
                        }
                    } else {
                        PanelItemsArea(
                            env = env,
                            items = panel.items,
                            matchedPreset = matchedPreset,
                            accent = accent,
                            onAccent = onAccent,
                            pillBg = pillBg,
                            fg = fg,
                            cardBg = if (isFlat) c.background else cardBg,
                            enabled = enabled,
                            onFire = ::fireItem,
                            onOverflow = { showOverflow = true },
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    if (showOverflow && enabled) {
        Dialog(onDismissRequest = { showOverflow = false }) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
                Column(Modifier.padding(20.dp).width(320.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    groupPanelItems(panel.items).forEach { entry ->
                        when (entry) {
                            is PanelRowEntry.SwatchGroup -> Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            ) {
                                entry.presets.forEach { p ->
                                    SwatchDotButton(p, 38.dp, enabled = true) { fireItem(p); showOverflow = false }
                                }
                            }
                            is PanelRowEntry.Pill -> PanelItemPill(
                                env = env,
                                item = entry.item,
                                active = entry.item.id == matchedPreset,
                                accent = accent,
                                onAccent = onAccent,
                                pillBg = MaterialTheme.colorScheme.surfaceContainerHighest,
                                fg = MaterialTheme.colorScheme.onSurface,
                                enabled = true,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { fireItem(entry.item); showOverflow = false },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelItemsArea(
    env: WidgetEnv,
    items: List<Item>,
    matchedPreset: String?,
    accent: Color,
    onAccent: Color,
    pillBg: Color,
    fg: Color,
    cardBg: Color,
    enabled: Boolean,
    onFire: (Item) -> Unit,
    onOverflow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Text("No items", style = MaterialTheme.typography.labelMedium, color = fg.copy(alpha = 0.5f))
        }
        return
    }
    BoxWithConstraints(modifier) {
        val grouped = remember(items) { groupPanelItems(items) }
        val twoCol = maxWidth >= 230.dp
        val rowUnit = 46.dp
        val gap = 8.dp
        val maxRows = ((maxHeight + gap) / (rowUnit + gap)).toInt().coerceAtLeast(1)

        // Lay entries into visual rows.
        val visualRows = mutableListOf<List<PanelRowEntry>>()
        var idx = 0
        while (idx < grouped.size) {
            val e = grouped[idx]
            if (e is PanelRowEntry.Pill && twoCol && idx + 1 < grouped.size && grouped[idx + 1] is PanelRowEntry.Pill) {
                visualRows += listOf(e, grouped[idx + 1])
                idx += 2
            } else {
                visualRows += listOf(e)
                idx++
            }
        }

        val hasOverflow = visualRows.size > maxRows
        val shownRows = if (hasOverflow) visualRows.take((maxRows - 1).coerceAtLeast(1)) else visualRows
        val shownCount = shownRows.sumOf { row ->
            row.sumOf { e -> when (e) { is PanelRowEntry.SwatchGroup -> e.presets.size; is PanelRowEntry.Pill -> 1 } }
        }
        val hiddenCount = (items.size - shownCount).coerceAtLeast(0)

        val areaW = maxWidth
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically)) {
            shownRows.forEach { row ->
                if (row.size == 1 && row[0] is PanelRowEntry.SwatchGroup) {
                    val swatches = (row[0] as PanelRowEntry.SwatchGroup).presets
                    val dotSize = ((areaW - gap * (swatches.size - 1)) / swatches.size).coerceIn(28.dp, 36.dp)
                    Row(
                        Modifier.fillMaxWidth().height(42.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        swatches.forEach { p ->
                            SwatchDotButton(p, dotSize, enabled) { onFire(p) }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                        row.forEach { entry ->
                            val pill = (entry as PanelRowEntry.Pill).item
                            PanelItemPill(
                                env = env,
                                item = pill,
                                active = pill.id == matchedPreset,
                                accent = accent,
                                onAccent = onAccent,
                                pillBg = pillBg,
                                fg = fg,
                                enabled = enabled,
                                modifier = Modifier.weight(1f),
                                onClick = { onFire(pill) },
                            )
                        }
                    }
                }
            }
            if (hasOverflow && hiddenCount > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(36.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(pillBg)
                        .combinedClickable(enabled = enabled, onClick = onOverflow),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "+$hiddenCount more",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = fg.copy(alpha = 0.85f),
                    )
                }
            }
        }
    }
}

@Composable
private fun SwatchDotButton(
    preset: Item.Preset,
    dotSize: Dp,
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
    Box(Modifier.size(maxOf(dotSize, 42.dp)).then(tapMod), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(dotSize)
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clip(CircleShape)
                .background(color)
                .border(1.5.dp, borderCol, CircleShape),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PanelItemPill(
    env: WidgetEnv,
    item: Item,
    active: Boolean,
    accent: Color,
    onAccent: Color,
    pillBg: Color,
    fg: Color,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val slotLive = if (item is Item.Slot) env.live(item.source) else null
    val isActive = when (item) {
        is Item.Slot -> slotLive?.on == true
        is Item.Preset -> active
    }
    val bg by animateColorAsState(if (isActive) accent else pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "pillBg")
    val textCol by animateColorAsState(if (isActive) onAccent else fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "pillFg")
    val label = item.label.ifBlank {
        when (item) {
            is Item.Slot -> slotLive?.label ?: item.source.defaultTitle()
            is Item.Preset -> when {
                item.off -> "Off"
                item.mode != null -> item.mode!!.replace('_', ' ').replaceFirstChar { it.uppercase() }
                item.level != null -> "${(item.level!! * 100f).roundToInt()}%"
                item.kelvin != null -> "${item.kelvin}K"
                else -> "Preset"
            }
        }
    }
    Row(
        modifier
            .height(42.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .combinedClickable(enabled = enabled && (slotLive?.online != false), onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        when (item) {
            is Item.Preset -> {
                val dotHex = item.rgb ?: item.kelvin?.let(::kelvinToHex)
                if (dotHex != null) {
                    val dotColor = Color(parseHex(dotHex) ?: 0xFFFFF1E0.toInt())
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(1.dp, textCol.copy(alpha = 0.25f), CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                } else if (item.glyph != null) {
                    glyphOf(item.glyph, null)?.let {
                        Ico(it, tint = textCol, size = 16.dp)
                        Spacer(Modifier.width(6.dp))
                    }
                }
            }
            is Item.Slot -> {
                val icon = glyphOf(item.glyph, null) ?: sourceGlyph(item.source, slotLive?.icon)
                Ico(icon, tint = textCol, size = 18.dp)
                Spacer(Modifier.width(8.dp))
            }
        }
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
private fun StripItemButton(
    env: WidgetEnv,
    item: Item,
    active: Boolean,
    accent: Color,
    onAccent: Color,
    pillBg: Color,
    fg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    if (item is Item.Preset && item.isSwatch) {
        SwatchDotButton(item, 32.dp, enabled, onClick)
        return
    }
    val slotLive = if (item is Item.Slot) env.live(item.source) else null
    val isActive = if (item is Item.Slot) slotLive?.on == true else active
    val bg by animateColorAsState(if (isActive) accent else pillBg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "sb")
    val tint by animateColorAsState(if (isActive) onAccent else fg, MaterialTheme.motionScheme.fastEffectsSpec(), label = "sf")
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg)
            .combinedClickable(enabled = enabled && (slotLive?.online != false), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        when (item) {
            is Item.Slot -> Ico(glyphOf(item.glyph, null) ?: sourceGlyph(item.source, slotLive?.icon), tint = tint, size = 18.dp)
            is Item.Preset -> {
                val hex = item.rgb ?: item.kelvin?.let(::kelvinToHex)
                if (hex != null) {
                    Box(Modifier.size(16.dp).clip(CircleShape).background(Color(parseHex(hex) ?: 0xFFFFF1E0.toInt())))
                } else {
                    Text(
                        item.label.take(3).ifBlank { item.level?.let { "${(it * 100f).roundToInt()}" } ?: "•" },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = tint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OverflowCircleButton(text: String, bg: Color, fg: Color, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(bg).combinedClickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold), color = fg, maxLines = 1)
    }
}

// --- Multi-source Meters card (Visual.Meters) ----------------------------------------------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MetersWidget(
    env: WidgetEnv,
    w: Widget,
    meters: Visual.Meters,
    colors: AccentColors,
    effectiveTone: Tone,
    enabled: Boolean,
    edit: () -> Unit,
    overrideSeries: List<LiveSeries>? = null,
) {
    val c = MaterialTheme.colorScheme
    val isBright = effectiveTone == Tone.BRIGHT
    val isFlat = effectiveTone == Tone.FLAT
    val cardBg = colors.container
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

    // Read live state for every concrete Item.Slot inside this Meters card.
    val now = nowMs()
    val series: List<LiveSeries> = overrideSeries ?: meters.items.map { slot ->
        val raw = env.live(slot.source)
        val live = raw.withTimes(now, env.clock24)
        val deckSrc = slot.source as? Source.Deck
        val isBattery = deckSrc?.what == DeckControl.BATTERY
        val level = if (isBattery) (live.battery / 100f).coerceIn(0f, 1f) else live.level.coerceIn(0f, 1f)
        val valueStr = when {
            isBattery -> "${live.battery}%"
            !live.hasValue -> "—"
            live.valueText != null -> live.valueText!!
            else -> "${(level * 100f).roundToInt()}%"
        }
        val title = slot.label.ifBlank { live.label ?: slot.source.defaultTitle() }
        LiveSeries(
            label = title,
            level = level,
            valueText = valueStr,
            caption = live.caption,
            icon = slot.glyph ?: live.icon,
            color = slot.color ?: live.color,
            marker = if (meters.showPace) live.marker else null,
            history = live.history,
            spanMs = live.spanMs,
            until = live.until,
            pace = if (meters.showPace) live.pace else null,
        )
    }

    val palette = listOf(accent, c.secondary, c.tertiary, c.primary)
    var showOverflow by remember { mutableStateOf(false) }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(32.dp))
            .background(cardBg)
            .combinedClickable(enabled = enabled, indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, onLongClick = edit, onClick = {}),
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

        val pad = if (min(maxWidth.value, maxHeight.value) < 160f) 12.dp else 16.dp
        val cardTitle = w.look.label.takeIf { w.look.showLabel && it.isNotBlank() }

        when (meters.style) {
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
                            MeterBarRow(item, col, trackBg, fg, compact = visible.size >= 4)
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
                        MeterBarRow(item, col, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface, compact = false)
                    }
                }
            }
        }
    }
}

@Composable
private fun MeterBarRow(item: LiveSeries, barColor: Color, trackBg: Color, fg: Color, compact: Boolean) {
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
            if (cap != null && !compact) {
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

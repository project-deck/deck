package dev.ryly.deck.ui.common

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.COLOR_PRESETS
import dev.ryly.deck.data.Caps
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.StackItem
import dev.ryly.deck.data.kelvinToHex
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_check
import dev.ryly.deck.res.ic_delete
import dev.ryly.deck.res.ic_g_auto_awesome
import dev.ryly.deck.res.ic_play_arrow
import kotlin.math.roundToInt

/**
 * Shared editor for a [StackItem.Preset] (used by both the deck's popup and the desktop editor).
 * Supports Brightness/Level, Kelvin color temperature gradient, RGB color swatches,
 * "Use current" (captures live state), and "Try" (live preview on the device).
 */
@Composable
fun PresetEditorContent(
    initial: StackItem.Preset,
    targetCaps: Caps,
    liveState: LiveState?,
    onSave: (StackItem.Preset) -> Unit,
    onCancel: () -> Unit,
    onTry: ((StackItem.Preset) -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    var label by remember(initial) { mutableStateOf(initial.label) }
    var off by remember(initial) { mutableStateOf(initial.off) }
    var useLevel by remember(initial) { mutableStateOf(initial.level != null) }
    var level by remember(initial) { mutableStateOf(initial.level ?: 0.8f) }
    var useKelvin by remember(initial) { mutableStateOf(initial.kelvin != null) }
    var kelvin by remember(initial) { mutableStateOf(initial.kelvin ?: 2700) }
    var useRgb by remember(initial) { mutableStateOf(initial.rgb != null) }
    var rgb by remember(initial) { mutableStateOf(initial.rgb ?: "#FF9800") }

    fun currentPreset(): StackItem.Preset = initial.copy(
        label = label.trim(),
        off = off,
        level = if (!off && useLevel) level.coerceIn(0.01f, 1f) else null,
        kelvin = if (!off && useKelvin && !useRgb) kelvin.coerceIn(1800, 6500) else null,
        rgb = if (!off && useRgb) rgb else null,
    )

    val previewHex = when {
        !off && useRgb -> rgb
        !off && useKelvin -> kelvinToHex(kelvin)
        else -> null
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        // Header preview & quick actions ("Use current" + "Try").
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (previewHex != null) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(Color(parseHex(previewHex) ?: 0xFFFFF1E0.toInt()))
                        .border(1.dp, c.outlineVariant, CircleShape),
                )
            }
            Text(
                if (currentPreset().isSwatch) "Shows as a color swatch dot" else "Shows as a pill button",
                style = MaterialTheme.typography.bodySmall,
                color = c.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (liveState != null && liveState.online) {
                FilledTonalButton(
                    onClick = {
                        off = !liveState.on
                        if (!off) {
                            if (targetCaps.level) {
                                useLevel = true
                                level = liveState.level.coerceIn(0.05f, 1f)
                            }
                            if (targetCaps.kelvin && liveState.kelvin != null) {
                                useKelvin = true
                                useRgb = false
                                kelvin = liveState.kelvin!!.coerceIn(1800, 6500)
                            } else if (targetCaps.color && liveState.rgb != null) {
                                useRgb = true
                                useKelvin = false
                                rgb = liveState.rgb!!
                            }
                        }
                    },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Ico(Res.drawable.ic_g_auto_awesome, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Use current")
                }
            }
            if (onTry != null) {
                FilledTonalButton(
                    onClick = { onTry(currentPreset()) },
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Ico(Res.drawable.ic_play_arrow, size = 16.dp)
                    Spacer(Modifier.width(4.dp))
                    Text("Try")
                }
            }
        }

        OutlinedTextField(
            value = label,
            onValueChange = { if (it.length <= 24) label = it },
            label = { Text("Label (blank for swatch)") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        )

        // Turn off toggle.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Turn off", style = MaterialTheme.typography.bodyLarge, color = c.onSurface, modifier = Modifier.weight(1f))
            Switch(checked = off, onCheckedChange = { off = it })
        }

        if (!off && targetCaps.level) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (targetCaps.kelvin || targetCaps.color) "Brightness" else "Level",
                        style = MaterialTheme.typography.bodyLarge,
                        color = c.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (useLevel) {
                        Text(
                            "${(level * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                            color = c.primary,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                    }
                    Switch(checked = useLevel, onCheckedChange = { useLevel = it })
                }
                if (useLevel) {
                    Slider(
                        value = level,
                        onValueChange = { level = it },
                        valueRange = 0.01f..1f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (!off && targetCaps.kelvin) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Color temperature", style = MaterialTheme.typography.bodyLarge, color = c.onSurface, modifier = Modifier.weight(1f))
                    if (useKelvin && !useRgb) {
                        Text(
                            "${kelvin}K",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                            color = c.primary,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                    }
                    Switch(
                        checked = useKelvin && !useRgb,
                        onCheckedChange = {
                            useKelvin = it
                            if (it) useRgb = false
                        },
                    )
                }
                if (useKelvin && !useRgb) {
                    Spacer(Modifier.height(6.dp))
                    Canvas(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape)) {
                        drawRoundRect(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFFFF8A3C),
                                    Color(0xFFFFC68A),
                                    Color(0xFFFFF1E0),
                                    Color(0xFFCEE4FF),
                                    Color(0xFFB2D4FF),
                                ),
                            ),
                            cornerRadius = CornerRadius(size.height / 2f),
                        )
                    }
                    Slider(
                        value = kelvin.toFloat(),
                        onValueChange = { kelvin = ((it / 100f).roundToInt() * 100).coerceIn(1800, 6500) },
                        valueRange = 1800f..6500f,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        if (!off && targetCaps.color) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(c.surfaceContainerHigh).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Color", style = MaterialTheme.typography.bodyLarge, color = c.onSurface, modifier = Modifier.weight(1f))
                    Switch(
                        checked = useRgb,
                        onCheckedChange = {
                            useRgb = it
                            if (it) useKelvin = false
                        },
                    )
                }
                if (useRgb) {
                    val palette = COLOR_PRESETS.map { hex(it) }
                    BalancedSwatchGrid(
                        items = palette,
                        preferredSize = 36.dp,
                        minSize = 32.dp,
                        gap = 8.dp,
                    ) { hexStr, sz ->
                        val selected = rgb.equals(hexStr, ignoreCase = true)
                        Box(
                            Modifier
                                .size(sz)
                                .clip(CircleShape)
                                .background(Color(parseHex(hexStr) ?: 0xFFFFFFFF.toInt()))
                                .then(if (selected) Modifier.border(2.5.dp, c.onSurface, CircleShape) else Modifier)
                                .clickable { rgb = hexStr },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) Ico(Res.drawable.ic_check, tint = Color.Black, size = 16.dp)
                        }
                    }
                }
            }
        }

        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onDelete != null) {
                FilledTonalButton(
                    onClick = onDelete,
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = c.errorContainer, contentColor = c.onErrorContainer),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Ico(Res.drawable.ic_delete, size = 18.dp)
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = { onSave(currentPreset()) }, shapes = ButtonDefaults.shapes()) {
                Text("Save")
            }
        }
    }
}

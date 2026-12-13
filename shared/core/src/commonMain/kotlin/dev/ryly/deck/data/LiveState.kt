package dev.ryly.deck.data

import dev.ryly.deck.web.Drawing
import dev.ryly.deck.web.ViewState
import dev.ryly.deck.web.colorKey
import dev.ryly.deck.web.formatNumber
import dev.ryly.deck.web.parseDrawing
import kotlin.math.roundToInt

// Unified, Compose-stable, JSON-free live state produced by every Integration.
// Web endpoints and plugins keep using ViewState as their JSON wire DTO, mapped once here.

enum class ValueFormat { NUMBER, DURATION }

enum class LevelCurve { LINEAR, BACKLIGHT_255, VOLUME_STEPS, OBS_DB, DURATION_MS }

/** One series inside a multi-series meter card (from a web endpoint's ViewState.series or synthesized from slots). */
data class LiveSeries(
    val label: String,
    val level: Float,
    val valueText: String,
    val caption: String? = null,
    val captionIcon: String? = null,
    val icon: String? = null,
    val color: String? = null,
    val marker: Float? = null,
    val history: Series? = null,
    val spanMs: Long? = null,
    val until: Long? = null,
    val pace: Pair<Float, Float>? = null,
)

/** One dynamic chip sent by a web endpoint's ViewState.chips. */
data class LiveChip(
    val id: String,
    val label: String,
    val icon: String? = null,
    val active: Boolean = false,
    val color: String? = null,
)

/**
 * Everything a widget or composite item shows from its live [Source].
 * Pure data (no lambdas, no JsonElement, no Compose ImageBitmap) for Compose stability.
 */
data class LiveState(
    val online: Boolean = true,
    val disabled: Boolean = false,
    val problem: Boolean = false,
    val hasValue: Boolean = true,
    val on: Boolean = false,
    val muted: Boolean = false,
    /** Normalized 0..1 level for sliders and meters. */
    val level: Float = 0f,
    /** Raw numeric value (in source units), when available. */
    val value: Double? = null,
    val min: Double = 0.0,
    val max: Double = 100.0,
    val step: Double? = null,
    val unit: String? = null,
    val valueFormat: ValueFormat = ValueFormat.NUMBER,
    /** Preformatted value text (e.g. "-6.2 dB", "21.5 °C"), or null to format from level/value. */
    val valueText: String? = null,
    val levelCurve: LevelCurve = LevelCurve.LINEAR,
    /** Maximum raw step for [LevelCurve.VOLUME_STEPS], or duration ms for [LevelCurve.DURATION_MS]. */
    val curveScale: Long = 0L,
    val label: String? = null,
    val caption: String? = null,
    val captionIcon: String? = null,
    /** Material Symbols name, provider key, or drawable name. */
    val icon: String? = null,
    val iconOff: String? = null,
    /** Validated widget color key (role or "#RRGGBB"). */
    val color: String? = null,
    val tone: Tone? = null,
    val fillDir: FillDir? = null,
    val progressLook: ProgressLook? = null,
    /** Normalized 0..1 target/pace marker line on progress widgets. */
    val marker: Float? = null,
    val history: Series? = null,
    val spanMs: Long? = null,
    val pace: Pair<Float, Float>? = null,
    val until: Long? = null,
    val since: Long? = null,
    val confirm: Boolean? = null,
    /** True if the source supports hold-to-press (press on down, release on up). */
    val holds: Boolean = false,
    /** True if the source can respond to slider value drags (e.g. seekable progress). */
    val seekable: Boolean = false,
    /** True if the source has a custom icon-tap action (e.g. web onIconPress). */
    val hasIconAction: Boolean = false,
    /** Parsed drawing commands for [Visual.Drawing]. */
    val drawing: Drawing? = null,
    /** Battery charging state. */
    val plugged: Boolean = false,
    /** Battery percent 0..100. */
    val battery: Int = 0,
    /** HA light live color temperature in Kelvin (for preset matching & "Use current"). */
    val kelvin: Int? = null,
    /** HA light live RGB hex "#RRGGBB" (for preset matching & "Use current"). */
    val rgb: String? = null,
    /** HA climate active mode (for preset matching). */
    val hvacMode: String? = null,
    /** Clock fields (populated for [Visual.Clock]). */
    val time: String = "",
    val ampm: String = "",
    val date: String = "",
    /** Dynamic multi-series data from a web/plugin endpoint. */
    val series: List<LiveSeries> = emptyList(),
    /** Dynamic chips from a web/plugin endpoint. */
    val chips: List<LiveChip> = emptyList(),
    /** Runtime-refined capabilities (e.g. from HA entity attributes or Web ViewState). */
    val caps: Caps? = null,
    /** Add widget preview label (shown small on controls that normally hide labels). */
    val previewLabel: String? = null,
) {
    /** Formats a normalized slider position [f] (0..1) into display text, or null to use default %. */
    fun formatSlider(f: Float, absolute: Boolean): String? = when (levelCurve) {
        LevelCurve.BACKLIGHT_255 -> if (absolute) "${(f * f * 255f).roundToInt().coerceIn(1, 255)}" else null
        LevelCurve.VOLUME_STEPS -> if (absolute && curveScale > 0L) "${(f * curveScale).roundToInt()}" else null
        LevelCurve.OBS_DB -> dev.ryly.deck.protocol.formatDb(dev.ryly.deck.protocol.obsFaderToDb(f))
        LevelCurve.DURATION_MS -> if (curveScale > 0L) formatDurationMs((f * curveScale).toLong()) else null
        LevelCurve.LINEAR -> {
            if (valueFormat == ValueFormat.DURATION) {
                formatDurationMs((denormalize(f) * 1000.0).toLong())
            } else if (unit != null || min != 0.0 || max != 100.0) {
                val raw = denormalize(f)
                val num = formatNumber(raw)
                val u = unit?.trim().orEmpty()
                when {
                    u.isEmpty() -> num
                    u == "%" || u == "°" -> "$num$u"
                    else -> "$num $u"
                }
            } else null
        }
    }

    /** Converts a normalized 0..1 fraction back to source units (snapped to [step] if set). */
    fun denormalize(fraction: Float): Double {
        val raw = min + fraction.coerceIn(0f, 1f) * (max - min)
        val s = step?.takeIf { it > 0.0 } ?: return raw
        return (kotlin.math.round((raw - min) / s) * s + min).coerceIn(minOf(min, max), maxOf(min, max))
    }
}

/** Formats milliseconds as "m:ss" or "h:mm:ss". */
fun formatDurationMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val ss = s.toString().padStart(2, '0')
    return if (h > 0L) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}

/**
 * Single adapter from the JSON wire DTO [ViewState] (web endpoints, plugins, HA templates) into
 * the typed in-memory [LiveState].
 */
fun ViewState?.toLiveState(
    source: Source,
    online: Boolean = true,
    problem: Boolean = false,
): LiveState {
    val web = source as? Source.Web
    val ha = source as? Source.Ha
    val v = this
    if (v == null) {
        return LiveState(
            online = online,
            problem = problem,
            hasValue = false,
            icon = web?.defaultIcon,
            confirm = web?.defaultConfirm?.takeIf { it },
            holds = web?.onRelease != null,
            seekable = web?.onValue != null,
            hasIconAction = web?.onIconPress != null,
            min = web?.min ?: ha?.min ?: 0.0,
            max = web?.max ?: ha?.max ?: 100.0,
            step = web?.step,
            unit = web?.unit ?: ha?.unit,
        )
    }
    val min = v.min ?: web?.min ?: ha?.min ?: 0.0
    val max = v.max ?: web?.max ?: ha?.max ?: 100.0
    val span = (max - min).takeIf { it != 0.0 } ?: 100.0
    val norm = v.value?.let { ((it - min) / span).toFloat().coerceIn(0f, 1f) } ?: 0f
    val fmt = if (v.format.equals("duration", ignoreCase = true)) ValueFormat.DURATION else ValueFormat.NUMBER
    val unit = v.unit ?: web?.unit ?: ha?.unit
    val step = v.step ?: web?.step

    val hist = v.history?.takeIf { it.isNotEmpty() }?.let { pairs ->
        Series(
            t = pairs.mapNotNull { it.getOrNull(0)?.toLong() },
            v = pairs.mapNotNull { it.getOrNull(1)?.toFloat() },
        ).takeIf { it.size == pairs.size && it.size > 0 }
    }
    val pacePair = v.pace?.takeIf { it.size == 2 }?.let { it[0].toFloat() to it[1].toFloat() }
    val markerNorm = v.marker?.let { ((it - min) / span).toFloat().coerceIn(0f, 1f) }

    val valueStr = v.value?.let { raw ->
        if (fmt == ValueFormat.DURATION) formatDurationMs((raw * 1000.0).toLong())
        else {
            val num = formatNumber(raw)
            val u = unit?.trim().orEmpty()
            when {
                u.isEmpty() -> num
                u == "%" || u == "°" -> "$num$u"
                else -> "$num $u"
            }
        }
    }

    val mappedSeries = v.series.orEmpty().map { s ->
        val sMin = s.min ?: 0.0
        val sMax = s.max ?: 100.0
        val sSpan = (sMax - sMin).takeIf { it != 0.0 } ?: 100.0
        val sNorm = ((s.value - sMin) / sSpan).toFloat().coerceIn(0f, 1f)
        val sNum = formatNumber(s.value)
        val sUnit = s.unit?.trim().orEmpty()
        val sText = when {
            sUnit.isEmpty() -> sNum
            sUnit == "%" || sUnit == "°" -> "$sNum$sUnit"
            else -> "$sNum $sUnit"
        }
        val sHist = s.history?.takeIf { it.isNotEmpty() }?.let { pairs ->
            Series(
                t = pairs.mapNotNull { it.getOrNull(0)?.toLong() },
                v = pairs.mapNotNull { it.getOrNull(1)?.toFloat() },
            ).takeIf { it.size == pairs.size }
        }
        LiveSeries(
            label = s.label,
            level = sNorm,
            valueText = sText,
            caption = s.caption,
            icon = s.icon,
            color = colorKey(s.color),
            marker = s.marker?.let { ((it - sMin) / sSpan).toFloat().coerceIn(0f, 1f) },
            history = sHist,
            spanMs = s.span,
            until = s.until,
            pace = s.pace?.takeIf { it.size == 2 }?.let { it[0].toFloat() to it[1].toFloat() },
        )
    }

    val mappedChips = v.chips.orEmpty().map { ch ->
        LiveChip(ch.id, ch.label, icon = ch.icon, active = ch.active, color = colorKey(ch.color))
    }

    val parsedDrawing = v.draw?.let { parseDrawing(it, mutableListOf()) }
    val parsedFill = when (v.fill?.lowercase()) {
        "up" -> FillDir.UP
        "down" -> FillDir.DOWN
        "left" -> FillDir.LEFT
        "right" -> FillDir.RIGHT
        else -> null
    }
    val parsedLook = v.look?.let { ProgressLook.of(it) }
    val parsedTone = when (v.style?.lowercase()) {
        "bright" -> Tone.BRIGHT
        "dim" -> Tone.DIM
        "flat" -> Tone.FLAT
        else -> null
    }

    return LiveState(
        online = online,
        disabled = v.enabled == false,
        problem = problem,
        hasValue = v.value != null || mappedSeries.isNotEmpty(),
        on = v.on ?: false,
        muted = v.muted ?: false,
        level = norm,
        value = v.value,
        min = min,
        max = max,
        step = step,
        unit = unit,
        valueFormat = fmt,
        valueText = valueStr,
        label = v.label,
        caption = v.caption,
        captionIcon = v.captionIcon,
        icon = v.icon ?: web?.defaultIcon,
        iconOff = v.iconOff,
        color = colorKey(v.color),
        tone = parsedTone,
        fillDir = parsedFill,
        progressLook = parsedLook,
        marker = markerNorm,
        history = hist,
        spanMs = v.span,
        pace = pacePair,
        until = v.until,
        since = v.since,
        confirm = v.confirm ?: web?.defaultConfirm?.takeIf { it },
        holds = v.onRelease != null || web?.onRelease != null,
        seekable = v.onValue != null || web?.onValue != null,
        hasIconAction = v.onIconPress != null || web?.onIconPress != null,
        drawing = parsedDrawing,
        kelvin = v.kelvin,
        rgb = colorKey(v.rgb),
        hvacMode = v.mode,
        series = mappedSeries,
        chips = mappedChips,
    )
}

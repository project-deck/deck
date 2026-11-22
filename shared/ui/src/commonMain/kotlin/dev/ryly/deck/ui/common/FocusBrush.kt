package dev.ryly.deck.ui.common

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb

/**
 * Rotating sweep gradient normalized to [bounds] so wide rows/pills and squares sweep smoothly
 * around the perimeter without pinching. Includes a bright crest that intensifies on focus gain.
 */
internal fun focusSweepBrush(scheme: ColorScheme, angleDeg: Float, shine: Float, bounds: Size): Brush {
    val dark = scheme.isDark
    val crest = lerp(scheme.primary, Color.White, (if (dark) 0.25f else 0.35f) + (if (dark) 0.55f else 0.45f) * shine)
    val deep = if (dark) lerp(scheme.tertiary, scheme.primaryContainer, 0.42f) else lerp(scheme.tertiary, scheme.onPrimaryContainer, 0.28f)
    val colors = intArrayOf(
        crest.toArgb(),
        lerp(scheme.primary, crest, 0.35f).toArgb(),
        scheme.primary.toArgb(),
        deep.toArgb(),
        scheme.tertiary.toArgb(),
        lerp(scheme.tertiary, crest, 0.35f).toArgb(),
        crest.toArgb(),
    )
    return object : ShaderBrush() {
        override fun createShader(size: Size): Shader = sweepShader(colors, FOCUS_STOPS, angleDeg, bounds)
    }
}

/** A sweep gradient around (0,0), rotated by [angleDeg], then scaled to and centered in [bounds]. */
internal expect fun sweepShader(colors: IntArray, stops: FloatArray, angleDeg: Float, bounds: Size): Shader

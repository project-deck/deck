package dev.ryly.deck.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.SweepGradientShader

/**
 * Compose's desktop Shader has no local matrix, so this is a static sweep around the center (focus
 * rings only show with keyboard focus on the desktop).
 */
internal actual fun sweepShader(colors: IntArray, stops: FloatArray, angleDeg: Float, bounds: Size): Shader {
    return SweepGradientShader(Offset(bounds.width / 2f, bounds.height / 2f), colors.map { Color(it) }, stops.toList())
}

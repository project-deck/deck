package dev.ryly.deck.ui.common

import android.graphics.Matrix
import android.graphics.SweepGradient
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shader

internal actual fun sweepShader(colors: IntArray, stops: FloatArray, angleDeg: Float, bounds: Size): Shader =
    SweepGradient(0f, 0f, colors, stops).apply {
        setLocalMatrix(
            Matrix().apply {
                postRotate(angleDeg)
                postScale((bounds.width / 2f).coerceAtLeast(1f), (bounds.height / 2f).coerceAtLeast(1f))
                postTranslate(bounds.width / 2f, bounds.height / 2f)
            },
        )
    }

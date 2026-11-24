package dev.ryly.deck.ui

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.ryly.deck.data.UI_SCALE_MIN
import dev.ryly.deck.data.UI_SCALE_STEP
import kotlin.math.roundToInt

/**
 * How big Deck draws itself. At 100% UI scale the screen fits a [BOX_W] × [BOX_H] dp box: the
 * RP5's 1920 × 1080 screen. On other shapes the box is as big as fits, and the screen around it
 * is extra room: Home, All apps, Gallery and Settings keep to the box ([Letterbox]), and Deck
 * mode fills the screen with more cells. The system's display size and font size don't matter.
 */
object UiScale {
    const val BOX_W = 1032f
    const val BOX_H = 581f

    /** The screen's long and short side in px. Deck is always landscape. */
    fun screenPx(context: Context): Pair<Int, Int> {
        val b = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return maxOf(b.width(), b.height()) to minOf(b.width(), b.height())
    }

    /** Px per dp at [scale]. */
    fun density(longPx: Int, shortPx: Int, scale: Float): Float =
        minOf(shortPx / BOX_H, longPx / BOX_W) * scale

    /** The screen in dp at [scale], long side first. */
    fun screenDp(context: Context, scale: Float): Pair<Float, Float> {
        val (l, s) = screenPx(context)
        val d = density(l, s, scale)
        return l / d to s / d
    }

    /**
     * The scale a fresh install starts at: 100%, except on screens physically bigger than the
     * RP5's, which get a smaller one so things stay about the same size in the hand (and Deck
     * mode gets more cells). Physical size comes from the screen's stock Android density; the
     * DPI a screen reports is often wrong (the RP5 says 319 for about 400).
     */
    fun suggested(context: Context): Float {
        val (_, shortPx) = screenPx(context)
        val shortStockDp = shortPx * DisplayMetrics.DENSITY_DEFAULT.toFloat() / DisplayMetrics.DENSITY_DEVICE_STABLE
        if (shortStockDp <= REFERENCE_STOCK_DP) return 1f
        return snap(REFERENCE_STOCK_DP / shortStockDp)
    }

    /** [scale] rounded to the nearest step. */
    fun snap(scale: Float): Float =
        ((scale / UI_SCALE_STEP).roundToInt() * UI_SCALE_STEP).coerceAtLeast(UI_SCALE_MIN)

    fun label(scale: Float) = "${(scale * 100).roundToInt()}%"

    /** The RP5's short side in stock dp (1080 px at 360 dpi). */
    private const val REFERENCE_STOCK_DP = 480f
}

/**
 * Keeps [content] to the shape of the 100% box ([UiScale]), centered, so it lays out the same
 * on any screen. [background] fills the rest of the screen; without it, what's behind shows.
 */
@Composable
fun Letterbox(background: Color? = null, content: @Composable () -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxSize().then(if (background != null) Modifier.background(background) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val ratio = UiScale.BOX_W / UiScale.BOX_H
        val w = minOf(maxWidth, maxHeight * ratio)
        val h = minOf(maxHeight, maxWidth / ratio)
        Box(Modifier.size(w, h)) { content() }
    }
}

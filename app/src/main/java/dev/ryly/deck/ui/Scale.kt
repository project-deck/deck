package dev.ryly.deck.ui

import android.content.Context
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ryly.deck.data.UI_SCALE_MAX
import dev.ryly.deck.data.UI_SCALE_MIN
import dev.ryly.deck.data.UI_SCALE_STEP
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import dev.ryly.deck.ui.common.Edge

/**
 * How big Deck draws itself. At 100% UI scale the screen fits a [BOX_W] × [BOX_H] dp box: the
 * RP5's 1920 × 1080 screen. On other shapes the box is as big as fits, and the screen around it
 * is extra room: Home, All apps, Gallery and Settings pad their content into the box ([Edge]),
 * and Deck mode fills the screen with more cells. The system's display size and font size don't matter.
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

    /**
     * The scales this screen allows. The top is where the screen is still [MIN_W] × [MIN_H] dp,
     * the smallest Home, Settings and the wizard are laid out for: 125% on the RP5.
     */
    fun range(context: Context): ClosedFloatingPointRange<Float> {
        val (l, s) = screenPx(context)
        val d = density(l, s, 1f)
        val fit = minOf(l / d / MIN_W, s / d / MIN_H)
        val max = (floor(fit / UI_SCALE_STEP + 0.001f) * UI_SCALE_STEP).coerceIn(1f, UI_SCALE_MAX)
        return UI_SCALE_MIN..max
    }

    /** [scale] moved [d] steps, or null at the end of [range]. */
    fun step(scale: Float, d: Int, range: ClosedFloatingPointRange<Float>): Float? =
        snap(scale + d * UI_SCALE_STEP).coerceIn(range).takeIf { abs(it - scale) > UI_SCALE_STEP / 2 }

    /** [scale] rounded to the nearest step. */
    fun snap(scale: Float): Float =
        ((scale / UI_SCALE_STEP).roundToInt() * UI_SCALE_STEP).coerceAtLeast(UI_SCALE_MIN)

    fun label(scale: Float) = "${(scale * 100).roundToInt()}%"

    private const val MIN_W = 820f
    private const val MIN_H = 460f

    /** The RP5's short side in stock dp (1080 px at 360 dpi). */
    private const val REFERENCE_STOCK_DP = 480f
}

/** [Edge] for a [longPx] × [shortPx] screen at [scale]. */
fun edgeFor(longPx: Int, shortPx: Int, scale: Float): Edge {
    val density = UiScale.density(longPx, shortPx, scale)
    val ratio = UiScale.BOX_W / UiScale.BOX_H
    val boxW = minOf(longPx.toFloat(), shortPx * ratio)
    val boxH = minOf(shortPx.toFloat(), longPx / ratio)
    return Edge(((longPx - boxW) / 2f / density).dp, ((shortPx - boxH) / 2f / density).dp, 1f / scale)
}

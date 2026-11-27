package dev.ryly.deck.tv

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * DeckTV's Word clock screen saver: an 11×10 grid of letters where the words that tell the time
 * light up ("IT IS HALF PAST TEN") and the rest stay faint over pure OLED black. Moves to a new
 * spot every minute with a slow crossfade so nothing burns in, and stays completely idle between
 * minute ticks.
 */
@Composable
fun WordClockSaver(o: WordClockOptions) {
    // A new random color each time it starts: this is forgotten while it's hidden.
    val hue = remember { if (o.customColor) o.hue else Random.nextFloat() * 360f }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var spot by remember { mutableStateOf(randomWordSpot()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
            now = System.currentTimeMillis()
            spot = nextWordSpot(spot)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = SIDE, vertical = TOP)) {
        AnimatedContent(
            spot to now,
            Modifier.fillMaxSize(),
            transitionSpec = { fadeIn(tween(1500)) togetherWith fadeOut(tween(1500)) },
            label = "wordClock",
        ) { (s, t) ->
            Box(Modifier.fillMaxSize()) {
                WordClockFace(o, clockTint(hue), t, Modifier.align(s))
            }
        }
    }
}

/**
 * The Word clock in the Screen savers screen: below the saver cards while browsing them, or at
 * the top while its options are open under it. Without Custom color, it cycles hues every few seconds.
 */
@Composable
fun WordClockPreview(o: WordClockOptions, top: Boolean) {
    var randomHue by remember { mutableFloatStateOf(Random.nextFloat() * 360f) }
    LaunchedEffect(o.customColor) {
        while (!o.customColor) {
            delay(3000)
            randomHue = Random.nextFloat() * 360f
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50L)
            now = System.currentTimeMillis()
        }
    }
    val tint by animateColorAsState(clockTint(if (o.customColor) o.hue else randomHue), tween(800), label = "tint")
    val y by animateFloatAsState(if (top) -1f else 0.65f, slow(), label = "y")
    Box(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = SIDE, vertical = TOP)) {
        WordClockFace(o, tint, now, Modifier.align(BiasAlignment(0f, y)))
    }
}

/**
 * Renders the 11×10 letter matrix and optional four minute dots on a single Canvas using cached
 * glyph measurements and a tiny pre-baked radial halo, so there is zero layout churn and minimal GPU work.
 */
@Composable
internal fun WordClockFace(
    o: WordClockOptions,
    tint: Color,
    nowMillis: Long,
    modifier: Modifier = Modifier,
) {
    val fontFamily = MaterialTheme.typography.titleLarge.fontFamily
    val measurer = rememberTextMeasurer(cacheSize = 64)
    val litGlyphs = remember(o.size, fontFamily) {
        val style = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight(600), fontSize = o.size.letter)
        GRID_CHARS.associateWith { c -> measurer.measure(c.toString(), style) }
    }
    val unlitGlyphs = remember(o.size, fontFamily) {
        val style = TextStyle(fontFamily = fontFamily, fontWeight = FontWeight(300), fontSize = o.size.letter)
        GRID_CHARS.associateWith { c -> measurer.measure(c.toString(), style) }
    }

    val state = remember(nowMillis, o.dots) { wordClockState(nowMillis, o.dots) }
    val cell = o.size.cell
    val framed = o.style == WordClockStyle.FRAMED
    val padX = if (framed) cell * FRAME_PAD_X else 0.dp
    val padY = if (framed) cell * FRAME_PAD_Y else 0.dp
    val dotsHeight = if (o.dots) cell * DOTS_HEIGHT else 0.dp
    val totalW = cell * COLS + padX * 2
    val totalH = cell * ROWS + dotsHeight + padY * 2

    Canvas(modifier.size(totalW, totalH)) {
        val cellPx = cell.toPx()
        val padXPx = padX.toPx()
        val padYPx = padY.toPx()
        val litAlpha = o.brightness.coerceIn(0.15f, 1f)
        val unlitAlpha = when (o.style) {
            WordClockStyle.CLASSIC -> (0.17f * litAlpha).coerceAtLeast(0.05f)
            WordClockStyle.MINIMAL -> (0.12f * litAlpha).coerceAtLeast(0.04f)
            WordClockStyle.FRAMED -> (0.19f * litAlpha).coerceAtLeast(0.055f)
        }
        val haloAlpha = when (o.style) {
            WordClockStyle.CLASSIC -> 0.16f * litAlpha
            WordClockStyle.FRAMED -> 0.19f * litAlpha
            WordClockStyle.MINIMAL -> 0f
        }
        val litColor = tint.copy(alpha = litAlpha)
        val unlitColor = tint.copy(alpha = unlitAlpha)

        if (framed) {
            val radius = 20.dp.toPx()
            drawRoundRect(
                color = FRAME_BG,
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = CornerRadius(radius, radius),
            )
            drawRoundRect(
                color = tint.copy(alpha = 0.13f * litAlpha),
                topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                cornerRadius = CornerRadius(radius, radius),
                style = Stroke(width = 1.dp.toPx()),
            )
        }

        val haloR = cellPx * 1.05f
        val haloD = (haloR * 2f).roundToInt()
        val haloFilter = if (haloAlpha > 0f) ColorFilter.tint(tint) else null

        if (haloFilter != null) {
            for (r in 0 until ROWS) {
                val cy = padYPx + (r + 0.5f) * cellPx
                val rowBase = r * COLS
                for (c in 0 until COLS) {
                    if (!state.lit[rowBase + c]) continue
                    val cx = padXPx + (c + 0.5f) * cellPx
                    drawImage(
                        image = HALO_IMAGE,
                        dstOffset = IntOffset((cx - haloR).roundToInt(), (cy - haloR).roundToInt()),
                        dstSize = IntSize(haloD, haloD),
                        alpha = haloAlpha,
                        colorFilter = haloFilter,
                        blendMode = BlendMode.Plus,
                    )
                }
            }
        }

        for (r in 0 until ROWS) {
            val rowText = GRID[r]
            val cy = padYPx + (r + 0.5f) * cellPx
            val rowBase = r * COLS
            for (c in 0 until COLS) {
                val lit = state.lit[rowBase + c]
                val glyph = (if (lit) litGlyphs else unlitGlyphs).getValue(rowText[c])
                val cx = padXPx + (c + 0.5f) * cellPx
                drawText(
                    textLayoutResult = glyph,
                    color = if (lit) litColor else unlitColor,
                    topLeft = Offset(cx - glyph.size.width * 0.5f, cy - glyph.size.height * 0.5f),
                )
            }
        }

        if (o.dots) {
            val dotY = padYPx + ROWS * cellPx + cellPx * DOTS_CENTER_Y
            val dotSpacing = cellPx * 1.15f
            val centerX = padXPx + COLS * cellPx * 0.5f
            val dotR = cellPx * 0.115f
            val dotHaloR = cellPx * 0.55f
            val dotHaloD = (dotHaloR * 2f).roundToInt()
            for (i in 0 until 4) {
                val dx = centerX + (i - 1.5f) * dotSpacing
                val lit = i < state.dots
                if (lit && haloFilter != null) {
                    drawImage(
                        image = HALO_IMAGE,
                        dstOffset = IntOffset((dx - dotHaloR).roundToInt(), (dotY - dotHaloR).roundToInt()),
                        dstSize = IntSize(dotHaloD, dotHaloD),
                        alpha = haloAlpha * 0.85f,
                        colorFilter = haloFilter,
                        blendMode = BlendMode.Plus,
                    )
                }
                drawCircle(
                    color = if (lit) litColor else unlitColor,
                    radius = dotR,
                    center = Offset(dx, dotY),
                )
            }
        }
    }
}

private const val COLS = 11
private const val ROWS = 10
private const val FRAME_PAD_X = 0.65f
private const val FRAME_PAD_Y = 0.58f
private const val DOTS_HEIGHT = 0.72f
private const val DOTS_CENTER_Y = 0.44f
private val FRAME_BG = Color(0xFF0C0C0F)

/**
 * Classic 11×10 English word clock grid. Every active phrase reads strictly top-to-bottom and
 * left-to-right, with at least one unlit letter separating any two lit words on the same row.
 */
internal val GRID = arrayOf(
    "ITLISASTIME", // 0: IT (0..1), IS (3..4)
    "ACQUARTERDC", // 1: A (0..0), QUARTER (2..8)
    "TWENTYCFIVE", // 2: TWENTY (0..5), FIVE (7..10)
    "HALFBTENFTO", // 3: HALF (0..3), TEN (5..7), TO (9..10)
    "PASTERUNINE", // 4: PAST (0..3), NINE (7..10)
    "ONESIXTHREE", // 5: ONE (0..2), SIX (3..5), THREE (6..10)
    "FOURFIVETWO", // 6: FOUR (0..3), FIVE (4..7), TWO (8..10)
    "EIGHTELEVEN", // 7: EIGHT (0..4), ELEVEN (5..10)
    "SEVENTWELVE", // 8: SEVEN (0..4), TWELVE (5..10)
    "TENSEOCLOCK", // 9: TEN (0..2), OCLOCK (5..10)
)

private val GRID_CHARS: Set<Char> = GRID.flatMap { it.asIterable() }.toSet()

private data class WordSpan(val row: Int, val cols: IntRange)

private val W_IT = WordSpan(0, 0..1)
private val W_IS = WordSpan(0, 3..4)
private val W_A = WordSpan(1, 0..0)
private val W_QUARTER = WordSpan(1, 2..8)
private val W_TWENTY = WordSpan(2, 0..5)
private val W_FIVE_MIN = WordSpan(2, 7..10)
private val W_HALF = WordSpan(3, 0..3)
private val W_TEN_MIN = WordSpan(3, 5..7)
private val W_TO = WordSpan(3, 9..10)
private val W_PAST = WordSpan(4, 0..3)
private val W_OCLOCK = WordSpan(9, 5..10)

private val HOUR_SPANS = arrayOf(
    WordSpan(8, 5..10), // 0 -> TWELVE
    WordSpan(5, 0..2),  // 1 -> ONE
    WordSpan(6, 8..10), // 2 -> TWO
    WordSpan(5, 6..10), // 3 -> THREE
    WordSpan(6, 0..3),  // 4 -> FOUR
    WordSpan(6, 4..7),  // 5 -> FIVE
    WordSpan(5, 3..5),  // 6 -> SIX
    WordSpan(8, 0..4),  // 7 -> SEVEN
    WordSpan(7, 0..4),  // 8 -> EIGHT
    WordSpan(4, 7..10), // 9 -> NINE
    WordSpan(9, 0..2),  // 10 -> TEN
    WordSpan(7, 5..10), // 11 -> ELEVEN
)

internal class WordClockState(val lit: BooleanArray, val dots: Int)

internal fun wordClockState(nowMillis: Long, showDots: Boolean): WordClockState {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    return wordClockState(cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), showDots)
}

/**
 * Computes which cells of [GRID] light up for [hour24]:[minute]. With [showDots], the words floor
 * to the 5-minute mark and [WordClockState.dots] holds the 0..4 remainder minutes; without it, the
 * words round to the nearest 5-minute mark so they stay within ±2 minutes.
 */
internal fun wordClockState(hour24: Int, minute: Int, showDots: Boolean): WordClockState {
    val totalMinutes = (hour24 % 24) * 60 + (minute % 60)
    val effective = if (showDots) totalMinutes else totalMinutes + 2
    val slot = (effective / 5) % 12
    val dots = if (showDots) totalMinutes % 5 else 0
    val baseHour = (effective / 60) % 12
    val hourIndex = if (slot >= 7) (baseHour + 1) % 12 else baseHour

    val lit = BooleanArray(ROWS * COLS)
    fun mark(w: WordSpan) {
        val base = w.row * COLS
        for (c in w.cols) lit[base + c] = true
    }

    mark(W_IT)
    mark(W_IS)
    when (slot) {
        0 -> {}
        1 -> { mark(W_FIVE_MIN); mark(W_PAST) }
        2 -> { mark(W_TEN_MIN); mark(W_PAST) }
        3 -> { mark(W_A); mark(W_QUARTER); mark(W_PAST) }
        4 -> { mark(W_TWENTY); mark(W_PAST) }
        5 -> { mark(W_TWENTY); mark(W_FIVE_MIN); mark(W_PAST) }
        6 -> { mark(W_HALF); mark(W_PAST) }
        7 -> { mark(W_TWENTY); mark(W_FIVE_MIN); mark(W_TO) }
        8 -> { mark(W_TWENTY); mark(W_TO) }
        9 -> { mark(W_A); mark(W_QUARTER); mark(W_TO) }
        10 -> { mark(W_TEN_MIN); mark(W_TO) }
        11 -> { mark(W_FIVE_MIN); mark(W_TO) }
    }
    mark(HOUR_SPANS[hourIndex])
    if (slot == 0) mark(W_OCLOCK)
    return WordClockState(lit, dots)
}

private fun randomWordSpot() = BiasAlignment(Random.nextFloat() * 2f - 1f, Random.nextFloat() * 2f - 1f)

/** Picks a new position well away from [prev] so no lit letters sit on the same OLED pixels twice in a row. */
private fun nextWordSpot(prev: BiasAlignment): BiasAlignment {
    repeat(12) {
        val x = Random.nextFloat() * 2f - 1f
        val y = Random.nextFloat() * 2f - 1f
        if (hypot(x - prev.horizontalBias, y - prev.verticalBias) >= 0.45f) return BiasAlignment(x, y)
    }
    return BiasAlignment(-prev.horizontalBias, -prev.verticalBias)
}

private const val HALO_TEX = 64

/** Soft Gaussian radial halo mask with strictly zero alpha on its borders, allocated once. */
private val HALO_IMAGE: ImageBitmap by lazy {
    val pixels = IntArray(HALO_TEX * HALO_TEX)
    for (y in 0 until HALO_TEX) for (x in 0 until HALO_TEX) {
        val dx = (x + 0.5f) / (HALO_TEX * 0.5f) - 1f
        val dy = (y + 0.5f) / (HALO_TEX * 0.5f) - 1f
        val r = hypot(dx, dy)
        val a = if (r >= 1f) 0f else {
            val edge = 1f - smooth((r - 0.55f) / 0.45f)
            (exp(-r * r * 4.2f) * edge).coerceIn(0f, 1f)
        }
        pixels[y * HALO_TEX + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
    }
    Bitmap.createBitmap(pixels, HALO_TEX, HALO_TEX, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

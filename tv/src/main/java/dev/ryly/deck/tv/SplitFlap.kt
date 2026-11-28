package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.Color as AColor
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The Clock screen saver's Split-flap type: an airport-style mechanical split-flap display showing
 * the time and date over pure OLED black. Flaps flip smoothly in 3D when the time or date changes,
 * with occasional calm ambient ripples in between. Moves to a fresh spot for [position] every
 * minute via a gentle fade so nothing burns in, and sleeps completely between flips (zero redraws
 * while idle).
 */
@Composable
fun SplitFlap(o: SplitFlapOptions, position: ClockPosition, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val board = remember { SplitFlapBoard(preview = false).apply { place(position) } }
    val latest by rememberUpdatedState(o)
    var is24h by remember { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var frame by remember { mutableLongStateOf(0L) }

    DisposableEffect(board) {
        onDispose { board.dispose() }
    }

    LaunchedEffect(board) {
        is24h = DateFormat.is24HourFormat(context)
        board.syncClock(System.currentTimeMillis(), is24h, animate = false, startupCascade = true)
        frame = SystemClock.uptimeMillis()

        var nextMoveMs = SystemClock.uptimeMillis() + MOVE_INTERVAL_MS
        var nextAmbientMs = SystemClock.uptimeMillis() + randomAmbientDelayMs()

        while (true) {
            if (board.isAnimating) {
                var last = 0L
                while (board.isAnimating) {
                    withFrameNanos { t ->
                        val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(0.05f)
                        last = t
                        board.advance(dt)
                        frame = t
                    }
                }
            }

            // Idle: sleep until the next minute boundary, burn-in move, ambient ripple, or wake signal.
            val wallNow = System.currentTimeMillis()
            val upNow = SystemClock.uptimeMillis()
            val toMinute = (60_000L - wallNow % 60_000L).coerceAtLeast(15L)
            val toMove = (nextMoveMs - upNow).coerceAtLeast(0L)
            val toAmbient = (nextAmbientMs - upNow).coerceAtLeast(0L)
            val wait = minOf(toMinute, toMove, toAmbient)
            if (wait > 0L) withTimeoutOrNull(wait) { board.awaitWake() }
            if (board.isAnimating) continue

            val afterWall = System.currentTimeMillis()
            val afterUp = SystemClock.uptimeMillis()
            is24h = DateFormat.is24HourFormat(context)
            val changed = board.syncClock(afterWall, is24h, animate = true)

            if (changed) {
                // Keep ambient ripples well clear of a fresh minute flip so motion stays calm.
                if (nextAmbientMs - afterUp < 14_000L) {
                    nextAmbientMs = afterUp + randomAmbientDelayMs()
                }
                if (afterUp >= nextMoveMs) {
                    // Let the minute flip finish in place before gently relocating.
                    nextMoveMs = afterUp + 3_000L
                }
                frame = afterUp
            } else if (afterUp >= nextMoveMs) {
                board.startRelocate()
                nextMoveMs = afterUp + MOVE_INTERVAL_MS
                if (nextAmbientMs - afterUp < 10_000L) {
                    nextAmbientMs = afterUp + 14_000L + Random.nextLong(14_000L)
                }
                frame = afterUp
            } else if (afterUp >= nextAmbientMs) {
                val leftInMinute = 60_000L - afterWall % 60_000L
                if (leftInMinute > 4_000L) {
                    board.triggerAmbientRipple()
                    frame = afterUp
                }
                nextAmbientMs = afterUp + randomAmbientDelayMs()
            }
        }
    }

    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        frame // Redraws only when animation ticks or options change.
        board.ensureLayout(size.width, size.height, latest, is24h)
        drawIntoCanvas { board.draw(it.nativeCanvas, latest, previewFracY = -1f) }
    }
}

/**
 * Split-flap board preview in the Screen savers screen: sits below the saver cards while browsing,
 * glides smoothly to the top while options are open, across the screen in [position]'s column,
 * and ripples gently every few seconds.
 */
@Composable
fun SplitFlapPreview(o: SplitFlapOptions, position: ClockPosition, top: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val board = remember { SplitFlapBoard(preview = true) }
    val latest by rememberUpdatedState(o)
    var is24h by remember { mutableStateOf(DateFormat.is24HourFormat(context)) }
    var frame by remember { mutableLongStateOf(0L) }
    val topProgress by animateFloatAsState(
        targetValue = if (top) 1f else 0f,
        animationSpec = tween(600, easing = EaseInOutCubic),
        label = "splitFlapTop",
    )
    val topFrac = PREVIEW_IDLE_Y_FRAC * (1f - topProgress)
    val x by animateFloatAsState(previewX(position), tween(600, easing = EaseInOutCubic), label = "splitFlapX")
    val previewScale = 1f - (1f - PREVIEW_OPTIONS_SCALE) * topProgress

    DisposableEffect(board) {
        onDispose { board.dispose() }
    }

    LaunchedEffect(board) {
        is24h = DateFormat.is24HourFormat(context)
        board.syncClock(System.currentTimeMillis(), is24h, animate = false, startupCascade = true)
        frame = SystemClock.uptimeMillis()

        var nextRippleMs = SystemClock.uptimeMillis() + PREVIEW_RIPPLE_MS

        while (true) {
            if (board.isAnimating) {
                var last = 0L
                while (board.isAnimating) {
                    withFrameNanos { t ->
                        val dt = if (last == 0L) 0f else ((t - last) / 1e9f).coerceAtMost(0.05f)
                        last = t
                        board.advance(dt)
                        frame = t
                    }
                }
            }

            val wallNow = System.currentTimeMillis()
            val upNow = SystemClock.uptimeMillis()
            val toMinute = (60_000L - wallNow % 60_000L).coerceAtLeast(15L)
            val toRipple = (nextRippleMs - upNow).coerceAtLeast(0L)
            val wait = minOf(toMinute, toRipple)
            if (wait > 0L) withTimeoutOrNull(wait) { board.awaitWake() }
            if (board.isAnimating) continue

            val afterWall = System.currentTimeMillis()
            val afterUp = SystemClock.uptimeMillis()
            is24h = DateFormat.is24HourFormat(context)
            val changed = board.syncClock(afterWall, is24h, animate = true)
            if (changed) {
                nextRippleMs = afterUp + PREVIEW_RIPPLE_MS
                frame = afterUp
            } else if (afterUp >= nextRippleMs) {
                board.triggerAmbientRipple()
                nextRippleMs = afterUp + PREVIEW_RIPPLE_MS
                frame = afterUp
            }
        }
    }

    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        frame
        board.ensureLayout(size.width, size.height, latest, is24h)
        drawIntoCanvas { board.draw(it.nativeCanvas, latest, previewFracY = topFrac, previewScale = previewScale, previewFracX = (x + 1f) / 2f) }
    }
}

// --- Timing & animation constants -----------------------------------------------------------

/** How often the board moves to a new position to prevent OLED burn-in. */
private const val MOVE_INTERVAL_MS = 60_000L

/** Calm ambient ripple spacing in the screen saver (30–50 s). */
private fun randomAmbientDelayMs(): Long = 30_000L + Random.nextLong(20_000L)

/** Preview ripple spacing so the user sees the flip motion without waiting a full minute. */
private const val PREVIEW_RIPPLE_MS = 6_500L

/** Vertical placement fraction in preview while saver cards are shown at the top. */
private const val PREVIEW_IDLE_Y_FRAC = 0.68f

/** Gentle fit scale in preview while the 5-row options list is open underneath. */
private const val PREVIEW_OPTIONS_SCALE = 0.70f

/** Burn-in relocation fade durations (seconds). */
private const val FADE_OUT_SEC = 0.85f
private const val FADE_IN_SEC = 1.05f

/** Single deliberate flip (e.g. minute change) vs calm multi-step drum cascade. */
private const val SINGLE_FLIP_SEC = 0.34f
private const val CASCADE_STEP_SEC = 0.19f
private const val STAGGER_SEC = 0.065f

/** Maximum drum steps per slot so big date/letter jumps stay calm and brief. */
private const val MAX_DRUM_STEPS = 5

// --- Character drums (pre-interned lists; zero per-frame allocations) -----------------------

private val DRUM_DIGITS = listOf("0", "1", "2", "3", "4", "5", "6", "7", "8", "9")
private val DRUM_HOUR_12_TENS = listOf(" ", "1")
private val DRUM_HOUR_24_TENS = listOf("0", "1", "2")
private val DRUM_MIN_TENS = listOf("0", "1", "2", "3", "4", "5")
private val DRUM_AMPM = listOf("AM", "PM")
private val DRUM_ALPHA = listOf(
    " ", "A", "B", "C", "D", "E", "F", "G", "H", "I", "J", "K", "L", "M",
    "N", "O", "P", "Q", "R", "S", "T", "U", "V", "W", "X", "Y", "Z",
    "0", "1", "2", "3", "4", "5", "6", "7", "8", "9",
)
private val DRUM_BOARD = DRUM_ALPHA + ":"

// --- Palette --------------------------------------------------------------------------------

private class FlapPalette(
    val frameBg: Int,
    val frameRim: Int,
    val wellBg: Int,
    val flapTopHi: Int,
    val flapTopLo: Int,
    val flapBotHi: Int,
    val flapBotLo: Int,
    val stackEdge: Int,
    val hingePin: Int,
    val hingeSpec: Int,
    val timeText: Int,
    val dateText: Int,
    val accentText: Int,
)

private fun SplitFlapColor.palette(): FlapPalette = when (this) {
    SplitFlapColor.WHITE -> FlapPalette(
        frameBg = 0xFF0D0E11.toInt(),
        frameRim = 0xFF2F333E.toInt(),
        wellBg = 0xFF050608.toInt(),
        flapTopHi = 0xFF22262E.toInt(),
        flapTopLo = 0xFF17191F.toInt(),
        flapBotHi = 0xFF14161B.toInt(),
        flapBotLo = 0xFF1D2027.toInt(),
        stackEdge = 0xFF0B0C0F.toInt(),
        hingePin = 0xFF090A0D.toInt(),
        hingeSpec = 0xFF393E4A.toInt(),
        timeText = 0xFFF3F1EC.toInt(),
        dateText = 0xFFC8C5BE.toInt(),
        accentText = 0xFFD4D1CA.toInt(),
    )
    SplitFlapColor.GOLD -> FlapPalette(
        frameBg = 0xFF0D0D0F.toInt(),
        frameRim = 0xFF332F25.toInt(),
        wellBg = 0xFF050506.toInt(),
        flapTopHi = 0xFF22211C.toInt(),
        flapTopLo = 0xFF171613.toInt(),
        flapBotHi = 0xFF141310.toInt(),
        flapBotLo = 0xFF1D1C18.toInt(),
        stackEdge = 0xFF0B0A08.toInt(),
        hingePin = 0xFF090908.toInt(),
        hingeSpec = 0xFF403A2E.toInt(),
        timeText = 0xFFF5C846.toInt(),
        dateText = 0xFFE9E5DC.toInt(),
        accentText = 0xFFE3B63A.toInt(),
    )
    SplitFlapColor.AMBER -> FlapPalette(
        frameBg = 0xFF0F0C0A.toInt(),
        frameRim = 0xFF382A20.toInt(),
        wellBg = 0xFF060403.toInt(),
        flapTopHi = 0xFF251E17.toInt(),
        flapTopLo = 0xFF18130F.toInt(),
        flapBotHi = 0xFF14100D.toInt(),
        flapBotLo = 0xFF1E1813.toInt(),
        stackEdge = 0xFF0C0907.toInt(),
        hingePin = 0xFF0A0705.toInt(),
        hingeSpec = 0xFF453527.toInt(),
        timeText = 0xFFF29E4C.toInt(),
        dateText = 0xFFCC833E.toInt(),
        accentText = 0xFFDF8E42.toInt(),
    )
    SplitFlapColor.GREEN -> FlapPalette(
        frameBg = 0xFF0A0E0C.toInt(),
        frameRim = 0xFF25352C.toInt(),
        wellBg = 0xFF040605.toInt(),
        flapTopHi = 0xFF18221D.toInt(),
        flapTopLo = 0xFF111814.toInt(),
        flapBotHi = 0xFF0E1411.toInt(),
        flapBotLo = 0xFF161F1A.toInt(),
        stackEdge = 0xFF080C0A.toInt(),
        hingePin = 0xFF070A08.toInt(),
        hingeSpec = 0xFF2E4337.toInt(),
        timeText = 0xFF8FE3AB.toInt(),
        dateText = 0xFF6BB585.toInt(),
        accentText = 0xFF79CA95.toInt(),
    )
    SplitFlapColor.BLUE -> FlapPalette(
        frameBg = 0xFF0A0D11.toInt(),
        frameRim = 0xFF263344.toInt(),
        wellBg = 0xFF040608.toInt(),
        flapTopHi = 0xFF18202B.toInt(),
        flapTopLo = 0xFF11161E.toInt(),
        flapBotHi = 0xFF0E131A.toInt(),
        flapBotLo = 0xFF161D27.toInt(),
        stackEdge = 0xFF080B0F.toInt(),
        hingePin = 0xFF07090C.toInt(),
        hingeSpec = 0xFF313F54.toInt(),
        timeText = 0xFFA9CBFA.toInt(),
        dateText = 0xFF7CA0CE.toInt(),
        accentText = 0xFF8FB4E4.toInt(),
    )
}

// --- Flap rendering cache (rebuilt only on size/style/color change, never per frame) --------

private enum class FlapKind { TIME, AMPM, DATE, BOARD_TIME, BOARD_DATE }

private val FLAP_TYPEFACE: Typeface by lazy {
    Typeface.create("sans-serif-condensed", Typeface.BOLD)
}

/**
 * Pre-rendered split-flap card bitmaps for one `(width, height, textColor)` cell category.
 * Pre-warms its drum characters once so flips allocate zero bitmaps or objects.
 */
private class FlapAtlas(
    val bw: Int,
    val bh: Int,
    val cornerPx: Float,
    private val palette: FlapPalette,
    private val textColor: Int,
    private val textScale: Float,
    private val letterSpacing: Float,
    prewarm: List<String>,
) {
    private val cache = HashMap<String, Bitmap>(prewarm.size + 8)
    private val baseCard: Bitmap = buildBaseCard()
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = FLAP_TYPEFACE
        color = textColor
        textAlign = Paint.Align.CENTER
        textSize = bh * textScale
        this.letterSpacing = this@FlapAtlas.letterSpacing
    }
    private val seamPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF040507.toInt()
    }
    private val seamShadowPaint = Paint().apply {
        color = 0x66000000
    }
    private val seamLipPaint = Paint().apply {
        color = 0x10FFFFFF
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.hingePin
    }
    private val pinSpecPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = palette.hingeSpec
    }
    private val textBaseline: Float

    init {
        val bounds = Rect()
        textPaint.getTextBounds("H", 0, 1, bounds)
        // Center cap-height symmetrically across the horizontal split seam.
        textBaseline = bh * 0.5f - (bounds.top + bounds.bottom) * 0.5f
        for (i in prewarm.indices) get(prewarm[i])
    }

    fun get(label: String): Bitmap {
        cache[label]?.let { return it }
        val bmp = baseCard.copy(Bitmap.Config.ARGB_8888, true)
        val c = NativeCanvas(bmp)
        if (label.isNotEmpty() && label != " ") {
            val maxW = bw * 0.80f
            val measured = textPaint.measureText(label)
            textPaint.textScaleX = if (measured > maxW && measured > 0f) maxW / measured else 1f
            c.drawText(label, bw * 0.5f, textBaseline, textPaint)
            textPaint.textScaleX = 1f
        }
        drawSeamAndPins(c)
        cache[label] = bmp
        return bmp
    }

    private fun buildBaseCard(): Bitmap {
        val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val c = NativeCanvas(bmp)
        val w = bw.toFloat()
        val h = bh.toFloat()
        val mid = h * 0.5f
        val rect = RectF(0f, 0f, w, h)
        val stackPx = max(2f, h * 0.016f)

        // Subtle flap-stack bottom thickness.
        val stackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.stackEdge }
        c.drawRoundRect(rect, cornerPx, cornerPx, stackPaint)

        val faceRect = RectF(0f, 0f, w, h - stackPx)

        // Top half matte gradient.
        c.save()
        c.clipRect(0f, 0f, w, mid)
        val topPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, mid, palette.flapTopHi, palette.flapTopLo, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(faceRect, cornerPx, cornerPx, topPaint)
        // Delicate top-edge overhead rim highlight.
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, h * 0.008f)
            color = 0x16FFFFFF
        }
        c.drawRoundRect(
            RectF(rimPaint.strokeWidth * 0.5f, rimPaint.strokeWidth * 0.5f, w - rimPaint.strokeWidth * 0.5f, h - stackPx),
            cornerPx, cornerPx, rimPaint,
        )
        c.restore()

        // Bottom half matte gradient (slightly shaded near the hinge).
        c.save()
        c.clipRect(0f, mid, w, h)
        val botPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, mid, 0f, h - stackPx, palette.flapBotHi, palette.flapBotLo, Shader.TileMode.CLAMP)
        }
        c.drawRoundRect(faceRect, cornerPx, cornerPx, botPaint)
        c.restore()

        return bmp
    }

    private fun drawSeamAndPins(c: NativeCanvas) {
        val w = bw.toFloat()
        val h = bh.toFloat()
        val mid = h * 0.5f
        val gapHalf = max(1.2f, h * 0.011f)

        // Crisp dark horizontal split gap cutting through the glyph.
        c.drawRect(0f, mid - gapHalf, w, mid + gapHalf, seamPaint)
        // Subtle shadow directly below the split seam and crisp edge lip.
        val bevel = max(1f, h * 0.007f)
        c.drawRect(0f, mid + gapHalf, w, mid + gapHalf + bevel * 1.6f, seamShadowPaint)
        c.drawRect(0f, mid - gapHalf - bevel, w, mid - gapHalf, seamLipPaint)

        // Small mechanical hinge pins straddling the split seam on left and right edges.
        val pinW = max(3f, w * 0.048f)
        val pinH = max(7f, h * 0.088f)
        val pinR = pinW * 0.35f
        val pinTop = mid - pinH * 0.5f
        val pinBot = mid + pinH * 0.5f
        c.drawRoundRect(0f, pinTop, pinW, pinBot, pinR, pinR, pinPaint)
        c.drawRoundRect(w - pinW, pinTop, w, pinBot, pinR, pinR, pinPaint)
        val specH = max(1.2f, pinH * 0.16f)
        c.drawRect(pinW * 0.2f, pinTop + specH, pinW * 0.8f, pinTop + specH * 2f, pinSpecPaint)
        c.drawRect(w - pinW * 0.8f, pinTop + specH, w - pinW * 0.2f, pinTop + specH * 2f, pinSpecPaint)
    }

    fun recycle() {
        baseCard.recycle()
        cache.values.forEach { it.recycle() }
        cache.clear()
    }
}

// --- Slot state & physics -------------------------------------------------------------------

private class FlapSlot(
    val kind: FlapKind,
    val drum: List<String>,
) {
    var x = 0f
    var y = 0f
    var w = 0f
    var h = 0f

    var current = " "
    var next = " "
    var target = " "

    var remainingSteps = 0
    var delayLeft = 0f
    var flipProgress = 0f
    var flipDuration = SINGLE_FLIP_SEC
    var flipping = false

    val isActive: Boolean get() = flipping || remainingSteps > 0 || delayLeft > 0f

    fun setImmediate(value: String) {
        current = value
        next = value
        target = value
        remainingSteps = 0
        delayLeft = 0f
        flipProgress = 0f
        flipping = false
    }

    /** Schedules a forward drum transition to [newTarget] with optional stagger [startDelay]. */
    fun transitionTo(newTarget: String, startDelay: Float, maxSteps: Int = MAX_DRUM_STEPS) {
        if (newTarget == target && !isActive && current == newTarget) return
        target = newTarget
        val steps = stepsOnDrum(current, newTarget, maxSteps)
        if (steps == 0) {
            if (!flipping) {
                current = newTarget
                next = newTarget
                remainingSteps = 0
                delayLeft = 0f
            }
            return
        }
        remainingSteps = steps
        flipDuration = if (steps == 1) SINGLE_FLIP_SEC else CASCADE_STEP_SEC
        if (!flipping) {
            delayLeft = startDelay
            if (delayLeft <= 0f) beginStep()
        }
    }

    /** Schedules [steps] quick drum flips that land right back on [target]. */
    fun ripple(steps: Int, startDelay: Float) {
        if (isActive || drum.size < 2 || steps <= 0) return
        remainingSteps = steps
        flipDuration = CASCADE_STEP_SEC
        delayLeft = startDelay
        if (delayLeft <= 0f) beginStep()
    }

    /** Starts [steps] behind [value] and immediately cascades forward into [value]. */
    fun startBehind(value: String, steps: Int, startDelay: Float) {
        target = value
        if (steps <= 0 || drum.size < 2) {
            setImmediate(value)
            return
        }
        val targetIdx = drum.indexOf(value)
        val startIdx = if (targetIdx >= 0) {
            ((targetIdx - steps) % drum.size + drum.size) % drum.size
        } else {
            0
        }
        current = drum[startIdx]
        next = current
        remainingSteps = steps
        flipDuration = CASCADE_STEP_SEC
        flipping = false
        flipProgress = 0f
        delayLeft = startDelay
        if (delayLeft <= 0f) beginStep()
    }

    private fun stepsOnDrum(from: String, to: String, maxSteps: Int): Int {
        if (from == to) return 0
        val fi = drum.indexOf(from)
        val ti = drum.indexOf(to)
        if (fi < 0 || ti < 0) return 1
        val raw = (ti - fi + drum.size) % drum.size
        return min(raw, maxSteps).coerceAtLeast(1)
    }

    private fun beginStep() {
        if (remainingSteps <= 0) {
            flipping = false
            return
        }
        next = if (remainingSteps == 1) {
            target
        } else {
            // Walk backward from target when jumping so the final steps approach target smoothly on the drum.
            val ti = drum.indexOf(target)
            if (ti >= 0) {
                val offset = remainingSteps - 1
                drum[((ti - offset) % drum.size + drum.size) % drum.size]
            } else {
                drum[(drum.indexOf(current).coerceAtLeast(0) + 1) % drum.size]
            }
        }
        flipProgress = 0f
        flipping = true
    }

    fun advance(dt: Float) {
        if (delayLeft > 0f) {
            delayLeft -= dt
            if (delayLeft > 0f) return
            beginStep()
        }
        if (!flipping) return
        flipProgress += dt / flipDuration
        if (flipProgress >= 1f) {
            current = next
            remainingSteps--
            if (remainingSteps > 0) {
                beginStep()
            } else {
                current = target
                next = target
                flipping = false
                flipProgress = 0f
            }
        }
    }
}

// --- Board simulation & zero-allocation Canvas renderer -------------------------------------

private class SplitFlapBoard(private val preview: Boolean) {
    private val calendar = Calendar.getInstance()
    private val locale = Locale.getDefault()
    private val weekdayFmt = SimpleDateFormat("EEE", locale)
    private val monthFmt = SimpleDateFormat("MMM", locale)
    private val dayBeforeMonth: Boolean = run {
        val pat = DateFormat.getBestDateTimePattern(locale, "EEEMMMd")
        val di = pat.indexOf('d')
        val mi = pat.indexOf('M')
        di in 0 until mi
    }

    // Current clock strings (updated in syncClock).
    private var lastMinuteKey = -1L
    private var lastIs24h = false
    private var timeH1 = "1"
    private var timeH2 = "2"
    private var timeM1 = "0"
    private var timeM2 = "0"
    private var timeAmPm = "AM"
    private val dateChars = Array(8) { " " }

    // Layout & cached atlases.
    private var screenW = 0f
    private var screenH = 0f
    private var layoutStyle: SplitFlapStyle? = null
    private var layoutColor: SplitFlapColor? = null
    private var layoutSize: SplitFlapSize? = null
    private var layoutDate = true
    private var layout24h = false
    private var boardW = 0f
    private var boardH = 0f
    private var colonX = 0f
    private var colonCy = 0f
    private var colonDotR = 0f
    private var colonGapY = 0f
    private var showColonDots = false
    private var framePadX = 0f
    private var framePadY = 0f
    private var frameCorner = 0f
    private var wellPad = 0f

    private val slots = ArrayList<FlapSlot>(20)
    private var timeAtlas: FlapAtlas? = null
    private var ampmAtlas: FlapAtlas? = null
    private var dateAtlas: FlapAtlas? = null
    private var boardTimeAtlas: FlapAtlas? = null
    private var boardDateAtlas: FlapAtlas? = null
    private var activePalette = SplitFlapColor.WHITE.palette()

    // Burn-in position (0..1 within safe margins) and smooth fade-out -> move -> fade-in state.
    private var spotX = 0.5f
    private var spotY = 0.5f
    private var position = ClockPosition.RANDOM
    private var fadePhase = FADE_IDLE
    private var fadeTimer = 0f
    private var fadeAlpha = 1f
    private var settleTriggeredOnFadeIn = false
    private var pendingStartupCascade = false
    private val wake = Channel<Unit>(Channel.CONFLATED)

    suspend fun awaitWake() = wake.receive()

    private fun notifyWake() {
        wake.trySend(Unit)
    }

    // Pre-allocated drawing objects (zero per-frame allocations).
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val shadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AColor.WHITE }
    private val seamOverlayPaint = Paint().apply { color = 0xFF040507.toInt() }
    private val pinOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinSpecOverlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val frameRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val wellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val colonPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flipMatrix = Matrix()
    private val srcQuad = FloatArray(8)
    private val dstQuad = FloatArray(8)
    private val srcRect = Rect()
    private val dstRectF = RectF()
    private val cardRectF = RectF()
    private val frameRectF = RectF()
    private val wellRectF = RectF()
    private val colorFilters = arrayOfNulls<LightingColorFilter>(256)

    val isAnimating: Boolean
        get() {
            if (fadePhase != FADE_IDLE) return true
            for (i in 0 until slots.size) {
                if (slots[i].isActive) return true
            }
            return false
        }

    fun syncClock(
        wallMs: Long,
        is24h: Boolean,
        animate: Boolean,
        startupCascade: Boolean = false,
    ): Boolean {
        val minuteKey = wallMs / 60_000L
        if (minuteKey == lastMinuteKey && is24h == lastIs24h && !startupCascade) return false
        lastMinuteKey = minuteKey
        lastIs24h = is24h

        calendar.timeInMillis = wallMs
        val minute = calendar.get(Calendar.MINUTE)
        if (is24h) {
            val h = calendar.get(Calendar.HOUR_OF_DAY)
            timeH1 = DRUM_DIGITS[h / 10]
            timeH2 = DRUM_DIGITS[h % 10]
            timeAmPm = ""
        } else {
            val h12 = calendar.get(Calendar.HOUR).let { if (it == 0) 12 else it }
            timeH1 = if (h12 >= 10) "1" else " "
            timeH2 = DRUM_DIGITS[h12 % 10]
            timeAmPm = if (calendar.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
        }
        timeM1 = DRUM_DIGITS[minute / 10]
        timeM2 = DRUM_DIGITS[minute % 10]

        val wk = cleanShortName(weekdayFmt.format(calendar.time))
        val mo = cleanShortName(monthFmt.format(calendar.time))
        val day = calendar.get(Calendar.DAY_OF_MONTH)
        val d1 = DRUM_DIGITS[day / 10]
        val d2 = DRUM_DIGITS[day % 10]

        dateChars[0] = wk[0]; dateChars[1] = wk[1]; dateChars[2] = wk[2]
        if (dayBeforeMonth) {
            dateChars[3] = d1; dateChars[4] = d2
            dateChars[5] = mo[0]; dateChars[6] = mo[1]; dateChars[7] = mo[2]
        } else {
            dateChars[3] = mo[0]; dateChars[4] = mo[1]; dateChars[5] = mo[2]
            dateChars[6] = d1; dateChars[7] = d2
        }

        if (startupCascade) {
            pendingStartupCascade = true
        }
        if (slots.isNotEmpty()) {
            applyValuesToSlots(animate = animate, startupCascade = pendingStartupCascade)
            pendingStartupCascade = false
            if (isAnimating) notifyWake()
        }
        return true
    }

    private fun cleanShortName(raw: String): Array<String> {
        val cleaned = raw.uppercase(locale).replace(".", "").replace(",", "").trim()
        return Array(3) { i ->
            if (i < cleaned.length) cleaned.substring(i, i + 1) else " "
        }
    }

    fun startRelocate() {
        if (preview) return
        fadePhase = FADE_OUT
        fadeTimer = 0f
        settleTriggeredOnFadeIn = false
    }

    /** Calm occasional ambient ripple across a subset of tiles (or one row) that lands back on the true time/date. */
    fun triggerAmbientRipple() {
        if (slots.isEmpty() || fadePhase != FADE_IDLE) return
        // Pick either the date row (when shown, 60% chance) or the time row for a calm wave.
        val hasDate = layoutDate
        val rippleDate = hasDate && Random.nextFloat() < 0.6f
        var stagger = 0f
        for (i in 0 until slots.size) {
            val s = slots[i]
            val isDateSlot = s.kind == FlapKind.DATE || s.kind == FlapKind.BOARD_DATE
            if (isDateSlot != rippleDate) continue
            if (s.current == " " || s.current == ":") continue
            // 2 crisp steps around the drum and right back into place.
            val steps = if (s.kind == FlapKind.AMPM) 2 else 2 + (i % 2)
            s.ripple(steps = steps, startDelay = stagger)
            stagger += STAGGER_SEC
        }
    }

    /** Crisp 1-step settle wave when the user toggles layout options in preview. */
    fun triggerQuickSettle() {
        if (slots.isEmpty()) return
        var stagger = 0f
        for (i in 0 until slots.size) {
            val s = slots[i]
            if (s.current == " " || s.current == ":") continue
            s.ripple(steps = 1, startDelay = stagger)
            stagger += STAGGER_SEC * 0.6f
        }
    }

    fun advance(dt: Float) {
        if (fadePhase == FADE_OUT) {
            fadeTimer += dt
            val t = (fadeTimer / FADE_OUT_SEC).coerceIn(0f, 1f)
            fadeAlpha = 1f - smooth(t)
            if (t >= 1f) {
                pickNewSpot()
                fadePhase = FADE_IN
                fadeTimer = 0f
                fadeAlpha = 0f
            }
        } else if (fadePhase == FADE_IN) {
            fadeTimer += dt
            val t = (fadeTimer / FADE_IN_SEC).coerceIn(0f, 1f)
            fadeAlpha = smooth(t)
            if (!settleTriggeredOnFadeIn && t >= 0.45f) {
                settleTriggeredOnFadeIn = true
                // Subtle tactile 1-step flutter on a couple of tiles as the board arrives at its new spot.
                triggerArrivalFlutter()
            }
            if (t >= 1f) {
                fadePhase = FADE_IDLE
                fadeAlpha = 1f
            }
        }
        for (i in 0 until slots.size) {
            slots[i].advance(dt)
        }
    }

    private fun triggerArrivalFlutter() {
        var count = 0
        var stagger = 0f
        for (i in 0 until slots.size) {
            val s = slots[i]
            if (s.isActive || s.current == " " || s.current == ":" || s.kind == FlapKind.AMPM) continue
            if (Random.nextFloat() < 0.35f) {
                s.ripple(steps = 1, startDelay = stagger)
                stagger += STAGGER_SEC
                count++
                if (count >= 3) break
            }
        }
    }

    /** Starts the board at a spot for [position], and keeps later moves to it. */
    fun place(position: ClockPosition) {
        this.position = position
        setSpot(position.nextSpot(null))
    }

    private fun pickNewSpot() = setSpot(position.nextSpot(BiasAlignment(spotX * 2f - 1f, spotY * 2f - 1f)))

    private fun setSpot(b: BiasAlignment) {
        spotX = (b.horizontalBias + 1f) / 2f
        spotY = (b.verticalBias + 1f) / 2f
    }

    fun ensureLayout(width: Float, height: Float, o: SplitFlapOptions, is24h: Boolean) {
        if (width <= 0f || height <= 0f) return
        val topologyChanged = layoutStyle != o.style || layoutDate != o.date || layout24h != is24h || slots.isEmpty()
        val visualsChanged = topologyChanged || screenW != width || screenH != height || layoutSize != o.size || layoutColor != o.color
        if (!visualsChanged) return

        screenW = width
        screenH = height
        layoutStyle = o.style
        layoutColor = o.color
        layoutSize = o.size
        layoutDate = o.date
        layout24h = is24h
        activePalette = o.color.palette()

        val scale = (height / 1080f) * o.size.scale
        if (topologyChanged) rebuildSlots(o.style, o.date, is24h)
        if (o.style == SplitFlapStyle.BOARD) {
            measureBoardLayout(scale, o.date, is24h)
        } else {
            measureClassicLayout(scale, o.style, o.date, is24h)
        }
        rebuildAtlases(o.style, activePalette)

        if (topologyChanged) {
            val cascade = pendingStartupCascade
            applyValuesToSlots(animate = false, startupCascade = cascade)
            pendingStartupCascade = false
            if (!cascade && preview) {
                triggerQuickSettle()
            }
            if (isAnimating) notifyWake()
        }
    }

    private fun rebuildSlots(style: SplitFlapStyle, showDate: Boolean, is24h: Boolean) {
        slots.clear()
        if (style == SplitFlapStyle.BOARD) {
            val cols = boardColumns(showDate, is24h)
            for (c in 0 until cols) slots.add(FlapSlot(FlapKind.BOARD_TIME, DRUM_BOARD))
            if (showDate) {
                for (c in 0 until cols) slots.add(FlapSlot(FlapKind.BOARD_DATE, DRUM_ALPHA))
            }
        } else {
            slots.add(FlapSlot(FlapKind.TIME, if (is24h) DRUM_HOUR_24_TENS else DRUM_HOUR_12_TENS))
            slots.add(FlapSlot(FlapKind.TIME, DRUM_DIGITS))
            slots.add(FlapSlot(FlapKind.TIME, DRUM_MIN_TENS))
            slots.add(FlapSlot(FlapKind.TIME, DRUM_DIGITS))
            if (!is24h) {
                slots.add(FlapSlot(FlapKind.AMPM, DRUM_AMPM))
            }
            if (showDate) {
                for (i in 0 until 8) {
                    val isDayDigit = if (dayBeforeMonth) i == 3 || i == 4 else i == 6 || i == 7
                    slots.add(FlapSlot(FlapKind.DATE, if (isDayDigit) DRUM_ALPHA else DRUM_ALPHA))
                }
            }
        }
    }

    private fun boardColumns(showDate: Boolean, is24h: Boolean): Int = when {
        showDate -> 10
        is24h -> 5
        else -> 8
    }

    private fun measureClassicLayout(scale: Float, style: SplitFlapStyle, showDate: Boolean, is24h: Boolean) {
        val frameless = style == SplitFlapStyle.FRAMELESS
        val timeW = (152f * scale).roundToInt().toFloat()
        val timeH = (214f * scale).roundToInt().toFloat()
        val pairGap = (14f * scale).roundToInt().toFloat()
        val colonW = (44f * scale).roundToInt().toFloat()
        val ampmGap = (20f * scale).roundToInt().toFloat()
        val ampmW = (108f * scale).roundToInt().toFloat()
        val ampmH = (112f * scale).roundToInt().toFloat()

        val dateW = (74f * scale).roundToInt().toFloat()
        val dateH = (104f * scale).roundToInt().toFloat()
        val dateGap = (9f * scale).roundToInt().toFloat()
        val groupGap = (32f * scale).roundToInt().toFloat()
        val rowGap = (28f * scale).roundToInt().toFloat()

        framePadX = if (frameless) 0f else (34f * scale).roundToInt().toFloat()
        framePadY = if (frameless) 0f else (30f * scale).roundToInt().toFloat()
        frameCorner = 24f * scale
        wellPad = 10f * scale

        val digitsW = 4f * timeW + 2f * pairGap + colonW
        val timeRowW = if (is24h) digitsW else digitsW + ampmGap + ampmW
        val dateRowW = 8f * dateW + 5f * dateGap + 2f * groupGap
        val innerW = if (showDate) max(timeRowW, dateRowW) else timeRowW
        val innerH = if (showDate) timeH + rowGap + dateH else timeH

        boardW = innerW + framePadX * 2f
        boardH = innerH + framePadY * 2f

        // Place Time row centered horizontally inside the board.
        val timeStartX = framePadX + (innerW - timeRowW) * 0.5f
        val timeY = framePadY
        var idx = 0

        slots[idx].setBounds(timeStartX, timeY, timeW, timeH); idx++
        slots[idx].setBounds(timeStartX + timeW + pairGap, timeY, timeW, timeH); idx++

        showColonDots = true
        colonX = timeStartX + 2f * timeW + pairGap + colonW * 0.5f
        colonCy = timeY + timeH * 0.5f
        colonDotR = max(4f, 8.5f * scale)
        colonGapY = 34f * scale

        val minStartX = timeStartX + 2f * timeW + pairGap + colonW
        slots[idx].setBounds(minStartX, timeY, timeW, timeH); idx++
        slots[idx].setBounds(minStartX + timeW + pairGap, timeY, timeW, timeH); idx++

        if (!is24h) {
            val ampmX = minStartX + 2f * timeW + pairGap + ampmGap
            val ampmY = timeY + timeH - ampmH
            slots[idx].setBounds(ampmX, ampmY, ampmW, ampmH); idx++
        }

        if (showDate) {
            var dx = framePadX + (innerW - dateRowW) * 0.5f
            val dy = timeY + timeH + rowGap
            val groupBreak1 = 3
            val groupBreak2 = if (dayBeforeMonth) 5 else 6
            for (d in 0 until 8) {
                slots[idx].setBounds(dx, dy, dateW, dateH); idx++
                dx += dateW + if (d == groupBreak1 - 1 || d == groupBreak2 - 1) groupGap else dateGap
            }
        }
    }

    private fun measureBoardLayout(scale: Float, showDate: Boolean, is24h: Boolean) {
        // Uniform airport departure-board grid; scale slightly more gently at Large so 10 columns keep burn-in room.
        val adjScale = scale * 0.94f
        val cols = boardColumns(showDate, is24h)
        val cellW = (96f * adjScale).roundToInt().toFloat()
        val cellH = (138f * adjScale).roundToInt().toFloat()
        val gapX = (10f * adjScale).roundToInt().toFloat()
        val gapY = (18f * adjScale).roundToInt().toFloat()

        framePadX = (30f * adjScale).roundToInt().toFloat()
        framePadY = (28f * adjScale).roundToInt().toFloat()
        frameCorner = 20f * adjScale
        wellPad = 10f * adjScale
        showColonDots = false

        val rows = if (showDate) 2 else 1
        val innerW = cols * cellW + (cols - 1) * gapX
        val innerH = rows * cellH + (rows - 1) * gapY
        boardW = innerW + framePadX * 2f
        boardH = innerH + framePadY * 2f

        var idx = 0
        for (r in 0 until rows) {
            val y = framePadY + r * (cellH + gapY)
            for (c in 0 until cols) {
                val x = framePadX + c * (cellW + gapX)
                slots[idx].setBounds(x, y, cellW, cellH)
                idx++
            }
        }
    }

    private fun FlapSlot.setBounds(x: Float, y: Float, w: Float, h: Float) {
        this.x = x; this.y = y; this.w = w; this.h = h
    }

    private fun rebuildAtlases(style: SplitFlapStyle, pal: FlapPalette) {
        disposeAtlases()
        if (style == SplitFlapStyle.BOARD) {
            val ref = slots.firstOrNull() ?: return
            val bw = ref.w.roundToInt().coerceAtLeast(16)
            val bh = ref.h.roundToInt().coerceAtLeast(16)
            val corner = bw * 0.11f
            boardTimeAtlas = FlapAtlas(bw, bh, corner, pal, pal.timeText, textScale = 0.82f, letterSpacing = 0f, prewarm = DRUM_BOARD)
            if (layoutDate) {
                boardDateAtlas = FlapAtlas(bw, bh, corner, pal, pal.dateText, textScale = 0.77f, letterSpacing = 0f, prewarm = DRUM_ALPHA)
            }
        } else {
            val timeSlot = slots.firstOrNull { it.kind == FlapKind.TIME } ?: return
            val tw = timeSlot.w.roundToInt().coerceAtLeast(16)
            val th = timeSlot.h.roundToInt().coerceAtLeast(16)
            timeAtlas = FlapAtlas(tw, th, tw * 0.11f, pal, pal.timeText, textScale = 0.85f, letterSpacing = 0f, prewarm = DRUM_DIGITS + " ")

            slots.firstOrNull { it.kind == FlapKind.AMPM }?.let { am ->
                val aw = am.w.roundToInt().coerceAtLeast(16)
                val ah = am.h.roundToInt().coerceAtLeast(16)
                ampmAtlas = FlapAtlas(aw, ah, aw * 0.13f, pal, pal.accentText, textScale = 0.53f, letterSpacing = 0.04f, prewarm = DRUM_AMPM)
            }
            slots.firstOrNull { it.kind == FlapKind.DATE }?.let { ds ->
                val dw = ds.w.roundToInt().coerceAtLeast(16)
                val dh = ds.h.roundToInt().coerceAtLeast(16)
                dateAtlas = FlapAtlas(dw, dh, dw * 0.12f, pal, pal.dateText, textScale = 0.79f, letterSpacing = 0f, prewarm = DRUM_ALPHA)
            }
        }
    }

    private fun applyValuesToSlots(animate: Boolean, startupCascade: Boolean) {
        val style = layoutStyle ?: return
        var stagger = 0f
        if (style == SplitFlapStyle.BOARD) {
            val cols = boardColumns(layoutDate, layout24h)
            // Row 1: Time
            for (c in 0 until cols) {
                val desired = boardTimeChar(c, cols, layout24h)
                applySlotValue(slots[c], desired, animate, startupCascade, stagger)
                if (startupCascade && desired != " " && desired != ":") stagger += STAGGER_SEC * 0.75f
                else if (animate && slots[c].current != desired) stagger += STAGGER_SEC
            }
            // Row 2: Date (10 columns: XXX_XXX_XX or XXX_XX_XXX)
            if (layoutDate) {
                for (c in 0 until 10) {
                    val desired = boardDateChar(c)
                    val slot = slots[cols + c]
                    applySlotValue(slot, desired, animate, startupCascade, stagger)
                    if (startupCascade && desired != " ") stagger += STAGGER_SEC * 0.65f
                    else if (animate && slot.current != desired) stagger += STAGGER_SEC
                }
            }
        } else {
            var idx = 0
            val timeVals = if (layout24h) {
                arrayOf(timeH1, timeH2, timeM1, timeM2)
            } else {
                arrayOf(timeH1, timeH2, timeM1, timeM2, timeAmPm)
            }
            for (v in timeVals) {
                val slot = slots[idx++]
                val changed = slot.current != v
                applySlotValue(slot, v, animate, startupCascade, stagger)
                if (startupCascade && v != " ") stagger += STAGGER_SEC
                else if (animate && changed) stagger += STAGGER_SEC
            }
            if (layoutDate) {
                for (d in 0 until 8) {
                    val slot = slots[idx++]
                    val v = dateChars[d]
                    val changed = slot.current != v
                    applySlotValue(slot, v, animate, startupCascade, stagger)
                    if (startupCascade && v != " ") stagger += STAGGER_SEC * 0.75f
                    else if (animate && changed) stagger += STAGGER_SEC
                }
            }
        }
    }

    private fun applySlotValue(
        slot: FlapSlot,
        desired: String,
        animate: Boolean,
        startupCascade: Boolean,
        stagger: Float,
    ) {
        when {
            startupCascade -> {
                if (desired == " " || desired == ":") {
                    slot.setImmediate(desired)
                } else {
                    val steps = if (slot.kind == FlapKind.AMPM) 1 else 2 + Random.nextInt(2)
                    slot.startBehind(desired, steps = steps, startDelay = 0.12f + stagger)
                }
            }
            animate -> slot.transitionTo(desired, startDelay = stagger)
            else -> slot.setImmediate(desired)
        }
    }

    private fun boardTimeChar(col: Int, cols: Int, is24h: Boolean): String = when {
        cols == 10 && !is24h -> when (col) {
            1 -> timeH1
            2 -> timeH2
            3 -> ":"
            4 -> timeM1
            5 -> timeM2
            7 -> if (timeAmPm.isNotEmpty()) timeAmPm.substring(0, 1) else " "
            8 -> if (timeAmPm.length > 1) timeAmPm.substring(1, 2) else " "
            else -> " "
        }
        cols == 10 && is24h -> when (col) {
            2 -> timeH1
            3 -> timeH2
            4 -> ":"
            5 -> timeM1
            6 -> timeM2
            else -> " "
        }
        cols == 8 -> when (col) {
            0 -> timeH1
            1 -> timeH2
            2 -> ":"
            3 -> timeM1
            4 -> timeM2
            6 -> if (timeAmPm.isNotEmpty()) timeAmPm.substring(0, 1) else " "
            7 -> if (timeAmPm.length > 1) timeAmPm.substring(1, 2) else " "
            else -> " "
        }
        else -> when (col) {
            0 -> timeH1
            1 -> timeH2
            2 -> ":"
            3 -> timeM1
            4 -> timeM2
            else -> " "
        }
    }

    private fun boardDateChar(col: Int): String = if (dayBeforeMonth) {
        // FRI 27 NOV
        when (col) {
            0 -> dateChars[0]; 1 -> dateChars[1]; 2 -> dateChars[2]
            4 -> dateChars[3]; 5 -> dateChars[4]
            7 -> dateChars[5]; 8 -> dateChars[6]; 9 -> dateChars[7]
            else -> " "
        }
    } else {
        // FRI NOV 27
        when (col) {
            0 -> dateChars[0]; 1 -> dateChars[1]; 2 -> dateChars[2]
            4 -> dateChars[3]; 5 -> dateChars[4]; 6 -> dateChars[5]
            8 -> dateChars[6]; 9 -> dateChars[7]
            else -> " "
        }
    }

    private fun brightnessFilter(effBrightness: Float): LightingColorFilter {
        val b = (effBrightness * 255f).roundToInt().coerceIn(0, 255)
        colorFilters[b]?.let { return it }
        val mul = (b shl 16) or (b shl 8) or b
        return LightingColorFilter(mul, 0).also { colorFilters[b] = it }
    }

    private fun atlasFor(kind: FlapKind): FlapAtlas? = when (kind) {
        FlapKind.TIME -> timeAtlas
        FlapKind.AMPM -> ampmAtlas
        FlapKind.DATE -> dateAtlas
        FlapKind.BOARD_TIME -> boardTimeAtlas
        FlapKind.BOARD_DATE -> boardDateAtlas
    }

    /**
     * Renders the full board at zero per-frame allocation.
     * [previewFracY] >= 0 fixes the board at that vertical fraction and [previewFracX] across (preview);
     * < 0 uses the burn-in relocation coordinates [spotX], [spotY].
     */
    fun draw(canvas: NativeCanvas, o: SplitFlapOptions, previewFracY: Float, previewScale: Float = 1f, previewFracX: Float = 0.5f) {
        if (screenW <= 0f || screenH <= 0f || slots.isEmpty()) return
        val effBright = (o.brightness * fadeAlpha).coerceIn(0f, 1f)
        if (effBright <= 0.004f) return

        val screenScale = screenH / 1080f
        val drawScale = if (previewFracY >= 0f) previewScale else 1f
        val scaledW = boardW * drawScale
        val scaledH = boardH * drawScale
        val marginX = 96f * screenScale
        val marginY = if (previewFracY >= 0f && previewScale < 0.99f) 24f * screenScale else 54f * screenScale
        val availW = max(0f, screenW - marginX * 2f - scaledW)
        val availH = max(0f, screenH - marginY * 2f - scaledH)

        val originX = if (previewFracY >= 0f) {
            marginX + availW * previewFracX
        } else {
            marginX + availW * spotX
        }
        val originY = if (previewFracY >= 0f) {
            marginY + availH * previewFracY
        } else {
            marginY + availH * spotY
        }

        val pal = activePalette
        cardPaint.colorFilter = brightnessFilter(effBright)

        canvas.save()
        canvas.translate(originX, originY)
        if (drawScale != 1f) canvas.scale(drawScale, drawScale)

        // Outer matte housing chassis (Classic and Board styles).
        if (o.style != SplitFlapStyle.FRAMELESS) {
            frameRectF.set(0f, 0f, boardW, boardH)
            frameFillPaint.color = scaleRgb(pal.frameBg, effBright)
            canvas.drawRoundRect(frameRectF, frameCorner, frameCorner, frameFillPaint)

            // Recessed inner tray behind the tiles.
            val insetX = max(8f * screenScale, framePadX - wellPad)
            val insetY = max(8f * screenScale, framePadY - wellPad)
            wellRectF.set(insetX, insetY, boardW - insetX, boardH - insetY)
            wellPaint.color = scaleRgb(pal.wellBg, effBright)
            canvas.drawRoundRect(wellRectF, frameCorner * 0.55f, frameCorner * 0.55f, wellPaint)

            // Subtle machined bezel rim.
            frameRimPaint.strokeWidth = max(1.5f, 1.8f * screenScale)
            frameRimPaint.color = scaleRgb(pal.frameRim, effBright)
            canvas.drawRoundRect(frameRectF, frameCorner, frameCorner, frameRimPaint)
        }

        // Steady colon dots between hours and minutes (Classic and Frameless).
        if (showColonDots) {
            colonPaint.color = scaleRgb(pal.accentText, effBright * 0.72f)
            val r = colonDotR
            dstRectF.set(colonX - r, colonCy - colonGapY - r, colonX + r, colonCy - colonGapY + r)
            canvas.drawRoundRect(dstRectF, r * 0.45f, r * 0.45f, colonPaint)
            dstRectF.set(colonX - r, colonCy + colonGapY - r, colonX + r, colonCy + colonGapY + r)
            canvas.drawRoundRect(dstRectF, r * 0.45f, r * 0.45f, colonPaint)
        }

        // Draw every split-flap module.
        for (i in 0 until slots.size) {
            val s = slots[i]
            val atlas = atlasFor(s.kind) ?: continue
            drawFlap(canvas, s, atlas, effBright)
        }

        canvas.restore()
    }

    private fun drawFlap(canvas: NativeCanvas, s: FlapSlot, atlas: FlapAtlas, effBright: Float) {
        val left = s.x
        val top = s.y
        val right = left + s.w
        val bottom = top + s.h
        val midY = top + s.h * 0.5f

        val bw = atlas.bw
        val bh = atlas.bh
        val halfBh = bh / 2
        val cornerPx = atlas.cornerPx

        if (!s.flipping) {
            val bmp = atlas.get(s.current)
            srcRect.set(0, 0, bw, bh)
            dstRectF.set(left, top, right, bottom)
            canvas.drawBitmap(bmp, srcRect, dstRectF, cardPaint)
            return
        }

        val fromBmp = atlas.get(s.current)
        val toBmp = atlas.get(s.next)
        val theta = flipAngle(s.flipProgress)
        val cosT = cos(theta)
        val sinT = sin(theta)
        val firstHalf = theta <= HALF_PI

        // 1. Static TOP half of the incoming character (revealed as the old top flap falls).
        srcRect.set(0, 0, bw, halfBh)
        dstRectF.set(left, top, right, midY)
        canvas.drawBitmap(toBmp, srcRect, dstRectF, cardPaint)
        if (firstHalf) {
            // Subtle receding shadow while the upper flap still covers it.
            val occl = (cosT * 0.45f * 255f).toInt().coerceIn(0, 255)
            if (occl > 0) {
                shadePaint.color = (occl shl 24)
                canvas.save()
                canvas.clipRect(left, top, right, midY)
                cardRectF.set(left, top, right, bottom)
                canvas.drawRoundRect(cardRectF, cornerPx, cornerPx, shadePaint)
                canvas.restore()
            }
        }

        // 2. Static BOTTOM half of the outgoing character (covered as the new bottom flap lands).
        srcRect.set(0, halfBh, bw, bh)
        dstRectF.set(left, midY, right, bottom)
        canvas.drawBitmap(fromBmp, srcRect, dstRectF, cardPaint)
        if (!firstHalf) {
            // Realistic cast shadow darkening the old bottom half as the falling flap closes over it.
            val cover = (-cosT).coerceIn(0f, 1f)
            val cast = ((0.18f + 0.54f * cover) * 255f).toInt().coerceIn(0, 255)
            if (cast > 0) {
                shadePaint.color = (cast shl 24)
                canvas.save()
                canvas.clipRect(left, midY, right, bottom)
                cardRectF.set(left, top, right, bottom)
                canvas.drawRoundRect(cardRectF, cornerPx, cornerPx, shadePaint)
                canvas.restore()
            }
        }

        // 3. Moving 3D perspective flap half (pre-allocated Matrix.setPolyToPoly).
        val flare = s.w * 0.055f * sinT
        if (firstHalf) {
            val projH = (s.h * 0.5f) * cosT
            if (projH > 0.5f) {
                val fw = bw.toFloat()
                val fHalf = halfBh.toFloat()
                srcQuad[0] = 0f; srcQuad[1] = 0f
                srcQuad[2] = fw; srcQuad[3] = 0f
                srcQuad[4] = fw; srcQuad[5] = fHalf
                srcQuad[6] = 0f; srcQuad[7] = fHalf

                dstQuad[0] = left - flare; dstQuad[1] = midY - projH
                dstQuad[2] = right + flare; dstQuad[3] = midY - projH
                dstQuad[4] = right; dstQuad[5] = midY
                dstQuad[6] = left; dstQuad[7] = midY

                if (flipMatrix.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)) {
                    canvas.save()
                    canvas.concat(flipMatrix)
                    srcRect.set(0, 0, bw, halfBh)
                    dstRectF.set(0f, 0f, fw, fHalf)
                    canvas.drawBitmap(fromBmp, srcRect, dstRectF, cardPaint)

                    // Lambertian darkening as the upper flap tilts away from overhead light.
                    val dark = (sinT * 0.58f * 255f).toInt().coerceIn(0, 255)
                    if (dark > 0) {
                        shadePaint.color = (dark shl 24)
                        canvas.clipRect(0f, 0f, fw, fHalf)
                        cardRectF.set(0f, 0f, fw, bh.toFloat())
                        canvas.drawRoundRect(cardRectF, cornerPx, cornerPx, shadePaint)
                    }
                    canvas.restore()
                }
            }
        } else {
            val projH = (s.h * 0.5f) * (-cosT)
            if (projH > 0.5f) {
                val fw = bw.toFloat()
                val fh = bh.toFloat()
                val fHalf = halfBh.toFloat()
                srcQuad[0] = 0f; srcQuad[1] = fHalf
                srcQuad[2] = fw; srcQuad[3] = fHalf
                srcQuad[4] = fw; srcQuad[5] = fh
                srcQuad[6] = 0f; srcQuad[7] = fh

                dstQuad[0] = left; dstQuad[1] = midY
                dstQuad[2] = right; dstQuad[3] = midY
                dstQuad[4] = right + flare; dstQuad[5] = midY + projH
                dstQuad[6] = left - flare; dstQuad[7] = midY + projH

                if (flipMatrix.setPolyToPoly(srcQuad, 0, dstQuad, 0, 4)) {
                    canvas.save()
                    canvas.concat(flipMatrix)
                    srcRect.set(0, halfBh, bw, bh)
                    dstRectF.set(0f, fHalf, fw, fh)
                    canvas.drawBitmap(toBmp, srcRect, dstRectF, cardPaint)

                    // Subtle matte overhead light catch right past 90°, fading as it lands flat.
                    val sheen = (sinT * 0.12f * effBright * 255f).toInt().coerceIn(0, 255)
                    if (sheen > 0) {
                        highlightPaint.alpha = sheen
                        canvas.clipRect(0f, fHalf, fw, fh)
                        cardRectF.set(0f, 0f, fw, fh)
                        canvas.drawRoundRect(cardRectF, cornerPx, cornerPx, highlightPaint)
                    }
                    canvas.restore()
                }
            }
        }

        // 4. Crisp hinge seam line and stationary axle pins anchored over the center seam during the flip.
        val gapHalf = max(1.1f, s.h * 0.009f)
        canvas.drawRect(left, midY - gapHalf, right, midY + gapHalf, seamOverlayPaint)

        val pinW = max(3f, s.w * 0.048f)
        val pinH = max(7f, s.h * 0.088f)
        val pinR = pinW * 0.35f
        val pinTop = midY - pinH * 0.5f
        val pinBot = midY + pinH * 0.5f
        pinOverlayPaint.color = scaleRgb(activePalette.hingePin, effBright)
        pinSpecOverlayPaint.color = scaleRgb(activePalette.hingeSpec, effBright)
        dstRectF.set(left, pinTop, left + pinW, pinBot)
        canvas.drawRoundRect(dstRectF, pinR, pinR, pinOverlayPaint)
        dstRectF.set(right - pinW, pinTop, right, pinBot)
        canvas.drawRoundRect(dstRectF, pinR, pinR, pinOverlayPaint)
        val specH = max(1.2f, pinH * 0.16f)
        canvas.drawRect(left + pinW * 0.2f, pinTop + specH, left + pinW * 0.8f, pinTop + specH * 2f, pinSpecOverlayPaint)
        canvas.drawRect(right - pinW * 0.8f, pinTop + specH, right - pinW * 0.2f, pinTop + specH * 2f, pinSpecOverlayPaint)
    }

    private fun disposeAtlases() {
        timeAtlas?.recycle(); timeAtlas = null
        ampmAtlas?.recycle(); ampmAtlas = null
        dateAtlas?.recycle(); dateAtlas = null
        boardTimeAtlas?.recycle(); boardTimeAtlas = null
        boardDateAtlas?.recycle(); boardDateAtlas = null
    }

    fun dispose() {
        disposeAtlases()
    }

    private companion object {
        const val FADE_IDLE = 0
        const val FADE_OUT = 1
        const val FADE_IN = 2
        const val HALF_PI = (PI * 0.5).toFloat()
    }
}

/**
 * Gravity-weighted mechanical flip curve (0..1 -> 0..π radians):
 * releases from the top catch and accelerates downward past horizontal, lands cleanly on the
 * bottom stop at 90% progress, then settles with a subtle tactile micro-tap.
 */
private fun flipAngle(p: Float): Float {
    val c = p.coerceIn(0f, 1f)
    val halfPi = (PI * 0.5).toFloat()
    return when {
        c <= 0.5f -> {
            val u = c * 2f
            halfPi * (0.32f * u + 0.68f * u * u)
        }
        c <= 0.90f -> {
            val u = (c - 0.5f) / 0.40f
            halfPi + halfPi * (1.34f * u - 0.34f * u * u)
        }
        else -> {
            val u = (c - 0.90f) / 0.10f
            PI.toFloat() - sin(u * PI.toFloat()) * 0.11f
        }
    }
}

private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

private fun scaleRgb(argb: Int, scale: Float): Int {
    val s = scale.coerceIn(0f, 1f)
    val a = (argb ushr 24) and 0xFF
    val r = (((argb shr 16) and 0xFF) * s).roundToInt().coerceIn(0, 255)
    val g = (((argb shr 8) and 0xFF) * s).roundToInt().coerceIn(0, 255)
    val b = ((argb and 0xFF) * s).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (r shl 16) or (g shl 8) or b
}

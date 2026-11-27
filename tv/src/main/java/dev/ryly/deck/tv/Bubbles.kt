package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.Canvas as NativeCanvas
import android.graphics.ComposeShader
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import android.graphics.SweepGradient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.materialkolor.hct.Hct
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Bubbles screen saver, after Windows' one: see-through soap bubbles appear one at a time
 * over [fillSeconds], then drift around the screen, bouncing off its edges and each other. It draws
 * no background, so whatever is under it (DeckTV's Home) shows through, darkened with Dim screen.
 */
@Composable
fun Bubbles(o: BubbleOptions, modifier: Modifier = Modifier, fillSeconds: Float = FILL_SECONDS) {
    val sim = remember { BubbleSim() }
    val latest by rememberUpdatedState(o)
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sim) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) sim.advance((t - last) / 1e9f, latest, fillSeconds)
                last = t
                frame = t
            }
        }
    }
    // Fades in with the bubbles, and follows the switch in the preview.
    val dim by animateFloatAsState(if (o.dim) DIM else 0f, tween(1500), label = "dim")
    Canvas(modifier.fillMaxSize()) {
        frame // Redraws every frame.
        if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
        sim.resize(size.width, size.height)
        drawIntoCanvas { sim.draw(it.nativeCanvas, latest) }
    }
}

/** How dark Dim screen makes what's under the bubbles. */
private const val DIM = 0.6f

/** How long the screen saver takes to show all its bubbles. */
private const val FILL_SECONDS = 60f

/** Bubbles' speed, in screen heights per second. */
private const val SPEED = 0.16f

/** How long a new bubble takes to grow to full size. */
private const val GROW_SECONDS = 0.7f

/** How fast a bubble's color fades to its next one, in seconds, and how long it holds. */
private const val FADE_MIN = 0.4f
private const val FADE_MAX = 2.2f
private const val HOLD_MAX = 2.5f

/** The bubble masks' size in pixels; each bubble scales them to its own. */
private const val SPRITE = 384

private class Bubble(
    var x: Float,
    var y: Float,
    var vx: Float,
    var vy: Float,
    /** Its size relative to the others, so they're not all the same. */
    val scale: Float,
    /** Its color without Custom color, fading from [fromHue] to [toHue]. */
    var hue: Float,
) {
    /** 0 to 1 while it grows in. */
    var grow = 0f
    var fromHue = hue
    var toHue = hue
    var fade = 1f
    var fadeSeconds = 1f
    var hold = Random.nextFloat() * HOLD_MAX

    /** Fades to a new color now and then, at random, the way Windows' bubbles flicker between colors. */
    fun shiftColor(dt: Float) {
        if (fade < 1f) {
            fade = min(1f, fade + dt / fadeSeconds)
            val t = smooth(fade)
            hue = fromHue + (toHue - fromHue) * t
            return
        }
        hold -= dt
        if (hold > 0f) return
        fromHue = (hue % 360f + 360f) % 360f
        hue = fromHue
        toHue = fromHue + (if (Random.nextBoolean()) 1f else -1f) * (60f + Random.nextFloat() * 160f)
        fade = 0f
        fadeSeconds = FADE_MIN + Random.nextFloat() * (FADE_MAX - FADE_MIN)
        hold = Random.nextFloat() * HOLD_MAX
    }
}

private class BubbleSim {
    private val bubbles = ArrayList<Bubble>()
    private val paint = Paint().apply { isFilterBitmap = true }
    private val sprites = BubbleSprites()
    private var w = 0f
    private var h = 0f
    private var elapsed = 0f
    private var nextSpawn = 0f

    fun resize(width: Float, height: Float) {
        w = width
        h = height
    }

    private fun radius(b: Bubble, o: BubbleOptions) = o.size.radius * h * b.scale

    fun advance(seconds: Float, o: BubbleOptions, fillSeconds: Float) {
        if (w == 0f || h == 0f) return
        val dt = min(seconds, 0.05f)
        elapsed += dt

        // Fewer picked than are on screen: the newest go.
        while (bubbles.size > o.count) bubbles.removeAt(bubbles.lastIndex)
        // One now, then the rest spread over fillSeconds.
        if (bubbles.size < o.count && elapsed >= nextSpawn && spawn(o)) {
            nextSpawn = elapsed + fillSeconds / o.count
        }

        for (b in bubbles) {
            b.grow = min(1f, b.grow + dt / GROW_SECONDS)
            b.shiftColor(dt)
        }

        // Two steps a frame, so fast pairs don't pass through each other.
        repeat(2) { step(dt / 2f, o) }
    }

    /** Adds a bubble where it has room. False if there's none this frame. */
    private fun spawn(o: BubbleOptions): Boolean {
        val scale = 0.75f + Random.nextFloat() * 0.5f
        val r = o.size.radius * h * scale
        if (2 * r >= min(w, h)) return false
        repeat(30) {
            val x = r + Random.nextFloat() * (w - 2 * r)
            val y = r + Random.nextFloat() * (h - 2 * r)
            if (bubbles.all { hypot(it.x - x, it.y - y) > radius(it, o) + r + 4f }) {
                val angle = Random.nextFloat() * 2f * PI.toFloat()
                val speed = SPEED * h * (0.7f + Random.nextFloat() * 0.6f)
                bubbles += Bubble(x, y, cos(angle) * speed, sin(angle) * speed, scale, Random.nextFloat() * 360f)
                return true
            }
        }
        return false
    }

    private fun step(dt: Float, o: BubbleOptions) {
        for (b in bubbles) {
            b.x += b.vx * dt
            b.y += b.vy * dt
            val r = radius(b, o) * b.grow
            if (b.x < r) { b.x = r; b.vx = abs(b.vx) }
            if (b.x > w - r) { b.x = w - r; b.vx = -abs(b.vx) }
            if (b.y < r) { b.y = r; b.vy = abs(b.vy) }
            if (b.y > h - r) { b.y = h - r; b.vy = -abs(b.vy) }
        }
        // Elastic bounces, heavier for bigger bubbles.
        for (i in bubbles.indices) for (j in i + 1 until bubbles.size) {
            val a = bubbles[i]
            val b = bubbles[j]
            val ra = radius(a, o) * a.grow
            val rb = radius(b, o) * b.grow
            val dx = b.x - a.x
            val dy = b.y - a.y
            val d = hypot(dx, dy)
            val overlap = ra + rb - d
            if (overlap <= 0f || d < 0.001f) continue
            val nx = dx / d
            val ny = dy / d
            val ma = ra * ra
            val mb = rb * rb
            // Push apart, by mass.
            a.x -= nx * overlap * mb / (ma + mb)
            a.y -= ny * overlap * mb / (ma + mb)
            b.x += nx * overlap * ma / (ma + mb)
            b.y += ny * overlap * ma / (ma + mb)
            // Only when moving toward each other.
            val closing = (a.vx - b.vx) * nx + (a.vy - b.vy) * ny
            if (closing <= 0f) continue
            val ia = 2f * mb / (ma + mb) * closing
            val ib = 2f * ma / (ma + mb) * closing
            a.vx -= ia * nx
            a.vy -= ia * ny
            b.vx += ib * nx
            b.vy += ib * ny
        }
    }

    fun draw(canvas: NativeCanvas, o: BubbleOptions) {
        if (w == 0f || h == 0f) return
        val alpha = (o.brightness * 255f).roundToInt().coerceIn(0, 255) shl 24
        for (b in bubbles) {
            // The film's two colors, a little apart, so the rim shifts between them like a soap film.
            val a: Int
            val c: Int
            if (o.customColor && o.hue < 0f) {
                a = CLEAR_A
                c = CLEAR_B
            } else {
                val hue = if (o.customColor) o.hue else b.hue
                a = tint(hue)
                c = tint(hue + 45f)
            }
            val s = 2f * radius(b, o) * easeOut(b.grow) / SPRITE
            canvas.save()
            canvas.translate(b.x, b.y)
            canvas.scale(s, s)
            // Masks: the paint's color fills them.
            paint.color = alpha or (a and 0xFFFFFF)
            canvas.drawBitmap(sprites.filmA, -SPRITE / 2f, -SPRITE / 2f, paint)
            paint.color = alpha or (c and 0xFFFFFF)
            canvas.drawBitmap(sprites.filmB, -SPRITE / 2f, -SPRITE / 2f, paint)
            paint.color = alpha or 0xFFFFFF
            canvas.drawBitmap(sprites.shine, -SPRITE / 2f, -SPRITE / 2f, paint)
            canvas.restore()
        }
    }
}

/** Fast at first, settling at 1, with a slight overshoot like a bubble being blown. */
private fun easeOut(t: Float): Float {
    val c = 1.4f
    val x = t - 1f
    return 1f + (c + 1f) * x * x * x + c * x * x
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/**
 * A bubble's masks, drawn once and colored as they're drawn, so changing colors costs nothing:
 * the film (a clear middle and a rim) split in two halves that shift around it, and the shine (a
 * sharp oval glint at the top left and a faint bright edge).
 */
private class BubbleSprites {
    val filmA: Bitmap = film(floatArrayOf(1f, 0.25f, 0.9f, 0.1f, 1f, 0.35f, 1f))
    val filmB: Bitmap = film(floatArrayOf(0f, 0.75f, 0.1f, 0.9f, 0f, 0.65f, 0f))
    val shine: Bitmap = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ALPHA_8).also { bmp ->
        val c = NativeCanvas(bmp)
        val r = SPRITE / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.02f
        paint.color = 0x40FFFFFF
        c.drawCircle(r, r, r * 0.985f, paint)
        // The glint: a crisp oval along the rim, top left.
        paint.style = Paint.Style.FILL
        paint.color = 0xF0FFFFFF.toInt()
        c.save()
        c.rotate(-45f, r, r)
        val cy = r - r * 0.7f
        c.drawOval(RectF(r - r * 0.2f, cy - r * 0.065f, r + r * 0.2f, cy + r * 0.065f), paint)
        c.restore()
    }

    /** The film's mask, with [around] its strength at even steps around the rim. */
    private fun film(around: FloatArray): Bitmap {
        val bmp = Bitmap.createBitmap(SPRITE, SPRITE, Bitmap.Config.ALPHA_8)
        val r = SPRITE / 2f
        val sweep = SweepGradient(r, r, IntArray(around.size) { ((around[it] * 255f).roundToInt() shl 24) or 0xFFFFFF }, null)
        val mask = RadialGradient(
            r, r, r,
            intArrayOf(0x00000000, 0x14000000, 0x30000000, 0xB0000000.toInt(), 0xE0000000.toInt(), 0x00000000),
            floatArrayOf(0f, 0.55f, 0.78f, 0.93f, 0.975f, 1f),
            Shader.TileMode.CLAMP,
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = ComposeShader(sweep, mask, PorterDuff.Mode.DST_IN) }
        NativeCanvas(bmp).drawCircle(r, r, r, paint)
        return bmp
    }
}

/** A clear bubble's film: faintly blue and pink. */
private const val CLEAR_A = 0xFFDCE8FF.toInt()
private const val CLEAR_B = 0xFFFFE0F0.toInt()

/** Every whole hue's bubble color, worked out once: HCT is too slow for every bubble every frame. */
private val TINTS: IntArray by lazy { IntArray(360) { Hct.from(it.toDouble(), 60.0, 72.0).toInt() } }

private fun tint(hue: Float): Int = TINTS[((hue.roundToInt() % 360) + 360) % 360]

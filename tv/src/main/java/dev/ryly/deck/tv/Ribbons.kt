package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Shader
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random
import android.graphics.Color as AColor

/**
 * DeckTV's Ribbons screen saver, after Windows' one: glowing ribbons that wander, twist and come
 * nearer and farther over black, adding up to white where they cross. [RibbonStyle.GLOW] draws
 * soft bands that taper to a point; [RibbonStyle.AURORA] draws each ribbon as many thin lines,
 * like an aurora. Always moving, so nothing burns in.
 */
@Composable
fun Ribbons(o: RibbonOptions, modifier: Modifier = Modifier) {
    val sim = remember(o.count, o.style) { RibbonSim(o.count, o.style) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sim) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) sim.advance((t - last) / 1e9f)
                last = t
                frame = t
            }
        }
    }
    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        frame // Redraws every frame.
        sim.resize(size.width, size.height)
        drawIntoCanvas { sim.draw(it.nativeCanvas, o.brightness) }
    }
}

/**
 * One line along a ribbon's length: [u] across its width (-1 to 1, past that is glow), plus [px]
 * pixels at 1080p; [alpha] of its color, mixed [white] of the way to white.
 */
private class Lane(val u: Float, val px: Float, val alpha: Float, val white: Float = 0f)

/** A soft band: a whiter core, its color, then a faint glow out past its edges. */
private val GLOW_LANES = listOf(
    Lane(-2f, 0f, 0f), Lane(-1f, 0f, 0.5f), Lane(-0.6f, 0f, 1f, 0.1f),
    Lane(0f, 0f, 1f, 0.45f),
    Lane(0.6f, 0f, 1f, 0.1f), Lane(1f, 0f, 0.5f), Lane(2f, 0f, 0f),
)

/** Aurora: one band edge to edge, its lines drawn by [AURORA_TEXTURE]. */
private val AURORA_LANES = listOf(Lane(-1f, 0f, 1f, 0.2f), Lane(1f, 0f, 1f, 0.2f))

/** Aurora's texture: [TEX_W] across the ribbon by [TEX_H] along it, repeated every [RUNG_PX]. */
private const val TEX_W = 128
private const val TEX_H = 32
/** A faint glow between Aurora's lines. */
private const val HAZE = 0.07f
private const val RUNG_PX = 34f

/**
 * Aurora's lines, white on clear, tinted by each ribbon's color: lines along the ribbon, brighter
 * at its edges, and a fainter one across it. The GPU smooths them, and squeezes them together
 * where the ribbon twists, so they bunch up bright there.
 */
private val AURORA_TEXTURE: BitmapShader by lazy {
    fun line(d: Float) = exp(-d * d / 1.6f)
    val lines = 18
    val pixels = IntArray(TEX_W * TEX_H)
    for (y in 0 until TEX_H) for (x in 0 until TEX_W) {
        val pos = x / (TEX_W - 1f) * lines
        val near = pos.roundToInt()
        val edge = near == 0 || near == lines
        val along = line((pos - near) * (TEX_W - 1f) / lines) * if (edge) 1f else 0.85f
        val across = line(min(y, TEX_H - y).toFloat()) * 0.25f
        val a = (min(1f, HAZE + along + across) * 255).toInt()
        pixels[y * TEX_W + x] = (a shl 24) or 0xFFFFFF
    }
    val bitmap = Bitmap.createBitmap(pixels, TEX_W, TEX_H, Bitmap.Config.ARGB_8888)
    bitmap.setHasMipMap(true)
    BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.REPEAT)
}

/** The ribbons' movement, in pixels, stepped at a fixed rate so it's the same at any frame rate. */
private class RibbonSim(count: Int, style: RibbonStyle) {
    private val ribbons = List(count) { i -> Ribbon(style, hue = 360f * i / count + Random.nextFloat() * 40f) }
    private var w = 0f
    private var h = 0f
    private var pending = 0f
    // Added, so where ribbons cross they glow brighter, up to white.
    private val paint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        if (style == RibbonStyle.AURORA) shader = AURORA_TEXTURE
    }

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 0f
        w = width
        h = height
        if (first) ribbons.forEach { it.place(w, h) }
    }

    fun advance(seconds: Float) {
        if (w == 0f) return
        // After a long pause (DeckTV in the background), carry on instead of catching up.
        pending = min(pending + seconds, 0.25f)
        while (pending >= STEP) {
            pending -= STEP
            ribbons.forEach { it.step(w, h) }
        }
    }

    fun draw(canvas: NativeCanvas, brightness: Float) = ribbons.forEach { it.draw(canvas, paint, brightness) }
}

/**
 * One ribbon. Its head turns a little at random and steers back in near the edges. It twists as it
 * goes, and drifts nearer and farther, so it widens, narrows and brightens.
 */
private class Ribbon(private val style: RibbonStyle, private var hue: Float) {
    private val aurora = style == RibbonStyle.AURORA
    private val lanes = if (aurora) AURORA_LANES else GLOW_LANES
    private val cols = lanes.size

    private var x = 0f
    private var y = 0f
    private var angle = 0f
    private var turn = 0f
    private var twist = Random.nextFloat() * PI.toFloat()
    private var twistSpeed = 0.02f
    private var depth = 1f
    private var depthSpeed = 0f
    private var scale = 1f

    // The trail, oldest first from [start]: each point, the unit normal across it, its signed
    // half width, color and light.
    private val px = FloatArray(LENGTH)
    private val py = FloatArray(LENGTH)
    private val nx = FloatArray(LENGTH)
    private val ny = FloatArray(LENGTH)
    private val half = FloatArray(LENGTH)
    private val rgb = IntArray(LENGTH)
    private val light = FloatArray(LENGTH)
    private var start = 0
    private var size = 0

    private val verts = FloatArray(LENGTH * cols * 2)
    private val colors = IntArray(LENGTH * cols)
    private val indices = gridIndices(cols, LENGTH)

    /** Aurora: where each point is along the ribbon, in pixels at 1080p, for its texture. */
    private val dist = DoubleArray(LENGTH)
    private var travelled = 0.0
    private val texs = if (aurora) FloatArray(LENGTH * 4) else null

    fun place(w: Float, h: Float) {
        scale = h / 1080f
        x = w * (0.2f + Random.nextFloat() * 0.6f)
        y = h * (0.2f + Random.nextFloat() * 0.6f)
        angle = Random.nextFloat() * 2f * PI.toFloat()
        depth = 0.7f + Random.nextFloat() * 0.6f
    }

    fun step(w: Float, h: Float) {
        turn = (turn * 0.985f + (Random.nextFloat() - 0.5f) * 0.004f).coerceIn(-0.03f, 0.03f)
        val margin = min(w, h) * 0.1f
        if (x < margin || x > w - margin || y < margin || y > h - margin) {
            var off = atan2(h / 2 - y, w / 2 - x) - angle
            while (off > PI) off -= 2f * PI.toFloat()
            while (off < -PI) off += 2f * PI.toFloat()
            turn = (turn + if (off > 0) 0.006f else -0.006f).coerceIn(-0.05f, 0.05f)
        }
        angle += turn
        // Nearer moves faster across the screen, as it would in 3D.
        x += cos(angle) * SPEED * scale * depth
        y += sin(angle) * SPEED * scale * depth
        travelled += SPEED * depth
        twistSpeed = (twistSpeed + (Random.nextFloat() - 0.5f) * 0.003f).coerceIn(if (aurora) 0.015f else 0.006f, if (aurora) 0.06f else 0.04f)
        twist += twistSpeed
        depthSpeed = (depthSpeed * 0.99f + (Random.nextFloat() - 0.5f) * 0.0006f).coerceIn(-0.006f, 0.006f)
        depth += depthSpeed
        if (depth !in 0.55f..1.6f) {
            depth = depth.coerceIn(0.55f, 1.6f)
            depthSpeed = -depthSpeed
        }
        hue = (hue + if (aurora) 0.08f else 0.04f) % 360f

        val facing = cos(twist)
        val i = (start + size) % LENGTH
        px[i] = x
        py[i] = y
        nx[i] = -sin(angle)
        ny[i] = cos(angle)
        // Glow keeps some width edge-on; Aurora's lines pinch together where it twists.
        half[i] = scale * depth * if (aurora) AURORA_HALF * facing else GLOW_HALF * (0.4f + 0.6f * abs(facing))
        rgb[i] = AColor.HSVToColor(floatArrayOf(hue, if (aurora) 0.75f else 0.9f, 1f))
        light[i] = (0.45f + 0.4f * depth).coerceAtMost(1f) * (0.7f + 0.3f * abs(facing))
        dist[i] = travelled
        if (size < LENGTH) size++ else start = (start + 1) % LENGTH
    }

    fun draw(canvas: NativeCanvas, paint: Paint, brightness: Float) {
        val n = size
        if (n < 2) return
        // Aurora's lines stay put along the ribbon as it grows at the head and fades at the tail.
        val tail = dist[start]
        val phase = tail % RUNG_PX
        for (k in 0 until n) {
            val i = (start + k) % LENGTH
            val t = k / (n - 1f) // 0 at the tail, 1 at the head
            val fade = smooth(t / 0.45f) * light[i] * brightness
            // Glow tapers to a point at the tail, and rounds off at the head.
            val width = if (aurora) half[i] else half[i] * t.pow(0.6f) * smooth((n - 1 - k) / 8f).pow(0.5f)
            for (c in 0 until cols) {
                val lane = lanes[c]
                val off = lane.u * width + lane.px * scale
                val v = (k * cols + c) * 2
                verts[v] = px[i] + nx[i] * off
                verts[v + 1] = py[i] + ny[i] * off
                colors[k * cols + c] = tint(rgb[i], lane.white, lane.alpha * fade)
            }
            texs?.let {
                val v = ((dist[i] - tail + phase) / RUNG_PX * TEX_H).toFloat()
                it[k * 4] = 0f; it[k * 4 + 1] = v
                it[k * 4 + 2] = TEX_W.toFloat(); it[k * 4 + 3] = v
            }
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES, n * cols * 2, verts, 0, texs, 0, colors, 0,
            indices, 0, (n - 1) * (cols - 1) * 6, paint,
        )
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** [rgb] mixed [white] of the way to white, at [alpha]. */
private fun tint(rgb: Int, white: Float, alpha: Float): Int {
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    val a = (alpha * 255f).toInt().coerceIn(0, 255)
    return (a shl 24) or
        ((r + ((255 - r) * white).toInt()) shl 16) or
        ((g + ((255 - g) * white).toInt()) shl 8) or
        (b + ((255 - b) * white).toInt())
}

/** Two triangles for each cell of a grid [cols] wide and [rows] long, one row after another. */
private fun gridIndices(cols: Int, rows: Int): ShortArray {
    val out = ShortArray((rows - 1) * (cols - 1) * 6)
    var o = 0
    for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
        val a = r * cols + c
        val b = a + cols
        for (v in intArrayOf(a, a + 1, b, a + 1, b + 1, b)) out[o++] = v.toShort()
    }
    return out
}

private const val STEP = 1f / 60f
private const val LENGTH = 420
/** Pixels per step, at 1080p. */
private const val SPEED = 6f
private const val GLOW_HALF = 22f
private const val AURORA_HALF = 75f

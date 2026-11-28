package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Mystify screen saver, after Windows' classic Mystify, slowed down for a living room:
 * bouncing polygon outlines with fading trails over pure OLED black, always slowly moving so
 * nothing burns in. [MystifyStyle.CLASSIC] draws crisp glowing wireframes with spaced echoes;
 * [MystifyStyle.GLOW] draws softer, wider trails that weave together into luminous bands.
 * Everything renders in one batched GPU vertex draw call per frame with zero steady-state
 * allocations.
 */
@Composable
fun Mystify(o: MystifyOptions, modifier: Modifier = Modifier) {
    val sim = remember { MystifySim() }
    val latest by rememberUpdatedState(o)
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sim) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) sim.advance((t - last) / 1e9f, latest)
                last = t
                frame = t
            }
        }
    }
    Canvas(modifier.fillMaxSize().background(Color.Black)) {
        frame // Redraws every frame.
        sim.resize(size.width, size.height)
        drawIntoCanvas { sim.draw(it.nativeCanvas, latest) }
    }
}

private const val STEP = 1f / 60f
private const val MAX_SHAPES = 3
private const val MAX_SIDES = 6
private const val MAX_ECHOES = 18
private const val MAX_HISTORY = 160
private const val MAX_SEGMENTS = MAX_SHAPES * MAX_SIDES * MAX_ECHOES

/** Size of the radially-symmetric line-cap textures; center slice stretches along each segment. */
private const val LINE_TEX = 64

/** Vertex speed range in screen heights per second: slow and unhurried for a big TV. */
private const val MIN_SPEED = 0.065f
private const val MAX_SPEED = 0.115f
private const val MIN_AXIS_SPEED = 0.022f

/** Inset from screen edges, in pixels at 1080p, so glowing lines stay inside the frame. */
private const val EDGE_MARGIN = 26f

private fun MystifyTrails.echoCount(style: MystifyStyle): Int = when (style) {
    MystifyStyle.CLASSIC -> when (this) {
        MystifyTrails.SHORT -> 6
        MystifyTrails.MEDIUM -> 11
        MystifyTrails.LONG -> 16
    }
    MystifyStyle.GLOW -> when (this) {
        MystifyTrails.SHORT -> 8
        MystifyTrails.MEDIUM -> 12
        MystifyTrails.LONG -> 18
    }
}

private fun MystifyStyle.echoStride(): Int = when (this) {
    MystifyStyle.CLASSIC -> 8
    MystifyStyle.GLOW -> 6
}

/**
 * Crisp wireframe line sprite: solid anti-aliased core with a faint halo and strictly zero alpha
 * at the border so clamped quads never bleed and slow sub-pixel motion never shimmers.
 */
private val CLASSIC_LINE_SHADER: BitmapShader by lazy {
    lineShader { r ->
        val core = 1f - smooth((r - 0.18f) / 0.14f)
        val halo = 0.24f * exp(-r * r * 6.5f) * (1f - smooth((r - 0.65f) / 0.35f))
        min(1f, core + halo)
    }
}

/**
 * Soft glowing line sprite: bright inner core with a wide Gaussian bloom falling off smoothly to
 * zero at the border, designed to stack gently with additive blending.
 */
private val GLOW_LINE_SHADER: BitmapShader by lazy {
    lineShader { r ->
        val core = 0.85f * (1f - smooth((r - 0.12f) / 0.16f))
        val bloom = 0.58f * exp(-r * r * 3.4f) * (1f - smooth((r - 0.62f) / 0.38f))
        min(1f, core + bloom)
    }
}

private fun lineShader(profile: (Float) -> Float): BitmapShader {
    val pixels = IntArray(LINE_TEX * LINE_TEX)
    val half = LINE_TEX * 0.5f
    for (y in 0 until LINE_TEX) {
        val dy = (y + 0.5f) / half - 1f
        for (x in 0 until LINE_TEX) {
            val dx = (x + 0.5f) / half - 1f
            val r = hypot(dx, dy)
            val a = if (r >= 1f) 0f else profile(r).coerceIn(0f, 1f)
            pixels[y * LINE_TEX + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
        }
    }
    val bmp = Bitmap.createBitmap(pixels, LINE_TEX, LINE_TEX, Bitmap.Config.ARGB_8888)
    return BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Every whole hue's color in HCT so all hues share calm, balanced luminance on an OLED TV. */
private val PALETTE: IntArray by lazy {
    IntArray(360) { Hct.from(it.toDouble(), 66.0, 68.0).toInt() }
}

private fun hueRgb(hue: Float): Int = PALETTE[((hue.roundToInt() % 360) + 360) % 360]

/**
 * One bouncing polygon. Holds [MAX_SIDES] independent vertices and a per-frame ring buffer of
 * [MAX_HISTORY] snapshots so changing the side count, style, or trail length updates live with
 * smooth 60 fps gliding echoes.
 */
private class Polygon(initialHue: Float, private val hueRate: Float) {
    private val vx = FloatArray(MAX_SIDES)
    private val vy = FloatArray(MAX_SIDES)
    private val dx = FloatArray(MAX_SIDES)
    private val dy = FloatArray(MAX_SIDES)
    private var hue = initialHue

    // Ring buffer of past frames: [head] is the most recent frame.
    val histX = FloatArray(MAX_HISTORY * MAX_SIDES)
    val histY = FloatArray(MAX_HISTORY * MAX_SIDES)
    val histRgb = IntArray(MAX_HISTORY)
    var head = 0
        private set
    var count = 0
        private set

    fun reset(w: Float, h: Float) {
        val scale = h / 1080f
        val margin = EDGE_MARGIN * scale
        val minSpd = MIN_SPEED * h
        val maxSpd = MAX_SPEED * h
        for (i in 0 until MAX_SIDES) {
            vx[i] = margin + Random.nextFloat() * (w - 2f * margin)
            vy[i] = margin + Random.nextFloat() * (h - 2f * margin)
            val angle = Random.nextFloat() * 2f * PI.toFloat()
            val speed = minSpd + Random.nextFloat() * (maxSpd - minSpd)
            dx[i] = clampAxis(cos(angle) * speed, MIN_AXIS_SPEED * h)
            dy[i] = clampAxis(sin(angle) * speed, MIN_AXIS_SPEED * h)
        }
        head = 0
        count = 0
        // Pre-warm so frame 1 already shows full graceful trails.
        repeat(MAX_HISTORY) { step(w, h) }
    }

    fun step(w: Float, h: Float) {
        val scale = h / 1080f
        val margin = EDGE_MARGIN * scale
        val minSpd = MIN_SPEED * h
        val maxSpd = MAX_SPEED * h
        val minAxis = MIN_AXIS_SPEED * h

        for (i in 0 until MAX_SIDES) {
            var x = vx[i] + dx[i] * STEP
            var y = vy[i] + dy[i] * STEP
            var bounced = false

            if (x < margin) {
                x = margin + (margin - x)
                dx[i] = abs(dx[i])
                bounced = true
            } else if (x > w - margin) {
                x = (w - margin) - (x - (w - margin))
                dx[i] = -abs(dx[i])
                bounced = true
            }

            if (y < margin) {
                y = margin + (margin - y)
                dy[i] = abs(dy[i])
                bounced = true
            } else if (y > h - margin) {
                y = (h - margin) - (y - (h - margin))
                dy[i] = -abs(dy[i])
                bounced = true
            }

            if (bounced) {
                // Tiny organic speed/angle variation on bounce so paths never lock into a short loop.
                val nudge = 0.94f + Random.nextFloat() * 0.12f
                val ndx = clampAxis(dx[i] * nudge, minAxis)
                val ndy = clampAxis(dy[i] * (2f - nudge), minAxis)
                val spd = hypot(ndx, ndy).coerceAtLeast(1f)
                val clamped = spd.coerceIn(minSpd, maxSpd)
                dx[i] = ndx * (clamped / spd)
                dy[i] = ndy * (clamped / spd)
            }

            vx[i] = x.coerceIn(margin, w - margin)
            vy[i] = y.coerceIn(margin, h - margin)
        }

        hue = (hue + hueRate * STEP) % 360f

        head = (head + 1) % MAX_HISTORY
        val base = head * MAX_SIDES
        for (i in 0 until MAX_SIDES) {
            histX[base + i] = vx[i]
            histY[base + i] = vy[i]
        }
        histRgb[head] = hueRgb(hue)
        if (count < MAX_HISTORY) count++
    }
}

private fun clampAxis(v: Float, minAbs: Float): Float = when {
    v >= 0f && v < minAbs -> minAbs
    v < 0f && v > -minAbs -> -minAbs
    else -> v
}

/**
 * Batched Mystify simulation and renderer. Pre-allocates all polygon history and GPU vertex
 * buffers once for the maximum configuration so every frame does zero heap allocations.
 */
private class MystifySim {
    private val shapes: List<Polygon> = run {
        val baseHue = Random.nextFloat() * 360f
        List(MAX_SHAPES) { i ->
            Polygon(
                initialHue = (baseHue + i * (360f / MAX_SHAPES)) % 360f,
                hueRate = 4.2f + i * 1.4f,
            )
        }
    }

    private val classicPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = CLASSIC_LINE_SHADER
    }
    private val glowPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = GLOW_LINE_SHADER
    }

    // 8 vertices (4 columns × 2 rows) and 6 triangles (18 indices) per capsule segment.
    private val verts = FloatArray(MAX_SEGMENTS * 16)
    private val colors = IntArray(MAX_SEGMENTS * 8)
    private val texs = capsuleTexs(MAX_SEGMENTS, LINE_TEX.toFloat())
    private val indices = capsuleIndices(MAX_SEGMENTS)

    private var w = 0f
    private var h = 0f
    private var pending = 0f

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 0f
        w = width
        h = height
        if (first && w > 0f && h > 0f) {
            shapes.forEach { it.reset(w, h) }
        }
    }

    fun advance(seconds: Float, o: MystifyOptions) {
        if (w == 0f || h == 0f) return
        // After a long pause (DeckTV in the background), carry on instead of catching up.
        pending = min(pending + seconds, 0.25f)
        while (pending >= STEP) {
            pending -= STEP
            for (i in 0 until MAX_SHAPES) shapes[i].step(w, h)
        }
    }

    fun draw(canvas: NativeCanvas, o: MystifyOptions) {
        if (w == 0f || h == 0f) return
        val scale = h / 1080f
        val shapeCount = o.count.coerceIn(1, MAX_SHAPES)
        val sides = o.sides.coerceIn(3, MAX_SIDES)
        val style = o.style
        val echoes = o.trails.echoCount(style).coerceIn(1, MAX_ECHOES)
        val stride = style.echoStride()
        val halfW = (if (style == MystifyStyle.CLASSIC) 5.5f else 11.5f) * scale

        var seg = 0
        for (s in 0 until shapeCount) {
            val poly = shapes[s]
            if (poly.count == 0) continue

            // Draw oldest echo first, leading polygon last.
            for (e in echoes - 1 downTo 0) {
                val age = e * stride
                if (age >= poly.count) continue
                val idx = (poly.head - age + MAX_HISTORY) % MAX_HISTORY
                val base = idx * MAX_SIDES
                val t = if (echoes == 1) 1f else 1f - e / (echoes - 1f) // 0 at tail, 1 at head

                val alpha: Float
                val white: Float
                if (style == MystifyStyle.CLASSIC) {
                    val curve = 0.08f + 0.92f * t.pow(1.75f)
                    alpha = (curve * 0.88f * o.brightness).coerceIn(0f, 1f)
                    white = if (e == 0) 0.38f else 0.14f * t.pow(2f)
                } else {
                    val curve = 0.06f + 0.94f * t.pow(1.5f)
                    alpha = (curve * 0.42f * o.brightness).coerceIn(0f, 1f)
                    white = if (e == 0) 0.28f else 0.10f * t.pow(2f)
                }
                val argb = tint(poly.histRgb[idx], white, alpha)

                for (v in 0 until sides) {
                    val next = if (v + 1 < sides) v + 1 else 0
                    val x1 = poly.histX[base + v]
                    val y1 = poly.histY[base + v]
                    val x2 = poly.histX[base + next]
                    val y2 = poly.histY[base + next]
                    writeCapsule(seg++, x1, y1, x2, y2, halfW, argb)
                }
            }
        }

        if (seg == 0) return
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            seg * 16, verts, 0,
            texs, 0,
            colors, 0,
            indices, 0, seg * 18,
            if (style == MystifyStyle.CLASSIC) classicPaint else glowPaint,
        )
    }

    /**
     * Emits one 3-quad capsule strip (left round cap, body, right round cap) for the segment
     * ([x1], [y1]) -> ([x2], [y2]) with half-width [halfW] and packed color [argb].
     */
    private fun writeCapsule(seg: Int, x1: Float, y1: Float, x2: Float, y2: Float, halfW: Float, argb: Int) {
        val dx = x2 - x1
        val dy = y2 - y1
        val len = hypot(dx, dy)
        val ux: Float
        val uy: Float
        if (len < 0.001f) {
            ux = 1f
            uy = 0f
        } else {
            ux = dx / len
            uy = dy / len
        }
        val hx = ux * halfW
        val hy = uy * halfW
        val nx = -hy
        val ny = hx

        val vo = seg * 16
        // Column 0: start cap outer edge
        val ax0 = x1 - hx
        val ay0 = y1 - hy
        verts[vo] = ax0 - nx; verts[vo + 1] = ay0 - ny
        verts[vo + 2] = ax0 + nx; verts[vo + 3] = ay0 + ny
        // Column 1: segment start
        verts[vo + 4] = x1 - nx; verts[vo + 5] = y1 - ny
        verts[vo + 6] = x1 + nx; verts[vo + 7] = y1 + ny
        // Column 2: segment end
        verts[vo + 8] = x2 - nx; verts[vo + 9] = y2 - ny
        verts[vo + 10] = x2 + nx; verts[vo + 11] = y2 + ny
        // Column 3: end cap outer edge
        val bx0 = x2 + hx
        val by0 = y2 + hy
        verts[vo + 12] = bx0 - nx; verts[vo + 13] = by0 - ny
        verts[vo + 14] = bx0 + nx; verts[vo + 15] = by0 + ny

        val co = seg * 8
        colors[co] = argb
        colors[co + 1] = argb
        colors[co + 2] = argb
        colors[co + 3] = argb
        colors[co + 4] = argb
        colors[co + 5] = argb
        colors[co + 6] = argb
        colors[co + 7] = argb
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

/** UV coordinates for [count] 3-quad capsule strips sampling the circle sprite of size [tex]. */
private fun capsuleTexs(count: Int, tex: Float): FloatArray = FloatArray(count * 16).also { t ->
    val mid = tex * 0.5f
    for (i in 0 until count) {
        val o = i * 16
        // Column 0: left edge of circle (u = 0)
        t[o] = 0f; t[o + 1] = 0f
        t[o + 2] = 0f; t[o + 3] = tex
        // Column 1: center slice of circle (u = mid)
        t[o + 4] = mid; t[o + 5] = 0f
        t[o + 6] = mid; t[o + 7] = tex
        // Column 2: center slice of circle (u = mid)
        t[o + 8] = mid; t[o + 9] = 0f
        t[o + 10] = mid; t[o + 11] = tex
        // Column 3: right edge of circle (u = tex)
        t[o + 12] = tex; t[o + 13] = 0f
        t[o + 14] = tex; t[o + 15] = tex
    }
}

/** 6 triangles (3 quads) per capsule strip, for [count] independent segments. */
private fun capsuleIndices(count: Int): ShortArray = ShortArray(count * 18).also { out ->
    for (i in 0 until count) {
        val v = i * 8
        var o = i * 18
        for (c in 0 until 3) {
            val a = v + c * 2
            val b = a + 2
            out[o++] = a.toShort()
            out[o++] = b.toShort()
            out[o++] = (a + 1).toShort()
            out[o++] = b.toShort()
            out[o++] = (b + 1).toShort()
            out[o++] = (a + 1).toShort()
        }
    }
}

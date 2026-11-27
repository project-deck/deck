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
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/**
 * DeckTV's Starfield screen saver, after Windows' classic Starfield Simulation: small crisp white
 * stars fly outward from the center of a pure OLED-black sky as if traveling through space at light
 * speed. [StarfieldStyle.CLASSIC] draws crisp white dots that brighten and grow slightly as they
 * approach; [StarfieldStyle.WARP] stretches them into light-speed streaks. Everything renders in
 * one batched GPU vertex draw call per frame with zero steady-state allocations.
 */
@Composable
fun Starfield(o: StarfieldOptions, modifier: Modifier = Modifier) {
    val sim = remember { StarfieldSim() }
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

private const val MAX_STARS = 500
private const val Z_FAR = 1.0f
private const val Z_NEAR = 0.012f
private const val DOT_TEX = 32
private const val STREAK_TEX_W = 64
private const val STREAK_TEX_H = 32
private const val WARP_TRAIL = 0.24f

/** Speed in normalized depth units per second for each [StarfieldSpeed]. */
private fun StarfieldSpeed.rate(): Float = when (this) {
    StarfieldSpeed.SLOW -> 0.08f
    StarfieldSpeed.MEDIUM -> 0.15f
    StarfieldSpeed.FAST -> 0.30f
}

/**
 * Crisp white star dot texture: solid bright disk with smooth anti-aliased edge and zero alpha on
 * all borders so clamped quads never bleed and slow sub-pixel motion never shimmers.
 */
private val STAR_DOT_SHADER: BitmapShader by lazy {
    val pixels = IntArray(DOT_TEX * DOT_TEX)
    for (y in 0 until DOT_TEX) for (x in 0 until DOT_TEX) {
        val dx = (x + 0.5f) / (DOT_TEX * 0.5f) - 1f
        val dy = (y + 0.5f) / (DOT_TEX * 0.5f) - 1f
        val r = hypot(dx, dy)
        val a = if (r >= 1f) 0f else {
            val core = 1f - smooth((r - 0.48f) / 0.36f)
            val sheen = 0.12f * exp(-r * r * 3.8f) * (1f - smooth((r - 0.72f) / 0.28f))
            min(1f, core + sheen)
        }
        pixels[y * DOT_TEX + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, DOT_TEX, DOT_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/**
 * Tapered light-speed streak texture: fades in smoothly from the tail (u = 0) to a bright rounded
 * head at u = 0.92, with smooth cross-section anti-aliasing and strictly zero alpha on all borders.
 */
private val STAR_STREAK_SHADER: BitmapShader by lazy {
    val pixels = IntArray(STREAK_TEX_W * STREAK_TEX_H)
    for (y in 0 until STREAK_TEX_H) {
        val v = (y + 0.5f) / (STREAK_TEX_H * 0.5f) - 1f
        val across = 1f - smooth((abs(v) - 0.30f) / 0.65f)
        for (x in 0 until STREAK_TEX_W) {
            val u = (x + 0.5f) / STREAK_TEX_W
            val a = if (u <= 0.92f) {
                val tail = (u / 0.92f).pow(1.7f)
                across * tail
            } else {
                val hu = (u - 0.92f) / 0.08f
                val hr = hypot(hu, v)
                1f - smooth((hr - 0.30f) / 0.65f)
            }
            pixels[y * STREAK_TEX_W + x] = ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24) or 0xFFFFFF
        }
    }
    val bmp = Bitmap.createBitmap(pixels, STREAK_TEX_W, STREAK_TEX_H, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/**
 * Batched 3D starfield simulation. All star and vertex buffers are allocated once for [MAX_STARS]
 * so changing style, count, speed, or brightness updates live with zero per-frame allocations.
 */
private class StarfieldSim {
    private val dotPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = STAR_DOT_SHADER
    }
    private val streakPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = STAR_STREAK_SHADER
    }

    private var w = 0f
    private var h = 0f

    // 3D star positions in frustum coordinates, plus subtle per-star size and brightness variation.
    private val sx = FloatArray(MAX_STARS)
    private val sy = FloatArray(MAX_STARS)
    private val sz = FloatArray(MAX_STARS)
    private val sizeMul = FloatArray(MAX_STARS)
    private val brightMul = FloatArray(MAX_STARS)

    // Pre-allocated quad mesh buffers for all active stars.
    private val verts = FloatArray(MAX_STARS * 8)
    private val colors = IntArray(MAX_STARS * 4)
    private val dotTexs = quadTexs(DOT_TEX.toFloat(), DOT_TEX.toFloat())
    private val streakTexs = quadTexs(STREAK_TEX_W.toFloat(), STREAK_TEX_H.toFloat())
    private val indices = quadIndices(MAX_STARS)

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        val first = w == 0f
        w = width
        h = height
        if (first && w > 0f && h > 0f) {
            for (i in 0 until MAX_STARS) respawn(i, initial = true)
        }
    }

    private fun respawn(i: Int, initial: Boolean) {
        val focal = h * 0.55f
        val halfW = (w * 0.5f) / focal
        val halfH = (h * 0.5f) / focal

        // Uniform across the screen frustum, excluding a tiny center pinhole so no star stalls dead-center.
        var x: Float
        var y: Float
        var m: Float
        do {
            x = (Random.nextFloat() * 2f - 1f) * halfW * 0.90f
            y = (Random.nextFloat() * 2f - 1f) * halfH * 0.90f
            m = max(abs(x) / halfW, abs(y) / halfH)
        } while (m < 0.018f)

        sx[i] = x
        sy[i] = y
        // On startup, scatter stars across their full visible depth so frame 1 is already rich.
        // During flight, spawn at the far edge so they fade smoothly out of deep space.
        val exitZ = max(Z_NEAR, m * 0.96f)
        sz[i] = if (initial) exitZ + Random.nextFloat() * (Z_FAR - exitZ) else Z_FAR - Random.nextFloat() * 0.04f
        sizeMul[i] = 0.78f + Random.nextFloat() * 0.44f
        brightMul[i] = 0.72f + Random.nextFloat() * 0.28f
    }

    fun advance(seconds: Float, o: StarfieldOptions) {
        if (w == 0f || h == 0f) return
        val dt = min(seconds, 0.1f)
        val rate = o.speed.rate()
        val dz = dt * rate
        val trailDz = if (o.style == StarfieldStyle.WARP) rate * WARP_TRAIL else 0f
        val count = o.density.count.coerceIn(1, MAX_STARS)

        val cx = w * 0.5f
        val cy = h * 0.5f
        val focal = h * 0.55f
        val pad = 16f * (h / 1080f)

        for (i in 0 until count) {
            val z = sz[i] - dz
            sz[i] = z
            if (z <= Z_NEAR) {
                respawn(i, initial = false)
                continue
            }
            // In Warp style, wait until the trailing end clears the viewport before recycling.
            val checkZ = min(Z_FAR, z + trailDz)
            val px = (sx[i] / checkZ) * focal
            val py = (sy[i] / checkZ) * focal
            if (abs(px) > cx + pad || abs(py) > cy + pad) {
                respawn(i, initial = false)
            }
        }
    }

    fun draw(canvas: NativeCanvas, o: StarfieldOptions) {
        if (w == 0f || h == 0f) return
        val count = o.density.count.coerceIn(1, MAX_STARS)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val focal = h * 0.55f
        val scale = h / 1080f
        val warp = o.style == StarfieldStyle.WARP
        val trailDz = o.speed.rate() * WARP_TRAIL

        for (i in 0 until count) {
            val z = sz[i]
            val depth = (1f - z).coerceIn(0f, 1f)
            val fadeIn = smooth((Z_FAR - z) / 0.22f)
            val nearness = 0.22f + 0.78f * depth.pow(0.75f)
            val alpha = (fadeIn * nearness * brightMul[i] * o.brightness).coerceIn(0f, 1f)
            val argb = ((alpha * 255f).toInt() shl 24) or 0xFFFFFF

            val px = cx + (sx[i] / z) * focal
            val py = cy + (sy[i] / z) * focal
            val r = (0.75f + 2.65f * depth.pow(1.45f)) * sizeMul[i] * scale

            val vo = i * 8
            if (!warp) {
                val qr = max(r / 0.58f, 1.4f * scale)
                verts[vo] = px - qr
                verts[vo + 1] = py - qr
                verts[vo + 2] = px + qr
                verts[vo + 3] = py - qr
                verts[vo + 4] = px + qr
                verts[vo + 5] = py + qr
                verts[vo + 6] = px - qr
                verts[vo + 7] = py + qr
            } else {
                val zTail = min(Z_FAR, z + trailDz)
                val tx = cx + (sx[i] / zTail) * focal
                val ty = cy + (sy[i] / zTail) * focal
                var dx = px - tx
                var dy = py - ty
                var len = hypot(dx, dy)
                if (len < 0.001f) {
                    dx = px - cx
                    dy = py - cy
                    len = hypot(dx, dy).coerceAtLeast(0.001f)
                }
                val ux = dx / len
                val uy = dy / len
                val nx = -uy
                val ny = ux

                val halfW = max(r * 0.82f / 0.58f, 1.3f * scale)
                val drawLen = max(len, halfW * 1.4f)
                val tailX = px - ux * drawLen
                val tailY = py - uy * drawLen
                val headX = px + ux * (drawLen * 0.08f)
                val headY = py + uy * (drawLen * 0.08f)

                // Vertex order matches quadTexs: (0,0)=tail-top, (W,0)=head-top, (W,H)=head-bottom, (0,H)=tail-bottom.
                verts[vo] = tailX - nx * halfW
                verts[vo + 1] = tailY - ny * halfW
                verts[vo + 2] = headX - nx * halfW
                verts[vo + 3] = headY - ny * halfW
                verts[vo + 4] = headX + nx * halfW
                verts[vo + 5] = headY + ny * halfW
                verts[vo + 6] = tailX + nx * halfW
                verts[vo + 7] = tailY + ny * halfW
            }

            val co = i * 4
            colors[co] = argb
            colors[co + 1] = argb
            colors[co + 2] = argb
            colors[co + 3] = argb
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, verts, 0,
            if (warp) streakTexs else dotTexs, 0,
            colors, 0,
            indices, 0, count * 6,
            if (warp) streakPaint else dotPaint,
        )
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Repeating full-texture UV coordinates for [MAX_STARS] quads. */
private fun quadTexs(texW: Float, texH: Float): FloatArray = FloatArray(MAX_STARS * 8).also { t ->
    for (i in 0 until MAX_STARS) {
        val o = i * 8
        t[o] = 0f; t[o + 1] = 0f
        t[o + 2] = texW; t[o + 3] = 0f
        t[o + 4] = texW; t[o + 5] = texH
        t[o + 6] = 0f; t[o + 7] = texH
    }
}

/** Two triangles per quad, for [count] independent quads. */
private fun quadIndices(count: Int): ShortArray = ShortArray(count * 6).also { out ->
    for (i in 0 until count) {
        val v = i * 4
        val o = i * 6
        out[o] = v.toShort()
        out[o + 1] = (v + 1).toShort()
        out[o + 2] = (v + 2).toShort()
        out[o + 3] = v.toShort()
        out[o + 4] = (v + 2).toShort()
        out[o + 5] = (v + 3).toShort()
    }
}

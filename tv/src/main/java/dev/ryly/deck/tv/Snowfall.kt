package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as NativeCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Snowfall screen saver: soft snow falling in three depth layers over a dark winter scene.
 * [SnowfallScene.TREELINE] interleaves the snow between three slowly drifting pine silhouettes and
 * faint moonlit mist; [SnowfallScene.NIGHT_SKY] keeps a dark midnight gradient with soft drifting
 * haze; [SnowfallScene.PURE_BLACK] drops the backdrop to pure OLED black; [SnowfallScene.TRANSPARENT]
 * snows over DeckTV; [SnowfallScene.RANDOM] picks Treeline or Night sky. With [gradual], the snow
 * starts above the screen and falls in, instead of starting scattered over it. Everything renders via
 * pre-baked silhouette masks and batched vertex meshes with zero per-frame allocations at 60 fps.
 */
@Composable
fun Snowfall(o: SnowfallOptions, modifier: Modifier = Modifier, gradual: Boolean = true) {
    val sim = remember { SnowfallSim(gradual) }
    val random = o.scene == SnowfallScene.RANDOM
    val picked = remember(random) { if (random) listOf(SnowfallScene.TREELINE, SnowfallScene.NIGHT_SKY).random() else null }
    val latest by rememberUpdatedState(if (picked != null) o.copy(scene = picked) else o)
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
    Canvas(if (latest.scene == SnowfallScene.PURE_BLACK) modifier.fillMaxSize().background(Color.Black) else modifier.fillMaxSize()) {
        frame // Redraws every frame.
        sim.resize(size.width, size.height)
        drawIntoCanvas { sim.draw(it.nativeCanvas, latest) }
    }
}

private const val FLAKE_TEX = 32
private const val BOKEH_TEX = 48
private const val MIST_TEX = 64

private const val FAR_MAX = 220
private const val MID_MAX = 175
private const val NEAR_MAX = 75

private const val TREE_TILE_W = 1920
private const val FAR_TREE_H = 260
private const val MID_TREE_H = 280
private const val NEAR_TREE_H = 300

private const val SKY_MIST_COUNT = 3
private const val VALLEY_MIST_COUNT = 3

/** Soft Gaussian snowflake texture for far and mid layers, with strictly zero alpha on borders. */
private val FLAKE_SHADER: BitmapShader by lazy {
    val pixels = IntArray(FLAKE_TEX * FLAKE_TEX)
    val c = (FLAKE_TEX - 1) * 0.5f
    for (y in 0 until FLAKE_TEX) for (x in 0 until FLAKE_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val a = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            min(1f, (exp(-r2 * 4.8f) * 0.92f + exp(-r2 * 1.8f) * 0.22f) * edge)
        }
        pixels[y * FLAKE_TEX + x] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, FLAKE_TEX, FLAKE_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Dreamy out-of-focus bokeh disc texture for near foreground snowflakes. */
private val BOKEH_SHADER: BitmapShader by lazy {
    val pixels = IntArray(BOKEH_TEX * BOKEH_TEX)
    val c = (BOKEH_TEX - 1) * 0.5f
    for (y in 0 until BOKEH_TEX) for (x in 0 until BOKEH_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r = hypot(dx, dy)
        val a = if (r >= 1f) 0f else {
            val disc = 1f - smooth((r - 0.38f) / 0.58f)
            val halo = 0.28f * exp(-r * r * 2.6f) * (1f - smooth((r - 0.60f) / 0.40f))
            min(1f, disc * 0.85f + halo)
        }
        pixels[y * BOKEH_TEX + x] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, BOKEH_TEX, BOKEH_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Wide, ultra-soft radial cloud texture for drifting night mist and horizon glow. */
private val MIST_SHADER: BitmapShader by lazy {
    val pixels = IntArray(MIST_TEX * MIST_TEX)
    val c = (MIST_TEX - 1) * 0.5f
    for (y in 0 until MIST_TEX) for (x in 0 until MIST_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val a = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it * it }
            min(1f, exp(-r2 * 2.4f) * edge)
        }
        pixels[y * MIST_TEX + x] = ((a * 255f).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, MIST_TEX, MIST_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/**
 * Three seamlessly tileable conifer treeline masks (ALPHA_8), built once so drawing each parallax
 * layer takes two bitmap blits with zero per-frame path work or allocations.
 */
private object TreelineMasks {
    val far: Bitmap by lazy {
        buildTreelineMask(
            width = TREE_TILE_W,
            height = FAR_TREE_H,
            seed = 104729,
            ridgeBase = 0.50f,
            ridgeAmp = 0.18f,
            treeCount = 82,
            minH = 0.18f,
            maxH = 0.44f,
            widthRatio = 0.34f,
            clearingStrength = 0.30f,
            tiersMin = 5,
            tiersMax = 7,
        )
    }

    val mid: Bitmap by lazy {
        buildTreelineMask(
            width = TREE_TILE_W,
            height = MID_TREE_H,
            seed = 224737,
            ridgeBase = 0.64f,
            ridgeAmp = 0.12f,
            treeCount = 58,
            minH = 0.22f,
            maxH = 0.62f,
            widthRatio = 0.36f,
            clearingStrength = 0.54f,
            tiersMin = 6,
            tiersMax = 8,
        )
    }

    val near: Bitmap by lazy {
        buildTreelineMask(
            width = TREE_TILE_W,
            height = NEAR_TREE_H,
            seed = 350377,
            ridgeBase = 0.80f,
            ridgeAmp = 0.06f,
            treeCount = 34,
            minH = 0.28f,
            maxH = 0.72f,
            widthRatio = 0.38f,
            clearingStrength = 0.72f,
            tiersMin = 7,
            tiersMax = 10,
        )
    }

    private fun buildTreelineMask(
        width: Int,
        height: Int,
        seed: Int,
        ridgeBase: Float,
        ridgeAmp: Float,
        treeCount: Int,
        minH: Float,
        maxH: Float,
        widthRatio: Float,
        clearingStrength: Float,
        tiersMin: Int,
        tiersMax: Int,
    ): Bitmap {
        val rng = Random(seed)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ALPHA_8)
        val canvas = NativeCanvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = 0xFFFFFFFF.toInt()
        }

        val p1 = rng.nextFloat() * 6.283f
        val p2 = rng.nextFloat() * 6.283f
        val p3 = rng.nextFloat() * 6.283f
        val clearPhase = rng.nextFloat() * 6.283f
        val twoPi = (2.0 * PI).toFloat()

        fun ridgeY(x: Float): Float {
            val u = ((x / width) % 1f + 1f) % 1f
            val wave = 0.55f * sin(twoPi * u + p1) +
                0.30f * sin(twoPi * 2f * u + p2) +
                0.15f * sin(twoPi * 3f * u + p3)
            return height * (ridgeBase - ridgeAmp * wave)
        }

        // Rolling ground silhouette along the bottom.
        val ground = Path()
        val steps = 160
        ground.moveTo(0f, height.toFloat())
        for (i in 0..steps) {
            val x = width * (i / steps.toFloat())
            ground.lineTo(x, ridgeY(x))
        }
        ground.lineTo(width.toFloat(), height.toFloat())
        ground.close()
        canvas.drawPath(ground, paint)

        // Procedural pine/spruce silhouettes along the ridge, wrapped across left/right edges.
        val path = Path()
        for (i in 0 until treeCount) {
            val baseU = (i + 0.15f + rng.nextFloat() * 0.70f) / treeCount
            val grove = 0.5f + 0.5f * sin(twoPi * 2f * baseU + clearPhase)
            if (rng.nextFloat() < clearingStrength * (1f - grove)) continue

            val cx = baseU * width
            val groundY = ridgeY(cx) + height * 0.03f
            val hFrac = minH + (maxH - minH) * (0.35f + 0.65f * grove) * (0.55f + 0.45f * rng.nextFloat())
            val treeH = (height * hFrac).coerceAtMost(groundY - 6f)
            if (treeH < 18f) continue
            val treeW = treeH * widthRatio * (0.82f + rng.nextFloat() * 0.36f)
            val tiers = rng.nextInt(tiersMin, tiersMax + 1)
            val treeSeed = rng.nextInt()

            drawPine(canvas, paint, path, cx, groundY, treeH, treeW, tiers, treeSeed)
            if (cx - treeW < 4f) {
                drawPine(canvas, paint, path, cx + width, groundY, treeH, treeW, tiers, treeSeed)
            } else if (cx + treeW > width - 4f) {
                drawPine(canvas, paint, path, cx - width, groundY, treeH, treeW, tiers, treeSeed)
            }
        }
        return bmp
    }

    /** Draws one organic multi-tiered spruce/pine silhouette with gently drooping boughs. */
    private fun drawPine(
        canvas: NativeCanvas,
        paint: Paint,
        path: Path,
        cx: Float,
        baseY: Float,
        treeH: Float,
        halfW: Float,
        tiers: Int,
        seed: Int,
    ) {
        val r = Random(seed)
        val topY = baseY - treeH
        val lean = (r.nextFloat() - 0.5f) * halfW * 0.12f

        // Build left and right edge profiles down from the spire so the silhouette is a single clean path.
        val rightX = FloatArray(tiers * 2)
        val rightY = FloatArray(tiers * 2)
        val leftX = FloatArray(tiers * 2)
        val leftY = FloatArray(tiers * 2)

        for (t in 0 until tiers) {
            val u = (t + 1f) / tiers
            val tierY = topY + treeH * (0.14f + 0.86f * u.pow(0.95f))
            val spread = halfW * (0.20f + 0.80f * u.pow(0.86f))
            val centerX = cx + lean * (1f - u)

            val rReach = spread * (0.86f + r.nextFloat() * 0.28f)
            val lReach = spread * (0.86f + r.nextFloat() * 0.28f)
            val rDroop = treeH * (0.015f + 0.025f * u) * (0.7f + r.nextFloat() * 0.6f)
            val lDroop = treeH * (0.015f + 0.025f * u) * (0.7f + r.nextFloat() * 0.6f)

            // Outer bough tip.
            rightX[t * 2] = centerX + rReach
            rightY[t * 2] = tierY + rDroop
            leftX[t * 2] = centerX - lReach
            leftY[t * 2] = tierY + lDroop

            // Tuck back in toward the trunk before the next tier (except at the very bottom).
            val tuck = if (t == tiers - 1) 0.45f else (0.34f + r.nextFloat() * 0.16f)
            val tuckY = tierY - treeH * 0.022f
            rightX[t * 2 + 1] = centerX + rReach * tuck
            rightY[t * 2 + 1] = tuckY
            leftX[t * 2 + 1] = centerX - lReach * tuck
            leftY[t * 2 + 1] = tuckY
        }

        path.reset()
        path.moveTo(cx + lean, topY)
        for (t in 0 until tiers) {
            val tipX = rightX[t * 2]
            val tipY = rightY[t * 2]
            val prevX = if (t == 0) cx + lean else rightX[t * 2 - 1]
            val prevY = if (t == 0) topY else rightY[t * 2 - 1]
            val ctrlX = prevX + (tipX - prevX) * 0.42f
            val ctrlY = prevY + (tipY - prevY) * 0.68f
            path.quadTo(ctrlX, ctrlY, tipX, tipY)
            if (t < tiers - 1) {
                path.lineTo(rightX[t * 2 + 1], rightY[t * 2 + 1])
            }
        }
        path.lineTo(cx + halfW * 0.35f, baseY + 12f)
        path.lineTo(cx - halfW * 0.35f, baseY + 12f)
        for (t in tiers - 1 downTo 0) {
            val tipX = leftX[t * 2]
            val tipY = leftY[t * 2]
            path.lineTo(tipX, tipY)
            val nextX = if (t == 0) cx + lean else leftX[t * 2 - 1]
            val nextY = if (t == 0) topY else leftY[t * 2 - 1]
            val ctrlX = nextX + (tipX - nextX) * 0.42f
            val ctrlY = nextY + (tipY - nextY) * 0.68f
            path.quadTo(ctrlX, ctrlY, nextX, nextY)
        }
        path.close()
        canvas.drawPath(path, paint)
    }
}

/** One depth band of snowflakes, batched into a single [NativeCanvas.drawVertices] call per frame. */
private class SnowLayer(
    private val maxCount: Int,
    texSize: Float,
    private val minRadius: Float,
    private val maxRadius: Float,
    private val minFall: Float,
    private val maxFall: Float,
    private val minAlpha: Float,
    private val maxAlpha: Float,
    private val windScale: Float,
    private val swayAmp: Float,
    private val tintRgb: Int,
    private val paint: Paint,
    gradual: Boolean,
) {
    private val x = FloatArray(maxCount)
    private val y = FloatArray(maxCount)
    private val radius = FloatArray(maxCount)
    private val fall = FloatArray(maxCount)
    private val alpha = FloatArray(maxCount)
    private val phase = FloatArray(maxCount)
    private val freq = FloatArray(maxCount)
    private val drift = FloatArray(maxCount)

    private val verts = FloatArray(maxCount * 8)
    private val texs = quadTexs(maxCount, texSize)
    private val colors = IntArray(maxCount * 4)
    private val indices = quadIndices(maxCount)

    init {
        for (i in 0 until maxCount) {
            x[i] = Random.nextFloat()
            // Falling in: spread over a screen's height above it, so the snow arrives steadily from the top.
            y[i] = if (gradual) -Random.nextFloat() - 0.05f else Random.nextFloat()
            val t = Random.nextFloat()
            // Bias slightly toward smaller flakes within each band for a more natural distribution.
            val sizeT = t * t * 0.4f + t * 0.6f
            radius[i] = minRadius + (maxRadius - minRadius) * sizeT
            fall[i] = minFall + (maxFall - minFall) * (0.45f + 0.55f * sizeT) * (0.85f + Random.nextFloat() * 0.30f)
            alpha[i] = minAlpha + (maxAlpha - minAlpha) * (0.35f + 0.65f * Random.nextFloat())
            phase[i] = Random.nextFloat() * 6.283f
            freq[i] = 0.55f + Random.nextFloat() * 0.95f
            drift[i] = (Random.nextFloat() - 0.5f) * 14f
        }
    }

    fun advance(dt: Float, time: Float, w: Float, h: Float, windPxPerSec: Float, count: Int) {
        val scale = h / 1080f
        val invW = 1f / w
        val invH = 1f / h
        val padX = (maxRadius * scale + 12f) * invW
        val padY = (maxRadius * scale + 12f) * invH
        val spanX = 1f + 2f * padX
        val spanY = 1f + 2f * padY

        for (i in 0 until count) {
            val flutter = sin(time * freq[i] + phase[i]) * swayAmp +
                0.35f * sin(time * freq[i] * 1.9f - phase[i] * 1.3f) * swayAmp
            val vx = (windPxPerSec * windScale + drift[i] + flutter) * scale
            val vy = fall[i] * (0.90f + 0.10f * cos(time * freq[i] * 0.8f + phase[i])) * scale

            var nx = x[i] + vx * dt * invW
            var ny = y[i] + vy * dt * invH

            // Flakes only fall, so the ones still above the screen (falling in) come down by themselves.
            if (ny > 1f + padY) {
                ny -= spanY
                nx = Random.nextFloat()
            }
            if (nx > 1f + padX) nx -= spanX
            if (nx < -padX) nx += spanX

            x[i] = nx
            y[i] = ny
        }
    }

    fun draw(canvas: NativeCanvas, w: Float, h: Float, time: Float, brightness: Float, count: Int) {
        if (count <= 0) return
        val scale = h / 1080f
        val bright = brightness.coerceIn(0f, 1f)

        for (i in 0 until count) {
            val px = x[i] * w
            val py = y[i] * h
            val r = radius[i] * scale

            // Subtle shimmer as snowflakes catch moonlight while tumbling.
            val glint = 0.88f + 0.12f * sin(time * (1.2f + freq[i]) + phase[i])
            val a = (alpha[i] * glint * bright * 255f).toInt().coerceIn(0, 255)
            val argb = (a shl 24) or tintRgb

            val vo = i * 8
            verts[vo] = px - r; verts[vo + 1] = py - r
            verts[vo + 2] = px + r; verts[vo + 3] = py - r
            verts[vo + 4] = px + r; verts[vo + 5] = py + r
            verts[vo + 6] = px - r; verts[vo + 7] = py + r

            val co = i * 4
            colors[co] = argb; colors[co + 1] = argb
            colors[co + 2] = argb; colors[co + 3] = argb
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, verts, 0,
            texs, 0,
            colors, 0,
            indices, 0, count * 6,
            paint,
        )
    }
}

/** One drifting mist cloud in normalized coordinates. */
private class MistSpec(
    val x0: Float,
    val y: Float,
    val rx: Float,
    val ry: Float,
    val speed: Float,
    val phase: Float,
    val alpha: Float,
    val rgb: Int,
)

/**
 * Full Snowfall simulation. All flake layers, mist quads, and sky/tree paints are pre-allocated so
 * steady-state rendering performs zero heap allocations per frame.
 */
private class SnowfallSim(gradual: Boolean) {
    private val flakePaint = Paint().apply {
        isFilterBitmap = true
        shader = FLAKE_SHADER
    }
    private val bokehPaint = Paint().apply {
        isFilterBitmap = true
        shader = BOKEH_SHADER
    }
    private val mistPaint = Paint().apply {
        isFilterBitmap = true
        isDither = true
        shader = MIST_SHADER
    }
    private val skyPaint = Paint().apply { isDither = true }
    private val treePaint = Paint().apply { isFilterBitmap = true }
    private val srcRect = RectF()
    private val dstRect = RectF()

    private val farLayer = SnowLayer(
        maxCount = FAR_MAX,
        texSize = FLAKE_TEX.toFloat(),
        minRadius = 2.4f,
        maxRadius = 4.6f,
        minFall = 26f,
        maxFall = 44f,
        minAlpha = 0.20f,
        maxAlpha = 0.44f,
        windScale = 0.42f,
        swayAmp = 10f,
        tintRgb = 0xC8DCFF,
        paint = flakePaint,
        gradual = gradual,
    )
    private val midLayer = SnowLayer(
        maxCount = MID_MAX,
        texSize = FLAKE_TEX.toFloat(),
        minRadius = 4.8f,
        maxRadius = 8.8f,
        minFall = 48f,
        maxFall = 80f,
        minAlpha = 0.42f,
        maxAlpha = 0.74f,
        windScale = 0.80f,
        swayAmp = 20f,
        tintRgb = 0xE8F1FF,
        paint = flakePaint,
        gradual = gradual,
    )
    private val nearLayer = SnowLayer(
        maxCount = NEAR_MAX,
        texSize = BOKEH_TEX.toFloat(),
        minRadius = 11.5f,
        maxRadius = 22.0f,
        minFall = 84f,
        maxFall = 138f,
        minAlpha = 0.24f,
        maxAlpha = 0.50f,
        windScale = 1.25f,
        swayAmp = 32f,
        tintRgb = 0xFFFFFF,
        paint = bokehPaint,
        gradual = gradual,
    )

    // Upper-sky & horizon moonlit glow clouds (slowly drifting so the sky is never static).
    private val skyMist = listOf(
        MistSpec(0.22f, 0.32f, 0.38f, 0.22f, 0.0040f, 0.4f, 0.085f, 0x3A6294),
        MistSpec(0.76f, 0.44f, 0.42f, 0.22f, 0.0048f, 2.6f, 0.095f, 0x3D6A9E),
        MistSpec(0.48f, 0.68f, 0.44f, 0.18f, 0.0054f, 4.5f, 0.115f, 0x4573A8),
    )
    private val skyMistVerts = FloatArray(SKY_MIST_COUNT * 8)
    private val skyMistTexs = quadTexs(SKY_MIST_COUNT, MIST_TEX.toFloat())
    private val skyMistColors = IntArray(SKY_MIST_COUNT * 4)
    private val skyMistIndices = quadIndices(SKY_MIST_COUNT)

    // Low valley mist drifting gently between the far and mid pine treelines.
    private val valleyMist = listOf(
        MistSpec(0.18f, 0.83f, 0.32f, 0.11f, 0.0072f, 0.8f, 0.130f, 0x5A88B8),
        MistSpec(0.56f, 0.85f, 0.34f, 0.11f, 0.0066f, 2.9f, 0.120f, 0x527EAE),
        MistSpec(0.92f, 0.84f, 0.32f, 0.10f, 0.0078f, 4.8f, 0.125f, 0x5684B5),
    )
    private val valleyMistVerts = FloatArray(VALLEY_MIST_COUNT * 8)
    private val valleyMistTexs = quadTexs(VALLEY_MIST_COUNT, MIST_TEX.toFloat())
    private val valleyMistColors = IntArray(VALLEY_MIST_COUNT * 4)
    private val valleyMistIndices = quadIndices(VALLEY_MIST_COUNT)

    private var w = 0f
    private var h = 0f
    private var time = Random.nextFloat() * 120f
    private var lastSkyScene: SnowfallScene? = null
    private var lastSkyBrightness = -1f

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        w = width
        h = height
        lastSkyScene = null
    }

    fun advance(seconds: Float, o: SnowfallOptions) {
        if (w <= 0f || h <= 0f) return
        val dt = min(seconds, 0.05f)
        time += dt

        val wind = currentWind(o.wind)
        farLayer.advance(dt, time, w, h, wind, farCount(o.amount))
        midLayer.advance(dt, time, w, h, wind, midCount(o.amount))
        nearLayer.advance(dt, time, w, h, wind, nearCount(o.amount))
    }

    /** Organic wind speed in 1080p px/sec: steady base plus two slow incommensurate gusts. */
    private fun currentWind(wind: SnowfallWind): Float {
        val gust = 0.65f * sin(time * 0.23f) + 0.35f * sin(time * 0.41f + 1.7f)
        return when (wind) {
            SnowfallWind.CALM -> 6f + gust * 8f
            SnowfallWind.BREEZE -> 32f + gust * 22f
            SnowfallWind.BLUSTERY -> 80f + gust * 44f
        }
    }

    fun draw(canvas: NativeCanvas, o: SnowfallOptions) {
        if (w <= 0f || h <= 0f) return
        val b = o.brightness

        when (o.scene) {
            SnowfallScene.PURE_BLACK, SnowfallScene.TRANSPARENT, SnowfallScene.RANDOM -> {
                farLayer.draw(canvas, w, h, time, b, farCount(o.amount))
                midLayer.draw(canvas, w, h, time, b, midCount(o.amount))
                nearLayer.draw(canvas, w, h, time, b, nearCount(o.amount))
            }
            SnowfallScene.NIGHT_SKY -> {
                ensureSkyGradient(o.scene, b)
                canvas.drawRect(0f, 0f, w, h, skyPaint)
                drawMist(canvas, skyMist, skyMistVerts, skyMistTexs, skyMistColors, skyMistIndices, b * 0.85f)
                farLayer.draw(canvas, w, h, time, b, farCount(o.amount))
                midLayer.draw(canvas, w, h, time, b, midCount(o.amount))
                nearLayer.draw(canvas, w, h, time, b, nearCount(o.amount))
            }
            SnowfallScene.TREELINE -> {
                ensureSkyGradient(o.scene, b)
                canvas.drawRect(0f, 0f, w, h, skyPaint)
                drawMist(canvas, skyMist, skyMistVerts, skyMistTexs, skyMistColors, skyMistIndices, b)

                val skyScale = 0.35f + 0.65f * b
                drawTreeline(
                    canvas = canvas,
                    mask = TreelineMasks.far,
                    scrollPxPerSec = 4.5f,
                    heightFrac = 0.25f,
                    bottomOffsetFrac = 0.06f,
                    color = scaleRgb(0x14253D, skyScale),
                )
                farLayer.draw(canvas, w, h, time, b, farCount(o.amount))

                drawMist(canvas, valleyMist, valleyMistVerts, valleyMistTexs, valleyMistColors, valleyMistIndices, b)

                drawTreeline(
                    canvas = canvas,
                    mask = TreelineMasks.mid,
                    scrollPxPerSec = 8.5f,
                    heightFrac = 0.27f,
                    bottomOffsetFrac = 0.015f,
                    color = scaleRgb(0x0A1525, skyScale),
                )
                midLayer.draw(canvas, w, h, time, b, midCount(o.amount))

                drawTreeline(
                    canvas = canvas,
                    mask = TreelineMasks.near,
                    scrollPxPerSec = 14.0f,
                    heightFrac = 0.28f,
                    bottomOffsetFrac = -0.01f,
                    color = scaleRgb(0x03070E, skyScale),
                )
                nearLayer.draw(canvas, w, h, time, b, nearCount(o.amount))
            }
        }
    }

    /** Rebuilds the vertical sky gradient only when size, scene, or brightness changes. */
    private fun ensureSkyGradient(scene: SnowfallScene, brightness: Float) {
        if (scene == lastSkyScene && brightness == lastSkyBrightness) return
        lastSkyScene = scene
        lastSkyBrightness = brightness
        val k = 0.35f + 0.65f * brightness
        val colors = when (scene) {
            SnowfallScene.TREELINE -> intArrayOf(
                scaleRgb(0x02040A, k),
                scaleRgb(0x050C1A, k),
                scaleRgb(0x102138, k),
                scaleRgb(0x07101E, k),
            )
            SnowfallScene.NIGHT_SKY -> intArrayOf(
                scaleRgb(0x020409, k),
                scaleRgb(0x040914, k),
                scaleRgb(0x081222, k),
                scaleRgb(0x0C192E, k),
            )
            else -> intArrayOf(0xFF000000.toInt(), 0xFF000000.toInt())
        }
        val stops = when (scene) {
            SnowfallScene.TREELINE -> floatArrayOf(0f, 0.44f, 0.78f, 1f)
            SnowfallScene.NIGHT_SKY -> floatArrayOf(0f, 0.40f, 0.75f, 1f)
            else -> floatArrayOf(0f, 1f)
        }
        skyPaint.shader = LinearGradient(0f, 0f, 0f, h, colors, stops, Shader.TileMode.CLAMP)
    }

    /** Draws a seamlessly tiled parallax pine silhouette along the bottom of the screen. */
    private fun drawTreeline(
        canvas: NativeCanvas,
        mask: Bitmap,
        scrollPxPerSec: Float,
        heightFrac: Float,
        bottomOffsetFrac: Float,
        color: Int,
    ) {
        val drawH = h * heightFrac
        val drawW = w
        val top = h - drawH - h * bottomOffsetFrac
        val bottom = top + drawH
        val shift = ((time * scrollPxPerSec * (w / 1920f)) % drawW + drawW) % drawW

        treePaint.color = color
        // Two blits cover the screen seamlessly across the wrap seam.
        dstRect.set(-shift, top, drawW - shift, bottom)
        canvas.drawBitmap(mask, null, dstRect, treePaint)
        dstRect.set(drawW - shift, top, drawW * 2f - shift, bottom)
        canvas.drawBitmap(mask, null, dstRect, treePaint)

        // Fill below the mask when lifted above the bottom edge so there's never a gap.
        if (bottom < h) {
            srcRect.set(0f, bottom - 1f, w, h)
            canvas.drawRect(srcRect, treePaint)
        }
    }

    /** Draws a batch of softly breathing, slowly drifting mist clouds. */
    private fun drawMist(
        canvas: NativeCanvas,
        specs: List<MistSpec>,
        verts: FloatArray,
        texs: FloatArray,
        colors: IntArray,
        indices: ShortArray,
        brightness: Float,
    ) {
        val k = (0.35f + 0.65f * brightness).coerceIn(0f, 1f)
        for (i in specs.indices) {
            val m = specs[i]
            val u = ((m.x0 + time * m.speed) % 1.6f + 1.6f) % 1.6f - 0.3f
            val breathe = 0.78f + 0.22f * sin(time * 0.19f + m.phase)
            val px = u * w
            val py = (m.y + 0.014f * sin(time * 0.14f + m.phase)) * h
            val rx = m.rx * w
            val ry = m.ry * h

            val vo = i * 8
            verts[vo] = px - rx; verts[vo + 1] = py - ry
            verts[vo + 2] = px + rx; verts[vo + 3] = py - ry
            verts[vo + 4] = px + rx; verts[vo + 5] = py + ry
            verts[vo + 6] = px - rx; verts[vo + 7] = py + ry

            val a = (m.alpha * breathe * k * 255f).toInt().coerceIn(0, 255)
            val argb = (a shl 24) or m.rgb
            val co = i * 4
            colors[co] = argb; colors[co + 1] = argb
            colors[co + 2] = argb; colors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            specs.size * 8, verts, 0,
            texs, 0,
            colors, 0,
            indices, 0, specs.size * 6,
            mistPaint,
        )
    }
}

private fun farCount(amount: SnowfallAmount): Int = when (amount) {
    SnowfallAmount.LIGHT -> 65
    SnowfallAmount.MEDIUM -> 130
    SnowfallAmount.HEAVY -> FAR_MAX
}

private fun midCount(amount: SnowfallAmount): Int = when (amount) {
    SnowfallAmount.LIGHT -> 50
    SnowfallAmount.MEDIUM -> 105
    SnowfallAmount.HEAVY -> MID_MAX
}

private fun nearCount(amount: SnowfallAmount): Int = when (amount) {
    SnowfallAmount.LIGHT -> 20
    SnowfallAmount.MEDIUM -> 45
    SnowfallAmount.HEAVY -> NEAR_MAX
}

/** Scales an opaque 0xRRGGBB color by [scale] and returns opaque 0xFFRRGGBB. */
private fun scaleRgb(rgb: Int, scale: Float): Int {
    val r = (((rgb shr 16) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    val g = (((rgb shr 8) and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    val b = ((rgb and 0xFF) * scale).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Repeating full-texture UV coordinates for [count] square quads. */
private fun quadTexs(count: Int, texSize: Float): FloatArray = FloatArray(count * 8).also { t ->
    for (i in 0 until count) {
        val o = i * 8
        t[o] = 0f; t[o + 1] = 0f
        t[o + 2] = texSize; t[o + 3] = 0f
        t[o + 4] = texSize; t[o + 5] = texSize
        t[o + 6] = 0f; t[o + 7] = texSize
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

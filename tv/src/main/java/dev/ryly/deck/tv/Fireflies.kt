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
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Fireflies screen saver: a dark, slowly drifting night meadow silhouette with a few
 * dozen soft glowing fireflies that wander and blink at random across three depth layers. Mostly
 * pure OLED black, and both the fireflies and meadow layers continuously move so nothing burns in.
 * [FireflyScene.TRANSPARENT] drops the sky and meadow so they glow over DeckTV; [FireflyScene.RANDOM]
 * picks Grass or Hills. With [gradual], they start dark and begin blinking one by one over
 * [GRADUAL_SECONDS], instead of all at once. Everything renders as batched vertex meshes with zero
 * steady-state allocations.
 */
@Composable
fun Fireflies(o: FireflyOptions, modifier: Modifier = Modifier, gradual: Boolean = true) {
    val sim = remember { FireflySim(gradual) }
    val random = o.scene == FireflyScene.RANDOM
    val picked = remember(random) { if (random) listOf(FireflyScene.GRASS, FireflyScene.HILLS).random() else null }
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
    Canvas(if (latest.scene == FireflyScene.TRANSPARENT) modifier.fillMaxSize() else modifier.fillMaxSize().background(Color.Black)) {
        frame // Redraws every frame.
        sim.resize(size.width, size.height)
        drawIntoCanvas { sim.draw(it.nativeCanvas, latest) }
    }
}

private const val MAX_FIREFLIES = 72

/** How long, with gradual on, until every firefly has started blinking. */
private const val GRADUAL_SECONDS = 20f
private const val TWO_PI = (2.0 * PI).toFloat()

// Meadow geometry counts.
private const val HORIZON_ROWS = 5
private const val HILL_COLS = 64
private const val GRASS_COUNT = 220
private const val BLADE_SEGS = 4
private const val BLADE_VERTS = BLADE_SEGS * 2 + 1 // 4 pairs + 1 tip
private const val BLADE_TRIS = (BLADE_SEGS - 1) * 2 + 1 // 3 quads + 1 tip triangle

private const val TEX_SIZE = 64

/** Soft wide radial halo texture (white on clear, tinted per firefly), exact 0 at borders. */
private val HALO_SHADER: BitmapShader by lazy {
    val pixels = IntArray(TEX_SIZE * TEX_SIZE)
    val c = (TEX_SIZE - 1) * 0.5f
    for (y in 0 until TEX_SIZE) for (x in 0 until TEX_SIZE) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val v = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            min(1f, exp(-r2 * 4.4f) * edge)
        }
        pixels[y * TEX_SIZE + x] = ((v * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Tight incandescent core texture (white on clear), exact 0 at borders. */
private val CORE_SHADER: BitmapShader by lazy {
    val pixels = IntArray(TEX_SIZE * TEX_SIZE)
    val c = (TEX_SIZE - 1) * 0.5f
    for (y in 0 until TEX_SIZE) for (x in 0 until TEX_SIZE) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val v = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            min(1f, (exp(-r2 * 16.0f) + 0.35f * exp(-r2 * 5.2f)) * edge)
        }
        pixels[y * TEX_SIZE + x] = ((v * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, TEX_SIZE, TEX_SIZE, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Palette for one [FireflyColor]: three subtle halo/core variants plus the faint night horizon tint. */
private class FireflyPalette(
    val halos: IntArray,
    val cores: IntArray,
    val horizonR: Float,
    val horizonG: Float,
    val horizonB: Float,
    val hillR: Float,
    val hillG: Float,
    val hillB: Float,
)

private val PALETTE_WARM = FireflyPalette(
    halos = intArrayOf(0xB8F028, 0xCCF438, 0xA4E42C),
    cores = intArrayOf(0xF8FFD4, 0xFCFFE0, 0xEEFFCC),
    horizonR = 14f, horizonG = 30f, horizonB = 38f,
    hillR = 5f, hillG = 11f, hillB = 14f,
)

private val PALETTE_GOLD = FireflyPalette(
    halos = intArrayOf(0xFFB424, 0xFFC838, 0xF59A1C),
    cores = intArrayOf(0xFFF3CC, 0xFFF8DC, 0xFFE8B8),
    horizonR = 22f, horizonG = 19f, horizonB = 34f,
    hillR = 8f, hillG = 7f, hillB = 13f,
)

private val PALETTE_COOL = FireflyPalette(
    halos = intArrayOf(0x30E4C4, 0x48D8F0, 0x3CF0A8),
    cores = intArrayOf(0xD8FFF8, 0xE0F8FF, 0xDCFFEC),
    horizonR = 10f, horizonG = 23f, horizonB = 40f,
    hillR = 4f, hillG = 9f, hillB = 15f,
)

private val PALETTE_MIXED = FireflyPalette(
    halos = intArrayOf(0xC2F230, 0xFFB828, 0x38E4C8),
    cores = intArrayOf(0xF8FFD8, 0xFFF4CE, 0xDCFFF8),
    horizonR = 14f, horizonG = 26f, horizonB = 38f,
    hillR = 5f, hillG = 10f, hillB = 14f,
)

private fun FireflyColor.palette(): FireflyPalette = when (this) {
    FireflyColor.WARM -> PALETTE_WARM
    FireflyColor.GOLD -> PALETTE_GOLD
    FireflyColor.COOL -> PALETTE_COOL
    FireflyColor.MIXED -> PALETTE_MIXED
}

/**
 * Batched Fireflies + night meadow simulation. All particle state and vertex buffers are allocated
 * once so steady-state rendering performs zero per-frame heap allocations.
 */
private class FireflySim(private val gradual: Boolean) {
    private val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val haloPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = HALO_SHADER
    }
    private val corePaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = CORE_SHADER
    }

    private var w = 0f
    private var h = 0f
    private var time = 0f
    private var panFar = 0f
    private var panNear = 0f

    // Firefly state arrays (allocated once for MAX_FIREFLIES).
    private val fx = FloatArray(MAX_FIREFLIES)
    private val fy = FloatArray(MAX_FIREFLIES)
    private val fLayer = IntArray(MAX_FIREFLIES)
    private val fDepth = FloatArray(MAX_FIREFLIES)
    private val fAngle = FloatArray(MAX_FIREFLIES)
    private val fTurn = FloatArray(MAX_FIREFLIES)
    private val fSpeed = FloatArray(MAX_FIREFLIES)
    private val fSize = FloatArray(MAX_FIREFLIES)
    private val fColorSlot = IntArray(MAX_FIREFLIES)
    private val fBobPhase = FloatArray(MAX_FIREFLIES)
    private val fBobFreq = FloatArray(MAX_FIREFLIES)
    private val fBlinkTime = FloatArray(MAX_FIREFLIES)
    private val fFlashDur = FloatArray(MAX_FIREFLIES)
    private val fDarkDur = FloatArray(MAX_FIREFLIES)
    private val fDoublePulse = BooleanArray(MAX_FIREFLIES)
    private val fPulse = FloatArray(MAX_FIREFLIES)

    // Pre-generated grass blade definitions across one seamless repeating strip.
    private val bladeU = FloatArray(GRASS_COUNT)
    private val bladeHeight = FloatArray(GRASS_COUNT)
    private val bladeHalfW = FloatArray(GRASS_COUNT)
    private val bladeLean = FloatArray(GRASS_COUNT)
    private val bladePhase = FloatArray(GRASS_COUNT)
    private val bladeSway = FloatArray(GRASS_COUNT)
    private val bladePlume = BooleanArray(GRASS_COUNT)

    // Pre-allocated vertex buffers for horizon glow (2 cols × HORIZON_ROWS).
    private val horizonVerts = FloatArray(HORIZON_ROWS * 2 * 2)
    private val horizonColors = IntArray(HORIZON_ROWS * 2)
    private val horizonIndices = gridIndices(2, HORIZON_ROWS)

    // Pre-allocated vertex buffers for far hill and foreground ground strips.
    private val farHillVerts = FloatArray(HILL_COLS * 2 * 2)
    private val farHillColors = IntArray(HILL_COLS * 2)
    private val nearHillVerts = FloatArray(HILL_COLS * 2 * 2)
    private val nearHillColors = IntArray(HILL_COLS * 2) { 0xFF000000.toInt() }
    private val hillIndices = stripIndices(HILL_COLS)

    // Pre-allocated vertex buffers for all swaying grass blades in one draw call.
    private val grassVerts = FloatArray(GRASS_COUNT * BLADE_VERTS * 2)
    private val grassColors = IntArray(GRASS_COUNT * BLADE_VERTS) { 0xFF000000.toInt() }
    private val grassIndices = bladeIndices(GRASS_COUNT)

    // Pre-allocated quad buffers reused for each firefly layer's halo and core pass.
    private val quadVerts = FloatArray(MAX_FIREFLIES * 8)
    private val quadColors = IntArray(MAX_FIREFLIES * 4)
    private val quadTexs = quadTexs(TEX_SIZE.toFloat(), TEX_SIZE.toFloat())
    private val quadIndices = quadIndices(MAX_FIREFLIES)

    init {
        initGrass()
        initFireflies()
    }

    private fun initGrass() {
        val rng = Random(42)
        for (i in 0 until GRASS_COUNT) {
            // Evenly spaced with organic jitter so the meadow has natural clumps and no big gaps.
            val base = (i + rng.nextFloat() * 0.92f) / GRASS_COUNT
            bladeU[i] = (base + 0.012f * sin(base * 14f * TWO_PI)).let { ((it % 1f) + 1f) % 1f }
            val tall = rng.nextFloat() < 0.22f
            bladeHeight[i] = if (tall) 0.105f + rng.nextFloat() * 0.085f else 0.038f + rng.nextFloat() * 0.068f
            bladeHalfW[i] = if (tall) 2.2f + rng.nextFloat() * 1.6f else 2.5f + rng.nextFloat() * 2.3f
            bladeLean[i] = (rng.nextFloat() - 0.5f) * (if (tall) 0.52f else 0.38f)
            bladePhase[i] = rng.nextFloat() * TWO_PI
            bladeSway[i] = 0.7f + rng.nextFloat() * 0.6f
            bladePlume[i] = tall && rng.nextFloat() < 0.30f
        }
    }

    private fun initFireflies() {
        for (i in 0 until MAX_FIREFLIES) {
            val layer = when (i % 3) {
                0 -> 0 // far
                1 -> 1 // mid
                else -> 2 // near
            }
            fLayer[i] = layer
            fDepth[i] = (layer + Random.nextFloat()) / 3f
            fx[i] = Random.nextFloat()
            fy[i] = when (layer) {
                0 -> 0.30f + Random.nextFloat() * 0.48f
                1 -> 0.22f + Random.nextFloat() * 0.64f
                else -> 0.14f + Random.nextFloat() * 0.76f
            }
            fAngle[i] = Random.nextFloat() * TWO_PI
            fTurn[i] = 0f
            fSpeed[i] = (0.011f + 0.015f * fDepth[i]) * (0.75f + Random.nextFloat() * 0.5f)
            fSize[i] = 0.80f + Random.nextFloat() * 0.45f
            fColorSlot[i] = i % 3
            fBobPhase[i] = Random.nextFloat() * TWO_PI
            fBobFreq[i] = 0.45f + Random.nextFloat() * 0.55f
            fFlashDur[i] = 2.0f + Random.nextFloat() * 1.6f
            fDarkDur[i] = 1.5f + Random.nextFloat() * 3.3f
            fDoublePulse[i] = Random.nextFloat() < 0.22f
            // Gradual: dark at first, each starting at its own moment. Otherwise staggered so nearly
            // half are already glowing smoothly on frame 1.
            fBlinkTime[i] = if (gradual) -Random.nextFloat() * GRADUAL_SECONDS else Random.nextFloat() * (fFlashDur[i] + fDarkDur[i])
            fPulse[i] = evalPulse(fBlinkTime[i], fFlashDur[i], fDoublePulse[i])
        }
    }

    fun resize(width: Float, height: Float) {
        w = width
        h = height
    }

    fun advance(seconds: Float, o: FireflyOptions) {
        if (w == 0f || h == 0f) return
        val dt = min(seconds, 0.1f)
        time += dt

        // Slow, continuous parallax drift of the meadow so no pixel ever stays static on OLED.
        panFar = (panFar + dt * 0.0009f) % 1f
        panNear = (panNear + dt * 0.0018f) % 1f

        val count = o.density.count.coerceIn(1, MAX_FIREFLIES)
        val aspect = w / h

        for (i in 0 until count) {
            // Advance blink cycle.
            var bt = fBlinkTime[i] + dt
            val total = fFlashDur[i] + fDarkDur[i]
            if (bt >= total) {
                bt -= total
                fFlashDur[i] = 2.0f + Random.nextFloat() * 1.6f
                fDarkDur[i] = 1.5f + Random.nextFloat() * 3.3f
                fDoublePulse[i] = Random.nextFloat() < 0.22f
            }
            fBlinkTime[i] = bt
            val pulse = evalPulse(bt, fFlashDur[i], fDoublePulse[i])
            fPulse[i] = pulse

            // Gentle wandering steering.
            var turn = (fTurn[i] * 0.96f + (Random.nextFloat() - 0.5f) * 1.4f * dt).coerceIn(-0.65f, 0.65f)
            val layer = fLayer[i]
            val minY = when (layer) {
                0 -> 0.24f
                1 -> 0.16f
                else -> 0.10f
            }
            val maxY = when (layer) {
                0 -> 0.80f
                1 -> 0.87f
                else -> 0.92f
            }
            val y = fy[i]
            // Softly nudge vertical angle back inside the firefly's natural band.
            if (y < minY && sin(fAngle[i]) < 0f) {
                turn += if (cos(fAngle[i]) >= 0f) 0.9f * dt else -0.9f * dt
            } else if (y > maxY && sin(fAngle[i]) > 0f) {
                turn += if (cos(fAngle[i]) >= 0f) -0.9f * dt else 0.9f * dt
            }
            fTurn[i] = turn
            val ang = fAngle[i] + turn * dt
            fAngle[i] = ang

            // Real fireflies rise gently while flashing and bob lazily on the breeze.
            val speed = fSpeed[i]
            val bob = sin(time * fBobFreq[i] + fBobPhase[i]) * 0.005f
            val lift = -pulse * 0.008f
            var nx = fx[i] + (cos(ang) * speed / aspect) * dt
            val ny = (y + (sin(ang) * speed + bob + lift) * dt).coerceIn(0.06f, 0.96f)

            // Seamless wrap with margin so halos never pop at the left/right edges.
            if (nx < -0.06f) nx += 1.12f else if (nx > 1.06f) nx -= 1.12f
            fx[i] = nx
            fy[i] = ny
        }
    }

    fun draw(canvas: NativeCanvas, o: FireflyOptions) {
        if (w == 0f || h == 0f) return
        val pal = o.color.palette()
        val count = o.density.count.coerceIn(1, MAX_FIREFLIES)
        val scene = o.scene
        val meadow = scene == FireflyScene.GRASS || scene == FireflyScene.HILLS

        if (meadow) {
            drawHorizon(canvas, pal, o.brightness)
        }

        // Layer 0: far fireflies drifting behind the distant ridge.
        drawFireflyLayer(canvas, 0, count, pal, o.brightness)

        if (meadow) {
            drawFarHill(canvas, pal, o.brightness)
        }

        // Layer 1: mid fireflies drifting between the hills and foreground grass.
        drawFireflyLayer(canvas, 1, count, pal, o.brightness)

        if (meadow) {
            drawNearGround(canvas)
            if (scene == FireflyScene.GRASS) {
                drawGrassBlades(canvas)
            }
        }

        // Layer 2: near fireflies drifting in front of the grass and higher into the dark sky.
        drawFireflyLayer(canvas, 2, count, pal, o.brightness)
    }

    /** Faint breathing twilight horizon band behind the meadow; top of screen stays pure OLED black. */
    private fun drawHorizon(canvas: NativeCanvas, pal: FireflyPalette, brightness: Float) {
        val breath = 0.88f + 0.12f * sin(time * 0.11f)
        val k = brightness * breath
        // Row y positions and intensity weights: exact 0 at top so OLED pixels stay off.
        val y0 = h * 0.28f
        val y1 = h * 0.54f
        val y2 = h * 0.72f
        val y3 = h * 0.84f
        val y4 = h
        val w0 = 0f
        val w1 = 0.28f * k
        val w2 = 0.76f * k
        val w3 = 1.00f * k
        val w4 = 0.35f * k

        setHorizonRow(0, y0, pal, w0)
        setHorizonRow(1, y1, pal, w1)
        setHorizonRow(2, y2, pal, w2)
        setHorizonRow(3, y3, pal, w3)
        setHorizonRow(4, y4, pal, w4)

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            horizonVerts.size, horizonVerts, 0,
            null, 0,
            horizonColors, 0,
            horizonIndices, 0, horizonIndices.size,
            solidPaint,
        )
    }

    private fun setHorizonRow(row: Int, y: Float, pal: FireflyPalette, weight: Float) {
        val vo = row * 4
        horizonVerts[vo] = 0f
        horizonVerts[vo + 1] = y
        horizonVerts[vo + 2] = w
        horizonVerts[vo + 3] = y
        val r = (pal.horizonR * weight).toInt().coerceIn(0, 255)
        val g = (pal.horizonG * weight).toInt().coerceIn(0, 255)
        val b = (pal.horizonB * weight).toInt().coerceIn(0, 255)
        val c = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val co = row * 2
        horizonColors[co] = c
        horizonColors[co + 1] = c
    }

    /** Distant rolling hill silhouette, very subtly lifted above pure black for depth separation. */
    private fun drawFarHill(canvas: NativeCanvas, pal: FireflyPalette, brightness: Float) {
        val r = (pal.hillR * brightness).toInt().coerceIn(0, 255)
        val g = (pal.hillG * brightness).toInt().coerceIn(0, 255)
        val b = (pal.hillB * brightness).toInt().coerceIn(0, 255)
        val topColor = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        val botColor = 0xFF000000.toInt()

        for (i in 0 until HILL_COLS) {
            val frac = i / (HILL_COLS - 1f)
            val x = frac * w
            val u = (frac / 1.5f + panFar) % 1f
            val y = farHillY(u)
            val vo = i * 4
            farHillVerts[vo] = x
            farHillVerts[vo + 1] = y
            farHillVerts[vo + 2] = x
            farHillVerts[vo + 3] = h
            val co = i * 2
            farHillColors[co] = topColor
            farHillColors[co + 1] = botColor
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            farHillVerts.size, farHillVerts, 0,
            null, 0,
            farHillColors, 0,
            hillIndices, 0, hillIndices.size,
            solidPaint,
        )
    }

    /** Foreground rolling meadow ground, pure OLED black. */
    private fun drawNearGround(canvas: NativeCanvas) {
        for (i in 0 until HILL_COLS) {
            val frac = i / (HILL_COLS - 1f)
            val x = frac * w
            val u = (frac / 1.25f + panNear) % 1f
            val y = nearHillY(u)
            val vo = i * 4
            nearHillVerts[vo] = x
            nearHillVerts[vo + 1] = y
            nearHillVerts[vo + 2] = x
            nearHillVerts[vo + 3] = h
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            nearHillVerts.size, nearHillVerts, 0,
            null, 0,
            nearHillColors, 0,
            hillIndices, 0, hillIndices.size,
            solidPaint,
        )
    }

    /** All swaying foreground grass blades batched into one pure-black drawVertices call. */
    private fun drawGrassBlades(canvas: NativeCanvas) {
        val scale = h / 1080f
        val stripW = w * 1.25f
        val baseOverlap = 6f * scale

        for (i in 0 until GRASS_COUNT) {
            // Map blade's repeating strip coordinate onto the viewport with smooth wrap.
            val u = bladeU[i]
            var localU = u - panNear
            if (localU < 0f) localU += 1f
            val bx = localU * stripW - w * 0.125f
            val groundU = ((bx / stripW + panNear) % 1f + 1f) % 1f
            val by = nearHillY(groundU) + baseOverlap

            val bh = bladeHeight[i] * h
            val hw0 = bladeHalfW[i] * scale
            val plume = bladePlume[i]

            // Traveling calm evening breeze wave across the meadow.
            val wind = sin(time * 0.62f - u * 3f * TWO_PI) * 0.58f +
                sin(time * 0.27f + u * TWO_PI + bladePhase[i]) * 0.42f
            val bend = (bladeLean[i] + wind * 0.16f * bladeSway[i]) * bh

            val voBase = i * BLADE_VERTS * 2
            for (s in 0 until BLADE_SEGS) {
                val t = s.toFloat() / BLADE_SEGS
                val curve = t * t
                val cx = bx + bend * curve
                // Slight natural arc shortening as the blade bends.
                val cy = by - bh * t + (bend * bend / (bh * 3.2f)) * curve
                var hw = hw0 * (1f - t).pow(1.15f)
                // Delicate seed-head / reed plume near the top of selected tall stalks.
                if (plume && s == BLADE_SEGS - 1) hw = hw0 * 1.45f
                val vo = voBase + s * 4
                grassVerts[vo] = cx - hw
                grassVerts[vo + 1] = cy
                grassVerts[vo + 2] = cx + hw
                grassVerts[vo + 3] = cy
            }
            // Tip vertex.
            val tipVo = voBase + BLADE_SEGS * 4
            grassVerts[tipVo] = bx + bend
            grassVerts[tipVo + 1] = by - bh + (bend * bend / (bh * 3.2f))
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            grassVerts.size, grassVerts, 0,
            null, 0,
            grassColors, 0,
            grassIndices, 0, grassIndices.size,
            solidPaint,
        )
    }

    /** Draws all glowing fireflies in [layer] as two batched additive passes: soft halos, then cores. */
    private fun drawFireflyLayer(
        canvas: NativeCanvas,
        layer: Int,
        count: Int,
        pal: FireflyPalette,
        brightness: Float,
    ) {
        val scale = h / 1080f
        var drawn = 0

        // Pass 1: wide velvety colored halos.
        for (i in 0 until count) {
            if (fLayer[i] != layer) continue
            val pulse = fPulse[i]
            if (pulse <= 0.005f) continue

            val depth = fDepth[i]
            val px = fx[i] * w
            val py = fy[i] * h
            val r = (22f + 36f * depth) * fSize[i] * (0.72f + 0.36f * pulse) * scale
            val depthBright = 0.55f + 0.45f * depth
            val alpha = (0.74f * pulse * depthBright * brightness).coerceIn(0f, 1f)
            val argb = ((alpha * 255f).toInt() shl 24) or pal.halos[fColorSlot[i]]

            writeQuad(drawn, px, py, r, argb)
            drawn++
        }
        if (drawn == 0) return

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            drawn * 8, quadVerts, 0,
            quadTexs, 0,
            quadColors, 0,
            quadIndices, 0, drawn * 6,
            haloPaint,
        )

        // Pass 2: bright incandescent cores.
        drawn = 0
        for (i in 0 until count) {
            if (fLayer[i] != layer) continue
            val pulse = fPulse[i]
            if (pulse <= 0.005f) continue

            val depth = fDepth[i]
            val px = fx[i] * w
            val py = fy[i] * h
            val r = (5.0f + 6.5f * depth) * fSize[i] * (0.68f + 0.44f * pulse) * scale
            val depthBright = 0.62f + 0.38f * depth
            val alpha = (1.0f * pulse.pow(1.05f) * depthBright * brightness).coerceIn(0f, 1f)
            val argb = ((alpha * 255f).toInt() shl 24) or pal.cores[fColorSlot[i]]

            writeQuad(drawn, px, py, r, argb)
            drawn++
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            drawn * 8, quadVerts, 0,
            quadTexs, 0,
            quadColors, 0,
            quadIndices, 0, drawn * 6,
            corePaint,
        )
    }

    private fun writeQuad(index: Int, px: Float, py: Float, r: Float, argb: Int) {
        val vo = index * 8
        quadVerts[vo] = px - r
        quadVerts[vo + 1] = py - r
        quadVerts[vo + 2] = px + r
        quadVerts[vo + 3] = py - r
        quadVerts[vo + 4] = px + r
        quadVerts[vo + 5] = py + r
        quadVerts[vo + 6] = px - r
        quadVerts[vo + 7] = py + r

        val co = index * 4
        quadColors[co] = argb
        quadColors[co + 1] = argb
        quadColors[co + 2] = argb
        quadColors[co + 3] = argb
    }

    private fun farHillY(u: Float): Float {
        val a = u * TWO_PI
        return h * (0.81f - 0.044f * sin(a) - 0.024f * sin(2f * a + 1.3f) - 0.011f * sin(3f * a + 2.7f))
    }

    private fun nearHillY(u: Float): Float {
        val a = u * TWO_PI
        return h * (0.90f - 0.022f * sin(a + 0.6f) - 0.013f * sin(2f * a + 2.1f) - 0.006f * sin(3f * a + 0.4f))
    }
}

/**
 * Bioluminescent flash envelope (0..1): smooth rise to a brief warm peak, followed by a slower
 * dreamy fade-out. When [doublePulse] is true, adds a gentle secondary pulse like some real species.
 */
private fun evalPulse(blinkTime: Float, flashDur: Float, doublePulse: Boolean): Float {
    if (blinkTime < 0f || blinkTime >= flashDur) return 0f
    val t = blinkTime / flashDur
    if (!doublePulse) return singlePulse(t)
    val first = singlePulse(t / 0.56f)
    val second = singlePulse((t - 0.42f) / 0.58f) * 0.72f
    return if (first > second) first else second
}

private fun singlePulse(t: Float): Float {
    if (t <= 0f || t >= 1f) return 0f
    val peak = 0.24f
    return if (t < peak) {
        val u = t / peak
        u * u * (3f - 2f * u)
    } else {
        val u = (t - peak) / (1f - peak)
        val fade = 1f - u
        fade * fade * (1f + 0.6f * u)
    }
}

/** Two triangles per cell of a [cols] × [rows] grid. */
private fun gridIndices(cols: Int, rows: Int): ShortArray {
    val out = ShortArray((rows - 1) * (cols - 1) * 6)
    var o = 0
    for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
        val a = r * cols + c
        val b = a + cols
        out[o++] = a.toShort()
        out[o++] = (a + 1).toShort()
        out[o++] = b.toShort()
        out[o++] = (a + 1).toShort()
        out[o++] = (b + 1).toShort()
        out[o++] = b.toShort()
    }
    return out
}

/** Two triangles per segment of a top/bottom column strip ([cols] pairs of vertices). */
private fun stripIndices(cols: Int): ShortArray {
    val out = ShortArray((cols - 1) * 6)
    var o = 0
    for (c in 0 until cols - 1) {
        val t0 = c * 2
        val b0 = t0 + 1
        val t1 = t0 + 2
        val b1 = t0 + 3
        out[o++] = t0.toShort()
        out[o++] = t1.toShort()
        out[o++] = b0.toShort()
        out[o++] = t1.toShort()
        out[o++] = b1.toShort()
        out[o++] = b0.toShort()
    }
    return out
}

/** Triangle indices for [count] tapered grass blades, each with [BLADE_VERTS] vertices. */
private fun bladeIndices(count: Int): ShortArray {
    val out = ShortArray(count * BLADE_TRIS * 3)
    var o = 0
    for (i in 0 until count) {
        val base = i * BLADE_VERTS
        for (s in 0 until BLADE_SEGS - 1) {
            val l0 = base + s * 2
            val r0 = l0 + 1
            val l1 = l0 + 2
            val r1 = l0 + 3
            out[o++] = l0.toShort()
            out[o++] = r0.toShort()
            out[o++] = l1.toShort()
            out[o++] = r0.toShort()
            out[o++] = r1.toShort()
            out[o++] = l1.toShort()
        }
        val lastL = base + (BLADE_SEGS - 1) * 2
        val lastR = lastL + 1
        val tip = base + BLADE_SEGS * 2
        out[o++] = lastL.toShort()
        out[o++] = lastR.toShort()
        out[o++] = tip.toShort()
    }
    return out
}

/** Repeating full-texture UV coordinates for [MAX_FIREFLIES] quads. */
private fun quadTexs(texW: Float, texH: Float): FloatArray = FloatArray(MAX_FIREFLIES * 8).also { t ->
    for (i in 0 until MAX_FIREFLIES) {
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

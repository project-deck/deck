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
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * DeckTV's Drift screen saver: thousands of fine luminous particles flow along slowly evolving
 * currents over pure OLED black, like undulating silk, fluid rivers, or iron filings in a shifting
 * magnetic field.
 *
 * The vector field is evaluated once per frame on a coarse 44×25 isotropic grid and bilinearly
 * sampled by each particle (zero transcendentals in the particle loop), then drawn in one batched
 * GPU vertex call with zero steady-state heap allocations for locked 60 fps on TV hardware.
 */
@Composable
fun Drift(o: DriftOptions, modifier: Modifier = Modifier) {
    val sim = remember { DriftSim() }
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
        sim.resize(size.width, size.height, latest)
        drawIntoCanvas { sim.draw(it.nativeCanvas, latest) }
    }
}

private const val MAX_PARTICLES = 6400
private const val GRID_W = 44
private const val GRID_H = 25
private const val GRID_SIZE = GRID_W * GRID_H
private const val OVERSCAN = 0.06f

private const val FILAMENT_TEX_W = 64
private const val FILAMENT_TEX_H = 24
private const val NEEDLE_TEX_W = 64
private const val NEEDLE_TEX_H = 20

private const val LUT_COLORS = 64
private const val LUT_SHEENS = 8
private const val SHIFT_CYCLE_SECONDS = 125f

/** Four OLED-tuned color stops: deep velvet shadow, rich primary, analogous accent, luminous crest sheen. */
private class DriftPalette(
    val deepR: Float, val deepG: Float, val deepB: Float,
    val midR: Float, val midG: Float, val midB: Float,
    val accentR: Float, val accentG: Float, val accentB: Float,
    val crestR: Float, val crestG: Float, val crestB: Float,
)

private val PAL_OCEAN = DriftPalette(
    0.01f, 0.08f, 0.48f,
    0.02f, 0.42f, 0.92f,
    0.02f, 0.86f, 0.88f,
    0.45f, 0.86f, 1.00f,
)
private val PAL_AURORA = DriftPalette(
    0.00f, 0.22f, 0.24f,
    0.02f, 0.80f, 0.46f,
    0.10f, 0.78f, 0.98f,
    0.55f, 1.00f, 0.72f,
)
private val PAL_EMBER = DriftPalette(
    0.42f, 0.02f, 0.04f,
    0.94f, 0.22f, 0.02f,
    1.00f, 0.58f, 0.04f,
    1.00f, 0.80f, 0.36f,
)
private val PAL_DUSK = DriftPalette(
    0.16f, 0.02f, 0.44f,
    0.48f, 0.12f, 0.90f,
    0.98f, 0.24f, 0.62f,
    1.00f, 0.60f, 0.88f,
)
private val PAL_SILVER = DriftPalette(
    0.14f, 0.18f, 0.26f,
    0.44f, 0.52f, 0.64f,
    0.76f, 0.82f, 0.90f,
    0.96f, 0.98f, 1.00f,
)
private val PAL_TWILIGHT_TEAL = DriftPalette(
    0.02f, 0.12f, 0.42f,
    0.04f, 0.52f, 0.80f,
    0.10f, 0.86f, 0.76f,
    0.50f, 0.96f, 0.92f,
)

/** Curated analogous loop for [DriftColor.SHIFTING]: starts on calm ocean-sapphire and drifts gently. */
private val SHIFT_PALETTES = arrayOf(
    PAL_OCEAN,
    PAL_DUSK,
    PAL_AURORA,
    PAL_EMBER,
    PAL_TWILIGHT_TEAL,
)

private fun DriftColor.fixedPalette(): DriftPalette = when (this) {
    DriftColor.SHIFTING -> PAL_OCEAN
    DriftColor.OCEAN -> PAL_OCEAN
    DriftColor.AURORA -> PAL_AURORA
    DriftColor.EMBER -> PAL_EMBER
    DriftColor.DUSK -> PAL_DUSK
    DriftColor.SILVER -> PAL_SILVER
}

/** How much more saturated the color table is than the palettes, around each color's own luminance. */
private const val SATURATION = 1.3f

/** How far a crest's sheen goes toward the palette's crest color; lower keeps strands colored, not white. */
private const val MAX_SHEEN = 0.42f

/** How fast each style runs against Filings, at any Speed: Silk a notch slower, Currents about two and a half. */
private fun DriftStyle.pace(): Float = when (this) {
    DriftStyle.SILK -> 0.58f
    DriftStyle.CURRENTS -> 0.28f
    DriftStyle.FILINGS -> 1f
}

/** Motion speed multiplier for each [DriftSpeed]; even Medium stays calm for a living room. */
private fun DriftSpeed.rate(): Float = when (this) {
    DriftSpeed.SLOW -> 0.58f
    DriftSpeed.MEDIUM -> 1.00f
    DriftSpeed.FAST -> 1.55f
}

/**
 * Gossamer silk-filament sprite: smoothly tapered tail (u = 0) into a luminous slender body peaking
 * near u = 0.74, rounded tip at u = 1, crisp core spine with a whisper-soft halo, strictly 0 alpha
 * on all borders so clamped quads never bleed and slow sub-pixel motion never shimmers.
 */
private val FILAMENT_SHADER: BitmapShader by lazy {
    val pixels = IntArray(FILAMENT_TEX_W * FILAMENT_TEX_H)
    for (y in 0 until FILAMENT_TEX_H) {
        val v = (y + 0.5f) / (FILAMENT_TEX_H * 0.5f) - 1f
        val v2 = v * v
        val across = if (y == 0 || y == FILAMENT_TEX_H - 1 || v2 >= 1f) {
            0f
        } else {
            val edge = (1f - v2).let { it * it }
            val core = exp(-v2 * 6.5f)
            val halo = 0.32f * exp(-v2 * 2.0f)
            min(1f, (core + halo) * edge)
        }
        for (x in 0 until FILAMENT_TEX_W) {
            val u = (x + 0.5f) / FILAMENT_TEX_W
            val along = if (x == 0 || x == FILAMENT_TEX_W - 1) {
                0f
            } else if (u < 0.70f) {
                (u / 0.70f).pow(1.15f)
            } else {
                val head = (1f - u) / 0.30f
                smooth(head).pow(0.70f)
            }
            val a = (across * along).coerceIn(0f, 1f)
            pixels[y * FILAMENT_TEX_W + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
        }
    }
    val bmp = Bitmap.createBitmap(pixels, FILAMENT_TEX_W, FILAMENT_TEX_H, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/**
 * Symmetrical iron-filing needle sprite: tapers cleanly to fine points at both ends (u = ±1),
 * brightest along its slender metallic spine, strictly 0 alpha on all borders.
 */
private val NEEDLE_SHADER: BitmapShader by lazy {
    val pixels = IntArray(NEEDLE_TEX_W * NEEDLE_TEX_H)
    for (y in 0 until NEEDLE_TEX_H) {
        val v = (y + 0.5f) / (NEEDLE_TEX_H * 0.5f) - 1f
        for (x in 0 until NEEDLE_TEX_W) {
            val u = (x + 0.5f) / (NEEDLE_TEX_W * 0.5f) - 1f
            val u2 = u * u
            val a = if (x == 0 || x == NEEDLE_TEX_W - 1 || y == 0 || y == NEEDLE_TEX_H - 1 || u2 >= 1f) {
                0f
            } else {
                val halfWidth = max(0.18f, sqrt(1f - u2))
                val vn = v / halfWidth
                val vn2 = vn * vn
                if (vn2 >= 1f) {
                    0f
                } else {
                    val along = (1f - u2).pow(0.95f)
                    val across = (exp(-vn2 * 5.6f) + 0.26f * exp(-vn2 * 1.9f)) * (1f - vn2)
                    min(1f, along * across)
                }
            }
            pixels[y * NEEDLE_TEX_W + x] = ((a.coerceIn(0f, 1f) * 255f).toInt() shl 24) or 0xFFFFFF
        }
    }
    val bmp = Bitmap.createBitmap(pixels, NEEDLE_TEX_W, NEEDLE_TEX_H, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/**
 * Batched particle-flow simulation for Drift. All grid, particle, LUT, and vertex buffers are
 * allocated once for [MAX_PARTICLES] so changing any option updates live with zero per-frame
 * heap allocations.
 */
private class DriftSim {
    private val filamentPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = FILAMENT_SHADER
    }
    private val needlePaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = NEEDLE_SHADER
    }

    private var w = 0f
    private var h = 0f
    private var aspect = 16f / 9f
    private var initialized = false
    private var lastStyle: DriftStyle? = null
    private var lastColor: DriftColor? = null
    private var time = 6f + Random.nextFloat() * 18f
    private var colorTime = Random.nextFloat() * 8f // Starts cleanly inside the Ocean/Sapphire opening zone.

    // Coarse isotropic flow grid (GRID_W × GRID_H).
    private val gPsi = FloatArray(GRID_SIZE)
    private val gVx = FloatArray(GRID_SIZE)
    private val gVy = FloatArray(GRID_SIZE)
    private val gCrest = FloatArray(GRID_SIZE)
    private val gColor = FloatArray(GRID_SIZE)
    private val gSink = FloatArray(GRID_SIZE)

    // Magnetic pole coordinates for Filings (4 alternating poles around the orbit: +1, -1, +1, -1).
    private val poleX = FloatArray(4)
    private val poleY = FloatArray(4)
    private val poleQ = floatArrayOf(1f, -1f, 1f, -1f)

    // 2D RGB color lookup table: (colorIndex 0..63) × (sheenIndex 0..7).
    private val colorLut = IntArray(LUT_COLORS * LUT_SHEENS)

    // Particle state arrays in isotropic screen-height units (x in 0..aspect, y in 0..1).
    private val px = FloatArray(MAX_PARTICLES)
    private val py = FloatArray(MAX_PARTICLES)
    private val dirX = FloatArray(MAX_PARTICLES)
    private val dirY = FloatArray(MAX_PARTICLES)
    private val speedMem = FloatArray(MAX_PARTICLES)
    private val age = FloatArray(MAX_PARTICLES)
    private val life = FloatArray(MAX_PARTICLES)
    private val sizeMul = FloatArray(MAX_PARTICLES)
    private val brightMul = FloatArray(MAX_PARTICLES)
    private val colorOff = FloatArray(MAX_PARTICLES)
    private val depth = FloatArray(MAX_PARTICLES)

    // Pre-allocated batched quad mesh buffers.
    private val verts = FloatArray(MAX_PARTICLES * 8)
    private val colors = IntArray(MAX_PARTICLES * 4)
    private val filamentTexs = quadTexs(FILAMENT_TEX_W.toFloat(), FILAMENT_TEX_H.toFloat())
    private val needleTexs = quadTexs(NEEDLE_TEX_W.toFloat(), NEEDLE_TEX_H.toFloat())
    private val indices = quadIndices(MAX_PARTICLES)

    fun resize(width: Float, height: Float, o: DriftOptions) {
        if (width <= 0f || height <= 0f) return
        if (width == w && height == h && initialized) return
        w = width
        h = height
        aspect = width / height
        if (!initialized) {
            initialized = true
            lastStyle = o.style
            rebuildField(o.style)
            rebuildLut(o.color)
            for (i in 0 until MAX_PARTICLES) spawnParticle(i, initial = true, style = o.style)
            // Pre-warm particles along the field so frame 1 already reads as flowing silk/filings.
            repeat(12) { stepParticles(1f / 30f, o, MAX_PARTICLES) }
        }
    }

    fun advance(seconds: Float, o: DriftOptions) {
        if (!initialized) return
        val dt = min(seconds, 0.05f)
        val rate = o.speed.rate() * o.style.pace()
        time += dt * rate
        colorTime += dt

        val styleChanged = lastStyle != o.style
        lastStyle = o.style
        rebuildField(o.style)
        if (o.color == DriftColor.SHIFTING || lastColor != o.color) {
            lastColor = o.color
            rebuildLut(o.color)
        }

        val count = o.density.count.coerceIn(1, MAX_PARTICLES)
        stepParticles(dt, o, if (styleChanged) MAX_PARTICLES else count)
    }

    private fun stepParticles(dt: Float, o: DriftOptions, count: Int) {
        val style = o.style
        val rate = o.speed.rate() * style.pace()
        val moveScale = when (style) {
            DriftStyle.SILK -> 0.088f * rate
            DriftStyle.CURRENTS -> 0.105f * rate
            DriftStyle.FILINGS -> 0.042f * rate
        }
        val turnBlend = (dt * 7.5f).coerceIn(0.05f, 1f)
        val minX = -OVERSCAN * aspect
        val maxX = (1f + OVERSCAN) * aspect
        val minY = -OVERSCAN
        val maxY = 1f + OVERSCAN
        val invAspect = 1f / aspect
        val maxGx = GRID_W - 1.0001f
        val maxGy = GRID_H - 1.0001f

        for (i in 0 until count) {
            age[i] += dt
            if (age[i] >= life[i]) {
                spawnParticle(i, initial = false, style = style)
                continue
            }

            val x = px[i]
            val y = py[i]
            val fx = (x * invAspect).coerceIn(0f, 1f) * maxGx
            val fy = y.coerceIn(0f, 1f) * maxGy
            val ix = fx.toInt()
            val iy = fy.toInt()
            val tx = fx - ix
            val ty = fy - iy
            val row0 = iy * GRID_W + ix
            val row1 = row0 + GRID_W
            val w00 = (1f - tx) * (1f - ty)
            val w10 = tx * (1f - ty)
            val w01 = (1f - tx) * ty
            val w11 = tx * ty

            val vx = gVx[row0] * w00 + gVx[row0 + 1] * w10 + gVx[row1] * w01 + gVx[row1 + 1] * w11
            val vy = gVy[row0] * w00 + gVy[row0 + 1] * w10 + gVy[row1] * w01 + gVy[row1 + 1] * w11
            val sink = gSink[row0] * w00 + gSink[row0 + 1] * w10 + gSink[row1] * w01 + gSink[row1 + 1] * w11

            // In Filings, recycle smoothly once a needle fades into a magnetic pole eye so nothing clumps.
            if (style == DriftStyle.FILINGS && sink < 0.12f) {
                spawnParticle(i, initial = false, style = style)
                continue
            }

            // Parallax: foreground particles glide slightly faster than deep background threads.
            val depthSpeed = 0.74f + 0.44f * depth[i]
            val nx = x + vx * moveScale * depthSpeed * dt
            val ny = y + vy * moveScale * depthSpeed * dt

            if (nx < minX || nx > maxX || ny < minY || ny > maxY) {
                spawnParticle(i, initial = false, style = style)
                continue
            }

            px[i] = nx
            py[i] = ny

            val spd = sqrt(vx * vx + vy * vy)
            speedMem[i] = spd
            if (spd > 1e-4f) {
                val ux = vx / spd
                val uy = vy / spd
                // Smooth heading adjustment avoids jitter near saddle points or live style switches.
                var dx = dirX[i] + (ux - dirX[i]) * turnBlend
                var dy = dirY[i] + (uy - dirY[i]) * turnBlend
                val dl = sqrt(dx * dx + dy * dy)
                if (dl > 1e-4f) {
                    dirX[i] = dx / dl
                    dirY[i] = dy / dl
                } else {
                    dirX[i] = ux
                    dirY[i] = uy
                }
            }
        }
    }

    private fun spawnParticle(i: Int, initial: Boolean, style: DriftStyle) {
        // Crest-guided spawning (75% prefer brighter ridges/bands) so silk sheets and magnetic
        // arches feel richly woven while 25% keep dark negative space softly textured.
        val preferCrest = (i and 7) < 6
        var x = 0f
        var y = 0f
        val attempts = if (preferCrest) 5 else 1
        for (attempt in 0 until attempts) {
            val u = -0.04f + Random.nextFloat() * 1.08f
            val v = -0.04f + Random.nextFloat() * 1.08f
            x = u * aspect
            y = v
            if (attempt == attempts - 1) break
            val gx = (u.coerceIn(0f, 1f) * (GRID_W - 1)).toInt()
            val gy = (v.coerceIn(0f, 1f) * (GRID_H - 1)).toInt()
            val idx = gy * GRID_W + gx
            val acceptProb = if (style == DriftStyle.FILINGS) {
                if (gSink[idx] < 0.35f) 0f else gSink[idx] * (0.10f + 0.90f * gCrest[idx])
            } else {
                0.08f + 0.92f * gCrest[idx]
            }
            if (Random.nextFloat() < acceptProb) break
        }

        px[i] = x
        py[i] = y
        val gx = ((x / aspect).coerceIn(0f, 1f) * (GRID_W - 1)).toInt()
        val gy = (y.coerceIn(0f, 1f) * (GRID_H - 1)).toInt()
        val idx = gy * GRID_W + gx
        val vx = gVx[idx]
        val vy = gVy[idx]
        val spd = sqrt(vx * vx + vy * vy)
        if (spd > 1e-4f) {
            dirX[i] = vx / spd
            dirY[i] = vy / spd
        } else {
            val a = Random.nextFloat() * (2f * PI.toFloat())
            dirX[i] = cos(a)
            dirY[i] = sin(a)
        }
        speedMem[i] = spd
        life[i] = if (style == DriftStyle.FILINGS) 3.8f + Random.nextFloat() * 3.4f else 5.5f + Random.nextFloat() * 5.0f
        age[i] = if (initial) Random.nextFloat() * life[i] else 0f
        sizeMul[i] = 0.72f + Random.nextFloat() * 0.56f
        brightMul[i] = 0.72f + Random.nextFloat() * 0.28f
        colorOff[i] = (Random.nextFloat() - 0.5f) * 0.14f
        depth[i] = Random.nextFloat()
    }

    /** Evaluates the current style's vector field, ridge sheen, and color mix on the 44×25 grid. */
    private fun rebuildField(style: DriftStyle) {
        when (style) {
            DriftStyle.SILK -> buildSilkField()
            DriftStyle.CURRENTS -> buildCurrentsField()
            DriftStyle.FILINGS -> buildFilingsField()
        }
    }

    /**
     * Sweeping 3D-like folded silk curtains: a smooth rotating multi-harmonic stream function
     * produces divergence-free S-curves, while pleated crest bands carve bright shimmering silk
     * ridges out of deep OLED-black troughs.
     */
    private fun buildSilkField() {
        val t = time
        val dx = aspect / (GRID_W - 1f)
        val dy = 1f / (GRID_H - 1f)
        val halfA = aspect * 0.5f

        val a1 = 0.22f * sin(t * 0.047f) + 0.14f * cos(t * 0.031f)
        val ca1 = cos(a1)
        val sa1 = sin(a1)

        val a2 = -0.32f + 0.24f * sin(t * 0.039f + 1.4f)
        val ca2 = cos(a2)
        val sa2 = sin(a2)

        val a3 = 0.48f * cos(t * 0.029f + 2.6f)
        val ca3 = cos(a3)
        val sa3 = sin(a3)

        for (gy in 0 until GRID_H) {
            val y = gy * dy
            val ty = y - 0.5f
            val row = gy * GRID_W
            for (gx in 0 until GRID_W) {
                val x = gx * dx
                val tx = x - halfA

                val p1 = tx * ca1 + ty * sa1
                val q1 = -tx * sa1 + ty * ca1
                val psi1 = 0.48f * sin(q1 * 3.7f + 0.85f * sin(p1 * 1.9f - t * 0.14f) + t * 0.10f)

                val p2 = tx * ca2 + ty * sa2
                val q2 = -tx * sa2 + ty * ca2
                val psi2 = 0.26f * cos(q2 * 5.0f - 0.65f * sin(p2 * 2.5f + t * 0.11f) - t * 0.085f)

                val p3 = tx * ca3 + ty * sa3
                val q3 = -tx * sa3 + ty * ca3
                val psi3 = 0.18f * sin(p3 * 2.0f + t * 0.07f) * cos(q3 * 2.3f - t * 0.06f)

                gPsi[row + gx] = psi1 + psi2 + psi3
            }
        }

        val inv2dx = 0.5f / dx
        val inv2dy = 0.5f / dy
        for (gy in 0 until GRID_H) {
            val y = gy * dy
            val ty = y - 0.5f
            val yPrev = max(0, gy - 1) * GRID_W
            val yNext = min(GRID_H - 1, gy + 1) * GRID_W
            val yScale = if (gy == 0 || gy == GRID_H - 1) inv2dy * 2f else inv2dy
            val row = gy * GRID_W

            for (gx in 0 until GRID_W) {
                val idx = row + gx
                val x = gx * dx
                val tx = x - halfA
                val xPrev = max(0, gx - 1)
                val xNext = min(GRID_W - 1, gx + 1)
                val xScale = if (gx == 0 || gx == GRID_W - 1) inv2dx * 2f else inv2dx

                val vx = (gPsi[yNext + gx] - gPsi[yPrev + gx]) * yScale
                val vy = -(gPsi[row + xNext] - gPsi[row + xPrev]) * xScale
                gVx[idx] = vx
                gVy[idx] = vy

                val spd = sqrt(vx * vx + vy * vy)
                val psi = gPsi[idx]

                // Sculpted silk pleats: 2-3 broad luminous folded sheets over velvety OLED-black valleys.
                val pleat = 0.5f + 0.5f * cos(psi * 4.8f - t * 0.20f)
                val ridge = pleat.pow(1.60f) * (0.42f + 0.58f * smooth((spd - 0.18f) / 1.35f))
                val curtain = 0.62f + 0.38f * smooth(0.5f + 0.5f * sin(tx * 1.15f + ty * 0.95f - t * 0.085f))
                gCrest[idx] = (ridge * curtain * 1.28f).coerceIn(0f, 1f)
                gColor[idx] = (0.5f + 0.38f * sin(psi * 2.8f + tx * 0.95f - t * 0.08f) +
                    0.18f * cos(ty * 2.1f + t * 0.055f)).coerceIn(0f, 1f)
                gSink[idx] = 1f
            }
        }
    }

    /**
     * Multi-octave divergence-free curl-noise eddies and winding rivers: counter-rotating vortices
     * carve calm dark eyes while the shear streams between them glow as sleek flowing currents.
     */
    private fun buildCurrentsField() {
        val t = time
        val dx = aspect / (GRID_W - 1f)
        val dy = 1f / (GRID_H - 1f)
        val halfA = aspect * 0.5f

        for (gy in 0 until GRID_H) {
            val ty = gy * dy - 0.5f
            val row = gy * GRID_W
            for (gx in 0 until GRID_W) {
                val tx = gx * dx - halfA
                // 5 non-aligned harmonic wave modes across 2 octaves -> organic, isotropic eddies.
                val w1 = 0.38f * sin(tx * 3.10f + ty * 1.45f + t * 0.13f)
                val w2 = 0.34f * cos(tx * 1.85f - ty * 3.45f - t * 0.11f + 1.1f)
                val w3 = 0.27f * sin(-tx * 2.65f + ty * 2.75f + t * 0.09f + 2.4f)
                val w4 = 0.15f * sin(tx * 5.10f + ty * 3.60f - t * 0.17f + 0.7f)
                val w5 = 0.13f * cos(tx * 3.85f - ty * 5.20f + t * 0.15f + 3.2f)
                gPsi[row + gx] = w1 + w2 + w3 + w4 + w5
            }
        }

        val inv2dx = 0.5f / dx
        val inv2dy = 0.5f / dy
        for (gy in 0 until GRID_H) {
            val yPrev = max(0, gy - 1) * GRID_W
            val yNext = min(GRID_H - 1, gy + 1) * GRID_W
            val yScale = if (gy == 0 || gy == GRID_H - 1) inv2dy * 2f else inv2dy
            val row = gy * GRID_W
            for (gx in 0 until GRID_W) {
                val idx = row + gx
                val xPrev = max(0, gx - 1)
                val xNext = min(GRID_W - 1, gx + 1)
                val xScale = if (gx == 0 || gx == GRID_W - 1) inv2dx * 2f else inv2dx

                val vx = (gPsi[yNext + gx] - gPsi[yPrev + gx]) * yScale
                val vy = -(gPsi[row + xNext] - gPsi[row + xPrev]) * xScale
                gVx[idx] = vx
                gVy[idx] = vy

                val spd = sqrt(vx * vx + vy * vy)
                val psi = gPsi[idx]
                // Fast winding shear lanes glow richly; vortex centers (spd -> 0) stay deep black.
                val speedCrest = smooth((spd - 0.36f) / 1.80f)
                gCrest[idx] = (speedCrest.pow(1.45f) * 1.05f).coerceIn(0f, 1f)
                // Clockwise vs counter-clockwise eddies separate cleanly across the palette's two tones.
                val signed = psi / (0.60f + abs(psi))
                gColor[idx] = (0.5f + 0.48f * signed).coerceIn(0f, 1f)
                gSink[idx] = 1f
            }
        }
    }

    /**
     * Magnetic dipole field of 4 slowly gliding poles (2 North, 2 South): exact integer-charge
     * flux bands carve crisp, seam-free arched field lines while pole cores fade smoothly to dark
     * eyes so filings never clump into bright dots.
     */
    private fun buildFilingsField() {
        val t = time
        val halfA = aspect * 0.5f

        // 4 alternating poles (+, -, +, -) in a slowly rotating, breathing quadrupole constellation
        // so poles always stay well separated and arch smoothly across the full 16:9 canvas.
        val rot = t * 0.045f + 0.25f * sin(t * 0.023f)
        val rx = aspect * (0.28f + 0.04f * sin(t * 0.061f))
        val ry = 0.26f + 0.04f * cos(t * 0.053f)
        val driftX = aspect * 0.05f * sin(t * 0.037f)
        val driftY = 0.04f * cos(t * 0.041f)
        for (k in 0 until 4) {
            val a = rot + k * (PI.toFloat() * 0.5f) + 0.14f * sin(t * 0.057f + k * 1.7f)
            poleX[k] = halfA + driftX + rx * cos(a)
            poleY[k] = 0.5f + driftY + ry * sin(a)
        }

        val dx = aspect / (GRID_W - 1f)
        val dy = 1f / (GRID_H - 1f)

        for (gy in 0 until GRID_H) {
            val y = gy * dy
            val row = gy * GRID_W
            for (gx in 0 until GRID_W) {
                val idx = row + gx
                val x = gx * dx

                var bx = 0f
                var by = 0f
                var flux = 0f
                var potential = 0f
                var minR2 = 10f

                for (k in 0 until 4) {
                    val ddx = x - poleX[k]
                    val ddy = y - poleY[k]
                    val r2 = ddx * ddx + ddy * ddy
                    if (r2 < minR2) minR2 = r2
                    val denom = r2 + 0.018f
                    val q = poleQ[k]
                    bx += q * ddx / denom
                    by += q * ddy / denom
                    // Integer charges (+1, -1) make cos(N * flux) 100% continuous with zero branch cut.
                    flux += q * atan2(ddy, ddx)
                    potential -= q * 0.5f * ln(denom)
                }

                // Gentle ambient magnetic breeze keeps far corners aligned and softly alive.
                bx += 0.24f * cos(t * 0.047f)
                by += 0.16f * sin(t * 0.039f)

                val bMag = sqrt(bx * bx + by * by)
                // Normalize drift speed so filings creep gracefully along arches without rocketing at poles.
                val clampedSpeed = 0.55f + 0.65f * smooth((bMag - 0.30f) / 2.8f)
                if (bMag > 1e-4f) {
                    gVx[idx] = (bx / bMag) * clampedSpeed
                    gVy[idx] = (by / bMag) * clampedSpeed
                } else {
                    gVx[idx] = 0f
                    gVy[idx] = 0f
                }

                // Wide smooth dark eye around each pole core so needles dissolve before converging.
                val minR = sqrt(minR2)
                val eyeMask = smooth((minR - 0.055f) / 0.125f)
                gSink[idx] = eyeMask

                // Distinct magnetic flux bands arching from North to South poles.
                val band = 0.5f + 0.5f * cos(flux * 6f - t * 0.24f)
                val bandSharp = band * band * (0.25f + 0.75f * band)
                val reach = 0.35f + 0.65f * smooth((bMag - 0.14f) / 1.45f)
                gCrest[idx] = (eyeMask * reach * (0.16f + 1.08f * bandSharp)).coerceIn(0f, 1f)

                val potNorm = potential / (1.35f + abs(potential))
                gColor[idx] = (0.5f + 0.48f * potNorm).coerceIn(0f, 1f)
            }
        }
    }

    /** Rebuilds the 64×8 RGB color table for the active [DriftColor] (or current Shifting phase). */
    private fun rebuildLut(color: DriftColor) {
        val deepR: Float
        val deepG: Float
        val deepB: Float
        val midR: Float
        val midG: Float
        val midB: Float
        val accR: Float
        val accG: Float
        val accB: Float
        val crR: Float
        val crG: Float
        val crB: Float

        if (color == DriftColor.SHIFTING) {
            val n = SHIFT_PALETTES.size
            val pos = ((colorTime / SHIFT_CYCLE_SECONDS) % 1f + 1f) % 1f * n
            val i0 = pos.toInt() % n
            val i1 = (i0 + 1) % n
            val f = smooth(pos - i0)
            val a = SHIFT_PALETTES[i0]
            val b = SHIFT_PALETTES[i1]
            deepR = a.deepR + (b.deepR - a.deepR) * f
            deepG = a.deepG + (b.deepG - a.deepG) * f
            deepB = a.deepB + (b.deepB - a.deepB) * f
            midR = a.midR + (b.midR - a.midR) * f
            midG = a.midG + (b.midG - a.midG) * f
            midB = a.midB + (b.midB - a.midB) * f
            accR = a.accentR + (b.accentR - a.accentR) * f
            accG = a.accentG + (b.accentG - a.accentG) * f
            accB = a.accentB + (b.accentB - a.accentB) * f
            crR = a.crestR + (b.crestR - a.crestR) * f
            crG = a.crestG + (b.crestG - a.crestG) * f
            crB = a.crestB + (b.crestB - a.crestB) * f
        } else {
            val p = color.fixedPalette()
            deepR = p.deepR; deepG = p.deepG; deepB = p.deepB
            midR = p.midR; midG = p.midG; midB = p.midB
            accR = p.accentR; accG = p.accentG; accB = p.accentB
            crR = p.crestR; crG = p.crestG; crB = p.crestB
        }

        for (c in 0 until LUT_COLORS) {
            val u = c / (LUT_COLORS - 1f)
            val br: Float
            val bg: Float
            val bb: Float
            if (u < 0.48f) {
                val k = u / 0.48f
                br = deepR + (midR - deepR) * k
                bg = deepG + (midG - deepG) * k
                bb = deepB + (midB - deepB) * k
            } else {
                val k = (u - 0.48f) / 0.52f
                br = midR + (accR - midR) * k
                bg = midG + (accG - midG) * k
                bb = midB + (accB - midB) * k
            }
            val base = c shl 3
            for (s in 0 until LUT_SHEENS) {
                val sh = (s / (LUT_SHEENS - 1f)) * MAX_SHEEN
                val rr = br + (crR - br) * sh
                val gg = bg + (crG - bg) * sh
                val bl = bb + (crB - bb) * sh
                val lum = 0.2126f * rr + 0.7152f * gg + 0.0722f * bl
                val r = ((lum + (rr - lum) * SATURATION) * 255f).toInt().coerceIn(0, 255)
                val g = ((lum + (gg - lum) * SATURATION) * 255f).toInt().coerceIn(0, 255)
                val b = ((lum + (bl - lum) * SATURATION) * 255f).toInt().coerceIn(0, 255)
                colorLut[base or s] = (r shl 16) or (g shl 8) or b
            }
        }
    }

    fun draw(canvas: NativeCanvas, o: DriftOptions) {
        if (!initialized || w <= 0f || h <= 0f) return
        val count = o.density.count.coerceIn(1, MAX_PARTICLES)
        val style = o.style
        val isFilings = style == DriftStyle.FILINGS
        val scale = h / 1080f
        val invAspect = 1f / aspect
        val maxGx = GRID_W - 1.0001f
        val maxGy = GRID_H - 1.0001f

        // Slightly restrain per-particle alpha at High density and in Currents so ridges stay silky.
        val densityGain = when (o.density) {
            DriftDensity.LOW -> 1.18f
            DriftDensity.MEDIUM -> 1.00f
            DriftDensity.HIGH -> 0.84f
        }
        val styleGain = when (style) {
            DriftStyle.SILK -> 1.04f
            DriftStyle.CURRENTS -> 0.78f
            DriftStyle.FILINGS -> 1.15f
        }
        val baseGain = o.brightness * densityGain * styleGain

        val baseLen = when (style) {
            DriftStyle.SILK -> 42f * scale
            DriftStyle.CURRENTS -> 46f * scale
            DriftStyle.FILINGS -> 28f * scale
        }
        val speedStretch = when (style) {
            DriftStyle.SILK -> 22f * scale
            DriftStyle.CURRENTS -> 28f * scale
            DriftStyle.FILINGS -> 10f * scale
        }
        val baseHalfW = when (style) {
            DriftStyle.SILK -> 4.0f * scale
            DriftStyle.CURRENTS -> 3.8f * scale
            DriftStyle.FILINGS -> 3.4f * scale
        }

        for (i in 0 until count) {
            val xIso = px[i]
            val yIso = py[i]
            val fx = (xIso * invAspect).coerceIn(0f, 1f) * maxGx
            val fy = yIso.coerceIn(0f, 1f) * maxGy
            val ix = fx.toInt()
            val iy = fy.toInt()
            val tx = fx - ix
            val ty = fy - iy
            val row0 = iy * GRID_W + ix
            val row1 = row0 + GRID_W
            val w00 = (1f - tx) * (1f - ty)
            val w10 = tx * (1f - ty)
            val w01 = (1f - tx) * ty
            val w11 = tx * ty

            val crest = gCrest[row0] * w00 + gCrest[row0 + 1] * w10 + gCrest[row1] * w01 + gCrest[row1 + 1] * w11
            val colorMix = gColor[row0] * w00 + gColor[row0 + 1] * w10 + gColor[row1] * w01 + gColor[row1 + 1] * w11
            val sink = gSink[row0] * w00 + gSink[row0 + 1] * w10 + gSink[row1] * w01 + gSink[row1 + 1] * w11

            // Smooth fade-in and fade-out over the particle's lifetime (zero popping).
            val u = (age[i] / life[i]).coerceIn(0f, 1f)
            val fadeIn = if (u < 0.18f) u * 5.5556f else 1f
            val fadeOut = if (u > 0.74f) (1f - u) * 3.8462f else 1f
            val lifeFade = fadeIn * fadeOut

            val d = depth[i]
            // Deep background threads remain faint dark velvet; crest foreground strands glow crisply.
            val crestLight = 0.05f + 0.95f * sqrt(crest) * (0.45f + 0.55f * crest)
            val alpha = (lifeFade * sink * crestLight * brightMul[i] * (0.58f + 0.42f * d) * baseGain).coerceIn(0f, 1f)

            val cVal = (colorMix * (0.48f + 0.52f * crest) + colorOff[i] + d * 0.12f).coerceIn(0f, 1f)
            val cIdx = (cVal * (LUT_COLORS - 1)).toInt().coerceIn(0, LUT_COLORS - 1)
            val sheen = ((crest - 0.46f) * 1.85f * (0.45f + 0.55f * d)).coerceIn(0f, 1f)
            val sIdx = (sheen * (LUT_SHEENS - 1)).toInt().coerceIn(0, LUT_SHEENS - 1)

            val aInt = (alpha * 255f).toInt()
            val argb = (aInt shl 24) or colorLut[(cIdx shl 3) or sIdx]

            val sx = xIso * h
            val sy = yIso * h
            val ux = dirX[i]
            val uy = dirY[i]
            val nx = -uy
            val ny = ux

            val sz = sizeMul[i] * (0.76f + 0.36f * d)
            val spdFactor = min(1.5f, speedMem[i])
            val len = (baseLen + speedStretch * spdFactor) * sz * (0.72f + 0.38f * crest)
            val halfW = baseHalfW * sz * (0.82f + 0.28f * crest)

            // Filings are centered symmetrical needles; Silk/Currents trail behind their head.
            val tailBack = if (isFilings) len * 0.5f else len * 0.76f
            val headFwd = if (isFilings) len * 0.5f else len * 0.24f
            val tx0 = sx - ux * tailBack
            val ty0 = sy - uy * tailBack
            val hx0 = sx + ux * headFwd
            val hy0 = sy + uy * headFwd
            val wx = nx * halfW
            val wy = ny * halfW

            val vo = i shl 3
            verts[vo] = tx0 - wx
            verts[vo + 1] = ty0 - wy
            verts[vo + 2] = hx0 - wx
            verts[vo + 3] = hy0 - wy
            verts[vo + 4] = hx0 + wx
            verts[vo + 5] = hy0 + wy
            verts[vo + 6] = tx0 + wx
            verts[vo + 7] = ty0 + wy

            val co = i shl 2
            colors[co] = argb
            colors[co + 1] = argb
            colors[co + 2] = argb
            colors[co + 3] = argb
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, verts, 0,
            if (isFilings) needleTexs else filamentTexs, 0,
            colors, 0,
            indices, 0, count * 6,
            if (isFilings) needlePaint else filamentPaint,
        )
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Repeating full-texture UV coordinates for [MAX_PARTICLES] quads. */
private fun quadTexs(texW: Float, texH: Float): FloatArray = FloatArray(MAX_PARTICLES * 8).also { t ->
    for (i in 0 until MAX_PARTICLES) {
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

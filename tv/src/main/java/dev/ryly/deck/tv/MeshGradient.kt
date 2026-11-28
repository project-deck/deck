package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas as NativeCanvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.util.Half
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
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * DeckTV's Mesh gradient screen saver: large, velvety fields of color that slowly drift and melt
 * into one another like macOS and iOS wallpapers. Tuned to stay calm and dim enough for a dark
 * living room, with continuous slow motion across the whole frame so nothing burns in.
 *
 * Renders the low-frequency color field at reduced resolution ([TEX_W] × [TEX_H]) into a reusable
 * 16-bit half-float ([Bitmap.Config.RGBA_F16], sRGB) texture, then scales it up to full 1080p on
 * the GPU with hardware bilinear filtering and dithering. This keeps 1080p60 smooth on small TV
 * GPUs (Mali-G310) with zero per-frame allocations and no visible color banding.
 */
@Composable
fun MeshGradient(o: MeshGradientOptions, modifier: Modifier = Modifier) {
    val sim = remember { MeshGradientSim(o) }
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
        drawIntoCanvas { sim.draw(it.nativeCanvas, size.width, size.height) }
    }
}

private const val NODE_COUNT = 6
private const val TEX_W = 64
private const val TEX_H = 36
private const val TWO_PI = (2.0 * PI).toFloat()
private const val INV_PI = (1.0 / PI).toFloat()
private const val HALF_ONE: Short = 0x3C00 // IEEE 754 half-float 1.0f

/** Speed multiplier for each [MeshSpeed]. */
private fun MeshSpeed.rate(): Float = when (this) {
    MeshSpeed.SLOW -> 0.45f
    MeshSpeed.MEDIUM -> 1.0f
    MeshSpeed.FAST -> 2.0f
}

/**
 * Six-node harmonized color palette in linear sRGB, ordered around the orbital ring so every
 * adjacent pair blends cleanly without passing through muddy gray. [glowNode0] lifts the shadow
 * anchor when [MeshStyle.GLOW] draws orbs directly over pure OLED black.
 */
private class MeshColors(
    baseHex: Int,
    nodeHexes: IntArray,
    glowNode0Hex: Int,
) {
    val base = toLinear(baseHex)
    val nodes = FloatArray(NODE_COUNT * 3).also { out ->
        for (i in 0 until NODE_COUNT) {
            val c = toLinear(nodeHexes[i])
            out[i * 3] = c[0]
            out[i * 3 + 1] = c[1]
            out[i * 3 + 2] = c[2]
        }
    }
    val glowNode0 = toLinear(glowNode0Hex)

    companion object {
        /** Converts an sRGB hex color into gamma-2 linear RGB (decoded by `sqrt` when writing sRGB F16). */
        private fun toLinear(hex: Int): FloatArray {
            val r = ((hex ushr 16) and 0xFF) / 255f
            val g = ((hex ushr 8) and 0xFF) / 255f
            val b = (hex and 0xFF) / 255f
            return floatArrayOf(r * r, g * g, b * b)
        }
    }
}

private val DUSK_COLORS = MeshColors(
    baseHex = 0x050510,
    nodeHexes = intArrayOf(0x070818, 0x162C6E, 0x3D1E8C, 0x9E246C, 0xDE5848, 0x261238),
    glowNode0Hex = 0x284299,
)

private val AURORA_COLORS = MeshColors(
    baseHex = 0x03080E,
    nodeHexes = intArrayOf(0x050C14, 0x102863, 0x0C6973, 0x24B896, 0x5B2D9E, 0x121C42),
    glowNode0Hex = 0x18588A,
)

private val EMBER_COLORS = MeshColors(
    baseHex = 0x090405,
    nodeHexes = intArrayOf(0x0D0507, 0x521024, 0xA3222A, 0xE35D22, 0xE89838, 0x381218),
    glowNode0Hex = 0x7A1C28,
)

private val OCEAN_COLORS = MeshColors(
    baseHex = 0x02060E,
    nodeHexes = intArrayOf(0x040814, 0x0A2666, 0x105894, 0x2299B0, 0x4562B8, 0x0B1538),
    glowNode0Hex = 0x16468C,
)

private val CYCLE_STOPS = arrayOf(DUSK_COLORS, AURORA_COLORS, OCEAN_COLORS, EMBER_COLORS)

private fun MeshPalette.fixedColors(): MeshColors = when (this) {
    MeshPalette.DUSK -> DUSK_COLORS
    MeshPalette.AURORA -> AURORA_COLORS
    MeshPalette.EMBER -> EMBER_COLORS
    MeshPalette.OCEAN -> OCEAN_COLORS
    MeshPalette.CYCLE -> DUSK_COLORS
}

/**
 * Fast, branch-minimal sine approximation accurate to ~0.001, keeping the reduced-resolution field
 * render well under 1 ms per frame on low-power ARM cores.
 */
private fun fastSin(x: Float): Float {
    var t = x * INV_PI
    t -= kotlin.math.floor((t + 1f) * 0.5f) * 2f
    val y = 4f * t * (1f - abs(t))
    return y * (0.775f + 0.225f * abs(y))
}

private fun fastCos(x: Float): Float = fastSin(x + (PI * 0.5).toFloat())

/**
 * Minimal full-resolution AGSL upscale pass: bilinearly samples the 16-bit half-float field and
 * applies triangular-PDF Interleaved Gradient Noise dithering so dark gradients have zero 8-bit
 * banding while true OLED-black pixels remain untouched.
 */
private val DITHER_UPSCALE_SRC = """
    uniform shader uTex;
    uniform float2 uScale;

    half4 main(float2 fragCoord) {
        half3 srgb = uTex.eval(fragCoord * uScale).rgb;
        float n1 = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
        float n2 = fract(52.9829189 * fract(dot(fragCoord + float2(5.588238, 13.719231), float2(0.06711056, 0.00583715))));
        half dither = half((n1 + n2 - 1.0) / 255.0);
        half3 mask = min(srgb * half(255.0), half3(1.0));
        return half4(clamp(srgb + dither * mask, half3(0.0), half3(1.0)), half(1.0));
    }
""".trimIndent()

/**
 * Precomputed reduced-resolution simulation and reusable `RGBA_F16` texture for [MeshGradient].
 * Every array, buffer, shader, and bitmap is allocated once at startup.
 */
private class MeshGradientSim(initial: MeshGradientOptions) {
    private val bitmap: Bitmap = Bitmap.createBitmap(
        TEX_W,
        TEX_H,
        Bitmap.Config.RGBA_F16,
        false,
        ColorSpace.get(ColorSpace.Named.SRGB),
    )
    private val halfPixels = ShortArray(TEX_W * TEX_H * 4).also { arr ->
        var idx = 3
        while (idx < arr.size) {
            arr[idx] = HALF_ONE
            idx += 4
        }
    }
    private val pixelBuffer: ShortBuffer = ShortBuffer.wrap(halfPixels)
    private val bitmapShader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
        filterMode = BitmapShader.FILTER_MODE_LINEAR
    }
    private val upscaleShader = RuntimeShader(DITHER_UPSCALE_SRC).apply {
        setInputShader("uTex", bitmapShader)
    }
    private val paint = Paint().apply {
        isFilterBitmap = true
        shader = upscaleShader
    }

    // Precomputed aspect-corrected pixel centers and corner vignette for the 128×72 grid.
    private val gridUvx = FloatArray(TEX_W) { x ->
        ((x + 0.5f) - TEX_W * 0.5f) * (2f / TEX_H)
    }
    private val gridUvy = FloatArray(TEX_H) { y ->
        ((y + 0.5f) - TEX_H * 0.5f) * (2f / TEX_H)
    }
    private val gridVig = FloatArray(TEX_W * TEX_H).also { out ->
        for (y in 0 until TEX_H) {
            val vy = gridUvy[y] * 0.70f
            val vy2 = vy * vy
            val row = y * TEX_W
            for (x in 0 until TEX_W) {
                val vx = gridUvx[x] * 0.54f
                out[row + x] = 1f - 0.16f * (vx * vx + vy2)
            }
        }
    }

    // Pre-allocated node positions and palette buffers (zero per-frame allocations).
    private val px = FloatArray(NODE_COUNT)
    private val py = FloatArray(NODE_COUNT)
    private val colors = FloatArray(NODE_COUNT * 3)
    private val targetColors = FloatArray(NODE_COUNT * 3)
    private val base = FloatArray(3)
    private val targetBase = FloatArray(3)

    // Random starting phases so each launch opens on a fresh composition.
    private var orbitTime = Random.nextDouble() * 1000.0
    private var cyclePos = Random.nextDouble() * CYCLE_STOPS.size

    // Smoothed live parameters for seamless transitions in the Screen savers screen.
    private var wavesW = if (initial.style == MeshStyle.WAVES) 1f else 0f
    private var glowW = if (initial.style == MeshStyle.GLOW) 1f else 0f
    private var brightness = initial.brightness
    private var dirty = true

    init {
        sampleTargetPalette(initial.palette, glowW)
        targetColors.copyInto(colors)
        targetBase.copyInto(base)
        updatePoints()
    }

    fun advance(seconds: Float, o: MeshGradientOptions) {
        val dt = min(seconds, 0.1f)
        val rate = o.speed.rate()
        orbitTime += dt * rate
        if (o.palette == MeshPalette.CYCLE) {
            // ~40 s per mood at Medium speed (~160 s full cycle across all four moods).
            cyclePos = (cyclePos + dt * rate / 40.0) % CYCLE_STOPS.size
        }

        val ease = 1f - exp(-dt * 4.5f)
        val targetWaves = if (o.style == MeshStyle.WAVES) 1f else 0f
        val targetGlow = if (o.style == MeshStyle.GLOW) 1f else 0f
        wavesW += (targetWaves - wavesW) * ease
        glowW += (targetGlow - glowW) * ease
        if (wavesW < 0.0005f) wavesW = 0f else if (wavesW > 0.9995f) wavesW = 1f
        if (glowW < 0.0005f) glowW = 0f else if (glowW > 0.9995f) glowW = 1f
        brightness += (o.brightness - brightness) * ease

        sampleTargetPalette(o.palette, glowW)
        val colorEase = 1f - exp(-dt * 3.2f)
        for (i in colors.indices) colors[i] += (targetColors[i] - colors[i]) * colorEase
        for (i in base.indices) base[i] += (targetBase[i] - base[i]) * colorEase

        updatePoints()
        dirty = true
    }

    /** Populates [targetColors] and [targetBase] without allocating. */
    private fun sampleTargetPalette(palette: MeshPalette, glow: Float) {
        if (palette != MeshPalette.CYCLE) {
            val p = palette.fixedColors()
            p.nodes.copyInto(targetColors)
            p.base.copyInto(targetBase)
            for (c in 0 until 3) {
                targetColors[c] = p.nodes[c] + (p.glowNode0[c] - p.nodes[c]) * glow
            }
            return
        }
        val n = CYCLE_STOPS.size
        val idx = cyclePos.toInt() % n
        val next = (idx + 1) % n
        val frac = (cyclePos - cyclePos.toInt()).toFloat()
        val t = (1f - cos(frac * PI.toFloat())) * 0.5f
        val a = CYCLE_STOPS[idx]
        val b = CYCLE_STOPS[next]
        for (i in targetColors.indices) {
            targetColors[i] = a.nodes[i] + (b.nodes[i] - a.nodes[i]) * t
        }
        for (c in 0 until 3) {
            val gA = a.nodes[c] + (a.glowNode0[c] - a.nodes[c]) * glow
            val gB = b.nodes[c] + (b.glowNode0[c] - b.nodes[c]) * glow
            targetColors[c] = gA + (gB - gA) * t
            targetBase[c] = a.base[c] + (b.base[c] - a.base[c]) * t
        }
    }

    /**
     * Orbits the 6 color nodes around a slowly rotating elliptical ring with independent breathing
     * and angular wobble. Ring spacing prevents clumping and keeps palette neighbors adjacent,
     * while the slow global rotation sweeps every color across the whole screen so nothing burns in.
     */
    private fun updatePoints() {
        val t = orbitTime
        val globalRot = t * 0.017
        val spread = 1.0 + 0.08 * glowW
        for (i in 0 until NODE_COUNT) {
            val baseAngle = globalRot + i * (2.0 * PI / NODE_COUNT)
            val wobble = 0.36 * sin(t * NODE_WOBBLE_FREQ[i] + NODE_PHASE[i])
            val angle = baseAngle + wobble
            val radial = (NODE_BASE_RAD[i] + 0.24 * cos(t * NODE_BREATH_FREQ[i] + NODE_PHASE[i] * 1.7)) * spread
            val driftX = 0.22 * sin(t * NODE_DRIFT_X[i] + NODE_PHASE[i] * 0.8)
            val driftY = 0.16 * cos(t * NODE_DRIFT_Y[i] + NODE_PHASE[i] * 1.3)
            px[i] = (cos(angle) * 1.18 * radial + driftX).toFloat()
            py[i] = (sin(angle) * 0.66 * radial + driftY).toFloat()
        }
    }

    /** Renders the smooth color field into the reusable 128×72 half-float bitmap. */
    private fun renderField() {
        val t = orbitTime
        val phaseA = ((t * 0.13) % TWO_PI).toFloat()
        val phaseB = ((t * 0.103) % TWO_PI).toFloat()
        val phaseC = ((t * 0.165) % TWO_PI).toFloat()
        val phaseD = ((t * 0.119) % TWO_PI).toFloat()

        val wWaves = wavesW
        val wGlow = glowW
        val wMesh = 1f - wGlow
        val doWaves = wWaves > 0.001f
        val doMesh = wGlow < 0.999f
        val doGlow = wGlow > 0.001f

        val warpAmp = 0.28f * wMesh + 0.26f * wGlow + 0.06f * wWaves
        val softness = 0.21f - 0.04f * wWaves
        // Perceptual brightness curve in gamma-2 linear space, tuned dim for dark living rooms.
        val linBright = brightness.pow(1.65f) * (0.86f + 0.24f * wGlow)

        // Unpack node coords & colors into locals for tight inner loop on Cortex-A55.
        val p0x = px[0]; val p0y = py[0]
        val p1x = px[1]; val p1y = py[1]
        val p2x = px[2]; val p2y = py[2]
        val p3x = px[3]; val p3y = py[3]
        val p4x = px[4]; val p4y = py[4]
        val p5x = px[5]; val p5y = py[5]

        val c0r = colors[0]; val c0g = colors[1]; val c0b = colors[2]
        val c1r = colors[3]; val c1g = colors[4]; val c1b = colors[5]
        val c2r = colors[6]; val c2g = colors[7]; val c2b = colors[8]
        val c3r = colors[9]; val c3g = colors[10]; val c3b = colors[11]
        val c4r = colors[12]; val c4g = colors[13]; val c4b = colors[14]
        val c5r = colors[15]; val c5g = colors[16]; val c5b = colors[17]

        val baseR = base[0] * 0.06f
        val baseG = base[1] * 0.06f
        val baseB = base[2] * 0.06f

        val out = halfPixels
        val vigArr = gridVig
        val uvxArr = gridUvx
        val uvyArr = gridUvy

        var pixIdx = 0
        var outIdx = 0
        for (y in 0 until TEX_H) {
            val uvy = uvyArr[y]
            val sinY = fastSin(uvy * 1.45f + phaseA)
            val uvy115 = uvy * 1.15f + phaseB
            val uvy155 = uvy * 1.55f + phaseA
            for (x in 0 until TEX_W) {
                val uvx = uvxArr[x]
                var qx = uvx + warpAmp * (sinY + 0.50f * fastCos(uvx * 1.05f - uvy115))
                var qy = uvy + warpAmp * (fastCos(uvx * 1.15f - phaseB) + 0.50f * fastSin(uvy155 + uvx * 0.85f))

                var silk = 1f
                if (doWaves) {
                    val f1 = fastSin(qx * 1.15f + qy * 1.55f + phaseC) + 0.45f * fastCos(qx * 0.70f - qy * 1.25f - phaseD)
                    val f2 = fastCos(qx * 0.95f - qy * 1.10f + phaseD * 0.80f) + 0.40f * fastSin(qx * 1.35f + qy * 0.65f - phaseC * 0.70f)
                    qx += f1 * 0.25f * wWaves
                    qy += f2 * 0.28f * wWaves
                    val r = 0.5f + 0.5f * fastSin(f1 * 1.75f - f2 * 0.85f + phaseC * 0.40f)
                    val smoothR = r * r * (3f - 2f * r)
                    silk = 1f + (0.20f + 1.28f * smoothR - 1f) * wWaves
                }

                var rLin = 0f
                var gLin = 0f
                var bLin = 0f

                val d0x = qx - p0x; val d0y = qy - p0y; val d02 = d0x * d0x + d0y * d0y
                val d1x = qx - p1x; val d1y = qy - p1y; val d12 = d1x * d1x + d1y * d1y
                val d2x = qx - p2x; val d2y = qy - p2y; val d22 = d2x * d2x + d2y * d2y
                val d3x = qx - p3x; val d3y = qy - p3y; val d32 = d3x * d3x + d3y * d3y
                val d4x = qx - p4x; val d4y = qy - p4y; val d42 = d4x * d4x + d4y * d4y
                val d5x = qx - p5x; val d5y = qy - p5y; val d52 = d5x * d5x + d5y * d5y

                if (doMesh) {
                    val w0t = 1f / (d02 + softness); val w0 = w0t * w0t
                    val w1t = 1f / (d12 + softness); val w1 = w1t * w1t
                    val w2t = 1f / (d22 + softness); val w2 = w2t * w2t
                    val w3t = 1f / (d32 + softness); val w3 = w3t * w3t
                    val w4t = 1f / (d42 + softness); val w4 = w4t * w4t
                    val w5t = 1f / (d52 + softness); val w5 = w5t * w5t

                    val invW = (silk * wMesh) / (0.06f + w0 + w1 + w2 + w3 + w4 + w5)
                    rLin += (baseR + c0r * w0 + c1r * w1 + c2r * w2 + c3r * w3 + c4r * w4 + c5r * w5) * invW
                    gLin += (baseG + c0g * w0 + c1g * w1 + c2g * w2 + c3g * w3 + c4g * w4 + c5g * w5) * invW
                    bLin += (baseB + c0b * w0 + c1b * w1 + c2b * w2 + c3b * w3 + c4b * w4 + c5b * w5) * invW
                }

                if (doGlow) {
                    val a0t = max(0f, 1f - d02 * 0.88f); val a0 = a0t * a0t * a0t
                    val a1t = max(0f, 1f - d12 * 0.88f); val a1 = a1t * a1t * a1t
                    val a2t = max(0f, 1f - d22 * 0.88f); val a2 = a2t * a2t * a2t
                    val a3t = max(0f, 1f - d32 * 0.88f); val a3 = a3t * a3t * a3t
                    val a4t = max(0f, 1f - d42 * 0.88f); val a4 = a4t * a4t * a4t
                    val a5t = max(0f, 1f - d52 * 0.88f); val a5 = a5t * a5t * a5t

                    val gr = c0r * a0 + c1r * a1 + c2r * a2 + c3r * a3 + c4r * a4 + c5r * a5
                    val gg = c0g * a0 + c1g * a1 + c2g * a2 + c3g * a3 + c4g * a4 + c5g * a5
                    val gb = c0b * a0 + c1b * a1 + c2b * a2 + c3b * a3 + c4b * a4 + c5b * a5

                    rLin += (gr / (1f + gr * 0.65f)) * wGlow
                    gLin += (gg / (1f + gg * 0.65f)) * wGlow
                    bLin += (gb / (1f + gb * 0.65f)) * wGlow
                }

                val scale = linBright * vigArr[pixIdx++]
                out[outIdx] = Half.toHalf(sqrt(max(0f, rLin * scale)))
                out[outIdx + 1] = Half.toHalf(sqrt(max(0f, gLin * scale)))
                out[outIdx + 2] = Half.toHalf(sqrt(max(0f, bLin * scale)))
                outIdx += 4
            }
        }
        pixelBuffer.rewind()
        bitmap.copyPixelsFromBuffer(pixelBuffer)
        dirty = false
    }

    fun draw(canvas: NativeCanvas, width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        if (dirty) renderField()
        upscaleShader.setFloatUniform("uScale", TEX_W / width, TEX_H / height)
        upscaleShader.setInputShader("uTex", bitmapShader)
        paint.shader = upscaleShader
        canvas.drawRect(0f, 0f, width, height, paint)
    }

    companion object {
        // Incommensurate orbital frequencies (rad/s at Medium speed) so motion never visibly loops.
        private val NODE_WOBBLE_FREQ = doubleArrayOf(0.083, 0.097, 0.071, 0.107, 0.089, 0.079)
        private val NODE_BREATH_FREQ = doubleArrayOf(0.061, 0.073, 0.053, 0.067, 0.059, 0.071)
        private val NODE_DRIFT_X = doubleArrayOf(0.047, 0.059, 0.043, 0.053, 0.061, 0.041)
        private val NODE_DRIFT_Y = doubleArrayOf(0.053, 0.041, 0.061, 0.047, 0.043, 0.059)
        private val NODE_PHASE = doubleArrayOf(0.4, 1.9, 3.1, 4.5, 5.4, 2.6)
        /** Alternating inner and outer rings keep vivid color fields sweeping through the middle. */
        private val NODE_BASE_RAD = doubleArrayOf(1.05, 0.72, 1.08, 0.68, 1.04, 0.78)
    }
}

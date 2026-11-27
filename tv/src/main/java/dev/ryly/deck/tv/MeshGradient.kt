package dev.ryly.deck.tv

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.RuntimeShader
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
 * DeckTV's Mesh gradient screen saver: large, velvety fields of color that slowly drift and melt
 * into one another like macOS and iOS wallpapers. Tuned to stay calm and dim enough for a dark
 * living room, with continuous slow motion across the whole frame so nothing burns in.
 *
 * Uses a single lean AGSL [RuntimeShader] with precomputed CPU node orbits, uniform-branched style
 * blending, gamma-2 linear light mixing, and full-resolution triangular-PDF Interleaved Gradient
 * Noise dithering to keep 1080p60 smooth on small TV GPUs with zero banding and zero per-frame
 * allocations.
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
private const val TWO_PI = (2.0 * PI).toFloat()

/** Speed multiplier for each [MeshSpeed]. */
private fun MeshSpeed.rate(): Float = when (this) {
    MeshSpeed.SLOW -> 0.45f
    MeshSpeed.MEDIUM -> 1.0f
    MeshSpeed.FAST -> 2.0f
}

/**
 * Six-node harmonized color palette in gamma-2 linear RGB, ordered around the orbital ring so every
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
        /** Converts an sRGB hex color into gamma-2 linear RGB (decoded by `sqrt` in the shader). */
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
 * Full-screen lean AGSL mesh gradient shader.
 *
 * Uses [Float] for screen coordinates, warp waves and IGN dithering (preventing precision striping
 * above 1024px) and `half` for color accumulation. Uniform-controlled branches skip unused styles
 * with zero GPU warp divergence once transitions settle.
 */
private val MESH_SHADER_SRC = """
    uniform float2 uRes;
    uniform float4 uWarp;    // phaseA, phaseB, warpAmp, softness
    uniform float4 uWave;    // phaseC, phaseD, wavesW, glowW
    uniform float uBright;   // linear brightness multiplier
    uniform float3 uBase;    // deep ambient shadow color (gamma-2 linear)
    uniform float2 uPoints[6];
    uniform float3 uColors[6];

    half4 main(float2 fragCoord) {
        float invHalfH = 2.0 / max(uRes.y, 1.0);
        float2 uv = (fragCoord - uRes * 0.5) * invHalfH;

        // Smooth low-frequency domain warp turns radial fields into broad flowing color tides.
        float amp = uWarp.z;
        float2 q = uv;
        q.x += amp * (sin(uv.y * 1.45 + uWarp.x) + 0.50 * cos(uv.x * 1.05 - uv.y * 1.15 - uWarp.y));
        q.y += amp * (cos(uv.x * 1.15 - uWarp.y) + 0.50 * sin(uv.y * 1.55 + uv.x * 0.85 + uWarp.x));

        float wavesW = uWave.z;
        float glowW = uWave.w;
        half silk = half(1.0);

        // Waves style: curved silk drapery folds with shadowed troughs and soft luminous crests.
        if (wavesW > 0.001) {
            float f1 = sin(q.x * 1.15 + q.y * 1.55 + uWave.x)
                     + 0.45 * cos(q.x * 0.70 - q.y * 1.25 - uWave.y);
            float f2 = cos(q.x * 0.95 - q.y * 1.10 + uWave.y * 0.80)
                     + 0.40 * sin(q.x * 1.35 + q.y * 0.65 - uWave.x * 0.70);
            q += float2(f1 * 0.25, f2 * 0.28) * wavesW;

            float r = 0.5 + 0.5 * sin(f1 * 1.75 - f2 * 0.85 + uWave.x * 0.40);
            float smoothR = r * r * (3.0 - 2.0 * r);
            silk = mix(half(1.0), half(0.20 + 1.28 * smoothR), half(wavesW));
        }

        half3 lin = half3(0.0);

        // Soft & Waves: continuous full-bleed mesh weighted by smooth inverse-quartic falloff.
        if (glowW < 0.999) {
            half s = half(uWarp.w);
            half3 acc = half3(uBase) * half(0.06);
            half wSum = half(0.06);

            float2 d0 = q - uPoints[0]; half w0 = half(1.0) / (half(dot(d0, d0)) + s); w0 *= w0; acc += half3(uColors[0]) * w0; wSum += w0;
            float2 d1 = q - uPoints[1]; half w1 = half(1.0) / (half(dot(d1, d1)) + s); w1 *= w1; acc += half3(uColors[1]) * w1; wSum += w1;
            float2 d2 = q - uPoints[2]; half w2 = half(1.0) / (half(dot(d2, d2)) + s); w2 *= w2; acc += half3(uColors[2]) * w2; wSum += w2;
            float2 d3 = q - uPoints[3]; half w3 = half(1.0) / (half(dot(d3, d3)) + s); w3 *= w3; acc += half3(uColors[3]) * w3; wSum += w3;
            float2 d4 = q - uPoints[4]; half w4 = half(1.0) / (half(dot(d4, d4)) + s); w4 *= w4; acc += half3(uColors[4]) * w4; wSum += w4;
            float2 d5 = q - uPoints[5]; half w5 = half(1.0) / (half(dot(d5, d5)) + s); w5 *= w5; acc += half3(uColors[5]) * w5; wSum += w5;

            lin += (acc / wSum) * silk * half(1.0 - glowW);
        }

        // Glow: large luminous color clouds drifting and blending over pure OLED black.
        if (glowW > 0.001) {
            half invR2 = half(0.88);
            half3 gAcc = half3(0.0);

            float2 g0 = q - uPoints[0]; half a0 = max(half(0.0), half(1.0) - half(dot(g0, g0)) * invR2); a0 = a0 * a0 * a0; gAcc += half3(uColors[0]) * a0;
            float2 g1 = q - uPoints[1]; half a1 = max(half(0.0), half(1.0) - half(dot(g1, g1)) * invR2); a1 = a1 * a1 * a1; gAcc += half3(uColors[1]) * a1;
            float2 g2 = q - uPoints[2]; half a2 = max(half(0.0), half(1.0) - half(dot(g2, g2)) * invR2); a2 = a2 * a2 * a2; gAcc += half3(uColors[2]) * a2;
            float2 g3 = q - uPoints[3]; half a3 = max(half(0.0), half(1.0) - half(dot(g3, g3)) * invR2); a3 = a3 * a3 * a3; gAcc += half3(uColors[3]) * a3;
            float2 g4 = q - uPoints[4]; half a4 = max(half(0.0), half(1.0) - half(dot(g4, g4)) * invR2); a4 = a4 * a4 * a4; gAcc += half3(uColors[4]) * a4;
            float2 g5 = q - uPoints[5]; half a5 = max(half(0.0), half(1.0) - half(dot(g5, g5)) * invR2); a5 = a5 * a5 * a5; gAcc += half3(uColors[5]) * a5;

            half3 glow = gAcc / (half(1.0) + gAcc * half(0.65));
            lin += glow * half(glowW);
        }

        // Gentle dark-room vignette keeps edges soft against the bezel.
        float2 vuv = uv * float2(0.54, 0.70);
        half vig = half(1.0) - half(0.16) * half(dot(vuv, vuv));
        lin = max(half3(0.0), lin * half(uBright) * vig);

        // Gamma-2 decode: sqrt(0) is exact 0 for pure OLED black, with zero NaN risk.
        half3 srgb = sqrt(lin);

        // Full-res triangular-PDF Interleaved Gradient Noise dither removes 8-bit banding
        // while keeping true-black pixels untouched.
        float n1 = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
        float n2 = fract(52.9829189 * fract(dot(fragCoord + float2(5.588238, 13.719231), float2(0.06711056, 0.00583715))));
        half dither = half((n1 + n2 - 1.0) / 255.0);
        half3 mask = min(srgb * half(255.0), half3(1.0));

        return half4(clamp(srgb + dither * mask, half3(0.0), half3(1.0)), half(1.0));
    }
""".trimIndent()

/**
 * CPU state and uniform buffers for [MeshGradient]. All buffers are allocated once at startup,
 * and option changes (palette, style, brightness) ease smoothly so live previews never snap.
 */
private class MeshGradientSim(initial: MeshGradientOptions) {
    private val shader = RuntimeShader(MESH_SHADER_SRC)
    private val paint = Paint().apply { this.shader = this@MeshGradientSim.shader }

    // Pre-allocated uniform arrays (zero per-frame allocations).
    private val points = FloatArray(NODE_COUNT * 2)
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
        // Smooth cosine blend between curated stops.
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
            points[i * 2] = (cos(angle) * 1.18 * radial + driftX).toFloat()
            points[i * 2 + 1] = (sin(angle) * 0.66 * radial + driftY).toFloat()
        }
    }

    fun draw(canvas: NativeCanvas, width: Float, height: Float) {
        if (width <= 0f || height <= 0f) return
        val t = orbitTime
        val phaseA = ((t * 0.13) % TWO_PI).toFloat()
        val phaseB = ((t * 0.103) % TWO_PI).toFloat()
        val phaseC = ((t * 0.165) % TWO_PI).toFloat()
        val phaseD = ((t * 0.119) % TWO_PI).toFloat()

        // Smoothly interpolate warp amplitude and falloff softness across styles.
        val warpAmp = 0.28f * (1f - glowW) + 0.26f * glowW + 0.06f * wavesW
        val softness = 0.21f - 0.04f * wavesW

        // Perceptual brightness curve in gamma-2 linear space, tuned dim for dark living rooms.
        val linearBright = brightness.pow(1.65f) * (0.86f + 0.24f * glowW)

        shader.setFloatUniform("uRes", width, height)
        shader.setFloatUniform("uWarp", phaseA, phaseB, warpAmp, softness)
        shader.setFloatUniform("uWave", phaseC, phaseD, wavesW, glowW)
        shader.setFloatUniform("uBright", linearBright)
        shader.setFloatUniform("uBase", base)
        shader.setFloatUniform("uPoints", points)
        shader.setFloatUniform("uColors", colors)
        // Re-binding ensures HWUI snapshots updated uniforms into this frame's display list.
        paint.shader = shader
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

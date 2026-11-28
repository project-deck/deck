package dev.ryly.deck.tv

import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.RenderNode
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
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Lava lamp screen saver: warm waxy metaballs rise slowly, merge, stretch apart and sink
 * over pure OLED black. Rendered into a reduced-resolution GPU [RenderNode] compositing layer
 * with a division-free AGSL [RuntimeShader] and upscaled with hardware bilinear filtering so it
 * stays locked at 60 fps on small TV GPUs with zero steady-state allocations.
 */
@Composable
fun LavaLamp(o: LavaLampOptions, modifier: Modifier = Modifier) {
    val sim = remember { LavaLampSim() }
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

private const val MAX_BLOBS = 12
private const val COLOR_CYCLE_SECONDS = 28f

/** Offscreen GPU render resolution (1/9th of 1080p pixels; upscaled smoothly with bilinear filtering). */
private const val RENDER_W = 640
private const val RENDER_H = 360

/** Flat's layer height: its edges are a pixel wide here, so about 1.5 on 1080p, at under half the cost of full resolution. */
private const val FLAT_RENDER_H = 720

/** Four OLED-tuned colors for each [LavaColor] palette: soft outer halo, deep shaded wax, mid body, and hot backlit glow. */
private class LavaPalette(
    val haloR: Float, val haloG: Float, val haloB: Float,
    val deepR: Float, val deepG: Float, val deepB: Float,
    val midR: Float, val midG: Float, val midB: Float,
    val hotR: Float, val hotG: Float, val hotB: Float,
)

private val PALETTE_WARM = LavaPalette(
    0.22f, 0.02f, 0.00f,
    0.46f, 0.03f, 0.05f,
    0.92f, 0.22f, 0.03f,
    1.00f, 0.72f, 0.14f,
)

private val PALETTE_SUNSET = LavaPalette(
    0.20f, 0.02f, 0.13f,
    0.36f, 0.04f, 0.30f,
    0.88f, 0.15f, 0.42f,
    1.00f, 0.62f, 0.36f,
)

private val PALETTE_VIOLET = LavaPalette(
    0.10f, 0.02f, 0.22f,
    0.18f, 0.05f, 0.46f,
    0.56f, 0.16f, 0.88f,
    0.86f, 0.62f, 1.00f,
)

private val PALETTE_OCEAN = LavaPalette(
    0.01f, 0.09f, 0.20f,
    0.02f, 0.14f, 0.44f,
    0.04f, 0.54f, 0.78f,
    0.42f, 0.95f, 0.92f,
)

private val PALETTE_EMERALD = LavaPalette(
    0.01f, 0.14f, 0.05f,
    0.02f, 0.26f, 0.14f,
    0.09f, 0.66f, 0.28f,
    0.62f, 0.98f, 0.44f,
)

private val CYCLE_PALETTES = arrayOf(
    PALETTE_WARM,
    PALETTE_SUNSET,
    PALETTE_VIOLET,
    PALETTE_OCEAN,
    PALETTE_EMERALD,
)

private fun LavaColor.fixedPalette(): LavaPalette = when (this) {
    LavaColor.WARM -> PALETTE_WARM
    LavaColor.SUNSET -> PALETTE_SUNSET
    LavaColor.VIOLET -> PALETTE_VIOLET
    LavaColor.OCEAN -> PALETTE_OCEAN
    LavaColor.EMERALD -> PALETTE_EMERALD
    LavaColor.CYCLE -> PALETTE_WARM
}

private fun LavaSpeed.scale(): Float = when (this) {
    LavaSpeed.SLOW -> 0.55f
    LavaSpeed.MEDIUM -> 1.0f
    LavaSpeed.FAST -> 1.75f
}

/**
 * Division-free Wyvill polynomial metaball AGSL shader.
 *
 * Each blob contributes `(1 - d^2 / R^2)^3` inside its support radius `R` (0 outside), which:
 * - needs zero divisions or trig in the loop,
 * - stays bounded at blob centers so merged blobs form one smooth unified wax volume with no
 *   internal rings, and
 * - drops strictly to 0 outside the halo so untouched OLED pixels stay exact `#000000`.
 */
private const val LAVA_SHADER_SRC = """
uniform float2 uInvSize;
uniform float4 uBlobs[12];
uniform float uStretch[12];
uniform half3 uHalo;
uniform half3 uDeep;
uniform half3 uMid;
uniform half3 uHot;
uniform half uBrightness;
uniform half uGlowMode;

half4 main(float2 fragCoord) {
    half2 p = half2(fragCoord * uInvSize.y);

    half field = 0.0;
    half2 grad = half2(0.0);
    half heatSum = 0.0;

    for (int i = 0; i < 12; i++) {
        half4 b = half4(uBlobs[i]);
        half s = half(uStretch[i]);
        half2 d = p - b.xy;
        half2 ds = half2(d.x, d.y * s);
        half u = 1.0 - dot(ds, ds) * b.z;
        if (u > 0.0) {
            half u2 = u * u;
            half f = u2 * u;
            field += f;
            // Exact outward gradient of (1 - |ds|^2 * invR2)^3, scaled cleanly.
            grad += half2(ds.x, ds.y * s) * (u2 * b.z);
            heatSum += f * b.w;
        }
    }

    half haloCut = mix(0.04, 0.015, uGlowMode);
    if (field <= haloCut) {
        return half4(0.0, 0.0, 0.0, 1.0);
    }

    half blobHeat = clamp(heatSum / max(field, 0.001), 0.0, 1.0);
    half lampY = smoothstep(0.05, 0.96, p.y);
    half lampFalloff = 0.34 + 0.66 * lampY;

    // Soft glowing halo immediately around the wax, fading cleanly into pure OLED black.
    half haloT = smoothstep(haloCut, mix(0.40, 0.44, uGlowMode), field);
    half halo = haloT * haloT * mix(0.38, 0.62, uGlowMode) * (0.68 + 0.32 * lampFalloff);
    half3 haloCol = mix(uHalo, uDeep * 0.72, haloT) * halo;

    // Surface silhouette: crisp-soft liquid edge in Classic, velvety diffused edge in Glow.
    half mask = smoothstep(mix(0.36, 0.10, uGlowMode), mix(0.43, 0.48, uGlowMode), field);
    // Unified volumetric thickness (saturates smoothly inside merged masses -> zero inner rings).
    half depth = smoothstep(mix(0.37, 0.14, uGlowMode), mix(0.95, 1.15, uGlowMode), field);

    // Smooth 3D surface normal from the analytic field gradient.
    half gLen = length(grad);
    half2 nxy = grad / (gLen + 0.85);
    half dome = clamp(1.0 - depth * 0.82, 0.0, 1.0);
    half3 N = normalize(half3(nxy * dome, 0.40 + depth * 0.88));

    // Illumination from the warm lamp bulb below (screen +y is downward, so N.y > 0 is underside).
    half3 Lbot = half3(0.0, 0.86, 0.51);
    half bottomLit = max(dot(N, Lbot), 0.0);
    // Subtle dark upper curve shading gives real sculptural 3D wax depth.
    half topShade = clamp(-N.y * 0.5 + 0.5, 0.0, 1.0);
    half rim = pow(clamp(1.0 - N.z, 0.0, 1.0), 2.3);

    // Classic wax body: sculpted 3D liquid wax with deep upper shadows, warm backlit underside, and glossy sheen.
    half tone = clamp(
        0.08 + 0.34 * lampFalloff + 0.36 * bottomLit + 0.16 * blobHeat + 0.10 * depth * lampFalloff - 0.16 * topShade * (1.0 - lampY * 0.5),
        0.0,
        1.0
    );
    half3 wax = mix(uDeep, uMid, smoothstep(0.06, 0.54, tone));
    wax = mix(wax, uHot, smoothstep(0.50, 0.98, tone));

    half innerGlow = depth * (0.10 + 0.22 * lampFalloff);
    half underCrescent = pow(bottomLit, 3.5) * 0.34 * lampFalloff;
    half3 Lspec = half3(-0.36, -0.58, 0.73);
    half spec = pow(max(dot(N, Lspec), 0.0), 22.0) * 0.32;
    half3 specCol = mix(uHot, half3(1.0, 0.96, 0.90), 0.62);

    half shade = 0.64 + 0.36 * (0.45 * depth + 0.55 * bottomLit);
    half3 classicBody = wax * shade
        + uHot * (innerGlow + underCrescent)
        + mix(uMid, uHot, lampFalloff) * (rim * 0.26)
        + specCol * spec;

    // Glow body: ethereal translucent light orbs that radiate softly from within and bloom warmer where merged.
    half glowCore = smoothstep(0.18, 1.05, field);
    half hotHeart = smoothstep(0.52, 1.25, field);
    half3 glowBody = mix(uDeep * 0.95, uMid, smoothstep(0.05, 0.62, glowCore))
        + uHot * (hotHeart * (0.42 + 0.26 * lampFalloff) + pow(bottomLit, 2.5) * 0.16 * lampFalloff)
        + uMid * (rim * 0.12);

    half3 body = mix(classicBody, glowBody, uGlowMode);

    half3 col = mix(haloCol, body, mask) * uBrightness;

    // Subtle interleaved gradient dither on lit pixels to prevent 8-bit OLED banding.
    if (max(col.r, max(col.g, col.b)) > 0.002) {
        half noise = half(fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715)))) - 0.5);
        col = max(col + noise * (1.25 / 255.0), half3(0.0));
    }

    return half4(clamp(col, half3(0.0), half3(1.0)), 1.0);
}
"""

/**
 * Flat style: the same metaball field with no lighting, each blob one color from its heat (blending
 * where they merge), and a hard edge anti-aliased to about a pixel from the field's gradient. Cheap
 * enough to draw at 720p ([FLAT_RENDER_H]), so the edges stay crisp. Float, not half: at 1080p, half can't
 * resolve a pixel. Declares every uniform of [LAVA_SHADER_SRC], so the palette code sets either.
 */
private const val FLAT_SHADER_SRC = """
uniform float2 uInvSize;
uniform float4 uBlobs[12];
uniform float uStretch[12];
uniform half3 uHalo;
uniform half3 uDeep;
uniform half3 uMid;
uniform half3 uHot;
uniform half uBrightness;
uniform half uGlowMode;

half4 main(float2 fragCoord) {
    float2 p = fragCoord * uInvSize.y;
    float field = 0.0;
    float2 grad = float2(0.0);
    float heatSum = 0.0;
    for (int i = 0; i < 12; i++) {
        float4 b = uBlobs[i];
        float s = uStretch[i];
        float2 d = p - b.xy;
        float2 ds = float2(d.x, d.y * s);
        float u = 1.0 - dot(ds, ds) * b.z;
        if (u > 0.0) {
            float u2 = u * u;
            field += u2 * u;
            grad += float2(ds.x, ds.y * s) * (u2 * b.z);
            heatSum += u2 * u * b.w;
        }
    }
    if (field < 0.2) return half4(0.0, 0.0, 0.0, 1.0);
    // The field's slope across one pixel (its real gradient is 6x grad), for a one-pixel edge at 0.40.
    float slope = max(6.0 * length(grad) * uInvSize.y, 1e-5);
    half cover = half(clamp((field - 0.40) / slope + 0.5, 0.0, 1.0));
    half heat = half(clamp(heatSum / field, 0.0, 1.0));
    half3 col = mix(uMid, uHot, smoothstep(0.35, 0.95, heat)) * cover * uBrightness;
    return half4(col, 1.0);
}
"""

/**
 * Thermal buoyancy & viscosity metaball simulation for [LavaLamp].
 * All buffers, shader, paint, and offscreen [RenderNode] are allocated once at construction so
 * steady-state frames perform zero heap allocations.
 */
private class LavaLampSim {
    private val shader = RuntimeShader(LAVA_SHADER_SRC)
    private val paint = Paint().apply { this.shader = this@LavaLampSim.shader }
    private val flatShader = RuntimeShader(FLAT_SHADER_SRC)
    private val flatPaint = Paint().apply { shader = flatShader }
    private val layerPaint = Paint().apply { isFilterBitmap = true }
    private val layerNode = RenderNode("LavaLampLayer").apply {
        setPosition(0, 0, RENDER_W, RENDER_H)
        setUseCompositingLayer(true, layerPaint)
    }

    private var w = 0f
    private var h = 0f
    private var aspect = 16f / 9f
    private var time = Random.nextFloat() * 120f
    private var colorPhase = Random.nextFloat() * CYCLE_PALETTES.size

    // Per-blob physical state in normalized height coordinates (y in 0..1, x in 0..aspect).
    private val bx = FloatArray(MAX_BLOBS)
    private val by = FloatArray(MAX_BLOBS)
    private val vx = FloatArray(MAX_BLOBS)
    private val vy = FloatArray(MAX_BLOBS)
    /** Support radius R of each blob's Wyvill kernel (visible radius at threshold 0.40 is ~0.51 * R). */
    private val supportRadius = FloatArray(MAX_BLOBS)
    private val temp = FloatArray(MAX_BLOBS)
    private val thermalRate = FloatArray(MAX_BLOBS)
    private val lane = IntArray(MAX_BLOBS)
    private val driftPhase = FloatArray(MAX_BLOBS)
    private val driftFreq = FloatArray(MAX_BLOBS)
    private val breathPhase = FloatArray(MAX_BLOBS)
    private val breathFreq = FloatArray(MAX_BLOBS)
    private val stretch = FloatArray(MAX_BLOBS) { 1f }

    // Pre-allocated uniform buffers (zero per-frame allocations).
    private val blobUniforms = FloatArray(MAX_BLOBS * 4)
    private val stretchUniforms = FloatArray(MAX_BLOBS)

    init {
        initBlobs()
        // Pre-warm ~45 seconds of convection so frame 1 already shows rising, merging, and sinking wax.
        repeat(900) { stepPhysics(0.05f, MAX_BLOBS, speedScale = 1f) }
    }

    private fun initBlobs() {
        // Support radii R (visible radius ~0.51 * R, so 0.25 -> ~0.128 screen-height radius = ~25% height diameter).
        // Ordered so Few (6), Medium (9), and Many (12) each have a balanced mix of large, medium,
        // and nimble small satellite blobs across all 3 convection lanes.
        val radii = floatArrayOf(
            0.255f, 0.235f, 0.200f, 0.185f, 0.165f, 0.130f, // 0..5 (Few = 6)
            0.240f, 0.190f, 0.138f,                         // 6..8 (Medium = 9)
            0.220f, 0.175f, 0.125f,                         // 9..11 (Many = 12)
        )
        val lanes = intArrayOf(0, 2, 1, 0, 2, 1, 1, 2, 0, 0, 1, 2)
        for (i in 0 until MAX_BLOBS) {
            supportRadius[i] = radii[i] * (0.94f + Random.nextFloat() * 0.12f)
            lane[i] = lanes[i]
            val laneX = laneCenter(lanes[i], 0f)
            bx[i] = laneX + (Random.nextFloat() - 0.5f) * 0.28f
            by[i] = (0.14f + (i / (MAX_BLOBS - 1f)) * 0.72f + (Random.nextFloat() - 0.5f) * 0.10f).coerceIn(0.14f, 0.88f)
            vx[i] = (Random.nextFloat() - 0.5f) * 0.015f
            vy[i] = (Random.nextFloat() - 0.5f) * 0.02f
            // Stagger starting temperatures so roughly half are rising and half are sinking.
            temp[i] = ((i * 0.37f + Random.nextFloat() * 0.22f) % 1f)
            // Smaller blobs warm and cool a little faster than big heavy ones.
            thermalRate[i] = (0.042f + (0.26f - supportRadius[i]) * 0.28f) * (0.85f + Random.nextFloat() * 0.30f)
            driftPhase[i] = Random.nextFloat() * (2f * PI.toFloat())
            driftFreq[i] = 0.075f + Random.nextFloat() * 0.105f
            breathPhase[i] = Random.nextFloat() * (2f * PI.toFloat())
            breathFreq[i] = 0.22f + Random.nextFloat() * 0.24f
        }
    }

    private fun laneCenter(laneIndex: Int, t: Float): Float {
        // Three loose convection plumes across the 16:9 screen, slowly swaying so nothing burns in.
        val sway = 0.065f * sin(t * 0.068f + laneIndex * 2.1f) + 0.035f * sin(t * 0.041f - laneIndex * 1.3f)
        val frac = when (laneIndex) {
            0 -> 0.23f
            1 -> 0.50f
            else -> 0.77f
        }
        return (frac + sway) * aspect
    }

    fun resize(width: Float, height: Float) {
        if (width <= 0f || height <= 0f || (width == w && height == h)) return
        val newAspect = width / height
        if (w > 0f && abs(newAspect - aspect) > 0.001f) {
            val ratio = newAspect / aspect
            for (i in 0 until MAX_BLOBS) bx[i] *= ratio
        }
        w = width
        h = height
        aspect = newAspect
    }

    fun advance(seconds: Float, o: LavaLampOptions) {
        val dt = min(seconds, 0.05f)
        val speedScale = o.speed.scale()
        if (o.color == LavaColor.CYCLE) {
            colorPhase = (colorPhase + dt / COLOR_CYCLE_SECONDS) % CYCLE_PALETTES.size
        }
        stepPhysics(dt, o.blobs.count, speedScale)
    }

    private fun stepPhysics(dt: Float, activeCount: Int, speedScale: Float) {
        val simDt = dt * speedScale
        time += simDt

        val topLimit = 0.13f
        val bottomLimit = 0.87f
        val sideMargin = 0.16f
        val drag = exp(-1.40f * simDt)

        // 1. Thermal heating/cooling, buoyancy, gentle lane convection, and soft boundaries.
        for (i in 0 until MAX_BLOBS) {
            val bottomHeat = smooth((by[i] - 0.62f) / 0.26f)
            val topCool = smooth((0.38f - by[i]) / 0.26f)
            val nudge = 0.012f * sin(time * 0.11f + driftPhase[i])
            temp[i] = (temp[i] + (bottomHeat * 1.12f - topCool * 1.05f + nudge) * thermalRate[i] * simDt)
                .coerceIn(0.02f, 0.98f)

            val buoyancy = -(temp[i] - 0.50f) * 0.155f

            val targetX = laneCenter(lane[i], time) + 0.21f * sin(time * driftFreq[i] + driftPhase[i])
            val lanePull = (targetX - bx[i]) * 0.075f
            val wanderX = 0.020f * cos(time * (driftFreq[i] * 1.63f) - driftPhase[i] + by[i] * 3.0f)

            var ax = lanePull + wanderX
            var ay = buoyancy

            val visR = supportRadius[i] * 0.52f
            val minX = max(sideMargin, visR * 1.3f)
            val maxX = aspect - minX
            if (bx[i] < minX) ax += (minX - bx[i]) * 0.95f
            if (bx[i] > maxX) ax -= (bx[i] - maxX) * 0.95f
            if (by[i] < topLimit) ay += (topLimit - by[i]) * 1.45f
            if (by[i] > bottomLimit) ay -= (by[i] - bottomLimit) * 1.45f

            vx[i] = (vx[i] + ax * simDt) * drag
            vy[i] = (vy[i] + ay * simDt) * drag
        }

        // 2. Pairwise viscous surface tension & soft core pressure: encourages necks & merges,
        //    then gently separates merged blobs so they never clump permanently.
        val n = activeCount.coerceIn(1, MAX_BLOBS)
        for (i in 0 until n) {
            for (j in i + 1 until n) {
                val dx = bx[j] - bx[i]
                val dy = by[j] - by[i]
                val d = hypot(dx, dy)
                val sumVisR = (supportRadius[i] + supportRadius[j]) * 0.52f
                if (d < 0.0005f || d > sumVisR * 2.2f) continue

                val nx = dx / d
                val ny = dy / d
                val coreDist = sumVisR * 0.85f
                val mergeDist = sumVisR * 1.65f

                if (d < coreDist) {
                    val push = (coreDist - d) / coreDist * 0.095f * simDt
                    vx[i] -= nx * push
                    vy[i] -= ny * push
                    vx[j] += nx * push
                    vy[j] += ny * push

                    val sep = if (temp[i] >= temp[j]) 1f else -1f
                    temp[i] = (temp[i] + sep * 0.022f * simDt).coerceIn(0.02f, 0.98f)
                    temp[j] = (temp[j] - sep * 0.022f * simDt).coerceIn(0.02f, 0.98f)
                } else if (d < mergeDist) {
                    val mid = 1f - abs((d - coreDist) / (mergeDist - coreDist) * 2f - 1f)
                    val pull = mid * 0.014f * simDt
                    vx[i] += nx * pull
                    vy[i] += ny * pull
                    vx[j] -= nx * pull
                    vy[j] -= ny * pull
                }
            }
        }

        // 3. Integrate positions and update smooth vertical squash/stretch.
        val maxSpeed = 0.088f
        for (i in 0 until MAX_BLOBS) {
            val spd = hypot(vx[i], vy[i])
            if (spd > maxSpeed) {
                val k = maxSpeed / spd
                vx[i] *= k
                vy[i] *= k
            }
            bx[i] = (bx[i] + vx[i] * simDt).coerceIn(0.08f, aspect - 0.08f)
            by[i] = (by[i] + vy[i] * simDt).coerceIn(0.08f, 0.92f)

            val edgeFlat = smooth((by[i] - 0.72f) / 0.16f) + smooth((0.28f - by[i]) / 0.16f)
            val motionStretch = (abs(vy[i]) / 0.052f).coerceIn(0f, 1f)
            val wobble = 0.035f * sin(time * breathFreq[i] + breathPhase[i])
            val targetStretch = (1.0f + 0.19f * edgeFlat - 0.14f * motionStretch + wobble).coerceIn(0.83f, 1.24f)
            stretch[i] += (targetStretch - stretch[i]) * min(1f, simDt * 2.5f)
        }
    }

    fun draw(canvas: NativeCanvas, o: LavaLampOptions) {
        if (w <= 0f || h <= 0f) return

        val count = o.blobs.count.coerceIn(1, MAX_BLOBS)
        val glowMode = if (o.style == LavaStyle.GLOW) 1f else 0f

        // Compute tight bounding box in normalized height coordinates so untouched black borders skip shading.
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY

        for (i in 0 until MAX_BLOBS) {
            val u = i * 4
            if (i < count) {
                val breath = 1f + 0.045f * sin(time * breathFreq[i] + breathPhase[i])
                val r = supportRadius[i] * breath
                blobUniforms[u] = bx[i]
                blobUniforms[u + 1] = by[i]
                // Store 1 / R^2 so the shader needs zero divisions in the blob loop.
                blobUniforms[u + 2] = 1f / (r * r)
                blobUniforms[u + 3] = temp[i]
                stretchUniforms[i] = stretch[i]

                val padY = r / stretch[i]
                if (bx[i] - r < minX) minX = bx[i] - r
                if (bx[i] + r > maxX) maxX = bx[i] + r
                if (by[i] - padY < minY) minY = by[i] - padY
                if (by[i] + padY > maxY) maxY = by[i] + padY
            } else {
                blobUniforms[u] = -10f
                blobUniforms[u + 1] = -10f
                // Huge invR2 guarantees u = 1 - d^2 * invR2 < 0 everywhere on screen.
                blobUniforms[u + 2] = 1e6f
                blobUniforms[u + 3] = 0f
                stretchUniforms[i] = 1f
            }
        }

        val flat = o.style == LavaStyle.FLAT
        val shader = if (flat) flatShader else shader

        // Resolve palette (fixed or smoothly interpolated across all palettes in Cycle mode).
        if (o.color == LavaColor.CYCLE) {
            val idxA = colorPhase.toInt() % CYCLE_PALETTES.size
            val idxB = (idxA + 1) % CYCLE_PALETTES.size
            val frac = smooth(colorPhase - idxA)
            val a = CYCLE_PALETTES[idxA]
            val b = CYCLE_PALETTES[idxB]
            shader.setFloatUniform("uHalo", lerp(a.haloR, b.haloR, frac), lerp(a.haloG, b.haloG, frac), lerp(a.haloB, b.haloB, frac))
            shader.setFloatUniform("uDeep", lerp(a.deepR, b.deepR, frac), lerp(a.deepG, b.deepG, frac), lerp(a.deepB, b.deepB, frac))
            shader.setFloatUniform("uMid", lerp(a.midR, b.midR, frac), lerp(a.midG, b.midG, frac), lerp(a.midB, b.midB, frac))
            shader.setFloatUniform("uHot", lerp(a.hotR, b.hotR, frac), lerp(a.hotG, b.hotG, frac), lerp(a.hotB, b.hotB, frac))
        } else {
            val p = o.color.fixedPalette()
            shader.setFloatUniform("uHalo", p.haloR, p.haloG, p.haloB)
            shader.setFloatUniform("uDeep", p.deepR, p.deepG, p.deepB)
            shader.setFloatUniform("uMid", p.midR, p.midG, p.midB)
            shader.setFloatUniform("uHot", p.hotR, p.hotG, p.hotB)
        }

        shader.setFloatUniform("uBlobs", blobUniforms)
        shader.setFloatUniform("uStretch", stretchUniforms)
        shader.setFloatUniform("uBrightness", o.brightness)
        shader.setFloatUniform("uGlowMode", glowMode)

        if (canvas.isHardwareAccelerated) {
            // Render shader into the reduced-resolution GPU compositing layer, then upscale smoothly to 1080p.
            val renderH = if (flat) FLAT_RENDER_H else RENDER_H
            val renderW = max(1, (renderH * aspect).toInt()).coerceAtMost(if (flat) 2048 else 1024)
            layerNode.setPosition(0, 0, renderW, renderH)
            shader.setFloatUniform("uInvSize", 1f / renderW, 1f / renderH)

            val left = (minX * renderH).coerceIn(0f, renderW.toFloat())
            val top = (minY * renderH).coerceIn(0f, renderH.toFloat())
            val right = (maxX * renderH).coerceIn(0f, renderW.toFloat())
            val bottom = (maxY * renderH).coerceIn(0f, renderH.toFloat())

            val rec = layerNode.beginRecording(renderW, renderH)
            rec.drawColor(android.graphics.Color.BLACK)
            if (right > left && bottom > top) {
                rec.drawRect(left, top, right, bottom, if (flat) flatPaint else paint)
            }
            layerNode.endRecording()

            canvas.save()
            canvas.scale(w / renderW, h / renderH)
            canvas.drawRenderNode(layerNode)
            canvas.restore()
        } else {
            shader.setFloatUniform("uInvSize", 1f / w, 1f / h)
            val left = (minX * h).coerceIn(0f, w)
            val top = (minY * h).coerceIn(0f, h)
            val right = (maxX * h).coerceIn(0f, w)
            val bottom = (maxY * h).coerceIn(0f, h)
            if (right > left && bottom > top) {
                canvas.drawRect(left, top, right, bottom, if (flat) flatPaint else paint)
            }
        }
    }
}

private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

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
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * DeckTV's Harmonograph screen saver: a glowing pen slowly traces damped pendulum harmonographs
 * and spirograph rosettes on pure OLED black, lets each finished figure float and breathe, then
 * gently fades it out as the next one begins. Rendered as batched additive vertex strips with
 * zero steady-state allocations so it stays locked at 60 fps on low-power TV GPUs.
 */
@Composable
fun Harmonograph(o: HarmonographOptions, modifier: Modifier = Modifier) {
    val sim = remember { HarmonographSim() }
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

private const val MAX_POINTS = 1800
private const val LANES = 5
private const val NIB_TEX = 48
private const val TWO_PI = (2.0 * PI).toFloat()

/** Cross-section offsets (in pixels at 1080p) and alpha/white weights for the glowing ink filament. */
private val LANE_OFF = floatArrayOf(-6.4f, -1.7f, 0.0f, 1.7f, 6.4f)
private val LANE_ALPHA = floatArrayOf(0.00f, 0.42f, 0.96f, 0.42f, 0.00f)
private val LANE_WHITE = floatArrayOf(0.00f, 0.12f, 0.58f, 0.12f, 0.00f)

/** Drawing pace multiplier for each [HarmonographSpeed]. */
private fun HarmonographSpeed.rate(): Float = when (this) {
    HarmonographSpeed.SLOW -> 0.62f
    HarmonographSpeed.MEDIUM -> 1.00f
    HarmonographSpeed.FAST -> 1.55f
}

/**
 * Soft glowing pen-nib texture: incandescent pinpoint core surrounded by a wide Gaussian aura
 * that drops cleanly to zero at all borders.
 */
private val NIB_SHADER: BitmapShader by lazy {
    val pixels = IntArray(NIB_TEX * NIB_TEX)
    val c = (NIB_TEX - 1) * 0.5f
    for (y in 0 until NIB_TEX) for (x in 0 until NIB_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val v = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            val core = exp(-r2 * 10f)
            val halo = 0.58f * exp(-r2 * 2.4f)
            min(1f, (core + halo) * edge)
        }
        pixels[y * NIB_TEX + x] = ((v * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, NIB_TEX, NIB_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Shared triangle indices for any [LANES]-wide strip up to [MAX_POINTS] long. */
private val STRIP_INDICES: ShortArray by lazy {
    val out = ShortArray((MAX_POINTS - 1) * (LANES - 1) * 6)
    var o = 0
    for (r in 0 until MAX_POINTS - 1) {
        for (c in 0 until LANES - 1) {
            val a = r * LANES + c
            val b = a + LANES
            out[o++] = a.toShort()
            out[o++] = (a + 1).toShort()
            out[o++] = b.toShort()
            out[o++] = (a + 1).toShort()
            out[o++] = (b + 1).toShort()
            out[o++] = b.toShort()
        }
    }
    out
}

/** Single-quad UV coordinates and indices for drawing the glowing pen nib. */
private val NIB_TEXS = floatArrayOf(0f, 0f, NIB_TEX.toFloat(), 0f, NIB_TEX.toFloat(), NIB_TEX.toFloat(), 0f, NIB_TEX.toFloat())
private val NIB_INDICES = shortArrayOf(0, 1, 2, 0, 2, 3)

/** Curated 4-pendulum frequency tuples (f1, f2, f3, f4) that weave rich, balanced envelopes. */
private val PENDULUM_RATIOS = arrayOf(
    intArrayOf(2, 3, 2, 3),
    intArrayOf(3, 2, 4, 3),
    intArrayOf(2, 5, 3, 2),
    intArrayOf(1, 3, 2, 1),
    intArrayOf(3, 4, 5, 3),
    intArrayOf(2, 3, 4, 2),
    intArrayOf(1, 2, 3, 4),
    intArrayOf(4, 3, 2, 5),
    intArrayOf(2, 2, 3, 3),
    intArrayOf(3, 5, 2, 3),
    intArrayOf(1, 4, 3, 2),
    intArrayOf(3, 1, 2, 5),
)

/** Curated coprime gear ratios (P, Q) for spirograph rosettes. */
private val SPIRO_RATIOS = arrayOf(
    intArrayOf(5, 2),
    intArrayOf(7, 2),
    intArrayOf(7, 3),
    intArrayOf(8, 3),
    intArrayOf(9, 2),
    intArrayOf(9, 4),
    intArrayOf(11, 3),
    intArrayOf(11, 4),
    intArrayOf(11, 5),
    intArrayOf(12, 5),
    intArrayOf(13, 4),
    intArrayOf(13, 5),
)

/** Parameters defining one parametric pen curve (either a 4-pendulum harmonograph or a spirograph). */
private class CurveParams {
    var spiro = false

    // Pendulum parameters: x(u) = a1*sin(f1*u+p1)*e^(-d1*u) + a2*sin(f2*u+p2)*e^(-d2*u), same for y.
    var a1 = 0.5f; var f1 = 2f; var p1 = 0f; var d1 = 0.005f
    var a2 = 0.5f; var f2 = 3f; var p2 = 0f; var d2 = 0.005f
    var a3 = 0.5f; var f3 = 2f; var p3 = 0f; var d3 = 0.005f
    var a4 = 0.5f; var f4 = 3f; var p4 = 0f; var d4 = 0.005f

    // Spirograph parameters: hypotrochoid or epitrochoid with gentle precession and damping.
    var epi = false
    var k = 0.4f
    var l = 0.8f
    var invScale = 1f
    var precession = 0.005f
    var spiroDamp = 0.003f
    var phase0 = 0f

    // Normalized curve domain and pacing.
    var uMax = 65f
    var uSpeed = 2.6f

    /** Evaluates normalized position in roughly [-1, 1] × [-1, 1] at parameter [u]. */
    fun evalX(u: Float): Float = if (!spiro) {
        a1 * sin(f1 * u + p1) * exp(-d1 * u) + a2 * sin(f2 * u + p2) * exp(-d2 * u)
    } else {
        val t = u + phase0
        val damp = exp(-spiroDamp * u)
        val inner = if (epi) ((1f + k) / k + precession) * t else ((1f - k) / k + precession) * t
        val raw = if (epi) {
            (1f + k) * cos(t) - l * k * cos(inner)
        } else {
            (1f - k) * cos(t) + l * k * cos(inner)
        }
        raw * invScale * damp
    }

    fun evalY(u: Float): Float = if (!spiro) {
        a3 * sin(f3 * u + p3) * exp(-d3 * u) + a4 * sin(f4 * u + p4) * exp(-d4 * u)
    } else {
        val t = u + phase0
        val damp = exp(-spiroDamp * u)
        val inner = if (epi) ((1f + k) / k + precession) * t else ((1f - k) / k + precession) * t
        val raw = if (epi) {
            (1f + k) * sin(t) - l * k * sin(inner)
        } else {
            (1f - k) * sin(t) - l * k * sin(inner)
        }
        raw * invScale * damp
    }

    fun randomizePendulum(ratioIndex: Int) {
        spiro = false
        val r = PENDULUM_RATIOS[ratioIndex % PENDULUM_RATIOS.size]
        val detuneA = (if (Random.nextBoolean()) 1f else -1f) * (0.008f + Random.nextFloat() * 0.014f)
        val detuneB = (if (Random.nextBoolean()) 1f else -1f) * (0.006f + Random.nextFloat() * 0.014f)
        f1 = r[0].toFloat() + detuneA
        f2 = r[1].toFloat() + (Random.nextFloat() - 0.5f) * 0.012f
        f3 = r[2].toFloat() + detuneB
        f4 = r[3].toFloat() + (Random.nextFloat() - 0.5f) * 0.012f

        a1 = 0.44f + Random.nextFloat() * 0.24f
        a2 = 1f - a1
        a3 = 0.44f + Random.nextFloat() * 0.24f
        a4 = 1f - a3

        p1 = Random.nextFloat() * TWO_PI
        p2 = Random.nextFloat() * TWO_PI
        // Keep primary X/Y phases separated so the envelope stays open and three-dimensional.
        p3 = p1 + 0.55f + Random.nextFloat() * (PI.toFloat() - 1.1f)
        p4 = Random.nextFloat() * TWO_PI

        val baseDamp = 0.0042f + Random.nextFloat() * 0.0042f
        d1 = baseDamp * (0.85f + Random.nextFloat() * 0.3f)
        d2 = baseDamp * (0.85f + Random.nextFloat() * 0.3f)
        d3 = baseDamp * (0.85f + Random.nextFloat() * 0.3f)
        d4 = baseDamp * (0.85f + Random.nextFloat() * 0.3f)

        val avgF = (r[0] + r[1] + r[2] + r[3]) * 0.25f
        uMax = (68f / avgF.pow(0.45f)).coerceIn(42f, 78f)
        uSpeed = uMax / 24f
    }

    fun randomizeSpirograph(ratioIndex: Int) {
        spiro = true
        val r = SPIRO_RATIOS[ratioIndex % SPIRO_RATIOS.size]
        val p = r[0].toFloat()
        val q = r[1].toFloat()
        epi = Random.nextFloat() < 0.35f
        k = q / p
        l = if (epi) 0.55f + Random.nextFloat() * 0.65f else 0.52f + Random.nextFloat() * 0.44f
        val maxR = if (epi) (1f + k + l * k) else (abs(1f - k) + l * k)
        invScale = 1f / maxR.coerceAtLeast(0.2f)
        precession = (if (Random.nextBoolean()) 1f else -1f) * (0.004f + Random.nextFloat() * 0.007f)
        spiroDamp = 0.0022f + Random.nextFloat() * 0.0032f
        phase0 = Random.nextFloat() * TWO_PI

        // Trace ~2.2–2.8 full rosette revolutions so precession weaves layered petals.
        val oneCycle = TWO_PI * q
        uMax = (oneCycle * (1.8f + Random.nextFloat() * 0.8f)).coerceIn(38f, 92f)
        uSpeed = uMax / 24f
    }

    /** Configures a harmonious partner curve for [HarmonographStyle.DUAL] based on [primary]. */
    fun partnerOf(primary: CurveParams) {
        spiro = primary.spiro
        if (!spiro) {
            a1 = primary.a2; a2 = primary.a1
            a3 = primary.a4; a4 = primary.a3
            f1 = primary.f3; f2 = primary.f4
            f3 = primary.f1; f4 = primary.f2
            p1 = primary.p1 + PI.toFloat() * 0.5f
            p2 = primary.p2 + PI.toFloat() * 0.35f
            p3 = primary.p3 + PI.toFloat() * 0.5f
            p4 = primary.p4 + PI.toFloat() * 0.75f
            d1 = primary.d1; d2 = primary.d2; d3 = primary.d3; d4 = primary.d4
            uMax = primary.uMax
            uSpeed = primary.uSpeed
        } else {
            epi = !primary.epi
            k = primary.k
            l = (primary.l * 0.86f).coerceIn(0.45f, 1.05f)
            val maxR = if (epi) (1f + k + l * k) else (abs(1f - k) + l * k)
            invScale = 0.84f / maxR.coerceAtLeast(0.2f)
            precession = -primary.precession
            spiroDamp = primary.spiroDamp
            phase0 = primary.phase0 + PI.toFloat() * 0.5f
            uMax = primary.uMax
            uSpeed = primary.uSpeed
        }
    }
}

/**
 * One pen's recorded trail and pre-allocated vertex strip buffers. All arrays are created once
 * for [MAX_POINTS] so steady-state drawing allocates nothing.
 */
private class PenTrail {
    val params = CurveParams()

    // Normalized curve samples in [-1, 1] space and their unit normals.
    val px = FloatArray(MAX_POINTS)
    val py = FloatArray(MAX_POINTS)
    val nx = FloatArray(MAX_POINTS)
    val ny = FloatArray(MAX_POINTS)
    val prog = FloatArray(MAX_POINTS)

    // Pre-allocated 5-lane strip geometry and colors in local pixel space (centered at 0,0).
    val verts = FloatArray(MAX_POINTS * LANES * 2)
    val colors = IntArray(MAX_POINTS * LANES)
    val nibVerts = FloatArray(8)
    val nibColors = IntArray(4)

    var count = 0
    var u = 0f
    var active = false
    var finished = false
    var headX = 0f
    var headY = 0f
    private var lastScaledRx = 0f
    private var lastScaledRy = 0f
    private var lastScale = 0f

    fun reset(enabled: Boolean) {
        active = enabled
        count = 0
        u = 0f
        finished = !enabled
        headX = 0f
        headY = 0f
        lastScaledRx = 0f
        lastScaledRy = 0f
        lastScale = 0f
        if (enabled) {
            val x0 = params.evalX(0f)
            val y0 = params.evalY(0f)
            px[0] = x0
            py[0] = y0
            nx[0] = 0f
            ny[0] = 1f
            prog[0] = 0f
            headX = x0
            headY = y0
            count = 1
        }
    }

    /** Advances the pen along its curve by [dt] seconds at [speedRate], emitting smooth vertices. */
    fun advance(dt: Float, speedRate: Float, rx: Float, ry: Float, scale: Float) {
        if (!active || finished) return
        val duTotal = dt * params.uSpeed * speedRate
        if (duTotal <= 0f) return

        // Sub-step finely so even fast segments or tight spirograph cusps stay silky smooth.
        val subSteps = max(1, (duTotal / 0.014f).toInt().coerceAtMost(32))
        val du = duTotal / subSteps
        val minDist = 6.2f * scale
        val maxDuGap = 0.055f
        var uSinceEmit = 0f

        for (s in 0 until subSteps) {
            u += du
            uSinceEmit += du
            if (u >= params.uMax || count >= MAX_POINTS - 1) {
                val uEnd = min(u, params.uMax)
                emitPoint(params.evalX(uEnd), params.evalY(uEnd), (uEnd / params.uMax).coerceIn(0f, 1f), rx, ry, scale)
                finished = true
                return
            }
            val nxVal = params.evalX(u)
            val nyVal = params.evalY(u)
            headX = nxVal
            headY = nyVal

            val dx = (nxVal - px[count - 1]) * rx
            val dy = (nyVal - py[count - 1]) * ry
            val dist = hypot(dx, dy)
            if (dist >= minDist || (uSinceEmit >= maxDuGap && dist >= 1.5f * scale)) {
                emitPoint(nxVal, nyVal, (u / params.uMax).coerceIn(0f, 1f), rx, ry, scale)
                uSinceEmit = 0f
            }
        }
    }

    private fun emitPoint(x: Float, y: Float, progress: Float, rx: Float, ry: Float, scale: Float) {
        if (count >= MAX_POINTS) return
        val idx = count
        px[idx] = x
        py[idx] = y
        prog[idx] = progress

        // Tangent from previous point to this point (in pixel space so aspect ratio doesn't skew width).
        val tx = (x - px[idx - 1]) * rx
        val ty = (y - py[idx - 1]) * ry
        val len = hypot(tx, ty).coerceAtLeast(1e-4f)
        val curNx = -ty / len
        val curNy = tx / len
        nx[idx] = curNx
        ny[idx] = curNy

        // Smooth the previous vertex's normal using its neighbors (idx - 2 -> idx).
        if (idx >= 2) {
            val stx = (x - px[idx - 2]) * rx
            val sty = (y - py[idx - 2]) * ry
            val slen = hypot(stx, sty).coerceAtLeast(1e-4f)
            nx[idx - 1] = -sty / slen
            ny[idx - 1] = stx / slen
            writeVertexRow(idx - 1, rx, ry, scale)
        } else {
            nx[0] = curNx
            ny[0] = curNy
            writeVertexRow(0, rx, ry, scale)
        }
        writeVertexRow(idx, rx, ry, scale)
        headX = x
        headY = y
        count++
    }

    private fun writeVertexRow(idx: Int, rx: Float, ry: Float, scale: Float) {
        val cx = px[idx] * rx
        val cy = py[idx] * ry
        val enx = nx[idx]
        val eny = ny[idx]
        val rowBase = idx * LANES * 2
        for (c in 0 until LANES) {
            val off = LANE_OFF[c] * scale
            val v = rowBase + c * 2
            verts[v] = cx + enx * off
            verts[v + 1] = cy + eny * off
        }
    }

    /** Rebuilds all vertex positions if screen dimensions changed. */
    fun ensureGeometry(rx: Float, ry: Float, scale: Float) {
        if (rx == lastScaledRx && ry == lastScaledRy && scale == lastScale) return
        lastScaledRx = rx
        lastScaledRy = ry
        lastScale = scale
        for (i in 0 until count) writeVertexRow(i, rx, ry, scale)
    }

    /** Draws this pen's glowing filament strip and its active glowing nib. */
    fun draw(
        canvas: NativeCanvas,
        stripPaint: Paint,
        nibPaint: Paint,
        rx: Float,
        ry: Float,
        scale: Float,
        colorMode: HarmonographColor,
        baseHue: Float,
        hueSpan: Float,
        hueOffset: Float,
        secondary: Boolean,
        slotAlpha: Float,
        nibAlpha: Float,
        brightness: Float,
    ) {
        if (!active || count < 2 || slotAlpha <= 0.002f) return
        ensureGeometry(rx, ry, scale)

        val n = count
        val tailHotLen = 58f
        val effectiveAlpha = slotAlpha * brightness * 0.78f

        for (i in 0 until n) {
            val p = prog[i]
            // Gentle taper at the very first few points so the curve begins smoothly.
            val startFade = if (i < 10) smooth(i / 10f) else 1f
            // Freshly drawn segments right behind the pen nib glow brighter and hotter.
            val distFromHead = (n - 1 - i).toFloat()
            val hot = if (nibAlpha > 0.01f && distFromHead < tailHotLen) {
                (1f - distFromHead / tailHotLen).let { it * it } * nibAlpha
            } else {
                0f
            }

            val rgb = sampleColor(colorMode, baseHue + hueOffset, hueSpan, p, secondary)
            val pointAlpha = startFade * effectiveAlpha * (1f + 0.65f * hot)
            val rowBase = i * LANES
            for (c in 0 until LANES) {
                val a = (LANE_ALPHA[c] * pointAlpha).coerceIn(0f, 1f)
                val w = (LANE_WHITE[c] + hot * 0.48f).coerceIn(0f, 1f)
                colors[rowBase + c] = tintRgb(rgb, w, a)
            }
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            n * LANES * 2, verts, 0,
            null, 0,
            colors, 0,
            STRIP_INDICES, 0, (n - 1) * (LANES - 1) * 6,
            stripPaint,
        )

        // Glowing pen nib at the active tip while drawing (fades out gently during hold).
        val nibStrength = nibAlpha * slotAlpha * brightness
        if (nibStrength > 0.01f) {
            val tipX = headX * rx
            val tipY = headY * ry
            val r = 44f * scale
            nibVerts[0] = tipX - r; nibVerts[1] = tipY - r
            nibVerts[2] = tipX + r; nibVerts[3] = tipY - r
            nibVerts[4] = tipX + r; nibVerts[5] = tipY + r
            nibVerts[6] = tipX - r; nibVerts[7] = tipY + r

            val tipRgb = sampleColor(colorMode, baseHue + hueOffset, hueSpan, prog[n - 1], secondary)
            val nibArgb = tintRgb(tipRgb, 0.85f, nibStrength.coerceIn(0f, 1f))
            nibColors[0] = nibArgb; nibColors[1] = nibArgb
            nibColors[2] = nibArgb; nibColors[3] = nibArgb

            canvas.drawVertices(
                NativeCanvas.VertexMode.TRIANGLES,
                8, nibVerts, 0,
                NIB_TEXS, 0,
                nibColors, 0,
                NIB_INDICES, 0, 6,
                nibPaint,
            )
        }
    }
}

private enum class SlotPhase { IDLE, DRAWING, HOLDING, FADING }

/**
 * One complete harmonograph figure (1 pen for Pendulum/Spirograph, 2 pens for Dual) with its
 * lifecycle (draw → hold → fade), slow anti-burn-in drift, and gentle rotation.
 */
private class FigureSlot {
    val penA = PenTrail()
    val penB = PenTrail()

    var phase = SlotPhase.IDLE
    var phaseTime = 0f
    var age = 0f

    var baseHue = 0f
    var hueSpan = 70f
    var dualHueOffset = 140f

    // Gentle center offset (in screen fractions) and slow continuous drift/rotation.
    var offsetX = 0f
    var offsetY = 0f
    var baseAngleDeg = 0f
    var rotSpeedDeg = 1.0f
    var driftFreqX = 0.09f
    var driftFreqY = 0.07f
    var driftPhase = 0f

    var holdDuration = 4.2f
    var fadeDuration = 3.6f
    var triggeredNext = false

    fun start(style: HarmonographStyle, ratioIndex: Int, prevHue: Float, prewarm: Boolean, rx: Float, ry: Float, scale: Float) {
        phase = SlotPhase.DRAWING
        phaseTime = 0f
        age = 0f
        triggeredNext = false

        // Pick a fresh hue well-separated from the previous figure so consecutive artworks feel distinct.
        baseHue = (prevHue + 95f + Random.nextFloat() * 140f) % 360f
        hueSpan = 55f + Random.nextFloat() * 65f
        dualHueOffset = if (Random.nextBoolean()) 125f + Random.nextFloat() * 55f else -(125f + Random.nextFloat() * 55f)

        offsetX = (Random.nextFloat() * 2f - 1f) * 0.12f
        offsetY = (Random.nextFloat() * 2f - 1f) * 0.035f
        baseAngleDeg = Random.nextFloat() * 360f
        rotSpeedDeg = (if (Random.nextBoolean()) 1f else -1f) * (0.75f + Random.nextFloat() * 0.75f)
        driftFreqX = 0.07f + Random.nextFloat() * 0.05f
        driftFreqY = 0.06f + Random.nextFloat() * 0.05f
        driftPhase = Random.nextFloat() * TWO_PI

        holdDuration = 3.8f + Random.nextFloat() * 1.4f
        fadeDuration = 3.4f + Random.nextFloat() * 0.8f

        when (style) {
            HarmonographStyle.PENDULUM -> {
                penA.params.randomizePendulum(ratioIndex)
                penA.reset(enabled = true)
                penB.reset(enabled = false)
            }
            HarmonographStyle.SPIROGRAPH -> {
                penA.params.randomizeSpirograph(ratioIndex)
                penA.reset(enabled = true)
                penB.reset(enabled = false)
            }
            HarmonographStyle.DUAL -> {
                if (ratioIndex % 2 == 0) {
                    penA.params.randomizePendulum(ratioIndex)
                } else {
                    penA.params.randomizeSpirograph(ratioIndex)
                }
                penB.params.partnerOf(penA.params)
                penA.reset(enabled = true)
                penB.reset(enabled = true)
            }
        }

        // On initial launch or style switch, trace the opening ~30% so frame 1 is immediately rich.
        if (prewarm && rx > 0f && ry > 0f) {
            repeat(42) {
                penA.advance(0.16f, 1.0f, rx, ry, scale)
                penB.advance(0.16f, 1.0f, rx, ry, scale)
            }
        }
    }

    /** Returns true once when this slot enters the overlap window and wants the next figure to start. */
    fun advance(dt: Float, speedRate: Float, rx: Float, ry: Float, scale: Float): Boolean {
        if (phase == SlotPhase.IDLE) return false
        age += dt
        phaseTime += dt

        return when (phase) {
            SlotPhase.DRAWING -> {
                penA.advance(dt, speedRate, rx, ry, scale)
                penB.advance(dt, speedRate, rx, ry, scale)
                if (penA.finished && penB.finished) {
                    phase = SlotPhase.HOLDING
                    phaseTime = 0f
                }
                false
            }
            SlotPhase.HOLDING -> {
                val hold = holdDuration / speedRate.pow(0.4f)
                if (phaseTime >= hold) {
                    phase = SlotPhase.FADING
                    phaseTime = 0f
                }
                false
            }
            SlotPhase.FADING -> {
                val fade = fadeDuration / speedRate.pow(0.3f)
                var shouldTriggerNext = false
                if (!triggeredNext && phaseTime >= fade * 0.52f) {
                    triggeredNext = true
                    shouldTriggerNext = true
                }
                if (phaseTime >= fade) {
                    phase = SlotPhase.IDLE
                }
                shouldTriggerNext
            }
            SlotPhase.IDLE -> false
        }
    }

    fun draw(
        canvas: NativeCanvas,
        stripPaint: Paint,
        nibPaint: Paint,
        w: Float,
        h: Float,
        rx: Float,
        ry: Float,
        scale: Float,
        o: HarmonographOptions,
    ) {
        if (phase == SlotPhase.IDLE) return

        val speedRate = o.speed.rate()
        val slotAlpha = when (phase) {
            SlotPhase.DRAWING -> smooth(age / 0.6f)
            SlotPhase.HOLDING -> 1f
            SlotPhase.FADING -> {
                val fade = fadeDuration / speedRate.pow(0.3f)
                1f - smooth(phaseTime / fade)
            }
            SlotPhase.IDLE -> 0f
        }
        if (slotAlpha <= 0.002f) return

        val nibAlpha = when (phase) {
            SlotPhase.DRAWING -> 1f
            SlotPhase.HOLDING -> 1f - smooth(phaseTime / 1.1f)
            SlotPhase.FADING, SlotPhase.IDLE -> 0f
        }

        val cx = w * 0.5f + offsetX * w + sin(age * driftFreqX + driftPhase) * 20f * scale
        val cy = h * 0.5f + offsetY * h + cos(age * driftFreqY + driftPhase * 1.3f) * 14f * scale
        val angle = baseAngleDeg + age * rotSpeedDeg

        canvas.save()
        canvas.translate(cx, cy)
        canvas.rotate(angle)
        penA.draw(
            canvas, stripPaint, nibPaint, rx, ry, scale,
            o.color, baseHue, hueSpan, 0f, secondary = false, slotAlpha, nibAlpha, o.brightness,
        )
        penB.draw(
            canvas, stripPaint, nibPaint, rx, ry, scale,
            o.color, baseHue, hueSpan, dualHueOffset, secondary = true, slotAlpha, nibAlpha, o.brightness,
        )
        canvas.restore()
    }
}

/**
 * Manages two alternating [FigureSlot]s so each outgoing harmonograph dissolves smoothly as the
 * next one begins drawing.
 */
private class HarmonographSim {
    private val stripPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isAntiAlias = false
    }
    private val nibPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = NIB_SHADER
    }

    private val slots = arrayOf(FigureSlot(), FigureSlot())
    private var activeSlot = 0
    private var ratioCounter = Random.nextInt(100)
    private var lastHue = Random.nextFloat() * 360f
    private var lastStyle: HarmonographStyle? = null

    private var w = 0f
    private var h = 0f
    private var rx = 0f
    private var ry = 0f

    fun resize(width: Float, height: Float) {
        if (width == w && height == h) return
        w = width
        h = height
        val r = min(w * 0.36f, h * 0.41f)
        rx = r
        ry = r
    }

    fun advance(seconds: Float, o: HarmonographOptions) {
        if (w <= 0f || h <= 0f) return
        val dt = min(seconds, 0.05f)
        val scale = h / 1080f

        // First launch or style change: start a fresh prewarmed figure immediately.
        if (lastStyle != o.style) {
            lastStyle = o.style
            slots[0].phase = SlotPhase.IDLE
            slots[1].phase = SlotPhase.IDLE
            activeSlot = 0
            startSlot(0, o.style, prewarm = true, rx = rx, ry = ry, scale = scale)
        }

        val speedRate = o.speed.rate()
        var startNext = false
        for (i in 0..1) {
            if (slots[i].advance(dt, speedRate, rx, ry, scale)) {
                startNext = true
            }
        }
        if (startNext) {
            activeSlot = 1 - activeSlot
            startSlot(activeSlot, o.style, prewarm = false, rx = rx, ry = ry, scale = scale)
        }
        // Fallback if both slots ever went idle.
        if (slots[0].phase == SlotPhase.IDLE && slots[1].phase == SlotPhase.IDLE) {
            activeSlot = 0
            startSlot(0, o.style, prewarm = false, rx = rx, ry = ry, scale = scale)
        }
    }

    private fun startSlot(index: Int, style: HarmonographStyle, prewarm: Boolean, rx: Float, ry: Float, scale: Float) {
        val slot = slots[index]
        slot.start(style, ratioCounter++, lastHue, prewarm, rx, ry, scale)
        lastHue = slot.baseHue
    }

    fun draw(canvas: NativeCanvas, o: HarmonographOptions) {
        if (w <= 0f || h <= 0f) return
        val scale = h / 1080f
        for (i in 0..1) {
            slots[i].draw(canvas, stripPaint, nibPaint, w, h, rx, ry, scale, o)
        }
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Maps a curve progress [t] (0..1) to an RGB color in [mode] without allocating. */
private fun sampleColor(mode: HarmonographColor, baseHue: Float, span: Float, t: Float, secondary: Boolean): Int = when (mode) {
    HarmonographColor.SPECTRUM -> hsvRgb((baseHue + span * t) % 360f, 0.78f, 1.0f)
    HarmonographColor.GOLD -> if (!secondary) lerpRgb(0xFFD670, 0xE87A24, t) else lerpRgb(0xFFF0C2, 0xC85A32, t)
    HarmonographColor.NEON -> {
        val h = (182f + 132f * t + (baseHue * 0.15f)) % 360f
        hsvRgb(h, 0.88f, 1.0f)
    }
    HarmonographColor.EMBER -> if (!secondary) lerpRgb(0xFF4522, 0xFFAE42, t) else lerpRgb(0xFF6B8A, 0xE63917, t)
    HarmonographColor.ICE -> if (!secondary) lerpRgb(0x3B82F6, 0x7CE8FF, t) else lerpRgb(0x9BA8FF, 0xDDF7FF, t)
    HarmonographColor.MONO -> if (!secondary) lerpRgb(0xDCE6F5, 0xF5F2EB, t) else lerpRgb(0xC2D4F0, 0xEDE6DC, t)
}

/** Allocation-free HSV (h in 0..360, s/v in 0..1) to 0xRRGGBB. */
private fun hsvRgb(hue: Float, s: Float, v: Float): Int {
    val h = ((hue % 360f) + 360f) % 360f
    val c = v * s
    val sector = h / 60f
    val x = c * (1f - abs(sector % 2f - 1f))
    val m = v - c
    val r: Float
    val g: Float
    val b: Float
    when {
        sector < 1f -> { r = c; g = x; b = 0f }
        sector < 2f -> { r = x; g = c; b = 0f }
        sector < 3f -> { r = 0f; g = c; b = x }
        sector < 4f -> { r = 0f; g = x; b = c }
        sector < 5f -> { r = x; g = 0f; b = c }
        else -> { r = c; g = 0f; b = x }
    }
    val ri = ((r + m) * 255f).toInt().coerceIn(0, 255)
    val gi = ((g + m) * 255f).toInt().coerceIn(0, 255)
    val bi = ((b + m) * 255f).toInt().coerceIn(0, 255)
    return (ri shl 16) or (gi shl 8) or bi
}

/** Linearly interpolates between two 0xRRGGBB colors at [t] (0..1). */
private fun lerpRgb(a: Int, b: Int, t: Float): Int {
    val c = t.coerceIn(0f, 1f)
    val ar = (a shr 16) and 0xFF
    val ag = (a shr 8) and 0xFF
    val ab = a and 0xFF
    val br = (b shr 16) and 0xFF
    val bg = (b shr 8) and 0xFF
    val bb = b and 0xFF
    val r = (ar + (br - ar) * c).toInt().coerceIn(0, 255)
    val g = (ag + (bg - ag) * c).toInt().coerceIn(0, 255)
    val bl = (ab + (bb - ab) * c).toInt().coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or bl
}

/** [rgb] mixed [white] of the way to white, at [alpha]. */
private fun tintRgb(rgb: Int, white: Float, alpha: Float): Int {
    val r = (rgb shr 16) and 0xFF
    val g = (rgb shr 8) and 0xFF
    val b = rgb and 0xFF
    val a = (alpha * 255f).toInt().coerceIn(0, 255)
    return (a shl 24) or
        ((r + ((255 - r) * white).toInt()) shl 16) or
        ((g + ((255 - g) * white).toInt()) shl 8) or
        (b + ((255 - b) * white).toInt())
}

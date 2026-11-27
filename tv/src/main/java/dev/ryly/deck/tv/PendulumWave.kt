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
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * DeckTV's Pendulum wave screen saver: a horizontal row of glowing pendulums with evenly spaced
 * frequencies that drift smoothly through unison, traveling waves, double helices, and braided
 * harmonics over pure OLED black. The entire assembly slowly drifts and tilts on incommensurate
 * cycles so no pixel (including pivots and strings) stays lit in one place.
 *
 * All vertex, color, and texture buffers are allocated once for [MAX_PENDULUMS] so steady-state
 * rendering runs at 60 fps with zero per-frame heap allocations.
 */
@Composable
fun PendulumWave(o: PendulumOptions, modifier: Modifier = Modifier) {
    val sim = remember { PendulumSim() }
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

private const val MAX_PENDULUMS = 24
private const val TRAIL_STEPS = 18
private const val TRAIL_COLS = 3
private const val STRING_STEPS = 6
private const val STRING_COLS = 3
private const val SPLINE_SUB = 6
private const val LINE_COLS = 5
private const val MAX_SPLINE_PTS = (MAX_PENDULUMS - 1) * SPLINE_SUB + 1
private const val ORB_TEX = 64
private const val TWO_PI = (2.0 * PI).toFloat()

/** Base oscillation count [M] per full sync cycle for a given pendulum count, keeping frequency ratios graceful. */
private fun baseCycles(count: Int): Int = when {
    count <= 12 -> 16
    count <= 18 -> 20
    else -> 24
}

/** Target full-swing period (seconds) of the middle pendulum for each [PendulumSpeed]. */
private fun PendulumSpeed.midPeriodSeconds(): Float = when (this) {
    PendulumSpeed.SLOW -> 5.4f
    PendulumSpeed.MEDIUM -> 3.8f
    PendulumSpeed.FAST -> 2.4f
}

/** Full sync cycle duration (seconds) for [count] pendulums at [speed]. */
private fun cycleDuration(count: Int, speed: PendulumSpeed): Float {
    val midCycles = baseCycles(count) + (count - 1) * 0.5f
    return speed.midPeriodSeconds() * midCycles
}

/** Soft exponential halo texture (white on clear, tinted per pendulum, zero alpha on all borders). */
private val ORB_HALO_SHADER: BitmapShader by lazy {
    val pixels = IntArray(ORB_TEX * ORB_TEX)
    val c = (ORB_TEX - 1) * 0.5f
    for (y in 0 until ORB_TEX) for (x in 0 until ORB_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val a = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            min(1f, exp(-r2 * 4.2f) * edge)
        }
        pixels[y * ORB_TEX + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, ORB_TEX, ORB_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Crisp luminous orb body with soft anti-aliased rim and bright inner core (zero alpha on borders). */
private val ORB_CORE_SHADER: BitmapShader by lazy {
    val pixels = IntArray(ORB_TEX * ORB_TEX)
    val c = (ORB_TEX - 1) * 0.5f
    for (y in 0 until ORB_TEX) for (x in 0 until ORB_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r = hypot(dx, dy)
        val a = if (r >= 1f) 0f else {
            val disk = 1f - smooth((r - 0.52f) / 0.28f)
            val rimGlow = 0.32f * exp(-r * r * 3.6f) * (1f - smooth((r - 0.72f) / 0.28f))
            min(1f, disk + rimGlow)
        }
        pixels[y * ORB_TEX + x] = ((a * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, ORB_TEX, ORB_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Perceptually uniform HCT color table across all 360 hues, precomputed once. */
private val HUE_TABLE: IntArray by lazy { IntArray(360) { Hct.from(it.toDouble(), 62.0, 74.0).toInt() } }

private fun hueRgb(hue: Float): Int {
    val idx = ((hue.roundToInt() % 360) + 360) % 360
    return HUE_TABLE[idx] and 0xFFFFFF
}

/** Cross-section lanes for glowing harmonic curves in [PendulumStyle.WAVE] (offsets in 1080p px). */
private val WAVE_LANE_OFF = floatArrayOf(-11f, -3.0f, 0f, 3.0f, 11f)
private val WAVE_LANE_ALPHA = floatArrayOf(0f, 0.42f, 1f, 0.42f, 0f)
private val WAVE_LANE_WHITE = floatArrayOf(0f, 0.10f, 0.55f, 0.10f, 0f)

/**
 * Batched vertex-mesh Pendulum wave simulation. Zero per-frame allocations; all geometry and
 * color buffers are pre-allocated for [MAX_PENDULUMS].
 */
private class PendulumSim {
    private val addPaint = Paint().apply { blendMode = BlendMode.PLUS }
    private val haloPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = ORB_HALO_SHADER
    }
    private val corePaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = ORB_CORE_SHADER
    }

    private var w = 0f
    private var h = 0f

    // Normalized sync cycle progress [0..1), starting in a recognizable flowing wave on frame 1.
    private var phase = 0.095f
    // Continuous wall-clock seconds for slow anti-burn-in drift and gentle color breathing.
    private var driftTime = 0f

    // Current-frame pendulum state.
    private val bobX = FloatArray(MAX_PENDULUMS)
    private val bobY = FloatArray(MAX_PENDULUMS)
    private val bobScale = FloatArray(MAX_PENDULUMS)
    private val bobGlow = FloatArray(MAX_PENDULUMS)
    private val bobRgb = IntArray(MAX_PENDULUMS)
    private val pivX = FloatArray(MAX_PENDULUMS)
    private val pivY = FloatArray(MAX_PENDULUMS)

    // Reusable quad mesh buffers for halos, orb cores, and subtle pivot glints.
    private val orbVerts = FloatArray(MAX_PENDULUMS * 8)
    private val orbTexs = quadTexs(MAX_PENDULUMS, ORB_TEX.toFloat())
    private val orbColors = IntArray(MAX_PENDULUMS * 4)
    private val orbIndices = quadIndices(MAX_PENDULUMS)

    // Batched motion-trail ribbons for all pendulums in one drawVertices call.
    private val trailVerts = FloatArray(MAX_PENDULUMS * TRAIL_STEPS * TRAIL_COLS * 2)
    private val trailColors = IntArray(MAX_PENDULUMS * TRAIL_STEPS * TRAIL_COLS)
    private val trailIndices = batchedStripIndices(MAX_PENDULUMS, TRAIL_STEPS, TRAIL_COLS)
    private val trailPtX = FloatArray(TRAIL_STEPS)
    private val trailPtY = FloatArray(TRAIL_STEPS)

    // Batched hanging strings for all pendulums in Strings style (one drawVertices call).
    private val stringVerts = FloatArray(MAX_PENDULUMS * STRING_STEPS * STRING_COLS * 2)
    private val stringColors = IntArray(MAX_PENDULUMS * STRING_STEPS * STRING_COLS)
    private val stringIndices = batchedStripIndices(MAX_PENDULUMS, STRING_STEPS, STRING_COLS)

    // Reusable buffers for glowing Catmull-Rom harmonic curves in Wave style.
    private val subX = FloatArray(MAX_PENDULUMS)
    private val subY = FloatArray(MAX_PENDULUMS)
    private val subRgb = IntArray(MAX_PENDULUMS)
    private val splineX = FloatArray(MAX_SPLINE_PTS)
    private val splineY = FloatArray(MAX_SPLINE_PTS)
    private val splineRgb = IntArray(MAX_SPLINE_PTS)
    private val lineVerts = FloatArray(MAX_SPLINE_PTS * LINE_COLS * 2)
    private val lineColors = IntArray(MAX_SPLINE_PTS * LINE_COLS)
    private val lineIndices = gridIndices(LINE_COLS, MAX_SPLINE_PTS)

    // Scratch output for evaluating a pendulum at an arbitrary phase offset.
    private var evalX = 0f
    private var evalY = 0f
    private var evalScale = 1f
    private var evalSpeed = 0f
    private var evalPivX = 0f
    private var evalPivY = 0f

    fun resize(width: Float, height: Float) {
        w = width
        h = height
    }

    fun advance(seconds: Float, o: PendulumOptions) {
        if (w <= 0f || h <= 0f) return
        val dt = min(seconds, 0.05f)
        driftTime += dt
        val period = cycleDuration(o.count.coerceIn(2, MAX_PENDULUMS), o.speed)
        phase = (phase + dt / period) % 1f
    }

    /** Slow incommensurate drift and gentle roll so no pixel stays statically lit on OLED. */
    private fun driftOffsetX(): Float = (0.036f * sin(driftTime * 0.073f) + 0.018f * sin(driftTime * 0.041f)) * w
    private fun driftOffsetY(): Float = (0.044f * sin(driftTime * 0.059f + 1.1f) + 0.020f * sin(driftTime * 0.037f)) * h
    private fun driftTilt(): Float = 0.042f * sin(driftTime * 0.047f + 0.5f)

    /** Computes pendulum [i] of [count] at normalized cycle progress [ph] into [evalX]/[evalY]/etc. */
    private fun evaluatePendulum(
        i: Int,
        count: Int,
        ph: Float,
        style: PendulumStyle,
        cx: Float,
        cy: Float,
        cosTilt: Float,
        sinTilt: Float,
    ) {
        val u = if (count > 1) (i / (count - 1f)) * 2f - 1f else 0f // -1..+1 across the row
        val m = baseCycles(count)
        val alpha = TWO_PI * (m + i) * ph
        val s = sin(alpha)
        val c = cos(alpha) // normalized velocity: 1 at center crossing, 0 at turnarounds

        if (style == PendulumStyle.STRINGS) {
            // 3D-perspective hanging pendulums: longest on the left (slowest), gently tapering right.
            val rowHalfW = w * 0.37f
            val baseX = u * rowHalfW
            val pivBaseY = -h * 0.31f

            // Physical length scales inversely with frequency; gently compressed for visual balance.
            val freqRatio = m.toFloat() / (m + i).toFloat()
            val length = h * (0.31f + 0.25f * freqRatio.pow(1.15f))
            val thetaMax = 0.76f
            val theta = thetaMax * s

            // 3D position relative to pivot (Y down, Z toward viewer).
            val y3 = length * cos(theta)
            val z3 = length * sin(theta)

            // Front-elevated camera tilted down by ~28 degrees.
            val cosBeta = 0.883f
            val sinBeta = 0.469f
            val dy = y3 * cosBeta + z3 * sinBeta
            val zCam = z3 * cosBeta - y3 * sinBeta
            val camDist = h * 2.15f
            val persp = camDist / (camDist - zCam)

            val localX = baseX * persp
            val localY = pivBaseY + dy * persp

            // Apply gentle slow tilt around screen center.
            evalPivX = cx + baseX * cosTilt - pivBaseY * sinTilt
            evalPivY = cy + baseX * sinTilt + pivBaseY * cosTilt
            evalX = cx + localX * cosTilt - localY * sinTilt
            evalY = cy + localX * sinTilt + localY * cosTilt
            evalScale = persp
            evalSpeed = abs(c)
        } else {
            // Top-down / horizontal wave across the 16:9 screen.
            val rowHalfW = w * 0.40f
            val swingHalfH = h * (if (style == PendulumStyle.WAVE) 0.32f else 0.34f)
            val localX = u * rowHalfW
            val localY = s * swingHalfH

            evalPivX = cx + localX * cosTilt
            evalPivY = cy + localX * sinTilt
            evalX = cx + localX * cosTilt - localY * sinTilt
            evalY = cy + localX * sinTilt + localY * cosTilt
            // Subtle breathing scale as orbs pass through the high-velocity center.
            evalScale = 0.92f + 0.14f * abs(c)
            evalSpeed = abs(c)
        }
    }

    /** Palette color (0xRRGGBB) for pendulum [i] of [count]. */
    private fun pendulumColor(i: Int, count: Int, palette: PendulumColor): Int {
        val t = if (count > 1) i / (count - 1f) else 0.5f
        return when (palette) {
            PendulumColor.SPECTRUM -> {
                val baseHue = (195f + driftTime * 4.2f) % 360f
                hueRgb(baseHue + t * 225f)
            }
            PendulumColor.OCEAN -> {
                val shift = 16f * sin(driftTime * 0.14f)
                hueRgb(248f - t * 84f + shift)
            }
            PendulumColor.WARM -> {
                val shift = 12f * sin(driftTime * 0.14f)
                hueRgb(14f + t * 48f + shift)
            }
            PendulumColor.WHITE -> {
                // Subtle cool-to-warm pearlescent silver-white gradient that breathes slowly.
                val mix = (0.5f + 0.5f * sin(t * PI.toFloat() + driftTime * 0.18f)).coerceIn(0f, 1f)
                lerpRgb(0xD8E6FF, 0xFFF2E0, mix)
            }
        }
    }

    fun draw(canvas: NativeCanvas, o: PendulumOptions) {
        if (w <= 0f || h <= 0f) return
        val count = o.count.coerceIn(2, MAX_PENDULUMS)
        val scale = h / 1080f
        val cx = w * 0.5f + driftOffsetX()
        val cy = h * 0.5f + driftOffsetY()
        val tilt = driftTilt()
        val cosTilt = cos(tilt)
        val sinTilt = sin(tilt)

        // Evaluate current positions and colors for all pendulums.
        for (i in 0 until count) {
            evaluatePendulum(i, count, phase, o.style, cx, cy, cosTilt, sinTilt)
            bobX[i] = evalX
            bobY[i] = evalY
            bobScale[i] = evalScale
            bobGlow[i] = 0.74f + 0.26f * evalSpeed
            bobRgb[i] = pendulumColor(i, count, o.color)
            pivX[i] = evalPivX
            pivY[i] = evalPivY
        }

        // Base orb radius adapts gently to count so 12 feels bold and 24 stays airy.
        val baseOrbR = when {
            count <= 12 -> 24f
            count <= 18 -> 19f
            else -> 15.5f
        } * scale

        when (o.style) {
            PendulumStyle.ORBS -> {
                drawTrails(canvas, count, o, cx, cy, cosTilt, sinTilt, baseOrbR * 0.72f, trailSeconds = 0.58f, alphaMul = 0.52f)
                drawOrbs(canvas, count, o.brightness, baseOrbR, haloScale = 4.6f, haloAlpha = 0.52f)
            }
            PendulumStyle.WAVE -> {
                drawHarmonicCurves(canvas, count, o.brightness, scale)
                drawTrails(canvas, count, o, cx, cy, cosTilt, sinTilt, baseOrbR * 0.45f, trailSeconds = 0.34f, alphaMul = 0.28f)
                drawOrbs(canvas, count, o.brightness, baseOrbR * 0.86f, haloScale = 4.0f, haloAlpha = 0.44f)
            }
            PendulumStyle.STRINGS -> {
                drawStrings(canvas, count, o.brightness, scale)
                drawPivotGlints(canvas, count, o.brightness, scale)
                drawTrails(canvas, count, o, cx, cy, cosTilt, sinTilt, baseOrbR * 0.52f, trailSeconds = 0.38f, alphaMul = 0.30f)
                drawOrbs(canvas, count, o.brightness, baseOrbR * 0.96f, haloScale = 4.4f, haloAlpha = 0.48f)
            }
        }
    }

    /** Draws smooth tapered comet-like trails behind every pendulum in one batched draw call. */
    private fun drawTrails(
        canvas: NativeCanvas,
        count: Int,
        o: PendulumOptions,
        cx: Float,
        cy: Float,
        cosTilt: Float,
        sinTilt: Float,
        headHalfW: Float,
        trailSeconds: Float,
        alphaMul: Float,
    ) {
        val period = cycleDuration(count, o.speed)
        val trailPhase = trailSeconds / period

        for (i in 0 until count) {
            for (s in 0 until TRAIL_STEPS) {
                val frac = s / (TRAIL_STEPS - 1f) // 0 = head (now), 1 = oldest tail
                val ph = ((phase - frac * trailPhase) % 1f + 1f) % 1f
                evaluatePendulum(i, count, ph, o.style, cx, cy, cosTilt, sinTilt)
                trailPtX[s] = evalX
                trailPtY[s] = evalY
            }

            val rgb = bobRgb[i]
            val baseAlpha = bobGlow[i] * o.brightness * alphaMul
            val stripVertBase = i * TRAIL_STEPS * TRAIL_COLS

            for (s in 0 until TRAIL_STEPS) {
                val frac = s / (TRAIL_STEPS - 1f) // 0 = head, 1 = tail
                val prev = max(0, s - 1)
                val next = min(TRAIL_STEPS - 1, s + 1)
                val tx = trailPtX[next] - trailPtX[prev]
                val ty = trailPtY[next] - trailPtY[prev]
                val len = hypot(tx, ty)
                val nx: Float
                val ny: Float
                if (len > 0.001f) {
                    nx = -ty / len
                    ny = tx / len
                } else {
                    nx = 1f
                    ny = 0f
                }

                val taper = (1f - frac).pow(1.35f)
                val hw = headHalfW * bobScale[i] * (0.18f + 0.82f * taper)
                val fade = (1f - frac).pow(2.0f) * smooth((1f - frac) / 0.15f)
                val centerArgb = tintRgb(rgb, 0.22f * (1f - frac), baseAlpha * fade)
                val edgeArgb = rgb // alpha = 0

                val v0 = (stripVertBase + s * TRAIL_COLS) * 2
                trailVerts[v0] = trailPtX[s] - nx * hw
                trailVerts[v0 + 1] = trailPtY[s] - ny * hw
                trailVerts[v0 + 2] = trailPtX[s]
                trailVerts[v0 + 3] = trailPtY[s]
                trailVerts[v0 + 4] = trailPtX[s] + nx * hw
                trailVerts[v0 + 5] = trailPtY[s] + ny * hw

                val c0 = stripVertBase + s * TRAIL_COLS
                trailColors[c0] = edgeArgb
                trailColors[c0 + 1] = centerArgb
                trailColors[c0 + 2] = edgeArgb
            }
        }

        val vertsPerStrip = TRAIL_STEPS * TRAIL_COLS
        val indicesPerStrip = (TRAIL_STEPS - 1) * (TRAIL_COLS - 1) * 6
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * vertsPerStrip * 2, trailVerts, 0,
            null, 0,
            trailColors, 0,
            trailIndices, 0, count * indicesPerStrip,
            addPaint,
        )
    }

    /** Draws delicate glowing cords from each overhead pivot to its bob, fading to 0 near the pivot. */
    private fun drawStrings(canvas: NativeCanvas, count: Int, brightness: Float, scale: Float) {
        val halfW = 3.2f * scale
        for (i in 0 until count) {
            val x0 = pivX[i]
            val y0 = pivY[i]
            val x1 = bobX[i]
            val y1 = bobY[i]
            val dx = x1 - x0
            val dy = y1 - y0
            val len = hypot(dx, dy).coerceAtLeast(0.001f)
            val nx = -dy / len
            val ny = dx / len
            val rgb = bobRgb[i]
            val stripVertBase = i * STRING_STEPS * STRING_COLS

            for (s in 0 until STRING_STEPS) {
                val u = s / (STRING_STEPS - 1f) // 0 = pivot, 1 = bob
                val px = x0 + dx * u
                val py = y0 + dy * u
                // Fade from near-invisible at the pivot to a soft luminous filament approaching the bob.
                val along = smooth((u - 0.08f) / 0.85f).pow(1.4f)
                val alpha = (0.04f + 0.34f * along) * brightness * bobScale[i]
                val centerArgb = tintRgb(rgb, 0.30f * u, alpha)
                val edgeArgb = rgb // alpha = 0
                val wNow = halfW * (0.7f + 0.45f * u)

                val v0 = (stripVertBase + s * STRING_COLS) * 2
                stringVerts[v0] = px - nx * wNow
                stringVerts[v0 + 1] = py - ny * wNow
                stringVerts[v0 + 2] = px
                stringVerts[v0 + 3] = py
                stringVerts[v0 + 4] = px + nx * wNow
                stringVerts[v0 + 5] = py + ny * wNow

                val c0 = stripVertBase + s * STRING_COLS
                stringColors[c0] = edgeArgb
                stringColors[c0 + 1] = centerArgb
                stringColors[c0 + 2] = edgeArgb
            }
        }

        val vertsPerStrip = STRING_STEPS * STRING_COLS
        val indicesPerStrip = (STRING_STEPS - 1) * (STRING_COLS - 1) * 6
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * vertsPerStrip * 2, stringVerts, 0,
            null, 0,
            stringColors, 0,
            stringIndices, 0, count * indicesPerStrip,
            addPaint,
        )
    }

    /** Subtle breathing star-glints at each drifting overhead pivot in [PendulumStyle.STRINGS]. */
    private fun drawPivotGlints(canvas: NativeCanvas, count: Int, brightness: Float, scale: Float) {
        val r = 9f * scale
        for (i in 0 until count) {
            val px = pivX[i]
            val py = pivY[i]
            val vo = i * 8
            orbVerts[vo] = px - r; orbVerts[vo + 1] = py - r
            orbVerts[vo + 2] = px + r; orbVerts[vo + 3] = py - r
            orbVerts[vo + 4] = px + r; orbVerts[vo + 5] = py + r
            orbVerts[vo + 6] = px - r; orbVerts[vo + 7] = py + r

            val pulse = 0.72f + 0.28f * sin(driftTime * 1.1f + i * 0.55f)
            val argb = tintRgb(bobRgb[i], 0.45f, 0.26f * pulse * brightness)
            val co = i * 4
            orbColors[co] = argb; orbColors[co + 1] = argb
            orbColors[co + 2] = argb; orbColors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, orbVerts, 0,
            orbTexs, 0,
            orbColors, 0,
            orbIndices, 0, count * 6,
            haloPaint,
        )
    }

    /** Draws glowing harmonic Catmull-Rom curves connecting consecutive, even, and odd pendulums. */
    private fun drawHarmonicCurves(canvas: NativeCanvas, count: Int, brightness: Float, scale: Float) {
        // Primary curve threading all pendulums (brightest when neighboring pendulums form a smooth wave).
        drawCatmullRomRibbon(canvas, bobX, bobY, bobRgb, count, brightness * 0.56f, scale * 1.0f)

        // Secondary even and odd curves reveal the braided double-helix and split-wave patterns.
        if (count >= 4) {
            var nEven = 0
            for (i in 0 until count step 2) {
                subX[nEven] = bobX[i]; subY[nEven] = bobY[i]; subRgb[nEven] = bobRgb[i]; nEven++
            }
            if (nEven >= 2) {
                drawCatmullRomRibbon(canvas, subX, subY, subRgb, nEven, brightness * 0.46f, scale * 0.85f)
            }
            var nOdd = 0
            for (i in 1 until count step 2) {
                subX[nOdd] = bobX[i]; subY[nOdd] = bobY[i]; subRgb[nOdd] = bobRgb[i]; nOdd++
            }
            if (nOdd >= 2) {
                drawCatmullRomRibbon(canvas, subX, subY, subRgb, nOdd, brightness * 0.46f, scale * 0.85f)
            }
        }
    }

    /** Samples a Catmull-Rom spline through [n] control points and renders it as a 5-lane glowing filament. */
    private fun drawCatmullRomRibbon(
        canvas: NativeCanvas,
        px: FloatArray,
        py: FloatArray,
        rgb: IntArray,
        n: Int,
        alpha: Float,
        scale: Float,
    ) {
        if (n < 2) return
        var outCount = 0
        for (seg in 0 until n - 1) {
            val i0 = max(0, seg - 1)
            val i1 = seg
            val i2 = seg + 1
            val i3 = min(n - 1, seg + 2)
            val x0 = px[i0]; val y0 = py[i0]
            val x1 = px[i1]; val y1 = py[i1]
            val x2 = px[i2]; val y2 = py[i2]
            val x3 = px[i3]; val y3 = py[i3]
            val c1 = rgb[i1]; val c2 = rgb[i2]

            val steps = if (seg == n - 2) SPLINE_SUB else SPLINE_SUB - 1
            for (k in 0..steps) {
                val t = k / SPLINE_SUB.toFloat()
                val t2 = t * t
                val t3 = t2 * t
                splineX[outCount] = 0.5f * (
                    (2f * x1) +
                        (-x0 + x2) * t +
                        (2f * x0 - 5f * x1 + 4f * x2 - x3) * t2 +
                        (-x0 + 3f * x1 - 3f * x2 + x3) * t3
                    )
                splineY[outCount] = 0.5f * (
                    (2f * y1) +
                        (-y0 + y2) * t +
                        (2f * y0 - 5f * y1 + 4f * y2 - y3) * t2 +
                        (-y0 + 3f * y1 - 3f * y2 + y3) * t3
                    )
                splineRgb[outCount] = lerpRgb(c1, c2, t)
                outCount++
            }
        }

        for (s in 0 until outCount) {
            val prev = max(0, s - 1)
            val next = min(outCount - 1, s + 1)
            val tx = splineX[next] - splineX[prev]
            val ty = splineY[next] - splineY[prev]
            val len = hypot(tx, ty).coerceAtLeast(0.001f)
            val nx = -ty / len
            val ny = tx / len
            val col = splineRgb[s]

            for (c in 0 until LINE_COLS) {
                val off = WAVE_LANE_OFF[c] * scale
                val v = (s * LINE_COLS + c) * 2
                lineVerts[v] = splineX[s] + nx * off
                lineVerts[v + 1] = splineY[s] + ny * off
                lineColors[s * LINE_COLS + c] = tintRgb(col, WAVE_LANE_WHITE[c], WAVE_LANE_ALPHA[c] * alpha)
            }
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            outCount * LINE_COLS * 2, lineVerts, 0,
            null, 0,
            lineColors, 0,
            lineIndices, 0, (outCount - 1) * (LINE_COLS - 1) * 6,
            addPaint,
        )
    }

    /** Draws all glowing orbs (wide soft additive halo + luminous core + bright inner highlight) in two batched calls. */
    private fun drawOrbs(
        canvas: NativeCanvas,
        count: Int,
        brightness: Float,
        baseOrbR: Float,
        haloScale: Float,
        haloAlpha: Float,
    ) {
        // Pass 1: Soft ambient colored halo around each orb.
        for (i in 0 until count) {
            val r = baseOrbR * bobScale[i] * haloScale
            val px = bobX[i]
            val py = bobY[i]
            val vo = i * 8
            orbVerts[vo] = px - r; orbVerts[vo + 1] = py - r
            orbVerts[vo + 2] = px + r; orbVerts[vo + 3] = py - r
            orbVerts[vo + 4] = px + r; orbVerts[vo + 5] = py + r
            orbVerts[vo + 6] = px - r; orbVerts[vo + 7] = py + r

            val argb = tintRgb(bobRgb[i], 0.08f, haloAlpha * bobGlow[i] * brightness)
            val co = i * 4
            orbColors[co] = argb; orbColors[co + 1] = argb
            orbColors[co + 2] = argb; orbColors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, orbVerts, 0,
            orbTexs, 0,
            orbColors, 0,
            orbIndices, 0, count * 6,
            haloPaint,
        )

        // Pass 2: Crisp glowing orb body.
        for (i in 0 until count) {
            val r = baseOrbR * bobScale[i] * 1.45f
            val px = bobX[i]
            val py = bobY[i]
            val vo = i * 8
            orbVerts[vo] = px - r; orbVerts[vo + 1] = py - r
            orbVerts[vo + 2] = px + r; orbVerts[vo + 3] = py - r
            orbVerts[vo + 4] = px + r; orbVerts[vo + 5] = py + r
            orbVerts[vo + 6] = px - r; orbVerts[vo + 7] = py + r

            val argb = tintRgb(bobRgb[i], 0.28f, (0.86f + 0.14f * bobGlow[i]) * brightness)
            val co = i * 4
            orbColors[co] = argb; orbColors[co + 1] = argb
            orbColors[co + 2] = argb; orbColors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, orbVerts, 0,
            orbTexs, 0,
            orbColors, 0,
            orbIndices, 0, count * 6,
            corePaint,
        )

        // Pass 3: Pearlescent incandescent center glint.
        for (i in 0 until count) {
            val r = baseOrbR * bobScale[i] * 0.62f
            val px = bobX[i]
            val py = bobY[i]
            val vo = i * 8
            orbVerts[vo] = px - r; orbVerts[vo + 1] = py - r
            orbVerts[vo + 2] = px + r; orbVerts[vo + 3] = py - r
            orbVerts[vo + 4] = px + r; orbVerts[vo + 5] = py + r
            orbVerts[vo + 6] = px - r; orbVerts[vo + 7] = py + r

            val argb = tintRgb(bobRgb[i], 0.85f, 0.72f * bobGlow[i] * brightness)
            val co = i * 4
            orbColors[co] = argb; orbColors[co + 1] = argb
            orbColors[co + 2] = argb; orbColors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, orbVerts, 0,
            orbTexs, 0,
            orbColors, 0,
            orbIndices, 0, count * 6,
            corePaint,
        )
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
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

/** Linear blend between two 0xRRGGBB colors. */
private fun lerpRgb(a: Int, b: Int, t: Float): Int {
    val ar = (a shr 16) and 0xFF
    val ag = (a shr 8) and 0xFF
    val ab = a and 0xFF
    val br = (b shr 16) and 0xFF
    val bg = (b shr 8) and 0xFF
    val bb = b and 0xFF
    val r = (ar + ((br - ar) * t).toInt()).coerceIn(0, 255)
    val g = (ag + ((bg - ag) * t).toInt()).coerceIn(0, 255)
    val bl = (ab + ((bb - ab) * t).toInt()).coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or bl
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

/** Two triangles per cell for a single grid strip [cols] wide and [rows] long. */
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

/** Triangle indices for [strips] independent grid strips packed back-to-back into one vertex buffer. */
private fun batchedStripIndices(strips: Int, rows: Int, cols: Int): ShortArray {
    val vertsPerStrip = rows * cols
    val out = ShortArray(strips * (rows - 1) * (cols - 1) * 6)
    var o = 0
    for (s in 0 until strips) {
        val base = s * vertsPerStrip
        for (r in 0 until rows - 1) for (c in 0 until cols - 1) {
            val a = base + r * cols + c
            val b = a + cols
            out[o++] = a.toShort()
            out[o++] = (a + 1).toShort()
            out[o++] = b.toShort()
            out[o++] = (a + 1).toShort()
            out[o++] = (b + 1).toShort()
            out[o++] = b.toShort()
        }
    }
    return out
}

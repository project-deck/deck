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
 * DeckTV's Fireplace screen saver: abstract, high-contrast fire built for OLED black. Pure black
 * surrounds a wide, slowly drifting multi-flame hearth so pixels stay off everywhere the light
 * isn't and nothing burns in. Drawn as batched additive vertex meshes so all three styles run at
 * 60 fps: [FireplaceStyle.FLAMES] layers sculpted flame tongues across the screen,
 * [FireplaceStyle.LINES] traces glowing iso-thermal heat contours, and [FireplaceStyle.EMBERS]
 * keeps a low breathing coal horizon with sparks drifting wide into pitch black.
 */
@Composable
fun Fireplace(o: FireplaceOptions, modifier: Modifier = Modifier) {
    val sim = remember { FireplaceSim() }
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

/** Four OLED-tuned colors for each [FireplaceColor]: deep edge, mid body, hot glow, incandescent core. */
private class Palette(
    val deepR: Float, val deepG: Float, val deepB: Float,
    val midR: Float, val midG: Float, val midB: Float,
    val hotR: Float, val hotG: Float, val hotB: Float,
    val coreR: Float, val coreG: Float, val coreB: Float,
)

private fun FireplaceColor.palette(): Palette = when (this) {
    FireplaceColor.WARM -> Palette(
        0.72f, 0.03f, 0.00f,
        1.00f, 0.25f, 0.00f,
        1.00f, 0.68f, 0.08f,
        1.00f, 0.96f, 0.84f,
    )
    FireplaceColor.RED -> Palette(
        0.54f, 0.00f, 0.01f,
        0.95f, 0.07f, 0.02f,
        1.00f, 0.36f, 0.06f,
        1.00f, 0.80f, 0.48f,
    )
    FireplaceColor.GOLD -> Palette(
        0.58f, 0.16f, 0.00f,
        0.98f, 0.50f, 0.02f,
        1.00f, 0.84f, 0.20f,
        1.00f, 0.98f, 0.88f,
    )
    FireplaceColor.GREEN -> Palette(
        0.00f, 0.34f, 0.08f,
        0.04f, 0.86f, 0.22f,
        0.42f, 1.00f, 0.32f,
        0.90f, 1.00f, 0.86f,
    )
    FireplaceColor.BLUE -> Palette(
        0.04f, 0.07f, 0.68f,
        0.04f, 0.40f, 1.00f,
        0.22f, 0.84f, 1.00f,
        0.90f, 0.98f, 1.00f,
    )
}

/** Height scale for each [FireplaceSize], in fractions of screen height. */
private fun FireplaceSize.flameHeight(): Float = when (this) {
    FireplaceSize.LOW -> 0.54f
    FireplaceSize.MEDIUM -> 0.72f
    FireplaceSize.HIGH -> 0.88f
}

/** Active rising spark count for [style] and [size]. */
private fun sparkCount(style: FireplaceStyle, size: FireplaceSize): Int = when (style) {
    FireplaceStyle.EMBERS -> when (size) {
        FireplaceSize.LOW -> 130
        FireplaceSize.MEDIUM -> 185
        FireplaceSize.HIGH -> 240
    }
    FireplaceStyle.FLAMES -> when (size) {
        FireplaceSize.LOW -> 80
        FireplaceSize.MEDIUM -> 125
        FireplaceSize.HIGH -> 170
    }
    FireplaceStyle.LINES -> when (size) {
        FireplaceSize.LOW -> 65
        FireplaceSize.MEDIUM -> 100
        FireplaceSize.HIGH -> 140
    }
}

/** Gentle lateral hearth drift (~±6% of height over ~60s) so no pixel stays lit statically. */
private fun hearthDrift(t: Float): Float = 0.042f * sin(t * 0.13f) + 0.024f * sin(t * 0.071f)

/**
 * Crisp radial spark texture (white on clear, tinted per-ember): razor-bright pinpoint center with
 * a tight falloff to exact 0 at the edges so sparks pop cleanly against pure black.
 */
private const val SPARK_TEX = 32
private val SPARK_SHADER: BitmapShader by lazy {
    val pixels = IntArray(SPARK_TEX * SPARK_TEX)
    val c = (SPARK_TEX - 1) * 0.5f
    for (y in 0 until SPARK_TEX) for (x in 0 until SPARK_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val v = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it }
            min(1f, (exp(-r2 * 8.5f) + 0.45f * exp(-r2 * 2.4f)) * edge)
        }
        pixels[y * SPARK_TEX + x] = ((v * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, SPARK_TEX, SPARK_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** Soft elliptical coal-pool texture for the molten hearth horizon (drops cleanly to 0 at edges). */
private const val COAL_TEX = 48
private val COAL_SHADER: BitmapShader by lazy {
    val pixels = IntArray(COAL_TEX * COAL_TEX)
    val c = (COAL_TEX - 1) * 0.5f
    for (y in 0 until COAL_TEX) for (x in 0 until COAL_TEX) {
        val dx = (x - c) / c
        val dy = (y - c) / c
        val r2 = dx * dx + dy * dy
        val v = if (r2 >= 1f) 0f else {
            val edge = (1f - r2).let { it * it * it }
            min(1f, exp(-r2 * 2.2f) * edge)
        }
        pixels[y * COAL_TEX + x] = ((v * 255f).toInt() shl 24) or 0xFFFFFF
    }
    val bmp = Bitmap.createBitmap(pixels, COAL_TEX, COAL_TEX, Bitmap.Config.ARGB_8888)
    BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

/** One cross-section sample across a flame tongue or contour ribbon. */
private class StripLane(val u: Float, val alpha: Float, val heatBoost: Float = 0f, val white: Float = 0f)

/**
 * Sculpted translucent flame-tongue cross-section: crisp glass-like glowing rim near ±0.84, rich
 * translucent interior, hot core spine, and a tight drop straight to pure black outside ±1.0.
 */
private val TONGUE_LANES = listOf(
    StripLane(-1.08f, 0.00f),
    StripLane(-0.84f, 0.60f, heatBoost = 0.05f),
    StripLane(-0.52f, 0.45f, heatBoost = 0.14f),
    StripLane(0.00f, 0.76f, heatBoost = 0.34f, white = 0.18f),
    StripLane(0.52f, 0.45f, heatBoost = 0.14f),
    StripLane(0.84f, 0.60f, heatBoost = 0.05f),
    StripLane(1.08f, 0.00f),
)

/** Crisp glowing filament cross-section for heat contour lines (in pixels at 1080p). */
private val LINE_LANES = listOf(
    StripLane(-7.5f, 0.00f),
    StripLane(-1.8f, 0.42f),
    StripLane(0.0f, 1.00f, white = 1.0f),
    StripLane(1.8f, 0.42f),
    StripLane(7.5f, 0.00f),
)

/** Definition of one sculpted abstract flame tongue anchored in a hearth cluster. */
private class TongueSpec(
    val baseX: Float,       // normalized horizontal anchor relative to screen center
    val clusterX: Float,    // local flame-cluster center this tongue leans gently toward
    val height: Float,      // fraction of nominal flame height
    val width: Float,       // base half-width in screen-height units
    val speed: Float,       // upward wave speed
    val waveFreq: Float,    // vertical wave cycles along tongue
    val waveAmp: Float,     // lateral curl amplitude near tip
    val breathSpeed: Float, // slow height/intensity breathing rate
    val phase: Float,
    val baseHeat: Float,    // starting temperature (0 = deep outer, 1 = incandescent core)
    val intensity: Float,   // peak opacity contribution
    val pullIn: Float,      // local convection pull toward [clusterX]
)

/** Definition of one glowing molten coal pocket along the bottom horizon. */
private class CoalSpec(
    val x: Float,
    val rx: Float,
    val ry: Float,
    val speed: Float,
    val phase: Float,
    val heat: Float,
    val power: Float,
)

private const val TONGUE_STEPS = 28
private const val LINE_COUNT = 9
private const val LINE_STEPS = 112
private const val LOOP_COUNT = 8
private const val LOOP_STEPS = 28
private const val MAX_SPARKS = 240

/**
 * Pure vertex-mesh Fireplace simulation. Every mesh buffer is allocated once at construction so
 * steady-state rendering performs zero per-frame heap allocations and stays locked at 60 fps.
 */
private class FireplaceSim {
    private val addPaint = Paint().apply { blendMode = BlendMode.PLUS }
    private val sparkPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = SPARK_SHADER
    }
    private val coalPaint = Paint().apply {
        blendMode = BlendMode.PLUS
        isFilterBitmap = true
        shader = COAL_SHADER
    }

    private var w = 0f
    private var h = 0f
    private var time = Random.nextFloat() * 100f

    // --- Full-width multi-cluster flame tongues (Flames style): 5 organic flame groups across 16:9 ---
    private val tongues: List<TongueSpec> = buildList {
        // Five hearth clusters across the full 16:9 span (-0.89..+0.89), with distinct heights so it
        // reads as a living panoramic fire with multiple dancing flames rather than one central cone.
        val clusters = floatArrayOf(-0.62f, -0.32f, 0.00f, 0.33f, 0.63f)
        val clusterHeights = floatArrayOf(0.76f, 0.94f, 1.02f, 0.90f, 0.72f)

        for (ci in clusters.indices) {
            val cx = clusters[ci]
            val ch = clusterHeights[ci]
            // 2 broad deep-crimson outer plumes per cluster (10 total).
            for (side in floatArrayOf(-0.11f, 0.11f)) {
                add(
                    TongueSpec(
                        baseX = cx + side + (Random.nextFloat() - 0.5f) * 0.03f,
                        clusterX = cx,
                        height = ch * (0.64f + Random.nextFloat() * 0.22f),
                        width = 0.095f + Random.nextFloat() * 0.028f,
                        speed = 1.55f + Random.nextFloat() * 0.60f,
                        waveFreq = 3.1f + Random.nextFloat() * 1.1f,
                        waveAmp = 0.048f + Random.nextFloat() * 0.025f,
                        breathSpeed = 0.45f + Random.nextFloat() * 0.35f,
                        phase = Random.nextFloat() * 6.283f,
                        baseHeat = 0.14f + Random.nextFloat() * 0.14f,
                        intensity = 0.46f + Random.nextFloat() * 0.12f,
                        pullIn = 0.38f,
                    ),
                )
            }
            // 3 tall agile orange-amber primary tongues per cluster (15 total).
            for (offset in floatArrayOf(-0.075f, 0.0f, 0.075f)) {
                val main = if (offset == 0f) 1.0f else 0.84f
                add(
                    TongueSpec(
                        baseX = cx + offset + (Random.nextFloat() - 0.5f) * 0.025f,
                        clusterX = cx,
                        height = ch * main * (0.76f + Random.nextFloat() * 0.26f),
                        width = (0.058f + Random.nextFloat() * 0.022f) * (0.88f + 0.16f * main),
                        speed = 2.15f + Random.nextFloat() * 0.85f,
                        waveFreq = 4.0f + Random.nextFloat() * 1.6f,
                        waveAmp = 0.056f + Random.nextFloat() * 0.030f,
                        breathSpeed = 0.62f + Random.nextFloat() * 0.48f,
                        phase = Random.nextFloat() * 6.283f,
                        baseHeat = 0.42f + 0.16f * main + Random.nextFloat() * 0.08f,
                        intensity = 0.54f + 0.10f * main,
                        pullIn = 0.44f,
                    ),
                )
            }
            // 1-2 slender incandescent core tongues at the heart of each cluster (7 total).
            val coreOffsets = if (ci in 1..3) floatArrayOf(-0.035f, 0.04f) else floatArrayOf(0f)
            for (offset in coreOffsets) {
                add(
                    TongueSpec(
                        baseX = cx + offset + (Random.nextFloat() - 0.5f) * 0.015f,
                        clusterX = cx,
                        height = ch * (0.36f + Random.nextFloat() * 0.22f),
                        width = 0.034f + Random.nextFloat() * 0.016f,
                        speed = 2.75f + Random.nextFloat() * 0.85f,
                        waveFreq = 4.6f + Random.nextFloat() * 1.4f,
                        waveAmp = 0.034f + Random.nextFloat() * 0.018f,
                        breathSpeed = 0.80f + Random.nextFloat() * 0.55f,
                        phase = Random.nextFloat() * 6.283f,
                        baseHeat = 0.74f + Random.nextFloat() * 0.22f,
                        intensity = 0.52f + Random.nextFloat() * 0.14f,
                        pullIn = 0.30f,
                    ),
                )
            }
        }
    }

    // Reusable mesh buffers for a single flame tongue.
    private val tongueCols = TONGUE_LANES.size
    private val tongueVerts = FloatArray(TONGUE_STEPS * tongueCols * 2)
    private val tongueColors = IntArray(TONGUE_STEPS * tongueCols)
    private val tongueIndices = gridIndices(tongueCols, TONGUE_STEPS)
    private val spineX = FloatArray(TONGUE_STEPS)
    private val spineY = FloatArray(TONGUE_STEPS)

    // --- Glowing heat contours (Lines style) ---
    private val lineCols = LINE_LANES.size
    private val lineVerts = FloatArray(LINE_STEPS * lineCols * 2)
    private val lineColors = IntArray(LINE_STEPS * lineCols)
    private val lineIndices = gridIndices(lineCols, LINE_STEPS)
    private val curveX = FloatArray(LINE_STEPS)
    private val curveY = FloatArray(LINE_STEPS)

    // Detached floating contour teardrops spread across the wide hearth crests.
    private val loopVerts = FloatArray((LOOP_STEPS + 1) * lineCols * 2)
    private val loopColors = IntArray((LOOP_STEPS + 1) * lineCols)
    private val loopIndices = gridIndices(lineCols, LOOP_STEPS + 1)
    private val loopX = FloatArray(LOOP_STEPS + 1)
    private val loopY = FloatArray(LOOP_STEPS + 1)
    private val loopPhase = FloatArray(LOOP_COUNT) { it * 0.87f + Random.nextFloat() * 0.4f }
    private val loopBaseX = floatArrayOf(-0.66f, -0.46f, -0.26f, -0.08f, 0.10f, 0.29f, 0.49f, 0.67f)

    // --- Full-width molten coal bed along bottom horizon (shared by Flames and Embers) ---
    private val coals: List<CoalSpec> = buildList {
        val count = 21
        for (i in 0 until count) {
            val u = (i / (count - 1f)) * 2f - 1f // -1..1
            val edge = 1f - abs(u).pow(1.6f)
            add(
                CoalSpec(
                    x = u * 0.80f + (Random.nextFloat() - 0.5f) * 0.04f,
                    rx = 0.095f + 0.055f * edge + Random.nextFloat() * 0.03f,
                    ry = 0.050f + 0.054f * edge + Random.nextFloat() * 0.022f,
                    speed = 0.40f + Random.nextFloat() * 0.58f,
                    phase = Random.nextFloat() * 6.283f,
                    heat = 0.22f + 0.54f * edge + Random.nextFloat() * 0.18f,
                    power = 0.40f + 0.48f * edge,
                ),
            )
        }
    }
    private val coalVerts = FloatArray(coals.size * 8)
    private val coalTexs = quadTexCoords(coals.size, COAL_TEX.toFloat())
    private val coalColors = IntArray(coals.size * 4)
    private val coalIndices = quadIndices(coals.size)

    // --- Rising sparks / embers spread across the entire 16:9 screen ---
    private val sx = FloatArray(MAX_SPARKS)
    private val sy = FloatArray(MAX_SPARKS)
    private val vx = FloatArray(MAX_SPARKS)
    private val vy = FloatArray(MAX_SPARKS)
    private val age = FloatArray(MAX_SPARKS)
    private val life = FloatArray(MAX_SPARKS)
    private val radius = FloatArray(MAX_SPARKS)
    private val phase = FloatArray(MAX_SPARKS)
    private val freq = FloatArray(MAX_SPARKS)
    private val heat0 = FloatArray(MAX_SPARKS)

    private val sparkVerts = FloatArray(MAX_SPARKS * 8)
    private val sparkTexs = quadTexCoords(MAX_SPARKS, SPARK_TEX.toFloat())
    private val sparkColors = IntArray(MAX_SPARKS * 4)
    private val sparkIndices = quadIndices(MAX_SPARKS)

    init {
        for (i in 0 until MAX_SPARKS) spawnSpark(i, prewarm = true)
    }

    fun resize(width: Float, height: Float) {
        w = width
        h = height
    }

    fun advance(seconds: Float, o: FireplaceOptions) {
        if (w <= 0f || h <= 0f) return
        val dt = min(seconds, 0.05f)
        time += dt

        val count = sparkCount(o.style, o.size)
        val drift = hearthDrift(time)
        val emberMode = o.style == FireplaceStyle.EMBERS
        val speedScale = when (o.size) {
            FireplaceSize.LOW -> 0.85f
            FireplaceSize.MEDIUM -> 1.0f
            FireplaceSize.HIGH -> 1.18f
        }

        for (i in 0 until count) {
            age[i] += dt
            if (age[i] >= life[i] || sy[i] > 1.08f) {
                spawnSpark(i, prewarm = false, drift = drift, emberMode = emberMode)
                continue
            }
            val swirl = sin(time * freq[i] + phase[i] + sy[i] * 4.8f) * (0.055f + sy[i] * 0.075f)
            sx[i] += (vx[i] + swirl) * dt
            sy[i] += vy[i] * speedScale * dt
        }
    }

    private fun spawnSpark(i: Int, prewarm: Boolean, drift: Float = 0f, emberMode: Boolean = false) {
        // Wide full-screen spread (-0.88..+0.88) with slightly higher density over the hearth clusters.
        val uniform = (Random.nextFloat() * 2f - 1f) * 0.88f
        val clustered = (Random.nextFloat() + Random.nextFloat() - 1f) * 0.78f
        val spread = if (Random.nextFloat() < 0.65f) uniform else clustered
        sx[i] = drift + spread
        sy[i] = if (prewarm) Random.nextFloat() * 1.02f else Random.nextFloat() * 0.09f
        // Gentle outward dispersion so sparks fan lazily across the whole screen as they climb.
        vx[i] = (Random.nextFloat() - 0.5f) * 0.075f + spread * 0.022f
        vy[i] = (if (emberMode) 0.075f else 0.115f) + Random.nextFloat() * 0.175f
        life[i] = 3.2f + Random.nextFloat() * 5.2f
        age[i] = if (prewarm) Random.nextFloat() * life[i] else 0f
        radius[i] = 2.0f + Random.nextFloat() * 4.6f
        phase[i] = Random.nextFloat() * 6.283f
        freq[i] = 1.0f + Random.nextFloat() * 2.2f
        heat0[i] = 0.62f + Random.nextFloat() * 0.38f
    }

    fun draw(canvas: NativeCanvas, o: FireplaceOptions) {
        if (w <= 0f || h <= 0f) return
        val pal = o.color.palette()
        val drift = hearthDrift(time)
        val heightFrac = o.size.flameHeight()

        when (o.style) {
            FireplaceStyle.FLAMES -> {
                drawCoalBed(canvas, pal, drift, o.brightness * 0.50f, heightScale = 0.85f)
                drawFlames(canvas, pal, drift, heightFrac, o.brightness)
            }
            FireplaceStyle.LINES -> {
                drawContourLines(canvas, pal, drift, heightFrac, o.brightness)
            }
            FireplaceStyle.EMBERS -> {
                val emberHeight = when (o.size) {
                    FireplaceSize.LOW -> 1.15f
                    FireplaceSize.MEDIUM -> 1.48f
                    FireplaceSize.HIGH -> 1.82f
                }
                drawCoalBed(canvas, pal, drift, o.brightness * 1.05f, heightScale = emberHeight)
            }
        }
        drawSparks(canvas, pal, o)
    }

    /** Draws the full-width breathing molten coal pockets along the bottom edge. */
    private fun drawCoalBed(canvas: NativeCanvas, pal: Palette, drift: Float, brightness: Float, heightScale: Float) {
        val cx = w * 0.5f
        for (i in coals.indices) {
            val c = coals[i]
            val pulse = 0.52f + 0.48f * sin(time * c.speed + c.phase)
            val shimmer = 0.84f + 0.16f * sin(time * (c.speed * 2.3f) + c.phase * 1.7f)
            val px = cx + (drift + c.x + 0.014f * sin(time * 0.4f + c.phase)) * h
            val rx = c.rx * h * (0.94f + 0.18f * pulse)
            val ry = c.ry * h * heightScale * (0.86f + 0.32f * pulse)
            val py = h + ry * 0.04f

            val vo = i * 8
            coalVerts[vo] = px - rx; coalVerts[vo + 1] = py - ry
            coalVerts[vo + 2] = px + rx; coalVerts[vo + 3] = py - ry
            coalVerts[vo + 4] = px + rx; coalVerts[vo + 5] = py + ry
            coalVerts[vo + 6] = px - rx; coalVerts[vo + 7] = py + ry

            val temp = (c.heat * (0.68f + 0.38f * pulse)).coerceIn(0f, 1f)
            val alpha = c.power * (0.45f + 0.55f * pulse) * shimmer * brightness
            val argb = paletteArgb(pal, temp, alpha, white = 0f)
            val co = i * 4
            coalColors[co] = argb; coalColors[co + 1] = argb
            coalColors[co + 2] = argb; coalColors[co + 3] = argb
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            coals.size * 8, coalVerts, 0,
            coalTexs, 0,
            coalColors, 0,
            coalIndices, 0, coals.size * 6,
            coalPaint,
        )
    }

    /** Draws all sculpted layered flame tongues spanning the full hearth width. */
    private fun drawFlames(canvas: NativeCanvas, pal: Palette, drift: Float, heightFrac: Float, brightness: Float) {
        val cx = w * 0.5f
        val globalDraft = 0.032f * sin(time * 0.52f) + 0.018f * sin(time * 0.91f)

        for (tSpec in tongues) {
            val breath = 0.84f + 0.20f * sin(time * tSpec.breathSpeed + tSpec.phase) +
                0.08f * sin(time * tSpec.breathSpeed * 2.1f - tSpec.phase)
            val tongueH = h * heightFrac * tSpec.height * breath
            val baseX = cx + (drift + tSpec.baseX + 0.018f * sin(time * 0.45f + tSpec.phase)) * h
            val baseY = h * 1.03f
            val baseHalfW = h * tSpec.width * (0.90f + 0.14f * breath)

            // Local offset from this tongue's own flame cluster, so each cluster forms its own flame peak.
            val localOff = tSpec.baseX - tSpec.clusterX

            for (k in 0 until TONGUE_STEPS) {
                val u = k / (TONGUE_STEPS - 1f)
                val rise = u.pow(0.92f)
                val y = baseY - rise * tongueH
                // Pull gently toward the local cluster updraft (and slightly inward at screen edges).
                val pull = (-localOff * tSpec.pullIn - tSpec.clusterX * 0.08f) * h * smooth(u / 0.85f)
                val w1 = sin(u * tSpec.waveFreq - time * tSpec.speed + tSpec.phase)
                val w2 = 0.45f * sin(u * tSpec.waveFreq * 1.85f - time * tSpec.speed * 1.45f - tSpec.phase)
                val curl = (w1 + w2) * tSpec.waveAmp * h * u.pow(1.25f)
                val draft = globalDraft * h * u * u
                spineX[k] = baseX + pull + curl + draft
                spineY[k] = y
            }

            for (k in 0 until TONGUE_STEPS) {
                val u = k / (TONGUE_STEPS - 1f)
                val prev = max(0, k - 1)
                val next = min(TONGUE_STEPS - 1, k + 1)
                val tx = spineX[next] - spineX[prev]
                val ty = spineY[next] - spineY[prev]
                val len = hypot(tx, ty).coerceAtLeast(0.001f)
                val nx = -ty / len
                val ny = tx / len

                val belly = 0.72f + 0.34f * sin(min(1f, u * 1.35f) * PI.toFloat())
                val taper = (1f - u).pow(0.76f)
                val halfW = baseHalfW * belly * taper

                val tipFade = smooth((1f - u) / 0.22f)
                val alphaBase = tSpec.intensity * tipFade * brightness * (0.85f + 0.15f * breath)
                val vertHeat = (tSpec.baseHeat * (1f - u * 0.78f)).coerceIn(0f, 1f)

                for (c in 0 until tongueCols) {
                    val lane = TONGUE_LANES[c]
                    val off = lane.u * halfW
                    val v = (k * tongueCols + c) * 2
                    tongueVerts[v] = spineX[k] + nx * off
                    tongueVerts[v + 1] = spineY[k] + ny * off

                    val heat = (vertHeat + lane.heatBoost * (1f - u * 0.55f)).coerceIn(0f, 1f)
                    val white = lane.white * (1f - u) * vertHeat
                    tongueColors[k * tongueCols + c] = paletteArgb(pal, heat, lane.alpha * alphaBase, white)
                }
            }

            canvas.drawVertices(
                NativeCanvas.VertexMode.TRIANGLES,
                TONGUE_STEPS * tongueCols * 2, tongueVerts, 0,
                null, 0,
                tongueColors, 0,
                tongueIndices, 0, (TONGUE_STEPS - 1) * (tongueCols - 1) * 6,
                addPaint,
            )
        }
    }

    /** Draws panoramic multi-peak glowing iso-thermal heat contours across the full screen width. */
    private fun drawContourLines(canvas: NativeCanvas, pal: Palette, drift: Float, heightFrac: Float, brightness: Float) {
        val cx = w * 0.5f
        val scale = h / 1080f

        for (k in 0 until LINE_COUNT) {
            val v = k / (LINE_COUNT - 1f) // 0 = outermost deep crimson, 1 = innermost white-hot core
            val halfW = (0.94f - 0.30f * v.pow(1.05f)) * (0.92f + 0.10f * heightFrac)
            val maxH = heightFrac * (0.90f - 0.68f * v.pow(0.88f))
            val waveScale = 0.26f + 0.74f * (1f - v)
            val swayGlobal = 0.036f * sin(time * 0.58f) + 0.018f * sin(time * 0.97f)

            // Five smooth breathing flame lobes across the screen so contours form multiple distinct flames.
            val b0 = 0.72f + 0.22f * sin(time * 0.89f + 0.6f - v * 1.1f)
            val b1 = 0.88f + 0.20f * sin(time * 0.77f + 2.3f - v * 0.9f)
            val b2 = 0.96f + 0.16f * sin(time * 0.71f + 4.1f - v * 0.8f)
            val b3 = 0.86f + 0.21f * sin(time * 0.83f + 5.4f - v * 1.0f)
            val b4 = 0.68f + 0.22f * sin(time * 0.95f + 1.5f - v * 1.2f)

            for (s in 0 until LINE_STEPS) {
                val u = (s / (LINE_STEPS - 1f)) * 2f - 1f // -1..1
                val edge = cos(u * (PI.toFloat() * 0.5f)).coerceAtLeast(0f).pow(0.55f)
                val l0 = exp(-(((u + 0.68f) / 0.22f).let { it * it })) * b0
                val l1 = exp(-(((u + 0.34f) / 0.23f).let { it * it })) * b1
                val l2 = exp(-((u / 0.25f).let { it * it })) * b2
                val l3 = exp(-(((u - 0.35f) / 0.23f).let { it * it })) * b3
                val l4 = exp(-(((u - 0.69f) / 0.22f).let { it * it })) * b4
                val env = edge * min(1.20f, (l0 + l1 + l2 + l3 + l4) * 0.84f)

                val w1 = 0.16f * sin(u * 6.5f - time * 1.25f + v * 1.4f)
                val w2 = 0.11f * cos(u * 11.2f + time * 1.65f - v * 2.1f)
                val w3 = 0.055f * sin(u * 17.0f - time * 2.35f + v * 2.8f)

                val yNorm = (maxH * env * (1f + (w1 + w2 + w3) * waveScale)).coerceIn(-0.02f, 0.92f)

                val pinch = 1f - 0.10f * (yNorm / heightFrac).coerceIn(0f, 1f)
                val sway = (swayGlobal + 0.026f * sin(time * 1.12f - yNorm * 4.4f + u * 2.5f + v)) * yNorm
                curveX[s] = cx + (drift + u * halfW * pinch + sway) * h
                curveY[s] = h * (1.02f - yNorm)
            }

            val lineAlpha = (0.72f + 0.28f * v.pow(0.7f)) * brightness
            val coreWhite = 0.20f + 0.65f * v
            drawGlowPolyline(canvas, curveX, curveY, LINE_STEPS, lineVerts, lineColors, lineIndices, pal, v, lineAlpha, coreWhite, scale)
        }

        // Floating closed contour teardrops budding above the crests across the screen width.
        for (i in 0 until LOOP_COUNT) {
            val cycle = ((time * 0.28f + loopPhase[i]) % 1f + 1f) % 1f
            val env = sin(cycle * PI.toFloat()).pow(0.85f)
            if (env < 0.03f) continue

            val yCenter = heightFrac * (0.58f + 0.34f * cycle)
            val xCenter = drift + loopBaseX[i] + 0.038f * sin(time * 1.3f + loopPhase[i] + cycle * 4f)
            val rx = (0.020f + 0.022f * (1f - cycle)) * env * h
            val ry = rx * (1.35f + 0.45f * (1f - cycle))

            for (s in 0..LOOP_STEPS) {
                val a = s / LOOP_STEPS.toFloat() * (2f * PI.toFloat())
                val topTaper = 1f - 0.24f * sin(a).coerceAtLeast(0f)
                val wobble = 1f + 0.12f * sin(a * 3f + time * 2.2f + loopPhase[i])
                loopX[s] = cx + xCenter * h + cos(a) * rx * topTaper * wobble
                loopY[s] = h * (1f - yCenter) - sin(a) * ry * wobble
            }

            val heat = (0.16f + 0.24f * (1f - cycle)).coerceIn(0f, 1f)
            val alpha = env * 0.58f * brightness
            drawGlowPolyline(canvas, loopX, loopY, LOOP_STEPS + 1, loopVerts, loopColors, loopIndices, pal, heat, alpha, 0.16f, scale * 0.85f)
        }
    }

    /** Expands an open or closed polyline into a 5-lane anti-aliased glowing filament strip. */
    private fun drawGlowPolyline(
        canvas: NativeCanvas,
        xs: FloatArray,
        ys: FloatArray,
        count: Int,
        verts: FloatArray,
        colors: IntArray,
        indices: ShortArray,
        pal: Palette,
        heat: Float,
        alpha: Float,
        coreWhite: Float,
        scale: Float,
    ) {
        val closed = abs(xs[0] - xs[count - 1]) < 0.5f && abs(ys[0] - ys[count - 1]) < 0.5f
        for (s in 0 until count) {
            val prev = when {
                s > 0 -> s - 1
                closed -> count - 2
                else -> 0
            }
            val next = when {
                s < count - 1 -> s + 1
                closed -> 1
                else -> count - 1
            }
            val tx = xs[next] - xs[prev]
            val ty = ys[next] - ys[prev]
            val len = hypot(tx, ty).coerceAtLeast(0.001f)
            val nx = -ty / len
            val ny = tx / len

            for (c in 0 until lineCols) {
                val lane = LINE_LANES[c]
                val off = lane.u * scale
                val v = (s * lineCols + c) * 2
                verts[v] = xs[s] + nx * off
                verts[v + 1] = ys[s] + ny * off
                colors[s * lineCols + c] = paletteArgb(pal, heat, lane.alpha * alpha, lane.white * coreWhite)
            }
        }
        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * lineCols * 2, verts, 0,
            null, 0,
            colors, 0,
            indices, 0, (count - 1) * (lineCols - 1) * 6,
            addPaint,
        )
    }

    /** Draws all rising glowing embers and delicate micro-streaks in one batched additive call. */
    private fun drawSparks(canvas: NativeCanvas, pal: Palette, o: FireplaceOptions) {
        val count = sparkCount(o.style, o.size)
        val scale = h / 1080f
        val cx = w * 0.5f
        val emberBoost = if (o.style == FireplaceStyle.LINES) 0.92f else 1.0f

        for (i in 0 until count) {
            val u = (age[i] / life[i]).coerceIn(0f, 1f)
            val fadeIn = (u / 0.10f).coerceIn(0f, 1f)
            val fadeOut = ((1f - u) / 0.42f).coerceIn(0f, 1f)
            val twinkle = 0.70f + 0.30f * sin(time * (4.4f + freq[i] * 2f) + phase[i])
            val alpha = fadeIn * fadeOut * fadeOut * twinkle * o.brightness * emberBoost

            val px = cx + sx[i] * h
            val py = (1f - sy[i]) * h

            val swirl = sin(time * freq[i] + phase[i] + sy[i] * 4.8f) * (0.055f + sy[i] * 0.075f)
            val dx = vx[i] + swirl
            val dy = -vy[i]
            val speed = hypot(dx, dy).coerceAtLeast(0.001f)
            val ux = dx / speed
            val uy = dy / speed
            val nx = -uy
            val ny = ux

            val r = radius[i] * scale * (0.68f + 0.32f * fadeOut)
            val stretch = r * (1.15f + min(1.85f, speed * 6.8f))

            val vo = i * 8
            sparkVerts[vo] = px - nx * r - ux * stretch
            sparkVerts[vo + 1] = py - ny * r - uy * stretch
            sparkVerts[vo + 2] = px + nx * r - ux * stretch
            sparkVerts[vo + 3] = py + ny * r - uy * stretch
            sparkVerts[vo + 4] = px + nx * r + ux * stretch
            sparkVerts[vo + 5] = py + ny * r + uy * stretch
            sparkVerts[vo + 6] = px - nx * r + ux * stretch
            sparkVerts[vo + 7] = py - ny * r + uy * stretch

            val temp = (heat0[i] * (1f - u * 0.68f)).coerceIn(0f, 1f)
            val argb = paletteArgb(pal, temp, alpha, white = if (temp > 0.76f) 0.28f else 0f)
            val co = i * 4
            sparkColors[co] = argb; sparkColors[co + 1] = argb
            sparkColors[co + 2] = argb; sparkColors[co + 3] = argb
        }

        canvas.drawVertices(
            NativeCanvas.VertexMode.TRIANGLES,
            count * 8, sparkVerts, 0,
            sparkTexs, 0,
            sparkColors, 0,
            sparkIndices, 0, count * 6,
            sparkPaint,
        )
    }
}

/** 0 to 1, easing in and out. */
private fun smooth(x: Float): Float {
    val c = x.coerceIn(0f, 1f)
    return c * c * (3f - 2f * c)
}

/** Maps normalized heat [t] (0..1) through [p], mixed [white] toward the incandescent core, at [alpha]. */
private fun paletteArgb(p: Palette, t: Float, alpha: Float, white: Float): Int {
    val c = t.coerceIn(0f, 1f)
    var r: Float
    var g: Float
    var b: Float
    when {
        c < 0.36f -> {
            val k = c / 0.36f
            r = p.deepR + (p.midR - p.deepR) * k
            g = p.deepG + (p.midG - p.deepG) * k
            b = p.deepB + (p.midB - p.deepB) * k
        }
        c < 0.74f -> {
            val k = (c - 0.36f) / 0.38f
            r = p.midR + (p.hotR - p.midR) * k
            g = p.midG + (p.hotG - p.midG) * k
            b = p.midB + (p.hotB - p.midB) * k
        }
        else -> {
            val k = (c - 0.74f) / 0.26f
            r = p.hotR + (p.coreR - p.hotR) * k
            g = p.hotG + (p.coreG - p.hotG) * k
            b = p.hotB + (p.coreB - p.hotB) * k
        }
    }
    if (white > 0f) {
        val w = white.coerceIn(0f, 1f)
        r += (p.coreR - r) * w
        g += (p.coreG - g) * w
        b += (p.coreB - b) * w
    }
    val a = (alpha * 255f).toInt().coerceIn(0, 255)
    val ri = (r * 255f).toInt().coerceIn(0, 255)
    val gi = (g * 255f).toInt().coerceIn(0, 255)
    val bi = (b * 255f).toInt().coerceIn(0, 255)
    return (a shl 24) or (ri shl 16) or (gi shl 8) or bi
}

/** Two triangles per cell of a grid [cols] wide by [rows] long. */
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

/** Standard quad UV coordinates for [count] sprites of size [texSize] × [texSize]. */
private fun quadTexCoords(count: Int, texSize: Float): FloatArray = FloatArray(count * 8).apply {
    for (i in 0 until count) {
        val o = i * 8
        this[o] = 0f; this[o + 1] = 0f
        this[o + 2] = texSize; this[o + 3] = 0f
        this[o + 4] = texSize; this[o + 5] = texSize
        this[o + 6] = 0f; this[o + 7] = texSize
    }
}

/** Two triangles per quad for [count] independent sprites. */
private fun quadIndices(count: Int): ShortArray = ShortArray(count * 6).apply {
    for (i in 0 until count) {
        val v = i * 4
        val o = i * 6
        this[o] = v.toShort()
        this[o + 1] = (v + 1).toShort()
        this[o + 2] = (v + 2).toShort()
        this[o + 3] = v.toShort()
        this[o + 4] = (v + 2).toShort()
        this[o + 5] = (v + 3).toShort()
    }
}

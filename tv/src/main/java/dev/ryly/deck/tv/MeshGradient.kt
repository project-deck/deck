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
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * DeckTV's Gradient screen saver: the screen as one living field of color.
 * - [MeshStyle.SILK]: a sheet of fabric slowly folding, its colors flowing across the folds, lit
 *   from the top left with a soft sheen along the crests.
 * - [MeshStyle.LIQUID]: colors swirling into each other like marbled ink, with thin bright veins.
 * - [MeshStyle.AURORA]: curtains of light rippling over pure black.
 *
 * One AGSL shader draws all three, at half resolution into a GPU layer that's scaled up with
 * bilinear filtering: the fields are smooth, so it looks the same and costs a quarter. It dithers
 * before the layer's 8 bits, so dark gradients don't band. Everything always moves, so nothing
 * burns in, and steady frames allocate nothing.
 */
@Composable
fun MeshGradient(o: MeshGradientOptions, modifier: Modifier = Modifier) {
    val sim = remember { GradientSim() }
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
        drawIntoCanvas { sim.draw(it.nativeCanvas, size.width, size.height, latest) }
    }
}

/** The layer's height in pixels; its width follows the screen's shape. Half of 1080p. */
private const val RENDER_H = 540

/** Seconds each palette holds in Cycle, including the blend into the next. */
private const val CYCLE_SECONDS = 40f

private fun MeshSpeed.rate(): Float = when (this) {
    MeshSpeed.SLOW -> 0.55f
    MeshSpeed.MEDIUM -> 1f
    MeshSpeed.FAST -> 1.7f
}

/** Four sRGB colors, darkest to brightest, that the shader blends between. */
private class GradientPalette(vararg hex: Int) {
    val rgb = FloatArray(12).also { out ->
        hex.forEachIndexed { i, c ->
            out[i * 3] = ((c ushr 16) and 0xFF) / 255f
            out[i * 3 + 1] = ((c ushr 8) and 0xFF) / 255f
            out[i * 3 + 2] = (c and 0xFF) / 255f
        }
    }
}

private val DUSK = GradientPalette(0x120B38, 0x4A1FA0, 0xD23A7E, 0xFF9A62)
private val OCEAN = GradientPalette(0x041638, 0x0B55B0, 0x0FB0C4, 0x8CF0D8)
private val AURORA = GradientPalette(0x03121E, 0x0D6E6A, 0x26D290, 0xA478FF)
private val EMBER = GradientPalette(0x200606, 0x8E1418, 0xE8501C, 0xFFC052)
private val CYCLE = arrayOf(DUSK, OCEAN, AURORA, EMBER)

private fun MeshPalette.fixed(): GradientPalette = when (this) {
    MeshPalette.DUSK, MeshPalette.CYCLE -> DUSK
    MeshPalette.OCEAN -> OCEAN
    MeshPalette.AURORA -> AURORA
    MeshPalette.EMBER -> EMBER
}

private const val SHADER_SRC = """
uniform float2 uRes;
uniform float uTime;
uniform float3 uColors[4];
uniform float uBrightness;
uniform float uStyle;

// The palette at v (0..1): darkest to brightest, eased between stops.
float3 pal(float v) {
    v = clamp(v, 0.0, 1.0) * 3.0;
    float3 c = mix(uColors[0], uColors[1], smoothstep(0.0, 1.0, v));
    c = mix(c, uColors[2], smoothstep(1.0, 2.0, v));
    return mix(c, uColors[3], smoothstep(2.0, 3.0, v));
}

// Silk: draped satin. Folds run mostly one way (diagonally), about four across the screen, bending
// and drifting with a slow wave along them; lit from the top left, with a sheen on the crests.
// The height's gradient is analytic, so the lighting costs no extra samples.
float3 silk(float2 p, float t) {
    // r: p rotated so r.x runs across the folds and r.y along them.
    float2 r = float2(p.x * 0.8 + p.y * 0.6, p.y * 0.8 - p.x * 0.6);
    float w1 = r.y * 1.6 + t * 0.21;
    float w2 = r.y * 3.1 - t * 0.17 + 1.0;
    float warp = 0.9 * sin(w1) + 0.45 * sin(w2);
    float dwarp = 1.44 * cos(w1) + 1.395 * cos(w2);
    float a = r.x * 12.0 + warp + t * 0.12;
    float b = r.x * 21.0 + 1.4 * warp - t * 0.09 + 2.0;
    float h = sin(a) + 0.35 * sin(b);
    float dx = 12.0 * cos(a) + 7.35 * cos(b);
    float dy = (cos(a) + 0.49 * cos(b)) * dwarp;
    float2 gp = float2(dx * 0.8 - dy * 0.6, dx * 0.6 + dy * 0.8);

    float3 n = normalize(float3(-gp * 0.035, 1.0));
    float3 l = normalize(float3(-0.45, -0.55, 0.70));
    float diff = clamp(dot(n, l), 0.0, 1.0);
    float spec = pow(clamp(dot(n, normalize(l + float3(0.0, 0.0, 1.0))), 0.0, 1.0), 36.0);

    float v = 0.5 + 0.32 * sin(r.x * 1.5 + r.y * 0.8 + t * 0.06) + 0.12 * sin(r.y * 2.2 - t * 0.05) + 0.06 * h;
    float3 base = pal(v);
    float3 col = base * (0.3 + 0.95 * diff) * (0.78 + 0.22 * smoothstep(-1.3, 1.3, h));
    return col + spec * 0.6 * mix(pal(min(v + 0.3, 1.0)), float3(1.0), 0.3);
}

// Liquid: the plane folded into itself a few times by sines of itself, then banded by the palette.
float3 liquid(float2 p, float t) {
    float2 q = p * 1.6;
    for (int i = 1; i < 6; i++) {
        float fi = float(i);
        q += float2(0.55 / fi * sin(fi * q.y + t * 0.35 + 0.3 * fi), 0.45 / fi * cos(fi * q.x - t * 0.29 + 1.1 * fi));
    }
    float v = 0.5 + 0.5 * sin(q.x * 0.9 + q.y * 0.6);
    float light = 0.5 + 0.5 * sin(q.y * 1.3 - q.x * 0.4 + 1.7);
    float vein = pow(1.0 - abs(sin(q.x * 1.7 + q.y * 1.1 + 0.6)), 14.0);
    return pal(0.1 + 0.9 * v) * (0.5 + 0.62 * light) + pal(1.0) * vein * 0.32;
}

// One aurora curtain: a wavy lower edge at baseY, rays along it, fading up much more slowly than down.
float curtain(float2 p, float t, float baseY, float seed) {
    float edge = baseY + 0.11 * sin(p.x * 1.7 + t * 0.13 + seed) + 0.05 * sin(p.x * 3.7 - t * 0.21 + seed * 2.0);
    float dy = p.y - edge;
    float shape = dy > 0.0 ? exp(-dy * dy * 2400.0) : exp(-dy * dy * 9.0);
    // Rays: thin vertical streaks, bunched and spread by a slow wave along the curtain.
    float x = p.x + 0.04 * sin(p.y * 5.0 + t * 0.4 + seed);
    float bunch = 3.0 * sin(x * 4.3 + t * 0.21 + seed) + 1.5 * sin(x * 9.1 - t * 0.17);
    float r1 = 0.5 + 0.5 * sin(x * 47.0 + bunch + t * 0.5);
    float r2 = 0.5 + 0.5 * sin(x * 23.0 - bunch * 0.7 - t * 0.3 + seed);
    float rays = pow(0.6 * r1 + 0.4 * r2, 4.0);
    // Rays reach up from the edge; the glow above it is softer and fainter.
    float reach = dy > 0.0 ? 1.0 : exp(dy * 2.5);
    float pulse = 0.55 + 0.45 * sin(p.x * 1.3 - t * 0.23 + seed * 3.0);
    return shape * (0.25 + 1.1 * rays * reach) * pulse;
}

float3 aurora(float2 p, float t) {
    float3 col = float3(0.0);
    float y1 = 0.64 + 0.07 * sin(t * 0.05);
    float c1 = curtain(p, t, y1, 0.0);
    col += pal(clamp(1.0 + (p.y - y1) * 2.0, 0.25, 1.0)) * c1 * 2.4;
    float y2 = 0.47 + 0.06 * sin(t * 0.04 + 2.0);
    float c2 = curtain(p, t * 0.8, y2, 3.7);
    col += pal(clamp(0.75 + (p.y - y2) * 2.0, 0.2, 0.9)) * c2 * 1.1;
    // A faint glow low on the sky, so the black isn't flat.
    col += uColors[1] * 0.10 * smoothstep(0.2, 1.0, p.y);
    return col;
}

half4 main(float2 fragCoord) {
    float2 p = fragCoord / uRes.y;
    float3 col;
    if (uStyle < 0.5) col = silk(p, uTime);
    else if (uStyle < 1.5) col = liquid(p, uTime);
    else col = aurora(p, uTime);
    col *= uBrightness;
    // Triangular dither of about one 8-bit step, so dark gradients don't band in the layer.
    float n1 = fract(52.9829189 * fract(dot(fragCoord, float2(0.06711056, 0.00583715))));
    float n2 = fract(52.9829189 * fract(dot(fragCoord + 17.0, float2(0.06711056, 0.00583715))));
    col += (n1 + n2 - 1.0) / 255.0;
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
"""

/** The Gradient's clock, palette and GPU layer, all made once, so steady frames allocate nothing. */
private class GradientSim {
    private val shader = RuntimeShader(SHADER_SRC)
    private val paint = Paint().apply { shader = this@GradientSim.shader }
    private val layerPaint = Paint().apply { isFilterBitmap = true }
    private val layer = RenderNode("Gradient").apply { setUseCompositingLayer(true, layerPaint) }
    private val colors = FloatArray(12)

    // Starts somewhere new each time, and Cycle on any palette.
    private var time = Random.nextFloat() * 300f
    private var cycle = Random.nextFloat() * CYCLE.size

    fun advance(seconds: Float, o: MeshGradientOptions) {
        val dt = min(seconds, 0.05f)
        time += dt * o.speed.rate()
        cycle = (cycle + dt / CYCLE_SECONDS) % CYCLE.size
    }

    fun draw(canvas: NativeCanvas, w: Float, h: Float, o: MeshGradientOptions) {
        if (w <= 0f || h <= 0f) return
        if (o.palette == MeshPalette.CYCLE) {
            val i = cycle.toInt() % CYCLE.size
            val a = CYCLE[i].rgb
            val b = CYCLE[(i + 1) % CYCLE.size].rgb
            // Holds each palette for most of its time, then blends into the next.
            val f = ((cycle - i - 0.6f) / 0.4f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            for (k in 0 until 12) colors[k] = a[k] + (b[k] - a[k]) * f
        } else {
            o.palette.fixed().rgb.copyInto(colors)
        }
        shader.setFloatUniform("uColors", colors)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("uBrightness", o.brightness)
        shader.setFloatUniform("uStyle", o.style.ordinal.toFloat())

        if (!canvas.isHardwareAccelerated) {
            shader.setFloatUniform("uRes", w, h)
            canvas.drawRect(0f, 0f, w, h, paint)
            return
        }
        val rw = max(1, (RENDER_H * w / h).toInt())
        shader.setFloatUniform("uRes", rw.toFloat(), RENDER_H.toFloat())
        layer.setPosition(0, 0, rw, RENDER_H)
        val rec = layer.beginRecording(rw, RENDER_H)
        rec.drawRect(0f, 0f, rw.toFloat(), RENDER_H.toFloat(), paint)
        layer.endRecording()
        canvas.save()
        canvas.scale(w / rw, h / RENDER_H)
        canvas.drawRenderNode(layer)
        canvas.restore()
    }
}

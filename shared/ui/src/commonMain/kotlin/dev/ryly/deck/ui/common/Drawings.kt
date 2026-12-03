package dev.ryly.deck.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.data.Widget
import dev.ryly.deck.web.COLOR_NAMES
import dev.ryly.deck.web.DArc
import dev.ryly.deck.web.DCircle
import dev.ryly.deck.web.DGroup
import dev.ryly.deck.web.DLine
import dev.ryly.deck.web.DPaint
import dev.ryly.deck.web.DPath
import dev.ryly.deck.web.DPoly
import dev.ryly.deck.web.DRect
import dev.ryly.deck.web.DShape
import dev.ryly.deck.web.DText
import dev.ryly.deck.web.Drawing
import dev.ryly.deck.web.parseDrawing
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// Drawing widgets: the shapes a source sends (web/Drawing.kt), drawn on the deck. The drawing is
// turned into paths once per change or size (drawWithCache), so redrawing it costs nothing extra.
// Taps go back to the source with the tap area they hit; the area lights up at once and stays lit
// until the source answers (a new drawing, or the action's reply), so a slow round trip still feels
// like the tap landed.

/** How long a tapped area stays lit when nothing answers. */
private const val WAIT_MS = 3000L

/** Taps this close to a tap area (dp) count as on it. */
private const val HIT_SLOP = 8f

/**
 * A drawing widget: the source's shapes on the widget's background. [hold]: the source wants the
 * finger going down and lifting separately (press, then release), so long presses don't edit.
 */
@Composable
internal fun DrawingWidget(
    live: WidgetLive, w: Widget, colors: AccentColors, enabled: Boolean, hold: Boolean,
    edit: () -> Unit, onTouch: (WidgetAction.Touch) -> Unit,
) {
    val draw = live.view?.draw
    val drawing = remember(draw) { draw?.let { parseDrawing(it, mutableListOf()) } }
    val measurer = rememberTextMeasurer()
    val palette = drawPalette(colors)
    // Filled in while drawing: where each tap area ended up, for hit testing.
    val scene = remember { SceneRef() }
    var lit by remember { mutableStateOf<String?>(null) }
    // A new answer (or a failure) ends the wait; so does a few seconds of silence.
    LaunchedEffect(draw, live.failedAt) { lit = null }
    LaunchedEffect(lit) { if (lit != null) { delay(WAIT_MS); lit = null } }
    val touch by rememberUpdatedState(onTouch)
    val onEdit by rememberUpdatedState(edit)

    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container)) {
        Spacer(
            Modifier.fillMaxSize().padding(12.dp)
                .then(
                    if (!enabled) Modifier else Modifier.pointerInput(hold) {
                        fun at(p: Offset) = scene.value?.hitAt(p, HIT_SLOP.dp.toPx())
                        detectTapGestures(
                            onPress = { p ->
                                val hit = at(p)
                                lit = hit?.hit ?: ""
                                if (hold) {
                                    touch(WidgetAction.Touch(hit?.hit, scene.boxPoint(p), WidgetAction.Touch.Phase.DOWN))
                                    tryAwaitRelease()
                                    touch(WidgetAction.Touch(hit?.hit, scene.boxPoint(p), WidgetAction.Touch.Phase.UP))
                                } else if (!tryAwaitRelease()) {
                                    lit = null
                                }
                            },
                            onTap = { p -> if (!hold) touch(WidgetAction.Touch(at(p)?.hit, scene.boxPoint(p), WidgetAction.Touch.Phase.TAP)) },
                            onLongPress = if (hold) null else { _ -> lit = null; onEdit() },
                        )
                    },
                )
                .drawWithCache {
                    val s = drawing?.let { build(it, size, this, measurer, palette) }
                    scene.value = s
                    onDrawBehind {
                        s?.draw(this, lit)
                        // A tap outside every area lights the whole drawing, faintly.
                        if (lit == "") drawRect(palette.content.copy(alpha = 0.08f))
                    }
                },
        )
        // Nothing to draw yet (no source, or a preview in Add widget): the type's icon, faintly,
        // with the preview's name, so a plugin's drawings can be told apart.
        if (drawing == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Ico(w.iconOr(w.type.iconRes.glyph), tint = colors.onContainer.copy(alpha = 0.4f), size = 40.dp)
                live.previewLabel?.let { PreviewLabel(it, colors.onContainer, Modifier.padding(top = 6.dp)) }
            }
        }
    }
}

/** Colors a drawing names, resolved against the page and the widget. */
private class DrawPalette(val content: Color, private val named: Map<String, Color>) {
    fun of(name: String?, default: Color = content): Color {
        val k = name?.trim()?.lowercase() ?: return default
        named[k]?.let { return it }
        COLOR_NAMES[k]?.let { return hexColor(it) ?: default }
        return hexColor(k) ?: default
    }
}

@Composable
private fun drawPalette(colors: AccentColors): DrawPalette {
    val c = MaterialTheme.colorScheme
    return remember(c, colors) {
        DrawPalette(
            colors.onContainer,
            mapOf(
                "background" to colors.container, "content" to colors.onContainer, "accent" to colors.fill, "onaccent" to colors.onFill,
                "primary" to c.primary, "onprimary" to c.onPrimary, "primarycontainer" to c.primaryContainer, "onprimarycontainer" to c.onPrimaryContainer,
                "secondary" to c.secondary, "onsecondary" to c.onSecondary, "secondarycontainer" to c.secondaryContainer, "onsecondarycontainer" to c.onSecondaryContainer,
                "tertiary" to c.tertiary, "ontertiary" to c.onTertiary, "tertiarycontainer" to c.tertiaryContainer, "ontertiarycontainer" to c.onTertiaryContainer,
                "error" to c.error, "onerror" to c.onError, "errorcontainer" to c.errorContainer, "onerrorcontainer" to c.onErrorContainer,
                "surface" to c.surface, "onsurface" to c.onSurface, "surfacevariant" to c.surfaceVariant, "onsurfacevariant" to c.onSurfaceVariant,
                "surfacecontainer" to c.surfaceContainer, "surfacecontainerhigh" to c.surfaceContainerHigh, "surfacecontainerhighest" to c.surfaceContainerHighest,
                "outline" to c.outline, "outlinevariant" to c.outlineVariant,
                "white" to Color.White, "black" to Color.Black, "transparent" to Color.Transparent,
            ),
        )
    }
}

/** "#RRGGBB" or "#AARRGGBB". */
private fun hexColor(s: String): Color? {
    val h = s.trim().removePrefix("#")
    val v = h.toLongOrNull(16) ?: return null
    return when (h.length) {
        6 -> Color((0xFF000000L or v).toInt())
        8 -> Color(v.toInt())
        else -> null
    }
}

// --- building ------------------------------------------------------------------------------------

/** x' = a·x + c·y + e, y' = b·x + d·y + f. */
private data class Affine(val a: Float = 1f, val b: Float = 0f, val c: Float = 0f, val d: Float = 1f, val e: Float = 0f, val f: Float = 0f) {
    operator fun times(o: Affine) = Affine(
        a * o.a + c * o.b, b * o.a + d * o.b,
        a * o.c + c * o.d, b * o.c + d * o.d,
        a * o.e + c * o.f + e, b * o.e + d * o.f + f,
    )

    fun map(x: Float, y: Float) = Offset(a * x + c * y + e, b * x + d * y + f)

    fun inverse(): Affine? {
        val det = a * d - b * c
        if (det == 0f) return null
        return Affine(d / det, -b / det, -c / det, a / det, (c * f - d * e) / det, (b * e - a * f) / det)
    }

    /** How much a unit along x and along y grows. */
    val scaleX get() = hypot(a, b)
    val scaleY get() = hypot(c, d)

    fun matrix() = Matrix().also { m ->
        m.values[Matrix.ScaleX] = a; m.values[Matrix.SkewY] = b
        m.values[Matrix.SkewX] = c; m.values[Matrix.ScaleY] = d
        m.values[Matrix.TranslateX] = e; m.values[Matrix.TranslateY] = f
    }

    companion object {
        fun translate(x: Float, y: Float) = Affine(e = x, f = y)
        fun scale(sx: Float, sy: Float) = Affine(a = sx, d = sy)
        fun rotate(deg: Float): Affine {
            val r = deg * PI.toFloat() / 180f
            return Affine(cos(r), sin(r), -sin(r), cos(r))
        }
    }
}

/** One thing to draw: a path filled and/or stroked, text, or a clipped group. */
private sealed interface Item {
    val hit: String?
    /** Where it is, for taps. */
    val bounds: Rect

    class Shape(val path: Path, val fill: Color?, val stroke: Stroke?, val strokeColor: Color?, val alpha: Float, override val hit: String?) : Item {
        override val bounds: Rect = path.getBounds()
    }

    class Text(val layout: TextLayoutResult, val at: Offset, val alpha: Float, override val hit: String?, override val bounds: Rect) : Item

    class Group(val clip: Path?, val items: List<Item>, override val hit: String?) : Item {
        override val bounds: Rect = clip?.getBounds() ?: items.fold(Rect.Zero) { r, i -> if (r == Rect.Zero) i.bounds else r.union(i.bounds) }
    }
}

private fun Rect.union(o: Rect) = Rect(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

/** Holds the built drawing between drawing and the next tap. */
private class SceneRef {
    var value: Scene? = null
    /** A tap's position in the drawing's own units. */
    fun boxPoint(p: Offset): Offset = value?.toBox?.map(p.x, p.y) ?: p
}

private class Scene(val items: List<Item>, val toBox: Affine?, private val content: Color) {
    private val hits: List<Item> = buildList { fun walk(l: List<Item>) { for (i in l) { if (i.hit != null) add(i); if (i is Item.Group) walk(i.items) } }; walk(items) }

    /** The tap area at [p] (the topmost), else the nearest within [slop] px. */
    fun hitAt(p: Offset, slop: Float): Item? {
        hits.lastOrNull { it.bounds.contains(p) }?.let { return it }
        return hits.map { it to distance(it.bounds, p) }.filter { it.second <= slop }.minByOrNull { it.second }?.first
    }

    fun draw(s: DrawScope, lit: String?) {
        draw(s, items)
        if (!lit.isNullOrEmpty()) hits.filter { it.hit == lit }.forEach { highlight(s, it) }
    }

    private fun draw(s: DrawScope, list: List<Item>) {
        for (i in list) when (i) {
            is Item.Shape -> {
                i.fill?.let { s.drawPath(i.path, it, alpha = i.alpha, style = Fill) }
                if (i.stroke != null && i.strokeColor != null) s.drawPath(i.path, i.strokeColor, alpha = i.alpha, style = i.stroke)
            }
            is Item.Text -> s.drawText(i.layout, topLeft = i.at, alpha = i.alpha)
            is Item.Group -> if (i.clip != null) s.clipPath(i.clip) { draw(this, i.items) } else draw(s, i.items)
        }
    }

    /** A tapped area, lit: its own shape, washed with the content color. */
    private fun highlight(s: DrawScope, i: Item) {
        val wash = content.copy(alpha = 0.24f)
        when (i) {
            is Item.Shape -> if (i.fill != null) s.drawPath(i.path, wash, style = Fill) else i.stroke?.let { s.drawPath(i.path, wash, style = Stroke(it.width + 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)) }
            else -> s.drawRoundRect(wash, i.bounds.topLeft, i.bounds.size, CornerRadius(12f))
        }
    }

    private fun distance(r: Rect, p: Offset): Float {
        val dx = max(max(r.left - p.x, 0f), p.x - r.right)
        val dy = max(max(r.top - p.y, 0f), p.y - r.bottom)
        return hypot(dx, dy)
    }
}

private fun build(d: Drawing, size: Size, density: Density, measurer: TextMeasurer, palette: DrawPalette): Scene {
    val b = d.box
    val sx = size.width / b.w
    val sy = size.height / b.h
    val base = if (d.stretch) {
        Affine.translate(0f, 0f) * Affine.scale(sx, sy) * Affine.translate(-b.x, -b.y)
    } else {
        val s = min(sx, sy)
        Affine.translate((size.width - b.w * s) / 2f, (size.height - b.h * s) / 2f) * Affine.scale(s, s) * Affine.translate(-b.x, -b.y)
    }
    val items = Builder(density, measurer, palette).items(d.shapes, base)
    return Scene(items, base.inverse(), palette.content)
}

private class Builder(private val density: Density, private val measurer: TextMeasurer, private val palette: DrawPalette) {
    fun items(shapes: List<DShape>, t: Affine): List<Item> = shapes.mapNotNull { runCatching { item(it, t) }.getOrNull() }

    private fun item(s: DShape, t: Affine): Item? {
        val p = s.paint
        return when (s) {
            is DGroup -> {
                val inner = t * Affine.translate(s.tx, s.ty) * Affine.rotate(s.rotate) * Affine.scale(s.scale, s.scale)
                val clip = s.clip?.let { c -> Path().apply { addRect(Rect(c.x, c.y, c.x + c.w, c.y + c.h)); transform(inner.matrix()) } }
                Item.Group(clip, items(s.shapes, inner), s.hit)
            }
            is DText -> text(s, t)
            else -> {
                val path = path(s, t) ?: return null
                path.transform(t.matrix())
                // Closed shapes fill by default, open ones stroke.
                val closed = s is DRect || s is DCircle || (s is DPoly && s.closed) || s is DPath
                val none = p.fill == null && p.stroke == null
                Item.Shape(
                    path,
                    fill = when { p.fill != null -> palette.of(p.fill); none && closed -> palette.content; else -> null },
                    stroke = if (p.stroke != null || (none && !closed)) stroke(p) else null,
                    strokeColor = if (p.stroke != null || (none && !closed)) palette.of(p.stroke) else null,
                    alpha = p.opacity,
                    hit = s.hit,
                )
            }
        }
    }

    private fun stroke(p: DPaint): Stroke = with(density) {
        Stroke(
            width = p.width.dp.toPx(),
            cap = when (p.cap) { "butt" -> StrokeCap.Butt; "square" -> StrokeCap.Square; else -> StrokeCap.Round },
            join = StrokeJoin.Round,
            pathEffect = p.dash?.let { d -> PathEffect.dashPathEffect(d.map { it.dp.toPx() }.toFloatArray()) },
        )
    }

    /** [s]'s outline in its own units (transformed by the caller); radii in dp are converted using [t]'s scale. */
    private fun path(s: DShape, t: Affine): Path? = when (s) {
        is DRect -> Path().apply {
            val r = with(density) { s.round.dp.toPx() }
            val rx = if (t.scaleX > 0f) r / t.scaleX else 0f
            val ry = if (t.scaleY > 0f) r / t.scaleY else 0f
            addRoundRect(RoundRect(Rect(s.x, s.y, s.x + s.w, s.y + s.h), CornerRadius(rx.coerceAtMost(s.w / 2f), ry.coerceAtMost(s.h / 2f))))
        }
        is DCircle -> Path().apply { addOval(Rect(s.cx - s.r, s.cy - s.r, s.cx + s.r, s.cy + s.r)) }
        is DLine -> Path().apply { moveTo(s.x1, s.y1); lineTo(s.x2, s.y2) }
        is DPoly -> Path().apply {
            val pts = s.points
            moveTo(pts[0], pts[1])
            var i = 2
            while (i + 1 < pts.size) { lineTo(pts[i], pts[i + 1]); i += 2 }
            if (s.closed) close()
        }
        is DPath -> runCatching { PathParser().parsePathString(s.d).toPath() }.getOrNull()
        // 0° is 12 o'clock here; Compose starts at 3 o'clock.
        is DArc -> Path().apply {
            val oval = Rect(s.cx - s.r, s.cy - s.r, s.cx + s.r, s.cy + s.r)
            // A whole turn (a gauge at 100%): arcTo would take the sweep modulo 360 and draw nothing.
            if (kotlin.math.abs(s.sweep) >= 360f) addOval(oval) else arcTo(oval, s.start - 90f, s.sweep, forceMoveTo = true)
        }
        else -> null
    }

    /** Text in its box (mapped by [t], not rotated), shrunk until it fits. */
    private fun text(s: DText, t: Affine): Item? {
        val corners = listOf(t.map(s.x, s.y), t.map(s.x + s.w, s.y), t.map(s.x, s.y + s.h), t.map(s.x + s.w, s.y + s.h))
        val box = Rect(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
        if (box.width < 1f || box.height < 1f || s.text.isEmpty()) return null
        val align = when (s.align) { "center" -> TextAlign.Center; "end" -> TextAlign.End; else -> TextAlign.Start }
        val weight = when (s.weight) { "normal" -> FontWeight.Normal; "bold" -> FontWeight.Bold; else -> FontWeight.Medium }
        val color = palette.of(s.paint.fill)
        fun layout(sp: Float) = measurer.measure(
            s.text,
            TextStyle(color = color, fontSize = sp.sp, lineHeight = (sp * 1.15f).sp, fontWeight = weight, textAlign = align),
            overflow = TextOverflow.Ellipsis,
            softWrap = s.lines > 1,
            maxLines = s.lines,
            constraints = Constraints(maxWidth = box.width.toInt().coerceAtLeast(1)),
            density = density,
        )
        var sp = s.size
        var l = layout(sp)
        fun fits() = !l.hasVisualOverflow && l.size.height <= box.height && (s.lines > 1 || l.multiParagraph.width <= box.width)
        // Too big: first straight to about the size that fits, then a few smaller steps until it does.
        if (!fits() && s.lines == 1) {
            sp = max(8f, sp * min(1f, min(box.width / l.multiParagraph.width.coerceAtLeast(1f), box.height / l.size.height.coerceAtLeast(1).toFloat())))
            l = layout(sp)
        }
        var steps = 0
        while (sp > 8f && !fits() && steps++ < 12) {
            sp = max(8f, sp * 0.88f)
            l = layout(sp)
        }
        val y = when (s.valign) {
            "top" -> box.top
            "bottom" -> box.bottom - l.size.height
            else -> box.top + (box.height - l.size.height) / 2f
        }
        // The layout is as wide as the box (alignment happens inside it), unless it's a single unwrapped line.
        val x = if (l.size.width >= box.width - 1f) box.left else when (align) {
            TextAlign.Center -> box.left + (box.width - l.size.width) / 2f
            TextAlign.End -> box.right - l.size.width
            else -> box.left
        }
        return Item.Text(l, Offset(x, y), s.paint.opacity, s.hit, box)
    }
}

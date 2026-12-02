package dev.ryly.deck.web

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

// A Drawing widget's picture, sent as a ViewState's `draw`: shapes with SVG-like names that the deck
// draws itself, so a source only sends data, never code. Positions are in the drawing's own box
// (`box`, scaled to the widget); stroke widths, corner radii and text sizes are in dp, so they stay
// crisp at any widget size. A shape with a `hit` id is a tap area: a tap on it sends the widget's
// press action with {hit}, {x} and {y} (box units).
//
//   {"box": [0, 0, 200, 100], "fit": "stretch", "shapes": [
//     {"type": "polyline", "points": [0,80, 50,40, 100,60], "stroke": "accent", "width": 3},
//     {"type": "rect", "x": 150, "y": 10, "w": 40, "h": 80, "round": 8, "fill": "accentContainer", "hit": "bed"},
//     {"type": "text", "text": "62%", "x": 0, "y": 0, "w": 200, "h": 30, "align": "end", "size": 18}
//   ]}

/** A parsed drawing: [box] is the area its coordinates cover, [stretch] fills the widget (else it's fitted whole, centered). */
data class Drawing(val box: DBox, val stretch: Boolean, val shapes: List<DShape>)

data class DBox(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * How a shape is painted. Colors are names ([DRAW_COLORS], a widget color name, "#RRGGBB" or
 * "#AARRGGBB"). [width] and [dash] are dp. A shape with neither fill nor stroke is stroked in the
 * widget's content color (text: filled).
 */
data class DPaint(
    val fill: String? = null,
    val stroke: String? = null,
    val width: Float = 2f,
    val opacity: Float = 1f,
    val dash: List<Float>? = null,
    /** "round" (default), "butt" or "square". */
    val cap: String = "round",
)

sealed interface DShape {
    val paint: DPaint
    /** Tap area id, or null. */
    val hit: String?
}

/** [round]: corner radius in dp. */
data class DRect(val x: Float, val y: Float, val w: Float, val h: Float, val round: Float, override val paint: DPaint, override val hit: String?) : DShape
data class DCircle(val cx: Float, val cy: Float, val r: Float, override val paint: DPaint, override val hit: String?) : DShape
data class DLine(val x1: Float, val y1: Float, val x2: Float, val y2: Float, override val paint: DPaint, override val hit: String?) : DShape
/** x,y pairs; [closed] for a polygon. */
data class DPoly(val points: FloatArray, val closed: Boolean, override val paint: DPaint, override val hit: String?) : DShape {
    override fun equals(other: Any?) = other is DPoly && points.contentEquals(other.points) && closed == other.closed && paint == other.paint && hit == other.hit
    override fun hashCode() = points.contentHashCode() * 31 + paint.hashCode()
}
/** SVG path data ("M0 0 L10 10 Z"). */
data class DPath(val d: String, override val paint: DPaint, override val hit: String?) : DShape
/** An arc of a circle: [start] and [sweep] in degrees, 0 at 12 o'clock, clockwise. */
data class DArc(val cx: Float, val cy: Float, val r: Float, val start: Float, val sweep: Float, override val paint: DPaint, override val hit: String?) : DShape
/**
 * Text in a box: shrunk (down to 8) to fit when it doesn't at [size] (sp). [align]: start, center,
 * end; [valign]: top, center, bottom. Its color is the paint's fill.
 */
data class DText(
    val text: String, val x: Float, val y: Float, val w: Float, val h: Float,
    val size: Float, val weight: String, val align: String, val valign: String, val lines: Int,
    override val paint: DPaint, override val hit: String?,
) : DShape
/** Shapes moved by [tx],[ty], scaled by [scale] and turned by [rotate] degrees (about the group's origin), clipped to [clip]. */
data class DGroup(
    val shapes: List<DShape>, val tx: Float, val ty: Float, val scale: Float, val rotate: Float, val clip: DBox?,
    override val paint: DPaint, override val hit: String?,
) : DShape

/** Color names a drawing may use besides widget colors and hex: the page's roles, and the widget's own. */
val DRAW_COLORS: Set<String> = setOf(
    // The widget's own colors: what its background and content use, and its accent (a toggle's fill).
    "background", "content", "accent", "onaccent",
    // The page's Material roles.
    "primary", "onprimary", "primarycontainer", "onprimarycontainer",
    "secondary", "onsecondary", "secondarycontainer", "onsecondarycontainer",
    "tertiary", "ontertiary", "tertiarycontainer", "ontertiarycontainer",
    "error", "onerror", "errorcontainer", "onerrorcontainer",
    "surface", "onsurface", "surfacevariant", "onsurfacevariant",
    "surfacecontainer", "surfacecontainerhigh", "surfacecontainerhighest",
    "outline", "outlinevariant", "white", "black", "transparent",
)

private val HEX8 = Regex("^#[0-9a-fA-F]{8}$")

/** Whether [c] is a color a drawing can use. */
fun isDrawColor(c: String): Boolean {
    val k = c.trim().lowercase()
    return k in DRAW_COLORS || HEX8.matches(k) || colorKey(k) != null
}

/** Limits that keep a source from sending something too big to draw every frame. */
private const val MAX_SHAPES = 2000
private const val MAX_POINTS = 20_000
private const val MAX_DEPTH = 8
private const val MAX_PATH = 20_000
private const val MAX_TEXT = 500
/** Text is laid out (measured) on the deck for every change, so far fewer of it. */
private const val MAX_TEXTS = 100

/**
 * Reads a `draw` object. Shapes that are wrong are left out and described in [problems] (at most a
 * few), so the rest still draws. Null when it isn't a drawing at all.
 */
fun parseDrawing(e: JsonElement?, problems: MutableList<String>): Drawing? {
    val o = e as? JsonObject ?: return null.also { if (e != null && e !is JsonNull) problems += "draw isn't an object" }
    val box = o["box"]?.let { b ->
        nums(b)?.takeIf { it.size == 4 && it[2] > 0f && it[3] > 0f }?.let { DBox(it[0], it[1], it[2], it[3]) }
            ?: null.also { problems += "draw.box isn't [x, y, width, height]" }
    } ?: DBox(0f, 0f, 100f, 100f)
    val fit = (o["fit"] as? JsonPrimitive)?.contentOrNull?.lowercase()
    if (fit != null && fit !in setOf("stretch", "contain")) problems += "draw.fit isn't stretch or contain"
    val budget = Budget()
    val shapes = shapeList(o["shapes"], "draw.shapes", 0, budget, problems)
    if (budget.over) problems += "draw has more than $MAX_SHAPES shapes or $MAX_POINTS points; the rest are left out"
    return Drawing(box, stretch = fit != "contain", shapes = shapes)
}

private class Budget {
    var texts = 0
    var shapes = 0
    var points = 0
    var over = false
}

/** Problems are capped so one broken drawing doesn't flood the inspector. */
private fun MutableList<String>.note(s: String) { if (size < 8) add(s) }

private fun shapeList(e: JsonElement?, where: String, depth: Int, budget: Budget, problems: MutableList<String>): List<DShape> {
    if (e == null || e is JsonNull) return emptyList()
    val list = e as? JsonArray ?: return emptyList<DShape>().also { problems.note("$where isn't a list") }
    val out = ArrayList<DShape>(list.size)
    for ((i, s) in list.withIndex()) {
        if (budget.shapes >= MAX_SHAPES || budget.points >= MAX_POINTS) { budget.over = true; break }
        val o = s as? JsonObject ?: run { problems.note("$where[$i] isn't an object"); null } ?: continue
        budget.shapes++
        val why = mutableListOf<String>()
        val shape = shape(o, depth, budget, problems, why)
        if (shape == null) problems.note("$where[$i] (${str(o["type"]) ?: "no type"}): ${why.firstOrNull() ?: "can't be drawn"}")
        else out += shape
    }
    return out
}

private fun shape(o: JsonObject, depth: Int, budget: Budget, problems: MutableList<String>, why: MutableList<String>): DShape? {
    val paint = paint(o, why) ?: return null
    val hit = str(o["hit"])?.take(64)
    fun f(k: String, default: Float? = null): Float? = num(o[k]) ?: default ?: null.also { why += "$k is missing or isn't a number" }
    return when (str(o["type"])?.lowercase()) {
        "rect" -> DRect(f("x") ?: return null, f("y") ?: return null, f("w") ?: return null, f("h") ?: return null, f("round", 0f)!!.coerceAtLeast(0f), paint, hit)
        "circle" -> DCircle(f("cx") ?: return null, f("cy") ?: return null, f("r") ?: return null, paint, hit)
        "line" -> DLine(f("x1") ?: return null, f("y1") ?: return null, f("x2") ?: return null, f("y2") ?: return null, paint, hit)
        "polyline", "polygon" -> {
            val p = nums(o["points"])?.takeIf { it.size >= 4 && it.size % 2 == 0 } ?: return null.also { why += "points isn't a list of x, y pairs" }
            budget.points += p.size / 2
            DPoly(p.toFloatArray(), str(o["type"])!!.lowercase() == "polygon", paint, hit)
        }
        "path" -> {
            val d = str(o["d"])?.takeIf { it.isNotBlank() } ?: return null.also { why += "d is missing" }
            if (d.length > MAX_PATH) return null.also { why += "d is too long" }
            if (d.any { !(it.isLetterOrDigit() || it in " ,.-+\n\t") }) return null.also { why += "d isn't SVG path data" }
            budget.points += d.length / 8
            DPath(d, paint, hit)
        }
        "arc" -> DArc(f("cx") ?: return null, f("cy") ?: return null, f("r") ?: return null, f("start", 0f)!!, f("sweep") ?: return null, paint, hit)
        "text" -> {
            if (++budget.texts > MAX_TEXTS) return null.also { why += "there are more than $MAX_TEXTS texts" }
            val text = str(o["text"]) ?: return null.also { why += "text is missing" }
            val align = str(o["align"])?.lowercase() ?: "start"
            val valign = str(o["valign"])?.lowercase() ?: "center"
            if (align !in setOf("start", "center", "end")) return null.also { why += "align isn't start, center or end" }
            if (valign !in setOf("top", "center", "bottom")) return null.also { why += "valign isn't top, center or bottom" }
            val weight = str(o["weight"])?.lowercase() ?: "medium"
            if (weight !in setOf("normal", "medium", "bold")) return null.also { why += "weight isn't normal, medium or bold" }
            DText(
                text.take(MAX_TEXT), f("x") ?: return null, f("y") ?: return null, f("w") ?: return null, f("h") ?: return null,
                f("size", 14f)!!.coerceIn(4f, 200f), weight, align, valign, (num(o["lines"]) ?: 1f).toInt().coerceIn(1, 10), paint, hit,
            )
        }
        "group", "g" -> {
            if (depth >= MAX_DEPTH) return null.also { why += "groups are nested too deep" }
            val clip = o["clip"]?.let { c -> nums(c)?.takeIf { it.size == 4 }?.let { DBox(it[0], it[1], it[2], it[3]) } ?: return null.also { why += "clip isn't [x, y, width, height]" } }
            DGroup(
                shapeList(o["shapes"], "shapes", depth + 1, budget, problems),
                f("x", 0f)!!, f("y", 0f)!!, f("scale", 1f)!!, f("rotate", 0f)!!, clip, paint, hit,
            )
        }
        null -> null.also { why += "type is missing" }
        else -> null.also { why += "type isn't rect, circle, line, polyline, polygon, path, arc, text or group" }
    }
}

private fun paint(o: JsonObject, why: MutableList<String>): DPaint? {
    fun color(k: String): String? {
        val c = str(o[k]) ?: return null
        if (c.lowercase() == "none") return null
        return c.takeIf(::isDrawColor) ?: null.also { why += "$k: \"$c\" isn't a color" }
    }
    val fill = color("fill")
    val stroke = color("stroke")
    if (why.isNotEmpty()) return null
    val dash = o["dash"]?.let { d -> nums(d)?.takeIf { it.size >= 2 && it.all { v -> v > 0f } } ?: return null.also { why += "dash isn't a list of lengths" } }
    val cap = str(o["cap"])?.lowercase() ?: "round"
    if (cap !in setOf("round", "butt", "square")) return null.also { why += "cap isn't round, butt or square" }
    return DPaint(
        fill = fill,
        stroke = stroke,
        width = (num(o["width"]) ?: 2f).coerceIn(0f, 100f),
        opacity = (num(o["opacity"]) ?: 1f).coerceIn(0f, 1f),
        dash = dash,
        cap = cap,
    )
}

private fun str(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

private fun num(e: JsonElement?): Float? {
    val p = e as? JsonPrimitive ?: return null
    if (p is JsonNull || p.booleanOrNull != null) return null
    return (p.doubleOrNull ?: p.content.toDoubleOrNull())?.toFloat()?.takeIf { it.isFinite() }
}

private fun nums(e: JsonElement?): List<Float>? = (e as? JsonArray)?.map { num(it) ?: return null }

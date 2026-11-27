package dev.ryly.deck.desktop.sys

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Locale

/**
 * The app icon (desktop/icon.svg, the deck's launcher glyph on a rounded square), drawn at any
 * size, and the tray's monochrome version of the glyph.
 */
object AppIcon {
    val BRAND = Color(0xFF, 0xB4, 0xA8)
    private val BRAND_GLYPH = Color(0x56, 0x1E, 0x16)
    val CONNECTED = Color(0x2E, 0x9E, 0x4F)
    val DISCONNECTED = Color(0xD9, 0x3A, 0x30)

    fun app(size: Int) = draw(size, BRAND, BRAND_GLYPH)

    /** On a status color, for trays that can't recolor a monochrome icon (Linux's AWT tray). */
    fun tray(size: Int, connected: Boolean) = draw(size, if (connected) CONNECTED else DISCONNECTED, Color.WHITE)

    private fun draw(size: Int, bg: Color, fg: Color): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val k = size / 960.0 // icon.svg's viewBox
        g.color = bg
        g.fill(RoundRectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble(), 440 * k, 440 * k))
        // The glyph at 60% size, centered (svg: translate 192, scale 0.6); icon.svg puts it at 120.
        g.color = fg
        g.fill(glyph(connected = true).createTransformedShape(AffineTransform(0.6 * k, 0.0, 0.0, 0.6 * k, (192 + 120 * 0.6) * k, (192 + 120 * 0.6) * k)))
        g.dispose()
        return img
    }

    // --- Monochrome tray glyph --------------------------------------------------------------------

    /*
     * The launcher glyph alone, in its own units: four 320-unit tiles (corner radius 80), 80 apart,
     * so 720 across. The tray shows the connection by shape, since the system picks the color:
     * filled tiles with a deck connected, outlined tiles without.
     */
    private const val TILE = 320.0
    private const val GAP = 80.0
    private const val RADIUS = 80.0
    private const val RING = 72.0 // outline width when not connected
    private const val GLYPH = 2 * TILE + GAP

    private data class Box(val x: Double, val y: Double, val size: Double, val r: Double)

    /** Filled: one box per tile. Outlined: each tile and its inner box, filled even-odd. */
    private fun boxes(
        connected: Boolean,
        tile: Double = TILE,
        gap: Double = GAP,
        radius: Double = RADIUS,
        ring: Double = RING,
    ): List<Box> = listOf(0.0, tile + gap).flatMap { x ->
        listOf(0.0, tile + gap).flatMap { y ->
            val outer = Box(x, y, tile, radius)
            if (connected) listOf(outer)
            else listOf(outer, Box(x + ring, y + ring, tile - 2 * ring, (radius - ring).coerceAtLeast(0.0)))
        }
    }

    private fun path(boxes: List<Box>): Path2D = Path2D.Double(Path2D.WIND_EVEN_ODD).apply {
        boxes.forEach { append(RoundRectangle2D.Double(it.x, it.y, it.size, it.size, 2 * it.r, 2 * it.r), false) }
    }

    private fun glyph(connected: Boolean): Path2D = path(boxes(connected))

    /**
     * The glyph in [color] (black by default) on a transparent [size] px square, about [glyph] px
     * across, centered. For a macOS template image (the menu bar uses only its alpha) and the
     * Windows tray (white or black to match the taskbar). Tiles, gaps and outlines are whole
     * pixels, so the glyph stays sharp at 1x too.
     */
    fun trayMono(size: Int, glyph: Double, connected: Boolean, color: Color = Color.BLACK): BufferedImage {
        val k = glyph / GLYPH
        val tile = Math.round(TILE * k).toDouble()
        val gap = Math.round(GAP * k).coerceAtLeast(1).toDouble()
        val ring = Math.round(RING * k).coerceAtLeast(1).toDouble()
        val at = Math.floorDiv(size - (2 * tile + gap).toInt(), 2).toDouble()
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        g.color = color
        g.translate(at, at)
        g.fill(path(boxes(connected, tile, gap, RADIUS * k, ring)))
        g.dispose()
        return img
    }

    /**
     * The glyph as a 16 px symbolic SVG for Linux trays, which recolor it to the panel's text
     * color: GTK and GNOME Shell by its `-symbolic` name, KDE by the ColorScheme-Text class.
     */
    fun traySymbolicSvg(connected: Boolean): String {
        fun n(v: Double) = String.format(Locale.ROOT, "%.1f", v).removeSuffix(".0")
        val d = boxes(connected).joinToString("") { (x, y, s, r) ->
            val e = x + s
            val b = y + s
            if (r == 0.0) "M${n(x)},${n(y)}H${n(e)}V${n(b)}H${n(x)}Z"
            else "M${n(x + r)},${n(y)}H${n(e - r)}A${n(r)},${n(r)} 0 0 1 ${n(e)},${n(y + r)}V${n(b - r)}" +
                "A${n(r)},${n(r)} 0 0 1 ${n(e - r)},${n(b)}H${n(x + r)}A${n(r)},${n(r)} 0 0 1 ${n(x)},${n(b - r)}" +
                "V${n(y + r)}A${n(r)},${n(r)} 0 0 1 ${n(x + r)},${n(y)}Z"
        }
        // 1 px margin at 16 px: 720 units across in a 822-unit box.
        val m = GLYPH / 14
        return """
            <svg xmlns="http://www.w3.org/2000/svg" width="16" height="16" viewBox="${n(-m)} ${n(-m)} ${n(GLYPH + 2 * m)} ${n(GLYPH + 2 * m)}">
              <style id="current-color-scheme">.ColorScheme-Text { color: #dedede; }</style>
              <path class="ColorScheme-Text" fill="currentColor" fill-rule="evenodd" d="$d"/>
            </svg>
        """.trimIndent() + "\n"
    }
}

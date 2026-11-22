package dev.ryly.deck.desktop.sys

import java.awt.Color
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/**
 * The app icon (desktop/icon.svg, the deck's launcher glyph on a rounded square), drawn at any
 * size. The tray uses it on a status color: green with a deck connected, red without.
 */
object AppIcon {
    val BRAND = Color(0xFF, 0xB4, 0xA8)
    private val BRAND_GLYPH = Color(0x56, 0x1E, 0x16)
    val CONNECTED = Color(0x2E, 0x9E, 0x4F)
    val DISCONNECTED = Color(0xD9, 0x3A, 0x30)

    fun app(size: Int) = draw(size, BRAND, BRAND_GLYPH)
    fun tray(size: Int, connected: Boolean) = draw(size, if (connected) CONNECTED else DISCONNECTED, Color.WHITE)

    private fun draw(size: Int, bg: Color, fg: Color): BufferedImage {
        val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
        val k = size / 960.0 // icon.svg's viewBox
        g.color = bg
        g.fill(RoundRectangle2D.Double(0.0, 0.0, size.toDouble(), size.toDouble(), 440 * k, 440 * k))
        // The glyph: four 320-unit tiles (corner radius 80) at 60% size, centered (svg: translate 192, scale 0.6).
        g.color = fg
        for (x in listOf(120, 520)) for (y in listOf(120, 520)) {
            g.fill(RoundRectangle2D.Double((192 + x * 0.6) * k, (192 + y * 0.6) * k, 320 * 0.6 * k, 320 * 0.6 * k, 160 * 0.6 * k, 160 * 0.6 * k))
        }
        g.dispose()
        return img
    }
}

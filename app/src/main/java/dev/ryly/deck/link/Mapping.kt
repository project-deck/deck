package dev.ryly.deck.link

import android.content.Context
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.ui.graphics.toArgb
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.protocol.DeckInfo
import dev.ryly.deck.protocol.PairedDesktop
import kotlin.math.roundToInt

/** [uiScale] (Settings → Appearance) shrinks the deck's dp screen, so editors must know it. */
fun deckInfo(context: Context, uiScale: Float, clock: ClockFormat, roundedText: Boolean, desktops: List<PairedDesktop> = emptyList()): DeckInfo {
    val m = context.resources.displayMetrics
    return DeckInfo(
        systemSeed = runCatching { dynamicDarkColorScheme(context).primary.toArgb() }.getOrDefault(0xFF6750A4.toInt()),
        // Landscape size in dp (the deck is always landscape).
        screenW = (maxOf(m.widthPixels, m.heightPixels) / (m.density * uiScale)).roundToInt(),
        screenH = (minOf(m.widthPixels, m.heightPixels) / (m.density * uiScale)).roundToInt(),
        clock24 = when (clock) {
            ClockFormat.AUTO -> android.text.format.DateFormat.is24HourFormat(context)
            ClockFormat.H12 -> false
            ClockFormat.H24 -> true
        },
        roundedText = roundedText,
        desktops = desktops,
    )
}

/** An app's icon as a full-bleed PNG (adaptive icons with both layers, no mask), base64. */
fun appIconPng(icon: android.graphics.drawable.Drawable, size: Int = 128): String? = runCatching {
    val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val c = android.graphics.Canvas(bmp)
    if (icon is android.graphics.drawable.AdaptiveIconDrawable) {
        // Same framing as ui.AppIcon: layers are 108dp with the visible 72dp in the middle.
        val ext = size / 4
        icon.background?.apply { setBounds(-ext, -ext, size + ext, size + ext); draw(c) }
        icon.foreground?.apply { setBounds(-ext, -ext, size + ext, size + ext); draw(c) }
    } else {
        icon.setBounds(0, 0, size, size)
        icon.draw(c)
    }
    val out = java.io.ByteArrayOutputStream()
    bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
    android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP)
}.getOrNull()

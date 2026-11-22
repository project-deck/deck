package dev.ryly.deck.ui.common

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember

/** The deck's Material You primary (DeckInfo.systemSeed), used where the deck would use wallpaper colors. */
val LocalSystemSeed = compositionLocalOf { 0xFF6750A4.toInt() }

@Composable
actual fun systemScheme(dark: Boolean): ColorScheme? {
    val seed = LocalSystemSeed.current
    return remember(seed, dark) { seedScheme(seed, "TonalSpot", dark) }
}

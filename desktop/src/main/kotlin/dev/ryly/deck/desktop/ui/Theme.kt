package dev.ryly.deck.desktop.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.SEED_WHITE
import dev.ryly.deck.data.ThemeMode
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.LocalSystemSeed
import dev.ryly.deck.ui.common.isDark

// Colors, type, icons and widget drawing come from shared/ui, the same code the deck uses.

/** The look before any deck has connected: the deck's default, pure black monochrome. */
val DEFAULT_LOOK = Look(seed = SEED_WHITE, theme = ThemeMode.DARK, pureBlack = true)

/** The deck's theme for [look]. [systemSeed] stands in for the deck's wallpaper colors (seed 0). */
@Composable
fun DeckTheme(look: Look, systemSeed: Int, roundedText: Boolean, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSystemSeed provides systemSeed) {
        AppTheme(look.theme.isDark(), look, roundedText, content)
    }
}

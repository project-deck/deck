package dev.ryly.deck.ui

import dev.ryly.deck.ui.common.*

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.isDark
import dev.ryly.deck.ui.common.rememberScheme

// Colors, type and widget colors are shared with the desktop (shared/ui, ui/common/Theme.kt).

/** The color scheme of one deck page. */
@Composable
fun pageScheme(vm: MainViewModel, page: Int): ColorScheme {
    val look = vm.pageLook(page)
    return rememberScheme(look.theme.isDark(), look)
}

/** Theme of one deck page: its own colors, or Home's when it inherits. */
@Composable
fun PageTheme(vm: MainViewModel, page: Int, content: @Composable () -> Unit) {
    val look = vm.pageLook(page)
    AppTheme(look.theme.isDark(), look, vm.settings.roundedText, content)
}


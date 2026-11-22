package dev.ryly.deck.ui.common

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext

@Composable
actual fun systemScheme(dark: Boolean): ColorScheme? {
    val context = LocalContext.current
    return remember(context, dark) { if (dark) repair(dynamicDarkColorScheme(context)) else dynamicLightColorScheme(context) }
}

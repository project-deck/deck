package dev.ryly.deck.keyboard

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.ryly.deck.data.LOOK_STYLES
import dev.ryly.deck.data.Look
import dev.ryly.deck.data.ThemeMode

private val DECK_THEME_URI: Uri = Uri.parse("content://dev.ryly.deck.theme/theme")

data class KeyboardTheme(
    val look: Look = Look(pureBlack = false),
    val roundedText: Boolean = false,
)

/** Reads Deck's current Home theme if Deck is installed, otherwise returns the default dark look. */
fun readDeckTheme(context: Context): KeyboardTheme = runCatching {
    context.contentResolver.query(DECK_THEME_URI, null, null, null, null)?.use { c ->
        if (!c.moveToFirst()) return@use null
        val seed = c.getInt(c.getColumnIndexOrThrow("seed"))
        val style = c.getString(c.getColumnIndexOrThrow("style")).takeIf { it in LOOK_STYLES } ?: "TonalSpot"
        val themeName = c.getString(c.getColumnIndexOrThrow("theme"))
        val theme = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.DARK
        val pureBlack = c.getInt(c.getColumnIndexOrThrow("pure_black")) != 0
        val roundedText = c.getInt(c.getColumnIndexOrThrow("rounded_text")) != 0
        KeyboardTheme(
            look = Look(seed = seed, style = style, theme = theme, pureBlack = pureBlack),
            roundedText = roundedText,
        )
    }
}.getOrNull() ?: KeyboardTheme()

/** Observes Deck's theme when Deck is installed, refreshing whenever it changes or [refreshKey] bumps. */
@Composable
fun rememberDeckTheme(refreshKey: Any = Unit): KeyboardTheme {
    val context = LocalContext.current
    var theme by remember { mutableStateOf(readDeckTheme(context)) }
    LaunchedEffect(refreshKey) { theme = readDeckTheme(context) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                theme = readDeckTheme(context)
            }
        }
        val registered = runCatching {
            context.contentResolver.registerContentObserver(DECK_THEME_URI, false, observer)
            true
        }.getOrDefault(false)
        onDispose { if (registered) runCatching { context.contentResolver.unregisterContentObserver(observer) } }
    }
    return theme
}

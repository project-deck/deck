package dev.ryly.deck.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri

/**
 * Exposes Deck's current Home theme (colors, light/dark mode, rounded font) read-only so companion
 * apps like Deck Keyboard can match Deck when it is installed.
 */
class ThemeProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val ctx = context ?: return null
        val s = SettingsStore(ctx).load()
        val look = s.home
        return MatrixCursor(COLUMNS, 1).apply {
            addRow(
                arrayOf<Any>(
                    look.seed,
                    look.style,
                    look.theme.name,
                    if (look.pureBlack) 1 else 0,
                    if (s.roundedText) 1 else 0,
                ),
            )
        }
    }

    override fun getType(uri: Uri): String = "vnd.android.cursor.item/vnd.dev.ryly.deck.theme"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        const val AUTHORITY = "dev.ryly.deck.theme"
        val URI: Uri = Uri.parse("content://$AUTHORITY/theme")
        private val COLUMNS = arrayOf("seed", "style", "theme", "pure_black", "rounded_text")
    }
}

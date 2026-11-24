package dev.ryly.deck.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.core.content.edit
import dev.ryly.deck.web.ImageStore
import java.io.File

/** User overrides of an app's or shortcut's name and icon, keyed by [AppEntry.key]. */
class AppCustom(private val context: Context) {
    private val prefs = context.getSharedPreferences("app_custom", Context.MODE_PRIVATE)
    private val dir = File(context.filesDir, "app_icons").apply { mkdirs() }
    // Read while apps load (IO) and cleared from the main thread.
    private val icons = java.util.concurrent.ConcurrentHashMap<String, Drawable>()

    private fun file(key: String) = File(dir, key.hashCode().toUInt().toString(16) + ".png")

    fun apply(app: AppEntry): AppEntry {
        val name = prefs.getString("name:${app.key}", null)?.takeIf { it.isNotBlank() }
        val icon = icons[app.key] ?: file(app.key).takeIf { it.exists() }?.let { f ->
            android.graphics.BitmapFactory.decodeFile(f.path)?.let { BitmapDrawable(context.resources, it) }
        }?.also { icons[app.key] = it }
        if (name == null && icon == null) return app
        return app.copy(label = name ?: app.label, icon = icon ?: app.icon, customIcon = icon != null)
    }

    fun setName(key: String, name: String?) = prefs.edit {
        if (name.isNullOrBlank()) remove("name:$key") else putString("name:$key", name.trim())
    }

    /** Stores [bytes] as the icon, center-cropped to a square; false if it isn't an image. */
    fun setIcon(key: String, bytes: ByteArray): Boolean {
        val bmp = ImageStore.decode(bytes, 1024) ?: return false
        val side = minOf(bmp.width, bmp.height)
        val sq = Bitmap.createBitmap(bmp, (bmp.width - side) / 2, (bmp.height - side) / 2, side, side)
        val out = if (side > 512) Bitmap.createScaledBitmap(sq, 512, 512, true) else sq
        val ok = runCatching { file(key).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) } }.getOrDefault(false)
        icons.remove(key)
        return ok
    }

    fun reset(key: String) {
        setName(key, null)
        file(key).delete()
        icons.remove(key)
    }
}

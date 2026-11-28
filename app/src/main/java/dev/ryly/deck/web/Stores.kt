package dev.ryly.deck.web

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.Base64

/**
 * Secrets (tokens, passwords) that web widgets use as `{secret:name}` in what the user configured.
 * Kept apart from the layout, which goes to every paired desktop: only the names leave the deck.
 * secrets.xml is excluded from Android backups (res/xml/backup_rules.xml).
 */
class SecretStore(context: Context) {
    private val prefs = context.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    var names by mutableStateOf(prefs.all.keys.sorted()); private set

    fun get(name: String): String? = prefs.getString(name, null)

    fun set(name: String, value: String?) {
        val n = name.trim().take(64)
        if (n.isEmpty()) return
        prefs.edit { if (value == null) remove(n) else putString(n, value) }
        names = prefs.all.keys.sorted()
    }
}

/**
 * Plugin manifest URLs the user added, and each one's last manifest, so plugin widgets are built from
 * it even before (or without) the plugin answering again.
 */
class PluginStore(context: Context) {
    private val prefs = context.getSharedPreferences("plugins", Context.MODE_PRIVATE)

    fun load(): List<String> = runCatching {
        val a = org.json.JSONArray(prefs.getString("urls", "[]"))
        (0 until a.length()).map { a.getString(it) }
    }.getOrDefault(emptyList())

    fun save(urls: List<String>) = prefs.edit {
        putString("urls", org.json.JSONArray(urls).toString())
        // Manifests of plugins that were removed go too.
        prefs.all.keys.filter { it.startsWith(MANIFEST) && it.removePrefix(MANIFEST) !in urls }.forEach { remove(it) }
    }

    fun manifest(url: String): String? = prefs.getString(MANIFEST + url, null)

    fun saveManifest(url: String, json: String) = prefs.edit { putString(MANIFEST + url, json) }

    private companion object {
        const val MANIFEST = "manifest:"
    }
}

/**
 * Images for picture widgets: uploaded from a desktop or picked on the deck, stored in
 * files/images by content hash and referenced from a widget as `file:<name>`.
 */
class ImageStore(context: Context) {
    private val dir = File(context.filesDir, "images").apply { mkdirs() }

    /** Stores [bytes] if they decode as an image; returns the widget src ("file:<name>"), or null. */
    fun save(bytes: ByteArray): String? {
        if (bytes.size > MAX_IMAGE_BYTES || decodeBounds(bytes) == null) return null
        val name = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }.take(32) + ".img"
        val f = File(dir, name)
        if (!f.exists()) f.writeBytes(bytes)
        return "file:$name"
    }

    /** The file for a "file:<name>" src, or null (names can't leave the folder). */
    fun file(src: String): File? {
        val name = src.removePrefix("file:")
        if (name.isEmpty() || '/' in name || name.startsWith(".")) return null
        return File(dir, name).takeIf { it.isFile }
    }

    /** Deletes stored images no widget uses any more (called at start, so undo within a session keeps them). */
    fun gc(used: Set<String>) {
        dir.listFiles()?.forEach { f -> if ("file:${f.name}" !in used) f.delete() }
    }

    private fun decodeBounds(bytes: ByteArray): Pair<Int, Int>? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return if (o.outWidth > 0 && o.outHeight > 0) o.outWidth to o.outHeight else null
    }

    companion object {
        const val MAX_IMAGE_BYTES = 16 * 1024 * 1024

        /** Decodes [bytes] at most [maxSide] px on the longer side (sampled down, then scaled). */
        fun decode(bytes: ByteArray, maxSide: Int = 1920): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / (sample * 2) >= maxSide) sample *= 2
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            return scaled(bmp, maxSide)
        }

        private fun scaled(bmp: Bitmap, maxSide: Int): Bitmap {
            val long = maxOf(bmp.width, bmp.height)
            if (long <= maxSide) return bmp
            val f = maxSide.toFloat() / long
            return Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        }

        /** A small JPEG or PNG (base64) for the desktop editor's preview. */
        fun thumbnail(bmp: Bitmap): String {
            val t = scaled(bmp, 360)
            val out = ByteArrayOutputStream()
            // PNG keeps transparency (decorations); photos are smaller as JPEG.
            if (t.hasAlpha()) t.compress(Bitmap.CompressFormat.PNG, 100, out) else t.compress(Bitmap.CompressFormat.JPEG, 80, out)
            return Base64.getEncoder().encodeToString(out.toByteArray())
        }
    }
}

package dev.ryly.deck.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One image in the Gallery. [album] is its folder (MediaStore relative path, like `Pictures/Screenshots/`). */
data class Photo(val id: Long, val uri: Uri, val album: String, val taken: Long, val width: Int, val height: Int)

/** A folder of images. [key] is its relative path, which is what Settings stores to hide it. */
data class Album(val key: String, val name: String, val count: Int)

/**
 * The images Gallery shows: screenshots and saved images, but not camera photos.
 * Camera photos live in `DCIM/Camera/` on every Android camera app worth supporting.
 */
class PhotoRepository(private val context: Context) {
    private val thumbs = object : LruCache<Long, Bitmap>(48 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }

    fun hasAccess() = context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

    /** Every non-camera image, newest first. */
    suspend fun load(): List<Photo> = withContext(Dispatchers.IO) {
        if (!hasAccess()) return@withContext emptyList()
        val cols = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.DATE_ADDED,
            MediaStore.Images.Media.WIDTH,
            MediaStore.Images.Media.HEIGHT,
        )
        val out = ArrayList<Photo>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols,
                "${MediaStore.Images.Media.IS_PENDING} = 0 AND ${MediaStore.Images.Media.IS_TRASHED} = 0", null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(1).orEmpty()
                    if (isCamera(path)) continue
                    // Android records no size for files it can't decode (unsupported or not really images).
                    if (c.getInt(4) <= 0 || c.getInt(5) <= 0) continue
                    val id = c.getLong(0)
                    val taken = c.getLong(2).takeIf { it > 0 } ?: (c.getLong(3) * 1000)
                    out += Photo(
                        id, ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id),
                        path, taken, c.getInt(4), c.getInt(5),
                    )
                }
            }
        }
        out.sortedByDescending { it.taken }
    }

    /** [p]'s thumbnail if it's loaded already. */
    fun cachedThumbnail(p: Photo): Bitmap? = thumbs.get(p.id)

    /** Frees the thumbnails; Gallery loads them again when it shows them. */
    fun clearCache() = thumbs.evictAll()

    suspend fun thumbnail(p: Photo, px: Int): Bitmap? {
        thumbs.get(p.id)?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(p.uri, Size(px, px), null) }.getOrNull()
                ?.also { thumbs.put(p.id, it) }
        }
    }

    /** False when Android can't read the file's format at all, as opposed to a load that failed. */
    suspend fun isSupported(p: Photo): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(p.uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, o) }
            o.outMimeType != null && o.outWidth > 0
        }.getOrDefault(true)
    }

    /** The full image, scaled down to fit [maxPx] on its long side. */
    suspend fun full(p: Photo, maxPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val src = android.graphics.ImageDecoder.createSource(context.contentResolver, p.uri)
            android.graphics.ImageDecoder.decodeBitmap(src) { d, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val scale = maxPx.toFloat() / maxOf(w, h)
                if (scale < 1f) d.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
                d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }.getOrNull()
    }

    companion object {
        /** Shown until the user picks: screenshot folders and the top-level Pictures folder. */
        fun isDefaultAlbum(key: String) = albumName(key).equals("Screenshots", true) || key.trimEnd('/').equals("Pictures", true)

        fun isCamera(path: String) = path.startsWith("DCIM/Camera", ignoreCase = true)

        /** Albums in [photos], biggest first. */
        fun albums(photos: List<Photo>): List<Album> =
            photos.groupingBy { it.album }.eachCount()
                .map { (key, n) -> Album(key, albumName(key), n) }
                .sortedByDescending { it.count }

        /** The folder's own name: `Pictures/Screenshots/` is "Screenshots". */
        fun albumName(key: String) = key.trimEnd('/').substringAfterLast('/').ifEmpty { "Other" }
    }
}

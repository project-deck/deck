package dev.ryly.deck.data

import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * An app's icon, decoded the first time something draws it (see [Icons]). Two refs are equal
 * when they draw the same icon, so reloading the app list doesn't redraw every tile.
 */
class IconRef internal constructor(private val id: String, private val group: String, private val gen: Int, private val loader: () -> Drawable?) {
    /** The icon if it's decoded already, so a tile can draw it at once. */
    fun peek(): Drawable? = Icons.peek(id, group, gen)

    /** The icon, decoding it off the main thread when needed. Null if the app has none. */
    suspend fun get(): Drawable? = peek() ?: withContext(Icons.loading) {
        peek() ?: run {
            if (Icons.slowMs > 0) delay(Icons.slowMs)
            runCatching(loader).getOrNull()?.also { Icons.put(id, group, gen, it) }
        }
    }

    override fun equals(other: Any?) = other is IconRef && other.id == id && other.group == group && other.gen == gen
    override fun hashCode() = (id.hashCode() * 31 + group.hashCode()) * 31 + gen
}

/**
 * Decoded app icons. Icons load when something shows them, stay while there's room, and all go
 * when Deck frees memory in the background ([clear]).
 */
object Icons {
    /** A few at a time: a grid of new icons shouldn't take every IO thread. */
    internal val loading = Dispatchers.IO.limitedParallelism(4)

    private val cache = object : LruCache<String, Drawable>(MAX_BYTES) {
        override fun sizeOf(key: String, value: Drawable) = bytes(value).coerceAtLeast(1)
    }
    /** Per group (a package, or one custom icon): bumped when it changes, so its old icons aren't drawn. */
    private val gens = ConcurrentHashMap<String, Int>()

    /** [id] is unique per icon; [group] is what [invalidate] drops it with. */
    fun ref(id: String, group: String, loader: () -> Drawable?) = IconRef(id, group, gens[group] ?: 0, loader)

    private fun cacheKey(id: String, group: String) = "$group\u0000$id"

    internal fun peek(id: String, group: String, gen: Int): Drawable? =
        if ((gens[group] ?: 0) == gen) cache.get(cacheKey(id, group)) else null

    internal fun put(id: String, group: String, gen: Int, d: Drawable) {
        if ((gens[group] ?: 0) == gen) cache.put(cacheKey(id, group), d)
    }

    /** Forgets [group]'s icons: its app was updated, or a custom icon changed. */
    fun invalidate(group: String) {
        gens.merge(group, 1, Int::plus)
        val prefix = "$group\u0000"
        cache.snapshot().keys.filter { it.startsWith(prefix) }.forEach { cache.remove(it) }
    }

    /** Debug (Settings › About): extra time each icon takes to load. */
    @Volatile var slowMs = 0L

    /** Bumped by [clear] with redraw: icons on screen let go of theirs and load again. */
    var epoch by mutableIntStateOf(0); private set

    /**
     * Frees every decoded icon; they load again when shown. With [redraw], icons already drawn
     * drop theirs too (on their next frame), instead of keeping them until they leave the screen.
     */
    fun clear(redraw: Boolean = false) {
        cache.evictAll()
        if (redraw) epoch++
    }

    private fun bytes(d: Drawable?): Int = when (d) {
        null -> 0
        is BitmapDrawable -> d.bitmap?.allocationByteCount ?: 0
        is AdaptiveIconDrawable -> bytes(d.background) + bytes(d.foreground)
        else -> d.intrinsicWidth.coerceAtLeast(1) * d.intrinsicHeight.coerceAtLeast(1) * 4
    }

    /** Room for a few dozen full-size icons: every tile on Home and a screen or two of All apps. */
    private const val MAX_BYTES = 48 * 1024 * 1024
}

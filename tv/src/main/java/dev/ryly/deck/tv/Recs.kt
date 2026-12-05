package dev.ryly.deck.tv

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.database.Cursor
import android.graphics.BitmapFactory
import android.media.tv.TvContract
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * One thing to watch that an app put on the TV's home screen: from Watch Next (continue watching,
 * next episode, watchlist) or from one of the app's channels.
 */
@Immutable
class Rec(
    /** Unique among all recommendations. */
    val key: String,
    val pkg: String,
    val title: String,
    /** "S2 E4 · Episode title", for an episode. */
    val episode: String?,
    /** The app's short description. */
    val description: String?,
    val image: Uri?,
    /** The image's width over its height, as the app gave it. */
    val aspect: Float,
    /** What opening it starts, as an intent URI; null opens the app. */
    val intent: String?,
    /** How far it's been watched, 0 to 1; null when the app didn't say. */
    val progress: Float?,
    val kind: RecKind,
    /** The name of the app's channel it's on, for [RecKind.CHANNEL]; null when unknown. */
    val channel: String? = null,
) {
    /** From Watch Next, not one of the app's channels. */
    val watchNext get() = kind != RecKind.CHANNEL

    /** The episode, or else the description's first line. */
    val subtitle get() = episode ?: description?.lineSequence()?.firstOrNull()?.takeIf { it.isNotBlank() }
}

/**
 * Where a [Rec] comes from: one of Watch Next's kinds, or an app's channels. Each can be turned off in Settings.
 * [label] names the kind in Settings; [one] names a single one, over it in the Recommendations screen saver.
 */
enum class RecKind(val label: String, val one: String) {
    CONTINUE("Continue watching", "Continue watching"),
    NEXT("Next episodes", "Next episode"),
    NEW("New episodes", "New episode"),
    WATCHLIST("Watchlist", "Watchlist"),
    CHANNEL("Suggestions", "Suggested"),
}

/** A [Rec] with its app, as Home shows it. */
@Immutable
class RecCard(val rec: Rec, val app: TvApp)

/**
 * The recommendations apps publish to Android's TV provider: Watch Next, most recently watched
 * first, then each app's channels, in the app's own order. Home sorts them by app ([TvState.recCards]). Reading
 * other apps' programs needs READ_TV_LISTINGS (Setup); without it only DeckTV's own show, so none.
 */
class TvRecs(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("recs", Context.MODE_PRIVATE)

    /** TV listings access is allowed, in Setup. */
    var hasAccess by mutableStateOf(false)
        private set

    /** Every app's recommendations, in Home's order, before hidden apps are taken out. */
    var all by mutableStateOf<List<Rec>>(emptyList())
        private set

    /** False until the first read is done, so Home doesn't lay out twice at startup. */
    var loaded by mutableStateOf(false)
        private set

    /** Apps whose recommendations are hidden, from their options popup. */
    var hidden by mutableStateOf(prefs.getStringSet(HIDDEN, null)?.toSet() ?: emptySet())
        private set

    /** Asks for TV listings access: set by the activity, which can show Android's permission prompt. */
    var onRequestAccess: () -> Unit = {}

    private var job: Job? = null
    private var pendingChange: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            // Apps write programs in bursts: read once they've settled.
            pendingChange?.cancel()
            pendingChange = scope.launch {
                delay(CHANGE_DELAY)
                refresh()
            }
        }
    }

    fun shows(pkg: String) = pkg !in hidden

    fun setShown(pkg: String, shown: Boolean) {
        hidden = if (shown) hidden - pkg else hidden + pkg
        prefs.edit().putStringSet(HIDDEN, hidden).apply()
    }

    /** Reads them now, and again whenever apps change them, until [stop]. */
    fun start() {
        refresh()
        val cr = context.contentResolver
        runCatching { cr.registerContentObserver(TvContract.WatchNextPrograms.CONTENT_URI, true, observer) }
        runCatching { cr.registerContentObserver(TvContract.PreviewPrograms.CONTENT_URI, true, observer) }
    }

    fun stop() {
        pendingChange?.cancel()
        runCatching { context.contentResolver.unregisterContentObserver(observer) }
    }

    fun refresh() {
        job?.cancel()
        job = scope.launch {
            val access = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED
            val next = if (access) withContext(Dispatchers.IO) { runCatching { query() }.getOrDefault(emptyList()) } else emptyList()
            hasAccess = access
            all = next
            loaded = true
        }
    }

    /** Opens [rec] in its app; if its intent won't start, opens the app instead. */
    fun open(rec: Rec): Boolean {
        val uri = rec.intent ?: return false
        return runCatching {
            val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }.isSuccess
    }

    private fun query(): List<Rec> {
        // Without full access the provider allows no selection or sort order: filter and sort here.
        val watchNext = read(TvContract.WatchNextPrograms.CONTENT_URI, WATCH_NEXT) { c, id, pkg ->
            if (c.int(TvContract.WatchNextPrograms.COLUMN_BROWSABLE) == 0) return@read null
            val kind = when (c.intOrNull(TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE)) {
                TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT -> RecKind.NEXT
                TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_NEW -> RecKind.NEW
                TvContract.WatchNextPrograms.WATCH_NEXT_TYPE_WATCHLIST -> RecKind.WATCHLIST
                else -> RecKind.CONTINUE
            }
            WatchNextRow(rec(c, "w$id", pkg, kind) ?: return@read null, c.long(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS))
        }.sortedByDescending { it.engaged }.map { it.rec }

        val names = channelNames()
        val programs = read(TvContract.PreviewPrograms.CONTENT_URI, PREVIEW) { c, id, pkg ->
            if (c.int(TvContract.PreviewPrograms.COLUMN_BROWSABLE) == 0) return@read null
            val channel = c.long(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID)
            PreviewRow(
                rec(c, "p$id", pkg, RecKind.CHANNEL, names[channel]) ?: return@read null,
                channel,
                c.int(TvContract.PreviewPrograms.COLUMN_WEIGHT),
            )
        }
        // Each app's programs by channel, then by the weight it gave them.
        val byApp = programs.groupBy { it.rec.pkg }.values.flatMap { list ->
            list.sortedWith(compareBy<PreviewRow> { it.channel }.thenByDescending { it.weight }).map { it.rec }
        }

        // Watch Next first, so where the same title is in both, Home keeps the Watch Next one.
        return watchNext + byApp
    }

    /** Every channel's name, by its id. Empty if the provider won't show other apps' channels. */
    private fun channelNames(): Map<Long, String> = runCatching {
        read(TvContract.Channels.CONTENT_URI, CHANNELS) { c, id, _ ->
            c.str(TvContract.Channels.COLUMN_DISPLAY_NAME)?.trim()?.takeIf { it.isNotEmpty() }?.let { id to it }
        }.toMap()
    }.getOrDefault(emptyMap())

    private fun <T> read(uri: Uri, projection: Array<String>, row: (Cursor, Long, String) -> T?): List<T> =
        context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val pkg = c.str(TvContract.BaseTvColumns.COLUMN_PACKAGE_NAME) ?: continue
                    row(c, c.long(TvContract.BaseTvColumns._ID), pkg)?.let(::add)
                }
            }
        }.orEmpty()

    private fun rec(c: Cursor, key: String, pkg: String, kind: RecKind, channel: String? = null): Rec? {
        val title = c.str(TvContract.PreviewPrograms.COLUMN_TITLE)?.takeIf { it.isNotBlank() } ?: return null
        val poster = c.str(TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI)
        val thumb = c.str(TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI)
        val (image, ratio) = when {
            poster != null -> poster to c.intOrNull(TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO)
            thumb != null -> thumb to c.intOrNull(TvContract.PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO)
            else -> null to null
        }
        val duration = c.long(TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS)
        val position = c.long(TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS)
        return Rec(
            key = key,
            pkg = pkg,
            title = title,
            episode = episode(c),
            description = c.str(TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION)?.trim()?.takeIf { it.isNotEmpty() },
            image = image?.let(Uri::parse),
            aspect = aspectOf(ratio),
            intent = c.str(TvContract.PreviewPrograms.COLUMN_INTENT_URI),
            progress = if (duration > 0 && position > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else null,
            kind = kind,
            channel = channel,
        )
    }

    /** "S2 E4 · Episode title" for an episode. */
    private fun episode(c: Cursor): String? {
        val season = c.str(TvContract.PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER)?.takeIf { it.isNotBlank() }
        val episode = c.str(TvContract.PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER)?.takeIf { it.isNotBlank() }
        val name = c.str(TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE)?.takeIf { it.isNotBlank() }
        val number = listOfNotNull(season?.let { "S$it" }, episode?.let { "E$it" }).joinToString(" ").ifEmpty { null }
        return listOfNotNull(number, name).joinToString(" · ").ifEmpty { null }
    }

    private class WatchNextRow(val rec: Rec, val engaged: Long)
    private class PreviewRow(val rec: Rec, val channel: Long, val weight: Int)

    companion object {
        /** Lets DeckTV read other apps' Watch Next and channels. A runtime permission. */
        const val PERMISSION = "android.permission.READ_TV_LISTINGS"

        private const val HIDDEN = "hidden"
        private const val CHANGE_DELAY = 1_000L

        private val COMMON = arrayOf(
            TvContract.BaseTvColumns._ID,
            TvContract.BaseTvColumns.COLUMN_PACKAGE_NAME,
            TvContract.PreviewPrograms.COLUMN_TITLE,
            TvContract.PreviewPrograms.COLUMN_EPISODE_TITLE,
            TvContract.PreviewPrograms.COLUMN_SEASON_DISPLAY_NUMBER,
            TvContract.PreviewPrograms.COLUMN_EPISODE_DISPLAY_NUMBER,
            TvContract.PreviewPrograms.COLUMN_SHORT_DESCRIPTION,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_URI,
            TvContract.PreviewPrograms.COLUMN_POSTER_ART_ASPECT_RATIO,
            TvContract.PreviewPrograms.COLUMN_THUMBNAIL_URI,
            TvContract.PreviewPrograms.COLUMN_THUMBNAIL_ASPECT_RATIO,
            TvContract.PreviewPrograms.COLUMN_INTENT_URI,
            TvContract.PreviewPrograms.COLUMN_DURATION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS,
            TvContract.PreviewPrograms.COLUMN_BROWSABLE,
        )
        private val WATCH_NEXT = COMMON + arrayOf(
            TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS,
            TvContract.WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE,
        )
        private val CHANNELS = arrayOf(
            TvContract.BaseTvColumns._ID,
            TvContract.BaseTvColumns.COLUMN_PACKAGE_NAME,
            TvContract.Channels.COLUMN_DISPLAY_NAME,
        )
        private val PREVIEW = COMMON + arrayOf(TvContract.PreviewPrograms.COLUMN_CHANNEL_ID, TvContract.PreviewPrograms.COLUMN_WEIGHT)

        /** TvContract's movie poster ratio (API 28; the SDK's constant is missing from TvContract). */
        private const val ASPECT_RATIO_MOVIE_POSTER = 5

        /** TvContract's ASPECT_RATIO_* constants as width over height; 16:9 when unknown. */
        private fun aspectOf(ratio: Int?) = when (ratio) {
            TvContract.PreviewPrograms.ASPECT_RATIO_3_2 -> 3f / 2f
            TvContract.PreviewPrograms.ASPECT_RATIO_4_3 -> 4f / 3f
            TvContract.PreviewPrograms.ASPECT_RATIO_1_1 -> 1f
            TvContract.PreviewPrograms.ASPECT_RATIO_2_3 -> 2f / 3f
            ASPECT_RATIO_MOVIE_POSTER -> 1000f / 1441f
            else -> 16f / 9f
        }
    }
}

private fun Cursor.idx(column: String) = getColumnIndex(column)
private fun Cursor.str(column: String) = idx(column).takeIf { it >= 0 && !isNull(it) }?.let(::getString)
private fun Cursor.long(column: String) = idx(column).takeIf { it >= 0 && !isNull(it) }?.let(::getLong) ?: 0L
private fun Cursor.int(column: String) = intOrNull(column) ?: -1
private fun Cursor.intOrNull(column: String) = idx(column).takeIf { it >= 0 && !isNull(it) }?.let(::getInt)

/** Recommendation images, decoded at the size they're drawn. */
private val images = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.asAndroidBitmap().byteCount
}

/** [uri]'s image, at least [width] × [height] px: null while it loads, a failure if it can't. */
@Composable
fun rememberRecImage(uri: Uri?, width: Int, height: Int): Result<ImageBitmap>? {
    val context = LocalContext.current
    val key = "$uri@${width}x$height"
    var image by remember(key) { mutableStateOf(uri?.let { images.get(key) }?.let { Result.success(it) }) }
    LaunchedEffect(key) {
        if (uri == null || image != null || width <= 0 || height <= 0) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { loadImage(context, uri, width, height) }
        loaded?.let { images.put(key, it) }
        image = loaded?.let { Result.success(it) } ?: Result.failure(NoSuchElementException(key))
    }
    return image
}

private fun loadImage(context: Context, uri: Uri, width: Int, height: Int): ImageBitmap? = runCatching {
    val bytes = when (uri.scheme) {
        "https", "http" -> (URL(uri.toString()).openConnection() as HttpURLConnection).run {
            connectTimeout = TIMEOUT
            readTimeout = TIMEOUT
            try { inputStream.use { it.readNBytes(MAX_BYTES) } } finally { disconnect() }
        }
        else -> context.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_BYTES) }
    } ?: return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= width && bounds.outHeight / (sample * 2) >= height) sample *= 2
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()

private const val TIMEOUT = 8_000
private const val MAX_BYTES = 8 * 1024 * 1024

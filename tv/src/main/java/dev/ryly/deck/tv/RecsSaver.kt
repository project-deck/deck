package dev.ryly.deck.tv

import android.graphics.Bitmap
import android.util.LruCache
import androidx.core.graphics.scale
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.TonalPalette
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_movie
import dev.ryly.deck.ui.common.Ico
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlin.random.Random

/**
 * The Recommendations screen saver: apps' recommendations one at a time, filling the screen, in
 * Home's order, the next after [options]' interval. Each shows its art with its kind (or channel),
 * app icon, title, episode and description over it, each as [options] say, in a corner that moves
 * round all four, one per recommendation, so nothing stays lit in one place. Landscape art fills
 * the screen and, if [options] say, drifts slowly in; posters stand on the side away from the text
 * (in the middle with none), over a blurred copy of themselves. The next one's art loads before it
 * shows, so the change never waits on a blank screen.
 *
 * [brightness] darkens all of it. [hideText] fades the text out (the Screen savers screen, while
 * the options are open over it). [hint] shows that OK opens it, small, in the corner across from the text. [onShown] hears of each one as it shows.
 * The scrims, shadows and text take their colors from each one's art.
 */
@Composable
fun RecsSaver(
    cards: List<RecCard>,
    hasAccess: Boolean,
    options: RecsSaverOptions,
    brightness: Float,
    hideText: Boolean = false,
    hint: Boolean = false,
    onShown: (RecCard) -> Unit = {},
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val px = with(LocalDensity.current) { maxWidth.roundToPx() to maxHeight.roundToPx() }
        if (cards.isEmpty()) {
            Empty(if (hasAccess) "No recommendations" else "Needs TV listings access, in Setup")
            return@BoxWithConstraints
        }
        var key by remember { mutableStateOf(cards.first().rec.key) }
        var lastIndex by remember { mutableStateOf(0) }
        var turn by remember { mutableStateOf(0) }
        // The one showing, or the one that took its place if it's gone.
        val index = cards.indexOfFirst { it.rec.key == key }.takeIf { it >= 0 } ?: lastIndex.coerceAtMost(cards.lastIndex)
        val card = cards[index]
        val next = cards[(index + 1) % cards.size]
        // Loads the next one's art now, so it's ready when it shows.
        val nextImage = rememberRecImage(next.rec.image, px.first, px.second)
        val nextArt = nextImage?.getOrNull()
        val nextExtras = rememberArtExtras(nextArt)
        val nextReady by rememberUpdatedState(next.rec.image == null || nextImage != null && (nextArt == null || nextExtras != null))
        val currentNext by rememberUpdatedState(next)

        val interval = options.interval
        val currentCard by rememberUpdatedState(card)
        LaunchedEffect(card.rec.key, interval) {
            key = card.rec.key
            lastIndex = index
            onShown(currentCard)
            if (cards.size < 2) return@LaunchedEffect
            delay(interval.seconds * 1000L)
            snapshotFlow { nextReady }.first { it }
            turn++
            key = currentNext.rec.key
        }

        val textAlpha by animateFloatAsState(if (hideText) 0f else 1f, slow(), label = "text")
        // The next fades in over the last, which stays as it is until it's covered: both fading at
        // once would dip toward black halfway. Its text goes first and the next's comes once its
        // art is nearly in, so the two never cross. By key: the same recommendation read again is
        // a new object, and shouldn't fade.
        AnimatedContent(
            Shown(card, CORNERS[turn % CORNERS.size], turn),
            transitionSpec = {
                (EnterTransition.None togetherWith ExitTransition.KeepUntilTransitionsFinished)
                    .apply { targetContentZIndex = targetState.turn.toFloat() }
                    .using(null)
            },
            contentKey = { it.card.rec.key },
            label = "rec",
        ) { shown ->
            // Fades each thing it draws, not the whole as one layer: that would draw it all again,
            // off screen, every frame of the fade, too slow on the TV.
            val alpha by transition.animateFloat({ tween(CHANGE_MS, easing = EaseInOut) }, label = "in") {
                if (it == EnterExitState.PreEnter) 0f else 1f
            }
            val art = Modifier.graphicsLayer {
                this.alpha = alpha
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            val text = Modifier.animateEnterExit(
                enter = fadeIn(tween(TEXT_IN_MS, delayMillis = CHANGE_MS - TEXT_IN_MS / 2, easing = EaseInOut)),
                exit = fadeOut(tween(TEXT_OUT_MS, easing = EaseInOut)),
            )
            Slide(shown.card, shown.corner, px.first, px.second, options, art, text, textAlpha, hint)
        }
        if (brightness < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - brightness)))
    }
}

/**
 * A recommendation on screen, the corner its text is in, and how many came before it (later ones on
 * top). Equal by value: it's made again on every recomposition, and AnimatedContent drops the one
 * leaving at once if it can't find it again by equality, cutting to black.
 */
private data class Shown(val card: RecCard, val corner: Alignment, val turn: Int)

/** Where the text goes, in turn: each corner after the one across from the last. */
private val CORNERS = listOf(Alignment.BottomStart, Alignment.TopEnd, Alignment.BottomEnd, Alignment.TopStart)

private val Alignment.atEnd get() = this == Alignment.TopEnd || this == Alignment.BottomEnd
/** The corner diagonally across from this one. */
private val Alignment.across get() = when (this) {
    Alignment.BottomStart -> Alignment.TopEnd
    Alignment.TopEnd -> Alignment.BottomStart
    Alignment.BottomEnd -> Alignment.TopStart
    else -> Alignment.BottomEnd
}

private val Alignment.atTop get() = this == Alignment.TopStart || this == Alignment.TopEnd

/**
 * One recommendation, full screen: its art, and its text in [corner] over a scrim, if it has any.
 * [art] fades all but the text in; [text] fades the text in and out on its own.
 */
@Composable
private fun Slide(
    card: RecCard,
    corner: Alignment,
    width: Int,
    height: Int,
    options: RecsSaverOptions,
    art: Modifier,
    text: Modifier,
    textAlpha: Float,
    hint: Boolean,
) {
    val loaded = rememberRecImage(card.rec.image, width, height)
    val image = loaded?.getOrNull()
    val extras = rememberArtExtras(image)
    val seed = extras?.seed ?: card.app.seed
    val colors = remember(seed) { artColors(seed) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(art)) {
            when {
                // Still loading: nothing yet, rather than the stand-in below.
                card.rec.image != null && (loaded == null || image != null && extras == null) -> {}
                image == null || extras == null -> {
                    val (container, _) = tileColors(card.app.seed)
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(container, Color.Black))))
                }
                card.rec.aspect >= WIDE -> Wide(image, options.interval, options.zoom)
                else -> Poster(
                    image, extras.backdrop, card.rec.aspect,
                    when {
                        !options.text -> Alignment.Center
                        corner.atEnd -> Alignment.CenterStart
                        else -> Alignment.CenterEnd
                    },
                )
            }
            if (options.text) Scrims(corner, colors.shade)
        }
        Info(card, corner, options, colors, Modifier.align(corner).then(text).graphicsLayer { alpha = textAlpha })
        if (hint) {
            OpenHint(
                colors,
                Modifier.align(corner.across).padding(horizontal = SIDE, vertical = TOP).then(text).graphicsLayer { alpha = textAlpha },
            )
        }
    }
}

/**
 * Darker toward the text's [corner], in [dark]. Each covers only the part of the screen it darkens:
 * the TV is slow to fill the whole screen, and two slides draw at once while they change.
 */
@Composable
private fun BoxScope.Scrims(corner: Alignment, dark: Color) {
    val side = if (corner.atEnd) {
        Brush.horizontalGradient(0f to Color.Transparent, 1f to dark.copy(alpha = 0.75f))
    } else {
        Brush.horizontalGradient(0f to dark.copy(alpha = 0.75f), 1f to Color.Transparent)
    }
    val edge = if (corner.atTop) {
        Brush.verticalGradient(0f to dark.copy(alpha = 0.85f), 1f to Color.Transparent)
    } else {
        Brush.verticalGradient(0f to Color.Transparent, 1f to dark.copy(alpha = 0.85f))
    }
    Box(
        Modifier.fillMaxHeight().fillMaxWidth(0.65f)
            .align(if (corner.atEnd) Alignment.CenterEnd else Alignment.CenterStart).background(side),
    )
    Box(
        Modifier.fillMaxWidth().fillMaxHeight(0.6f)
            .align(if (corner.atTop) Alignment.TopCenter else Alignment.BottomCenter).background(edge),
    )
}

/**
 * Landscape art, filling the screen; with [drift], slowly drifting in, toward a corner picked at
 * random, so no part of the screen stays the same for long.
 */
@Composable
private fun Wide(image: ImageBitmap, interval: RecsInterval, drift: Boolean) {
    val zoom = remember { Animatable(1f) }
    val origin = remember { TransformOrigin(Random.nextFloat(), Random.nextFloat()) }
    LaunchedEffect(drift) {
        if (!drift) return@LaunchedEffect zoom.snapTo(1f)
        zoom.animateTo(ZOOM, tween(interval.seconds * 1000 + CHANGE_MS * 2, easing = LinearEasing))
    }
    Image(
        image, null,
        Modifier.fillMaxSize().graphicsLayer {
            scaleX = zoom.value
            scaleY = zoom.value
            transformOrigin = origin
        },
        contentScale = ContentScale.Crop,
    )
}

/** A poster or square art: whole, at [side], over [backdrop], its dim, blurred copy, filling the screen. */
@Composable
private fun Poster(image: ImageBitmap, backdrop: ImageBitmap, aspect: Float, side: Alignment) {
    Image(backdrop, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    // Clear of the hint, which can be in a corner on the poster's side.
    Box(Modifier.fillMaxSize().padding(horizontal = SIDE * 2, vertical = TOP * 2 + 8.dp), contentAlignment = side) {
        Image(
            image, null,
            Modifier.fillMaxHeight().aspectRatio(aspect).clip(TILE_SHAPE),
            contentScale = ContentScale.Crop,
        )
    }
}

/**
 * Its app icon and kind (or channel), title, episode, description, how far it's been watched,
 * lined up with [corner]'s side: the parts [options] show. The episode and how far it's been
 * watched go with the title.
 */
@Composable
private fun Info(card: RecCard, corner: Alignment, options: RecsSaverOptions, colors: ArtColors, modifier: Modifier) {
    val shadow = Shadow(colors.shade.copy(alpha = 0.7f), blurRadius = 16f)
    val type = MaterialTheme.typography.let {
        it.copy(
            titleMedium = it.titleMedium.copy(shadow = shadow),
            displaySmall = it.displaySmall.copy(shadow = shadow),
            titleLarge = it.titleLarge.copy(shadow = shadow),
            bodyLarge = it.bodyLarge.copy(shadow = shadow),
        )
    }
    val rec = card.rec
    val end = corner.atEnd
    val align = if (end) TextAlign.End else TextAlign.Start
    val label = rec.channel?.takeIf { rec.kind == RecKind.CHANNEL } ?: rec.kind.one
    Column(
        modifier
            .padding(horizontal = SIDE * 1.5f, vertical = TOP * 2)
            .widthIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = if (end) Alignment.End else Alignment.Start,
    ) {
        if (options.label) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                card.app.icon?.let { Image(it, null, Modifier.size(28.dp).clip(RoundedIcon)) }
                Spacer(Modifier.width(10.dp))
                Text(
                    label, style = type.titleMedium, color = colors.soft,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (options.title) {
            Text(
                rec.title, style = type.displaySmall, color = colors.text, textAlign = align,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        rec.episode?.takeIf { options.title }?.let {
            Text(
                it, style = type.titleLarge, color = colors.text.copy(alpha = 0.9f), textAlign = align,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        rec.description?.takeIf { options.description && it != rec.episode }?.let {
            Text(
                it, style = type.bodyLarge, color = colors.soft.copy(alpha = 0.85f), textAlign = align,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
        rec.progress?.takeIf { options.title }?.let { p ->
            Box(
                Modifier.padding(top = 4.dp).width(240.dp).height(4.dp).clip(CircleShape)
                    .background(colors.text.copy(alpha = 0.3f)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(colors.accent))
            }
        }
    }
}

/**
 * That OK opens it: faint and small, so it doesn't draw the eye. A soft shadow keeps it readable
 * where it's over bright art with no scrim under it.
 */
@Composable
private fun OpenHint(colors: ArtColors, modifier: Modifier) {
    val color = colors.text.copy(alpha = 0.45f)
    val style = MaterialTheme.typography.labelMedium.copy(shadow = Shadow(colors.shade.copy(alpha = 0.7f), blurRadius = 8f))
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "OK", style = style, color = color,
            modifier = Modifier.border(1.dp, color, CircleShape).padding(horizontal = 7.dp, vertical = 1.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text("Open", style = style, color = color)
    }
}

/**
 * Colors from a recommendation's art, the way Material You takes them from a wallpaper: [shade], a
 * near-black in its hue for the scrims and shadows; [text] and [soft], whites tinted toward it;
 * [accent], a light, brighter tone of it for the progress bar. Gray art gives plain grays.
 */
private class ArtColors(val shade: Color, val text: Color, val soft: Color, val accent: Color)

private fun artColors(seed: Int): ArtColors {
    val hct = Hct.fromInt(seed)
    val deep = TonalPalette.fromHueAndChroma(hct.hue, hct.chroma.coerceAtMost(40.0))
    val light = TonalPalette.fromHueAndChroma(hct.hue, hct.chroma.coerceAtMost(16.0))
    return ArtColors(Color(deep.tone(6)), Color(light.tone(97)), Color(light.tone(85)), Color(deep.tone(80)))
}

/**
 * What the saver takes from a recommendation's art: its [seed] color ([seedOf]), and [backdrop], a
 * tiny, blurred copy to fill the screen behind a poster. Blurring the full art as it's drawn would
 * redo the blur every frame it fades, too slow for the TV.
 */
private class ArtExtras(val seed: Int, val backdrop: ImageBitmap)

/** By image: the same image object comes back from the image cache. */
private val extrasCache = LruCache<ImageBitmap, ArtExtras>(32)

/** [image]'s [ArtExtras]: null while they're worked out, off the main thread, or with no image. */
@Composable
private fun rememberArtExtras(image: ImageBitmap?): ArtExtras? {
    var extras by remember(image) { mutableStateOf(image?.let { extrasCache.get(it) }) }
    LaunchedEffect(image) {
        if (image == null || extras != null) return@LaunchedEffect
        extras = withContext(Dispatchers.Default) {
            val bitmap = image.asAndroidBitmap()
            ArtExtras(seedOf(bitmap), backdropOf(bitmap))
        }.also { extrasCache.put(image, it) }
    }
    return extras
}

/**
 * [image] shrunk to [BACKDROP_PX] wide, blurred and dimmed by half; drawn stretched to fill the
 * screen, it's soft all over. Opaque, dim in its own pixels, so the slide before doesn't show
 * through it while they change.
 */
private fun backdropOf(image: Bitmap): ImageBitmap {
    val w = BACKDROP_PX
    val h = (BACKDROP_PX * image.height / image.width.coerceAtLeast(1)).coerceAtLeast(1)
    val px = IntArray(w * h).also { image.scale(w, h).getPixels(it, 0, w, 0, 0, w, h) }
    val spare = IntArray(px.size)
    // Three box blurs come close to a Gaussian one.
    repeat(3) {
        boxBlur(px, spare, w, h, across = true)
        boxBlur(spare, px, w, h, across = false)
    }
    for (i in px.indices) {
        val c = px[i]
        px[i] = (0xFF shl 24) or ((c shr 17 and 0x7F) shl 16) or ((c shr 9 and 0x7F) shl 8) or (c shr 1 and 0x7F)
    }
    return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** Each pixel of [from] averaged with its [BLUR_PX] neighbors each side, along rows ([across]) or columns, into [to]. */
private fun boxBlur(from: IntArray, to: IntArray, w: Int, h: Int, across: Boolean) {
    val length = if (across) w else h
    val lines = if (across) h else w
    val n = BLUR_PX * 2 + 1
    for (line in 0 until lines) {
        for (i in 0 until length) {
            var a = 0; var r = 0; var g = 0; var b = 0
            for (k in -BLUR_PX..BLUR_PX) {
                val j = (i + k).coerceIn(0, length - 1)
                val c = from[if (across) line * w + j else j * w + line]
                a += c ushr 24; r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
            }
            to[if (across) line * w + i else i * w + line] = (a / n shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
        }
    }
}

/** How wide a poster's backdrop is, before it's stretched to fill the screen. */
private const val BACKDROP_PX = 48
/** How far each of its box blurs reaches, in its own pixels. */
private const val BLUR_PX = 2

/** No recommendations to show: why, in the middle. */
@Composable
private fun Empty(line: String) {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ico(Res.drawable.ic_g_movie, tint = Color.White.copy(alpha = 0.3f), size = 64.dp)
        Spacer(Modifier.height(12.dp))
        Text(line, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.3f))
    }
}

/** App icons are drawn with their own shape; this only softens square ones. */
private val RoundedIcon = RoundedCornerShape(6.dp)

/** Art at least this wide for its height fills the screen; narrower is shown as a poster. */
private const val WIDE = 1.3f
/** How far landscape art drifts in while it shows. */
private const val ZOOM = 1.08f
/** The next one's art fading in over the last: slow, on a big screen. */
private const val CHANGE_MS = 2000
/** The last one's text fading out, as the next's art starts to. */
private const val TEXT_OUT_MS = 600
/** The next one's text fading in, from when its art is three quarters in. */
private const val TEXT_IN_MS = 1000

package dev.ryly.deck.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_movie
import dev.ryly.deck.ui.common.Ico
import kotlinx.coroutines.delay
import kotlin.random.Random

/**
 * The Recommendations screen saver: apps' recommendations one at a time, filling the screen, in
 * Home's order, the next after [interval]. Each shows its art with its kind, app icon, title,
 * episode and description over it, bottom left. Landscape art fills the screen and drifts slowly in;
 * posters stand on the right over a blurred copy of themselves. The next one's art loads before
 * it shows, so the change never waits on a blank screen.
 *
 * [brightness] darkens all of it. [hideText] fades the text out (the Screen savers screen, while
 * the options are open over it).
 */
@Composable
fun RecsSaver(
    cards: List<RecCard>,
    hasAccess: Boolean,
    interval: RecsInterval,
    brightness: Float,
    hideText: Boolean = false,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val px = with(LocalDensity.current) { maxWidth.roundToPx() to maxHeight.roundToPx() }
        if (cards.isEmpty()) {
            Empty(if (hasAccess) "No recommendations" else "Needs TV listings access, in Setup")
            return@BoxWithConstraints
        }
        var key by remember { mutableStateOf(cards.first().rec.key) }
        var lastIndex by remember { mutableStateOf(0) }
        // The one showing, or the one that took its place if it's gone.
        val index = cards.indexOfFirst { it.rec.key == key }.takeIf { it >= 0 } ?: lastIndex.coerceAtMost(cards.lastIndex)
        val card = cards[index]
        val next = cards[(index + 1) % cards.size]
        // Loads the next one's art now, so it's ready when it shows.
        val nextImage = rememberRecImage(next.rec.image, px.first, px.second)
        val nextReady by rememberUpdatedState(next.rec.image == null || nextImage != null)
        val currentNext by rememberUpdatedState(next)

        LaunchedEffect(card.rec.key, interval) {
            key = card.rec.key
            lastIndex = index
            if (cards.size < 2) return@LaunchedEffect
            delay(interval.seconds * 1000L)
            snapshotFlow { nextReady }.collect { ready -> if (ready) key = currentNext.rec.key }
        }

        val textAlpha by animateFloatAsState(if (hideText) 0f else 1f, slow(), label = "text")
        // By key: the same recommendation read again is a new object, and shouldn't fade.
        AnimatedContent(
            card,
            transitionSpec = { (fadeIn(tween(CHANGE_MS)) togetherWith fadeOut(tween(CHANGE_MS))).using(null) },
            contentKey = { it.rec.key },
            label = "rec",
        ) { shown ->
            Slide(shown, px.first, px.second, interval, textAlpha)
        }
        if (brightness < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - brightness)))
    }
}

/** One recommendation, full screen: its art, a scrim, and its text. */
@Composable
private fun Slide(card: RecCard, width: Int, height: Int, interval: RecsInterval, textAlpha: Float) {
    val image = rememberRecImage(card.rec.image, width, height)?.getOrNull()
    Box(Modifier.fillMaxSize()) {
        when {
            image == null -> {
                val (container, _) = tileColors(card.app.seed)
                Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(container, Color.Black))))
            }
            card.rec.aspect >= WIDE -> Wide(image, interval)
            else -> Poster(image, card.rec.aspect)
        }
        // Darker to the bottom left, under the text.
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.65f to Color.Transparent),
            ),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)),
            ),
        )
        Info(card, Modifier.align(Alignment.BottomStart).graphicsLayer { alpha = textAlpha })
    }
}

/**
 * Landscape art, filling the screen and slowly drifting in, toward a corner picked at random,
 * so no part of the screen stays the same for long.
 */
@Composable
private fun Wide(image: ImageBitmap, interval: RecsInterval) {
    val zoom = remember { Animatable(1f) }
    val origin = remember { TransformOrigin(Random.nextFloat(), Random.nextFloat()) }
    LaunchedEffect(Unit) {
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

/** A poster or square art: whole, on the right, over a dim, blurred copy that fills the screen. */
@Composable
private fun Poster(image: ImageBitmap, aspect: Float) {
    Image(
        image, null,
        Modifier.fillMaxSize().blur(48.dp).graphicsLayer { alpha = 0.5f },
        contentScale = ContentScale.Crop,
    )
    Box(Modifier.fillMaxSize().padding(horizontal = SIDE * 2, vertical = TOP * 2), contentAlignment = Alignment.CenterEnd) {
        Image(
            image, null,
            Modifier.fillMaxHeight().aspectRatio(aspect).clip(TILE_SHAPE),
            contentScale = ContentScale.Crop,
        )
    }
}

/** Its kind and app icon, title, episode, description, and how far it's been watched. */
@Composable
private fun Info(card: RecCard, modifier: Modifier) {
    val type = MaterialTheme.typography
    val rec = card.rec
    Column(
        modifier.padding(start = SIDE * 1.5f, bottom = TOP * 2, end = SIDE).widthIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            card.app.icon?.let { Image(it, null, Modifier.size(28.dp).clip(RoundedIcon)) }
            Spacer(Modifier.width(10.dp))
            Text(rec.kind.one, style = type.titleMedium, color = Color.White.copy(alpha = 0.8f))
        }
        Text(rec.title, style = type.displaySmall, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        rec.episode?.let {
            Text(it, style = type.titleLarge, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        rec.description?.takeIf { it != rec.episode }?.let {
            Text(it, style = type.bodyLarge, color = Color.White.copy(alpha = 0.7f), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        rec.progress?.let { p ->
            Box(
                Modifier.padding(top = 4.dp).width(240.dp).height(4.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.3f)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(p).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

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
/** The crossfade from one to the next: slow, on a big screen. */
private const val CHANGE_MS = 1500

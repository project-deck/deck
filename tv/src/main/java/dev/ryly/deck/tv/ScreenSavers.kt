package dev.ryly.deck.tv

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_g_ac_unit
import dev.ryly.deck.res.ic_g_auto_awesome
import dev.ryly.deck.res.ic_g_brush
import dev.ryly.deck.res.ic_g_bubble_chart
import dev.ryly.deck.res.ic_g_check_circle
import dev.ryly.deck.res.ic_g_diamond
import dev.ryly.deck.res.ic_g_gesture
import dev.ryly.deck.res.ic_g_local_fire_department
import dev.ryly.deck.res.ic_g_movie
import dev.ryly.deck.res.ic_g_nightlight
import dev.ryly.deck.res.ic_g_stream
import dev.ryly.deck.res.ic_g_tv
import dev.ryly.deck.res.ic_g_water_drop
import dev.ryly.deck.res.ic_palette
import dev.ryly.deck.res.ic_schedule
import dev.ryly.deck.res.ic_settings
import dev.ryly.deck.ui.common.ChoiceRow
import dev.ryly.deck.ui.common.HUE_MAX
import dev.ryly.deck.ui.common.HUE_STOPS
import dev.ryly.deck.ui.common.HueRow
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.SliderRow
import dev.ryly.deck.ui.common.SwitchRow
import dev.ryly.deck.ui.common.focusRing
import dev.ryly.deck.ui.common.rememberShowAhead
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import java.util.Locale
import kotlin.math.hypot
import kotlin.random.Random

// The screen savers: DeckTV's Clock (every other one is in its own file, named after it), and the Screen savers screen
// that picks them and sets their options over a full-screen preview.

internal val Saver.icon: DrawableResource
    get() = when (this) {
        Saver.CLOCK -> Res.drawable.ic_schedule
        Saver.RIBBONS -> Res.drawable.ic_g_gesture
        Saver.FIREPLACE -> Res.drawable.ic_g_local_fire_department
        Saver.STARFIELD -> Res.drawable.ic_g_auto_awesome
        Saver.BUBBLES -> Res.drawable.ic_g_bubble_chart
        Saver.LAVA_LAMP -> Res.drawable.ic_g_water_drop
        Saver.DRIFT -> Res.drawable.ic_g_stream
        Saver.FIREFLIES -> Res.drawable.ic_g_nightlight
        Saver.SNOWFALL -> Res.drawable.ic_g_ac_unit
        Saver.MESH_GRADIENT -> Res.drawable.ic_palette
        Saver.HARMONOGRAPH -> Res.drawable.ic_g_brush
        Saver.MYSTIFY -> Res.drawable.ic_g_diamond
        Saver.RECS -> Res.drawable.ic_g_movie
        Saver.SYSTEM -> Res.drawable.ic_g_tv
    }

/** Google TV's own screen saver has no options DeckTV can set or open. */
private val Saver.hasOptions get() = this != Saver.SYSTEM

/** Large moves (the row sliding away, the clock changing place) are slow and ease in and out on a TV. */
internal fun <T> slow() = tween<T>(600, easing = EaseInOutCubic)

// --- Clock ---------------------------------------------------------------------------------

/** Where the Color slider's white starts, before the hues; anything below 0 is white. */
private const val WHITE_START = -40f

/** White, then every hue, with a hard edge between them. */
private val CLOCK_TRACK: Brush = run {
    val white = -WHITE_START / (HUE_MAX - WHITE_START)
    val hues = HUE_STOPS.mapIndexed { i, c -> (white + (1f - white) * i / HUE_STOPS.lastIndex) to c }
    Brush.horizontalGradient(*(listOf(0f to Color.White, white to Color.White) + hues).toTypedArray())
}

/** The clock's color at full brightness: white, or a light tint of [hue]. */
internal fun clockTint(hue: Float): Color = if (hue < 0f) Color.White else Color(Hct.from(hue.toDouble(), 48.0, 78.0).toInt())

/** The time, and the date under it if [ClockOptions.date] is on, in [color]. */
@Composable
private fun ClockFace(o: ClockOptions, color: Color, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Clock(big = o.size.big, small = o.size.small, color = color)
        if (o.date) {
            val context = LocalContext.current
            val now by produceState(System.currentTimeMillis()) {
                while (true) {
                    value = System.currentTimeMillis()
                    delay(60_000 - System.currentTimeMillis() % 60_000)
                }
            }
            val pattern = remember(context) { DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd") }
            Text(DateFormat.format(pattern, now).toString(), fontSize = o.size.small, fontWeight = FontWeight.Medium, color = color)
        }
    }
}

/** Whether [this] draws over DeckTV with no opaque backdrop of its own. */
private fun Saver.isTransparent(s: TvSettings) = when (this) {
    Saver.BUBBLES -> true
    Saver.FIREFLIES -> s.fireflies.scene == FireflyScene.TRANSPARENT
    Saver.SNOWFALL -> s.snowfall.scene == SnowfallScene.TRANSPARENT
    else -> false
}

/**
 * DeckTV's own screen saver, [saver]. Any button wakes it (MainActivity), and that press does nothing else.
 * Transparent ones (Bubbles, and Fireflies or Snowfall set to Transparent) let DeckTV show under them,
 * darkened by Settings' [TvSettings.saverDim]. [onCovers] hears whether it's fully in and hides
 * everything under it, so DeckTV can stop drawing what's under it.
 */
@Composable
fun BoxScope.Blank(visible: Boolean, saver: Saver, state: TvState, onCovers: (Boolean) -> Unit = {}) {
    val s = state.settings
    AnimatedVisibility(visible, enter = fadeIn(tween(1000)), exit = fadeOut(tween(200))) {
        val shown = if (saver == Saver.SYSTEM) Saver.CLOCK else saver
        val covers = !shown.isTransparent(s) &&
            transition.currentState == EnterExitState.Visible && transition.targetState == EnterExitState.Visible
        DisposableEffect(covers) {
            onCovers(covers)
            onDispose { onCovers(false) }
        }
        Box(Modifier.fillMaxSize()) {
            if (shown.isTransparent(s) && s.saverDim > 0f) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = s.saverDim)))
            }
            SaverView(shown, state)
        }
    }
}

/**
 * [saver], full screen, at Settings' Brightness ([b]). [preview] is the Screen savers screen's:
 * Bubbles fills up faster, and the clocks move to the top while [top].
 */
@Composable
private fun SaverView(saver: Saver, state: TvState, preview: Boolean = false, top: Boolean = false) {
    val s = state.settings
    val b = s.saverBrightness
    when (saver) {
        Saver.CLOCK -> ClockSaver(s, b, preview, top)
        Saver.RIBBONS -> Ribbons(s.ribbons.run { copy(brightness = brightness * b) })
        Saver.FIREPLACE -> Fireplace(s.fireplace.run { copy(brightness = brightness * b) })
        Saver.STARFIELD -> Starfield(s.starfield.run { copy(brightness = brightness * b) })
        Saver.BUBBLES -> s.bubbles.run { copy(brightness = brightness * b) }.let {
            if (preview) Bubbles(it, fillSeconds = PREVIEW_FILL) else Bubbles(it)
        }
        Saver.LAVA_LAMP -> LavaLamp(s.lavaLamp.run { copy(brightness = brightness * b) })
        Saver.DRIFT -> Drift(s.drift.run { copy(brightness = brightness * b) })
        Saver.FIREFLIES -> Fireflies(s.fireflies.run { copy(brightness = brightness * b) }, gradual = !preview)
        Saver.SNOWFALL -> Snowfall(s.snowfall.run { copy(brightness = brightness * b) }, gradual = !preview)
        Saver.MESH_GRADIENT -> MeshGradient(s.meshGradient.run { copy(brightness = brightness * b) })
        Saver.HARMONOGRAPH -> Harmonograph(s.harmonograph.run { copy(brightness = brightness * b) })
        Saver.MYSTIFY -> Mystify(s.mystify.run { copy(brightness = brightness * b) })
        Saver.RECS -> RecsSaver(
            state.allRecs, state.recs.hasAccess, s.recsSaver, b,
            hideText = top,
            // Not in the Screen savers screen, where OK picks the screen saver.
            hint = !preview && s.recsSaver.opens,
            onShown = { if (!preview) state.saverRec = it },
        )
        Saver.SYSTEM -> SystemPreview()
    }
}

/** DeckTV's Clock screen saver, in its [ClockOptions.type], at brightness [b]; in the Screen savers screen while [preview]. */
@Composable
private fun ClockSaver(s: TvSettings, b: Float, preview: Boolean, top: Boolean) {
    val o = s.clock
    val digital = o.copy(brightness = o.brightness * b)
    val words = s.wordClock.run { copy(brightness = brightness * b) }
    val flaps = s.splitFlap.run { copy(brightness = brightness * b) }
    if (preview) {
        Crossfade(o.type, animationSpec = MaterialTheme.motionScheme.slowEffectsSpec(), label = "clockType") { type ->
            when (type) {
                ClockType.DIGITAL -> DigitalPreview(digital, top)
                ClockType.WORDS -> WordClockPreview(words, o.position, top)
                ClockType.SPLIT_FLAP -> SplitFlapPreview(flaps, o.position, top)
            }
        }
    } else {
        when (o.type) {
            ClockType.DIGITAL -> DigitalClock(digital)
            ClockType.WORDS -> WordClockSaver(words, o.position)
            ClockType.SPLIT_FLAP -> SplitFlap(flaps, o.position)
        }
    }
}

/** The Digital clock: black, with the clock moving every minute so it doesn't burn in. */
@Composable
private fun DigitalClock(o: ClockOptions) {
    // A new random color each time it starts: this is forgotten while it's hidden.
    val hue = remember { if (o.customColor) o.hue else Random.nextFloat() * 360f }
    var spot by remember { mutableStateOf(o.position.nextSpot(null)) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000 - System.currentTimeMillis() % 60_000)
            spot = o.position.nextSpot(spot)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = SIDE, vertical = TOP)) {
        AnimatedContent(
            spot,
            Modifier.fillMaxSize(),
            transitionSpec = { fadeIn(tween(1500)) togetherWith fadeOut(tween(1500)) },
            label = "clock",
        ) { s ->
            Box(Modifier.fillMaxSize()) {
                ClockFace(o, clockTint(hue).copy(alpha = o.brightness), Modifier.align(s))
            }
        }
    }
}

/** How far, in alignment bias, a fixed Position shifts the clock each minute: a few dozen dp on the TV. */
private const val SHIFT_X = 0.06f
private const val SHIFT_Y = 0.12f

/**
 * The clock's next spot after [prev] (null when it starts): for Random, anywhere well away from it,
 * so lit pixels don't land on the same place twice in a row; otherwise near this Position, shifted
 * a little, and only inward from the screen's edges.
 */
internal fun ClockPosition.nextSpot(prev: BiasAlignment?): BiasAlignment {
    if (this != ClockPosition.RANDOM) return BiasAlignment(shift(x, SHIFT_X), shift(y, SHIFT_Y))
    repeat(12) {
        val x = Random.nextFloat() * 2f - 1f
        val y = Random.nextFloat() * 2f - 1f
        if (prev == null || hypot(x - prev.horizontalBias, y - prev.verticalBias) >= 0.45f) return BiasAlignment(x, y)
    }
    return BiasAlignment(-prev!!.horizontalBias, -prev.verticalBias)
}

private fun shift(anchor: Float, by: Float): Float = when {
    anchor < 0f -> anchor + Random.nextFloat() * by * 2f
    anchor > 0f -> anchor - Random.nextFloat() * by * 2f
    else -> (Random.nextFloat() * 2f - 1f) * by
}

/** Where a clock preview sits across the screen for [position]: its column, or the middle for Random. */
internal fun previewX(position: ClockPosition) = if (position == ClockPosition.RANDOM) 0f else position.x

/**
 * The Digital clock in the Screen savers screen: in the middle, or at the top while its options are
 * open under it. Without Custom color, it shows a new color every few seconds.
 */
@Composable
private fun DigitalPreview(o: ClockOptions, top: Boolean) {
    var randomHue by remember { mutableFloatStateOf(Random.nextFloat() * 360f) }
    LaunchedEffect(o.customColor) {
        while (!o.customColor) {
            delay(3000)
            randomHue = Random.nextFloat() * 360f
        }
    }
    val tint by animateColorAsState(clockTint(if (o.customColor) o.hue else randomHue), tween(800), label = "tint")
    val y by animateFloatAsState(if (top) -1f else 0f, slow(), label = "y")
    val x by animateFloatAsState(previewX(o.position), slow(), label = "x")
    Box(Modifier.fillMaxSize().background(Color.Black).padding(horizontal = SIDE, vertical = TOP)) {
        ClockFace(o, tint.copy(alpha = o.brightness), Modifier.align(BiasAlignment(x, y)))
    }
}

/** Google TV's screen saver can't be drawn here: its icon and name instead. */
@Composable
private fun SystemPreview() {
    Column(
        Modifier.fillMaxSize().background(Color.Black),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Ico(Res.drawable.ic_g_tv, tint = Color.White.copy(alpha = 0.3f), size = 64.dp)
        Spacer(Modifier.height(12.dp))
        Text("Google TV's screen saver", style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.3f))
    }
}

/** The Clock's Type and Position, then its type's own options. */
@Composable
private fun ClockOptionsList(s: TvSettings) {
    val o = s.clock
    Translucent { ChoiceRow("Type", ClockType.entries.map { it to it.label }, o.type) { s.updateClock(o.copy(type = it)) } }
    Translucent {
        ChoiceRow("Position", ClockPosition.entries.map { it to it.label }, o.position) { s.updateClock(o.copy(position = it)) }
    }
    when (o.type) {
        ClockType.DIGITAL -> DigitalOptionsList(o, s::updateClock)
        ClockType.WORDS -> WordClockOptionsList(s.wordClock, s::updateWordClock)
        ClockType.SPLIT_FLAP -> SplitFlapOptionsList(s.splitFlap, s::updateSplitFlap)
    }
}

@Composable
private fun DigitalOptionsList(o: ClockOptions, change: (ClockOptions) -> Unit) {
    ColorRows(o.customColor, o.hue, { change(o.copy(customColor = it)) }) { change(o.copy(hue = it)) }
    Translucent { ChoiceRow("Size", ClockSize.entries.map { it to it.label }, o.size) { change(o.copy(size = it)) } }
    Translucent { SwitchRow("Date", o.date) { change(o.copy(date = it)) } }
}

@Composable
private fun WordClockOptionsList(o: WordClockOptions, change: (WordClockOptions) -> Unit) {
    Translucent { ChoiceRow("Style", WordClockStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    ColorRows(o.customColor, o.hue, { change(o.copy(customColor = it)) }) { change(o.copy(hue = it)) }
    Translucent { ChoiceRow("Size", WordClockSize.entries.map { it to it.label }, o.size) { change(o.copy(size = it)) } }
    Translucent { SwitchRow("Minute dots", o.dots) { change(o.copy(dots = it)) } }
}

/**
 * Custom color, and under it the Color slider while it's on: white (or clear) and then every hue.
 * Off, the screen saver picks its colors at random.
 */
@Composable
private fun ColorRows(custom: Boolean, hue: Float, setCustom: (Boolean) -> Unit, setHue: (Float) -> Unit) {
    Translucent { SwitchRow("Custom color", custom, onChange = setCustom) }
    if (custom) {
        Translucent {
            HueRow(hue.coerceIn(WHITE_START, HUE_MAX), title = "Color", range = WHITE_START..HUE_MAX, track = CLOCK_TRACK, onChange = setHue)
        }
    }
}

@Composable
private fun RibbonOptionsList(o: RibbonOptions, change: (RibbonOptions) -> Unit) {
    Translucent { ChoiceRow("Style", RibbonStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Ribbons", RibbonOptions.COUNTS.map { it to "$it" }, o.count) { change(o.copy(count = it)) } }
}

@Composable
private fun FireplaceOptionsList(o: FireplaceOptions, change: (FireplaceOptions) -> Unit) {
    Translucent { ChoiceRow("Style", FireplaceStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Color", FireplaceColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Size", FireplaceSize.entries.map { it to it.label }, o.size) { change(o.copy(size = it)) } }
}

@Composable
private fun StarfieldOptionsList(o: StarfieldOptions, change: (StarfieldOptions) -> Unit) {
    Translucent { ChoiceRow("Style", StarfieldStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Stars", StarfieldDensity.entries.map { it to it.label }, o.density) { change(o.copy(density = it)) } }
    Translucent { ChoiceRow("Speed", StarfieldSpeed.entries.map { it to it.label }, o.speed) { change(o.copy(speed = it)) } }
}

@Composable
private fun BubbleOptionsList(o: BubbleOptions, change: (BubbleOptions) -> Unit) {
    ColorRows(o.customColor, o.hue, { change(o.copy(customColor = it)) }) { change(o.copy(hue = it)) }
    Translucent { ChoiceRow("Bubbles", BubbleOptions.COUNTS.map { it to "$it" }, o.count) { change(o.copy(count = it)) } }
    Translucent { ChoiceRow("Size", BubbleSize.entries.map { it to it.label }, o.size) { change(o.copy(size = it)) } }
}

@Composable
private fun SplitFlapOptionsList(o: SplitFlapOptions, change: (SplitFlapOptions) -> Unit) {
    Translucent { ChoiceRow("Style", SplitFlapStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Color", SplitFlapColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Size", SplitFlapSize.entries.map { it to it.label }, o.size) { change(o.copy(size = it)) } }
    Translucent { SwitchRow("Date", o.date) { change(o.copy(date = it)) } }
}

@Composable
private fun LavaLampOptionsList(o: LavaLampOptions, change: (LavaLampOptions) -> Unit) {
    Translucent { ChoiceRow("Style", LavaStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Color", LavaColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Blobs", LavaBlobs.entries.map { it to it.label }, o.blobs) { change(o.copy(blobs = it)) } }
    Translucent { ChoiceRow("Speed", LavaSpeed.entries.map { it to it.label }, o.speed) { change(o.copy(speed = it)) } }
}

@Composable
private fun DriftOptionsList(o: DriftOptions, change: (DriftOptions) -> Unit) {
    Translucent { ChoiceRow("Style", DriftStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Color", DriftColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Density", DriftDensity.entries.map { it to it.label }, o.density) { change(o.copy(density = it)) } }
    Translucent { ChoiceRow("Speed", DriftSpeed.entries.map { it to it.label }, o.speed) { change(o.copy(speed = it)) } }
}

@Composable
private fun FireflyOptionsList(o: FireflyOptions, change: (FireflyOptions) -> Unit) {
    Translucent { ChoiceRow("Color", FireflyColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Fireflies", FireflyDensity.entries.map { it to it.label }, o.density) { change(o.copy(density = it)) } }
    Translucent { ChoiceRow("Scene", FireflyScene.entries.map { it to it.label }, o.scene) { change(o.copy(scene = it)) } }
}

@Composable
private fun SnowfallOptionsList(o: SnowfallOptions, change: (SnowfallOptions) -> Unit) {
    Translucent { ChoiceRow("Scene", SnowfallScene.entries.map { it to it.label }, o.scene) { change(o.copy(scene = it)) } }
    Translucent { ChoiceRow("Snow", SnowfallAmount.entries.map { it to it.label }, o.amount) { change(o.copy(amount = it)) } }
    Translucent { ChoiceRow("Wind", SnowfallWind.entries.map { it to it.label }, o.wind) { change(o.copy(wind = it)) } }
}

@Composable
private fun MeshGradientOptionsList(o: MeshGradientOptions, change: (MeshGradientOptions) -> Unit) {
    Translucent { ChoiceRow("Style", MeshStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Colors", MeshPalette.entries.map { it to it.label }, o.palette) { change(o.copy(palette = it)) } }
    Translucent { ChoiceRow("Speed", MeshSpeed.entries.map { it to it.label }, o.speed) { change(o.copy(speed = it)) } }
}

@Composable
private fun HarmonographOptionsList(o: HarmonographOptions, change: (HarmonographOptions) -> Unit) {
    Translucent { ChoiceRow("Style", HarmonographStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Color", HarmonographColor.entries.map { it to it.label }, o.color) { change(o.copy(color = it)) } }
    Translucent { ChoiceRow("Speed", HarmonographSpeed.entries.map { it to it.label }, o.speed) { change(o.copy(speed = it)) } }
}

@Composable
private fun MystifyOptionsList(o: MystifyOptions, change: (MystifyOptions) -> Unit) {
    Translucent { ChoiceRow("Style", MystifyStyle.entries.map { it to it.label }, o.style) { change(o.copy(style = it)) } }
    Translucent { ChoiceRow("Shapes", MystifyOptions.COUNTS.map { it to "$it" }, o.count) { change(o.copy(count = it)) } }
    Translucent { ChoiceRow("Sides", MystifyOptions.SIDES.map { it to "$it" }, o.sides) { change(o.copy(sides = it)) } }
    Translucent { ChoiceRow("Trails", MystifyTrails.entries.map { it to it.label }, o.trails) { change(o.copy(trails = it)) } }
}

@Composable
private fun RecsOptionsList(o: RecsSaverOptions, change: (RecsSaverOptions) -> Unit) {
    Translucent { SwitchRow("Open with OK", o.opens) { change(o.copy(opens = it)) } }
    Translucent { ChoiceRow("Change every", RecsInterval.entries.map { it to it.label }, o.interval) { change(o.copy(interval = it)) } }
    Translucent { SwitchRow("Title", o.title) { change(o.copy(title = it)) } }
    Translucent { SwitchRow("Description", o.description) { change(o.copy(description = it)) } }
    Translucent { SwitchRow("App and type", o.label) { change(o.copy(label = it)) } }
    Translucent { SwitchRow("Slow zoom", o.zoom) { change(o.copy(zoom = it)) } }
}

/** Five option rows, leaving the top of the screen to the preview; more scroll. */
private val OPTIONS_HEIGHT = 372.dp

/** The Bubbles preview fills up in a few seconds, not the screen saver's minute. */
private const val PREVIEW_FILL = 6f

// --- Screen savers screen ------------------------------------------------------------------

/**
 * Picks the screen savers, over a full-screen preview of the focused one. OK picks or unpicks
 * one (one of those picked starts each time, at random); Down, hinted by the gear under the
 * focused one, slides the row away and shows its options, see-through but for the focused row.
 * Up from the first or Back returns.
 */
@Composable
fun SaversScreen(state: TvState) {
    val s = state.settings
    val motion = MaterialTheme.motionScheme
    var current by remember { mutableStateOf(Saver.entries.first { it in s.savers }) }
    var showOptions by remember { mutableStateOf(false) }
    val cards = remember { Saver.entries.associateWith { FocusRequester() } }
    val options = remember { FocusRequester() }
    val rowScroll = rememberScrollState()
    val focusManager = LocalFocusManager.current

    // First, so the rows' own Back (leaving a slider) comes before it.
    BackHandler { if (showOptions) showOptions = false else state.saversOpen = false }

    LaunchedEffect(showOptions) {
        delay(50)
        runCatching { if (showOptions) options.requestFocus() else cards.getValue(current).requestFocus() }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(current, animationSpec = motion.slowEffectsSpec(), label = "preview") { saver ->
            SaverView(saver, state, preview = true, top = showOptions)
        }

        AnimatedVisibility(
            !showOptions,
            enter = slideInVertically(slow()) { -it } + fadeIn(slow()),
            exit = slideOutVertically(slow()) { -it } + fadeOut(slow()),
        ) {
            CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(SIDE + 24.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rowScroll)
                        .padding(top = TOP, start = SIDE, end = SIDE, bottom = 24.dp)
                        // Not while it slides away, or Up from the options could land on it.
                        .focusProperties { onEnter = { if (showOptions) cancelFocusChange() } }
                        .focusGroup(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Saver.entries.forEach { saver ->
                        SaverCard(
                            saver,
                            picked = saver in s.savers,
                            modifier = Modifier
                                .focusRequester(cards.getValue(saver))
                                .onFocusChanged { if (it.isFocused) current = saver }
                                .onPreviewKeyEvent {
                                    if (it.key != Key.DirectionDown) return@onPreviewKeyEvent false
                                    if (it.type == KeyEventType.KeyDown && saver.hasOptions) showOptions = true
                                    true
                                },
                        ) { s.toggleSaver(saver) }
                    }
                }
            }
        }

        // Low on the screen, to leave the top to the clock, even a large one with the date.
        AnimatedVisibility(
            showOptions,
            Modifier.align(Alignment.BottomCenter).padding(bottom = TOP),
            enter = slideInVertically(slow()) { it / 4 } + fadeIn(slow()),
            exit = slideOutVertically(slow()) { it / 4 } + fadeOut(slow()),
        ) {
            Column(
                Modifier
                    .width(560.dp)
                    .heightIn(max = OPTIONS_HEIGHT)
                    .verticalScroll(rememberScrollState())
                    .focusRequester(options)
                    .focusProperties { onEnter = { if (!showOptions) cancelFocusChange() } }
                    // Up past the first row brings the row back. After the rows' own keys, so Up
                    // inside a slider being adjusted stays there.
                    .onKeyEvent {
                        if (it.key != Key.DirectionUp || it.type != KeyEventType.KeyDown) return@onKeyEvent false
                        if (!focusManager.moveFocus(FocusDirection.Up)) showOptions = false
                        true
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                when (current) {
                    Saver.CLOCK -> ClockOptionsList(s)
                    Saver.RIBBONS -> RibbonOptionsList(s.ribbons, s::updateRibbons)
                    Saver.FIREPLACE -> FireplaceOptionsList(s.fireplace, s::updateFireplace)
                    Saver.STARFIELD -> StarfieldOptionsList(s.starfield, s::updateStarfield)
                    Saver.BUBBLES -> BubbleOptionsList(s.bubbles, s::updateBubbles)
                    Saver.LAVA_LAMP -> LavaLampOptionsList(s.lavaLamp, s::updateLavaLamp)
                    Saver.DRIFT -> DriftOptionsList(s.drift, s::updateDrift)
                    Saver.FIREFLIES -> FireflyOptionsList(s.fireflies, s::updateFireflies)
                    Saver.SNOWFALL -> SnowfallOptionsList(s.snowfall, s::updateSnowfall)
                    Saver.MESH_GRADIENT -> MeshGradientOptionsList(s.meshGradient, s::updateMeshGradient)
                    Saver.HARMONOGRAPH -> HarmonographOptionsList(s.harmonograph, s::updateHarmonograph)
                    Saver.MYSTIFY -> MystifyOptionsList(s.mystify, s::updateMystify)
                    Saver.RECS -> RecsOptionsList(s.recsSaver, s::updateRecsSaver)
                    Saver.SYSTEM -> {}
                }
            }
        }
    }
}

/** How opaque an unfocused card or option row is, over the preview. */
private const val UNFOCUSED_ALPHA = 0.55f

/**
 * A screen saver in the row: its icon and name, filled and checked while it's picked, and
 * see-through until it has focus. Focused, a gear under it says Down opens its options.
 */
@Composable
private fun SaverCard(saver: Saver, picked: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val alpha by animateFloatAsState(if (focused) 1f else UNFOCUSED_ALPHA, effects, label = "alpha")
    val gear by animateFloatAsState(if (focused && saver.hasOptions) 1f else 0f, effects, label = "gear")
    val shape = RoundedCornerShape(20.dp)
    val fg = if (picked) c.onSecondaryContainer else c.onSurfaceVariant
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier
                .size(200.dp, 112.dp)
                .focusRing(focused, shape)
                // After the ring: while the card is see-through its layer clips to the card, and the ring is outside it.
                .graphicsLayer { this.alpha = alpha }
                .clip(shape)
                .background(if (picked) c.secondaryContainer else c.surfaceContainerHigh)
                .clickable(interaction, null, onClick = onClick)
                .padding(16.dp),
        ) {
            Ico(saver.icon, Modifier.align(Alignment.TopStart), tint = fg, size = 32.dp)
            if (picked) Ico(Res.drawable.ic_g_check_circle, Modifier.align(Alignment.TopEnd), tint = fg)
            Text(saver.label, Modifier.align(Alignment.BottomStart), style = MaterialTheme.typography.titleMedium, color = fg)
        }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .graphicsLayer { this.alpha = gear }
                .size(40.dp)
                .clip(CircleShape)
                .background(c.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) { Ico(Res.drawable.ic_settings, tint = c.onSurfaceVariant, size = 20.dp) }
    }
}

/** An option row over the preview: see-through, until it has focus. */
@Composable
private fun Translucent(content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(if (focused) 1f else UNFOCUSED_ALPHA, MaterialTheme.motionScheme.fastEffectsSpec(), label = "alpha")
    Box(
        Modifier
            .onFocusChanged { focused = it.hasFocus }
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) { content() }
}

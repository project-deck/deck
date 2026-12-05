package dev.ryly.deck.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.TransformResult
import androidx.graphics.shapes.rectangle
import dev.ryly.deck.data.Kind
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Every deck widget's drawing, shared by the deck and the desktop editor. Live values and actions
// come from a WidgetEnv: the deck plugs in its device state and root actions, the desktop previews.

/** What a widget shows that isn't in the layout: device state, the clock, a desktop's state. */
data class WidgetLive(
    /** Sliders: 0..1. */
    val level: Float = 0f,
    /** Toggles: on (for desktop mute toggles, muted). Media: playing. */
    val on: Boolean = false,
    /** Volume sliders: show the muted icon. */
    val muted: Boolean = false,
    /** Sliders with the absolute format: the raw value for a level (backlight 1..255, volume step). */
    val absolute: ((Float) -> Int)? = null,
    /** Sliders with custom value formatting (e.g. playback scrubber "1:23"). */
    val format: ((Float) -> String)? = null,
    val battery: Int = 0,
    val plugged: Boolean = false,
    val time: String = "",
    val ampm: String = "",
    val date: String = "",
    /** Label to show when the widget has none of its own (an app's or a command's name). */
    val label: String? = null,
    /** Remote widgets: false while their desktop is offline (drawn dimmed, disabled). */
    val online: Boolean = true,
    /** Locally disabled widgets (e.g. Home while the Home screen is off): dimmed, still clickable for feedback. */
    val disabled: Boolean = false,
    /** When the last action failed (the widget flashes the error color), or null. */
    val failedAt: Long? = null,
    /** Web widgets: what the endpoint sent (see WebWidgets.kt). */
    val view: dev.ryly.deck.web.ViewState? = null,
    /** Pictures: the image, once loaded. */
    val image: androidx.compose.ui.graphics.ImageBitmap? = null,
    /** Replaces the type's default icon (a custom glyph still wins), e.g. a mic input's icon. */
    val icon: Glyph? = null,
    /** Toggles: shown under the icon whatever the label setting, e.g. a running duration. Progress: a small line under the label. */
    val caption: String? = null,
    /** Progress: a small icon before [caption]. */
    val captionIcon: Glyph? = null,
    /** Progress: a line across the bar at this position (0..1), e.g. a target. */
    val marker: Float? = null,
    /** The source's last answer had problems (fields left out, an error): a warning icon in the corner. */
    val problem: Boolean = false,
    /** Sliders: an audio meter, read while drawing ([level, peak, hold] as 0..1 positions). */
    val meter: (() -> List<Float>?)? = null,
    /** Progress: the value over time, drawn instead of the fill bar with the graph look (opts "look"). */
    val graph: GraphData? = null,
    /** Progress: false when there's no value yet (e.g. host disconnected), so we don't draw a fake 0. */
    val hasValue: Boolean = true,
    /**
     * Add widget's previews: the widget's name, which widgets that never show a label (sliders,
     * media, clock, picture, duration) draw small. See [WidgetPreview].
     */
    val previewLabel: String? = null,
)

enum class MediaKey { PREVIOUS, PLAY_PAUSE, NEXT }

sealed interface WidgetAction {
    /** A button tap (for Power, the confirming second tap). */
    data object Press : WidgetAction
    data object Toggle : WidgetAction
    data class Level(val value: Float) : WidgetAction
    /** Sliders: the icon was tapped (OBS mixer: mute). */
    data object IconTap : WidgetAction
    /** Hold-to-press widgets: finger down / up. */
    data class Hold(val down: Boolean) : WidgetAction
    /**
     * Drawing widgets: a touch on tap area [hit] (null: none), at [at] in the drawing's own units.
     * A tap, or, for widgets that act while held, the finger going down and lifting.
     */
    data class Touch(val hit: String?, val at: androidx.compose.ui.geometry.Offset, val phase: Phase) : WidgetAction {
        enum class Phase { TAP, DOWN, UP }
    }
    data class Media(val key: MediaKey) : WidgetAction
    /** Control card: one of its quick action chips was tapped. */
    data class Chip(val id: String) : WidgetAction
    /** Long press: open edit mode. */
    data object Edit : WidgetAction
    /** The failure flash finished. */
    data object ClearFailed : WidgetAction
}

interface WidgetEnv {
    val editing: Boolean
    /** Clock times in widget text ({until:time}) use 24-hour time, like the deck's clock. */
    val clock24: Boolean get() = false
    /** [w] as it runs: a plugin widget built from its plugin's current manifest. */
    fun resolve(w: Widget): Widget = w
    @Composable fun live(w: Widget): WidgetLive
    fun act(w: Widget, a: WidgetAction)
    /** App widgets: draws the app's own icon, or null if there's none to draw. */
    @Composable fun appIcon(w: Widget): (@Composable (Modifier) -> Unit)? = null
}

// --- icons ---------------------------------------------------------------------------------------

/** A widget type's default icon. */
val WidgetType.iconRes: DrawableResource get() = iconByName(icon)

/** Drawable by resource name ("ic_volume_up"). */
fun iconByName(name: String): DrawableResource = Res.allDrawableResources[name] ?: Res.drawable.ic_widgets

/** Custom glyph replacing the default icon, or null. */
val Widget.glyph: DrawableResource? get() = opts["glyph"]?.let { GLYPHS[it] }

/** Custom badge glyph, or null for the source default. */
val Widget.badgeGlyph: DrawableResource? get() = opts["badgeGlyph"]?.let { GLYPHS[it] }

/** Default badge icon based on the widget's source (paired desktop vs this device). */
fun defaultBadgeGlyph(w: Widget): DrawableResource = when {
    w.type.remote -> Res.drawable.ic_g_computer
    w.type.ha -> Res.drawable.ic_home
    w.type.web -> Res.drawable.ic_g_public
    else -> Res.drawable.ic_g_videogame_asset
}

/** The custom glyph if one is set, otherwise [default]. */
fun Widget.iconOr(default: DrawableResource): DrawableResource = glyph ?: default
fun Widget.iconOr(default: Glyph): Glyph = glyph?.glyph ?: default

/** The icon a widget shows when no custom glyph is set. */
fun defaultGlyph(w: Widget): Glyph = when (w.type) {
    WidgetType.POWER -> when (w.opt("action")) {
        "restart" -> Res.drawable.ic_restart_alt
        "sleep" -> Res.drawable.ic_bedtime
        else -> Res.drawable.ic_power_settings_new
    }.glyph
    WidgetType.PC_KEYS -> (if (w.opt("mode") == "text") Res.drawable.ic_g_text_fields else w.type.iconRes).glyph
    WidgetType.AI_USAGE -> aiProviderIcon(w.opt("ai")).glyph
    // Web widgets: their plugin's icon.
    else -> w.opt("defIcon")?.takeIf { w.type.web }?.let { glyphOf(it, w.type.iconRes) } ?: w.type.iconRes.glyph
}

fun glyphName(key: String) = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Toggle icons: (on, off). */
private fun toggleIcons(t: WidgetType): Pair<DrawableResource, DrawableResource> = when (t) {
    WidgetType.WIFI -> Res.drawable.ic_wifi to Res.drawable.ic_wifi_off
    WidgetType.BLUETOOTH -> Res.drawable.ic_bluetooth to Res.drawable.ic_bluetooth_disabled
    WidgetType.DND -> Res.drawable.ic_do_not_disturb_on to Res.drawable.ic_do_not_disturb_off
    WidgetType.TAP_SOUND -> Res.drawable.ic_touch_app to Res.drawable.ic_g_do_not_touch
    WidgetType.PC_MUTE -> Res.drawable.ic_volume_off to Res.drawable.ic_volume_up
    // Mic mute reads as on while the mic is live.
    WidgetType.PC_MIC_MUTE -> Res.drawable.ic_g_mic to Res.drawable.ic_g_mic_off
    WidgetType.PLAY_PAUSE, WidgetType.PC_PLAY_PAUSE -> Res.drawable.ic_pause to Res.drawable.ic_play_arrow
    WidgetType.OBS_SOURCE -> Res.drawable.ic_visibility to Res.drawable.ic_visibility_off
    WidgetType.OBS_VCAM -> Res.drawable.ic_g_videocam to Res.drawable.ic_g_videocam_off
    else -> t.iconRes to t.iconRes
}

private fun sliderIcon(w: Widget, live: WidgetLive): Glyph {
    w.glyph?.let { return it.glyph }
    live.icon?.let { return it }
    val off = live.muted || live.level <= 0f
    return when (w.type) {
        WidgetType.VOLUME, WidgetType.PC_VOLUME -> if (off) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up
        WidgetType.PC_MIC -> if (off) Res.drawable.ic_g_mic_off else Res.drawable.ic_g_mic
        WidgetType.MEDIA_SCRUBBER, WidgetType.PC_SCRUBBER -> if (live.on) Res.drawable.ic_pause else Res.drawable.ic_play_arrow
        // A web slider's plugin icon, else the type's.
        else -> return defaultGlyph(w)
    }.glyph
}

/** Formats milliseconds as "m:ss" or "h:mm:ss". */
fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    val ss = s.toString().padStart(2, '0')
    return if (h > 0L) "$h:${m.toString().padStart(2, '0')}:$ss" else "$m:$ss"
}

// --- the widget ----------------------------------------------------------------------------------

/**
 * Whether taps need confirming with a second tap: the user's Confirm setting (opts "confirm"),
 * else the source's, else only for Power (which always confirms).
 */
fun Widget.confirms(v: dev.ryly.deck.web.ViewState?): Boolean = type == WidgetType.POWER || when (opt("confirm")) {
    "1" -> true
    "0" -> false
    else -> v?.confirm ?: (opt("pconfirm") == "1")
}

/** Types whose taps can be confirmed (opening an app is never risky). */
val WidgetType.canConfirm get() = (kind == Kind.BUTTON || kind == Kind.TOGGLE) && this != WidgetType.APP && this != WidgetType.POWER

/** One widget, drawn and wired up like the deck does. [enabled] false = edit mode (no actions). */
@Composable
fun WidgetContent(env: WidgetEnv, layoutWidget: Widget, enabled: Boolean) {
    val widget = env.resolve(layoutWidget)
    val raw = env.live(widget)
    // A source's state is folded in under the user's styling, and times in text tick on the deck's clock.
    val now = rememberViewNow(widget, raw)
    val live = raw.withTimes(now, env.clock24)
    val w = widget.withView(raw.view, now, env.clock24)
    // Remote actions that failed flash the error color for a moment.
    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(live.failedAt) {
        if (live.failedAt == null) return@LaunchedEffect
        flash = true
        delay(1200)
        flash = false
        env.act(w, WidgetAction.ClearFailed)
    }
    // Confirming: the first tap arms it (the error color and a check), a second within 3 s acts.
    val confirm = w.confirms(live.view)
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed, confirm) { if (armed) { if (confirm) delay(3000); armed = false } }
    val tap: (WidgetAction) -> Unit = { a ->
        when {
            !confirm -> env.act(w, a)
            !armed -> armed = true
            else -> { armed = false; env.act(w, a) }
        }
    }
    val c = MaterialTheme.colorScheme
    val colors = when {
        flash -> AccentColors(c.errorContainer, c.onErrorContainer, c.error, c.onError)
        armed -> AccentColors(c.error, c.onError, c.error, c.onError)
        else -> toneColors(w, widgetColors(w.color), live.view?.look)
    }
    val active = enabled && live.online
    val edit = { env.act(w, WidgetAction.Edit) }
    val alpha by animateFloatAsState(if ((live.online && !live.disabled) || env.editing) 1f else 0.4f, MaterialTheme.motionScheme.defaultEffectsSpec(), label = "online")
    // The background behind the corner badges, which they're outlined against.
    val under = when {
        w.type.kind == Kind.SLIDER -> if (w.sliderLook == SliderLook.TRACK) c.background else c.surfaceContainerHigh
        w.type.kind == Kind.PROGRESS -> {
            if (w.type.isMultiProgress || w.progressLook(live.view?.look).framed) {
                if (colors.container == Color.Transparent) c.background else colors.container
            } else c.surfaceContainerHigh
        }
        w.type.kind == Kind.CONTROL -> if (colors.container == Color.Transparent) c.background else colors.container
        w.type.kind == Kind.TOGGLE -> if (live.on || armed) colors.fill else c.surfaceContainerHigh
        colors.container == Color.Transparent -> c.background
        else -> colors.container
    }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
            when (w.type.kind) {
                Kind.SLIDER -> {
                    val mutedAudio = live.muted && (w.type == WidgetType.VOLUME || w.type == WidgetType.PC_VOLUME || w.type == WidgetType.PC_MIC || w.type == WidgetType.OBS_VOLUME || w.type.web)
                    val sliderColors = if (mutedAudio) colors.copy(fill = colors.fill.copy(alpha = 0.35f), onFill = c.onSurface) else colors
                    val sliderLabel = live.previewLabel ?: (if (w.showLabel) w.label.ifBlank { live.label ?: w.type.title } else null)
                    val iconTap: (() -> Unit)? = if (w.iconTappable(live.view)) { { env.act(w, WidgetAction.IconTap) } } else null
                    val vertical = !w.type.horizontal(w.w, w.h)
                    val absFmt = if (w.absoluteValue && w.type.hasAbsoluteFormat) live.absolute else null
                    if (w.sliderLook == SliderLook.TRACK) {
                        TrackSlider(
                            value = live.level.coerceIn(0f, 1f),
                            onValueChange = { env.act(w, WidgetAction.Level(it)) },
                            icon = sliderIcon(w, live),
                            colors = sliderColors,
                            modifier = Modifier.fillMaxSize(),
                            vertical = vertical,
                            enabled = active,
                            showIcon = w.showIcon,
                            alwaysShowValue = w.alwaysShowValue,
                            absolute = absFmt,
                            format = live.format,
                            commitOnRelease = w.type.isHorizontalSlider,
                            onIconTap = iconTap,
                            meter = live.meter,
                            label = sliderLabel,
                        )
                    } else {
                        BigSlider(
                            live.level.coerceIn(0f, 1f), { env.act(w, WidgetAction.Level(it)) }, sliderIcon(w, live),
                            sliderColors,
                            Modifier.fillMaxSize(),
                            vertical = vertical,
                            enabled = active, corner = 32.dp, showIcon = w.showIcon, alwaysShowValue = w.alwaysShowValue, handle = true,
                            commitOnRelease = w.type.isHorizontalSlider,
                            absolute = absFmt,
                            format = live.format,
                            onIconTap = iconTap,
                            meter = live.meter,
                            label = sliderLabel,
                        )
                    }
                }
                Kind.TOGGLE -> {
                    // A web toggle's plugin icon, else the type's own pair.
                    val (onIcon, offIcon) = if (w.type.web) defaultGlyph(w).let { it to it } else toggleIcons(w.type).let { it.first.glyph to it.second.glyph }
                    var shown = if (live.label != null) w.copy(label = w.label.ifBlank { live.label }) else w
                    if (live.caption != null) shown = shown.copy(label = live.caption, showLabel = true)
                    ToggleWidget(shown, colors, live.on, live.icon ?: onIcon, live.icon ?: offIcon, active, edit, armed) { tap(WidgetAction.Toggle) }
                }
                Kind.MEDIA -> MediaWidget(env, live, w, colors, active)
                Kind.PROGRESS -> ProgressWidget(env, live, w, colors, active, edit)
                Kind.CONTROL -> ControlCardWidget(env, live, w, colors, active, edit)
                Kind.PICTURE -> PictureWidget(live, w)
                Kind.DRAWING -> DrawingWidget(live, w, colors, active, w.holds(live.view), edit) { env.act(w, it) }
                Kind.DISPLAY -> ClockWidget(live, w, colors)
                Kind.LABEL -> when (w.type) {
                    // Web text shows its plugin's icon too, when it has one.
                    WidgetType.TEXT, WidgetType.WEB_TEXT, WidgetType.HA_VALUE -> TextWidget(w, colors, live.icon ?: w.opt("defIcon")?.takeIf { w.type.web }?.let { defaultGlyph(w) })
                    WidgetType.OBS_TIMER -> TextWidget(w.copy(label = live.previewLabel ?: live.label.orEmpty()), colors, live.icon)
                    else -> IconWidget(w, colors)
                }
                Kind.BUTTON -> when (w.type) {
                    WidgetType.APP -> AppWidget(env, live, w, colors, active, edit)
                    WidgetType.PC_KEYS -> KeysWidget(env, w, colors, active, edit, armed, tap)
                    else -> {
                        val shown = if (live.label != null) w.copy(label = w.label.ifBlank { live.label }) else w
                        val icon = if (armed) Res.drawable.ic_check.glyph else w.iconOr(live.icon ?: defaultGlyph(w))
                        if (w.holds(live.view)) {
                            HoldButton(shown, colors, icon, active) { down -> env.act(w, WidgetAction.Hold(down)) }
                        } else {
                            ButtonWidget(shown, colors, icon, active, edit, animatePress = !live.disabled) { tap(WidgetAction.Press) }
                        }
                    }
                }
            }
            if (w.type.hasIcon && w.showBadge) {
                CornerBadge(w.badgeGlyph ?: defaultBadgeGlyph(w), c.onSurface, under, Modifier.align(Alignment.BottomEnd))
            }
        }
        // Outside the dimming, so a broken source stays noticeable.
        if (live.problem) CornerBadge(Res.drawable.ic_g_warning, c.error, under, Modifier.align(Alignment.TopEnd))
    }
}

/** A small icon in a widget's corner, outlined in [under] (the widget's color there) rather than on a disc. */
@Composable
private fun CornerBadge(icon: DrawableResource, tint: Color, under: Color, modifier: Modifier) {
    val outline by animateColorAsState(under, MaterialTheme.motionScheme.fastEffectsSpec(), label = "badgeOutline")
    val badgeSize = 22.dp
    val r = 2.dp
    val d = 1.4.dp
    Box(modifier.padding(10.dp).size(badgeSize + r * 2), contentAlignment = Alignment.Center) {
        // Silhouette outline around the icon itself.
        for ((x, y) in listOf(-r to 0.dp, r to 0.dp, 0.dp to -r, 0.dp to r, -d to -d, d to -d, -d to d, d to d)) {
            Ico(icon, Modifier.graphicsLayer { translationX = x.toPx(); translationY = y.toPx() }, tint = outline, size = badgeSize)
        }
        Ico(icon, tint = tint, size = badgeSize)
    }
}

/** A button that acts while held: [onHold] true when the finger goes down, false when it lifts (or is cancelled). */
@Composable
private fun HoldButton(w: Widget, colors: AccentColors, icon: Glyph, enabled: Boolean, onHold: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hold by androidx.compose.runtime.rememberUpdatedState(onHold)
    LaunchedEffect(interaction, enabled) {
        var down = false
        try {
            interaction.interactions.collect { i ->
                when (i) {
                    is PressInteraction.Press -> if (!down) { down = true; hold(true) }
                    is PressInteraction.Release, is PressInteraction.Cancel -> if (down) { down = false; hold(false) }
                }
            }
        } finally {
            // Cancelled while held (edited, disabled or gone): don't leave it held.
            if (down) hold(false)
        }
    }
    // A long hold is the point here, so it doesn't open edit mode (long-press the deck elsewhere).
    ShapedButton(w, colors.container, enabled, onLongClick = {}, onClick = {}, interaction = interaction) { side, rot ->
        IconLabel(w, icon, colors.onContainer, side, rot)
    }
}

/** Sends a shortcut (tapped, or held down while pressed) or types text on a desktop. */
@Composable
private fun KeysWidget(env: WidgetEnv, w: Widget, colors: AccentColors, enabled: Boolean, edit: () -> Unit, armed: Boolean, tap: (WidgetAction) -> Unit) {
    val text = w.opt("mode") == "text"
    val keys = w.opt("keys")
    val hold = !text && w.opt("hold") == "1" && keys != null
    val icon = if (armed) Res.drawable.ic_check.glyph else w.iconOr(defaultGlyph(w))
    val shown = w.copy(label = w.label.ifBlank { if (text) w.opt("text")?.take(16).orEmpty() else keys?.uppercase()?.replace("+", " + ").orEmpty() })
    if (hold) {
        // Keyed by the shortcut, so editing it while held lets go of the old keys.
        androidx.compose.runtime.key(keys) { HoldButton(shown, colors, icon, enabled) { down -> env.act(w, WidgetAction.Hold(down)) } }
    } else {
        ButtonWidget(shown, colors, icon, enabled, edit) { tap(WidgetAction.Press) }
    }
}

/**
 * Single-color widgets (and framed progress styles) draw from container/onContainer: dim as is,
 * bright swaps in the fill pair, flat drops the background and colors the content with the fill.
 */
fun toneColors(w: Widget, base: AccentColors, viewLook: String? = null): AccentColors =
    if (!w.supportsTone(viewLook)) base else when (w.tone) {
        Tone.BRIGHT -> base.copy(container = base.fill, onContainer = base.onFill)
        Tone.DIM -> base
        Tone.FLAT -> base.copy(container = Color.Transparent, onContainer = base.fill)
    }

/** Text options: "align" = "center" (default start), "size" = "s" / "l" (default medium). */
@Composable
private fun TextWidget(w: Widget, colors: AccentColors, icon: Glyph? = null) {
    val center = w.opt("align") == "center"
    val measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = if (center) Alignment.Center else Alignment.CenterStart,
        ) {
            val d = LocalDensity.current
            val factor = when (w.opt("size")) { "s" -> 0.3f; "l" -> 0.62f; else -> 0.44f }
            // Sized from the height (one row reads as a title), shrunk together with its icon to fit the width.
            val max = with(d) { (minOf(maxHeight, 200.dp) * factor).toSp() }
            val base = MaterialTheme.typography.headlineLarge
            // Web text shows an icon only when it has one (its own or the endpoint's).
            val hasIcon = w.showIcon && (w.type != WidgetType.WEB_TEXT || w.glyph != null || icon != null)
            val label = w.displayLabel
            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            val fontSize = remember(label, maxW, maxH, max, hasIcon, base, d) {
                fitTextWithIcon(measurer, label, base, max, maxW, maxH, hasIcon, d)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasIcon) {
                    val dp = with(d) { fontSize.toDp() }
                    Ico(w.iconOr(icon ?: w.type.iconRes.glyph), tint = colors.onContainer, size = dp * 1.15f)
                    Spacer(Modifier.width(dp * 0.4f))
                }
                BasicText(
                    label,
                    style = base.copy(color = colors.onContainer, fontSize = fontSize, lineHeight = fontSize * 1.15f, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Largest font size in [10.sp..max] where the optional leading icon (1.15× + 0.4× gap) and [text]
 * fit inside [maxW]×[maxH] px on a single line. Computed up front rather than via onTextLayout so
 * shrinking the icon can't enlarge the text and oscillate.
 */
private fun fitTextWithIcon(
    measurer: TextMeasurer,
    text: String,
    base: TextStyle,
    max: TextUnit,
    maxW: Int,
    maxH: Int,
    hasIcon: Boolean,
    density: Density,
): TextUnit {
    val hiStart = max.value
    val loStart = min(10f, hiStart)
    if (maxW <= 0 || maxH <= 0 || hiStart <= loStart) return loStart.sp

    fun fits(sp: Float): Boolean {
        val fs = sp.sp
        val iconPx = if (hasIcon) {
            with(density) {
                val dp = fs.toDp()
                (dp * 1.15f).roundToPx() + (dp * 0.4f).roundToPx()
            }
        } else 0
        val availW = maxW - iconPx
        if (availW < 0) return false
        if (text.isEmpty()) return true
        val layout = measurer.measure(
            text = text,
            style = base.copy(fontSize = fs, lineHeight = fs * 1.15f, fontWeight = FontWeight.Medium),
            maxLines = 1,
            softWrap = false,
        )
        return layout.size.width <= availW && layout.size.height <= maxH
    }

    if (fits(hiStart)) return max
    var lo = loStart
    var hi = hiStart
    while (hi - lo > 0.5f) {
        val mid = (lo + hi) * 0.5f
        if (fits(mid)) lo = mid else hi = mid
    }
    return lo.sp
}

/** A big icon with optional text centered underneath. */
@Composable
private fun IconWidget(w: Widget, colors: AccentColors) {
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value, maxHeight.value).dp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Ico(w.iconOr(w.type.iconRes), tint = colors.onContainer, size = side * if (w.showLabel) 0.5f else 0.66f)
                if (w.showLabel) {
                    Spacer(Modifier.height(side * 0.05f))
                    Text(
                        w.displayLabel,
                        style = if (side > 160.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.labelLarge,
                        color = colors.onContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        }
    }
}

/**
 * Shapes a button widget can take. 0/1 are rounded rects; the rest are expressive polygons kept square.
 * [preview] draws shape 0 with proportional corners so it doesn't read as a circle at swatch size.
 */
@Composable
fun widgetShape(index: Int, pressed: Float = 0f, preview: Boolean = false): Shape = when (index) {
    0 -> if (preview) RoundedCornerShape(percent = 26) else RoundedCornerShape(lerp(32.dp, 64.dp, pressed))
    1 -> RoundedCornerShape(percent = (50 - 26 * pressed).roundToInt())
    2 -> MaterialShapes.Cookie9Sided.toShape()
    3 -> MaterialShapes.Clover4Leaf.toShape()
    4 -> MaterialShapes.SoftBurst.toShape()
    else -> MaterialShapes.Arch.toShape()
}

fun isPolygon(index: Int) = index >= 2

/**
 * Shared press-to-morph surface for button-like widgets. Toggles may pass [on] with a different
 * [Widget.shapeOn]; the outline then morphs between the off and on shapes.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShapedButton(
    w: Widget,
    container: Color,
    enabled: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    on: Boolean? = null,
    animatePress: Boolean = true,
    interaction: MutableInteractionSource = remember { MutableInteractionSource() },
    content: @Composable (side: Dp, rotation: Float) -> Unit,
) {
    val pressed by interaction.collectIsPressedAsState()
    val p by animateFloatAsState(if (pressed && animatePress) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "p")
    val bg by animateColorAsState(container, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val morphing = on != null && w.shapeOn != w.shape
    val density = LocalDensity.current
    val morph = remember(w.shape, w.shapeOn, morphing, density) { if (morphing) ShapeMorph(w.shape, w.shapeOn, density) else null }
    val t by animateFloatAsState(if (on == true) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "t")
    val shownIndex = if (on == true) w.shapeOn else w.shape
    val poly = !morphing && isPolygon(shownIndex)
    val shape = morph?.shape(t) ?: widgetShape(shownIndex, p)
    val rot = if (poly) 30f * p else 0f

    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = min(maxWidth.value, maxHeight.value).dp
        Box(
            Modifier
                .then(if (poly) Modifier.aspectRatio(1f) else Modifier.fillMaxSize())
                .graphicsLayer { scaleX = 1f - 0.06f * p; scaleY = 1f - 0.06f * p; rotationZ = rot }
                .clip(shape)
                .background(bg)
                .combinedClickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = null,
                    onClick = onClick,
                    onLongClick = onLongClick,
                ),
            contentAlignment = Alignment.Center,
        ) { content(side, rot) }
    }
}

/** Outline morph between two widget shapes, sized to the widget. Morphs are cached per size. */
private class ShapeMorph(private val from: Int, private val to: Int, private val density: Density) {
    private var size = Size.Unspecified
    private var morph: Morph? = null

    private fun polygon(index: Int, w: Float, h: Float): RoundedPolygon {
        val short = min(w, h)
        return when (index) {
            0 -> RoundedPolygon.rectangle(
                w, h, CornerRounding(min(with(density) { 32.dp.toPx() }, short / 2f - 1f)), centerX = w / 2f, centerY = h / 2f,
            )
            1 -> RoundedPolygon.rectangle(w, h, CornerRounding(short / 2f - 1f), centerX = w / 2f, centerY = h / 2f)
            else -> {
                val src = POLYGONS[(index - 2).coerceIn(0, POLYGONS.lastIndex)]
                val b = src.calculateBounds()
                val scale = short / maxOf(b[2] - b[0], b[3] - b[1])
                val cx = (b[0] + b[2]) / 2f
                val cy = (b[1] + b[3]) / 2f
                src.transformed { x, y -> TransformResult((x - cx) * scale + w / 2f, (y - cy) * scale + h / 2f) }
            }
        }
    }

    fun path(s: Size, t: Float): Path {
        if (s != size || morph == null) {
            size = s
            morph = Morph(polygon(from, s.width, s.height), polygon(to, s.width, s.height))
        }
        return Path().apply {
            var first = true
            morph!!.forEachCubic(t) { c ->
                if (first) { moveTo(c.anchor0X, c.anchor0Y); first = false }
                cubicTo(c.control0X, c.control0Y, c.control1X, c.control1Y, c.anchor1X, c.anchor1Y)
            }
            close()
        }
    }

    fun shape(t: Float): Shape = object : Shape {
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) =
            Outline.Generic(path(size, t))
    }

    private companion object {
        val POLYGONS = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Arch)
    }
}

@Composable
private fun IconLabel(w: Widget, icon: Glyph, tint: Color, side: Dp, rot: Float) {
    Column(Modifier.graphicsLayer { rotationZ = -rot }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (w.showIcon) Ico(icon, tint = tint, size = (side * 0.3f).coerceIn(28.dp, 72.dp))
        if (w.showLabel) {
            if (w.showIcon) Spacer(Modifier.height(8.dp))
            Text(
                w.displayLabel,
                style = if (side > 160.dp) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                color = tint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }
}

@Composable
private fun ButtonWidget(
    w: Widget, colors: AccentColors, icon: Glyph, enabled: Boolean, onLongClick: () -> Unit,
    animatePress: Boolean = true, onClick: () -> Unit,
) = ShapedButton(w, colors.container, enabled, onLongClick, onClick, animatePress = animatePress) { side, rot ->
    IconLabel(w, icon, colors.onContainer, side, rot)
}

/** [armed]: waiting for the confirming tap, drawn in the error color with a check. */
@Composable
private fun ToggleWidget(
    w: Widget, colors: AccentColors, on: Boolean, onIcon: Glyph, offIcon: Glyph,
    enabled: Boolean, onLongClick: () -> Unit, armed: Boolean, onToggle: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (on || armed) colors.onFill else c.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fg")
    val off = c.surfaceContainerHigh
    ShapedButton(w, if (on || armed) colors.fill else off, enabled, onLongClick, onToggle, on = on) { side, rot ->
        IconLabel(w, if (armed) Res.drawable.ic_check.glyph else w.iconOr(if (on) onIcon else offIcon), fg, side, rot)
    }
}

@Composable
private fun AppWidget(env: WidgetEnv, live: WidgetLive, w: Widget, colors: AccentColors, enabled: Boolean, onLongClick: () -> Unit) {
    // The deck draws the app's own icon; null when the app isn't installed (or on the desktop).
    val app = env.appIcon(w)
    val inline = w.w > w.h && !isPolygon(w.shape) && w.showIcon && w.showLabel
    ShapedButton(w, colors.container, enabled, onLongClick, {
        env.act(w, WidgetAction.Press)
    }) { side, rot ->
        val text = w.label.ifBlank { live.label.orEmpty() }
        val glyph = w.glyph
        when {
            app == null -> IconLabel(w.withShowIcon(true), Res.drawable.ic_add.glyph, colors.onContainer, side, rot)
            inline -> InlineIconLabel(text, colors.onContainer, side, rot) {
                if (glyph != null) {
                    Ico(glyph, tint = colors.onContainer, size = (side * 0.36f).coerceIn(28.dp, 72.dp))
                } else {
                    val s = (side * 0.58f).coerceAtMost(160.dp)
                    Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { app(Modifier.fillMaxSize()) }
                }
            }
            // A custom glyph replaces the app's own icon.
            glyph != null -> IconLabel(w.copy(label = text), glyph.glyph, colors.onContainer, side, rot)
            else -> Column(Modifier.graphicsLayer { rotationZ = -rot }, horizontalAlignment = Alignment.CenterHorizontally) {
                val s = (side * if (w.showLabel) 0.5f else 0.62f).coerceAtMost(160.dp)
                if (w.showIcon) Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { app(Modifier.fillMaxSize()) }
                if (w.showLabel) {
                    if (w.showIcon) Spacer(Modifier.height(8.dp))
                    Text(
                        text, style = MaterialTheme.typography.labelLarge, color = colors.onContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

/** An app widget wider than tall: its icon, then its name, in one row. */
@Composable
private fun InlineIconLabel(text: String, tint: Color, side: Dp, rot: Float, icon: @Composable () -> Unit) {
    Row(
        Modifier.graphicsLayer { rotationZ = -rot }.padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        icon()
        Spacer(Modifier.width(14.dp))
        Text(
            text,
            style = if (side > 160.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MediaWidget(env: WidgetEnv, live: WidgetLive, w: Widget, colors: AccentColors, enabled: Boolean) {
    val playing = live.on
    val wide = w.w >= 2 || w.h >= 2
    val vertical = w.h > w.w
    Column(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container).padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        live.previewLabel?.let { PreviewLabel(it, colors.onContainer) }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            val n = if (wide) 3 else 1
            val along = if (vertical) maxHeight else maxWidth
            val cross = if (vertical) maxWidth else maxHeight
            val btn = min(cross.value, (along.value - 12f * (n - 1)) / n).dp
            val content: @Composable () -> Unit = {
                if (wide) MediaButton(Res.drawable.ic_skip_previous, btn * 0.8f, colors, false, enabled) { env.act(w, WidgetAction.Media(MediaKey.PREVIOUS)) }
                MediaButton(if (playing) Res.drawable.ic_pause else Res.drawable.ic_play_arrow, btn, colors, true, enabled, morph = playing) {
                    env.act(w, WidgetAction.Media(MediaKey.PLAY_PAUSE))
                }
                if (wide) MediaButton(Res.drawable.ic_skip_next, btn * 0.8f, colors, false, enabled) { env.act(w, WidgetAction.Media(MediaKey.NEXT)) }
            }
            if (vertical) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { content() }
            }
        }
    }
}

@Composable
private fun MediaButton(
    icon: DrawableResource, size: Dp, colors: AccentColors, primary: Boolean, enabled: Boolean,
    morph: Boolean = false, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // Expressive: the play button is round when paused and squircle while playing.
    val corner by animateFloatAsState(
        when { pressed -> 22f; morph -> 30f; else -> 50f }, MaterialTheme.motionScheme.fastSpatialSpec(), label = "c",
    )
    val shape = RoundedCornerShape(percent = corner.roundToInt())
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(if (primary) colors.fill else Color.Transparent)
            .combinedClickable(enabled = enabled, interactionSource = interaction, indication = ripple(), onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Ico(icon, tint = if (primary) colors.onFill else colors.onContainer, size = (size * 0.45f).coerceAtMost(64.dp)) }
}

/** Options: "date" = "0" hides the date, "ampm" = "0" hides AM/PM. */
@Composable
private fun ClockWidget(live: WidgetLive, w: Widget, colors: AccentColors) {
    val time = live.time
    val ampm = if (w.opt("ampm") == "0") "" else live.ampm
    // Add widget's preview names the widget where the date would go.
    val date = live.previewLabel ?: live.date
    val showDate = live.previewLabel != null || ((w.h >= 2 || w.w >= 3) && w.opt("date") != "0")
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
            val d = LocalDensity.current
            val measurer = rememberTextMeasurer()
            fun text(size: TextUnit) = buildAnnotatedString {
                append(time)
                if (ampm.isNotEmpty()) withStyle(SpanStyle(fontSize = size * 0.4f)) { append(ampm) }
            }
            // Fit the time (and date) to the tile: measure at 100sp in the style actually drawn, then scale.
            val style = LocalTextStyle.current.merge(TextStyle(fontSize = 100.sp, fontWeight = FontWeight.Medium, lineHeight = TextUnit.Unspecified))
            val t = measurer.measure(text(100.sp), style, maxLines = 1, softWrap = false).size
            val dateH = if (showDate) measurer.measure(date, style.copy(fontSize = 28.sp, fontWeight = FontWeight.Normal), maxLines = 1, softWrap = false).size.height else 0
            val size = with(d) {
                val k = min(maxWidth.toPx() * 0.90f / t.width.coerceAtLeast(1), maxHeight.toPx() * 0.90f / (t.height + dateH).coerceAtLeast(1))
                (100f * k).sp
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text(size),
                    fontSize = size, fontWeight = FontWeight.Medium, lineHeight = TextUnit.Unspecified, color = colors.onContainer, maxLines = 1, softWrap = false,
                )
                if (showDate) {
                    Text(
                        date,
                        fontSize = size * 0.28f, lineHeight = TextUnit.Unspecified, color = colors.onContainer.copy(alpha = 0.75f), maxLines = 1, softWrap = false,
                    )
                }
            }
        }
    }
}

/** Builds the fill path (flat or static wavy edge) for Fill-style progress widgets. */
internal fun batteryFillPath(level: Float, dir: String, wave: Boolean, size: Size, density: Density): Path? {
    if (level <= 0f) return null
    val vertical = dir == "up" || dir == "down"
    val along = if (vertical) size.height else size.width
    val cross = if (vertical) size.width else size.height
    val edge = along * level.coerceIn(0f, 1f)
    if (!wave || level >= 0.999f) {
        val rect = when (dir) {
            "down" -> androidx.compose.ui.geometry.Rect(0f, 0f, size.width, edge)
            "right" -> androidx.compose.ui.geometry.Rect(0f, 0f, edge, size.height)
            "left" -> androidx.compose.ui.geometry.Rect(size.width - edge, 0f, size.width, size.height)
            else -> androidx.compose.ui.geometry.Rect(0f, size.height - edge, size.width, size.height)
        }
        return Path().apply { addRect(rect) }
    }
    val amp = with(density) { min(along * 0.015f, 2.dp.toPx()) }
    val wavelength = with(density) { 28.dp.toPx() }
    val stepPx = with(density) { 2.dp.toPx() }
    fun map(a: Float, x: Float): Offset = when (dir) {
        "down" -> Offset(x, a)
        "right" -> Offset(a, x)
        "left" -> Offset(size.width - a, x)
        else -> Offset(x, size.height - a)
    }
    val path = Path()
    val start = map(0f, 0f)
    path.moveTo(start.x, start.y)
    val steps = (cross / stepPx).toInt().coerceAtLeast(16)
    for (i in 0..steps) {
        val x = cross * i / steps
        val a = edge + amp * sin(x / wavelength * 2f * PI.toFloat())
        val p = map(a, x)
        path.lineTo(p.x, p.y)
    }
    val end = map(0f, cross)
    path.lineTo(end.x, end.y)
    path.close()
    return path
}

/** The wavy edge is static: Deck mode has no idle animation. */
internal fun DrawScope.drawBatteryFill(level: Float, dir: String, wave: Boolean, color: Color) {
    val path = batteryFillPath(level, dir, wave, size, this) ?: return
    drawPath(path, color)
}

/** The small name on Add widget's previews of widgets that never show a label. */
@Composable
internal fun PreviewLabel(text: String, color: Color, modifier: Modifier = Modifier) = Text(
    text, modifier, style = MaterialTheme.typography.labelMedium, color = color,
    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
)

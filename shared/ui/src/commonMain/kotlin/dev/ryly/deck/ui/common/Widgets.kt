package dev.ryly.deck.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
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
import dev.ryly.deck.data.DeckControl
import dev.ryly.deck.data.DesktopControl
import dev.ryly.deck.data.IconTapMode
import dev.ryly.deck.data.LiveState
import dev.ryly.deck.data.MediaKey
import dev.ryly.deck.data.ObsControl
import dev.ryly.deck.data.ProgressLook
import dev.ryly.deck.data.SliderLook
import dev.ryly.deck.data.Source
import dev.ryly.deck.data.SourceAction
import dev.ryly.deck.data.TextAlignMode
import dev.ryly.deck.data.TextSize
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Visual
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.defaultIconKey
import dev.ryly.deck.data.defaultTitle
import dev.ryly.deck.data.effectiveStyle
import dev.ryly.deck.data.hasIcon
import dev.ryly.deck.data.isHorizontal
import dev.ryly.deck.data.isRemote
import dev.ryly.deck.data.isWebLike
import dev.ryly.deck.data.primarySource
import dev.ryly.deck.data.staticCaps
import dev.ryly.deck.data.supportsTone
import dev.ryly.deck.res.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Every deck widget's drawing (v2), shared by the deck and the desktop editor.
// Dispatches cleanly on Visual, reading LiveState per Source through WidgetEnv.

interface WidgetEnv {
    val editing: Boolean get() = false
    val clock24: Boolean get() = true
    fun resolve(w: Widget): Widget = w
    @Composable fun live(source: Source): LiveState
    @Composable fun clockLive(): LiveState = LiveState()
    fun meter(source: Source): (() -> List<Float>?)? = null
    @Composable fun image(source: Source.Picture): ImageBitmap? = null
    @Composable fun appIcon(source: Source.App): (@Composable (Modifier) -> Unit)? = null
    @Composable fun failedAt(widgetId: Long): Long? = null
    fun act(widgetId: Long, source: Source?, action: SourceAction)
    fun editItem(widgetId: Long, itemId: String) {}
}

// --- Icons & Glyphs ------------------------------------------------------------------------------

fun iconByName(name: String): DrawableResource = Res.allDrawableResources[name] ?: Res.drawable.ic_widgets

val Widget.glyph: DrawableResource? get() = look.glyph?.let { GLYPHS[it] }
val Widget.badgeGlyph: DrawableResource? get() = look.badgeGlyph?.let { GLYPHS[it] }

fun Widget.iconOr(default: DrawableResource): DrawableResource = glyph ?: default
fun Widget.iconOr(default: Glyph): Glyph = glyph?.glyph ?: default

fun glyphName(key: String) = key.replace('_', ' ').replaceFirstChar { it.uppercase() }

fun defaultBadgeGlyph(w: Widget): DrawableResource = when (val src = w.visual.primarySource) {
    is Source.Desktop, is Source.Obs, is Source.Ai -> Res.drawable.ic_g_computer
    is Source.Ha -> Res.drawable.ic_home
    is Source.Web -> Res.drawable.ic_g_public
    else -> if (src?.isRemote == true) Res.drawable.ic_g_computer else Res.drawable.ic_g_videogame_asset
}

/** Resolves a [Source]'s icon (respecting [liveIcon] override from endpoint/integration). */
fun sourceGlyph(source: Source, liveIcon: String? = null): Glyph {
    if (!liveIcon.isNullOrBlank()) {
        if (source is Source.Ai) return aiProviderIcon(liveIcon).glyph
        glyphOf(liveIcon, null)?.let { return it }
    }
    return when (source) {
        is Source.Deck -> when (source.what) {
            DeckControl.POWER -> when (source.arg) {
                "restart" -> Res.drawable.ic_restart_alt
                "sleep" -> Res.drawable.ic_bedtime
                else -> Res.drawable.ic_power_settings_new
            }.glyph
            else -> iconByName(source.defaultIconKey()).glyph
        }
        is Source.Desktop -> when {
            source.what == DesktopControl.KEYS && source.mode == "text" -> Res.drawable.ic_g_text_fields.glyph
            else -> iconByName(source.defaultIconKey()).glyph
        }
        is Source.Ai -> aiProviderIcon(source.provider).glyph
        is Source.Web -> source.defaultIcon?.let { glyphOf(it, Res.drawable.ic_g_link) } ?: Res.drawable.ic_g_link.glyph
        else -> iconByName(source.defaultIconKey()).glyph
    }
}

fun defaultGlyph(w: Widget): Glyph {
    val src = w.visual.primarySource
    if (src != null) return sourceGlyph(src)
    return when (w.visual) {
        is Visual.Clock -> Res.drawable.ic_schedule.glyph
        is Visual.Text -> Res.drawable.ic_g_title.glyph
        Visual.Icon -> Res.drawable.ic_g_emoji_symbols.glyph
        is Visual.Panel -> Res.drawable.ic_tune.glyph
        is Visual.Meters -> Res.drawable.ic_g_auto_awesome.glyph
        else -> Res.drawable.ic_widgets.glyph
    }
}

private fun toggleIcons(source: Source): Pair<DrawableResource, DrawableResource> = when (source) {
    is Source.Deck -> when (source.what) {
        DeckControl.WIFI -> Res.drawable.ic_wifi to Res.drawable.ic_wifi_off
        DeckControl.BLUETOOTH -> Res.drawable.ic_bluetooth to Res.drawable.ic_bluetooth_disabled
        DeckControl.DND -> Res.drawable.ic_do_not_disturb_on to Res.drawable.ic_do_not_disturb_off
        DeckControl.TAP_SOUND -> Res.drawable.ic_touch_app to Res.drawable.ic_g_do_not_touch
        DeckControl.MEDIA -> Res.drawable.ic_pause to Res.drawable.ic_play_arrow
        else -> iconByName(source.defaultIconKey()).let { it to it }
    }
    is Source.Desktop -> when (source.what) {
        DesktopControl.VOLUME -> Res.drawable.ic_volume_off to Res.drawable.ic_volume_up
        DesktopControl.MIC -> Res.drawable.ic_g_mic to Res.drawable.ic_g_mic_off
        DesktopControl.MEDIA -> Res.drawable.ic_pause to Res.drawable.ic_play_arrow
        else -> iconByName(source.defaultIconKey()).let { it to it }
    }
    is Source.Obs -> when (source.what) {
        ObsControl.SOURCE -> Res.drawable.ic_visibility to Res.drawable.ic_visibility_off
        ObsControl.VCAM -> Res.drawable.ic_g_videocam to Res.drawable.ic_g_videocam_off
        ObsControl.INPUT -> Res.drawable.ic_volume_off to Res.drawable.ic_volume_up
        else -> iconByName(source.defaultIconKey()).let { it to it }
    }
    else -> iconByName(source.defaultIconKey()).let { it to it }
}

internal fun sliderIconFor(w: Widget, source: Source, live: LiveState): Glyph {
    w.glyph?.let { return it.glyph }
    live.icon?.let { glyphOf(it, null)?.let { g -> return g } }
    val off = live.muted || live.level <= 0f
    return when (source) {
        is Source.Deck -> when (source.what) {
            DeckControl.VOLUME -> if (off) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up
            DeckControl.MEDIA -> if (live.on) Res.drawable.ic_pause else Res.drawable.ic_play_arrow
            else -> iconByName(source.defaultIconKey())
        }.glyph
        is Source.Desktop -> when (source.what) {
            DesktopControl.VOLUME -> if (off) Res.drawable.ic_volume_off else Res.drawable.ic_volume_up
            DesktopControl.MIC -> if (off) Res.drawable.ic_g_mic_off else Res.drawable.ic_g_mic
            DesktopControl.MEDIA -> if (live.on) Res.drawable.ic_pause else Res.drawable.ic_play_arrow
            else -> iconByName(source.defaultIconKey())
        }.glyph
        else -> sourceGlyph(source, live.icon)
    }
}

fun applyTone(base: AccentColors, tone: Tone, supported: Boolean): AccentColors =
    if (!supported) base else when (tone) {
        Tone.BRIGHT -> base.copy(container = base.fill, onContainer = base.onFill)
        Tone.DIM -> base
        Tone.FLAT -> base.copy(container = Color.Transparent, onContainer = base.fill)
    }

// --- Top-level widget renderer -------------------------------------------------------------------

@Composable
fun WidgetContent(env: WidgetEnv, layoutWidget: Widget, enabled: Boolean) {
    val w = env.resolve(layoutWidget)
    val primary = w.visual.primarySource
    val rawLive = when {
        w.visual is Visual.Clock -> env.clockLive()
        primary != null -> env.live(primary)
        else -> LiveState()
    }
    val now = rememberLiveNow(w.look.label, rawLive, primary?.isWebLike == true)
    val live = rawLive.withTimes(now, env.clock24)
    val failedAt = env.failedAt(w.id)

    var flash by remember { mutableStateOf(false) }
    LaunchedEffect(failedAt) {
        if (failedAt == null) return@LaunchedEffect
        flash = true
        delay(1200)
        flash = false
        env.act(w.id, primary, SourceAction.ClearFailed)
    }

    val confirm = w.confirms(live.confirm)
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed, confirm) { if (armed) { if (confirm) delay(3000); armed = false } }
    val tap: (SourceAction) -> Unit = { a ->
        when {
            !confirm -> env.act(w.id, primary, a)
            !armed -> armed = true
            else -> { armed = false; env.act(w.id, primary, a) }
        }
    }

    val c = MaterialTheme.colorScheme
    val resolvedColorKey = w.look.color.ifEmpty { live.color ?: "primary" }
    val effectiveTone = w.look.tone ?: if (primary?.isWebLike == true) (live.tone ?: Tone.DIM) else Tone.DIM
    val baseColors = widgetColors(resolvedColorKey)
    val toned = applyTone(baseColors, effectiveTone, w.visual.supportsTone(live.progressLook))
    val colors = when {
        flash -> AccentColors(c.errorContainer, c.onErrorContainer, c.error, c.onError)
        armed -> AccentColors(c.error, c.onError, c.error, c.onError)
        else -> toned
    }

    val active = enabled && live.online
    val edit = { env.act(w.id, primary, SourceAction.Edit) }
    val alpha by animateFloatAsState(
        if ((live.online && !live.disabled) || env.editing) 1f else 0.4f,
        MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "online",
    )

    val under = when (val v = w.visual) {
        is Visual.Slider -> if (v.style == SliderLook.TRACK) c.background else c.surfaceContainerHigh
        is Visual.Meter -> if (v.effectiveStyle(live.progressLook).framed) {
            if (colors.container == Color.Transparent) c.background else colors.container
        } else c.surfaceContainerHigh
        is Visual.Toggle -> if (live.on || armed) colors.fill else c.surfaceContainerHigh
        else -> if (colors.container == Color.Transparent) c.background else colors.container
    }

    // Expand time tokens / endpoint timer in displayed label.
    val resolvedLabel = remember(w.look.label, live.label, live.until, live.since, now, env.clock24, primary) {
        val base = w.look.label.ifBlank { live.label.orEmpty() }
        val expanded = if (now > 0L) expandTimeTokens(base, live.until, live.since, now, env.clock24) else base
        if (expanded.isNotBlank()) expanded
        else if (primary?.isWebLike == true && now > 0L) timerTextFor(live.until, live.since, now).orEmpty()
        else w.visual.defaultTitle()
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
            when (val v = w.visual) {
                is Visual.Slider -> {
                    val caps = live.caps ?: v.source.staticCaps()
                    val isOff = live.muted || (v.source is Source.Ha && !live.on && live.level <= 0.001f)
                    val sliderColors = if (live.muted && v.style != SliderLook.TRACK) {
                        colors.copy(fill = colors.fill.copy(alpha = 0.35f), onFill = c.onSurface)
                    } else colors
                    val sliderLabel = live.previewLabel ?: (if (w.look.showLabel) resolvedLabel else null)
                    val iconTap: (() -> Unit)? = if (v.iconTap != IconTapMode.OFF && (caps.hasIconTap || live.hasIconAction)) {
                        { env.act(w.id, v.source, SourceAction.IconTap) }
                    } else null
                    val vertical = !v.isHorizontal(w.w, w.h)
                    val fmt: ((Float) -> String)? = if (live.formatSlider(0.5f, v.absoluteValue) != null) {
                        { f -> live.formatSlider(f, v.absoluteValue) ?: "${(f * 100f).roundToInt()}%" }
                    } else null
                    val meter = if (v.showMeter) env.meter(v.source) else null
                    if (v.style == SliderLook.TRACK) {
                        TrackSlider(
                            value = live.level.coerceIn(0f, 1f),
                            onValueChange = { env.act(w.id, v.source, SourceAction.SetLevel(it)) },
                            icon = sliderIconFor(w, v.source, live),
                            colors = colors,
                            modifier = Modifier.fillMaxSize(),
                            vertical = vertical,
                            enabled = active,
                            showIcon = w.look.showIcon,
                            alwaysShowValue = v.alwaysShowValue,
                            format = fmt,
                            commitOnRelease = caps.horizontalSlider,
                            onIconTap = iconTap,
                            meter = meter,
                            label = sliderLabel,
                            muted = isOff,
                            badge = if (w.look.showBadge) (w.badgeGlyph ?: defaultBadgeGlyph(w)) else null,
                            badgeUnder = under,
                        )
                    } else {
                        BigSlider(
                            value = live.level.coerceIn(0f, 1f),
                            onValueChange = { env.act(w.id, v.source, SourceAction.SetLevel(it)) },
                            icon = sliderIconFor(w, v.source, live),
                            colors = sliderColors,
                            modifier = Modifier.fillMaxSize(),
                            vertical = vertical,
                            enabled = active,
                            corner = 32.dp,
                            showIcon = w.look.showIcon,
                            alwaysShowValue = v.alwaysShowValue,
                            handle = true,
                            commitOnRelease = caps.horizontalSlider,
                            format = fmt,
                            onIconTap = iconTap,
                            meter = meter,
                            label = sliderLabel,
                        )
                    }
                }

                is Visual.Toggle -> {
                    val (onRes, offRes) = toggleIcons(v.source)
                    val onGlyph = live.icon?.let { glyphOf(it, null) } ?: if (v.source is Source.Web) sourceGlyph(v.source) else onRes.glyph
                    val offGlyph = live.iconOff?.let { glyphOf(it, null) } ?: live.icon?.let { glyphOf(it, null) } ?: if (v.source is Source.Web) sourceGlyph(v.source) else offRes.glyph
                    val labelText = live.caption ?: resolvedLabel
                    val showLbl = live.caption != null || w.look.showLabel
                    ToggleWidget(
                        w = w,
                        shapeOn = v.shapeOn ?: w.look.shape,
                        labelText = labelText,
                        showLabel = showLbl,
                        colors = colors,
                        on = live.on,
                        onIcon = onGlyph,
                        offIcon = offGlyph,
                        enabled = active,
                        onLongClick = edit,
                        armed = armed,
                        onToggle = { tap(SourceAction.Toggle) },
                    )
                }

                is Visual.Button -> when (val src = v.source) {
                    is Source.App -> AppWidget(env, live, w, src, colors, active, edit)
                    is Source.Desktop -> if (src.what == DesktopControl.KEYS) {
                        KeysWidget(env, w, src, colors, active, edit, armed, tap)
                    } else {
                        val icon = if (armed) Res.drawable.ic_check.glyph else w.iconOr(sourceGlyph(src, live.icon))
                        ButtonWidget(w, resolvedLabel, colors, icon, active, edit, animatePress = !live.disabled) { tap(SourceAction.Press) }
                    }
                    else -> {
                        val icon = if (armed) Res.drawable.ic_check.glyph else w.iconOr(sourceGlyph(src, live.icon))
                        if (live.holds) {
                            HoldButton(w, resolvedLabel, colors, icon, active) { down -> env.act(w.id, src, SourceAction.Hold(down)) }
                        } else {
                            ButtonWidget(w, resolvedLabel, colors, icon, active, edit, animatePress = !live.disabled) { tap(SourceAction.Press) }
                        }
                    }
                }

                is Visual.Media -> MediaWidget(env, live, w, v.source, colors, active)
                is Visual.Meter -> MeterWidget(env, w, v, live, colors, effectiveTone, now, active, edit)
                is Visual.Picture -> PictureWidget(env.image(v.source), live.previewLabel, v, w)
                is Visual.Drawing -> DrawingWidget(live, failedAt, w, colors, active, live.holds, edit) { env.act(w.id, v.source, it) }
                is Visual.Clock -> ClockWidget(live, w, v, colors)
                is Visual.Text -> TextWidget(w, v.text, v.size, v.align, colors, icon = null, requireExplicitIcon = false)
                is Visual.Value -> {
                    val text = live.previewLabel ?: w.look.label.ifBlank { live.valueText ?: live.caption ?: live.label ?: v.source.defaultTitle() }
                    val icon = live.icon?.let { glyphOf(it, null) } ?: (v.source as? Source.Web)?.defaultIcon?.let { glyphOf(it, null) }
                    TextWidget(w, text, v.size, v.align, colors, icon = icon, requireExplicitIcon = v.source is Source.Web)
                }
                Visual.Icon -> IconWidget(w, colors)
                is Visual.Panel -> PanelWidget(env, w, v, colors, effectiveTone, active, edit)
                is Visual.Meters -> MetersWidget(env, w, v, colors, effectiveTone, active, edit)
            }

            val badgeInTrack = w.visual is Visual.Slider && (w.visual as Visual.Slider).style == SliderLook.TRACK && w.look.showIcon
            if (w.visual.hasIcon && w.look.showBadge && !badgeInTrack) {
                CornerBadge(w.badgeGlyph ?: defaultBadgeGlyph(w), c.onSurface, under, Modifier.align(Alignment.BottomEnd))
            }
        }
        if (live.problem) CornerBadge(Res.drawable.ic_g_warning, c.error, under, Modifier.align(Alignment.TopEnd))
    }
}

@Composable
private fun CornerBadge(icon: DrawableResource, tint: Color, under: Color, modifier: Modifier) {
    val outline by animateColorAsState(under, MaterialTheme.motionScheme.fastEffectsSpec(), label = "badgeOutline")
    val badgeSize = 22.dp
    val r = 2.dp
    val d = 1.4.dp
    Box(modifier.padding(10.dp).size(badgeSize + r * 2), contentAlignment = Alignment.Center) {
        for ((x, y) in listOf(-r to 0.dp, r to 0.dp, 0.dp to -r, 0.dp to r, -d to -d, d to -d, -d to d, d to d)) {
            Ico(icon, Modifier.graphicsLayer { translationX = x.toPx(); translationY = y.toPx() }, tint = outline, size = badgeSize)
        }
        Ico(icon, tint = tint, size = badgeSize)
    }
}

@Composable
private fun HoldButton(w: Widget, labelText: String, colors: AccentColors, icon: Glyph, enabled: Boolean, onHold: (Boolean) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hold by rememberUpdatedState(onHold)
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
            if (down) hold(false)
        }
    }
    ShapedButton(w.look.shape, w.look.shape, colors.container, enabled, onLongClick = {}, onClick = {}, interaction = interaction) { side, rot ->
        IconLabel(w.look.showIcon, w.look.showLabel, labelText, icon, colors.onContainer, side, rot)
    }
}

@Composable
private fun KeysWidget(
    env: WidgetEnv,
    w: Widget,
    src: Source.Desktop,
    colors: AccentColors,
    enabled: Boolean,
    edit: () -> Unit,
    armed: Boolean,
    tap: (SourceAction) -> Unit,
) {
    val textMode = src.mode == "text"
    val arg = src.arg
    val hold = !textMode && src.hold && !arg.isNullOrBlank()
    val icon = if (armed) Res.drawable.ic_check.glyph else w.iconOr(sourceGlyph(src))
    val labelText = w.look.label.ifBlank {
        if (textMode) arg?.take(16).orEmpty() else arg?.uppercase()?.replace("+", " + ").orEmpty()
    }.ifBlank { "Keystroke" }
    if (hold) {
        androidx.compose.runtime.key(arg) {
            HoldButton(w, labelText, colors, icon, enabled) { down -> env.act(w.id, src, SourceAction.Hold(down)) }
        }
    } else {
        ButtonWidget(w, labelText, colors, icon, enabled, edit) { tap(SourceAction.Press) }
    }
}

@Composable
private fun TextWidget(
    w: Widget,
    text: String,
    size: TextSize,
    align: TextAlignMode,
    colors: AccentColors,
    icon: Glyph?,
    requireExplicitIcon: Boolean,
) {
    val center = align == TextAlignMode.CENTER
    val measurer = rememberTextMeasurer()
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = if (center) Alignment.Center else Alignment.CenterStart,
        ) {
            val d = LocalDensity.current
            val factor = when (size) { TextSize.SMALL -> 0.3f; TextSize.LARGE -> 0.62f; TextSize.MEDIUM -> 0.44f }
            val max = with(d) { (minOf(maxHeight, 200.dp) * factor).toSp() }
            val base = MaterialTheme.typography.headlineLarge
            val hasIcon = w.look.showIcon && (!requireExplicitIcon || w.glyph != null || icon != null)
            val maxW = constraints.maxWidth
            val maxH = constraints.maxHeight
            val fontSize = remember(text, maxW, maxH, max, hasIcon, base, d) {
                fitTextWithIcon(measurer, text, base, max, maxW, maxH, hasIcon, d)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasIcon) {
                    val dp = with(d) { fontSize.toDp() }
                    Ico(w.iconOr(icon ?: defaultGlyph(w)), tint = colors.onContainer, size = dp * 1.15f)
                    Spacer(Modifier.width(dp * 0.4f))
                }
                BasicText(
                    text,
                    style = base.copy(color = colors.onContainer, fontSize = fontSize, lineHeight = fontSize * 1.15f, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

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

@Composable
private fun IconWidget(w: Widget, colors: AccentColors) {
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            val side = min(maxWidth.value, maxHeight.value).dp
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Ico(w.iconOr(Res.drawable.ic_g_emoji_symbols), tint = colors.onContainer, size = side * if (w.look.showLabel) 0.5f else 0.66f)
                if (w.look.showLabel) {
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShapedButton(
    shapeOff: Int,
    shapeOn: Int,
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
    val morphing = on != null && shapeOn != shapeOff
    val density = LocalDensity.current
    val morph = remember(shapeOff, shapeOn, morphing, density) { if (morphing) ShapeMorph(shapeOff, shapeOn, density) else null }
    val t by animateFloatAsState(if (on == true) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "t")
    val shownIndex = if (on == true) shapeOn else shapeOff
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

private class ShapeMorph(private val from: Int, private val to: Int, private val density: Density) {
    private var size = Size.Unspecified
    private var morph: Morph? = null

    private fun polygon(index: Int, w: Float, h: Float): RoundedPolygon {
        val short = min(w, h)
        return when (index) {
            0 -> RoundedPolygon.rectangle(w, h, CornerRounding(min(with(density) { 32.dp.toPx() }, short / 2f - 1f)), centerX = w / 2f, centerY = h / 2f)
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
        override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(path(size, t))
    }

    private companion object {
        val POLYGONS = listOf(MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Arch)
    }
}

@Composable
private fun IconLabel(showIcon: Boolean, showLabel: Boolean, labelText: String, icon: Glyph, tint: Color, side: Dp, rot: Float) {
    Column(Modifier.graphicsLayer { rotationZ = -rot }, horizontalAlignment = Alignment.CenterHorizontally) {
        if (showIcon) Ico(icon, tint = tint, size = (side * 0.3f).coerceIn(28.dp, 72.dp))
        if (showLabel) {
            if (showIcon) Spacer(Modifier.height(8.dp))
            Text(
                labelText,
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
    w: Widget,
    labelText: String,
    colors: AccentColors,
    icon: Glyph,
    enabled: Boolean,
    onLongClick: () -> Unit,
    animatePress: Boolean = true,
    onClick: () -> Unit,
) = ShapedButton(w.look.shape, w.look.shape, colors.container, enabled, onLongClick, onClick, animatePress = animatePress) { side, rot ->
    IconLabel(w.look.showIcon, w.look.showLabel, labelText, icon, colors.onContainer, side, rot)
}

@Composable
private fun ToggleWidget(
    w: Widget,
    shapeOn: Int,
    labelText: String,
    showLabel: Boolean,
    colors: AccentColors,
    on: Boolean,
    onIcon: Glyph,
    offIcon: Glyph,
    enabled: Boolean,
    onLongClick: () -> Unit,
    armed: Boolean,
    onToggle: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (on || armed) colors.onFill else c.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fg")
    val off = c.surfaceContainerHigh
    ShapedButton(w.look.shape, shapeOn, if (on || armed) colors.fill else off, enabled, onLongClick, onToggle, on = on) { side, rot ->
        IconLabel(w.look.showIcon, showLabel, labelText, if (armed) Res.drawable.ic_check.glyph else w.iconOr(if (on) onIcon else offIcon), fg, side, rot)
    }
}

@Composable
private fun AppWidget(
    env: WidgetEnv,
    live: LiveState,
    w: Widget,
    src: Source.App,
    colors: AccentColors,
    enabled: Boolean,
    onLongClick: () -> Unit,
) {
    val app = env.appIcon(src)
    val inline = w.w > w.h && !isPolygon(w.look.shape) && w.look.showIcon && w.look.showLabel
    ShapedButton(w.look.shape, w.look.shape, colors.container, enabled, onLongClick, {
        env.act(w.id, src, SourceAction.Press)
    }) { side, rot ->
        val text = w.look.label.ifBlank { live.label.orEmpty() }
        val glyph = w.glyph
        when {
            app == null -> IconLabel(true, w.look.showLabel, text.ifBlank { "App" }, Res.drawable.ic_add.glyph, colors.onContainer, side, rot)
            inline -> InlineIconLabel(text, colors.onContainer, side, rot) {
                if (glyph != null) {
                    Ico(glyph, tint = colors.onContainer, size = (side * 0.36f).coerceIn(28.dp, 72.dp))
                } else {
                    val s = (side * 0.58f).coerceAtMost(160.dp)
                    Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { app(Modifier.fillMaxSize()) }
                }
            }
            glyph != null -> IconLabel(w.look.showIcon, w.look.showLabel, text, glyph.glyph, colors.onContainer, side, rot)
            else -> Column(Modifier.graphicsLayer { rotationZ = -rot }, horizontalAlignment = Alignment.CenterHorizontally) {
                val s = (side * if (w.look.showLabel) 0.5f else 0.62f).coerceAtMost(160.dp)
                if (w.look.showIcon) Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { app(Modifier.fillMaxSize()) }
                if (w.look.showLabel) {
                    if (w.look.showIcon) Spacer(Modifier.height(8.dp))
                    Text(
                        text, style = MaterialTheme.typography.labelLarge, color = colors.onContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
            }
        }
    }
}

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
private fun MediaWidget(env: WidgetEnv, live: LiveState, w: Widget, source: Source, colors: AccentColors, enabled: Boolean) {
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
                if (wide) MediaButton(Res.drawable.ic_skip_previous, btn * 0.8f, colors, false, enabled) { env.act(w.id, source, SourceAction.Media(MediaKey.PREVIOUS)) }
                MediaButton(if (playing) Res.drawable.ic_pause else Res.drawable.ic_play_arrow, btn, colors, true, enabled, morph = playing) {
                    env.act(w.id, source, SourceAction.Media(MediaKey.PLAY_PAUSE))
                }
                if (wide) MediaButton(Res.drawable.ic_skip_next, btn * 0.8f, colors, false, enabled) { env.act(w.id, source, SourceAction.Media(MediaKey.NEXT)) }
            }
            if (vertical) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) { content() }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) { content() }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaButton(
    icon: DrawableResource,
    size: Dp,
    colors: AccentColors,
    primary: Boolean,
    enabled: Boolean,
    morph: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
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

@Composable
private fun ClockWidget(live: LiveState, w: Widget, clock: Visual.Clock, colors: AccentColors) {
    val time = live.time.ifEmpty { "12:00" }
    val ampm = if (clock.showAmPm) live.ampm else ""
    val date = live.previewLabel ?: live.date
    val showDate = live.previewLabel != null || ((w.h >= 2 || w.w >= 3) && clock.showDate)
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

internal fun DrawScope.drawBatteryFill(level: Float, dir: String, wave: Boolean, color: Color) {
    val path = batteryFillPath(level, dir, wave, size, this) ?: return
    drawPath(path, color)
}

@Composable
internal fun PreviewLabel(text: String, color: Color, modifier: Modifier = Modifier) = Text(
    text,
    style = MaterialTheme.typography.labelLarge,
    color = color.copy(alpha = 0.85f),
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
    modifier = modifier.padding(bottom = 2.dp),
)

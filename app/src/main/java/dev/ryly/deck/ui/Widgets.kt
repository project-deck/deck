package dev.ryly.deck.ui

import android.content.ComponentName
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.rectangle
import androidx.graphics.shapes.toPath
import androidx.graphics.shapes.transformed
import kotlin.math.PI
import kotlin.math.sin
import dev.ryly.deck.Idle
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.R
import dev.ryly.deck.data.ScreenOffMethod
import dev.ryly.deck.data.Tone
import dev.ryly.deck.data.Widget
import dev.ryly.deck.data.WidgetType
import dev.ryly.deck.sys.Root
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun WidgetContent(vm: MainViewModel, w: Widget, enabled: Boolean) {
    val base = widgetColors(w.color)
    val colors = toneColors(w, base)
    val scope = rememberCoroutineScope()
    val edit = { vm.editing = true }
    when (w.type) {
        WidgetType.BRIGHTNESS -> {
            val system by vm.device.brightness.collectAsState()
            val v = if (vm.settings.deckBrightnessOn) vm.settings.deckBrightness else system
            BigSlider(
                v, vm::setDeckBrightness, w.iconOr(w.type.icon), colors, Modifier.fillMaxSize(), enabled = enabled, corner = 32.dp,
                showIcon = w.showIcon, alwaysShowValue = w.alwaysShowValue, handle = true,
                // Backlight level 1..255, the same curve DeviceState writes.
                absolute = if (w.absoluteValue) { x -> (x * x * 255).roundToInt().coerceIn(1, 255) } else null,
            )
        }
        WidgetType.VOLUME -> {
            val v by vm.device.volume.collectAsState()
            val max = vm.device.maxVolume
            BigSlider(
                v, vm.device::setVolume,
                w.glyph ?: if (v <= 0f) R.drawable.ic_volume_off else w.type.icon,
                colors, Modifier.fillMaxSize(), enabled = enabled, corner = 32.dp,
                showIcon = w.showIcon, alwaysShowValue = w.alwaysShowValue, handle = true,
                absolute = if (w.absoluteValue) { x -> (x * max).roundToInt() } else null,
            )
        }
        WidgetType.SCREEN_OFF -> ButtonWidget(w, colors, w.iconOr(w.type.icon), enabled, edit) {
            if (vm.settings.screenOffMethod == ScreenOffMethod.LOCK) scope.launch { Root.sleep() } else vm.idle = Idle.OFF
        }
        WidgetType.LAUNCHER -> ButtonWidget(w, colors, w.iconOr(w.type.icon), enabled, edit) { vm.goHome() }
        WidgetType.POWER -> PowerWidget(w, colors, enabled, edit)
        WidgetType.APP -> AppWidget(vm, w, colors, enabled, edit)
        WidgetType.MEDIA -> MediaWidget(vm, w, colors, enabled)
        WidgetType.CLOCK -> ClockWidget(vm, w, colors)
        WidgetType.BATTERY -> BatteryWidget(vm, w, colors)
        WidgetType.WIFI -> {
            val on by vm.device.wifiOn.collectAsState()
            ToggleWidget(w, colors, on, R.drawable.ic_wifi, R.drawable.ic_wifi_off, enabled, edit) {
                scope.launch { vm.device.setWifi(!on) }
            }
        }
        WidgetType.BLUETOOTH -> {
            val on by vm.device.btOn.collectAsState()
            ToggleWidget(w, colors, on, R.drawable.ic_bluetooth, R.drawable.ic_bluetooth_disabled, enabled, edit) {
                scope.launch { vm.device.setBluetooth(!on) }
            }
        }
        WidgetType.DND -> {
            val on by vm.device.dnd.collectAsState()
            ToggleWidget(w, colors, on, R.drawable.ic_do_not_disturb_on, R.drawable.ic_do_not_disturb_off, enabled, edit) {
                scope.launch { vm.device.setDnd(!on) }
            }
        }
        WidgetType.TAP_SOUND -> ToggleWidget(
            w, colors, vm.settings.tapSounds, R.drawable.ic_touch_app, R.drawable.ic_g_do_not_touch, enabled, edit,
        ) { vm.setTapSounds(!vm.settings.tapSounds) }
        WidgetType.TEXT -> TextWidget(w, colors)
        WidgetType.ICON -> IconWidget(w, colors)
    }
}

/**
 * Single-color widgets draw from container/onContainer: dim as is, bright swaps in the fill pair,
 * flat drops the background and colors the content with the fill.
 */
fun toneColors(w: Widget, base: AccentColors): AccentColors = if (!w.type.toned) base else when (w.tone) {
    Tone.BRIGHT -> base.copy(container = base.fill, onContainer = base.onFill)
    Tone.DIM -> base
    Tone.FLAT -> base.copy(container = Color.Transparent, onContainer = base.fill)
}

/** Text options: "align" = "center" (default start), "size" = "s" / "l" (default medium). */
@Composable
private fun TextWidget(w: Widget, colors: AccentColors) {
    val center = w.opt("align") == "center"
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container)) {
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 10.dp),
            contentAlignment = if (center) Alignment.Center else Alignment.CenterStart,
        ) {
            val d = LocalDensity.current
            val factor = when (w.opt("size")) { "s" -> 0.3f; "l" -> 0.62f; else -> 0.44f }
            // Sized from the height (one row reads as a title), shrunk to fit the width.
            val max = with(d) { (minOf(maxHeight, 200.dp) * factor).toSp() }
            var actual by remember(max) { mutableStateOf(max) }
            val base = MaterialTheme.typography.headlineLarge
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (w.showIcon) {
                    Ico(w.iconOr(w.type.icon), tint = colors.onContainer, size = with(d) { actual.toDp() } * 1.15f)
                    Spacer(Modifier.width(with(d) { actual.toDp() } * 0.4f))
                }
                BasicText(
                    w.displayLabel,
                    style = base.copy(color = colors.onContainer, fontSize = max, lineHeight = max * 1.15f, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(minFontSize = 10.sp, maxFontSize = max),
                    onTextLayout = { actual = it.layoutInput.style.fontSize },
                )
            }
        }
    }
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
                Ico(w.iconOr(w.type.icon), tint = colors.onContainer, size = side * if (w.showLabel) 0.5f else 0.66f)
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
    content: @Composable (side: Dp, rotation: Float) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val p by animateFloatAsState(if (pressed) 1f else 0f, MaterialTheme.motionScheme.fastSpatialSpec(), label = "p")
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
                val m = android.graphics.Matrix().apply {
                    postTranslate(-(b[0] + b[2]) / 2f, -(b[1] + b[3]) / 2f)
                    postScale(scale, scale)
                    postTranslate(w / 2f, h / 2f)
                }
                src.transformed(m)
            }
        }
    }

    fun path(s: Size, t: Float): androidx.compose.ui.graphics.Path {
        if (s != size || morph == null) {
            size = s
            morph = Morph(polygon(from, s.width, s.height), polygon(to, s.width, s.height))
        }
        return morph!!.toPath(t, android.graphics.Path()).asComposePath()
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
private fun IconLabel(w: Widget, @DrawableRes icon: Int, tint: Color, side: Dp, rot: Float) {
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
    w: Widget, colors: AccentColors, @DrawableRes icon: Int, enabled: Boolean, onLongClick: () -> Unit, onClick: () -> Unit,
) = ShapedButton(w, colors.container, enabled, onLongClick, onClick) { side, rot ->
    IconLabel(w, icon, colors.onContainer, side, rot)
}

@Composable
private fun ToggleWidget(
    w: Widget, colors: AccentColors, on: Boolean, @DrawableRes onIcon: Int, @DrawableRes offIcon: Int,
    enabled: Boolean, onLongClick: () -> Unit, onToggle: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val fg by animateColorAsState(if (on) colors.onFill else c.onSurfaceVariant, MaterialTheme.motionScheme.fastEffectsSpec(), label = "fg")
    val off = c.surfaceContainerHigh
    ShapedButton(w, if (on) colors.fill else off, enabled, onLongClick, onToggle, on = on) { side, rot ->
        IconLabel(w, w.iconOr(if (on) onIcon else offIcon), fg, side, rot)
    }
}

/** Power actions need a second tap within 3s, so a stray touch can't shut the device down. */
@Composable
private fun PowerWidget(w: Widget, colors: AccentColors, enabled: Boolean, onLongClick: () -> Unit) {
    val scope = rememberCoroutineScope()
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { delay(3000); armed = false } }
    val action = w.opt("action") ?: "off"
    val icon = w.iconOr(
        when (action) {
            "restart" -> R.drawable.ic_restart_alt
            "sleep" -> R.drawable.ic_bedtime
            else -> R.drawable.ic_power_settings_new
        },
    )
    val c = MaterialTheme.colorScheme
    ShapedButton(w, if (armed) c.error else colors.container, enabled, onLongClick, {
        if (!armed) {
            armed = true
        } else {
            armed = false
            scope.launch {
                when (action) {
                    "restart" -> Root.reboot()
                    "sleep" -> Root.sleep()
                    else -> Root.shutdown()
                }
            }
        }
    }) { side, rot ->
        IconLabel(w, if (armed) R.drawable.ic_check else icon, if (armed) c.onError else colors.onContainer, side, rot)
    }
}

@Composable
private fun AppWidget(vm: MainViewModel, w: Widget, colors: AccentColors, enabled: Boolean, onLongClick: () -> Unit) {
    val cn = w.opt("app")?.let { ComponentName.unflattenFromString(it) }
    val app = cn?.let { c -> vm.appList.find { it.component == c } }
    val inline = w.w > w.h && !isPolygon(w.shape) && w.showIcon && w.showLabel
    ShapedButton(w, colors.container, enabled, onLongClick, {
        if (app != null) vm.apps.launch(app.component) else { vm.editing = true; vm.editingWidget = w.id }
    }) { side, rot ->
        if (app != null && w.glyph != null) {
            val text = w.label.ifBlank { app.label }
            if (inline) {
                Row(
                    Modifier.graphicsLayer { rotationZ = -rot }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Ico(w.glyph!!, tint = colors.onContainer, size = (side * 0.36f).coerceIn(28.dp, 72.dp))
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text,
                        style = if (side > 160.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        color = colors.onContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                // A custom glyph replaces the app's own icon.
                IconLabel(w.copy(label = text), w.glyph!!, colors.onContainer, side, rot)
            }
        } else if (app != null) {
            val text = w.label.ifBlank { app.label }
            if (inline) {
                val s = (side * 0.58f).coerceAtMost(160.dp)
                Row(
                    Modifier.graphicsLayer { rotationZ = -rot }.padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text,
                        style = if (side > 160.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                        color = colors.onContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Column(Modifier.graphicsLayer { rotationZ = -rot }, horizontalAlignment = Alignment.CenterHorizontally) {
                    val s = (side * if (w.showLabel) 0.5f else 0.62f).coerceAtMost(160.dp)
                    if (w.showIcon) Box(Modifier.size(s).clip(RoundedCornerShape(s * 0.28f))) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                    if (w.showLabel) {
                        if (w.showIcon) Spacer(Modifier.height(8.dp))
                        Text(
                            text, style = MaterialTheme.typography.labelLarge, color = colors.onContainer,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
            }
        } else {
            IconLabel(w.withShowIcon(true), R.drawable.ic_add, colors.onContainer, side, rot)
        }
    }
}

@Composable
private fun MediaWidget(vm: MainViewModel, w: Widget, colors: AccentColors, enabled: Boolean) {
    val playing by vm.device.playing.collectAsState()
    val wide = w.w >= 2 || w.h >= 2
    val vertical = w.h > w.w
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
            val n = if (wide) 3 else 1
            val along = if (vertical) maxHeight else maxWidth
            val cross = if (vertical) maxWidth else maxHeight
            val btn = min(cross.value, (along.value - 12f * (n - 1)) / n).dp
            val content: @Composable () -> Unit = {
                if (wide) MediaButton(R.drawable.ic_skip_previous, btn * 0.8f, colors, false, enabled) { vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                MediaButton(if (playing) R.drawable.ic_pause else R.drawable.ic_play_arrow, btn, colors, true, enabled, morph = playing) {
                    vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                }
                if (wide) MediaButton(R.drawable.ic_skip_next, btn * 0.8f, colors, false, enabled) { vm.device.mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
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
    @DrawableRes icon: Int, size: Dp, colors: AccentColors, primary: Boolean, enabled: Boolean,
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

@Composable
private fun ClockWidget(vm: MainViewModel, w: Widget, colors: AccentColors) {
    val (time, ampm) = clockText(vm.settings.clock)
    val now by produceState(System.currentTimeMillis(), time) { value = System.currentTimeMillis() }
    val showDate = (w.h >= 2 || w.w >= 3) && w.opt("date") != "0"
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(colors.container),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            val d = LocalDensity.current
            val size = with(d) { min(maxHeight.toPx() * if (showDate) 0.42f else 0.6f, maxWidth.toPx() * 0.26f).toSp() }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    buildAnnotatedString {
                        append(time)
                        if (ampm.isNotEmpty()) withStyle(SpanStyle(fontSize = size * 0.4f)) { append(ampm) }
                    },
                    fontSize = size, fontWeight = FontWeight.Medium, color = colors.onContainer, maxLines = 1,
                )
                if (showDate) {
                    Text(
                        SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date(now)),
                        fontSize = size * 0.28f, color = colors.onContainer.copy(alpha = 0.75f), maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Battery fill. Options: "dir" up/down/left/right, "wave" = "1" for a wavy edge, "icon" = "1". */
@Composable
private fun BatteryWidget(vm: MainViewModel, w: Widget, colors: AccentColors) {
    val b by vm.device.battery.collectAsState()
    val level by animateFloatAsState(b.level / 100f, tween(300), label = "lvl")
    val c = MaterialTheme.colorScheme
    val dir = w.opt("dir") ?: "up"
    val wave = w.opt("wave") == "1"
    val showIcon = w.showIcon
    val fill = if (b.level <= 15 && !b.plugged) c.error else colors.fill
    BoxWithConstraints(
        Modifier.fillMaxSize().clip(RoundedCornerShape(32.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) { drawBatteryFill(level, dir, wave, fill) }
        val d = LocalDensity.current
        val extras = (if (showIcon) 1 else 0) + (if (w.showLabel) 1 else 0)
        val size = with(d) { min(maxHeight.toPx() * (0.36f - 0.07f * extras), maxWidth.toPx() * 0.3f).toSp() }
        // The center is covered once the fill passes halfway, whichever way it runs.
        val fg = if (level > 0.5f) colors.onFill else c.onSurface
        val iconSize = (min(maxWidth.value, maxHeight.value) * 0.2f).dp.coerceIn(20.dp, 48.dp)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (showIcon) {
                Ico(
                    w.glyph ?: if (b.plugged) R.drawable.ic_power else R.drawable.ic_battery_full,
                    tint = fg, size = iconSize,
                )
            }
            Text(
                buildAnnotatedString {
                    append("${b.level}")
                    withStyle(SpanStyle(fontSize = size * 0.5f)) { append("%") }
                },
                fontSize = size, fontWeight = FontWeight.SemiBold, color = fg,
            )
            if (w.showLabel) {
                Text(
                    w.displayLabel, style = MaterialTheme.typography.labelLarge, color = fg,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 12.dp),
                )
            } else if (b.plugged && !showIcon) {
                BatteryGlyph(b.level / 100f, true)
            }
        }
    }
}

/** The wavy edge is static: the deck has no idle animation (see docs/launcher.md). */
private fun DrawScope.drawBatteryFill(level: Float, dir: String, wave: Boolean, color: Color) {
    if (level <= 0f) return
    val vertical = dir == "up" || dir == "down"
    val along = if (vertical) size.height else size.width
    val cross = if (vertical) size.width else size.height
    val edge = along * level // distance of the fill edge from where the fill starts
    if (!wave || level >= 0.999f) {
        when (dir) {
            "down" -> drawRect(color, Offset.Zero, Size(size.width, edge))
            "right" -> drawRect(color, Offset.Zero, Size(edge, size.height))
            "left" -> drawRect(color, Offset(size.width - edge, 0f), Size(edge, size.height))
            else -> drawRect(color, Offset(0f, size.height - edge), Size(size.width, edge))
        }
        return
    }
    // Build the shape in "fill runs along +a from a=0" coordinates, then map to the real direction.
    // Fixed-size ripples, so every widget size gets the same fine wave.
    val amp = min(along * 0.015f, 2.dp.toPx())
    val wavelength = 28.dp.toPx()
    fun map(a: Float, x: Float): Offset = when (dir) {
        "down" -> Offset(x, a)
        "right" -> Offset(a, x)
        "left" -> Offset(size.width - a, x)
        else -> Offset(x, size.height - a)
    }
    val path = Path()
    val start = map(0f, 0f)
    path.moveTo(start.x, start.y)
    val steps = (cross / 2.dp.toPx()).toInt().coerceAtLeast(16)
    for (i in 0..steps) {
        val x = cross * i / steps
        val a = edge + amp * sin(x / wavelength * 2f * PI.toFloat())
        val p = map(a, x)
        path.lineTo(p.x, p.y)
    }
    val end = map(0f, cross)
    path.lineTo(end.x, end.y)
    path.close()
    drawPath(path, color)
}

package dev.ryly.deck.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateFormat
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ryly.deck.MainViewModel
import dev.ryly.deck.Panel
import dev.ryly.deck.R
import dev.ryly.deck.SettingsSection
import dev.ryly.deck.data.AppRepository
import dev.ryly.deck.data.ClockFormat
import dev.ryly.deck.sys.NetType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import java.util.Calendar
import kotlin.math.roundToInt

// Layout fractions measured from the Switch 2 home screen (relative to screen height/width).
private const val ROW_TOP = 0.275f
private const val TILE = 0.355f
private const val DOCK_CENTER = 0.776f
private const val SIDE = 0.083f

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LauncherScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val recents = vm.recents
    val listState = rememberLazyListState()
    var focusedLabel by remember { mutableStateOf<String?>(null) }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var labelX by remember { mutableFloatStateOf(0f) }
    var buttonLabel by remember { mutableStateOf<String?>(null) }
    var buttonX by remember { mutableFloatStateOf(0f) }
    var touchedKey by remember { mutableStateOf<String?>(null) }
    val inputMode = LocalInputModeManager.current.inputMode
    LaunchedEffect(inputMode, vm.allApps, vm.settingsOpen, vm.panel) {
        if (inputMode != InputMode.Touch || vm.allApps || vm.settingsOpen || vm.panel != null) touchedKey = null
    }

    // The most recent app is focused by default: on start, on Home, on returning from an app, and
    // whenever the most recent app changes (lazy lists otherwise keep the old first item in view
    // after a reorder). Under touch, focus can't land on a tile, so autoFocus() retries when the
    // gamepad is first used.
    val firstTile = autoFocus()
    LaunchedEffect(vm.resetTick, recents.firstOrNull()?.key) {
        touchedKey = null
        listState.scrollToItem(0)
        // Land after FocusLayer's own restore (80 ms) when an overlay just closed.
        delay(120)
        if (recents.isNotEmpty()) runCatching { firstTile.requestFocus() }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) { detectTapGestures { touchedKey = null } },
    ) {
        val h = maxHeight
        val w = maxWidth
        val tile = h * TILE
        val side = w * SIDE

        StatusBar(
            vm,
            Modifier
                .fillMaxWidth()
                .padding(top = h * 0.107f - 18.dp)
                .padding(horizontal = w * 0.045f),
        )

        // Name of the focused tile, centered over it.
        val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedContent(
            focusedLabel,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            // Sits well clear of the focused tile's ring (the tile scales up on focus).
            modifier = Modifier.fillMaxWidth().offset(y = h * ROW_TOP - 50.dp),
            label = "title",
        ) { label ->
            if (label != null) CenteredAt(
                label,
                labelX,
                MaterialTheme.colorScheme.primary,
                (tile * 1.6f),
            )
        }

        val density = LocalDensity.current
        val keepMargin = remember(density, side) {
            // Keep the focused tile (and its ring) the side margin away from the edges.
            val m = with(density) { side.toPx() }
            object : BringIntoViewSpec {
                override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                    val start = offset - m
                    val end = offset + size + m - containerSize
                    return when {
                        start < 0 -> start; end > 0 -> end; else -> 0f
                    }
                }
            }
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides keepMargin) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = side, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(w * 0.019f),
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = h * ROW_TOP - 16.dp)
                    .focusRestorer(),
            ) {
                itemsIndexed(recents, key = { _, a -> a.key }) { index, app ->
                    AppTile(
                        size = tile,
                        selected = touchedKey == app.key,
                        onSelect = { touchedKey = app.key },
                        onClick = { touchedKey = null; vm.launch(app) },
                        onOptions = { vm.panel = Panel.AppOptions(app) },
                        onFocus = { x ->
                            focusedKey = app.key; focusedLabel = app.label; labelX = x
                        },
                        onBlur = {
                            if (focusedKey == app.key) {
                                focusedKey = null; focusedLabel = null
                            }
                        },
                        // Left off the row's start would jump up to the notifications button; it's reached with Up.
                        modifier = Modifier.animateItem().then(
                            if (index == 0) Modifier.focusRequester(firstTile)
                                .focusProperties { left = FocusRequester.Cancel } else Modifier,
                        ),
                    ) { AppIcon(app.icon, Modifier.fillMaxSize()) }
                }
                item(key = "all") {
                    AppTile(
                        size = tile,
                        onClick = { touchedKey = null; vm.allApps = true },
                        onOptions = {},
                        onFocus = { x ->
                            focusedKey = "all"; focusedLabel = "All apps"; labelX = x
                        },
                        onBlur = {
                            if (focusedKey == "all") {
                                focusedKey = null; focusedLabel = null
                            }
                        },
                    ) { AllAppsArt(tile) }
                }
            }
        }

        val dockH = 88.dp
        SystemDock(
            vm, context,
            onFocus = { label, x -> buttonLabel = label; buttonX = x },
            onBlur = { label -> if (buttonLabel == label) buttonLabel = null },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .offset(y = h * DOCK_CENTER - dockH / 2)
                .height(dockH),
        )
        AnimatedContent(
            buttonLabel,
            transitionSpec = { fadeIn(fade) togetherWith fadeOut(fade) },
            modifier = Modifier.fillMaxWidth().offset(y = h * DOCK_CENTER + dockH / 2 + 10.dp),
            label = "btn",
        ) { label ->
            if (label != null) CenteredAt(label, buttonX, MaterialTheme.colorScheme.primary, 220.dp, small = true)
        }
    }
}

@Composable
private fun CenteredAt(
    text: String,
    x: Float,
    color: Color,
    maxWidth: Dp,
    small: Boolean = false,
) {
    Text(
        text,
        style = if (small) MaterialTheme.typography.titleSmall else MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Medium,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.layout { m, c ->
            val p = m.measure(c.copy(minWidth = 0, maxWidth = maxWidth.roundToPx()))
            layout(c.maxWidth, p.height) {
                val px = (x - p.width / 2f).roundToInt().coerceIn(16, (c.maxWidth - p.width - 16).coerceAtLeast(16))
                p.place(px, 0)
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AppTile(
    size: Dp,
    onClick: () -> Unit,
    onOptions: () -> Unit,
    onFocus: (centerX: Float) -> Unit,
    onBlur: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = focused || selected
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(
        when {
            pressed -> 0.95f; active -> 1.04f; else -> 1f
        }, motion.fastSpatialSpec(), label = "scale",
    )
    val shape = RoundedCornerShape(size * 0.1f)
    var centerX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(active, centerX) { if (active) onFocus(centerX) else onBlur() }
    DisposableEffect(Unit) { onDispose { onBlur() } }

    Box(
        modifier
            .size(size)
            .onGloballyPositioned { centerX = it.positionInRoot().x + it.size.width / 2f }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(active, shape, gap = 5.dp, width = 4.dp)
            .clip(shape)
            .onKeyEvent {
                if (it.key == Key.Menu && it.type == KeyEventType.KeyUp) {
                    onOptions(); true
                } else false
            }
            .combinedClickable(
                interactionSource = interaction,
                indication = null,
                onClick = { if (onSelect != null && !active) onSelect() else onClick() },
                onLongClick = onOptions,
            ),
    ) { content() }
}

@Composable
private fun AllAppsArt(tile: Dp) {
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(tile * 0.5f)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) { Ico(R.drawable.ic_apps, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = tile * 0.18f) }
    }
}

/** Fixed icon hues for the dock, toned for the current light/dark scheme. */
private enum class Hue(val dark: Long, val light: Long) {
    PURPLE(0xFFC58AF9, 0xFF8430CE),
    ORANGE(0xFFFFB86B, 0xFFE8710A),
    CYAN(0xFF5ED4E6, 0xFF00838F),
    BLUE(0xFF8AB4F8, 0xFF1A73E8),
    AMBER(0xFFFDD663, 0xFFC26401),
    GREEN(0xFF81C995, 0xFF1E8E3E),
}

@Composable
private fun SystemDock(
    vm: MainViewModel,
    context: Context,
    onFocus: (String, Float) -> Unit,
    onBlur: (String) -> Unit,
    modifier: Modifier,
) {
    fun start(i: Intent) = runCatching { context.startActivity(i) }
    val c = MaterialTheme.colorScheme
    val colorful = vm.settings.colorfulButtons
    val dark = c.isDark
    fun tint(h: Hue?) = when {
        h == null || !colorful -> c.onSurfaceVariant
        else -> Color(if (dark) h.dark else h.light)
    }
    Row(
        modifier
            .clip(CircleShape)
            .background(if (dark) c.surfaceContainer else c.surfaceContainerLowest)
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        @Composable
        fun B(
            @DrawableRes icon: Int, label: String, hue: Hue?, filled: Boolean = false, dim: Boolean = false,
            onLong: (() -> Unit)? = null, glyph: (@Composable (Color) -> Unit)? = null, onClick: () -> Unit,
        ) {
            val t = tint(hue).let { if (dim) c.onSurfaceVariant.copy(alpha = 0.5f) else it }
            DockButton(icon, label, t, filled, { onFocus(label, it) }, { onBlur(label) }, onLong, glyph, onClick)
        }

        val scope = rememberCoroutineScope()
        val net by vm.device.net.collectAsState()
        val wifiOn by vm.device.wifiOn.collectAsState()
        val btOn by vm.device.btOn.collectAsState()
        val btConnected by vm.device.btConnected.collectAsState()
        val btCount by vm.device.btCount.collectAsState()
        val volume by vm.device.volume.collectAsState()
        val brightness by vm.device.brightness.collectAsState()

        Box(Modifier.focusProperties { left = FocusRequester.Cancel }) {
            B(R.drawable.ic_dashboard, "Deck", null, filled = true) { vm.openDeck() }
        }
        B(R.drawable.ic_recents, "App switcher", Hue.PURPLE) { vm.openSwitcher() }
        B(R.drawable.ic_folder, "Files", Hue.ORANGE) { start(AppRepository.FILES) }
        // Wi-Fi, Bluetooth and Volume show live status; long-press toggles the radios.
        when {
            net.type == NetType.ETHERNET -> B(
                R.drawable.ic_lan,
                "Ethernet",
                Hue.CYAN,
                onLong = { scope.launch { vm.device.setWifi(!wifiOn) } }) {
                start(AppRepository.WIFI)
            }

            net.type == NetType.WIFI -> B(
                R.drawable.ic_wifi,
                net.ssid ?: "Wi-Fi",
                Hue.CYAN,
                onLong = { scope.launch { vm.device.setWifi(false) } },
                glyph = { WifiGlyph(net.level, it) }) {
                start(AppRepository.WIFI)
            }

            else -> B(
                if (wifiOn) R.drawable.ic_wifi else R.drawable.ic_wifi_off,
                if (wifiOn) "Wi-Fi" else "Wi-Fi off",
                Hue.CYAN,
                dim = true,
                onLong = { scope.launch { vm.device.setWifi(!wifiOn) } }) { start(AppRepository.WIFI) }
        }
        B(
            when {
                !btOn -> R.drawable.ic_bluetooth_disabled; btConnected -> R.drawable.ic_bluetooth_connected; else -> R.drawable.ic_bluetooth
            },
            when {
                !btOn -> "Bluetooth off"
                btCount > 0 -> "Bluetooth · $btCount ${if (btCount == 1) "device" else "devices"}"
                else -> "Bluetooth"
            },
            Hue.BLUE, dim = !btOn,
            onLong = { scope.launch { vm.device.setBluetooth(!btOn) } },
        ) { start(AppRepository.BLUETOOTH) }
        B(R.drawable.ic_brightness_6, "Brightness ${(brightness * 100).roundToInt()}%", Hue.AMBER) { vm.panel = Panel.Brightness }
        B(
            when {
                volume <= 0f -> R.drawable.ic_volume_off; volume < 0.5f -> R.drawable.ic_g_volume_down; else -> R.drawable.ic_volume_up
            },
            "Volume ${(volume * 100).roundToInt()}%", Hue.GREEN, dim = volume <= 0f,
        ) { vm.panel = Panel.Volume }
        B(R.drawable.ic_settings, "Settings", null, onLong = { start(AppRepository.SETTINGS) }) {
            vm.openSettings(SettingsSection.APPEARANCE)
        }
        B(R.drawable.ic_power_settings_new, "Power", null) { vm.panel = Panel.Power }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockButton(
    @DrawableRes icon: Int,
    label: String,
    tint: Color,
    filled: Boolean,
    onFocus: (Float) -> Unit,
    onBlur: () -> Unit,
    onLongClick: (() -> Unit)?,
    glyph: (@Composable (Color) -> Unit)?,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val scale by animateFloatAsState(
        when {
            pressed -> 0.88f; focused -> 1.08f; else -> 1f
        }, motion.fastSpatialSpec(), label = "s"
    )
    var cx by remember { mutableFloatStateOf(0f) }
    // Keyed on the label too, so a live tooltip (e.g. brightness) updates while focused.
    LaunchedEffect(focused, cx, label) { if (focused) onFocus(cx) else onBlur() }
    val c = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(62.dp)
            .onGloballyPositioned { cx = it.positionInRoot().x + it.size.width / 2f }
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRing(focused, CircleShape, gap = 3.dp, width = 3.dp)
            .clip(CircleShape)
            .background(if (filled) c.primary else Color.Transparent)
            .combinedClickable(
                interactionSource = interaction,
                indication = ripple(),
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        val t = if (filled) c.onPrimary else tint
        // Cross-fade when the status icon changes (e.g. Bluetooth connects).
        AnimatedContent(
            icon to (glyph != null),
            transitionSpec = { fadeIn(motion.fastEffectsSpec()) togetherWith fadeOut(motion.fastEffectsSpec()) },
            label = "ico"
        ) { (res, custom) ->
            if (custom && glyph != null) glyph(t) else Ico(res, tint = t, size = 30.dp)
        }
    }
}

// --- status bar ---------------------------------------------------------------

@Composable
fun clockText(format: ClockFormat): Pair<String, String> {
    val context = LocalContext.current
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    val h24 = when (format) {
        ClockFormat.AUTO -> DateFormat.is24HourFormat(context)
        ClockFormat.H12 -> false
        ClockFormat.H24 -> true
    }
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val m = cal.get(Calendar.MINUTE)
    return if (h24) {
        "%d:%02d".format(cal.get(Calendar.HOUR_OF_DAY), m) to ""
    } else {
        val hr = cal.get(Calendar.HOUR).let { if (it == 0) 12 else it }
        "%d:%02d".format(hr, m) to if (cal.get(Calendar.AM_PM) == Calendar.AM) "AM" else "PM"
    }
}

@Composable
private fun StatusBar(vm: MainViewModel, modifier: Modifier) {
    val (time, ampm) = clockText(vm.settings.clock)
    val battery by vm.device.battery.collectAsState()
    val c = MaterialTheme.colorScheme
    val big = 24.sp
    val small = 15.sp
    Row(modifier.height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        NotificationsButton(vm)
        Spacer(Modifier.weight(1f))
        Text(
            buildAnnotatedString {
                append(time)
                if (ampm.isNotEmpty()) withStyle(SpanStyle(fontSize = small)) { append(ampm) }
            },
            fontSize = big, fontWeight = FontWeight.Medium, color = c.onSurface,
        )
        Spacer(Modifier.width(22.dp))
        if (vm.settings.batteryPercent) {
            Text(
                buildAnnotatedString {
                    append("${battery.level}")
                    withStyle(SpanStyle(fontSize = small)) { append("%") }
                },
                fontSize = big, fontWeight = FontWeight.Medium, color = c.onSurface,
            )
            Spacer(Modifier.width(10.dp))
        }
        BatteryGlyph(battery.level / 100f, battery.plugged)
    }
}

/** Wi-Fi fan: a dot and three arcs, lit by signal level (1..4). */
@Composable
private fun WifiGlyph(level: Int, on: Color) {
    val off = on.copy(alpha = on.alpha * 0.25f)
    // Same 30dp box as the other dock icons, with the fan's drawn extent centered in it.
    Canvas(Modifier.size(30.dp)) {
        val stroke = 2.6.dp.toPx()
        // Even gaps: dot to inner arc ~ arc to arc.
        val inner = 7.5.dp.toPx()
        val step = 5.5.dp.toPx()
        val outer = inner + step * 2
        val cx = size.width / 2
        // Fan spans from the outer arc's top (by - outer - stroke/2) to the dot's bottom (by + 0.7 stroke).
        val by = size.height / 2 + (outer + stroke / 2 - stroke * 0.7f) / 2
        drawCircle(if (level >= 1) on else off, radius = stroke * 0.9f, center = Offset(cx, by - stroke * 0.2f))
        for (i in 1..3) {
            val r = inner + step * (i - 1)
            drawArc(
                color = if (level >= i + 1) on else off,
                startAngle = 225f, sweepAngle = 90f, useCenter = false,
                topLeft = Offset(cx - r, by - r), size = Size(r * 2, r * 2),
                style = Stroke(stroke, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun BatteryGlyph(level: Float, plugged: Boolean, modifier: Modifier = Modifier) {
    val c = MaterialTheme.colorScheme
    val green = if (c.isDark) Color(0xFF6DD58C) else Color(0xFF1E8E3E)
    val fill = when {
        plugged -> green
        level <= 0.15f -> c.error
        else -> c.onSurface
    }
    val outline = c.onSurfaceVariant
    val bolt = c.onSurface
    val cut = c.background
    Canvas(modifier.size(width = 34.dp, height = 18.dp)) {
        val stroke = 1.8.dp.toPx()
        val tip = 2.6.dp.toPx()
        val body = Size(size.width - tip - stroke, size.height - stroke)
        val r = CornerRadius(body.height * 0.32f)
        drawRoundRect(outline, Offset(stroke / 2, stroke / 2), body, r, style = Stroke(stroke))
        drawRoundRect(
            outline,
            Offset(size.width - tip, size.height * 0.32f),
            Size(tip, size.height * 0.36f),
            CornerRadius(tip)
        )
        val pad = stroke * 1.9f
        drawRoundRect(
            fill, Offset(pad, pad),
            Size((body.width - 2 * pad + stroke) * level.coerceIn(0.06f, 1f), size.height - 2 * pad),
            CornerRadius(body.height * 0.18f),
        )
        if (plugged) {
            val bw = size.height * 0.62f
            val bh = size.height * 0.92f
            val ox = (body.width - bw) / 2 + stroke / 2
            val oy = (size.height - bh) / 2
            val p = Path().apply {
                moveTo(ox + bw * 0.62f, oy)
                lineTo(ox, oy + bh * 0.58f)
                lineTo(ox + bw * 0.45f, oy + bh * 0.58f)
                lineTo(ox + bw * 0.36f, oy + bh)
                lineTo(ox + bw, oy + bh * 0.4f)
                lineTo(ox + bw * 0.55f, oy + bh * 0.4f)
                close()
            }
            drawPath(p, cut, style = Stroke(stroke * 1.6f))
            drawPath(p, bolt)
        }
    }
}

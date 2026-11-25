package dev.ryly.deck.keyboard

import android.view.inputmethod.EditorInfo
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInCubic
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.zIndex
import dev.ryly.deck.ui.common.AppTheme
import dev.ryly.deck.ui.common.innerFocusRing
import dev.ryly.deck.ui.common.isDark
import kotlin.math.exp

private val GAP = 8.dp
private val TOP_ROW = 44.dp
private val PANEL_TOP = 12.dp
private val PANEL_BOTTOM = 16.dp
/** Side margin, the same as the bottom one. */
private val SIDE = PANEL_BOTTOM
private val FIELD_MIN = 96.dp
private val FIELD_MAX = 220.dp
private val FIELD_PAD = 16.dp
private val MAX_CELL = 76.dp
private const val OPEN_MS = 220
private const val CLOSE_MS = 140
/** How long a key's tap tint flash fades out. */
private const val FLASH_MS = 130

// Inline (a narrow screen): smaller gaps and margins, and keys taller than wide, like a phone's.
private val NARROW_GAP = 6.dp
private val NARROW_SIDE = 6.dp
private val NARROW_MAX_CELL = 56.dp
/** At most this share of the screen's height goes to the keys, inline. */
private const val NARROW_SHARE = 0.4f

/** Sizes that differ between the full-screen and the inline keyboard. */
private class KeyMetrics(val gap: Dp, val labelScale: Float, val badgeInset: Dp)

private val WIDE_METRICS = KeyMetrics(GAP, 1f, 8.dp)
private val NARROW_METRICS = KeyMetrics(NARROW_GAP, 1.3f, 3.dp)
private val LocalKeyMetrics = compositionLocalOf { WIDE_METRICS }

/** How see-through each layer is (Settings, Transparent keyboard). */
private val LocalGlass = compositionLocalOf { Glass.OPAQUE }

/** A key's, suggestion's or the text field's fill, at the keys' opacity. */
@Composable
@ReadOnlyComposable
private fun Color.keyFill(): Color = copy(alpha = alpha * LocalGlass.current.keys)

/** The panel behind the keys, at the frame's opacity. */
@Composable
@ReadOnlyComposable
private fun frameColor(): Color = MaterialTheme.colorScheme.surfaceContainerLow.let { it.copy(alpha = it.alpha * LocalGlass.current.frame) }

/** The full-screen keyboard: the app dimmed behind, its own text field, then the keys. */
@Composable
fun KeyboardUi(svc: KeyboardService) {
    val opened = svc.opened.intValue
    val theme = rememberDeckTheme(opened)
    AppTheme(dark = theme.look.theme.isDark(), look = theme.look, roundedText = theme.roundedText) {
        val scheme = MaterialTheme.colorScheme
        val closing = svc.closingAnim.value
        val animate = svc.settings.animations
        // 0 hidden, 1 open. Opening plays forward; closing plays the same motion in reverse,
        // faster, and then hides the window.
        val shown = remember { Animatable(0f) }
        val composeView = LocalView.current
        val played = remember { intArrayOf(0) }
        LaunchedEffect(opened, closing, animate) {
            // Animation turned off in Settings: KeyboardService.close hides directly, and progress is 1f.
            if (!animate) {
                played[0] = opened
                if (closing) svc.hideNow()
                return@LaunchedEffect
            }
            when {
                closing -> {
                    shown.animateTo(0f, tween(CLOSE_MS, easing = EaseInCubic))
                    svc.hideNow()
                }
                opened != played[0] -> {
                    played[0] = opened
                    shown.snapTo(0f)
                    // Android puts the window on screen only once its first frame is drawn,
                    // which can take longer than the animation: start once one has.
                    awaitFrameOnScreen(composeView)
                    shown.animateTo(1f, tween(OPEN_MS, easing = EaseOutCubic))
                }
                // Closing called off while still on screen (a new field): open again from here.
                shown.value > 0f -> shown.animateTo(1f, tween(OPEN_MS, easing = EaseOutCubic))
            }
        }
        // The blur fades out with the closing animation. It can't fade in: changing it makes
        // Android redraw the window before showing it, so an animated blur keeps the keyboard
        // off screen until the opening animation is over. It starts at full instead.
        LaunchedEffect(closing, animate) { if (closing && animate) snapshotFlow { shown.value }.collect(svc::setBlur) }
        val progress = if (animate) shown.value else 1f
        val blur = remember(opened) { svc.blurs() }
        val slide = with(LocalDensity.current) { 32.dp.toPx() }
        // Button hints show whenever a gamepad is connected, even while typing by touch.
        val hints = rememberGamepadConnected()
        val glass = svc.settings.glass

        if (svc.inline.value) {
            InlineKeyboard(svc, hints)
            return@AppTheme
        }
        CompositionLocalProvider(LocalGlass provides glass) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                // The dimmed app behind. Tapping it cancels, like a popup's backdrop.
                Box(
                    Modifier.fillMaxSize()
                        .graphicsLayer { alpha = progress }
                        .background(scheme.scrim.copy(alpha = glass.backdrop ?: if (blur) 0.6f else 0.85f))
                        .pointerInput(Unit) { detectTapGestures { svc.cancel() } },
                )

                // Keys fill the width; their height is what fits, never taller than wide.
                val grid = svc.state.grid
                // Never below zero: the first measure can come before the window has its size,
                // and a negative key corner throws.
                val cw = ((maxWidth - SIDE * 2 - GAP * (grid.cols - 1)) / grid.cols).coerceAtLeast(0.dp)
                // The window covers the system bars too.
                val bars = with(LocalDensity.current) { (WindowInsets.statusBars.getTop(this) + WindowInsets.navigationBars.getBottom(this)).toDp() }
                val byHeight = (maxHeight - bars - PANEL_TOP - TOP_ROW - GAP - PANEL_BOTTOM - FIELD_MIN - FIELD_PAD * 2 - GAP * (grid.rows - 1)) / grid.rows
                val ch = min(min(byHeight, MAX_CELL), cw).coerceAtLeast(0.dp)
                val gridW = cw * grid.cols + GAP * (grid.cols - 1)
                val gridH = ch * grid.rows + GAP * (grid.rows - 1)

                // The text field comes in from the top and the keys from the bottom, both fading.
                Column(Modifier.fillMaxSize()) {
                    Box(
                        Modifier.weight(1f).fillMaxWidth()
                            .graphicsLayer { alpha = progress * glass.keyboard; translationY = -(1f - progress) * slide }
                            .windowInsetsPadding(WindowInsets.statusBars).padding(vertical = FIELD_PAD),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        TextBox(svc, Modifier.width(gridW).heightIn(max = FIELD_MAX).fillMaxHeight())
                    }
                    Column(
                        Modifier.fillMaxWidth()
                            .graphicsLayer { alpha = progress * glass.keyboard; translationY = (1f - progress) * slide }
                            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                            .background(frameColor())
                            .pointerInput(Unit) { detectTapGestures { } }
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(top = PANEL_TOP, bottom = PANEL_BOTTOM),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        TopRow(svc, hints, Modifier.width(gridW).height(TOP_ROW))
                        Box(Modifier.padding(top = GAP).size(gridW, gridH)) {
                            if (svc.state.activeLayout == KeyboardLayout.EMOJI) {
                                EmojiPanel(svc, hints, cw, ch, gridH)
                            } else {
                                for (key in svc.state.grid.keys) KeyView(svc, key, hints, cw, ch, gridW)
                            }
                        }
                    }
                }
                svc.state.accents?.let { a ->
                    val navBottom = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() }
                    val gridLeft = (maxWidth - gridW) / 2
                    val gridTop = maxHeight - navBottom - PANEL_BOTTOM - gridH
                    AccentsPopup(svc, a, cw, ch, gridW, gridLeft, gridTop)
                }
                svc.state.layoutPickerIndex?.let { LayoutPickerPopup(svc, it) }
            }
        }
    }
}

/**
 * The inline keyboard, for a narrow screen: a phone-style panel at the bottom, as tall as its
 * keys, that types straight into the app's field. No field of its own, no backdrop, and no
 * animation of its own (Android slides it in). It's always opaque: the app sits above it, not
 * behind.
 */
@Composable
private fun InlineKeyboard(svc: KeyboardService, hints: Boolean) {
    val grid = svc.state.grid
    val screenH = LocalConfiguration.current.screenHeightDp.dp
    CompositionLocalProvider(LocalGlass provides Glass.OPAQUE, LocalKeyMetrics provides NARROW_METRICS) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gap = NARROW_GAP
            val cw = ((maxWidth - NARROW_SIDE * 2 - gap * (grid.cols - 1)) / grid.cols).coerceAtLeast(0.dp)
            val byHeight = (screenH * NARROW_SHARE - PANEL_TOP - TOP_ROW - gap * grid.rows) / grid.rows
            val ch = minOf(cw * 1.4f, NARROW_MAX_CELL, byHeight).coerceAtLeast(minOf(cw, 36.dp))
            val gridW = cw * grid.cols + gap * (grid.cols - 1)
            val gridH = ch * grid.rows + gap * (grid.rows - 1)
            Column(
                Modifier.fillMaxWidth()
                    .background(frameColor())
                    .pointerInput(Unit) { detectTapGestures { } }
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(top = PANEL_TOP, bottom = NARROW_SIDE * 2),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TopRow(svc, hints, Modifier.width(gridW).height(TOP_ROW))
                Box(Modifier.padding(top = gap).size(gridW, gridH)) {
                    if (svc.state.activeLayout == KeyboardLayout.EMOJI) {
                        EmojiPanel(svc, hints, cw, ch, gridH)
                    } else {
                        for (key in grid.keys) KeyView(svc, key, hints, cw, ch, gridW)
                    }
                }
            }
            svc.state.accents?.let { a ->
                AccentsPopup(svc, a, cw, ch, gridW, (maxWidth - gridW) / 2, PANEL_TOP + TOP_ROW + gap)
            }
            svc.state.layoutPickerIndex?.let { LayoutPickerPopup(svc, it) }
        }
    }
}

// ---- Text field ---------------------------------------------------------------------------------

/** The keyboard's own text field, with its cursor. Tap to move the cursor. */
@Composable
private fun TextBox(svc: KeyboardService, modifier: Modifier) {
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val hidden = s.field.password && !s.showPassword
    val empty = s.text.isEmpty() && s.composing.isEmpty()
    val shown = buildAnnotatedString {
        when {
            empty -> append(s.field.hint)
            hidden -> append("•".repeat(s.text.length + s.composing.length))
            s.composing.isEmpty() -> append(s.text)
            else -> {
                append(s.text.substring(0, s.cursor))
                withStyle(SpanStyle(textDecoration = TextDecoration.Underline, color = scheme.primary)) {
                    append(s.composing)
                }
                append(s.text.substring(s.cursor))
            }
        }
    }
    val style = MaterialTheme.typography.headlineSmall.copy(
        color = if (empty) scheme.onSurfaceVariant.copy(alpha = 0.6f) else scheme.onSurface,
    )
    val cursorIdx = if (empty) 0 else s.cursor + s.composing.length
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val scroll = rememberScrollState()
    val animate = svc.settings.animations
    var cursorPhase by remember { mutableFloatStateOf(0f) }
    var cursorShine by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(s.text, s.cursor) {
        if (animate) cursorShine = 1f
    }
    LaunchedEffect(animate) {
        if (!animate) {
            cursorShine = 0f
            return@LaunchedEffect
        }
        var prev = 0L
        while (true) {
            withFrameNanos { now ->
                if (prev != 0L) {
                    val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val speed = (60f + cursorShine * 560f) / 360f
                    cursorPhase = (cursorPhase + speed * dt) % 1f
                    if (cursorShine > 0.001f) {
                        cursorShine *= exp(-dt / 0.42f)
                        if (cursorShine < 0.001f) cursorShine = 0f
                    }
                }
                prev = now
            }
        }
    }

    LaunchedEffect(cursorIdx, shown, layout) {
        val l = layout ?: return@LaunchedEffect
        val r = l.getCursorRect(cursorIdx.coerceAtMost(l.layoutInput.text.length))
        val view = scroll.viewportSize
        if (view == 0) return@LaunchedEffect
        when {
            r.top < scroll.value -> scroll.animateScrollTo(r.top.toInt())
            r.bottom > scroll.value + view -> scroll.animateScrollTo((r.bottom - view).toInt())
        }
    }

    Box(
        modifier.clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainer.keyFill())
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Column(Modifier.verticalScroll(scroll)) {
            BasicText(
                shown,
                style = style,
                onTextLayout = { layout = it },
                modifier = Modifier.fillMaxWidth()
                    .pointerInput(empty) {
                        detectTapGestures { pos ->
                            s.usingPad = false
                            if (!empty) layout?.let { s.placeCursor(it.getOffsetForPosition(pos)) }
                        }
                    }
                    .drawWithContent {
                        drawContent()
                        val l = layout ?: return@drawWithContent
                        val r = l.getCursorRect(cursorIdx.coerceAtMost(l.layoutInput.text.length))
                        val w = 2.5.dp.toPx()
                        val shift = cursorPhase * r.height
                        val crest = lerp(scheme.primary, Color.White, 0.35f + 0.55f * cursorShine)
                        val brush = Brush.linearGradient(
                            0f to scheme.primary,
                            0.35f to scheme.tertiary,
                            0.65f to crest,
                            1f to scheme.primary,
                            start = Offset(r.left, r.top + shift),
                            end = Offset(r.left, r.top + shift + r.height.coerceAtLeast(1f)),
                            tileMode = TileMode.Repeated,
                        )
                        drawRoundRect(
                            brush = brush,
                            topLeft = Offset(r.left - w / 2, r.top),
                            size = Size(w, r.height),
                            cornerRadius = CornerRadius(w / 2),
                        )
                    },
            )
        }
    }
}

// ---- Suggestions, or the show-password toggle ------------------------------------------------------

@Composable
private fun TopRow(svc: KeyboardService, hints: Boolean, modifier: Modifier) {
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    // The suggestions button's hint sits on the first item, where it jumps to.
    val hint = if (hints) svc.settings.padFor(Action.SUGGESTIONS)?.label else null
    val pickTopPad = svc.settings.padFor(Action.PICK_TOP_SUGGESTION)
    val pickTopHint = if (hints) pickTopPad?.label else null
    val cancelHint = if (hints) svc.settings.padFor(Action.CANCEL)?.label else null
    val noPopup = s.layoutPickerIndex == null
    val gap = LocalKeyMetrics.current.gap
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (s.field.password && !s.field.visiblePassword) {
                val on = s.showPassword
                Chip(
                    focused = s.usingPad && noPopup && s.topFocus == 0,
                    container = if (on) scheme.secondary else scheme.surfaceContainerHigh,
                    content = if (on) scheme.onSecondary else scheme.onSurfaceVariant,
                    hint = hint,
                    onClick = { s.usingPad = false; svc.pressTop(0) },
                ) { Icon(painterResource(if (on) R.drawable.ic_show else R.drawable.ic_hide), null, Modifier.size(22.dp)) }
            } else if (s.activeLayout == KeyboardLayout.EMOJI) {
                s.recentEmojis.forEachIndexed { i, emoji ->
                    Chip(
                        focused = s.usingPad && noPopup && s.topFocus == i,
                        container = if (i == 0 && pickTopPad != null) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh,
                        content = scheme.onSurface,
                        hint = (pickTopHint ?: hint).takeIf { i == 0 },
                        onClick = { s.usingPad = false; svc.pickEmoji(emoji) },
                    ) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
                }
            } else if (s.offerShowOffensive) {
                Chip(
                    focused = s.usingPad && noPopup && s.topFocus == 0,
                    container = scheme.surfaceContainerHigh,
                    content = scheme.onSurfaceVariant,
                    hint = hint,
                    onClick = { s.usingPad = false; svc.showOffensiveWords() },
                ) { Text("Suggest offensive words", style = MaterialTheme.typography.titleMedium) }
            } else {
                s.allSuggestions.forEachIndexed { i, word ->
                    Chip(
                        focused = s.usingPad && noPopup && s.topFocus == i,
                        container = if (i == 0 && pickTopPad != null) scheme.surfaceContainerHighest else scheme.surfaceContainerHigh,
                        content = scheme.onSurface,
                        hint = (pickTopHint ?: hint).takeIf { i == 0 },
                        onClick = { s.usingPad = false; svc.pickSuggestion(word) },
                    ) { Text(word, style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
        // Touch only (gamepad › 10): the gamepad closes with B, so focus never lands here.
        Chip(
            focused = false,
            container = scheme.surfaceContainerHigh,
            content = scheme.onSurfaceVariant,
            hint = cancelHint,
            onClick = { s.usingPad = false; svc.cancel() },
        ) { Icon(painterResource(R.drawable.ic_close), null, Modifier.size(22.dp)) }
    }
}

@Composable
private fun Chip(focused: Boolean, container: Color, content: Color, hint: String? = null, onClick: () -> Unit, body: @Composable () -> Unit) {
    val shape = CircleShape
    // The top row scrolls sideways: keep the focused chip in view, with some of the next one.
    val bring = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val ahead = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(focused) {
        if (focused) bring.bringIntoView(Rect(-ahead, 0f, size.width + ahead, size.height.toFloat()))
    }
    Row(
        Modifier.bringIntoViewRequester(bring).onSizeChanged { size = it }
            .height(40.dp).clip(shape).background(container.keyFill())
            .pointerInput(onClick) { detectTapGestures { onClick() } }
            .innerFocusRing(focused, shape)
            .padding(start = 18.dp, end = if (hint != null) 8.dp else 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            body()
            if (hint != null) Badge(hint, Modifier, inset = 0.dp)
        }
    }
}

// ---- Keys -----------------------------------------------------------------------------------------

private fun keyShape(cell: Dp) = RoundedCornerShape(cell * 0.28f)

@Composable
private fun KeyView(svc: KeyboardService, key: Key, hints: Boolean, cw: Dp, ch: Dp, gridW: Dp) {
    val cell = min(cw, ch)
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val metrics = LocalKeyMetrics.current
    val gap = metrics.gap
    val enabled = s.enabled(key)
    // Flash a slight tint on every tap and repeat instead of bouncing the key's scale.
    val flash = remember { Animatable(0f) }
    val tick = s.keyFlashes[key] ?: 0
    LaunchedEffect(tick) {
        if (tick == 0) { flash.snapTo(0f); return@LaunchedEffect }
        flash.snapTo(1f)
        flash.animateTo(0f, tween(FLASH_MS, easing = EaseOutCubic))
    }
    val focused = s.usingPad && s.accents == null && s.layoutPickerIndex == null && s.focusedKey == key
    val active = when (key.fn) {
        Fn.SHIFT -> s.shift != Shift.OFF && enabled
        Fn.SYMBOLS -> s.layer == Layer.SYMBOLS
        Fn.ACCENTS -> s.layer == Layer.ACCENTS
        else -> false
    }
    val (container, content) = when {
        key.fn == Fn.OK -> scheme.primary to scheme.onPrimary
        active -> scheme.secondary to scheme.onSecondary
        key.fn == Fn.CHAR || key.fn == Fn.SPACE -> scheme.surfaceContainerHigh to scheme.onSurface
        else -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    val flashColor = if (key.fn == Fn.OK || active) content else scheme.primary
    val shape = keyShape(cell)
    Box(
        Modifier
            .offset(x = (cw + gap) * key.col, y = (ch + gap) * key.row)
            .size(cw * key.w + gap * (key.w - 1), ch * key.h + gap * (key.h - 1))
            .graphicsLayer { alpha = if (enabled) 1f else 0.38f }
            .clip(shape)
            .background(container.keyFill())
            .drawWithContent {
                val f = flash.value
                if (f > 0f) drawRect(flashColor.copy(alpha = 0.25f * f))
                drawContent()
            }
            .pointerInput(key, enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown()
                    s.usingPad = false
                    var up: PointerInputChange? = null
                    val delay = svc.settings.repeatDelay.toLong()
                    if (svc.repeats(key)) {
                        svc.press(key)
                        var wait = delay
                        val interval = 1000L / svc.settings.repeatRate.coerceAtLeast(1)
                        while (withTimeoutOrNull(wait) { up = waitForUpOrCancellation(); true } == null) {
                            svc.press(key)
                            wait = interval
                        }
                    } else {
                        val quick = withTimeoutOrNull(delay) { up = waitForUpOrCancellation(); true } != null
                        when {
                            quick -> if (up != null) svc.press(key)
                            svc.holdsAccents(key) -> {
                                svc.openAccents(key)
                                var released = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull() ?: break
                                    val a = s.accents ?: break
                                    val n = a.chars.size
                                    val padPx = 6.dp.toPx()
                                    val cwPx = cw.toPx()
                                    val gapPx = gap.toPx()
                                    val wPx = cwPx * n + gapPx * (n - 1) + padPx * 2
                                    val keyLeftPx = (cwPx + gapPx) * key.col
                                    val popupLeftPx = (keyLeftPx + cwPx / 2 - wPx / 2).coerceIn(0f, (gridW.toPx() - wPx).coerceAtLeast(0f))
                                    val gridX = keyLeftPx + change.position.x
                                    val idx = ((gridX - popupLeftPx - padPx) / (cwPx + gapPx)).toInt().coerceIn(0, n - 1)
                                    s.selectAccent(idx)
                                    if (!change.pressed) {
                                        released = !change.isConsumed
                                        break
                                    }
                                    change.consume()
                                }
                                val a = s.accents
                                if (released && a != null) svc.pickAccent(a.chars[a.index])
                                else s.closeAccents()
                            }
                            else -> if (waitForUpOrCancellation() != null) svc.press(key)
                        }
                    }
                }
            }
            .innerFocusRing(focused, shape)
            // OK and active keys (Shift, symbols, accents) are filled with the ring's own colors.
            .ringGap(focused && (key.fn == Fn.OK || active), cell * 0.28f, scheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            val badge = if (hints) badge(key, s)?.let { svc.settings.padFor(it)?.label } else null
            // On one-cell keys, the badge takes the top corner, so the label moves down a little.
            val nudge = if (badge != null && key.w == 1) cell * 0.12f else 0.dp
            Box(Modifier.offset(y = nudge), contentAlignment = Alignment.Center) { KeyLabel(svc, key, cell) }
            badge?.let { Badge(it, Modifier.align(Alignment.TopEnd), metrics.badgeInset) }
        }
    }
}

@Composable
private fun KeyLabel(svc: KeyboardService, key: Key, cell: Dp) {
    val s = svc.state
    val k = LocalKeyMetrics.current.labelScale
    val icon = cell * 0.4f * k
    val size = with(LocalDensity.current) { (cell * 0.42f * k).toSp() }
    val small = with(LocalDensity.current) { (cell * 0.28f * k).toSp() }
    when (key.fn) {
        Fn.CHAR -> Text(s.charOf(key).toString(), style = TextStyle(fontSize = size, fontFamily = MaterialTheme.typography.titleLarge.fontFamily, textAlign = TextAlign.Center))
        Fn.SYMBOLS -> Text("#+=", style = TextStyle(fontSize = small, fontFamily = MaterialTheme.typography.titleLarge.fontFamily))
        Fn.ACCENTS -> Text("àá", style = TextStyle(fontSize = small, fontFamily = MaterialTheme.typography.titleLarge.fontFamily))
        else -> Icon(painterResource(iconOf(key.fn, s)), null, Modifier.size(icon))
    }
}

private fun iconOf(fn: Fn, s: KeyboardState): Int = when (fn) {
    Fn.BACKSPACE -> R.drawable.ic_backspace
    Fn.RETURN -> R.drawable.ic_return
    Fn.SHIFT -> if (s.shift == Shift.LOCK) R.drawable.ic_shift_lock else R.drawable.ic_shift
    Fn.GLOBE -> R.drawable.ic_globe
    Fn.LEFT -> R.drawable.ic_left
    Fn.RIGHT -> R.drawable.ic_right
    Fn.SPACE -> R.drawable.ic_space
    else -> if (s.okIsReturn) R.drawable.ic_return else when (s.field.action.takeUnless { s.field.multiLine }) {
        EditorInfo.IME_ACTION_SEARCH -> R.drawable.ic_search
        EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> R.drawable.ic_go
        EditorInfo.IME_ACTION_SEND -> R.drawable.ic_send
        else -> R.drawable.ic_check
    }
}

/**
 * On a key filled with an accent color (OK, an active Shift), the focus ring blends into the
 * fill. A line of the panel's color just inside the ring keeps it visible (gamepad guide, Focus
 * ring). It stays opaque on a see-through keyboard, or it would blend into the fill too.
 * [radius] is the key's corner radius.
 */
private fun Modifier.ringGap(show: Boolean, radius: Dp, color: Color): Modifier = if (!show) this else drawWithContent {
    drawContent()
    val ring = 3.dp.toPx()
    val gap = 3.dp.toPx()
    val inset = ring + gap / 2
    val r = (radius.toPx() - inset).coerceAtLeast(0f)
    translate(inset, inset) {
        drawRoundRect(color, size = Size(size.width - inset * 2, size.height - inset * 2), cornerRadius = CornerRadius(r), style = Stroke(gap))
    }
}

/** The shortcut that does the same as a key; its button shows on the key while using the gamepad. */
private fun badge(key: Key, s: KeyboardState): Action? = when (key.fn) {
    Fn.BACKSPACE -> Action.BACKSPACE
    Fn.SPACE -> Action.SPACE
    // Not when the key types a new line: the OK button still closes.
    Fn.OK -> Action.OK.takeUnless { s.okIsReturn }
    Fn.SHIFT -> Action.SHIFT
    Fn.SYMBOLS -> Action.SYMBOLS
    Fn.LEFT -> Action.CURSOR_LEFT
    Fn.RIGHT -> Action.CURSOR_RIGHT
    else -> null
}

@Composable
private fun Badge(text: String, modifier: Modifier, inset: Dp = 8.dp) {
    val color = LocalContentColor.current
    Box(
        modifier.padding(inset).heightIn(min = 16.dp).clip(CircleShape).background(color.copy(alpha = 0.16f)).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = MaterialTheme.typography.labelSmall, color = color.copy(alpha = 0.85f)) }
}

/** A plain focus ring, for the accents popup: it shows at once, without the usual fade and shine. */
private fun Modifier.staticRing(show: Boolean, radius: Dp, color: Color): Modifier = if (!show) this else drawWithContent {
    drawContent()
    val w = 3.dp.toPx()
    translate(w / 2, w / 2) {
        drawRoundRect(color, size = Size(size.width - w, size.height - w), cornerRadius = CornerRadius((radius.toPx() - w / 2).coerceAtLeast(0f)), style = Stroke(w))
    }
}

// ---- Accents --------------------------------------------------------------------------------------

/** The row of accents for a held key, just above it. Tap outside to close. */
@Composable
private fun AccentsPopup(svc: KeyboardService, a: Accents, cw: Dp, ch: Dp, gridW: Dp, gridLeft: Dp, gridTop: Dp) {
    val cell = min(cw, ch)
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val metrics = LocalKeyMetrics.current
    val gap = metrics.gap
    val pad = 6.dp
    val n = a.chars.size
    val w = cw * n + gap * (n - 1) + pad * 2
    val h = ch + pad * 2
    val keyX = (cw + gap) * a.key.col + cw / 2
    val x = gridLeft + (keyX - w / 2).coerceIn(0.dp, (gridW - w).coerceAtLeast(0.dp))
    val y = (gridTop + (ch + gap) * a.key.row - h - gap / 2).coerceAtLeast(0.dp)
    val size = with(LocalDensity.current) { (cell * 0.42f * metrics.labelScale).toSp() }

    Box(Modifier.fillMaxSize().zIndex(1f).pointerInput(Unit) { detectTapGestures { s.closeAccents() } })
    Surface(
        Modifier.offset(x, y).size(w, h).zIndex(2f),
        shape = RoundedCornerShape(cell * 0.28f + pad),
        color = scheme.surfaceContainerHighest,
        shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(pad), horizontalArrangement = Arrangement.spacedBy(gap)) {
            a.chars.forEachIndexed { i, c ->
                val shape = keyShape(cell)
                Box(
                    Modifier.size(cw, ch).clip(shape)
                        .background(scheme.surfaceContainerHigh)
                        .pointerInput(c) { detectTapGestures { s.usingPad = false; svc.pickAccent(c) } }
                        .staticRing(a.index == i, cell * 0.28f, scheme.primary),
                    contentAlignment = Alignment.Center,
                ) { Text(c.toString(), style = TextStyle(fontSize = size, fontFamily = MaterialTheme.typography.titleLarge.fontFamily), color = scheme.onSurface) }
            }
        }
    }
}

/**
 * Suspends until [view]'s window is on screen: its first frame is drawn, then Android keeps the
 * keyboard hidden for the first moments of its own animation (KeyboardService, Window).
 */
private suspend fun awaitFrameOnScreen(view: android.view.View) {
    kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        view.viewTreeObserver.registerFrameCommitCallback { if (cont.isActive) cont.resumeWith(Result.success(Unit)) }
        view.invalidate()
    }
    repeat(5) { withFrameNanos { } }
}

// ---- Emoji layout ---------------------------------------------------------------------------------

/**
 * Emoji layout: a left sidebar of category bookmarks, a main grid sectioned by category,
 * and the right-hand action column (Backspace, Space, Globe when >1 layout, OK).
 */
@Composable
private fun EmojiPanel(svc: KeyboardService, hints: Boolean, cw: Dp, ch: Dp, gridH: Dp) {
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val cell = min(cw, ch)
    val panelShape = keyShape(cell)
    val noPopup = s.layoutPickerIndex == null && s.topFocus < 0
    val hasGlobe = svc.settings.layouts.size > 1
    val actions = remember(hasGlobe) { s.emojiActions(hasGlobe) }
    val gridState = rememberLazyGridState()

    val visibleCategory by remember {
        derivedStateOf {
            if (s.usingPad) s.emojiCategory
            else EMOJI_GRID.categoryOfGridItem(gridState.firstVisibleItemIndex)
        }
    }

    // Jump straight to a category's section header when a sidebar bookmark is chosen.
    LaunchedEffect(s.emojiScrollVersion) {
        if (s.emojiScrollVersion > 0) {
            gridState.scrollToItem(EMOJI_GRID.headerItemIndex(s.emojiScrollTargetCategory))
        }
    }

    // Smoothly scroll the focused emoji row into view with a full row of look-ahead in both directions.
    var prevEmojiZone by remember { mutableStateOf(s.emojiZone) }
    LaunchedEffect(s.emojiRow, s.emojiZone, s.usingPad) {
        val enteredGrid = prevEmojiZone != EmojiZone.GRID && s.emojiZone == EmojiZone.GRID
        prevEmojiZone = s.emojiZone
        if (!s.usingPad || s.emojiZone != EmojiZone.GRID) return@LaunchedEffect
        val target = EMOJI_GRID.gridItemIndex(s.emojiRow, s.emojiCol)
        val info = gridState.layoutInfo
        val contentTop = info.viewportStartOffset + info.beforeContentPadding
        val contentBottom = info.viewportEndOffset - info.afterContentPadding
        val item = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (item == null) {
            gridState.scrollToItem(target)
            return@LaunchedEffect
        }
        if (enteredGrid && item.offset.y >= contentTop && item.offset.y + item.size.height <= contentBottom) {
            return@LaunchedEffect
        }
        val lookAhead = minOf(item.size.height, ((contentBottom - contentTop - item.size.height) / 2).coerceAtLeast(0))
        val desiredTop = contentTop + lookAhead
        val desiredBottom = contentBottom - lookAhead
        val delta = when {
            item.offset.y < desiredTop -> (item.offset.y - desiredTop).toFloat()
            item.offset.y + item.size.height > desiredBottom -> (item.offset.y + item.size.height - desiredBottom).toFloat()
            else -> 0f
        }
        if (delta != 0f) gridState.animateScrollBy(delta)
    }

    val gap = LocalKeyMetrics.current.gap
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gap)) {
        // Left sidebar: category bookmarks.
        val sidebarPad = 4.dp
        val bookmarkGap = 4.dp
        val bookmarkH = ((gridH - sidebarPad * 2 - bookmarkGap * (EMOJI_CATEGORIES.size - 1)) / EMOJI_CATEGORIES.size).coerceAtLeast(32.dp)
        val bookmarkShape = RoundedCornerShape(cell * 0.2f)
        Column(
            Modifier.width(cw).fillMaxHeight().clip(panelShape).background(scheme.surfaceContainer.keyFill())
                .verticalScroll(rememberScrollState()).padding(sidebarPad),
            verticalArrangement = Arrangement.spacedBy(bookmarkGap),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            EMOJI_CATEGORIES.forEachIndexed { idx, cat ->
                val active = visibleCategory == idx
                val focused = s.usingPad && noPopup && s.emojiZone == EmojiZone.SIDEBAR && s.emojiCategory == idx
                Box(
                    Modifier.fillMaxWidth().height(bookmarkH).clip(bookmarkShape)
                        .background(if (active) scheme.secondaryContainer else Color.Transparent)
                        .innerFocusRing(focused, bookmarkShape)
                        .pointerInput(idx) {
                            detectTapGestures {
                                s.usingPad = false
                                svc.jumpEmojiCategory(idx)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(cat.icon),
                        contentDescription = cat.label,
                        tint = if (active) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        modifier = Modifier.size((bookmarkH * 0.56f).coerceIn(18.dp, 24.dp)),
                    )
                }
            }
        }

        // Main emoji grid sectioned by category.
        val emojiFontSize = with(LocalDensity.current) { (cell * 0.62f).toSp() }
        val tileShape = RoundedCornerShape(12.dp)
        LazyVerticalGrid(
            columns = GridCells.Fixed(EMOJI_COLS),
            state = gridState,
            modifier = Modifier.weight(1f).fillMaxHeight().clip(panelShape).background(scheme.surfaceContainer.keyFill()),
            contentPadding = PaddingValues(6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            EMOJI_CATEGORIES.forEachIndexed { catIdx, cat ->
                item(key = "hdr_${cat.id}", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        cat.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 6.dp, top = if (catIdx == 0) 2.dp else 10.dp, bottom = 4.dp),
                    )
                }
                val firstRow = EMOJI_GRID.firstRowOf(catIdx)
                itemsIndexed(cat.emojis, key = { idx, _ -> "${cat.id}_$idx" }) { idx, emoji ->
                    val r = firstRow + idx / EMOJI_COLS
                    val c = idx % EMOJI_COLS
                    val focused = s.usingPad && noPopup && s.emojiZone == EmojiZone.GRID && s.emojiRow == r && s.emojiCol == c
                    EmojiTile(
                        emoji = emoji,
                        focused = focused,
                        flashTick = s.emojiFlashes[emoji] ?: 0,
                        fontSize = emojiFontSize,
                        shape = tileShape,
                        onClick = { s.usingPad = false; svc.pickEmoji(emoji) },
                    )
                }
            }
        }

        // Right-hand action column: Backspace, Space, Globe (when >1 layout), OK.
        Column(Modifier.width(cw * 2 + gap).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(gap)) {
            actions.forEachIndexed { idx, fn ->
                val height = when {
                    fn == Fn.OK -> ch * 2 + gap
                    fn == Fn.SPACE && !hasGlobe -> ch * 2 + gap
                    else -> ch
                }
                val focused = s.usingPad && noPopup && s.emojiZone == EmojiZone.ACTIONS && s.emojiAction == idx
                EmojiActionButton(svc, fn, focused, hints, cell, height)
            }
        }
    }
}

@Composable
private fun EmojiTile(
    emoji: String,
    focused: Boolean,
    flashTick: Int,
    fontSize: androidx.compose.ui.unit.TextUnit,
    shape: RoundedCornerShape,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val flash = remember { Animatable(0f) }
    LaunchedEffect(flashTick) {
        if (flashTick == 0) { flash.snapTo(0f); return@LaunchedEffect }
        flash.snapTo(1f)
        flash.animateTo(0f, tween(FLASH_MS, easing = EaseOutCubic))
    }
    Box(
        Modifier.aspectRatio(1f).clip(shape)
            .background(if (focused) scheme.surfaceContainerHighest.keyFill() else Color.Transparent)
            .drawWithContent {
                val f = flash.value
                if (f > 0f) drawRect(scheme.primary.copy(alpha = 0.25f * f))
                drawContent()
            }
            .pointerInput(emoji) { detectTapGestures { onClick() } }
            .innerFocusRing(focused, shape),
        contentAlignment = Alignment.Center,
    ) {
        Text(emoji, fontSize = fontSize, textAlign = TextAlign.Center)
    }
}

@Composable
private fun EmojiActionButton(
    svc: KeyboardService,
    fn: Fn,
    focused: Boolean,
    hints: Boolean,
    cell: Dp,
    height: Dp,
) {
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val flash = remember { Animatable(0f) }
    val tick = s.emojiActionFlashes[fn] ?: 0
    LaunchedEffect(tick) {
        if (tick == 0) { flash.snapTo(0f); return@LaunchedEffect }
        flash.snapTo(1f)
        flash.animateTo(0f, tween(FLASH_MS, easing = EaseOutCubic))
    }
    val (container, content) = when (fn) {
        Fn.OK -> scheme.primary to scheme.onPrimary
        Fn.SPACE -> scheme.surfaceContainerHigh to scheme.onSurface
        else -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    val flashColor = if (fn == Fn.OK) content else scheme.primary
    val shape = keyShape(cell)
    val repeats = fn == Fn.BACKSPACE || fn == Fn.SPACE
    Box(
        Modifier.fillMaxWidth().height(height).clip(shape).background(container.keyFill())
            .drawWithContent {
                val f = flash.value
                if (f > 0f) drawRect(flashColor.copy(alpha = 0.25f * f))
                drawContent()
            }
            .pointerInput(fn) {
                awaitEachGesture {
                    awaitFirstDown()
                    s.usingPad = false
                    if (repeats) {
                        svc.pressEmojiAction(fn)
                        var wait = svc.settings.repeatDelay.toLong()
                        val interval = 1000L / svc.settings.repeatRate.coerceAtLeast(1)
                        while (withTimeoutOrNull(wait) { waitForUpOrCancellation(); true } == null) {
                            svc.pressEmojiAction(fn)
                            wait = interval
                        }
                    } else if (waitForUpOrCancellation() != null) {
                        svc.pressEmojiAction(fn)
                    }
                }
            }
            .innerFocusRing(focused, shape)
            .ringGap(focused && fn == Fn.OK, cell * 0.28f, scheme.surfaceContainerLow),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides content) {
            Icon(painterResource(iconOf(fn, s)), null, Modifier.size(cell * 0.4f))
            val action = when (fn) {
                Fn.BACKSPACE -> Action.BACKSPACE
                Fn.SPACE -> Action.SPACE
                Fn.OK -> Action.OK
                else -> null
            }
            val badge = if (hints) action?.let { svc.settings.padFor(it)?.label } else null
            badge?.let { Badge(it, Modifier.align(Alignment.TopEnd), LocalKeyMetrics.current.badgeInset) }
        }
    }
}

// ---- Layout picker popup --------------------------------------------------------------------------

/** Modal picker opened by the globe key. Tap outside or press B to close. */
@Composable
private fun LayoutPickerPopup(svc: KeyboardService, focusedIndex: Int) {
    val s = svc.state
    val scheme = MaterialTheme.colorScheme
    val layouts = svc.settings.layouts
    Box(
        Modifier.fillMaxSize().zIndex(10f)
            .background(scheme.scrim.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures { s.closeLayoutPicker() } }
            .windowInsetsPadding(WindowInsets.systemBars).padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(min = 280.dp, max = 380.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(scheme.surfaceContainerHigh)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                "Layout",
                style = MaterialTheme.typography.headlineSmall,
                color = scheme.onSurface,
                modifier = Modifier.padding(start = 18.dp, bottom = 14.dp),
            )
            // Many layouts can be taller than the screen: the rows scroll, keeping focus in view.
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                layouts.forEachIndexed { idx, layout ->
                    val focused = s.usingPad && focusedIndex == idx
                    val selected = s.activeLayout == layout
                    val shape = RoundedCornerShape(18.dp)
                    val bring = remember { BringIntoViewRequester() }
                    // With half a row around it, so the next one shows.
                    val (ahead, rowH) = with(LocalDensity.current) { 28.dp.toPx() to 56.dp.toPx() }
                    LaunchedEffect(focused) {
                        if (focused) bring.bringIntoView(Rect(0f, -ahead, 1f, rowH + ahead))
                    }
                    Row(
                        Modifier.bringIntoViewRequester(bring).fillMaxWidth().height(56.dp).clip(shape)
                            .background(if (focused) scheme.secondaryContainer else Color.Transparent)
                            .innerFocusRing(focused, shape)
                            .pointerInput(layout) {
                                detectTapGestures {
                                    s.usingPad = false
                                    svc.pickLayout(layout)
                                }
                            }
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            layout.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (focused) scheme.onSecondaryContainer else scheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier.size(22.dp)
                                .border(2.dp, if (selected) scheme.primary else scheme.outline, CircleShape)
                                .padding(5.dp).clip(CircleShape)
                                .background(if (selected) scheme.primary else Color.Transparent),
                        )
                    }
                }
            }
        }
    }
}

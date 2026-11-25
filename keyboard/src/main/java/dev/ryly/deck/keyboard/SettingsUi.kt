package dev.ryly.deck.keyboard

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.ryly.deck.ui.common.SettingControlScope
import dev.ryly.deck.ui.common.SettingRowLayout
import dev.ryly.deck.ui.common.focusRing
import dev.ryly.deck.ui.common.innerFocusRing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Settings rows and the options popup, drawn like Deck's own Settings (SettingsScreen.kt and
// ChoicePopup.kt in app/). Deck Keyboard is a separate app, so it has its own copy.

/** Remembers the last focused control, so focus goes back to it after a popup or the test keyboard. */
class LastRow {
    var row: FocusRequester? = null
    var first: FocusRequester? = null
}

val LocalLastRow = staticCompositionLocalOf<LastRow?> { null }

/** Records the last focused setting row in the current section (for Right from the sidebar). */
val LocalLastSetting = staticCompositionLocalOf<((FocusRequester) -> Unit)?> { null }

/** Lets the first interactive [SettingRow] in a section claim focus when moving Right from the sidebar. */
class FirstSettingSlot(val requester: FocusRequester) {
    var claimed = false
}

val LocalFirstSetting = staticCompositionLocalOf<FirstSettingSlot?> { null }

/** A section (or action, when [selectOnFocus] is false) in the sidebar. */
@Composable
fun NavItem(
    icon: Int,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    selectOnFocus: Boolean = true,
    enabled: Boolean = true,
    trailing: @Composable () -> Unit = {},
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(
        when { selected -> c.secondaryContainer; focused -> c.surfaceContainerHigh; else -> Color.Transparent },
        MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "bg",
    )
    val select by rememberUpdatedState(onClick)
    LaunchedEffect(focused) { if (selectOnFocus && focused && !selected) select() }
    val self = remember { FocusRequester() }
    val last = LocalLastRow.current
    LaunchedEffect(focused) { if (focused) last?.row = self }
    Row(
        modifier
            .focusRequester(self)
            .fillMaxWidth()
            .height(56.dp)
            .clip(CircleShape)
            .background(bg)
            .innerFocusRing(focused, CircleShape)
            .clickable(interaction, ripple(), enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = if (selected) c.onSecondaryContainer else c.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(
            label, style = MaterialTheme.typography.titleMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) c.onSecondaryContainer else c.onSurface,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

@Composable
fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 20.dp, bottom = 10.dp),
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

private val ROW_SHAPE = RoundedCornerShape(20.dp)

/**
 * One setting: its name on the left, its value or control on the right, one focus stop. With
 * [onStep], A enters it, Left/Right steps the value, and A or B leaves. With [stackable], the
 * control moves below the name when the row is narrow (see [SettingRowLayout]).
 */
@Composable
fun SettingRow(
    title: String,
    icon: Int? = null,
    enabled: Boolean = true,
    stackable: Boolean = false,
    onStep: ((Int) -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable SettingControlScope.(editing: Boolean) -> Unit = {},
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val last = LocalLastRow.current
    val recordSetting = LocalLastSetting.current
    val slot = LocalFirstSetting.current
    val interactive = enabled && (onStep != null || onClick != null)
    val firstModifier = remember(slot, interactive) {
        if (slot != null && interactive && !slot.claimed) {
            slot.claimed = true
            Modifier.focusRequester(slot.requester)
        } else Modifier
    }
    remember(last, interactive) { if (last != null && interactive && last.first == null) last.first = self }
    LaunchedEffect(focused) {
        if (focused) {
            last?.row = self
            recordSetting?.invoke(self)
        }
    }
    var editing by remember { mutableStateOf(false) }
    LaunchedEffect(focused, enabled) { if (!focused || !enabled) editing = false }
    BackHandler(enabled = editing) { editing = false }

    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.surfaceContainerHighest else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val step by rememberUpdatedState(onStep)
    val activate = when {
        onStep != null -> { { editing = !editing } }
        onClick != null -> { { last?.row = self; onClick() } }
        else -> null
    }
    SettingRowLayout(
        Modifier
            .then(firstModifier)
            .focusRequester(self)
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(ROW_SHAPE)
            .background(bg)
            .innerFocusRing(focused && !editing, ROW_SHAPE)
            .onKeyEvent { e ->
                if (!editing || !enabled || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { step?.invoke(-1); true }
                    Key.DirectionRight -> { step?.invoke(1); true }
                    Key.DirectionUp, Key.DirectionDown -> true
                    else -> false
                }
            }
            .then(if (activate != null) Modifier.clickable(interaction, ripple(), enabled = enabled, onClick = activate) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f),
        stackable = stackable,
        controlModifier = Modifier.focusProperties { canFocus = false },
        leading = icon?.let { { Icon(painterResource(it), null, tint = c.onSurfaceVariant) } },
        label = { Text(title, style = MaterialTheme.typography.titleMedium) },
    ) { stacked -> SettingControlScope.of(stacked).trailing(editing) }
}

@Composable
fun ValueText(text: String) =
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)

/** A link out of these settings (Android settings, the keyboard picker): icon on the left, a check when done. */
@Composable
fun LinkRow(title: String, icon: Int, done: Boolean, onClick: () -> Unit) =
    SettingRow(title, icon = icon, onClick = onClick) {
        if (done) Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary)
    }

/** On or off: a switch; A or a tap toggles it. */
@Composable
fun SwitchRow(title: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) =
    SettingRow(title, enabled = enabled, onClick = { onChange(!checked) }) { Switch(checked, null, enabled = enabled) }

/** One of several options: the row shows the current one; A or a tap opens the [Popup]. */
@Composable
fun <T> ChoiceRow(title: String, options: List<Pair<T, String>>, selected: T, popups: Popups, onSelect: (T) -> Unit) {
    val current = options.firstOrNull { it.first == selected }?.second.orEmpty()
    val last = LocalLastRow.current
    SettingRow(title, onClick = {
        popups.open(Popup(title, options.map { it.second }, options.indexOfFirst { it.first == selected }) { i -> onSelect(options[i].first) }, last?.row)
    }) { ValueText(current) }
}

/**
 * A value from a short list of steps, as a slider with its current value beside it. On a narrow
 * row, the slider and value go below the name, the slider filling the width.
 */
@Composable
fun StepRow(title: String, steps: Int, index: Int, label: String, onDone: () -> Unit = {}, onChange: (Int) -> Unit) {
    val set = { i: Int -> i.coerceIn(0, steps - 1).takeIf { it != index }?.let(onChange) }
    SettingRow(title, stackable = true, onStep = { d -> set(index + d); onDone() }) { editing ->
        Row(if (stacked) Modifier.fillMaxWidth() else Modifier, verticalAlignment = Alignment.CenterVertically) {
            if (!stacked) {
                ValueText(label)
                Spacer(Modifier.width(20.dp))
            }
            Slider(
                index.toFloat(), { set(Math.round(it)) },
                valueRange = 0f..(steps - 1).toFloat(),
                steps = (steps - 2).coerceAtLeast(0),
                onValueChangeFinished = onDone,
                modifier = (if (stacked) Modifier.weight(1f) else Modifier.width(320.dp))
                    .focusRing(editing, CircleShape, gap = 2.dp, width = 3.dp),
            )
            // A fixed least width, so the slider doesn't change length with the value.
            if (stacked) Box(Modifier.padding(start = 16.dp).widthIn(min = 56.dp), contentAlignment = Alignment.CenterEnd) {
                ValueText(label)
            }
        }
    }
}

// ---- Popup --------------------------------------------------------------------------------------

/**
 * A popup over the settings: a setting's [options] (A picks one), or rows of its own [content]
 * (a sub-page, such as the buttons). Popups stack; B or a tap on the backdrop closes the top one.
 * Radio indicators show only when [selected] is non-null.
 */
class Popup(
    val title: String,
    val options: List<String> = emptyList(),
    val selected: Int? = null,
    val danger: Boolean = false,
    val content: (@Composable ColumnScope.() -> Unit)? = null,
    val onSelect: (Int) -> Unit = {},
)

class Popups {
    class Entry(val popup: Popup, val opener: FocusRequester?)
    val stack = mutableStateListOf<Entry>()
    val open: Popup? get() = stack.lastOrNull()?.popup
    fun open(p: Popup, opener: FocusRequester? = null) { stack.add(Entry(p, opener)) }
    /**
     * Closes the top popup. When [restoreFocus], moves focus back to its [Entry.opener] right
     * away, before Compose removes the popup's focused item — otherwise focus falls briefly to
     * the first row on the screen and scrolls the page up to it.
     */
    fun close(restoreFocus: Boolean = false) {
        if (stack.isEmpty()) return
        val entry = stack.removeAt(stack.lastIndex)
        if (restoreFocus) entry.opener?.let { runCatching { it.requestFocus() } }
    }
}

@Composable
fun BoxScope.PopupHost(popups: Popups) {
    if (popups.stack.isEmpty()) return
    val inputMode = LocalInputModeManager.current
    BackHandler { popups.close(restoreFocus = inputMode.inputMode == InputMode.Keyboard) }
    BoxWithConstraints(Modifier.matchParentSize()) {
        val maxCard = maxHeight - 48.dp
        popups.stack.forEachIndexed { i, entry ->
            key(entry) { PopupLayer(popups, entry.popup, index = i, maxCard) }
        }
    }
}

@Composable
private fun BoxScope.PopupLayer(popups: Popups, p: Popup, index: Int, maxCard: androidx.compose.ui.unit.Dp) {
    val last = remember { LastRow() }
    val inputMode = LocalInputModeManager.current
    Box(
        Modifier.matchParentSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
            .pointerInput(Unit) { detectTapGestures { popups.close(restoreFocus = false) } },
        contentAlignment = Alignment.Center,
    ) {
        FocusLayer(blocked = { popups.stack.lastIndex != index }) {
            Column(
                Modifier.widthIn(min = 320.dp, max = 560.dp)
                    .heightIn(max = maxCard)
                    .clip(RoundedCornerShape(28.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(20.dp),
            ) {
                Text(p.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 18.dp, bottom = 16.dp))
                val list = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                val content = p.content
                if (content != null) {
                    LaunchedEffect(p) { delay(50); runCatching { last.first?.requestFocus() } }
                    ProvideLastRow(last) {
                        CompositionLocalProvider(LocalBringIntoViewSpec provides rememberShowAhead(100.dp)) {
                            Column(list, verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
                        }
                    }
                } else {
                    val first = remember { FocusRequester() }
                    LaunchedEffect(p) { delay(50); runCatching { first.requestFocus() } }
                    val initialFocus = (p.selected ?: 0).coerceAtLeast(0)
                    Column(list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        p.options.forEachIndexed { i, label ->
                            MenuItem(
                                label,
                                selected = p.selected?.let { i == it },
                                danger = p.danger,
                                modifier = if (i == initialFocus) Modifier.focusRequester(first) else Modifier,
                            ) { popups.close(restoreFocus = inputMode.inputMode == InputMode.Keyboard); p.onSelect(i) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MenuItem(label: String, selected: Boolean? = null, danger: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val self = remember { FocusRequester() }
    val last = LocalLastRow.current
    remember(last) { if (last != null && last.first == null) last.first = self }
    LaunchedEffect(focused) { if (focused) last?.row = self }
    val c = MaterialTheme.colorScheme
    val bg by animateColorAsState(if (focused) c.secondaryContainer else Color.Transparent, MaterialTheme.motionScheme.fastEffectsSpec(), label = "bg")
    val fg = when { danger -> c.error; focused -> c.onSecondaryContainer; else -> c.onSurface }
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier.focusRequester(self).fillMaxWidth().height(56.dp).clip(shape).background(bg)
            .innerFocusRing(focused, shape)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, color = fg, modifier = Modifier.weight(1f))
        if (selected != null) {
            Box(
                Modifier.size(22.dp).border(2.dp, if (selected) c.primary else c.outline, CircleShape).padding(5.dp)
                    .clip(CircleShape).background(if (selected) c.primary else Color.Transparent),
            )
        }
    }
}

// ---- Focus ----------------------------------------------------------------------------------------

/** A layer of UI that focus can't move into while [blocked] (a screen under a popup). */
@Composable
fun FocusLayer(blocked: () -> Boolean, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    var hasFocus by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val nowBlocked = blocked()
    LaunchedEffect(nowBlocked) {
        if (nowBlocked) { delay(80); if (hasFocus) focus.clearFocus(force = true) }
    }
    Box(
        modifier.onFocusChanged { hasFocus = it.hasFocus }
            .focusProperties { onEnter = { if (blocked()) cancelFocusChange() } }
            .focusGroup(),
        propagateMinConstraints = true,
        content = content,
    )
}

/** Puts gamepad focus back on the row that was focused when [covered] turned on (the test keyboard). */
@Composable
fun RestoreFocus(covered: Boolean, last: LastRow) {
    val keyboard = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val scope = rememberCoroutineScope()
    // Taken when it opens: while it closes, focus can briefly land on another row, which then
    // counts as the last one.
    val opener = remember { arrayOfNulls<FocusRequester>(1) }
    // In the same frame the cover goes away, before focus can show on another row (the first
    // one, when the focused popup item or test field is removed).
    DisposableEffect(covered) {
        if (covered) {
            if (opener[0] == null) opener[0] = last.row ?: last.first
        } else opener[0]?.let { row ->
            opener[0] = null
            if (keyboard) {
                runCatching { row.requestFocus() }
                // The window can still hand focus to the first row a moment later; take it back.
                scope.launch { delay(120); if (last.row !== row) runCatching { row.requestFocus() } }
            }
        }
        onDispose { }
    }
}

@Composable
fun ProvideLastRow(last: LastRow, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLastRow provides last, content = content)

/**
 * Scrolls focus into view with [ahead] of room past it, so the next row (and a group header
 * before it) shows too. Capped so the focused row stays fully visible.
 */
@Composable
fun rememberShowAhead(ahead: androidx.compose.ui.unit.Dp): androidx.compose.foundation.gestures.BringIntoViewSpec {
    val density = androidx.compose.ui.platform.LocalDensity.current
    return remember(density, ahead) {
        val m = with(density) { ahead.toPx() }
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                val margin = m.coerceAtMost((containerSize - size) / 2f).coerceAtLeast(0f)
                val start = offset - margin
                val end = offset + size + margin - containerSize
                return when { start < 0f -> start; end > 0f -> end; else -> 0f }
            }
        }
    }
}

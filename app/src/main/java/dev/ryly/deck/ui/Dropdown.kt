package dev.ryly.deck.ui

import dev.ryly.deck.ui.common.*

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.ryly.deck.res.*
import dev.ryly.deck.ui.common.Ico
import dev.ryly.deck.ui.common.focusRing
import org.jetbrains.compose.resources.DrawableResource
import kotlin.math.roundToInt

/** One choice in a [DropdownHost.Trigger]'s menu. */
class DropdownOption(val label: String, val icon: DrawableResource? = null)

/**
 * The header dropdowns of one screen (All apps' Filter and Sort, Gallery's album): a pill that
 * opens a small menu under it. Every filter or sort control uses this, so they look and move
 * the same everywhere.
 *
 * The menu is drawn in the screen's own window (not a Popup) so MainActivity's gamepad
 * remapping (A/B) and the immersive bars stay intact. Put [dropdownRoot] on the screen's root
 * Box, call [DropdownOverlay] last inside it, block the screen's [FocusLayer] while [isOpen], and
 * [close] on B.
 */
@Stable
class DropdownHost {
    internal class Menu(
        val key: Any,
        val anchor: IntOffset,
        val options: List<DropdownOption>,
        val selected: Int,
        val onPick: (Int) -> Unit,
    )

    internal var open by mutableStateOf<Menu?>(null)
    /** The last menu shown, kept while it animates out. */
    internal var last by mutableStateOf<Menu?>(null)
    internal var rootPos by mutableStateOf(Offset.Zero)
    internal var rootSize by mutableStateOf(IntSize.Zero)

    val isOpen: Boolean get() = open != null

    fun close() { open = null }

    internal fun show(menu: Menu) {
        open = menu
        last = menu
    }
}

@Composable
fun rememberDropdownHost() = remember { DropdownHost() }

/** Marks the screen's root, which the menus are placed against. */
fun Modifier.dropdownRoot(host: DropdownHost) = onGloballyPositioned {
    host.rootPos = it.positionInRoot()
    host.rootSize = it.size
}

/**
 * A pill showing the current choice ([label]); A or a tap opens the menu of [options], with
 * [selected] marked and focused. [active] highlights it when it's narrowing what's shown.
 */
@Composable
fun DropdownHost.Trigger(
    icon: DrawableResource,
    label: String,
    active: Boolean,
    options: List<DropdownOption>,
    selected: Int,
    modifier: Modifier = Modifier,
    onPick: (Int) -> Unit,
) {
    val key = remember { Any() }
    var anchor by remember { mutableStateOf(IntOffset.Zero) }
    val expanded = open?.key === key
    DropdownPill(
        icon, label, active, expanded,
        modifier.onGloballyPositioned { c ->
            val p = c.positionInRoot() - rootPos
            anchor = IntOffset((p.x + c.size.width).roundToInt(), (p.y + c.size.height).roundToInt())
        },
    ) {
        if (expanded) close() else show(DropdownHost.Menu(key, anchor, options, selected, onPick))
    }
}

/** The open menu, right-aligned under its pill. Tapping outside closes it. */
@Composable
fun BoxScope.DropdownOverlay(host: DropdownHost) {
    if (host.isOpen) {
        Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { host.close() } })
    }
    val menu = host.last ?: return
    val density = LocalDensity.current
    val menuPx = with(density) { (MENU_WIDTH + MENU_PADDING * 2).roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val edgePx = with(density) { 16.dp.roundToPx() }
    // Long lists scroll rather than run off the bottom of the screen.
    val maxHeight = with(density) { (host.rootSize.height - menu.anchor.y - gapPx - edgePx).coerceAtLeast(0).toDp() }
    val motion = MaterialTheme.motionScheme
    AnimatedVisibility(
        visible = host.isOpen,
        modifier = Modifier.offset { IntOffset((menu.anchor.x - menuPx).coerceAtLeast(edgePx), menu.anchor.y + gapPx) },
        enter = scaleIn(motion.fastEffectsSpec(), initialScale = 0.92f, transformOrigin = TransformOrigin(1f, 0f)) +
            fadeIn(motion.fastEffectsSpec()),
        exit = scaleOut(motion.fastEffectsSpec(), targetScale = 0.95f, transformOrigin = TransformOrigin(1f, 0f)) +
            fadeOut(motion.fastEffectsSpec()),
    ) {
        val shape = RoundedCornerShape(24.dp)
        val c = MaterialTheme.colorScheme
        Surface(
            shape = shape,
            color = c.surfaceContainerHigh,
            shadowElevation = 10.dp,
            modifier = Modifier
                .heightIn(max = maxHeight)
                .border(1.dp, c.outlineVariant.copy(alpha = 0.35f), shape)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            FocusLayer(blocked = !host.isOpen, Modifier.padding(MENU_PADDING)) {
                Column(Modifier.width(MENU_WIDTH).verticalScroll(rememberScrollState())) {
                    menu.options.forEachIndexed { i, o ->
                        val selected = i == menu.selected
                        MenuItem(
                            o.icon,
                            o.label,
                            modifier = if (selected) Modifier.focusRequester(autoFocus(host.open === menu, menu)) else Modifier,
                            selected = selected,
                        ) {
                            host.close()
                            menu.onPick(i)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DropdownPill(
    icon: DrawableResource,
    label: String,
    active: Boolean,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val c = MaterialTheme.colorScheme
    val highlighted = active || expanded
    val spec = MaterialTheme.motionScheme.fastEffectsSpec<androidx.compose.ui.graphics.Color>()
    val bg by animateColorAsState(if (highlighted) c.primaryContainer else c.surfaceContainer, spec, label = "bg")
    val fg by animateColorAsState(if (highlighted) c.onPrimaryContainer else c.onSurface, spec, label = "fg")
    val iconTint by animateColorAsState(if (highlighted) c.onPrimaryContainer else c.onSurfaceVariant, spec, label = "ico")
    val chevronRot by animateFloatAsState(if (expanded) 180f else 0f, MaterialTheme.motionScheme.fastEffectsSpec(), label = "chev")
    Row(
        modifier
            .height(44.dp)
            .focusRing(focused, CircleShape, gap = 3.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(interaction, ripple(), onClick = onClick)
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ico(icon, tint = iconTint, size = 18.dp)
        Text(label, style = MaterialTheme.typography.labelLarge, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Ico(Res.drawable.ic_g_expand_more, modifier = Modifier.graphicsLayer { rotationZ = chevronRot }, tint = iconTint, size = 18.dp)
    }
}

private val MENU_WIDTH = 260.dp
private val MENU_PADDING = 8.dp

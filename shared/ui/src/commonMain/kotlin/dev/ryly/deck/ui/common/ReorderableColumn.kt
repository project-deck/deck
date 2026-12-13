package dev.ryly.deck.ui.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.ryly.deck.res.Res
import dev.ryly.deck.res.ic_drag_indicator

/**
 * Shared drag-to-reorder column (works with both touch on the deck and mouse on desktop).
 * Attach the provided [dragHandleModifier] to each row's grip handle so vertical scrolling in
 * parent containers never conflicts with reordering.
 */
@Composable
fun <T> ReorderableColumn(
    items: List<T>,
    itemKey: (T) -> Any,
    onMove: (from: Int, to: Int) -> Unit,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    onHaptic: (() -> Unit)? = null,
    content: @Composable (index: Int, item: T, isDragging: Boolean, dragHandleModifier: Modifier) -> Unit,
) {
    val heights = remember { mutableStateMapOf<Any, Int>() }
    var draggingKey by remember { mutableStateOf<Any?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    val currentItems by rememberUpdatedState(items)
    val currentOnMove by rememberUpdatedState(onMove)
    val currentHaptic by rememberUpdatedState(onHaptic)
    val spacingPx = with(LocalDensity.current) { spacing.toPx() }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing)) {
        items.forEachIndexed { index, item ->
            val k = itemKey(item)
            key(k) {
                val isDragging = draggingKey == k
                val scale by animateFloatAsState(
                    if (isDragging) 1.02f else 1f,
                    MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "dragScale",
                )
                val handleMod = if (items.size > 1) {
                    Modifier.pointerInput(k) {
                        detectDragGestures(
                            onDragStart = {
                                draggingKey = k
                                dragOffset = 0f
                                currentHaptic?.invoke()
                            },
                            onDragEnd = {
                                draggingKey = null
                                dragOffset = 0f
                            },
                            onDragCancel = {
                                draggingKey = null
                                dragOffset = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffset += dragAmount.y
                                val list = currentItems
                                val curIdx = list.indexOfFirst { itemKey(it) == k }
                                if (curIdx >= 0) {
                                    if (dragOffset > 0f && curIdx < list.lastIndex) {
                                        val nextH = (heights[itemKey(list[curIdx + 1])] ?: 110) + spacingPx
                                        if (dragOffset > nextH * 0.5f) {
                                            currentOnMove(curIdx, curIdx + 1)
                                            dragOffset -= nextH
                                            currentHaptic?.invoke()
                                        }
                                    } else if (dragOffset < 0f && curIdx > 0) {
                                        val prevH = (heights[itemKey(list[curIdx - 1])] ?: 110) + spacingPx
                                        if (dragOffset < -prevH * 0.5f) {
                                            currentOnMove(curIdx, curIdx - 1)
                                            dragOffset += prevH
                                            currentHaptic?.invoke()
                                        }
                                    }
                                }
                            },
                        )
                    }
                } else Modifier

                Box(
                    Modifier
                        .fillMaxWidth()
                        .zIndex(if (isDragging) 1f else 0f)
                        .onGloballyPositioned { heights[k] = it.size.height }
                        .graphicsLayer {
                            translationY = if (isDragging) dragOffset else 0f
                            scaleX = scale
                            scaleY = scale
                            alpha = if (isDragging) 0.96f else 1f
                        },
                ) {
                    content(index, item, isDragging, handleMod)
                }
            }
        }
    }
}

/** Standard 6-dot drag grip handle used inside [ReorderableColumn] rows. */
@Composable
fun DragHandle(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 0.72f else 0.25f)
    Box(
        modifier.size(width = 32.dp, height = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Ico(Res.drawable.ic_drag_indicator, tint = tint, size = 18.dp)
    }
}

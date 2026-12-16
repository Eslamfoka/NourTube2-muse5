package com.nourtube.app.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt

/**
 * Where a row being dragged should land, given how far it has travelled.
 *
 * Pulled out of [DragReorderList] because a `pointerInput` gesture cannot be driven from a JVM unit
 * test, and this is the part that can actually be wrong. Both callers -- the subscriptions reorder
 * screen and the play queue -- would corrupt a user-visible ordering if this returned an index
 * outside the list, so out-of-range drags **clamp** rather than throw: a gesture that overshoots
 * the end of the list is completely ordinary, not an error.
 *
 * [itemHeightPx] of zero (the first frame of a drag, before the row has been measured) returns
 * [fromIndex] unchanged rather than dividing by zero.
 */
fun targetIndexFor(
    dragOffsetPx: Float,
    itemHeightPx: Float,
    fromIndex: Int,
    itemCount: Int,
): Int {
    if (itemCount <= 0) return 0
    if (itemHeightPx <= 0f) return fromIndex.coerceIn(0, itemCount - 1)
    val rowsMoved = (dragOffsetPx / itemHeightPx).roundToInt()
    return (fromIndex + rowsMoved).coerceIn(0, itemCount - 1)
}

/**
 * A long-press-drag reorderable list.
 *
 * Hand-rolled rather than pulled from a library because the project carries no drag-reorder
 * dependency and two features need one (channel order in v1.11.8's subscriptions feed, and the play
 * queue) -- one small shared component is cheaper than an artifact, and keeps [targetIndexFor]
 * testable.
 *
 * [onMove] is called **once, on drop**, with the original and final indices. It is not called
 * per-frame during the drag: every caller persists the result, and a write per frame would mean
 * dozens of DataStore writes for one gesture.
 *
 * Callers that also want non-gesture reordering (the reorder screen offers up/down buttons, since
 * dragging one row through twenty on a phone is fiddly) call the same `onMove` themselves.
 */
@Composable
fun <T> DragReorderList(
    items: List<T>,
    key: (T) -> Any,
    onMove: (fromIndex: Int, toIndex: Int) -> Unit,
    modifier: Modifier = Modifier,
    itemContent: @Composable (index: Int, item: T, isDragging: Boolean) -> Unit,
) {
    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    var itemHeightPx by remember { mutableFloatStateOf(0f) }
    val haptics = LocalHapticFeedback.current

    LazyColumn(modifier = modifier) {
        itemsIndexed(items, key = { _, item -> key(item) }) { index, item ->
            val isDragging = index == draggingIndex
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onSizeChanged { if (it.height > 0) itemHeightPx = it.height.toFloat() }
                    // The dragged row rides above its neighbours and follows the finger; everything
                    // else stays put, so the list reads as one row being lifted out and dropped back.
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragging) dragOffsetPx else 0f }
                    .alpha(if (isDragging) 0.9f else 1f)
                    .pointerInput(items.size, index) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                draggingIndex = index
                                dragOffsetPx = 0f
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                dragOffsetPx += amount.y
                            },
                            onDragEnd = {
                                val to = targetIndexFor(dragOffsetPx, itemHeightPx, index, items.size)
                                draggingIndex = -1
                                dragOffsetPx = 0f
                                if (to != index) onMove(index, to)
                            },
                            onDragCancel = {
                                draggingIndex = -1
                                dragOffsetPx = 0f
                            },
                        )
                    },
            ) {
                Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Color.Transparent)) {
                    itemContent(index, item, isDragging)
                }
            }
        }
    }
}

package com.nourtube.app.core.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The arithmetic behind drag-to-reorder (v1.11.8), pulled out of the composable so it can be
 * tested at all -- a `Modifier.pointerInput` gesture is not something a JVM unit test can drive.
 *
 * Two callers depend on it: the subscriptions reorder screen and the play queue. Both hand it a
 * raw pixel offset accumulated during a drag and expect a list index back, and both would corrupt
 * the user's ordering if it ever returned an out-of-bounds index -- hence the clamping cases here
 * rather than a `require()` that would crash mid-gesture.
 */
class DragReorderTest {

    private val itemHeight = 100f

    @Test
    fun `no movement keeps the item where it is`() {
        assertEquals(2, targetIndexFor(dragOffsetPx = 0f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `dragging down one full row moves one position later`() {
        assertEquals(3, targetIndexFor(dragOffsetPx = 100f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `dragging up one full row moves one position earlier`() {
        assertEquals(1, targetIndexFor(dragOffsetPx = -100f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `a half-row drag does not move the item yet`() {
        // Rounding, not truncation: the swap happens once the item is more than halfway over its
        // neighbour, which is what makes the gesture feel like the row is snapping into place.
        assertEquals(2, targetIndexFor(dragOffsetPx = 40f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
        assertEquals(3, targetIndexFor(dragOffsetPx = 60f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `dragging far past the bottom clamps to the last index`() {
        assertEquals(4, targetIndexFor(dragOffsetPx = 9_000f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `dragging far past the top clamps to the first index`() {
        assertEquals(0, targetIndexFor(dragOffsetPx = -9_000f, itemHeightPx = itemHeight, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `a zero item height cannot divide by zero`() {
        // Reachable for real: the first frame of a drag can run before the row has been measured.
        assertEquals(2, targetIndexFor(dragOffsetPx = 500f, itemHeightPx = 0f, fromIndex = 2, itemCount = 5))
    }

    @Test
    fun `a single-item list has nowhere to move`() {
        assertEquals(0, targetIndexFor(dragOffsetPx = 500f, itemHeightPx = itemHeight, fromIndex = 0, itemCount = 1))
    }

    @Test
    fun `an empty list is index zero rather than a crash`() {
        assertEquals(0, targetIndexFor(dragOffsetPx = 100f, itemHeightPx = itemHeight, fromIndex = 0, itemCount = 0))
    }
}

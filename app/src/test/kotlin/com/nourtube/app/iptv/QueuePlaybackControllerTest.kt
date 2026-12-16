package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * The peeks exist so the player's prev/next buttons are enabled only when a tap would actually
 * play something. Build-1072 emulator finding: an active-but-exhausted queue left Next ENABLED
 * while the tap silently did nothing (next() returned null behind the queue branch).
 */
class QueuePlaybackControllerTest {

    @org.junit.Before
    fun resetController() {
        // The controller is a process-wide singleton and start() deliberately keeps the user's
        // repeat/shuffle choice, so state leaks in from other test classes. Normalize first.
        QueuePlaybackController.stop()
        while (QueuePlaybackController.repeatMode != RepeatMode.OFF) QueuePlaybackController.cycleRepeat()
        if (QueuePlaybackController.shuffle) QueuePlaybackController.toggleShuffle()
    }

    private fun item(id: String) = IptvQueueItem(kind = "movie", id = id, ext = "mp4", title = id)

    @Before
    fun reset() = QueuePlaybackController.stop()

    @Test
    fun `peekNext is null on an exhausted queue with repeat off`() {
        QueuePlaybackController.start(listOf(item("a"), item("b")), startIndex = 1)
        assertNull(QueuePlaybackController.peekNext())
        assertNull(QueuePlaybackController.next())
    }

    @Test
    fun `peekNext does not advance the cursor`() {
        QueuePlaybackController.start(listOf(item("a"), item("b")), startIndex = 0)
        assertEquals("b", QueuePlaybackController.peekNext()?.id)
        assertEquals("b", QueuePlaybackController.peekNext()?.id)
        assertEquals("b", QueuePlaybackController.next()?.id)
        assertNull(QueuePlaybackController.peekNext())
    }

    @Test
    fun `peekNext wraps when repeating all`() {
        QueuePlaybackController.start(listOf(item("a"), item("b")), startIndex = 1)
        QueuePlaybackController.cycleRepeat() // OFF -> ALL
        assertNotNull(QueuePlaybackController.peekNext())
    }

    @Test
    fun `peekNext returns the current item when repeating one`() {
        QueuePlaybackController.start(listOf(item("a"), item("b")), startIndex = 1)
        QueuePlaybackController.cycleRepeat() // OFF -> ALL
        QueuePlaybackController.cycleRepeat() // ALL -> ONE
        assertEquals("b", QueuePlaybackController.peekNext()?.id)
    }

    @Test
    fun `peekPrevious mirrors previous replaying the first item`() {
        QueuePlaybackController.start(listOf(item("a"), item("b")), startIndex = 0)
        assertEquals("a", QueuePlaybackController.peekPrevious()?.id)
        assertEquals("a", QueuePlaybackController.previous()?.id)
    }

    @Test
    fun `peeks are null when the queue is inactive`() {
        assertNull(QueuePlaybackController.peekNext())
        assertNull(QueuePlaybackController.peekPrevious())
    }
}

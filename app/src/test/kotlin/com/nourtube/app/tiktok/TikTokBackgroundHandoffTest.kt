package com.nourtube.app.tiktok

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Feature 3 (Dec 6 batch): the feed background-audio handoff registry. The lifecycle observer on
 * TikTokScreen reads [TikTokBackgroundHandoff.snapshot] on ON_STOP; these tests pin the register /
 * unregister / snapshot rules the observer relies on.
 */
class TikTokBackgroundHandoffTest {

    @After
    fun tearDown() {
        TikTokBackgroundHandoff.unregister("u1")
        TikTokBackgroundHandoff.unregister("u2")
    }

    @Test
    fun `no active page means no snapshot`() {
        assertNull(TikTokBackgroundHandoff.snapshot())
    }

    @Test
    fun `playing active page hands off url title and position`() {
        TikTokBackgroundHandoff.register("u1", "Clip one", position = { 4200L }, isPlaying = { true })
        val snap = TikTokBackgroundHandoff.snapshot()
        assertEquals("u1", snap?.url)
        assertEquals("Clip one", snap?.title)
        assertEquals(4200L, snap?.positionMs)
    }

    @Test
    fun `user-paused page does not hand off`() {
        TikTokBackgroundHandoff.register("u1", "Clip one", position = { 0L }, isPlaying = { false })
        assertNull(TikTokBackgroundHandoff.snapshot())
    }

    @Test
    fun `swiped-away page cannot clear the new page registration`() {
        TikTokBackgroundHandoff.register("u1", "Old", position = { 0L }, isPlaying = { true })
        TikTokBackgroundHandoff.register("u2", "New", position = { 0L }, isPlaying = { true })
        TikTokBackgroundHandoff.unregister("u1") // the old page disposes AFTER the swipe
        val snap = TikTokBackgroundHandoff.snapshot()
        assertEquals("u2", snap?.url)
        assertEquals("New", snap?.title)
    }

    @Test
    fun `dispose of the active page clears the handoff`() {
        TikTokBackgroundHandoff.register("u1", "Clip one", position = { 0L }, isPlaying = { true })
        TikTokBackgroundHandoff.unregister("u1")
        assertNull(TikTokBackgroundHandoff.snapshot())
    }
}

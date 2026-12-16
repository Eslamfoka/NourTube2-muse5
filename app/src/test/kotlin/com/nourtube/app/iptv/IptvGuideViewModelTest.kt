package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure-helper coverage for the TV Guide grid (orderGuideChannels / guideProgramWindow). */
class IptvGuideViewModelTest {

    private fun channel(id: String) = IptvChannel(streamId = id, name = "ch$id", iconUrl = null, categoryId = null)

    private fun program(id: String, start: Long?, end: Long?) =
        IptvEpgProgram(id = id, title = "t$id", description = "", startUnixSeconds = start, endUnixSeconds = end)

    @Test
    fun `orderGuideChannels puts favourites then history then catalog, deduped`() {
        val favs = listOf(channel("f1"), channel("f2"))
        val history = listOf(channel("h1"), channel("f1"))
        val catalog = listOf(channel("c1"), channel("h1"), channel("f2"), channel("c2"))
        val ordered = orderGuideChannels(favs, history, catalog)
        assertEquals(listOf("f1", "f2", "h1", "c1", "c2"), ordered.map { it.streamId })
    }

    @Test
    fun `guideProgramWindow clamps to the visible window`() {
        // Fully inside.
        assertEquals(1_000L..2_000L, guideProgramWindow(program("a", 1_000, 2_000), 0, 3_000))
        // Overlapping start: clamped to windowStart.
        assertEquals(0L..1_000L, guideProgramWindow(program("b", -500, 1_000), 0, 3_000))
        // Overlapping end: clamped to windowEnd.
        assertEquals(2_000L..3_000L, guideProgramWindow(program("c", 2_000, 9_000), 0, 3_000))
    }

    @Test
    fun `guideProgramWindow drops programs outside the window or without times`() {
        assertNull(guideProgramWindow(program("a", 5_000, 6_000), 0, 3_000))
        assertNull(guideProgramWindow(program("b", -6_000, -5_000), 0, 3_000))
        assertNull(guideProgramWindow(program("c", null, 1_000), 0, 3_000))
        assertNull(guideProgramWindow(program("d", 1_000, null), 0, 3_000))
        assertNull(guideProgramWindow(program("e", 2_000, 1_000), 0, 3_000))
    }
}

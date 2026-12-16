package com.nourtube.app.iptv

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Round 29: finished-key bookkeeping — ≥95% saves and natural playback ends leave a watched mark;
 * a partial re-watch clears it again.
 */
class IptvPositionStoreTest {

    private fun pos(key: String, positionMs: Long, durationMs: Long) = IptvPlaybackPosition(
        key = key,
        kind = key.substringBefore(':'),
        contentId = key.substringAfter(':'),
        title = key,
        posterUrl = null,
        ext = "mp4",
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = 1L,
    )

    @Test
    fun `partial save keeps position and no finished mark`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(pos("series:1", 50_000, 100_000))
        assertEquals(1, store.positions.first().size)
        assertTrue(store.finishedKeys.first().isEmpty())
    }

    @Test
    fun `save at 95 percent drops position and marks finished`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(pos("series:1", 50_000, 100_000))
        store.save(pos("series:1", 96_000, 100_000))
        assertTrue(store.positions.first().isEmpty())
        assertEquals(setOf("series:1"), store.finishedKeys.first())
    }

    @Test
    fun `natural playback end marks finished`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(pos("movie:7", 50_000, 100_000))
        store.remove("movie:7")
        assertTrue(store.positions.first().isEmpty())
        assertEquals(setOf("movie:7"), store.finishedKeys.first())
    }

    @Test
    fun `partial rewatch clears the finished mark`() = runTest {
        val store = InMemoryIptvPositionStore()
        store.save(pos("series:1", 96_000, 100_000))
        store.save(pos("series:1", 10_000, 100_000))
        assertFalse(store.finishedKeys.first().contains("series:1"))
        assertEquals(1, store.positions.first().size)
    }
}

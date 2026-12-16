package com.nourtube.app.library.impl

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The weekly cycle's trimming rule. The count it returns is the load-bearing part: the owner was
 * told watched videos would not be silently deleted, so the caller persists this number and the
 * Watched screen shows it.
 */
class WatchedPruningTest {

    private val entries = (1..10).map { "v$it" }

    @Test
    fun `a list under the limit is untouched`() {
        val result = pruneWatched(entries, limit = 100)

        assertEquals(entries, result.kept)
        assertEquals(0, result.removedCount)
    }

    @Test
    fun `a list exactly at the limit is untouched`() {
        val result = pruneWatched(entries, limit = 10)

        assertEquals(entries, result.kept)
        assertEquals(0, result.removedCount)
    }

    @Test
    fun `an over-long list keeps the newest and reports the rest`() {
        // Entries arrive newest-first, so "keep the first N" keeps the most recent.
        val result = pruneWatched(entries, limit = 4)

        assertEquals(listOf("v1", "v2", "v3", "v4"), result.kept)
        assertEquals(6, result.removedCount)
    }

    @Test
    fun `an empty list prunes to nothing without a negative count`() {
        val result = pruneWatched(emptyList<String>(), limit = 10)

        assertEquals(emptyList<String>(), result.kept)
        assertEquals(0, result.removedCount)
    }

    @Test
    fun `a negative limit keeps nothing rather than throwing`() {
        val result = pruneWatched(entries, limit = -5)

        assertEquals(emptyList<String>(), result.kept)
        assertEquals(10, result.removedCount)
    }

    @Test
    fun `the default limit is the documented 2000`() {
        assertEquals(2000, WATCHED_LIMIT)
    }
}

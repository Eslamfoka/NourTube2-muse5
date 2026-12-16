package com.nourtube.app.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner's correction, in test form: *"Do not mark a long video or movie as watched after only
 * two minutes."* An earlier draft used a flat "60% or 2 minutes, whichever comes first", which
 * marked a two-hour film watched two minutes in. The two-minute shortcut now applies only to
 * videos of ten minutes or less.
 */
class WatchedRuleTest {

    private val second = 1_000L
    private val minute = 60_000L

    @Test
    fun `a 30-second short is watched at 60 percent`() {
        assertTrue(isMeaningfullyWatched(positionMs = 18 * second, durationMs = 30 * second))
        assertFalse(isMeaningfullyWatched(positionMs = 17 * second, durationMs = 30 * second))
    }

    @Test
    fun `a five-minute video is watched at two minutes, well under 60 percent`() {
        assertTrue(isMeaningfullyWatched(positionMs = 2 * minute, durationMs = 5 * minute))
        assertFalse(isMeaningfullyWatched(positionMs = 2 * minute - second, durationMs = 5 * minute))
    }

    @Test
    fun `ten minutes is the boundary and still takes the two-minute shortcut`() {
        assertTrue(isMeaningfullyWatched(positionMs = 2 * minute, durationMs = SHORT_VIDEO_MAX_MS))
    }

    @Test
    fun `just over ten minutes requires 60 percent`() {
        val duration = SHORT_VIDEO_MAX_MS + second
        assertFalse(isMeaningfullyWatched(positionMs = 2 * minute, durationMs = duration))
        assertTrue(isMeaningfullyWatched(positionMs = (duration * 0.6).toLong(), durationMs = duration))
    }

    @Test
    fun `a two-hour film is NOT watched after two minutes`() {
        // The correction this rule exists for.
        val film = 120 * minute

        assertFalse(isMeaningfullyWatched(positionMs = 2 * minute, durationMs = film))
    }

    @Test
    fun `a two-hour film is watched at 60 percent`() {
        val film = 120 * minute

        assertTrue(isMeaningfullyWatched(positionMs = 72 * minute, durationMs = film))
    }

    @Test
    fun `a film watched most of the way through is still not 60 percent short of it`() {
        val film = 120 * minute

        assertFalse(isMeaningfullyWatched(positionMs = 71 * minute, durationMs = film))
    }

    @Test
    fun `opening a video and leaving immediately does not mark it watched`() {
        assertFalse(isMeaningfullyWatched(positionMs = 0L, durationMs = 10 * minute))
    }

    @Test
    fun `an unknown duration is never watched`() {
        // The player reports no duration until it prepares; that cannot be judged either way.
        assertFalse(isMeaningfullyWatched(positionMs = 5 * minute, durationMs = 0L))
        assertFalse(isMeaningfullyWatched(positionMs = 5 * minute, durationMs = -1L))
    }

    @Test
    fun `a negative position is not watched`() {
        assertFalse(isMeaningfullyWatched(positionMs = -1L, durationMs = 10 * minute))
    }

    @Test
    fun `watching a video right to the end is watched`() {
        assertTrue(isMeaningfullyWatched(positionMs = 30 * minute, durationMs = 30 * minute))
    }
}

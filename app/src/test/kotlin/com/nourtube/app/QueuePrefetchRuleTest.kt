package com.nourtube.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner: *"if video finish and the queue next take also time"*. The advance resolves the next
 * video's stream at the moment the current one ends, so the extraction happens in front of the user.
 * These tests pin the rule that moves it earlier — and, just as importantly, the guards that stop it
 * from becoming a request storm.
 */
class QueuePrefetchRuleTest {

    private val tenMinutes = 10 * 60 * 1000L

    private fun rule(
        isPlaying: Boolean = true,
        positionMs: Long = tenMinutes - 10_000L,
        durationMs: Long = tenMinutes,
        currentMediaId: String? = "current",
        lastPrefetchedForId: String? = null,
    ) = shouldPrefetchNext(isPlaying, positionMs, durationMs, currentMediaId, lastPrefetchedForId)

    @Test
    fun `fires inside the lead window`() {
        assertTrue(rule(positionMs = tenMinutes - 10_000L))
    }

    @Test
    fun `does not fire in the middle of a video`() {
        assertFalse(rule(positionMs = tenMinutes / 2))
    }

    @Test
    fun `fires exactly at the lead boundary`() {
        assertTrue(rule(positionMs = tenMinutes - PREFETCH_LEAD_MS))
    }

    @Test
    fun `does not fire one second before the boundary`() {
        assertFalse(rule(positionMs = tenMinutes - PREFETCH_LEAD_MS - 1_000L))
    }

    /**
     * The guard that matters most. A 5s poll across a 45s window would otherwise fire nine times,
     * and nine identical extractions inside a minute is the burst pattern that got the device's IP
     * throttled by YouTube in v1.11.3.
     */
    @Test
    fun `fires at most once per video`() {
        assertFalse(rule(lastPrefetchedForId = "current"))
        assertTrue("a different video must be allowed to prefetch", rule(lastPrefetchedForId = "previous"))
    }

    @Test
    fun `never fires for a live stream or an unknown duration`() {
        assertFalse("live has no end to lead up to", rule(durationMs = 0L))
        assertFalse("duration not yet reported", rule(durationMs = -1L))
    }

    @Test
    fun `does not fire once playback has already passed the end`() {
        // The advance is already running by then; prefetching would race the request it replaces.
        assertFalse(rule(positionMs = tenMinutes, durationMs = tenMinutes))
        assertFalse(rule(positionMs = tenMinutes + 5_000L, durationMs = tenMinutes))
    }

    @Test
    fun `does not fire while paused or stopped`() {
        assertFalse(rule(isPlaying = false))
    }

    @Test
    fun `does not fire when nothing is loaded`() {
        assertFalse(rule(currentMediaId = null))
    }

    /**
     * A video shorter than the lead window is entirely inside it, so it prefetches from the start.
     * That is correct — there is no later moment to wait for — and it still only happens once.
     */
    @Test
    fun `a video shorter than the lead window prefetches immediately`() {
        assertTrue(rule(positionMs = 0L, durationMs = 20_000L))
    }

    /** The lead must stay inside StreamInfoCache's TTL or the entry expires before it is used. */
    @Test
    fun `the lead fits inside the stream cache TTL`() {
        assertTrue("prefetching earlier than the 120s TTL would waste the request", PREFETCH_LEAD_MS < 120_000L)
    }
}

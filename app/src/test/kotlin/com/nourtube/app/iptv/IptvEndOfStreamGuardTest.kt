package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The invariant these tests exist to protect: **libVLC's `EndReached` is not proof that the content
 * finished**, so an interruption must never be reported as a completed film — and must never cost
 * the viewer their saved position.
 *
 * The owner's report that produced this: an IPTV movie stopped mid-scene with
 * `Finished playing "التحويلة".` on screen, at a different point on each replay (which rules out a
 * truncated file on the provider's server and pins it to the connection dropping).
 */
class IptvEndOfStreamGuardTest {

    private val twoHours = 2 * 60 * 60 * 1000L

    @Test
    fun `a movie cut off mid-way is interrupted, not finished`() {
        assertEquals(
            IptvEndOfStream.Interrupted,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = 40 * 60 * 1000L,
                durationMs = twoHours,
            ),
        )
    }

    @Test
    fun `a movie played to the end is completed`() {
        assertEquals(
            IptvEndOfStream.Completed,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = twoHours,
                durationMs = twoHours,
            ),
        )
    }

    @Test
    fun `stopping just inside the tolerance still counts as completed`() {
        // Containers routinely report a length a few seconds off from the last decodable frame, so
        // an exact position == duration match would misread real endings as interruptions.
        assertEquals(
            IptvEndOfStream.Completed,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = twoHours - 5_000L,
                durationMs = twoHours,
            ),
        )
    }

    @Test
    fun `stopping just outside the tolerance is interrupted`() {
        assertEquals(
            IptvEndOfStream.Interrupted,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = twoHours - (END_OF_STREAM_TOLERANCE_MS + 1_000L),
                durationMs = twoHours,
            ),
        )
    }

    @Test
    fun `a live channel dropping is neither finished nor resumable`() {
        // Live has no end to reach and no position to resume to: it stays the existing Error+Retry.
        assertEquals(
            IptvEndOfStream.LiveDropped,
            iptvEndOfStreamOutcome(
                isLiveChannel = true,
                isSeekable = false,
                positionMs = 0L,
                durationMs = 0L,
            ),
        )
    }

    @Test
    fun `unknown duration is treated as interrupted rather than finished`() {
        // The asymmetry this encodes: calling a real ending "interrupted" costs one tap on Back,
        // while calling an interruption "finished" DELETES the viewer's place in a two-hour film.
        // With no duration there is no way to tell, so it errs toward the recoverable mistake.
        assertEquals(
            IptvEndOfStream.Interrupted,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = 40 * 60 * 1000L,
                durationMs = 0L,
            ),
        )
    }

    @Test
    fun `a stream that never produced a position is interrupted`() {
        assertEquals(
            IptvEndOfStream.Interrupted,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = 0L,
                durationMs = 0L,
            ),
        )
    }

    @Test
    fun `non-seekable catch-up ending is completed`() {
        // Catch-up windows are seekable-kind but carry no saved position (see
        // IptvPlayerViewModel.hasPosition), so there is nothing to protect and nothing to resume to.
        assertEquals(
            IptvEndOfStream.Completed,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = false,
                positionMs = 0L,
                durationMs = 0L,
            ),
        )
    }

    @Test
    fun `only a completed outcome may clear the saved position`() {
        // The load-bearing invariant, asserted directly rather than left implicit in the caller:
        // clearing Continue Watching is what made the bug destructive rather than merely wrong.
        IptvEndOfStream.entries.forEach { outcome ->
            assertEquals(
                "clearsSavedPosition must be true for Completed only, was wrong for $outcome",
                outcome == IptvEndOfStream.Completed,
                outcome.clearsSavedPosition,
            )
        }
    }

    @Test
    fun `a position past the reported duration is completed`() {
        assertEquals(
            IptvEndOfStream.Completed,
            iptvEndOfStreamOutcome(
                isLiveChannel = false,
                isSeekable = true,
                positionMs = twoHours + 3_000L,
                durationMs = twoHours,
            ),
        )
    }
}

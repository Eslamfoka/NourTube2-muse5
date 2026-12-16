package com.nourtube.app.player

import androidx.media3.common.util.UnstableApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Muse 5, team "solution 4": the load-retry cap counts consecutive failures with no data
 * arriving, across loads — not Media3's per-segment/per-loadable error count.
 */
@OptIn(UnstableApi::class)
class PlaybackLoadPolicyTest {

    @Test
    fun `three consecutive failures with no data exhaust the cap`() {
        val gate = ConsecutiveNoDataFailureGate()
        assertTrue("first failure may retry", gate.onLoadFailure(bytesDelivered = 0, nowMs = 0))
        assertTrue("second failure may retry", gate.onLoadFailure(bytesDelivered = 0, nowMs = 20_000))
        assertFalse(
            "third consecutive no-data failure must surface, not retry silently",
            gate.onLoadFailure(bytesDelivered = 0, nowMs = 40_000),
        )
    }

    @Test
    fun `any delivered data resets the streak so a slow moving connection is never cut`() {
        val gate = ConsecutiveNoDataFailureGate()
        assertTrue(gate.onLoadFailure(bytesDelivered = 0, nowMs = 0))
        assertTrue(gate.onLoadFailure(bytesDelivered = 0, nowMs = 20_000))
        // Bytes arrived between failures: this failure starts a fresh streak.
        assertTrue(gate.onLoadFailure(bytesDelivered = 512_000, nowMs = 40_000))
        assertTrue(gate.onLoadFailure(bytesDelivered = 512_000, nowMs = 60_000))
        assertFalse(gate.onLoadFailure(bytesDelivered = 512_000, nowMs = 80_000))
    }

    @Test
    fun `a failure long after the previous one starts a fresh streak`() {
        val gate = ConsecutiveNoDataFailureGate()
        assertTrue(gate.onLoadFailure(bytesDelivered = 0, nowMs = 0))
        assertTrue(gate.onLoadFailure(bytesDelivered = 0, nowMs = 20_000))
        assertFalse(gate.onLoadFailure(bytesDelivered = 0, nowMs = 40_000))
        // Minutes later (a different video): the spent cap must not be inherited.
        assertTrue(
            gate.onLoadFailure(bytesDelivered = 0, nowMs = 40_000 + NO_DATA_STREAK_RESET_MS + 1),
        )
    }

    @Test
    fun `progress tracker only counts delivered bytes`() {
        val tracker = LoadProgressTracker()
        tracker.onBytes(100)
        tracker.onBytes(0)
        tracker.onBytes(-1) // end of input
        tracker.onBytes(50)
        assertEquals(150L, tracker.snapshot())
    }

    @Test
    fun `player network timeouts are explicit and based on absence of progress`() {
        // Connect and no-progress read timeouts exist and stay conservative: a slow VPN connect
        // or a slow-but-moving stream must not be cut, a silent one must fail in bounded time.
        assertTrue(MediaHttpFactory.CONNECT_TIMEOUT_MS in 10_000..30_000)
        assertTrue(MediaHttpFactory.READ_TIMEOUT_MS in 10_000..30_000)
    }
}

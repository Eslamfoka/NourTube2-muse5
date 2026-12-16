package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.NetworkFailureKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the owner report "video stuck on the loading spinner" on the Muse 5
 * build: a hanging primary fetch ends as TIMED_OUT / CONNECTION_LOST, and those kinds were
 * missing from [shouldTryYtDlpFallback], so the yt-dlp fallback never ran on a stall.
 */
class YtDlpFallbackTest {

    @Test
    fun `a stalled primary fetch falls back to yt-dlp`() {
        assertTrue(shouldTryYtDlpFallback(NetworkFailureKind.TIMED_OUT))
        assertTrue(shouldTryYtDlpFallback(NetworkFailureKind.CONNECTION_LOST))
    }

    @Test
    fun `refusals still fall back`() {
        assertTrue(shouldTryYtDlpFallback(NetworkFailureKind.VPN_IP_REJECTED))
        assertTrue(shouldTryYtDlpFallback(NetworkFailureKind.RATE_LIMITED))
        assertTrue(shouldTryYtDlpFallback(NetworkFailureKind.EXTRACTION_FAILED))
    }

    @Test
    fun `genuinely unavailable content does not wait through the fallback`() {
        assertFalse(shouldTryYtDlpFallback(NetworkFailureKind.CONTENT_UNAVAILABLE))
    }
}

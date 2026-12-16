package com.nourtube.app.player

import androidx.media3.common.PlaybackException
import com.nourtube.app.core.common.NetworkFailureKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * Regression tests for the playback half of the VPN investigation.
 *
 * Until v1.15.0 `onPlayerError` was not implemented anywhere in the app, so every failure that
 * happened after a successful extraction was silent. The specific one that matters here: YouTube
 * signs `googlevideo` URLs against the requesting exit address, so a stream resolved before a VPN
 * came up answers **403** when the player fetches it afterwards. Extraction succeeds, playback
 * fails, and nothing was reported.
 *
 * These exercise the pure core. The adapter that feeds it cannot run in a plain JVM test —
 * `PlaybackException`'s constructor reads `SystemClock.elapsedRealtime()` and
 * `InvalidResponseCodeException` needs a `DataSpec`/`Uri` — which is exactly why the decisions live
 * in a function taking three plain values instead.
 */
class PlaybackFailureClassificationTest {

    /** The headline case: a signed URL fetched from a different exit address. */
    @Test
    fun `a 403 on the media fetch is a rejected stream URL, not a broken video`() {
        assertEquals(
            NetworkFailureKind.STREAM_URL_REJECTED,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                cause = IOException("Response code: 403"),
                responseCode = 403,
            ),
        )
    }

    @Test
    fun `a 429 on the media fetch is rate limiting`() {
        assertEquals(
            NetworkFailureKind.RATE_LIMITED,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                cause = IOException("Response code: 429"),
                responseCode = 429,
            ),
        )
    }

    /**
     * The response code must win over Media3's coarse error code. Both 403 and 404 arrive as
     * `ERROR_CODE_IO_BAD_HTTP_STATUS`, but they mean different things to the user: one is a link
     * that can be re-resolved, the other is content that is gone.
     */
    @Test
    fun `the response code is preferred over the coarse Media3 error code`() {
        assertEquals(
            NetworkFailureKind.CONTENT_UNAVAILABLE,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                cause = IOException("Response code: 404"),
                responseCode = 404,
            ),
        )
    }

    /**
     * A transport failure must beat the coarse error code too. Media3 reports a DNS failure as
     * `ERROR_CODE_IO_NETWORK_CONNECTION_FAILED`, which would otherwise read as "couldn't reach the
     * server" — true but useless, when the actual advice is about the VPN's DNS.
     */
    @Test
    fun `a DNS failure under the player is reported as DNS, not as a generic connection failure`() {
        assertEquals(
            NetworkFailureKind.DNS_UNRESOLVED,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                cause = IOException("open failed", UnknownHostException("rr1---sn-15po.googlevideo.com")),
                responseCode = null,
            ),
        )
    }

    /** Media3 wraps: the timeout is two levels down, and must still be found. */
    @Test
    fun `a timeout wrapped by Media3 is still a timeout`() {
        assertEquals(
            NetworkFailureKind.TIMED_OUT,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                cause = IOException("data source", SocketTimeoutException("read timed out")),
                responseCode = null,
            ),
        )
    }

    /** With no usable cause at all, Media3's own code is the fallback rather than "unknown". */
    @Test
    fun `Media3 error codes are the fallback when no cause survives`() {
        assertEquals(
            NetworkFailureKind.TIMED_OUT,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                cause = null,
                responseCode = null,
            ),
        )
    }

    @Test
    fun `a malformed container is an extraction failure, not a network one`() {
        assertEquals(
            NetworkFailureKind.EXTRACTION_FAILED,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                cause = null,
                responseCode = null,
            ),
        )
    }

    /** A success code is not a failure, so it must not short-circuit the real classification. */
    @Test
    fun `a 2xx response code does not mask the real cause`() {
        assertEquals(
            NetworkFailureKind.TIMED_OUT,
            classifyPlaybackFailure(
                errorCode = PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                cause = SocketTimeoutException("timed out mid-body"),
                responseCode = 200,
            ),
        )
    }

    /**
     * Only a dead link is worth re-resolving. Re-running extraction for a timeout or a private
     * video would just repeat the same failure after another wait. CONTENT_UNAVAILABLE qualifies
     * here only because this is the *playback* stage — extraction already succeeded, so a 404/410
     * or file-not-found is the CDN refusing a stale link. (A genuinely removed video fails at
     * extraction, before playback, and never consults this function.)
     */
    @Test
    fun `only a dead stream link is worth re-resolving`() {
        assertTrue(isWorthReresolving(NetworkFailureKind.STREAM_URL_REJECTED))
        assertTrue(isWorthReresolving(NetworkFailureKind.CONTENT_UNAVAILABLE))
        listOf(
            NetworkFailureKind.VPN_IP_REJECTED,
            NetworkFailureKind.RATE_LIMITED,
            NetworkFailureKind.DNS_UNRESOLVED,
            NetworkFailureKind.TIMED_OUT,
            NetworkFailureKind.TLS_FAILED,
            NetworkFailureKind.NO_ROUTE,
            NetworkFailureKind.EXTRACTION_FAILED,
            NetworkFailureKind.CONNECTION_LOST,
            NetworkFailureKind.UNKNOWN,
        ).forEach { assertFalse(it.name, isWorthReresolving(it)) }
    }

    /** Muse 5 solution 4: the final error screen names its raw code, HTTP status included. */
    @Test
    fun `error code formatting carries the HTTP status when there is one`() {
        assertEquals(
            "ERROR_CODE_IO_BAD_HTTP_STATUS (HTTP 403)",
            formatPlaybackErrorCode("ERROR_CODE_IO_BAD_HTTP_STATUS", 403),
        )
        assertEquals(
            "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
            formatPlaybackErrorCode("ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT", null),
        )
        assertEquals("HTTP 503", formatPlaybackErrorCode(null, 503))
        assertEquals(null, formatPlaybackErrorCode(null, null))
        assertEquals(null, formatPlaybackErrorCode("", null))
    }

    /**
     * Muse 5 solution 4: with the no-data retry cap, timeouts/drops surface as player errors —
     * they must run the forced fallback recovery, while DNS/TLS/rate-limit verdicts (which the
     * fallback would hit identically) report immediately with their code.
     */
    @Test
    fun `network playback failures run fallback recovery, verdicts do not`() {
        listOf(
            NetworkFailureKind.STREAM_URL_REJECTED,
            NetworkFailureKind.CONTENT_UNAVAILABLE,
            NetworkFailureKind.TIMED_OUT,
            NetworkFailureKind.CONNECTION_LOST,
            NetworkFailureKind.NO_ROUTE,
            NetworkFailureKind.UNKNOWN,
        ).forEach { assertTrue(it.name, isWorthFallbackRecovery(it)) }
        listOf(
            NetworkFailureKind.VPN_IP_REJECTED,
            NetworkFailureKind.RATE_LIMITED,
            NetworkFailureKind.DNS_UNRESOLVED,
            NetworkFailureKind.TLS_FAILED,
            NetworkFailureKind.EXTRACTION_FAILED,
        ).forEach { assertFalse(it.name, isWorthFallbackRecovery(it)) }
    }
}

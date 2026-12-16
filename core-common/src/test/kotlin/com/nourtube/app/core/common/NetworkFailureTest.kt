package com.nourtube.app.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

/**
 * The regression suite for the 2026-08-21 report: **"with a device-level VPN on, YouTube videos
 * won't play"**.
 *
 * The measured cause was not a broken connection. YouTube answered `HTTP 200` with
 * `playabilityStatus.status = LOGIN_REQUIRED`, `reason = "Sign in to confirm that you're not a
 * bot"`, because the VPN's exit address (`178.105.208.231`, Hetzner, Germany) is a datacenter
 * range. The app then printed *"YouTube didn't answer with the details this time. Tap to try
 * again."* — advice that cannot work, for a video that is perfectly fine.
 *
 * These tests pin the distinctions that failure taught us: a rejected exit address, a VPN whose
 * DNS can't resolve, a tunnel too slow to finish a request, and a genuinely unavailable video must
 * never collapse into one another.
 */
class NetworkFailureTest {

    // ---- transport classification, through wrappers ----

    @Test
    fun `unknown host is a DNS failure`() {
        assertEquals(NetworkFailureKind.DNS_UNRESOLVED, classifyTransportFailure(UnknownHostException("www.youtube.com")))
    }

    @Test
    fun `socket timeout is a timeout, not a DNS failure`() {
        assertEquals(NetworkFailureKind.TIMED_OUT, classifyTransportFailure(SocketTimeoutException("timeout")))
    }

    @Test
    fun `tls handshake failure is its own kind`() {
        assertEquals(NetworkFailureKind.TLS_FAILED, classifyTransportFailure(SSLHandshakeException("bad cert")))
    }

    @Test
    fun `connect and no-route failures are a routing failure`() {
        assertEquals(NetworkFailureKind.NO_ROUTE, classifyTransportFailure(ConnectException("ECONNREFUSED")))
        assertEquals(NetworkFailureKind.NO_ROUTE, classifyTransportFailure(NoRouteToHostException("ENETUNREACH")))
    }

    /**
     * The one that matters in practice: OkHttp, NewPipeExtractor and Media3 all *wrap*. A
     * `SocketTimeoutException` arrives buried two or three levels down, and a classifier that only
     * looks at the outermost throwable reports every one of them as a plain IO error.
     */
    @Test
    fun `the cause chain is searched, not just the top throwable`() {
        val wrapped = IllegalStateException("player failed", IOException("stream", UnknownHostException("youtube.com")))
        assertEquals(NetworkFailureKind.DNS_UNRESOLVED, classifyTransportFailure(wrapped))
    }

    @Test
    fun `a self-referencing cause chain terminates`() {
        val a = IOException("a")
        val b = IOException("b", a)
        // Deliberately cyclic; classification must not hang.
        assertEquals(NetworkFailureKind.CONNECTION_LOST, classifyTransportFailure(b))
    }

    @Test
    fun `a plain IOException is a named network failure, not an unknown one`() {
        // CONNECTION_LOST, not UNKNOWN: this one may honestly say "check your connection".
        assertEquals(NetworkFailureKind.CONNECTION_LOST, classifyTransportFailure(IOException("broken pipe")))
    }

    @Test
    fun `a non-transport error is not classified at all`() {
        assertNull(classifyTransportFailure(IllegalArgumentException("bad id")))
    }

    // ---- HTTP status classification ----

    @Test
    fun `403 on an already-resolved media URL is a rejected stream URL`() {
        assertEquals(NetworkFailureKind.STREAM_URL_REJECTED, classifyHttpStatus(403))
    }

    @Test
    fun `429 is rate limiting`() {
        assertEquals(NetworkFailureKind.RATE_LIMITED, classifyHttpStatus(429))
    }

    @Test
    fun `success codes are not failures`() {
        assertNull(classifyHttpStatus(200))
        assertNull(classifyHttpStatus(206))
    }

    // ---- the messages ----

    /**
     * The exact requirement from the report: a rejected VPN exit must say so, and must tell the
     * person the two things that actually work — a different server, or no VPN.
     */
    @Test
    fun `a rejected exit address names the VPN and offers both real remedies`() {
        val message = networkFailureMessage(NetworkFailureKind.VPN_IP_REJECTED, vpnActive = true)
        assertTrue(message, message.contains("VPN server", ignoreCase = true))
        assertTrue(message, message.contains("rejected", ignoreCase = true))
        assertTrue(message, message.contains("YouTube"))
        assertTrue(message, message.contains("location", ignoreCase = true))
        assertTrue(message, message.contains("turn off", ignoreCase = true))
    }

    /**
     * The same YouTube verdict can land with no VPN running (a shared carrier NAT, a flagged
     * range). Blaming a VPN that isn't on would send the owner hunting for a setting that doesn't
     * apply, so the no-VPN wording must not mention one.
     */
    @Test
    fun `the same rejection without a VPN never blames a VPN`() {
        val message = networkFailureMessage(NetworkFailureKind.VPN_IP_REJECTED, vpnActive = false)
        assertFalse(message, message.contains("VPN"))
        assertTrue(message, message.isNotBlank())
    }

    @Test
    fun `a DNS failure under VPN points at the VPN's DNS, not at the video`() {
        val message = networkFailureMessage(NetworkFailureKind.DNS_UNRESOLVED, vpnActive = true)
        assertTrue(message, message.contains("DNS", ignoreCase = true))
        assertTrue(message, message.contains("VPN"))
    }

    @Test
    fun `a DNS failure without a VPN still says DNS`() {
        val message = networkFailureMessage(NetworkFailureKind.DNS_UNRESOLVED, vpnActive = false)
        assertTrue(message, message.contains("DNS", ignoreCase = true))
        assertFalse(message, message.contains("VPN"))
    }

    /** The service name is interpolated so IPTV can reuse every one of these without rewording. */
    @Test
    fun `the service name is interpolated`() {
        val message = networkFailureMessage(NetworkFailureKind.VPN_IP_REJECTED, vpnActive = true, service = "your IPTV portal")
        assertTrue(message, message.contains("your IPTV portal"))
        assertFalse(message, message.contains("YouTube"))
    }

    /**
     * The whole point of the change. Before it, four different causes produced one sentence, and
     * the owner could not tell a blocked VPN from a dead connection from a removed video.
     */
    @Test
    fun `every kind produces a distinct, non-empty message`() {
        for (vpn in listOf(true, false)) {
            val messages = NetworkFailureKind.entries.map { networkFailureMessage(it, vpn) }
            messages.forEach { assertTrue("blank message with vpnActive=$vpn", it.isNotBlank()) }
            assertEquals(
                "messages must not collapse into one another (vpnActive=$vpn)",
                NetworkFailureKind.entries.size,
                messages.toSet().size,
            )
        }
    }

    /**
     * Turning the VPN on must change the advice for the network-shaped kinds — that difference is
     * the feature. It must *not* change the advice for a private video, which has nothing to do
     * with routing.
     */
    @Test
    fun `VPN state changes network advice but not content advice`() {
        for (kind in listOf(
            NetworkFailureKind.VPN_IP_REJECTED,
            NetworkFailureKind.DNS_UNRESOLVED,
            NetworkFailureKind.TIMED_OUT,
            NetworkFailureKind.TLS_FAILED,
            NetworkFailureKind.NO_ROUTE,
            NetworkFailureKind.RATE_LIMITED,
            NetworkFailureKind.CONNECTION_LOST,
        )) {
            assertNotEquals(
                "$kind should read differently with a VPN up",
                networkFailureMessage(kind, vpnActive = true),
                networkFailureMessage(kind, vpnActive = false),
            )
        }
        assertEquals(
            networkFailureMessage(NetworkFailureKind.CONTENT_UNAVAILABLE, vpnActive = true),
            networkFailureMessage(NetworkFailureKind.CONTENT_UNAVAILABLE, vpnActive = false),
        )
    }

    /**
     * `PlayerScreen` prints a fixed "This video can't be played" above the reason. For a rejected
     * VPN exit that heading is simply false — the video is fine — so the headline has to move with
     * the kind. The report asked for this explicitly: *do not turn every VPN-related error into
     * "This video can't be played"*.
     */
    @Test
    fun `the headline stops blaming the video for network failures`() {
        for (kind in listOf(
            NetworkFailureKind.VPN_IP_REJECTED,
            NetworkFailureKind.DNS_UNRESOLVED,
            NetworkFailureKind.TIMED_OUT,
            NetworkFailureKind.TLS_FAILED,
            NetworkFailureKind.NO_ROUTE,
            NetworkFailureKind.RATE_LIMITED,
            NetworkFailureKind.CONNECTION_LOST,
        )) {
            assertNotEquals(
                "$kind must not be headlined as a broken video",
                "This video can't be played",
                networkFailureHeadline(kind),
            )
        }
        assertEquals("This video can't be played", networkFailureHeadline(NetworkFailureKind.CONTENT_UNAVAILABLE))
    }

    @Test
    fun `every headline is non-blank`() {
        NetworkFailureKind.entries.forEach { assertTrue(it.name, networkFailureHeadline(it).isNotBlank()) }
    }
}

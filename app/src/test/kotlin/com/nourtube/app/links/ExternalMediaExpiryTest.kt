package com.nourtube.app.links

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.11.9: knowing when a saved Facebook/Instagram media URL has gone stale.
 *
 * These URLs are signed and last a few hours, so a link saved yesterday holds a URL the CDN now
 * rejects. Detecting that is what lets the app re-resolve from the stable page URL instead of
 * reporting a failure the user can do nothing about.
 */
class ExternalMediaExpiryTest {

    /** 2026-08-13T12:00:00Z, so the fixtures below read as real times rather than magic numbers. */
    private val now = 1_776_081_600_000L
    private val hour = 60L * 60L * 1000L

    private fun fbUrl(expirySeconds: Long) =
        "https://video-fra3-1.xx.fbcdn.net/o1/v/t2/f2/m412/AQO.mp4" +
            "?_nc_cat=101&_nc_sid=8bf8fe&oh=00_AfABC&oe=${expirySeconds.toString(16)}"

    // --- reading the expiry ------------------------------------------------------------------

    /** Meta encodes `oe` as lowercase HEX epoch seconds -- decimal parsing would read it wrong. */
    @Test
    fun `oe is read as hex epoch seconds`() {
        val expiry = now + 3 * hour
        assertEquals(expiry / 1000L * 1000L, externalMediaExpiryMillis(fbUrl(expiry / 1000L)))
    }

    @Test
    fun `nc_exp is read as decimal epoch millis`() {
        val expiry = now + 2 * hour
        assertEquals(expiry, externalMediaExpiryMillis("https://cdn.example/v.mp4?_nc_exp=$expiry"))
    }

    /**
     * "No expiry" must stay distinct from "expired". Every TikTok link, direct media URL and local
     * file falls here, and all of them must keep playing with no request.
     */
    @Test
    fun `a url with no expiry parameter has no expiry`() {
        listOf(
            "https://www.tiktok.com/@a/video/123",
            "https://cdn.example/video.mp4",
            "https://cdn.example/video.mp4?token=abc",
            "content://media/external/video/media/42",
            "",
        ).forEach { assertNull(it, externalMediaExpiryMillis(it)) }
    }

    /**
     * `oe` is hex, so short unrelated values parse into numbers. Requiring the result to land in
     * this century stops a stray parameter being read as "expired in 1970", which would force a
     * needless re-resolve on every single open.
     */
    @Test
    fun `an implausible epoch is ignored rather than treated as expired`() {
        assertNull(externalMediaExpiryMillis("https://cdn.example/v.mp4?oe=ab"))
        assertNull(externalMediaExpiryMillis("https://cdn.example/v.mp4?oe=zzzz"))
        assertFalse(isExternalMediaExpired("https://cdn.example/v.mp4?oe=ab", now))
    }

    // --- the decision ------------------------------------------------------------------------

    @Test
    fun `a url that expired an hour ago is expired`() {
        assertTrue(isExternalMediaExpired(fbUrl((now - hour) / 1000L), now))
    }

    @Test
    fun `a url valid for another three hours is not expired`() {
        assertFalse(isExternalMediaExpired(fbUrl((now + 3 * hour) / 1000L), now))
    }

    /** Expiring within the minute counts as expired -- better one request than a failed open. */
    @Test
    fun `a url expiring within the skew window is treated as expired`() {
        assertTrue(isExternalMediaExpired(fbUrl((now + 30_000L) / 1000L), now))
    }

    /** The conservative default: an undateable URL plays as-is, exactly as before this existed. */
    @Test
    fun `a url with no expiry is never considered expired`() {
        assertFalse(isExternalMediaExpired("https://cdn.example/video.mp4", now))
        assertFalse(isExternalMediaExpired("content://media/external/video/media/42", now))
    }

    @Test
    fun `an instagram cdn url is handled the same way`() {
        val url = "https://scontent-lhr8-1.cdninstagram.com/o1/v/t16/f1/m86/reel.mp4" +
            "?efg=abc&_nc_ht=scontent&oh=00_Af9&oe=${((now - 2 * hour) / 1000L).toString(16)}"
        assertTrue(isExternalMediaExpired(url, now))
    }
}

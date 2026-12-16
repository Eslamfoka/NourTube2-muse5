package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Pins [liveHlsFallbackUrl]: the one-shot retry the fullscreen live player attempts when a `.ts`
 * endpoint fails (owner report: "Couldn't play ART+TARAB+USA"). Only `.ts` URLs have a fallback;
 * anything else must return null so the error surfaces immediately.
 */
class LiveHlsFallbackTest {

    @Test
    fun `ts live url maps to its m3u8 variant`() {
        assertEquals(
            "http://portal.example:8080/live/user/pass/12345.m3u8",
            liveHlsFallbackUrl("http://portal.example:8080/live/user/pass/12345.ts"),
        )
    }

    @Test
    fun `non-ts urls have no fallback`() {
        assertNull(liveHlsFallbackUrl("http://portal.example:8080/live/user/pass/12345.m3u8"))
        assertNull(liveHlsFallbackUrl("http://portal.example:8080/movie/user/pass/987.mkv"))
    }
}

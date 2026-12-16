package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the fullscreen live-TV bug.
 *
 * The owner reported: a channel plays in the Live screen's mini preview, tapping fullscreen spins
 * forever on a black screen, and going back plays fine again. The cause was `:http-reconnect` and
 * `:http-continuous` — added in v1.11.6 for **VOD** — being applied to live channels as well.
 *
 * These pin both halves down: live must not get them, and VOD must keep them, because removing them
 * from VOD would re-break the film-ends-mid-scene report that put them there.
 */
class IptvMediaOptionsTest {

    @Test
    fun `a live channel does not get the VOD reconnect options`() {
        val options = iptvMediaOptions(isLiveChannel = true)

        // THE bug. A live .ts stream has no end and no range support; asking libVLC to resume it
        // means the initial open never completes, which is the endless spinner.
        assertFalse(options.toString(), HTTP_RECONNECT_OPTION in options)
        assertFalse(options.toString(), HTTP_CONTINUOUS_OPTION in options)
    }

    @Test
    fun `VOD still gets the reconnect options that fixed films ending mid-scene`() {
        val options = iptvMediaOptions(isLiveChannel = false)

        assertTrue(options.toString(), HTTP_RECONNECT_OPTION in options)
        assertTrue(options.toString(), HTTP_CONTINUOUS_OPTION in options)
    }

    @Test
    fun `both kinds keep the options every player has always needed`() {
        listOf(true, false).forEach { isLive ->
            val options = iptvMediaOptions(isLiveChannel = isLive)

            // The mini preview and Multi-Screen cells open live streams with exactly these two and
            // work, so dropping either would break the players that were never broken.
            assertTrue("isLive=$isLive -> $options", NETWORK_CACHING_OPTION in options)
            assertTrue("isLive=$isLive -> $options", HTTP_USER_AGENT_OPTION in options)
        }
    }

    @Test
    fun `live options are exactly what the working players already use`() {
        // Pinned as an exact list, not a subset: an option added here for live in some future round
        // is precisely how this bug happened the first time.
        assertEquals(
            listOf(NETWORK_CACHING_OPTION, HTTP_USER_AGENT_OPTION),
            iptvMediaOptions(isLiveChannel = true),
        )
    }

    @Test
    fun `VOD options are the live options plus the two reconnect ones`() {
        assertEquals(
            iptvMediaOptions(isLiveChannel = true) + listOf(HTTP_RECONNECT_OPTION, HTTP_CONTINUOUS_OPTION),
            iptvMediaOptions(isLiveChannel = false),
        )
    }

    @Test
    fun `no option is repeated`() {
        listOf(true, false).forEach { isLive ->
            val options = iptvMediaOptions(isLiveChannel = isLive)
            assertEquals("isLive=$isLive -> $options", options.size, options.toSet().size)
        }
    }

    @Test
    fun `a remote URL passes through playableMrl unchanged`() {
        assertEquals("http://portal.example/movie/1.mp4", playableMrl("http://portal.example/movie/1.mp4"))
        assertEquals("https://portal.example/live/1.m3u8", playableMrl("https://portal.example/live/1.m3u8"))
    }

    @Test
    fun `a bare file path becomes a file URL libVLC accepts`() {
        // Emulator logcat, Dec 4 2026: input_item_SetURI rejected the raw sample path
        // ('file path instead of URL') and the VOD open failed outright.
        assertEquals(
            "file:///data/user/0/app/files/sample/sample.mp4",
            playableMrl("/data/user/0/app/files/sample/sample.mp4"),
        )
    }

    @Test
    fun `an existing file URL is left alone`() {
        assertEquals("file:///data/a.mp4", playableMrl("file:///data/a.mp4"))
    }

    @Test
    fun `every option is a libVLC media option, colon-prefixed`() {
        listOf(true, false).forEach { isLive ->
            iptvMediaOptions(isLiveChannel = isLive).forEach { option ->
                // libVLC silently ignores a media option missing its leading colon, so a typo here
                // would disable the setting with nothing to show for it.
                assertTrue("isLive=$isLive -> $option", option.startsWith(":"))
            }
        }
    }
}

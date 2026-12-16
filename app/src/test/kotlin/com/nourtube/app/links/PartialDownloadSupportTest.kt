package com.nourtube.app.links

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The owner asked for partial download "when technically supported" and for the app to clearly
 * explain when it is not. These pin both halves -- including that every refusal carries a reason
 * someone would actually understand.
 */
class PartialDownloadSupportTest {

    private fun reasonOf(support: PartialSupport): String =
        (support as PartialSupport.Unsupported).reason

    @Test
    fun `a progressive mp4 can be trimmed`() {
        assertTrue(partialDownloadSupport("video/mp4", "https://cdn.example/a.mp4") is PartialSupport.Supported)
    }

    @Test
    fun `webm and mkv can be trimmed`() {
        assertTrue(partialDownloadSupport(null, "https://cdn.example/a.webm") is PartialSupport.Supported)
        assertTrue(partialDownloadSupport(null, "https://cdn.example/a.mkv") is PartialSupport.Supported)
    }

    @Test
    fun `an HLS playlist cannot be trimmed and says why`() {
        val support = partialDownloadSupport(null, "https://cdn.example/stream.m3u8")

        assertTrue(support is PartialSupport.Unsupported)
        assertTrue(reasonOf(support).contains("pieces"))
        // The refusal must still point at what DOES work, or it reads as a dead end.
        assertTrue(reasonOf(support).contains("whole"))
    }

    @Test
    fun `an HLS mime type is caught even when the url looks like a file`() {
        val support = partialDownloadSupport("application/vnd.apple.mpegurl", "https://cdn.example/a")

        assertTrue(support is PartialSupport.Unsupported)
    }

    @Test
    fun `a DASH manifest cannot be trimmed`() {
        assertTrue(partialDownloadSupport(null, "https://cdn.example/a.mpd") is PartialSupport.Unsupported)
    }

    @Test
    fun `an unknown format declines rather than guessing`() {
        // Guessing and handing back a wrong-length clip is worse than saying no.
        val support = partialDownloadSupport(null, "https://cdn.example/whatever")

        assertTrue(support is PartialSupport.Unsupported)
        assertTrue(reasonOf(support).contains("whole"))
    }

    @Test
    fun `a signed CDN url with query parameters is still recognised by its path`() {
        val url = "https://cdn.example/media/clip.mp4?sig=abc123&expires=999"

        assertTrue(partialDownloadSupport(null, url) is PartialSupport.Supported)
    }

    @Test
    fun `a malformed url does not throw`() {
        assertTrue(partialDownloadSupport(null, "not a url") is PartialSupport.Unsupported)
    }
}

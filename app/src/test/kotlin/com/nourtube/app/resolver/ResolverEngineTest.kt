package com.nourtube.app.resolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResolverEngineTest {

    private val src = "https://www.facebook.com/reel/123456789"

    @Test
    fun `tunnel status yields the direct url`() {
        val v = parseCobaltResponse(
            """{"status":"tunnel","url":"https://inst.example/tunnel?id=abc","filename":"my song.mp4"}""",
            src,
        )
        assertEquals("https://inst.example/tunnel?id=abc", v?.playUrl)
        assertEquals("my song", v?.description) // filename minus extension
        assertEquals(src, v?.sourceUrl)
    }

    @Test
    fun `redirect status yields the direct url`() {
        val v = parseCobaltResponse("""{"status":"redirect","url":"https://cdn.fb/v.mp4"}""", src)
        assertEquals("https://cdn.fb/v.mp4", v?.playUrl)
    }

    @Test
    fun `picker prefers the first video item over photos`() {
        val v = parseCobaltResponse(
            """{"status":"picker","picker":[
                {"type":"photo","url":"https://x/p.jpg"},
                {"type":"video","url":"https://x/v.mp4"}
            ]}""",
            src,
        )
        assertEquals("https://x/v.mp4", v?.playUrl)
    }

    @Test
    fun `local-processing takes the first tunnel source`() {
        val v = parseCobaltResponse(
            """{"status":"local-processing","tunnel":["https://x/v.mp4","https://x/a.m4a"],"output":{"filename":"clip.mp4"}}""",
            src,
        )
        assertEquals("https://x/v.mp4", v?.playUrl)
        assertEquals("clip", v?.description)
    }

    @Test
    fun `error status resolves to null`() {
        assertNull(parseCobaltResponse("""{"status":"error","error":{"code":"error.api.link.invalid"}}""", src))
    }

    @Test
    fun `picker with only photos resolves to null (no video to play)`() {
        assertNull(
            parseCobaltResponse(
                """{"status":"picker","picker":[
                    {"type":"photo","url":"https://x/1.jpg"},
                    {"type":"photo","url":"https://x/2.jpg"}
                ]}""",
                src,
            ),
        )
    }

    @Test
    fun `picker with a mix returns the video, not the leading photo`() {
        val v = parseCobaltResponse(
            """{"status":"picker","picker":[
                {"type":"photo","url":"https://x/1.jpg"},
                {"type":"video","url":"https://x/v.mp4"}
            ]}""",
            src,
        )
        assertEquals("https://x/v.mp4", v?.playUrl)
    }

    @Test
    fun `a redirect straight to an image file resolves to null`() {
        assertNull(parseCobaltResponse("""{"status":"redirect","url":"https://cdn/photo.jpg?token=1"}""", src))
    }

    @Test
    fun `non-http media url is rejected`() {
        assertNull(parseCobaltResponse("""{"status":"tunnel","url":"blob:https://x/abc"}""", src))
    }

    @Test
    fun `garbage response resolves to null`() {
        assertNull(parseCobaltResponse("not json", src))
    }

    @Test
    fun `parseInstances keeps only http urls and strips trailing slashes`() {
        val parsed = ResolverSettingsStore.parseInstances(
            "https://a.example/\n  http://b.example , not-a-url  https://c.example",
        )
        assertEquals(listOf("https://a.example", "http://b.example", "https://c.example"), parsed)
    }

    @Test
    fun `isDirectMediaUrl detects media files but not site pages`() {
        assertTrue(ResolverEngine.isDirectMediaUrl("https://cdn.x/video.mp4?token=1"))
        assertTrue(ResolverEngine.isDirectMediaUrl("https://cdn.x/stream.m3u8"))
        assertEquals(false, ResolverEngine.isDirectMediaUrl("https://facebook.com/reel/123"))
    }
}

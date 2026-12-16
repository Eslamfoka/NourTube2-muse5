package com.nourtube.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaUrlDetectionTest {

    @Test
    fun `matches direct video files and hls`() {
        assertTrue(isLikelyVideoMediaUrl("https://cdn.example.com/clip.mp4"))
        assertTrue(isLikelyVideoMediaUrl("https://cdn.example.com/master.m3u8?token=x"))
        assertTrue(isLikelyVideoMediaUrl("https://cdn.example.com/movie.webm"))
    }

    @Test
    fun `matches tiktok cdn media patterns`() {
        assertTrue(isLikelyVideoMediaUrl("https://v16.tiktokcdn.com/video/abc123?mime_type=video_mp4"))
        assertTrue(isLikelyVideoMediaUrl("https://v19.tiktokcdn-us.com/video/tos/useast/xyz"))
    }

    @Test
    fun `excludes images, thumbnails and scripts`() {
        assertFalse(isLikelyVideoMediaUrl("https://cdn.example.com/poster.jpg"))
        assertFalse(isLikelyVideoMediaUrl("https://cdn.example.com/thumb.webp?mime_type=video_mp4"))
        assertFalse(isLikelyVideoMediaUrl("https://cdn.example.com/app.js"))
        assertFalse(isLikelyVideoMediaUrl("https://cdn.example.com/style.css"))
    }

    @Test
    fun `excludes non-http and unrelated urls`() {
        assertFalse(isLikelyVideoMediaUrl("blob:https://tiktok.com/abcd"))
        assertFalse(isLikelyVideoMediaUrl("https://tiktok.com/@user/video/123"))
        assertFalse(isLikelyVideoMediaUrl(""))
    }
}

package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YoutubeUrlParsingTest {

    @Test
    fun `extracts id from canonical watch url`() {
        assertEquals("dQw4w9WgXcQ", videoIdFromYoutubeUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
    }

    @Test
    fun `extracts id from watch url with other query params surrounding v`() {
        assertEquals(
            "dQw4w9WgXcQ",
            videoIdFromYoutubeUrl("https://www.youtube.com/watch?list=PL123&v=dQw4w9WgXcQ&index=2"),
        )
    }

    @Test
    fun `extracts id from youtu-be short link`() {
        assertEquals("dQw4w9WgXcQ", videoIdFromYoutubeUrl("https://youtu.be/dQw4w9WgXcQ"))
    }

    @Test
    fun `extracts id from youtu-be short link with trailing query params`() {
        assertEquals("dQw4w9WgXcQ", videoIdFromYoutubeUrl("https://youtu.be/dQw4w9WgXcQ?t=30"))
    }

    @Test
    fun `returns null for a malformed url`() {
        assertNull(videoIdFromYoutubeUrl("not a url"))
    }

    @Test
    fun `returns null when the v parameter is missing`() {
        assertNull(videoIdFromYoutubeUrl("https://www.youtube.com/watch?list=PL123"))
    }

    @Test
    fun `returns null when the v parameter is present but empty`() {
        assertNull(videoIdFromYoutubeUrl("https://www.youtube.com/watch?v="))
    }

    @Test
    fun `returns null for a completely unrelated url`() {
        assertNull(videoIdFromYoutubeUrl("https://example.com/"))
    }
}

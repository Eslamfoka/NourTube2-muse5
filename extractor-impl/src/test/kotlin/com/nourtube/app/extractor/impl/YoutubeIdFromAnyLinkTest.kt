package com.nourtube.app.extractor.impl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YoutubeIdFromAnyLinkTest {
    @Test
    fun `all common YouTube link shapes give the id`() {
        assertEquals("aqz-KE-bpKQ", youtubeIdFromAnyLink("https://www.youtube.com/watch?v=aqz-KE-bpKQ"))
        assertEquals("aqz-KE-bpKQ", youtubeIdFromAnyLink("https://m.youtube.com/watch?v=aqz-KE-bpKQ&t=10"))
        assertEquals("aqz-KE-bpKQ", youtubeIdFromAnyLink("https://youtu.be/aqz-KE-bpKQ?si=abc"))
        assertEquals("abcDEF12345", youtubeIdFromAnyLink("https://youtube.com/shorts/abcDEF12345?feature=share"))
        assertEquals("abcDEF12345", youtubeIdFromAnyLink("https://www.youtube.com/live/abcDEF12345"))
    }

    @Test
    fun `other sites are not YouTube even with a v parameter`() {
        assertNull(youtubeIdFromAnyLink("https://www.facebook.com/watch?v=123456789"))
        assertNull(youtubeIdFromAnyLink("https://evil-youtube.com.example/watch?v=aqz-KE-bpKQ"))
        assertNull(youtubeIdFromAnyLink("not a link"))
    }
}

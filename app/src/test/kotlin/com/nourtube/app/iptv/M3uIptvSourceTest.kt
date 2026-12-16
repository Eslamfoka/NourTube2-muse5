package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uIptvSourceTest {

    @Test
    fun `liveStreamUrl passes the channel's streamId through unchanged (it IS the url)`() {
        val source = M3uIptvSource("http://x/playlist.m3u", M3uApi())
        val channel = IptvChannel("http://example.com/live/cnn.ts", "CNN", null, "News")
        assertEquals("http://example.com/live/cnn.ts", source.liveStreamUrl(channel))
    }
}

package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class XtreamIptvSourceTest {

    @Test
    fun `liveStreamUrl builds the ts url for the channel`() {
        val creds = IptvCredentials("http://host:8080", "user", "pass")
        val source = XtreamIptvSource(creds, XtreamApi())
        val channel = IptvChannel(streamId = "42", name = "CNN", iconUrl = null, categoryId = "1")
        assertEquals("http://host:8080/live/user/pass/42.ts", source.liveStreamUrl(channel))
    }
}

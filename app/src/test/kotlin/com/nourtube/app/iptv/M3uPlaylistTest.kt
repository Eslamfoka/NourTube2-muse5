package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uPlaylistTest {

    @Test
    fun `parses a simple extended M3U playlist`() {
        val text = """
            #EXTM3U
            #EXTINF:-1 tvg-id="cnn.us" tvg-logo="http://x/cnn.png" group-title="News",CNN
            http://example.com/live/cnn/index.m3u8
            #EXTINF:-1 tvg-logo="http://x/bbc.png" group-title="News",BBC News
            http://example.com/live/bbc.ts
        """.trimIndent()

        assertEquals(
            listOf(
                IptvChannel("http://example.com/live/cnn/index.m3u8", "CNN", "http://x/cnn.png", "News"),
                IptvChannel("http://example.com/live/bbc.ts", "BBC News", "http://x/bbc.png", "News"),
            ),
            parseM3uPlaylist(text),
        )
    }

    @Test
    fun `entries with no group-title get a null categoryId`() {
        val text = """
            #EXTM3U
            #EXTINF:-1,No Group Channel
            http://x/nogroup.ts
        """.trimIndent()

        assertEquals(
            listOf(IptvChannel("http://x/nogroup.ts", "No Group Channel", null, null)),
            parseM3uPlaylist(text),
        )
    }

    @Test
    fun `a url line with no preceding EXTINF still becomes a channel, named after its url`() {
        val text = "#EXTM3U\nhttp://x/orphan.ts"
        assertEquals(listOf(IptvChannel("http://x/orphan.ts", "http://x/orphan.ts", null, null)), parseM3uPlaylist(text))
    }

    @Test
    fun `tolerates blank lines, CRLF endings, and non-EXTINF comment directives`() {
        val text = "#EXTM3U\r\n\r\n#EXTVLCOPT:network-caching=1000\r\n#EXTINF:-1,X\r\nhttp://x/x.ts\r\n"
        assertEquals(listOf(IptvChannel("http://x/x.ts", "X", null, null)), parseM3uPlaylist(text))
    }

    @Test
    fun `non-M3U text returns an empty list rather than misparsing every line as a channel`() {
        assertEquals(emptyList<IptvChannel>(), parseM3uPlaylist("just some random text\nwith multiple lines"))
        assertEquals(emptyList<IptvChannel>(), parseM3uPlaylist(""))
    }

    @Test
    fun `m3uCategories derives distinct sorted categories from group-title values, ignoring nulls`() {
        val channels = listOf(
            IptvChannel("u1", "A", null, "News"),
            IptvChannel("u2", "B", null, "Sports"),
            IptvChannel("u3", "C", null, "News"),
            IptvChannel("u4", "D", null, null),
        )
        assertEquals(listOf(IptvCategory("News", "News"), IptvCategory("Sports", "Sports")), m3uCategories(channels))
    }
}

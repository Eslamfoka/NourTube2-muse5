package com.nourtube.app.nourtv

import com.nourtube.app.iptv.IptvChannel
import com.nourtube.app.iptv.IptvCredentials
import com.nourtube.app.iptv.decodeDirectStreamId
import com.nourtube.app.iptv.encodeDirectStreamId
import com.nourtube.app.iptv.xtreamM3uUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NourTvTest {

    private fun channel(url: String) = IptvChannel(
        streamId = url,
        name = "Channel $url",
        iconUrl = "https://logo/$url.png",
        categoryId = "News",
    )

    @Test
    fun `direct stream id round-trips a real HLS URL`() {
        val url = "https://example.com/live/stream_1.m3u8?token=a%20b&x=1"
        val encoded = encodeDirectStreamId(url)
        // Nav-path safe: no slashes, colons, question marks or percent signs survive encoding.
        assertTrue(encoded.matches(Regex("[A-Za-z0-9_-]+")))
        assertEquals(url, decodeDirectStreamId(encoded))
    }

    @Test
    fun `decoding garbage returns null instead of crashing`() {
        assertNull(decodeDirectStreamId("!!not-base64!!"))
    }

    @Test
    fun `store codec round-trips channels`() {
        val channels = listOf(channel("https://a.m3u8"), channel("https://b.m3u8"))
        val decoded = parseNourTvChannels(encodeNourTvChannels(channels))
        assertEquals(channels, decoded)
    }

    @Test
    fun `store codec survives corrupt json`() {
        assertTrue(parseNourTvChannels("<html>oops</html>").isEmpty())
    }

    @Test
    fun `sections carry unique ids and reachable urls`() {
        assertEquals(NOUR_TV_SECTIONS.size, NOUR_TV_SECTIONS.map { it.id }.toSet().size)
        NOUR_TV_SECTIONS.forEach { section ->
            assertTrue(section.playlistUrl.startsWith("https://iptv-org.github.io/iptv/"))
            assertTrue(section.playlistUrl.endsWith(".m3u"))
        }
    }

    @Test
    fun `custom section id is stable and derived from the url`() {
        val url = "http://example.com/list.m3u"
        assertEquals(customSectionId(url), customSectionId(url))
        assertTrue(customSectionId(url).startsWith("custom_"))
    }

    @Test
    fun `custom sections codec round-trips`() {
        val sections = listOf(
            NourTvSection(customSectionId("http://a/x.m3u"), "My Sports", "http://a/x.m3u"),
            NourTvSection(customSectionId("http://b/y.m3u"), "My News", "http://b/y.m3u"),
        )
        assertEquals(sections, parseCustomSections(encodeCustomSections(sections)))
    }

    @Test
    fun `custom sections codec survives corrupt json`() {
        assertTrue(parseCustomSections("nonsense").isEmpty())
    }

    @Test
    fun `parses TheSportsDB match events`() {
        val json = """
            {"events":[
              {"idEvent":"1","strHomeTeam":"Spain","strAwayTeam":"Argentina",
               "strLeague":"World Cup","strTime":"20:00:00","strTVStation":"beIN SPORTS 1",
               "strHomeTeamBadge":"https://b/es.png","strAwayTeamBadge":"https://b/ar.png"}
            ]}
        """.trimIndent()
        val events = parseSportsDbEvents(json)
        assertEquals(1, events.size)
        val e = events.single()
        assertEquals("Spain", e.homeTeam)
        assertEquals("Argentina", e.awayTeam)
        assertEquals("World Cup", e.league)
        assertEquals("20:00", e.timeLabel)
        assertEquals("beIN SPORTS 1", e.broadcaster)
    }

    @Test
    fun `sports events with no games that day parse to empty`() {
        assertTrue(parseSportsDbEvents("""{"events":null}""").isEmpty())
        assertTrue(parseSportsDbEvents("""{"events":[]}""").isEmpty())
    }

    @Test
    fun `sports events skip rows missing team names`() {
        val json = """{"events":[{"idEvent":"9","strHomeTeam":"","strAwayTeam":"X"}]}"""
        assertTrue(parseSportsDbEvents(json).isEmpty())
    }

    @Test
    fun `subscription M3U url is the standard xtream get_php export`() {
        val creds = IptvCredentials("http://nv2egy.com", "ui1535300", "pa ss/1")
        val url = xtreamM3uUrl(creds)
        assertTrue(url.startsWith("http://nv2egy.com/get.php?"))
        assertTrue(url.contains("username=ui1535300"))
        assertTrue(url.contains("type=m3u_plus"))
        assertTrue(url.contains("output=ts"))
        // Special characters in the password are URL-encoded (space -> %20, slash -> %2F).
        assertTrue(url.contains("password=pa%20ss%2F1"))
    }
}

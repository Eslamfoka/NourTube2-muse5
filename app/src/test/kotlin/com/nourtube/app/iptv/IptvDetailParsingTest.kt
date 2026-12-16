package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvDetailParsingTest {

    @Test
    fun `series info parses the root info object into details`() {
        val json = """
            {
              "info": {"name":"The Visit","plot":"A thriller.","cast":"Actor A, Actor B","director":"Dir C",
                       "genre":"Thriller","releaseDate":"2023-05-01","rating_5based":"4.5"},
              "seasons": [{"season_number":"1","name":"Season 1","episode_count":"8"}],
              "episodes": {"1":[{"id":"917338","episode_num":1,"title":"E1","container_extension":"m3u8",
                                 "info":{"duration_secs":2880,"movie_image":"http://x/e1.jpg"}}]}
            }
        """.trimIndent()
        val info = parseXtreamSeriesInfo(json)
        assertEquals(
            IptvContentDetails(
                plot = "A thriller.",
                cast = "Actor A, Actor B",
                director = "Dir C",
                genre = "Thriller",
                releaseDate = "2023-05-01",
                rating5 = 4.5f,
            ),
            info.details,
        )
        val episode = info.episodesBySeason.getValue("1").single()
        assertEquals(2880, episode.durationSecs)
        assertEquals("http://x/e1.jpg", episode.imageUrl)
    }

    @Test
    fun `series info without an info object still parses with null details`() {
        val json = """{"seasons":[],"episodes":{"1":[{"id":"5","episode_num":2,"title":"E2","container_extension":"mp4"}]}}"""
        val info = parseXtreamSeriesInfo(json)
        assertNull(info.details)
        val episode = info.episodesBySeason.getValue("1").single()
        assertEquals(0, episode.durationSecs)
        assertNull(episode.imageUrl)
    }

    @Test
    fun `vod info parses defensively`() {
        val json = """{"info":{"plot":"P","cast":"C","director":"D","genre":"G","releasedate":"2024-01-01","rating_5based":3}}"""
        val details = parseXtreamVodInfo(json)
        assertEquals("P", details?.plot)
        assertEquals("C", details?.cast)
        assertEquals("2024-01-01", details?.releaseDate)
        assertEquals(3f, details?.rating5)

        assertNull(parseXtreamVodInfo("not json"))
        assertNull(parseXtreamVodInfo("""{"movie_data":{}}"""))
    }

    @Test
    fun `vod info reads releaseDate under either key spelling`() {
        assertEquals("2020", parseXtreamVodInfo("""{"info":{"releaseDate":"2020"}}""")?.releaseDate)
        assertEquals("2021", parseXtreamVodInfo("""{"info":{"releasedate":"2021"}}""")?.releaseDate)
    }

    @Test
    fun `formatDurationShort formats minutes and hours`() {
        assertEquals("48m", formatDurationShort(2880))
        assertEquals("1h 30m", formatDurationShort(5400))
        assertEquals("2h", formatDurationShort(7200))
        assertEquals("", formatDurationShort(0))
        assertEquals("", formatDurationShort(-5))
    }

    @Test
    fun `xtreamApiUrl appends vod_id`() {
        val creds = IptvCredentials("http://host", "u", "p")
        val url = xtreamApiUrl(creds, action = "get_vod_info", vodId = "42")
        assertTrue(url.contains("action=get_vod_info"))
        assertTrue(url.contains("&vod_id=42"))
    }
}

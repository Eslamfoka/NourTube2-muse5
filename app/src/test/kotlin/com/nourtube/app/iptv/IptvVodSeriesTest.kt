package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Test

class IptvVodSeriesTest {

    private val creds = IptvCredentials("http://host:8080", "user", "pass")

    @Test
    fun `parses vod streams`() {
        val json = """
            [{"num":1,"name":"The Odyssey","stream_type":"movie","stream_id":535660,"stream_icon":"http://x/p.jpg","rating":"0","added":"1784236685","is_adult":"0","category_id":"1015","container_extension":"m3u8"}]
        """.trimIndent()
        assertEquals(
            listOf(
                IptvMovie(
                    streamId = "535660",
                    name = "The Odyssey",
                    iconUrl = "http://x/p.jpg",
                    categoryId = "1015",
                    containerExtension = "m3u8",
                    addedUnixSeconds = 1784236685L,
                ),
            ),
            parseXtreamVodStreams(json),
        )
    }

    @Test
    fun `vod streams flag is_adult movies`() {
        val json = """[{"stream_id":7,"name":"R-rated","category_id":"1015","is_adult":"1","container_extension":"mp4"}]"""
        assertEquals(
            listOf(IptvMovie("7", "R-rated", null, "1015", "mp4", isAdult = true)),
            parseXtreamVodStreams(json),
        )
    }

    @Test
    fun `vod streams default is_adult to false when the field is absent`() {
        val json = """[{"stream_id":8,"name":"No flag","category_id":"1015","container_extension":"mp4"}]"""
        assertEquals(
            listOf(IptvMovie("8", "No flag", null, "1015", "mp4", isAdult = false)),
            parseXtreamVodStreams(json),
        )
    }

    @Test
    fun `vod streams drops entries with no stream id`() {
        val json = """[{"name":"noid","category_id":"1015"}]"""
        assertEquals(emptyList<IptvMovie>(), parseXtreamVodStreams(json))
    }

    @Test
    fun `vod streams fall back to mp4 and a default name`() {
        val json = """[{"stream_id":42,"category_id":"1015","container_extension":""}]"""
        assertEquals(
            listOf(IptvMovie("42", "Movie 42", null, "1015", "mp4")),
            parseXtreamVodStreams(json),
        )
    }

    @Test
    fun `parses series`() {
        val json = """
            [{"num":1,"name":"Slow Horses","series_id":373992,"cover":"http://x/c.jpg","plot":"a plot","category_id":"1903","category_ids":[1903]}]
        """.trimIndent()
        assertEquals(
            listOf(
                IptvSeries(
                    seriesId = "373992",
                    name = "Slow Horses",
                    coverUrl = "http://x/c.jpg",
                    plot = "a plot",
                    categoryId = "1903",
                ),
            ),
            parseXtreamSeries(json),
        )
    }

    @Test
    fun `series drops entries with no series id`() {
        val json = """[{"name":"noid","category_id":"1903"}]"""
        assertEquals(emptyList<IptvSeries>(), parseXtreamSeries(json))
    }

    @Test
    fun `parses series info seasons and episodes keyed by season`() {
        val json = """
            {"seasons":[{"air_date":"","episode_count":6,"id":"1","name":"Season 1","season_number":"1"}],
             "episodes":{"1":[{"id":"917338","episode_num":1,"container_extension":"m3u8","title":"Slow Horses S01E01","season":1,"info":{"duration_secs":3231}}]}}
        """.trimIndent()
        val info = parseXtreamSeriesInfo(json)
        assertEquals(listOf(IptvSeason("1", "Season 1", 6)), info.seasons)
        assertEquals(
            mapOf("1" to listOf(IptvEpisode("917338", 1, "Slow Horses S01E01", "1", "m3u8", durationSecs = 3231))),
            info.episodesBySeason,
        )
    }

    @Test
    fun `series info episode falls back to mp4 extension and a default title`() {
        val json = """
            {"seasons":[],"episodes":{"2":[{"id":"9","episode_num":3,"container_extension":"","season":2}]}}
        """.trimIndent()
        val info = parseXtreamSeriesInfo(json)
        assertEquals(
            mapOf("2" to listOf(IptvEpisode("9", 3, "Episode 3", "2", "mp4"))),
            info.episodesBySeason,
        )
    }

    @Test
    fun `series info returns empty on parse failure`() {
        val info = parseXtreamSeriesInfo("not json")
        assertEquals(emptyList<IptvSeason>(), info.seasons)
        assertEquals(emptyMap<String, List<IptvEpisode>>(), info.episodesBySeason)
    }

    @Test
    fun `movie url appends stream id and extension under the movie path`() {
        assertEquals(
            "http://host:8080/movie/user/pass/535660.m3u8",
            xtreamMovieUrl(creds, "535660", "m3u8"),
        )
    }

    @Test
    fun `series episode url appends episode id and extension under the series path`() {
        assertEquals(
            "http://host:8080/series/user/pass/917338.m3u8",
            xtreamSeriesEpisodeUrl(creds, "917338", "m3u8"),
        )
    }
}

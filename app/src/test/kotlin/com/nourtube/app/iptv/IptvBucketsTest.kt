package com.nourtube.app.iptv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvBucketsTest {

    private fun channel(id: String, categoryId: String? = null) = IptvChannel(id, "Ch $id", null, categoryId)
    private fun movie(id: String, categoryId: String? = null, adult: Boolean = false, added: Long = 0) =
        IptvMovie(id, "Movie $id", null, categoryId, "mp4", isAdult = adult, addedUnixSeconds = added)
    private fun series(id: String, categoryId: String? = null, release: String? = null) =
        IptvSeries(id, "Series $id", null, null, categoryId, releaseDate = release)

    private val liveCatalog = LiveCatalog(
        categories = listOf(IptvCategory("c1", "News"), IptvCategory("c2", "Sports")),
        channels = listOf(channel("1", "c1"), channel("2", "c1"), channel("3", "c2")),
    )

    @Test
    fun `live sidebar rows have screenshot order and counts`() {
        val rows = liveSidebarRows(liveCatalog, favorites = listOf(channel("2")), history = listOf(channel("1"), channel("3")))
        assertEquals(
            listOf(SPECIAL_ALL to 3, SPECIAL_FAVOURITES to 1, SPECIAL_HISTORY to 2, "c1" to 2, "c2" to 1),
            rows.map { it.id to it.count },
        )
        assertEquals("ALL", rows[0].name)
        assertEquals("FAVOURITES", rows[1].name)
        assertEquals("CHANNELS HISTORY", rows[2].name)
        assertEquals("News", rows[3].name)
    }

    @Test
    fun `channelsForRow filters by special row and category`() {
        val favorites = listOf(channel("2"))
        val history = listOf(channel("3"), channel("1"))
        assertEquals(3, channelsForRow(SPECIAL_ALL, liveCatalog, favorites, history).size)
        assertEquals(listOf("2"), channelsForRow(SPECIAL_FAVOURITES, liveCatalog, favorites, history).map { it.streamId })
        assertEquals(listOf("3", "1"), channelsForRow(SPECIAL_HISTORY, liveCatalog, favorites, history).map { it.streamId })
        assertEquals(listOf("3"), channelsForRow("c2", liveCatalog, favorites, history).map { it.streamId })
    }

    @Test
    fun `movie rows respect hideAdult in every count`() {
        val catalog = MovieCatalog(
            categories = listOf(IptvCategory("c1", "Action")),
            movies = listOf(movie("1", "c1"), movie("2", "c1", adult = true), movie("3", null, added = 5)),
        )
        val rowsHidden = movieSidebarRows(catalog, favoriteMovieIds = setOf("1", "2"), continueIds = listOf("2"), hideAdult = true)
        val byId = rowsHidden.associateBy { it.id }
        assertEquals(2, byId.getValue(SPECIAL_ALL).count)          // adult "2" hidden
        assertEquals(1, byId.getValue(SPECIAL_FAVOURITES).count)   // only "1" visible
        assertEquals(0, byId.getValue(SPECIAL_CONTINUE).count)     // "2" hidden
        assertEquals(1, byId.getValue("c1").count)

        val rowsShown = movieSidebarRows(catalog, setOf("1", "2"), listOf("2"), hideAdult = false)
        assertEquals(3, rowsShown.first { it.id == SPECIAL_ALL }.count)
        assertEquals("CONTINUE WATCHING", rowsShown.first { it.id == SPECIAL_CONTINUE }.name)
        assertEquals("RECENTLY ADDED", rowsShown.first { it.id == SPECIAL_RECENT }.name)
    }

    @Test
    fun `moviesForRow returns continue in saved order and recent sorted by added desc`() {
        val catalog = MovieCatalog(
            categories = emptyList(),
            movies = listOf(movie("1", added = 10), movie("2", added = 30), movie("3", added = 20)),
        )
        assertEquals(
            listOf("3", "1"),
            moviesForRow(SPECIAL_CONTINUE, catalog, emptySet(), continueIds = listOf("3", "1", "missing"), hideAdult = false)
                .map { it.streamId },
        )
        assertEquals(
            listOf("2", "3", "1"),
            moviesForRow(SPECIAL_RECENT, catalog, emptySet(), emptyList(), hideAdult = false).map { it.streamId },
        )
    }

    @Test
    fun `recentlyAddedMovies caps at 100`() {
        val many = (1..150).map { movie(it.toString(), added = it.toLong()) }
        val recent = recentlyAddedMovies(many)
        assertEquals(100, recent.size)
        assertEquals("150", recent.first().streamId)
    }

    @Test
    fun `series rows and recent-by-release-year`() {
        val catalog = SeriesCatalog(
            categories = listOf(IptvCategory("c1", "Drama")),
            series = listOf(series("a", "c1", "2020-01-01"), series("b", null, "2024"), series("c", null, null)),
        )
        val rows = seriesSidebarRows(catalog, favoriteSeriesIds = setOf("a"), continueIds = listOf("b"))
        val byId = rows.associateBy { it.id }
        assertEquals(3, byId.getValue(SPECIAL_ALL).count)
        assertEquals(1, byId.getValue(SPECIAL_FAVOURITES).count)
        assertEquals(1, byId.getValue(SPECIAL_CONTINUE).count)
        assertEquals(1, byId.getValue("c1").count)

        val recent = seriesForRow(SPECIAL_RECENT, catalog, emptySet(), emptyList())
        assertEquals(listOf("b", "a", "c"), recent.map { it.seriesId })
    }

    @Test
    fun `filterByQuery is case-insensitive and blank is a no-op`() {
        val items = listOf("Al Jazeera", "BBC News", "beIN Sports")
        assertEquals(listOf("BBC News"), filterByQuery(items, "bbc") { it })
        assertEquals(listOf("Al Jazeera", "BBC News", "beIN Sports"), filterByQuery(items, "  ") { it })
        assertEquals(listOf("Al Jazeera"), filterByQuery(items, "JAZ") { it })
        assertTrue(filterByQuery(items, "zzz") { it }.isEmpty())
    }

    @Test
    fun `formatAgo renders the home-card freshness label`() {
        val now = 10_000_000_000L
        assertEquals("never", formatAgo(null, now))
        assertEquals("just now", formatAgo(now - 30_000, now))
        assertEquals("5 min ago", formatAgo(now - 5 * 60_000, now))
        assertEquals("3 h ago", formatAgo(now - 3 * 3_600_000, now))
        assertEquals("1 day ago", formatAgo(now - 25 * 3_600_000, now))
        assertEquals("2 days ago", formatAgo(now - 49 * 3_600_000, now))
    }

    @Test
    fun `formatMs renders seek-bar time labels`() {
        assertEquals("00:00", formatMs(0))
        assertEquals("00:05", formatMs(5_000))
        assertEquals("47:55", formatMs(47 * 60_000L + 55_000))
        assertEquals("1:02:03", formatMs(3_600_000L + 2 * 60_000 + 3_000))
        assertEquals("00:00", formatMs(-999))
    }

    @Test
    fun `parseXtreamVodStreams reads the added timestamp`() {
        val json = """[{"stream_id":7,"name":"M","added":"1752700000","container_extension":"mp4"}]"""
        assertEquals(1752700000L, parseXtreamVodStreams(json).single().addedUnixSeconds)
    }

    @Test
    fun `parseXtreamSeries reads releaseDate`() {
        val json = """[{"series_id":9,"name":"S","releaseDate":"2023-05-01"}]"""
        assertEquals("2023-05-01", parseXtreamSeries(json).single().releaseDate)
    }
}

package com.nourtube.app.iptv

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IptvCatalogRepositoryTest {

    private class FakeStore(initial: IptvCredentials? = IptvCredentials("http://x", "u", "p")) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class CountingSource(
        var failLive: Boolean = false,
        val channels: List<IptvChannel> = listOf(IptvChannel("1", "One", null, "c1")),
    ) : IptvSource {
        var liveCalls = 0
        var movieCalls = 0
        var seriesCalls = 0
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = listOf(IptvCategory("c1", "News"))
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
            liveCalls++
            if (failLive) throw RuntimeException("portal down")
            return channels
        }
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> { movieCalls++; return emptyList() }
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> { seriesCalls++; return emptyList() }
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = "http://x/movie/u/p/${movie.streamId}.mp4"
        override fun episodeUrl(episode: IptvEpisode) = "http://x/series/u/p/${episode.id}.mp4"
    }

    private class FakeFactory(val source: CountingSource) : IptvSourceFactory {
        override fun create(credentials: IptvCredentials): IptvSource = source
    }

    @Test
    fun `second call serves the cache without refetching`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        repo.liveCatalog()
        repo.liveCatalog()
        assertEquals(1, source.liveCalls)
    }

    @Test
    fun `force refresh refetches`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        repo.liveCatalog()
        repo.liveCatalog(force = true)
        assertEquals(2, source.liveCalls)
    }

    @Test
    fun `failed forced refresh returns the stale cache`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        val first = repo.liveCatalog()
        source.failLive = true
        val second = repo.liveCatalog(force = true)
        assertEquals(first, second)
    }

    @Test
    fun `failed first load throws`() = runTest {
        val source = CountingSource(failLive = true)
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        val result = runCatching { repo.liveCatalog() }
        assertTrue(result.isFailure)
    }

    @Test
    fun `invalidateAll clears so the next call refetches`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        repo.liveCatalog()
        repo.invalidateAll()
        repo.liveCatalog()
        assertEquals(2, source.liveCalls)
        assertTrue(repo.lastUpdated.value.isEmpty() || repo.lastUpdated.value.containsKey(IptvSection.Live))
    }

    @Test
    fun `successful load records lastUpdated for the section`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        assertTrue(repo.lastUpdated.value.isEmpty())
        repo.liveCatalog()
        assertTrue(repo.lastUpdated.value.containsKey(IptvSection.Live))
    }

    @Test
    fun `movie and series catalogs cache independently`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore())
        repo.movieCatalog()
        repo.movieCatalog()
        repo.seriesCatalog()
        assertEquals(1, source.movieCalls)
        assertEquals(1, source.seriesCalls)
        assertEquals(0, source.liveCalls)
    }

    @Test
    fun `no credentials throws`() = runTest {
        val source = CountingSource()
        val repo = IptvCatalogRepository(FakeFactory(source), FakeStore(initial = null))
        assertTrue(runCatching { repo.liveCatalog() }.isFailure)
    }
}

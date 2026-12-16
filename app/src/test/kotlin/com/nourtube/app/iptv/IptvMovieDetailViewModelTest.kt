package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvMovieDetailViewModelTest {

    private class FakeStore : IptvCredentialStore {
        val state = MutableStateFlow<IptvCredentials?>(IptvCredentials("http://x", "u", "p"))
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(val details: IptvContentDetails? = null) : IptvSource {
        var vodInfoCalls = mutableListOf<String>()
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> = emptyList()
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = "http://x/movie/u/p/${movie.streamId}.${movie.containerExtension}"
        override fun episodeUrl(episode: IptvEpisode) = ""
        override suspend fun vodInfo(vodId: String): IptvContentDetails? {
            vodInfoCalls += vodId
            return details
        }
    }

    private class FakeFactory(val source: FakeSource) : IptvSourceFactory {
        override fun create(credentials: IptvCredentials): IptvSource = source
    }

    private fun vm(
        source: FakeSource = FakeSource(),
        favorites: IptvFavoritesStore = InMemoryIptvFavoritesStore(),
        downloads: IptvDownloadManager = InMemoryIptvDownloadManager(),
    ) = IptvMovieDetailViewModel(
        sourceFactory = FakeFactory(source),
        credentialStore = FakeStore(),
        savedStateHandle = SavedStateHandle(mapOf("streamId" to "42", "ext" to "m3u8", "name" to "A+Movie", "poster" to "http://x/p.jpg")),
        downloadManager = downloads,
        favoritesStore = favorites,
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `loads vod info once credentials are available`() = runTest {
        val details = IptvContentDetails(plot = "P", rating5 = 4f)
        val source = FakeSource(details)
        val viewModel = vm(source)
        assertEquals(details, viewModel.details.value)
        assertEquals(listOf("42"), source.vodInfoCalls)
    }

    @Test
    fun `nav args are read raw`() = runTest {
        val viewModel = vm()
        assertEquals("42", viewModel.streamId)
        assertEquals("m3u8", viewModel.ext)
        assertEquals("A+Movie", viewModel.name)
        assertEquals("http://x/p.jpg", viewModel.posterUrl)
    }

    @Test
    fun `toggleFavorite flips the movie favorite set`() = runTest {
        val favorites = InMemoryIptvFavoritesStore()
        val viewModel = vm(favorites = favorites)
        assertFalse(viewModel.isFavorite.value)
        viewModel.toggleFavorite()
        assertTrue(viewModel.isFavorite.value)
        viewModel.toggleFavorite()
        assertFalse(viewModel.isFavorite.value)
    }

    @Test
    fun `downloadMovie enqueues with the resolved movie url and the movie name`() = runTest {
        val recorded = mutableListOf<Pair<String, String>>()
        val downloads = object : IptvDownloadManager {
            override fun enqueueDownload(url: String, title: String): java.util.UUID {
                recorded += url to title
                return java.util.UUID.randomUUID()
            }
            override fun observeDownload(workId: java.util.UUID) =
                kotlinx.coroutines.flow.flowOf<com.nourtube.app.feature.downloads.DownloadStatus>()
        }
        vm(downloads = downloads).downloadMovie()
        assertEquals(listOf("http://x/movie/u/p/42.m3u8" to "A+Movie"), recorded)
    }
}

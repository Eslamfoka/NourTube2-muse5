package com.nourtube.app.iptv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvMasterSearchViewModelTest {

    private class FakeStore : IptvCredentialStore {
        val state = MutableStateFlow<IptvCredentials?>(IptvCredentials("http://x", "u", "p"))
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(
        var failMovies: Boolean = false,
    ) : IptvSource {
        var liveCalls = 0
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
            liveCalls++
            return listOf(IptvChannel("1", "beIN Sports", null, null), IptvChannel("2", "CNN", null, null))
        }
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> {
            if (failMovies) throw RuntimeException("down")
            return listOf(
                IptvMovie("m1", "Sports Story", null, null, "mp4"),
                IptvMovie("m2", "Sports After Dark", null, null, "mp4", isAdult = true),
            )
        }
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> =
            listOf(IptvSeries("s1", "Sports Docs", null, null, null))
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
    }

    private fun vm(
        source: FakeSource = FakeSource(),
        parental: IptvParentalStore = InMemoryIptvParentalStore(),
    ): IptvMasterSearchViewModel {
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = source
        }
        return IptvMasterSearchViewModel(IptvCatalogRepository(factory, FakeStore()), parental)
    }

    private val dispatcher = StandardTestDispatcher()

    @org.junit.Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `query returns grouped results after the debounce`() = runTest(dispatcher.scheduler) {
        val viewModel = vm()
        viewModel.setQuery("sports")
        advanceTimeBy(400)
        advanceUntilIdle()
        val results = viewModel.results.value
        assertEquals(listOf("1"), results.channels.map { it.streamId })
        assertEquals(listOf("m1", "m2"), results.movies.map { it.streamId })
        assertEquals(listOf("s1"), results.series.map { it.seriesId })
    }

    @Test
    fun `blank query yields empty results and no fetch`() = runTest(dispatcher.scheduler) {
        val source = FakeSource()
        val viewModel = vm(source)
        advanceUntilIdle()
        assertTrue(viewModel.results.value.isEmpty)
        assertEquals(0, source.liveCalls)
    }

    @Test
    fun `one failing section still returns the others`() = runTest(dispatcher.scheduler) {
        val viewModel = vm(FakeSource(failMovies = true))
        viewModel.setQuery("sports")
        advanceTimeBy(400)
        advanceUntilIdle()
        val results = viewModel.results.value
        assertEquals(1, results.channels.size)
        assertTrue(results.movies.isEmpty())
        assertEquals(1, results.series.size)
    }

    @Test
    fun `adult movies are hidden when a parental PIN is configured`() = runTest(dispatcher.scheduler) {
        val parental = InMemoryIptvParentalStore()
        parental.setPin("1234")
        val viewModel = vm(parental = parental)
        viewModel.setQuery("sports")
        advanceTimeBy(400)
        advanceUntilIdle()
        assertEquals(listOf("m1"), viewModel.results.value.movies.map { it.streamId })
    }

    @Test
    fun `rapid typing debounces to the final query`() = runTest(dispatcher.scheduler) {
        val viewModel = vm()
        viewModel.setQuery("s")
        advanceTimeBy(100)
        viewModel.setQuery("sp")
        advanceTimeBy(100)
        viewModel.setQuery("cnn")
        advanceTimeBy(400)
        advanceUntilIdle()
        val results = viewModel.results.value
        assertEquals(listOf("2"), results.channels.map { it.streamId })
        assertTrue(results.movies.isEmpty())
    }
}

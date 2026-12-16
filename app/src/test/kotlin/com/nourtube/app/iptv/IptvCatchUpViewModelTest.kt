package com.nourtube.app.iptv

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
class IptvCatchUpViewModelTest {

    private class FakeStore : IptvCredentialStore {
        val state = MutableStateFlow<IptvCredentials?>(IptvCredentials("http://x", "u", "p"))
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(var fail: Boolean = false) : IptvSource {
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
            if (fail) throw RuntimeException("down")
            return listOf(
                IptvChannel("1", "No archive", null, null),
                IptvChannel("2", "With archive", null, null, tvArchive = true, tvArchiveDurationDays = 3),
                IptvChannel("3", "Archive flag but zero days", null, null, tvArchive = true, tvArchiveDurationDays = 0),
            )
        }
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
    }

    private fun vm(source: FakeSource = FakeSource()): IptvCatchUpViewModel {
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = source
        }
        return IptvCatchUpViewModel(IptvCatalogRepository(factory, FakeStore()))
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `only channels with a real archive window surface`() = runTest {
        assertEquals(listOf("2"), vm().archiveChannels.value.map { it.streamId })
    }

    @Test
    fun `failure surfaces an error and retry recovers`() = runTest {
        val source = FakeSource(fail = true)
        val viewModel = vm(source)
        assertTrue(viewModel.loadFailed.value)
        source.fail = false
        viewModel.retry()
        assertFalse(viewModel.loadFailed.value)
        assertEquals(1, viewModel.archiveChannels.value.size)
    }
}

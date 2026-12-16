package com.nourtube.app.iptv

import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvEpgViewModelTest {

    private fun program(id: String, start: Long?, end: Long?) =
        IptvEpgProgram(id, "P$id", "", start, end)

    @Test
    fun `pickNowPlaying prefers the entry containing now, falls back to first, then null`() {
        val now = 1_000L
        val current = program("2", 900, 1_100)
        assertEquals(current, pickNowPlaying(listOf(program("1", 500, 800), current), now))
        assertEquals("1", pickNowPlaying(listOf(program("1", 2_000, 3_000)), now)?.id)
        assertNull(pickNowPlaying(emptyList(), now))
        // Entries with no timestamps can still be "first".
        assertEquals("x", pickNowPlaying(listOf(program("x", null, null)), now)?.id)
    }

    @Test
    fun `pickNextUp returns the earliest program starting after now`() {
        val now = 1_000L
        val soon = program("soon", 1_200, 1_400)
        val later = program("later", 2_000, 2_500)
        val past = program("past", 500, 900)
        // Out of order in the list -> still picks the earliest FUTURE start.
        assertEquals("soon", pickNextUp(listOf(later, past, soon), now)?.id)
        // Nothing upcoming -> null.
        assertNull(pickNextUp(listOf(past), now))
        assertNull(pickNextUp(emptyList(), now))
    }

    private class FakeStore : IptvCredentialStore {
        val state = MutableStateFlow<IptvCredentials?>(IptvCredentials("http://x", "u", "p"))
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private open class EpgSource : IptvSource {
        var epgCalls = mutableListOf<String>()
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
            listOf(IptvChannel("1", "One", null, null), IptvChannel("2", "Two", null, null))
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
        override suspend fun shortEpg(streamId: String): List<IptvEpgProgram> {
            epgCalls += streamId
            return listOf(IptvEpgProgram("p$streamId", "Title $streamId", "", null, null))
        }
    }

    private fun vm(source: EpgSource = EpgSource()): IptvEpgViewModel {
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = source
        }
        val store = FakeStore()
        return IptvEpgViewModel(IptvCatalogRepository(factory, store), store, factory)
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `loads the live channel list on init`() = runTest {
        assertEquals(listOf("1", "2"), vm().channels.value.map { it.streamId })
    }

    @Test
    fun `requestEpg loads once and caches — repeated requests never refetch`() = runTest {
        val source = EpgSource()
        val viewModel = vm(source)
        viewModel.requestEpg("1")
        viewModel.requestEpg("1")
        viewModel.requestEpg("1")
        assertEquals(listOf("1"), source.epgCalls)
        val entry = viewModel.epgByStreamId.value["1"] as EpgEntryState.Loaded
        assertEquals("Title 1", entry.nowPlaying?.title)
    }

    @Test
    fun `a failing channel resolves to Loaded(null) — No program info`() = runTest {
        val source = object : EpgSource() {
            override suspend fun shortEpg(streamId: String): List<IptvEpgProgram> {
                epgCalls += streamId
                throw RuntimeException("portal error")
            }
        }
        val viewModel = vm(source)
        viewModel.requestEpg("1")
        val entry = viewModel.epgByStreamId.value["1"]
        assertTrue(entry is EpgEntryState.Loaded && entry.nowPlaying == null)
    }

    @Test
    fun `concurrent EPG fetches are capped at 4 in flight`() = runTest {
        val gate = CompletableDeferred<Unit>()
        var inFlight = 0
        var maxInFlight = 0
        val source = object : EpgSource() {
            override suspend fun shortEpg(streamId: String): List<IptvEpgProgram> {
                inFlight++
                if (inFlight > maxInFlight) maxInFlight = inFlight
                gate.await()
                inFlight--
                return emptyList()
            }
        }
        val viewModel = vm(source)
        (1..10).forEach { viewModel.requestEpg(it.toString()) }
        assertTrue("max in flight was $maxInFlight", maxInFlight <= 4)
        gate.complete(Unit)
    }
}

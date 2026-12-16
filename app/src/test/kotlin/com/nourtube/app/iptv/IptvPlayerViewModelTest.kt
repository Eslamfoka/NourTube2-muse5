package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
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
class IptvPlayerViewModelTest {

    private class FakeStore(initial: IptvCredentials?) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `live kind rebuilds the ts url from persisted creds and reads the already-decoded title as-is`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "live", "id" to "42", "ext" to "ts", "title" to "CNN HD"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("CNN HD", vm.title)
        vm.streamUrl.test {
            assertEquals("http://host:8080/live/user/pass/42.ts", awaitItem())
        }
    }

    @Test
    fun `movie kind rebuilds the movie url with its container extension`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "movie", "id" to "535660", "ext" to "mp4", "title" to "Some Movie"))
        val vm = IptvPlayerViewModel(store, handle)

        vm.streamUrl.test {
            assertEquals("http://host:8080/movie/user/pass/535660.mp4", awaitItem())
        }
    }

    @Test
    fun `series kind rebuilds the episode url with its container extension`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "series", "id" to "917338", "ext" to "m3u8", "title" to "Some Episode"))
        val vm = IptvPlayerViewModel(store, handle)

        vm.streamUrl.test {
            assertEquals("http://host:8080/series/user/pass/917338.m3u8", awaitItem())
        }
    }

    @Test
    fun `does not double-decode a title containing a literal plus`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(mapOf("kind" to "live", "id" to "42", "ext" to "ts", "title" to "Fox+ Movies"))
        val vm = IptvPlayerViewModel(store, handle)

        assertEquals("Fox+ Movies", vm.title)
    }

    @Test
    fun `catchup kind decodes id as streamId_start_durationMinutes and builds the timeshift url`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        val handle = SavedStateHandle(
            mapOf("kind" to "catchup", "id" to "123_1578916800_60", "ext" to "ts", "title" to "CNN (catch-up)"),
        )
        val vm = IptvPlayerViewModel(store, handle)

        vm.streamUrl.test {
            assertEquals("http://host:8080/timeshift/user/pass/60/2020-01-13:12-00/123.ts", awaitItem())
        }
    }

    @Test
    fun `isLiveChannel is true only for the live kind (movie, series and catchup all end normally)`() = runTest {
        val store = FakeStore(IptvCredentials("http://host:8080", "user", "pass"))
        fun vmFor(kind: String, id: String, ext: String) =
            IptvPlayerViewModel(store, SavedStateHandle(mapOf("kind" to kind, "id" to id, "ext" to ext, "title" to "")))

        assertTrue(vmFor("live", "1", "ts").isLiveChannel)
        assertFalse(vmFor("movie", "1", "mp4").isLiveChannel)
        assertFalse(vmFor("series", "1", "mp4").isLiveChannel)
        assertFalse(vmFor("catchup", "1_1_1", "ts").isLiveChannel)
    }

    // --- Redesign T11: episode context + Continue Watching positions ---

    private class EpisodesSource(private val info: IptvSeriesInfo) : IptvSource {
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> = emptyList()
        override fun liveStreamUrl(channel: IptvChannel) = ""
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = emptyList()
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = info
        override fun movieUrl(movie: IptvMovie) = ""
        override fun episodeUrl(episode: IptvEpisode) = ""
    }

    private fun seriesVm(
        currentEpisodeId: String,
        positions: IptvPositionStore = InMemoryIptvPositionStore(),
    ): IptvPlayerViewModel {
        val episodes = listOf(
            IptvEpisode("e1", 1, "E1", "1", "m3u8"),
            IptvEpisode("e2", 2, "E2", "1", "m3u8"),
            IptvEpisode("e3", 3, "E3", "1", "m3u8"),
        )
        val info = IptvSeriesInfo(listOf(IptvSeason("1", "Season 1", 3)), mapOf("1" to episodes))
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = EpisodesSource(info)
        }
        return IptvPlayerViewModel(
            credentialStore = FakeStore(IptvCredentials("http://host", "u", "p")),
            savedStateHandle = SavedStateHandle(
                mapOf(
                    "kind" to "series", "id" to currentEpisodeId, "ext" to "m3u8",
                    "title" to "T", "seriesId" to "99", "season" to "1",
                ),
            ),
            sourceFactory = factory,
            positionStore = positions,
        )
    }

    @Test
    fun `episode context resolves the season list, current index and next episode`() = runTest {
        val vm = seriesVm(currentEpisodeId = "e2")
        val context = vm.episodeContext.value!!
        assertEquals(listOf("e1", "e2", "e3"), context.episodes.map { it.id })
        assertEquals(1, context.currentIndex)
        assertEquals("e3", context.next?.id)
    }

    @Test
    fun `last episode of the season has no next`() = runTest {
        val vm = seriesVm(currentEpisodeId = "e3")
        assertEquals(null, vm.episodeContext.value?.next)
    }

    @Test
    fun `onProgress persists at most once per 10 seconds`() = runTest {
        val positions = InMemoryIptvPositionStore()
        val vm = seriesVm("e2", positions)
        var fakeNow = 100_000L
        vm.nowProvider = { fakeNow }

        vm.onProgress(31_000, 600_000)
        fakeNow += 1_000
        vm.onProgress(32_000, 600_000)  // throttled
        var saved = positions.positions.first()
        assertEquals(31_000L, saved.single().positionMs)

        fakeNow += 11_000
        vm.onProgress(60_000, 600_000)  // past the throttle window
        saved = positions.positions.first()
        assertEquals(60_000L, saved.single().positionMs)
        assertEquals("series:e2", saved.single().key)
        assertEquals("99", saved.single().seriesId)
    }

    @Test
    fun `onStopped bypasses the throttle and onPlaybackEnded removes the position`() = runTest {
        val positions = InMemoryIptvPositionStore()
        val vm = seriesVm("e2", positions)
        vm.nowProvider = { 100_000L }

        vm.onProgress(31_000, 600_000)
        vm.onStopped(50_000, 600_000)   // immediately after — still saved
        assertEquals(50_000L, positions.positions.first().single().positionMs)

        vm.onPlaybackEnded()
        assertTrue(positions.positions.first().isEmpty())
        // The ended flag also blocks a late dispose-time save from resurrecting the entry.
        vm.onStopped(50_000, 600_000)
        assertTrue(positions.positions.first().isEmpty())
    }

    @Test
    fun `live kind never records positions`() = runTest {
        val positions = InMemoryIptvPositionStore()
        val vm = IptvPlayerViewModel(
            credentialStore = FakeStore(IptvCredentials("http://host", "u", "p")),
            savedStateHandle = SavedStateHandle(mapOf("kind" to "live", "id" to "1", "ext" to "ts", "title" to "")),
            positionStore = positions,
        )
        vm.onProgress(5_000, 0)
        vm.onStopped(5_000, 60_000)
        assertTrue(positions.positions.first().isEmpty())
    }

    @Test
    fun `resumeFromMs picks up a previously saved position`() = runTest {
        val positions = InMemoryIptvPositionStore()
        positions.save(
            IptvPlaybackPosition(
                key = "series:e2", kind = "series", contentId = "e2", title = "T", posterUrl = null,
                ext = "m3u8", positionMs = 123_000, durationMs = 600_000, updatedAt = 1L, seriesId = "99",
            ),
        )
        val vm = seriesVm("e2", positions)
        assertEquals(123_000L, vm.resumeFromMs.value)
    }
}

package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvBrowseViewModelTest {

    private class FakeStore : IptvCredentialStore {
        val state = MutableStateFlow<IptvCredentials?>(IptvCredentials("http://x", "u", "p"))
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(
        var failLive: Boolean = false,
        val channels: List<IptvChannel> = listOf(
            IptvChannel("1", "Al Jazeera", null, "c1"),
            IptvChannel("2", "BBC News", null, "c1"),
            IptvChannel("3", "beIN Sports", null, "c2"),
        ),
        val movies: List<IptvMovie> = listOf(
            IptvMovie("m1", "Alpha", null, "mc1", "mp4", isAdult = false, addedUnixSeconds = 10),
            IptvMovie("m2", "Beta (18+)", null, "mc1", "mp4", isAdult = true, addedUnixSeconds = 20),
        ),
    ) : IptvSource {
        var liveCalls = 0
        override suspend fun login() = true
        override suspend fun liveCategories() = listOf(IptvCategory("c1", "News"), IptvCategory("c2", "Sports"))
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> {
            liveCalls++
            if (failLive) throw RuntimeException("down")
            return channels
        }
        override fun liveStreamUrl(channel: IptvChannel) = "http://x/live/u/p/${channel.streamId}.ts"
        override suspend fun vodCategories() = listOf(IptvCategory("mc1", "Action"))
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> = movies
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> = emptyList()
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(emptyList(), emptyMap())
        override fun movieUrl(movie: IptvMovie) = "http://x/movie/u/p/${movie.streamId}.mp4"
        override fun episodeUrl(episode: IptvEpisode) = "http://x/series/u/p/${episode.id}.mp4"
    }

    private class FakeFactory(val source: FakeSource) : IptvSourceFactory {
        override fun create(credentials: IptvCredentials): IptvSource = source
    }

    private fun vm(
        source: FakeSource = FakeSource(),
        section: String = "live",
        parental: IptvParentalStore = InMemoryIptvParentalStore(),
        favorites: IptvFavoritesStore = InMemoryIptvFavoritesStore(),
        positions: IptvPositionStore = InMemoryIptvPositionStore(),
        session: IptvParentalSession = IptvParentalSession(),
    ) = IptvBrowseViewModel(
        repository = IptvCatalogRepository(FakeFactory(source), FakeStore()),
        favoritesStore = favorites,
        historyStore = InMemoryIptvHistoryStore(),
        positionStore = positions,
        parentalStore = parental,
        savedStateHandle = SavedStateHandle(mapOf("section" to section)),
        parentalSession = session,
    )

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `initial load lands on ALL with counts`() = runTest {
        val state = vm().uiState.value as BrowseUiState.Content
        assertEquals(SPECIAL_ALL, state.selectedRowId)
        assertEquals(3, state.channels.size)
        assertEquals(3, state.rows.first { it.id == SPECIAL_ALL }.count)
        assertEquals(2, state.rows.first { it.id == "c1" }.count)
    }

    @Test
    fun `selectRow filters the grid to that category`() = runTest {
        val viewModel = vm()
        viewModel.selectRow("c2")
        val state = viewModel.uiState.value as BrowseUiState.Content
        assertEquals(listOf("3"), state.channels.map { it.streamId })
    }

    @Test
    fun `gridQuery filters the grid case-insensitively`() = runTest {
        val viewModel = vm()
        viewModel.setGridQuery("bbc")
        val state = viewModel.uiState.value as BrowseUiState.Content
        assertEquals(listOf("2"), state.channels.map { it.streamId })
    }

    @Test
    fun `sidebarQuery filters category rows but keeps the special buckets`() = runTest {
        val viewModel = vm()
        viewModel.setSidebarQuery("sports")
        val state = viewModel.uiState.value as BrowseUiState.Content
        assertEquals(listOf(SPECIAL_ALL, SPECIAL_FAVOURITES, SPECIAL_HISTORY, "c2"), state.rows.map { it.id })
    }

    @Test
    fun `refresh force-refetches from the portal`() = runTest {
        val source = FakeSource()
        val viewModel = vm(source)
        assertEquals(1, source.liveCalls)
        viewModel.refresh()
        assertEquals(2, source.liveCalls)
    }

    @Test
    fun `cold-cache failure surfaces Error and retry recovers`() = runTest {
        val source = FakeSource(failLive = true)
        val viewModel = vm(source)
        assertTrue(viewModel.uiState.value is BrowseUiState.Error)
        source.failLive = false
        viewModel.retry()
        assertTrue(viewModel.uiState.value is BrowseUiState.Content)
    }

    @Test
    fun `adult movies are hidden whenever a parental PIN is configured`() = runTest {
        val parental = InMemoryIptvParentalStore().apply { }
        val viewModel = vm(section = "movies", parental = parental)
        assertEquals(2, (viewModel.uiState.value as BrowseUiState.Content).movies.size)

        parental.setPin("1234")
        val state = viewModel.uiState.first { it is BrowseUiState.Content } as BrowseUiState.Content
        assertEquals(listOf("m1"), state.movies.map { it.streamId })
        assertEquals(1, state.rows.first { it.id == SPECIAL_ALL }.count)
    }

    @Test
    fun `unlocking the app-wide parental session reveals adult movies again`() = runTest {
        val parental = InMemoryIptvParentalStore()
        val session = IptvParentalSession()
        val viewModel = vm(section = "movies", parental = parental, session = session)
        parental.setPin("1234")
        var state = viewModel.uiState.first { it is BrowseUiState.Content } as BrowseUiState.Content
        assertEquals(1, state.movies.size)

        session.setUnlocked(true)
        state = viewModel.uiState.first {
            it is BrowseUiState.Content && it.movies.size == 2
        } as BrowseUiState.Content
        assertEquals(2, state.movies.size)
    }

    @Test
    fun `movie favorite toggle shows up in the FAVOURITES count and grid`() = runTest {
        val viewModel = vm(section = "movies")
        viewModel.toggleMovieFavorite("m1")
        val state = viewModel.uiState.value as BrowseUiState.Content
        assertEquals(1, state.rows.first { it.id == SPECIAL_FAVOURITES }.count)
        viewModel.selectRow(SPECIAL_FAVOURITES)
        assertEquals(
            listOf("m1"),
            (viewModel.uiState.value as BrowseUiState.Content).movies.map { it.streamId },
        )
    }

    @Test
    fun `continue watching bucket lists movies with saved positions in saved order`() = runTest {
        val positions = InMemoryIptvPositionStore().apply {
            save(
                IptvPlaybackPosition(
                    key = "movie:m1", kind = "movie", contentId = "m1", title = "Alpha", posterUrl = null,
                    ext = "mp4", positionMs = 60_000, durationMs = 600_000, updatedAt = 1_000,
                ),
            )
        }
        val viewModel = vm(section = "movies", positions = positions)
        val state = viewModel.uiState.value as BrowseUiState.Content
        assertEquals(1, state.rows.first { it.id == SPECIAL_CONTINUE }.count)
        viewModel.selectRow(SPECIAL_CONTINUE)
        assertEquals(
            listOf("m1"),
            (viewModel.uiState.value as BrowseUiState.Content).movies.map { it.streamId },
        )
    }
}

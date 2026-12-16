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
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IptvMultiScreenTest {

    private fun item(id: String) = MultiScreenItem(id, "Item $id", "http://x/$id")

    @Test
    fun `withItem fills a slot and focused only lands on filled slots`() {
        var slots = MultiScreenSlots().withItem(1, item("a"))
        assertEquals(listOf(null, "a", null, null), slots.slots.map { it?.id })

        slots = slots.focused(1)
        assertEquals(1, slots.focusedIndex)
        // Focusing an empty slot is a no-op.
        assertEquals(1, slots.focused(2).focusedIndex)
    }

    @Test
    fun `removing the focused slot moves focus to the first remaining item`() {
        val slots = MultiScreenSlots()
            .withItem(0, item("a"))
            .withItem(2, item("b"))
            .focused(0)
            .without(0)
        assertNull(slots.slots[0])
        assertEquals(2, slots.focusedIndex)
        // Removing the last item falls back to slot 0.
        assertEquals(0, slots.without(2).focusedIndex)
    }

    @Test
    fun `out-of-range indices are no-ops`() {
        val slots = MultiScreenSlots().withItem(7, item("a")).without(-1).focused(9)
        assertEquals(MultiScreenSlots(), slots)
    }

    // --- ViewModel ---

    private class FakeStore(initial: IptvCredentials? = IptvCredentials("http://x", "u", "p")) : IptvCredentialStore {
        val state = MutableStateFlow(initial)
        override val credentials: Flow<IptvCredentials?> = state
        override suspend fun save(credentials: IptvCredentials) { state.value = credentials }
        override suspend fun clear() { state.value = null }
    }

    private class FakeSource(private val creds: IptvCredentials) : IptvSource {
        override suspend fun login() = true
        override suspend fun liveCategories(): List<IptvCategory> = emptyList()
        override suspend fun liveStreams(categoryId: String?): List<IptvChannel> =
            listOf(IptvChannel("1", "One", null, null))
        override fun liveStreamUrl(channel: IptvChannel) =
            "${creds.serverUrl}/live/${creds.username}/${creds.password}/${channel.streamId}.ts"
        override suspend fun vodCategories(): List<IptvCategory> = emptyList()
        override suspend fun vodStreams(categoryId: String?): List<IptvMovie> =
            listOf(
                IptvMovie("m1", "Alpha", null, null, "mp4"),
                IptvMovie("m2", "After Dark", null, null, "mp4", isAdult = true),
            )
        override suspend fun seriesCategories(): List<IptvCategory> = emptyList()
        override suspend fun seriesList(categoryId: String?): List<IptvSeries> =
            listOf(IptvSeries("s1", "Docs", null, null, null))
        override suspend fun seriesInfo(seriesId: String) = IptvSeriesInfo(
            seasons = listOf(IptvSeason("1", "Season 1", 2)),
            episodesBySeason = mapOf(
                "1" to listOf(
                    IptvEpisode("e2", 2, "E2", "1", "m3u8"),
                    IptvEpisode("e1", 1, "E1", "1", "m3u8"),
                ),
            ),
        )
        override fun movieUrl(movie: IptvMovie) =
            "${creds.serverUrl}/movie/${creds.username}/${creds.password}/${movie.streamId}.${movie.containerExtension}"
        override fun episodeUrl(episode: IptvEpisode) =
            "${creds.serverUrl}/series/${creds.username}/${creds.password}/${episode.id}.${episode.containerExtension}"
    }

    private fun vm(
        store: FakeStore = FakeStore(),
        parental: IptvParentalStore = InMemoryIptvParentalStore(),
        session: IptvParentalSession = IptvParentalSession(),
    ): IptvMultiScreenViewModel {
        val factory = object : IptvSourceFactory {
            override fun create(credentials: IptvCredentials): IptvSource = FakeSource(credentials)
        }
        return IptvMultiScreenViewModel(
            IptvCatalogRepository(factory, store), store, factory, parental, session,
        )
    }

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `assignChannel fills the slot with a live url and focuses it`() = runTest {
        val viewModel = vm()
        viewModel.assignChannel(2, IptvChannel("9", "News", null, null))
        val slot = viewModel.slots.value.slots[2]!!
        assertEquals("9", slot.id)
        assertEquals("http://x/live/u/p/9.ts", slot.url)
        assertEquals(2, viewModel.slots.value.focusedIndex)
        viewModel.remove(2)
        assertNull(viewModel.slots.value.slots[2])
    }

    @Test
    fun `assignMovie and assignEpisode build the right urls`() = runTest {
        val viewModel = vm()
        viewModel.assignMovie(0, IptvMovie("m1", "Alpha", null, null, "mp4"))
        assertEquals("http://x/movie/u/p/m1.mp4", viewModel.slots.value.slots[0]!!.url)

        viewModel.assignEpisode(
            1,
            IptvSeries("s1", "Docs", null, null, null),
            IptvEpisode("e1", 1, "E1", "1", "m3u8"),
        )
        val slot = viewModel.slots.value.slots[1]!!
        assertEquals("http://x/series/u/p/e1.m3u8", slot.url)
        assertEquals("Docs E1", slot.name)
    }

    @Test
    fun `pickers load all three catalogs and respect the parental rule`() = runTest {
        val parental = InMemoryIptvParentalStore()
        val viewModel = vm(parental = parental)
        assertEquals(listOf("1"), viewModel.pickerChannels.value.map { it.streamId })
        assertEquals(listOf("m1", "m2"), viewModel.pickerMovies.value.map { it.streamId })
        assertEquals(listOf("s1"), viewModel.pickerSeries.value.map { it.seriesId })

        parental.setPin("1234")
        assertEquals(listOf("m1"), viewModel.pickerMovies.value.map { it.streamId })
    }

    @Test
    fun `openSeriesInPicker loads episodes sorted by season then episode`() = runTest {
        val viewModel = vm()
        viewModel.openSeriesInPicker(IptvSeries("s1", "Docs", null, null, null))
        val (series, episodes) = viewModel.pickerEpisodes.value!!
        assertEquals("s1", series.seriesId)
        assertEquals(listOf("e1", "e2"), episodes.map { it.id })
        viewModel.closeSeriesInPicker()
        assertNull(viewModel.pickerEpisodes.value)
    }
}

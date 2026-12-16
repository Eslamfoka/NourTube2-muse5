package com.nourtube.app.feature.library

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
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
class LibraryViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Only the `history` flow is used by [LibraryViewModel]; `record`/`clear` are never called. */
    private class FakeWatchHistoryRepository(initial: List<HistoryEntry> = emptyList()) : WatchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) =
            throw UnsupportedOperationException("not used by LibraryViewModel")
        override suspend fun clear() = throw UnsupportedOperationException("not used by LibraryViewModel")
    }

    private class FakeLikedVideosRepository(initial: List<Video> = emptyList()) : LikedVideosRepository {
        private val state = MutableStateFlow(initial)
        override val videos: Flow<List<Video>> = state.asStateFlow()
        fun setLiked(videos: List<Video>) { state.value = videos }
        override suspend fun add(video: Video) = throw UnsupportedOperationException("not used by LibraryViewModel")
        override suspend fun remove(videoId: String) = throw UnsupportedOperationException("not used by LibraryViewModel")
        override fun contains(videoId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by LibraryViewModel")
    }

    private class FakePlaylistsRepository(initial: List<Playlist> = emptyList()) : PlaylistsRepository {
        private val state = MutableStateFlow(initial)
        override val playlists: Flow<List<Playlist>> = state.asStateFlow()
        val createCalls = mutableListOf<String>()
        override suspend fun create(name: String): String {
            createCalls += name
            val playlist = Playlist(id = "new-${createCalls.size}", name = name, videos = emptyList())
            state.value = state.value + playlist
            return playlist.id
        }
        override suspend fun rename(id: String, name: String) = throw UnsupportedOperationException("not used")
        override suspend fun delete(id: String) = throw UnsupportedOperationException("not used")
        override suspend fun addVideo(playlistId: String, video: Video) = throw UnsupportedOperationException("not used")
        override suspend fun removeVideo(playlistId: String, videoId: String) = throw UnsupportedOperationException("not used")
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
    )

    private fun entry(id: String, watchedAtMillis: Long) = HistoryEntry(video(id), watchedAtMillis)

    @Test
    fun `recentVideos is empty when history is empty`() = runTest {
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(),
            likedVideosRepository = FakeLikedVideosRepository(),
            playlistsRepository = FakePlaylistsRepository(),
        )

        assertTrue(viewModel.recentVideos.value.isEmpty())
    }

    @Test
    fun `recentVideos takes only the first 10 history entries, preserving their newest-first order`() = runTest {
        // Repository contract: history is already newest-first, so 15 entries here simulate that
        // ordering directly (index 0 = most recently watched).
        val entries = (0 until 15).map { entry("v$it", watchedAtMillis = (15 - it).toLong()) }
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(entries),
            likedVideosRepository = FakeLikedVideosRepository(),
            playlistsRepository = FakePlaylistsRepository(),
        )

        val expectedIds = (0 until 10).map { "v$it" }
        assertEquals(expectedIds, viewModel.recentVideos.value.map { it.id })
    }

    @Test
    fun `likedCount reflects the liked videos repository's current size`() = runTest {
        val likedRepository = FakeLikedVideosRepository(listOf(video("a"), video("b"), video("c")))
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(),
            likedVideosRepository = likedRepository,
            playlistsRepository = FakePlaylistsRepository(),
        )

        assertEquals(3, viewModel.likedCount.value)
    }

    @Test
    fun `likedCount updates reactively when the liked videos repository changes`() = runTest {
        val likedRepository = FakeLikedVideosRepository()
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(),
            likedVideosRepository = likedRepository,
            playlistsRepository = FakePlaylistsRepository(),
        )
        assertEquals(0, viewModel.likedCount.value)

        likedRepository.setLiked(listOf(video("a")))

        assertEquals(1, viewModel.likedCount.value)
    }

    @Test
    fun `playlists reflects the playlists repository's current list`() = runTest {
        val playlists = listOf(Playlist("p1", "Mix", listOf(video("a"))))
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(),
            likedVideosRepository = FakeLikedVideosRepository(),
            playlistsRepository = FakePlaylistsRepository(playlists),
        )

        assertEquals(playlists, viewModel.playlists.value)
    }

    @Test
    fun `createPlaylist delegates to the playlists repository`() = runTest {
        val playlistsRepository = FakePlaylistsRepository()
        val viewModel = LibraryViewModel(
            watchHistoryRepository = FakeWatchHistoryRepository(),
            likedVideosRepository = FakeLikedVideosRepository(),
            playlistsRepository = playlistsRepository,
        )

        viewModel.createPlaylist("Favorites")

        assertEquals(listOf("Favorites"), playlistsRepository.createCalls)
        assertEquals(listOf("Favorites"), viewModel.playlists.value.map { it.name })
    }
}

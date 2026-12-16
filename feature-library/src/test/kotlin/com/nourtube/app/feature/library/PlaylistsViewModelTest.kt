package com.nourtube.app.feature.library

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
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
class PlaylistsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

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

        override suspend fun rename(id: String, name: String) = throw UnsupportedOperationException("not used by PlaylistsViewModel")
        override suspend fun delete(id: String) = throw UnsupportedOperationException("not used by PlaylistsViewModel")
        override suspend fun addVideo(playlistId: String, video: Video) = throw UnsupportedOperationException("not used by PlaylistsViewModel")
        override suspend fun removeVideo(playlistId: String, videoId: String) = throw UnsupportedOperationException("not used by PlaylistsViewModel")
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

    @Test
    fun `playlists is empty when the repository has none`() = runTest {
        val viewModel = PlaylistsViewModel(FakePlaylistsRepository())

        assertTrue(viewModel.playlists.value.isEmpty())
    }

    @Test
    fun `playlists reflects the repository's current list`() = runTest {
        val playlists = listOf(Playlist("p1", "Mix", listOf(video("a"))), Playlist("p2", "Empty", emptyList()))
        val viewModel = PlaylistsViewModel(FakePlaylistsRepository(playlists))

        assertEquals(playlists, viewModel.playlists.value)
    }

    @Test
    fun `createPlaylist delegates to the repository and the list updates reactively`() = runTest {
        val repository = FakePlaylistsRepository()
        val viewModel = PlaylistsViewModel(repository)

        viewModel.createPlaylist("Favorites")

        assertEquals(listOf("Favorites"), repository.createCalls)
        assertEquals(listOf("Favorites"), viewModel.playlists.value.map { it.name })
    }
}

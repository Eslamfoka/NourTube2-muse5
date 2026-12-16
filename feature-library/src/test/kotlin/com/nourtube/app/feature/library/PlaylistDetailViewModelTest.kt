package com.nourtube.app.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistDetailViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakePlaylistsRepository(initial: List<Playlist> = emptyList()) : PlaylistsRepository {
        private val state = MutableStateFlow(initial)
        override val playlists: Flow<List<Playlist>> = state.asStateFlow()
        val renameCalls = mutableListOf<Pair<String, String>>()
        val deleteCalls = mutableListOf<String>()
        val removeVideoCalls = mutableListOf<Pair<String, String>>()

        override suspend fun create(name: String): String = throw UnsupportedOperationException("not used")

        override suspend fun rename(id: String, name: String) {
            renameCalls += id to name
            state.value = state.value.map { if (it.id == id) it.copy(name = name) else it }
        }

        override suspend fun delete(id: String) {
            // A real DataStore write isn't instantaneous; a delay here gives the "cancel the
            // scope right after calling delete()" test below an actual in-flight suspension point
            // to cancel, matching the mid-write race the NonCancellable fix guards against.
            delay(100)
            deleteCalls += id
            state.value = state.value.filterNot { it.id == id }
        }

        override suspend fun addVideo(playlistId: String, video: Video): Unit = throw UnsupportedOperationException("not used")

        override suspend fun removeVideo(playlistId: String, videoId: String) {
            removeVideoCalls += playlistId to videoId
            state.value = state.value.map {
                if (it.id == playlistId) it.copy(videos = it.videos.filterNot { v -> v.id == videoId }) else it
            }
        }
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

    private fun buildViewModel(
        playlistId: String,
        playlists: List<Playlist> = emptyList(),
    ): Pair<PlaylistDetailViewModel, FakePlaylistsRepository> {
        val repository = FakePlaylistsRepository(playlists)
        val viewModel = PlaylistDetailViewModel(
            savedStateHandle = SavedStateHandle(mapOf("playlistId" to playlistId)),
            playlistsRepository = repository,
        )
        return viewModel to repository
    }

    @Test
    fun `playlist loads the entry matching the playlistId nav argument`() = runTest {
        val target = Playlist("p1", "Mix", listOf(video("a")))
        val other = Playlist("p2", "Other", emptyList())
        val (viewModel, _) = buildViewModel(playlistId = "p1", playlists = listOf(other, target))

        assertEquals(target, viewModel.playlist.value)
    }

    @Test
    fun `playlist is null when no playlist matches the id`() = runTest {
        val (viewModel, _) = buildViewModel(playlistId = "missing", playlists = listOf(Playlist("p1", "Mix", emptyList())))

        assertNull(viewModel.playlist.value)
    }

    @Test
    fun `rename delegates to the repository with this playlist's id`() = runTest {
        val (viewModel, repository) = buildViewModel(playlistId = "p1", playlists = listOf(Playlist("p1", "Old", emptyList())))

        viewModel.rename("New name")

        assertEquals(listOf("p1" to "New name"), repository.renameCalls)
        assertEquals("New name", viewModel.playlist.value?.name)
    }

    @Test
    fun `delete delegates to the repository with this playlist's id`() = runTest {
        val (viewModel, repository) = buildViewModel(playlistId = "p1", playlists = listOf(Playlist("p1", "Doomed", emptyList())))

        viewModel.delete()
        advanceUntilIdle()

        assertEquals(listOf("p1"), repository.deleteCalls)
        assertNull(viewModel.playlist.value)
    }

    @Test
    fun `delete finishes even when the view model scope is cancelled immediately after`() = runTest {
        // Mirrors PlaylistDetailScreen's delete-confirm dialog: it calls viewModel.delete() and
        // then immediately onBack(), which cancels viewModelScope as part of nav teardown. The
        // delete's DataStore write must still complete (via NonCancellable) rather than being cut
        // off mid-flight, or the playlist would silently survive the "deletion".
        val (viewModel, repository) = buildViewModel(playlistId = "p1", playlists = listOf(Playlist("p1", "Doomed", emptyList())))

        viewModel.delete()
        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        assertEquals(listOf("p1"), repository.deleteCalls)
    }

    @Test
    fun `removeVideo delegates to the repository with this playlist's id`() = runTest {
        val playlist = Playlist("p1", "Mix", listOf(video("a"), video("b")))
        val (viewModel, repository) = buildViewModel(playlistId = "p1", playlists = listOf(playlist))

        viewModel.removeVideo("a")

        assertEquals(listOf("p1" to "a"), repository.removeVideoCalls)
        assertEquals(listOf("b"), viewModel.playlist.value?.videos?.map { it.id })
    }
}

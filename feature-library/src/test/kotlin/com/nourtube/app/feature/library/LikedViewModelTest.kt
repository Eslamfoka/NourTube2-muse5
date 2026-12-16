package com.nourtube.app.feature.library

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.LikedVideosRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Mirrors [WatchLaterViewModelTest]'s shape, against [LikedVideosRepository] instead. */
@OptIn(ExperimentalCoroutinesApi::class)
class LikedViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeLikedVideosRepository(initial: List<Video> = emptyList()) : LikedVideosRepository {
        private val state = MutableStateFlow(initial)
        override val videos: Flow<List<Video>> = state.asStateFlow()
        val removeCalls = mutableListOf<String>()

        override suspend fun add(video: Video) {
            if (state.value.none { it.id == video.id }) state.value = listOf(video) + state.value
        }

        override suspend fun remove(videoId: String) {
            removeCalls += videoId
            state.value = state.value.filterNot { it.id == videoId }
        }

        override fun contains(videoId: String): Flow<Boolean> = state.map { list -> list.any { it.id == videoId } }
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
    fun `videos reflects the repository's current list`() = runTest {
        val repository = FakeLikedVideosRepository(listOf(video("a"), video("b")))
        val viewModel = LikedViewModel(repository)

        assertEquals(listOf("a", "b"), viewModel.videos.value.map { it.id })
    }

    @Test
    fun `remove delegates to the repository and the list updates reactively`() = runTest {
        val repository = FakeLikedVideosRepository(listOf(video("a"), video("b")))
        val viewModel = LikedViewModel(repository)

        viewModel.remove("a")

        assertEquals(listOf("a"), repository.removeCalls)
        assertEquals(listOf("b"), viewModel.videos.value.map { it.id })
    }

    @Test
    fun `videos is empty when the repository has nothing`() = runTest {
        val viewModel = LikedViewModel(FakeLikedVideosRepository())

        assertTrue(viewModel.videos.value.isEmpty())
    }
}

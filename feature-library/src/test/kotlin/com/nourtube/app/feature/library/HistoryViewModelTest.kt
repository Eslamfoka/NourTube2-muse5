package com.nourtube.app.feature.library

import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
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
class HistoryViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeWatchHistoryRepository(initial: List<HistoryEntry> = emptyList()) : WatchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        val recordCalls = mutableListOf<Pair<Video, Long>>()
        var clearCallCount = 0
            private set

        override suspend fun record(video: Video, watchedAtMillis: Long) {
            recordCalls += video to watchedAtMillis
        }

        override suspend fun clear() {
            clearCallCount++
            state.value = emptyList()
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

    @Test
    fun `videos is empty when history is empty`() = runTest {
        val viewModel = HistoryViewModel(FakeWatchHistoryRepository())

        assertTrue(viewModel.videos.value.isEmpty())
    }

    @Test
    fun `videos maps history entries down to their videos, preserving order`() = runTest {
        val entries = listOf(
            HistoryEntry(video("newest"), 3_000L),
            HistoryEntry(video("middle"), 2_000L),
            HistoryEntry(video("oldest"), 1_000L),
        )
        val viewModel = HistoryViewModel(FakeWatchHistoryRepository(entries))

        assertEquals(listOf("newest", "middle", "oldest"), viewModel.videos.value.map { it.id })
    }

    @Test
    fun `clearHistory delegates to the repository's clear`() = runTest {
        val repository = FakeWatchHistoryRepository(listOf(HistoryEntry(video("a"), 1_000L)))
        val viewModel = HistoryViewModel(repository)

        viewModel.clearHistory()

        assertEquals(1, repository.clearCallCount)
        assertTrue(viewModel.videos.value.isEmpty())
    }
}

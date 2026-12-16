package com.nourtube.app.feature.browse

import app.cash.turbine.test
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MusicViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** [musicResult] backs [fetchMusic] -- the only call [MusicViewModel] makes on [ContentSource]. */
    private class FakeContentSource(
        musicResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
    ) : ContentSource {
        private var musicResult = musicResult
        var fetchMusicCallCount = 0
            private set

        /** Lets a test simulate content changing server-side between the initial load and a [MusicViewModel.refresh] call. */
        fun setMusicResult(result: AppResult<List<Video>>) {
            musicResult = result
        }

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> {
            fetchMusicCallCount++
            return musicResult
        }
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            throw UnsupportedOperationException("not used by MusicViewModel; kept unimplemented so an accidental future call fails loudly")
    }

    private class FakeHiddenContentRepository(
        hiddenVideoIds: Set<String> = emptySet(),
        hiddenChannelIds: Set<String> = emptySet(),
    ) : HiddenContentRepository {
        private val videoIdsState = MutableStateFlow(hiddenVideoIds)
        private val channelIdsState = MutableStateFlow(hiddenChannelIds)
        override val hiddenVideoIds: Flow<Set<String>> = videoIdsState.asStateFlow()
        override val hiddenChannelIds: Flow<Set<String>> = channelIdsState.asStateFlow()
        override suspend fun hideVideo(videoId: String) {
            videoIdsState.value = videoIdsState.value + videoId
        }
        override suspend fun hideChannel(channelId: String) {
            channelIdsState.value = channelIdsState.value + channelId
        }
    }

    private class FakeSubscriptionsRepository(initial: List<SubscribedChannel> = emptyList()) : SubscriptionsRepository {
        private val state = MutableStateFlow(initial)
        override val subscriptions: Flow<List<SubscribedChannel>> = state.asStateFlow()
        override suspend fun subscribe(channel: SubscribedChannel) {}
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) {}
        override suspend fun unsubscribe(channelId: String) {}
        override fun isSubscribed(channelId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by MusicViewModel")
    }

    private class FakeWatchHistoryRepository(initial: List<HistoryEntry> = emptyList()) : WatchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) {}
        override suspend fun clear() { state.value = emptyList() }
    }

    private class FakeSearchHistoryRepository(initial: List<String> = emptyList()) : SearchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<String>> = state.asStateFlow()
        override suspend fun record(query: String) {}
        override suspend fun clear() { state.value = emptyList() }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun video(id: String, channelId: String? = null) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
    )

    private fun video(id: String, title: String, channelId: String? = null) = Video(
        id = id,
        title = title,
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
    )

    private fun buildViewModel(
        musicResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
        hiddenVideoIds: Set<String> = emptySet(),
        hiddenChannelIds: Set<String> = emptySet(),
        watchHistory: List<HistoryEntry> = emptyList(),
        searchHistory: List<String> = emptyList(),
        subscriptions: List<SubscribedChannel> = emptyList(),
    ): Pair<MusicViewModel, FakeContentSource> {
        val contentSource = FakeContentSource(musicResult)
        val viewModel = MusicViewModel(
            contentSource = contentSource,
            hiddenContentRepository = FakeHiddenContentRepository(hiddenVideoIds, hiddenChannelIds),
            watchHistoryRepository = FakeWatchHistoryRepository(watchHistory),
            searchHistoryRepository = FakeSearchHistoryRepository(searchHistory),
            subscriptionsRepository = FakeSubscriptionsRepository(subscriptions),
        )
        return viewModel to contentSource
    }

    @Test
    fun `music videos are populated from fetchMusic on init`() = runTest {
        val sample = listOf(video("1"), video("2"))
        val (viewModel, _) = buildViewModel(musicResult = AppResult.Success(sample))

        assertEquals(sample, viewModel.musicVideos.value)
        assertNull(viewModel.errorMessage.value)
    }

    @Test
    fun `a fetchMusic failure clears music videos and surfaces the error message`() = runTest {
        val (viewModel, _) = buildViewModel(musicResult = AppResult.Failure(AppError("network is down")))

        assertEquals(emptyList<Video>(), viewModel.musicVideos.value)
        assertEquals("network is down", viewModel.errorMessage.value)
    }

    @Test
    fun `hidden video ids are filtered out of the music section`() = runTest {
        val videos = listOf(video("keep"), video("hide-me"))
        val (viewModel, _) = buildViewModel(
            musicResult = AppResult.Success(videos),
            hiddenVideoIds = setOf("hide-me"),
        )

        assertEquals(listOf(video("keep")), viewModel.musicVideos.value)
    }

    @Test
    fun `hidden channel ids are filtered out of the music section`() = runTest {
        val videos = listOf(video("keep", channelId = "safe"), video("blocked", channelId = "blocked-channel"))
        val (viewModel, _) = buildViewModel(
            musicResult = AppResult.Success(videos),
            hiddenChannelIds = setOf("blocked-channel"),
        )

        assertEquals(listOf(video("keep", channelId = "safe")), viewModel.musicVideos.value)
    }

    @Test
    fun `isRefreshing starts false`() = runTest {
        val (viewModel, _) = buildViewModel()

        assertFalse(viewModel.isRefreshing.value)
    }

    @Test
    fun `refresh re-fetches the feed and flips isRefreshing true then false around it`() = runTest {
        val (viewModel, contentSource) = buildViewModel()
        assertEquals(1, contentSource.fetchMusicCallCount)

        viewModel.isRefreshing.test {
            assertFalse(awaitItem())

            viewModel.refresh()

            assertTrue(awaitItem())
            assertFalse(awaitItem())
        }
        assertEquals(2, contentSource.fetchMusicCallCount)
    }

    @Test
    fun `no signals leaves the feed in trending order and not personalized`() = runTest {
        val feed = listOf(video("1", "Pop hit"), video("2", "Rock anthem"))
        val (viewModel, _) = buildViewModel(musicResult = AppResult.Success(feed))

        assertEquals(feed, viewModel.musicVideos.value)
        assertFalse(viewModel.isPersonalized.value)
    }

    @Test
    fun `watch history re-ranks matching music to the top and flags personalized`() = runTest {
        val feed = listOf(video("1", "Pop hit"), video("2", "Jazz session"))
        val (viewModel, _) = buildViewModel(
            musicResult = AppResult.Success(feed),
            watchHistory = listOf(HistoryEntry(video("w", "Jazz masterclass"), 1_000)),
        )

        assertEquals(listOf("2", "1"), viewModel.musicVideos.value.map { it.id })
        assertTrue(viewModel.isPersonalized.value)
    }

    @Test
    fun `refresh picks up content that changed since the initial load`() = runTest {
        val (viewModel, contentSource) = buildViewModel(musicResult = AppResult.Success(listOf(video("stale"))))
        assertEquals(listOf(video("stale")), viewModel.musicVideos.value)

        contentSource.setMusicResult(AppResult.Success(listOf(video("fresh"))))
        viewModel.refresh()

        assertEquals(listOf(video("fresh")), viewModel.musicVideos.value)
    }
}

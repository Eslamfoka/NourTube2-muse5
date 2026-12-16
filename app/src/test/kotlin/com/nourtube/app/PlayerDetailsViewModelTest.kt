package com.nourtube.app

import androidx.lifecycle.SavedStateHandle
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayerDetailsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private val sampleChannel = Channel(id = "channel-1", name = "Rich Channel", avatarUrl = "https://example.com/avatar.jpg")

    private fun sampleDetails(videoId: String = "v1") = VideoDetails(
        video = Video(
            id = videoId,
            title = "Rich Title",
            channelName = sampleChannel.name,
            thumbnailUrl = "https://example.com/thumb.jpg",
            durationSeconds = 120,
            channelId = sampleChannel.id,
            channelAvatarUrl = sampleChannel.avatarUrl,
        ),
        likeCount = 42L,
        description = "A description",
        channel = sampleChannel,
        channelSubscriberCount = 1000L,
        relatedVideos = emptyList(),
    )

    /**
     * Only [fetchVideoDetails]/[fetchComments] are exercised by [PlayerDetailsViewModel] -- every
     * other [ContentSource] method throws, so an accidental future call fails loudly rather than
     * silently returning a meaningless default.
     */
    private class FakeContentSource(
        private val onDetails: suspend (String) -> AppResult<VideoDetails> = { AppResult.Failure(AppError("no fake result")) },
        private val onComments: suspend (String) -> AppResult<List<CommentItem>> = { AppResult.Failure(AppError("no fake result")) },
    ) : ContentSource {
        var detailsCallCount = 0
            private set
        var commentsCallCount = 0
            private set

        override suspend fun fetchHome(): AppResult<List<Video>> =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun fetchMusic(): AppResult<List<Video>> =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun search(query: String): AppResult<List<Video>> =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> {
            detailsCallCount++
            return onDetails(videoId)
        }
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> {
            commentsCallCount++
            return onComments(videoId)
        }
    }

    /** Mirrors ChannelViewModelTest's fake: tracks subscribe/unsubscribe calls and reflects them back through [isSubscribed]. */
    private class FakeSubscriptionsRepository(
        initiallySubscribed: Set<String> = emptySet(),
    ) : SubscriptionsRepository {
        private val subscribedIds = MutableStateFlow(initiallySubscribed)
        val subscribeCalls = mutableListOf<SubscribedChannel>()
        val unsubscribeCalls = mutableListOf<String>()

        override val subscriptions: Flow<List<SubscribedChannel>>
            get() = throw UnsupportedOperationException("not used by PlayerDetailsViewModel")

        override suspend fun subscribe(channel: SubscribedChannel) {
            subscribeCalls += channel
            subscribedIds.value = subscribedIds.value + channel.channelId
        }
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) =
            throw UnsupportedOperationException("not used by PlayerDetailsViewModel")
        override suspend fun unsubscribe(channelId: String) {
            unsubscribeCalls += channelId
            subscribedIds.value = subscribedIds.value - channelId
        }
        override fun isSubscribed(channelId: String): Flow<Boolean> = subscribedIds.map { channelId in it }
    }

    /** Mirrors PlayerLibraryBridgeTest's fake. */
    private class FakeWatchHistoryRepository : WatchHistoryRepository {
        private val state = MutableStateFlow<List<HistoryEntry>>(emptyList())
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        val recordCalls = mutableListOf<Pair<Video, Long>>()

        override suspend fun record(video: Video, watchedAtMillis: Long) {
            recordCalls += video to watchedAtMillis
            state.value = listOf(HistoryEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
        }
        override suspend fun clear() {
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

    private fun buildViewModel(
        videoId: String = "v1",
        contentSource: FakeContentSource = FakeContentSource(),
        subscriptionsRepository: FakeSubscriptionsRepository = FakeSubscriptionsRepository(),
        watchHistoryRepository: FakeWatchHistoryRepository = FakeWatchHistoryRepository(),
    ) = PlayerDetailsViewModel(
        savedStateHandle = SavedStateHandle(mapOf("videoId" to videoId)),
        contentSource = contentSource,
        subscriptionsRepository = subscriptionsRepository,
        watchHistoryRepository = watchHistoryRepository,
    )

    // ---- details ----

    @Test
    fun `details starts Loading before fetchVideoDetails resolves`() = runTest {
        val resultDeferred = CompletableDeferred<AppResult<VideoDetails>>()
        val contentSource = FakeContentSource(onDetails = { resultDeferred.await() })

        val viewModel = buildViewModel(contentSource = contentSource)

        assertTrue(viewModel.details.value is VideoDetailsUiState.Loading)
        resultDeferred.complete(AppResult.Success(sampleDetails()))
    }

    @Test
    fun `details becomes Success when fetchVideoDetails succeeds`() = runTest {
        val details = sampleDetails()
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(details) })

        val viewModel = buildViewModel(videoId = "v1", contentSource = contentSource)

        val state = viewModel.details.value
        assertTrue(state is VideoDetailsUiState.Success)
        assertEquals(details, (state as VideoDetailsUiState.Success).details)
    }

    @Test
    fun `details becomes Error when fetchVideoDetails fails`() = runTest {
        val contentSource = FakeContentSource(onDetails = { AppResult.Failure(AppError("boom")) })

        val viewModel = buildViewModel(contentSource = contentSource)

        val state = viewModel.details.value
        assertTrue(state is VideoDetailsUiState.Error)
        assertEquals("boom", (state as VideoDetailsUiState.Error).message)
    }

    @Test
    fun `fetchVideoDetails is requested with the videoId from SavedStateHandle`() = runTest {
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(sampleDetails(it)) })

        buildViewModel(videoId = "specific-video-id", contentSource = contentSource)

        assertEquals(1, contentSource.detailsCallCount)
    }

    // ---- watch-history upgrade ----

    @Test
    fun `details success records the rich video into watch history`() = runTest {
        val details = sampleDetails()
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(details) })
        val watchHistoryRepository = FakeWatchHistoryRepository()

        buildViewModel(contentSource = contentSource, watchHistoryRepository = watchHistoryRepository)

        val recorded = watchHistoryRepository.recordCalls.single().first
        assertEquals(details.video, recorded)
    }

    @Test
    fun `details failure does not touch watch history`() = runTest {
        val contentSource = FakeContentSource(onDetails = { AppResult.Failure(AppError("boom")) })
        val watchHistoryRepository = FakeWatchHistoryRepository()

        buildViewModel(contentSource = contentSource, watchHistoryRepository = watchHistoryRepository)

        assertTrue(watchHistoryRepository.recordCalls.isEmpty())
    }

    // ---- comments (lazy-load only on toggle) ----

    @Test
    fun `comments stays Idle and is not fetched until toggleComments is called`() = runTest {
        val contentSource = FakeContentSource(onComments = { AppResult.Success(emptyList()) })

        val viewModel = buildViewModel(contentSource = contentSource)

        assertTrue(viewModel.comments.value is CommentsUiState.Idle)
        assertEquals(0, contentSource.commentsCallCount)
    }

    @Test
    fun `toggleComments expands and fetches comments`() = runTest {
        val comments = listOf(CommentItem(author = "Author", text = "Nice video!", likeCount = 3L, authorAvatarUrl = null))
        val contentSource = FakeContentSource(onComments = { AppResult.Success(comments) })
        val viewModel = buildViewModel(contentSource = contentSource)

        viewModel.toggleComments()

        assertTrue(viewModel.commentsExpanded.value)
        val state = viewModel.comments.value
        assertTrue(state is CommentsUiState.Success)
        assertEquals(comments, (state as CommentsUiState.Success).comments)
        assertEquals(1, contentSource.commentsCallCount)
    }

    @Test
    fun `toggleComments becomes Error when fetchComments fails (e_g_ comments disabled)`() = runTest {
        val contentSource = FakeContentSource(onComments = { AppResult.Failure(AppError("Comments are disabled")) })
        val viewModel = buildViewModel(contentSource = contentSource)

        viewModel.toggleComments()

        val state = viewModel.comments.value
        assertTrue(state is CommentsUiState.Error)
        assertEquals("Comments are disabled", (state as CommentsUiState.Error).message)
    }

    @Test
    fun `collapsing then re-expanding comments does not re-fetch`() = runTest {
        val contentSource = FakeContentSource(onComments = { AppResult.Success(emptyList()) })
        val viewModel = buildViewModel(contentSource = contentSource)

        viewModel.toggleComments() // expand -> fetches
        assertTrue(viewModel.commentsExpanded.value)
        viewModel.toggleComments() // collapse
        viewModel.toggleComments() // expand again

        assertTrue(viewModel.commentsExpanded.value)
        assertEquals(1, contentSource.commentsCallCount)
    }

    @Test
    fun `toggleComments collapse does not change comments state`() = runTest {
        val comments = listOf(CommentItem(author = "Author", text = "Text", likeCount = null, authorAvatarUrl = null))
        val contentSource = FakeContentSource(onComments = { AppResult.Success(comments) })
        val viewModel = buildViewModel(contentSource = contentSource)

        viewModel.toggleComments() // expand
        viewModel.toggleComments() // collapse

        assertFalse(viewModel.commentsExpanded.value)
        val state = viewModel.comments.value
        assertTrue(state is CommentsUiState.Success)
        assertEquals(comments, (state as CommentsUiState.Success).comments)
    }

    // ---- subscribe toggle ----

    @Test
    fun `isSubscribed is false while details have not loaded`() = runTest {
        val resultDeferred = CompletableDeferred<AppResult<VideoDetails>>()
        val contentSource = FakeContentSource(onDetails = { resultDeferred.await() })

        val viewModel = buildViewModel(contentSource = contentSource)

        assertFalse(viewModel.isSubscribed.value)
        resultDeferred.complete(AppResult.Success(sampleDetails()))
    }

    @Test
    fun `isSubscribed reflects the repository for the loaded channel`() = runTest {
        val details = sampleDetails()
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(details) })
        val subscriptionsRepository = FakeSubscriptionsRepository(initiallySubscribed = setOf(details.channel.id))

        val viewModel = buildViewModel(contentSource = contentSource, subscriptionsRepository = subscriptionsRepository)

        assertTrue(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscribe subscribes using the loaded channel's real name and avatar`() = runTest {
        val details = sampleDetails()
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(details) })
        val subscriptionsRepository = FakeSubscriptionsRepository()
        val viewModel = buildViewModel(contentSource = contentSource, subscriptionsRepository = subscriptionsRepository)
        val beforeMillis = System.currentTimeMillis()

        viewModel.toggleSubscribe()

        val subscribed = subscriptionsRepository.subscribeCalls.single()
        assertEquals(details.channel.id, subscribed.channelId)
        assertEquals(details.channel.name, subscribed.name)
        assertEquals(details.channel.avatarUrl, subscribed.avatarUrl)
        assertTrue(subscribed.subscribedAtMillis >= beforeMillis)
        assertTrue(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscribe unsubscribes when already subscribed`() = runTest {
        val details = sampleDetails()
        val contentSource = FakeContentSource(onDetails = { AppResult.Success(details) })
        val subscriptionsRepository = FakeSubscriptionsRepository(initiallySubscribed = setOf(details.channel.id))
        val viewModel = buildViewModel(contentSource = contentSource, subscriptionsRepository = subscriptionsRepository)

        viewModel.toggleSubscribe()

        assertEquals(listOf(details.channel.id), subscriptionsRepository.unsubscribeCalls)
        assertTrue(subscriptionsRepository.subscribeCalls.isEmpty())
        assertFalse(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscribe is a no-op while details have not loaded yet`() = runTest {
        val contentSource = FakeContentSource(onDetails = { AppResult.Failure(AppError("boom")) })
        val subscriptionsRepository = FakeSubscriptionsRepository()
        val viewModel = buildViewModel(contentSource = contentSource, subscriptionsRepository = subscriptionsRepository)

        viewModel.toggleSubscribe()

        assertTrue(subscriptionsRepository.subscribeCalls.isEmpty())
        assertTrue(subscriptionsRepository.unsubscribeCalls.isEmpty())
    }
}

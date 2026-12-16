package com.nourtube.app.feature.browse

import androidx.lifecycle.SavedStateHandle
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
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
class ChannelViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeContentSource(
        private val channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
    ) : ContentSource {
        val fetchedChannelIds = mutableListOf<String>()

        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> {
            fetchedChannelIds += channelId
            return channelResults[channelId] ?: AppResult.Failure(AppError("no fake result for $channelId"))
        }
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            AppResult.Success(emptyList())
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not used by ChannelViewModel"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not used by ChannelViewModel"))
    }

    /** Tracks subscribe/unsubscribe calls and reflects them back through [isSubscribed], the same way the real DataStore-backed repository would. */
    private class FakeSubscriptionsRepository(
        initiallySubscribed: Set<String> = emptySet(),
    ) : SubscriptionsRepository {
        private val subscribedIds = MutableStateFlow(initiallySubscribed)
        val subscribeCalls = mutableListOf<SubscribedChannel>()
        val unsubscribeCalls = mutableListOf<String>()

        // A custom getter, not a `= throw ...` initializer -- the latter would throw eagerly
        // during construction (a property initializer runs immediately), before any test gets a
        // chance to exercise the parts of ChannelViewModel that don't touch this property.
        override val subscriptions: Flow<List<SubscribedChannel>>
            get() = throw UnsupportedOperationException("not used by ChannelViewModel")

        override suspend fun subscribe(channel: SubscribedChannel) {
            subscribeCalls += channel
            subscribedIds.value = subscribedIds.value + channel.channelId
        }

        override suspend fun subscribeAll(channels: List<SubscribedChannel>) =
            throw UnsupportedOperationException("not used by ChannelViewModel")

        override suspend fun unsubscribe(channelId: String) {
            unsubscribeCalls += channelId
            subscribedIds.value = subscribedIds.value - channelId
        }

        override fun isSubscribed(channelId: String): Flow<Boolean> = subscribedIds.map { channelId in it }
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

    private fun buildViewModel(
        rawChannelId: String,
        channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
        initiallySubscribed: Set<String> = emptySet(),
    ): Triple<ChannelViewModel, FakeContentSource, FakeSubscriptionsRepository> {
        // Navigation Component decodes route args before they land in SavedStateHandle, so tests
        // put the already-decoded canonical channel URL in directly -- no encode/decode round trip.
        val contentSource = FakeContentSource(channelResults)
        val repository = FakeSubscriptionsRepository(initiallySubscribed)
        val viewModel = ChannelViewModel(
            savedStateHandle = SavedStateHandle(mapOf("channelId" to rawChannelId)),
            contentSource = contentSource,
            subscriptionsRepository = repository,
        )
        return Triple(viewModel, contentSource, repository)
    }

    @Test
    fun `channelId is used as-is from SavedStateHandle, without being decoded again`() = runTest {
        // A channel URL containing characters that would be corrupted (literal '+' turned into a
        // space) or crash (an invalid '%' escape) if the value were decoded a second time, on top
        // of the decoding Navigation Component already performs before populating SavedStateHandle.
        val rawChannelId = "https://www.youtube.com/channel/UC+123?x=100%"
        val channel = Channel(rawChannelId, "Some Channel", "avatar-url")
        val (viewModel, contentSource, _) = buildViewModel(
            rawChannelId = rawChannelId,
            channelResults = mapOf(rawChannelId to AppResult.Success(ChannelContent(channel, listOf(video("v1", rawChannelId))))),
        )

        assertEquals(channel, viewModel.channel.value)
        assertEquals(listOf(video("v1", rawChannelId)), viewModel.videos.value)
        assertEquals(listOf(rawChannelId), contentSource.fetchedChannelIds)
        assertNull(viewModel.errorMessage.value)
    }

    // --- v1.11.9: channel pages are chronological, newest first --------------------------------

    private fun datedVideo(id: String, channelId: String, uploadedAtMillis: Long?) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
        uploadedAtMillis = uploadedAtMillis,
    )

    /**
     * The screen used to render whatever order the extractor returned, which is not reliably
     * newest-first: a pinned upload, a shorts shelf or a "popular" sort all disturb it.
     */
    @Test
    fun `channel videos are sorted newest first regardless of the order fetched`() = runTest {
        val id = "https://www.youtube.com/channel/UCsort"
        val day = 24L * 60 * 60 * 1000
        val fetchedOutOfOrder = listOf(
            datedVideo("middle", id, 1_700_000_000_000L - 5 * day),
            datedVideo("oldest", id, 1_700_000_000_000L - 40 * day),
            datedVideo("newest", id, 1_700_000_000_000L - 1 * day),
        )
        val (viewModel, _, _) = buildViewModel(
            rawChannelId = id,
            channelResults = mapOf(
                id to AppResult.Success(ChannelContent(Channel(id, "Channel", ""), fetchedOutOfOrder)),
            ),
        )

        assertEquals(listOf("newest", "middle", "oldest"), viewModel.videos.value.map { it.id })
    }

    /** Unknown upload dates sort last -- they are not dropped, because a channel page is the whole channel. */
    @Test
    fun `videos with an unknown upload date sort last but are kept`() = runTest {
        val id = "https://www.youtube.com/channel/UCnulls"
        val videos = listOf(
            datedVideo("undated", id, null),
            datedVideo("dated", id, 1_700_000_000_000L),
        )
        val (viewModel, _, _) = buildViewModel(
            rawChannelId = id,
            channelResults = mapOf(id to AppResult.Success(ChannelContent(Channel(id, "Channel", ""), videos))),
        )

        assertEquals(listOf("dated", "undated"), viewModel.videos.value.map { it.id })
    }

    /**
     * A channel page is not the subscriptions feed: no recency window and no cap, whether or not the
     * user is subscribed. Ordering must be the only thing that changed.
     */
    @Test
    fun `an unsubscribed channel page keeps every video, however old`() = runTest {
        val id = "https://www.youtube.com/channel/UCold"
        val year = 365L * 24 * 60 * 60 * 1000
        val videos = (1..60).map { datedVideo("v$it", id, 1_700_000_000_000L - it * year / 12) }
        val (viewModel, _, repository) = buildViewModel(
            rawChannelId = id,
            channelResults = mapOf(id to AppResult.Success(ChannelContent(Channel(id, "Channel", ""), videos))),
            initiallySubscribed = emptySet(),
        )

        assertFalse(viewModel.isSubscribed.value)
        assertEquals(60, viewModel.videos.value.size)
        assertEquals("v1", viewModel.videos.value.first().id)
        assertTrue(repository.subscribeCalls.isEmpty())
    }

    @Test
    fun `errorMessage is set when fetchChannel fails`() = runTest {
        val rawChannelId = "https://example.com/channel/broken"
        val (viewModel, _, _) = buildViewModel(
            rawChannelId = rawChannelId,
            channelResults = mapOf(rawChannelId to AppResult.Failure(AppError("channel unavailable"))),
        )

        assertEquals("channel unavailable", viewModel.errorMessage.value)
        assertNull(viewModel.channel.value)
        assertTrue(viewModel.videos.value.isEmpty())
    }

    @Test
    fun `isSubscribed reflects the repository's current state`() = runTest {
        val rawChannelId = "https://example.com/channel/subscribed-one"
        val (viewModel, _, _) = buildViewModel(rawChannelId = rawChannelId, initiallySubscribed = setOf(rawChannelId))

        assertTrue(viewModel.isSubscribed.value)
    }

    @Test
    fun `isSubscribed is false when the repository has no record of this channel`() = runTest {
        val rawChannelId = "https://example.com/channel/not-subscribed"
        val (viewModel, _, _) = buildViewModel(rawChannelId = rawChannelId)

        assertFalse(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscription subscribes using the loaded channel's metadata when not yet subscribed`() = runTest {
        val rawChannelId = "https://example.com/channel/to-subscribe"
        val channel = Channel(rawChannelId, "To Subscribe", "avatar-url")
        val (viewModel, _, repository) = buildViewModel(
            rawChannelId = rawChannelId,
            channelResults = mapOf(rawChannelId to AppResult.Success(ChannelContent(channel, emptyList()))),
        )
        val beforeMillis = System.currentTimeMillis()

        viewModel.toggleSubscription()

        assertEquals(1, repository.subscribeCalls.size)
        val stored = repository.subscribeCalls.single()
        assertEquals(rawChannelId, stored.channelId)
        assertEquals("To Subscribe", stored.name)
        assertEquals("avatar-url", stored.avatarUrl)
        assertTrue(stored.subscribedAtMillis >= beforeMillis)
        assertTrue(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscription unsubscribes when already subscribed`() = runTest {
        val rawChannelId = "https://example.com/channel/to-unsubscribe"
        val channel = Channel(rawChannelId, "To Unsubscribe", "avatar-url")
        val (viewModel, _, repository) = buildViewModel(
            rawChannelId = rawChannelId,
            channelResults = mapOf(rawChannelId to AppResult.Success(ChannelContent(channel, emptyList()))),
            initiallySubscribed = setOf(rawChannelId),
        )

        viewModel.toggleSubscription()

        assertEquals(listOf(rawChannelId), repository.unsubscribeCalls)
        assertTrue(repository.subscribeCalls.isEmpty())
        assertFalse(viewModel.isSubscribed.value)
    }

    @Test
    fun `toggleSubscription is a no-op when the channel metadata has not loaded yet`() = runTest {
        val rawChannelId = "https://example.com/channel/never-resolves"
        // No channelResults entry -- fetchChannel fails, so `channel` stays null forever.
        val (viewModel, _, repository) = buildViewModel(rawChannelId = rawChannelId)

        viewModel.toggleSubscription()

        assertTrue(repository.subscribeCalls.isEmpty())
        assertTrue(repository.unsubscribeCalls.isEmpty())
    }
}

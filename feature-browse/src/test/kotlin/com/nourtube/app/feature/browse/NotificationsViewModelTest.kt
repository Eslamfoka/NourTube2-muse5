package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.InboxStateRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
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
class NotificationsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    private class FakeContentSource(
        private val channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
    ) : ContentSource {
        override suspend fun fetchHome(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        val fetchedChannelIds = mutableListOf<String>()

        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> {
            fetchedChannelIds += channelId
            return channelResults[channelId] ?: AppResult.Failure(AppError("no fake result for $channelId"))
        }
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            AppResult.Success(emptyList())
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not used by NotificationsViewModel"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not used by NotificationsViewModel"))
    }

    private class FakeSubscriptionsRepository(initial: List<SubscribedChannel>) : SubscriptionsRepository {
        override val subscriptions: Flow<List<SubscribedChannel>> = MutableStateFlow(initial).asStateFlow()
        override suspend fun subscribe(channel: SubscribedChannel) = throw UnsupportedOperationException("not used by NotificationsViewModel")
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) = throw UnsupportedOperationException("not used by NotificationsViewModel")
        override suspend fun unsubscribe(channelId: String) = throw UnsupportedOperationException("not used by NotificationsViewModel")
        override fun isSubscribed(channelId: String): Flow<Boolean> = throw UnsupportedOperationException("not used by NotificationsViewModel")
    }

    private class FakeInboxStateRepository(initialLastOpenedMillis: Long) : InboxStateRepository {
        private val state = MutableStateFlow(initialLastOpenedMillis)
        val markOpenedCalls = mutableListOf<Long>()
        override val lastOpenedMillis: Flow<Long> = state.asStateFlow()
        override suspend fun markOpened(nowMillis: Long) {
            markOpenedCalls += nowMillis
            state.value = nowMillis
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

    private fun video(id: String, channelId: String? = null, uploadedAtMillis: Long? = null) = Video(
        id = id,
        title = "Video $id",
        channelName = "Channel",
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
        uploadedAtMillis = uploadedAtMillis,
    )

    private fun subscribedChannel(channelId: String) =
        SubscribedChannel(channelId = channelId, name = "Name $channelId", avatarUrl = "", subscribedAtMillis = 0L)

    private class Harness(
        val viewModel: NotificationsViewModel,
        val inboxStateRepository: FakeInboxStateRepository,
        val cache: SubscriptionsFeedCache,
        val contentSource: FakeContentSource,
    )

    /** Inside the real 48-hour window, since the refresher reads the wall clock. */
    private val now = System.currentTimeMillis()
    private val hourMs = 60L * 60L * 1000L

    /**
     * v1.11.8: the inbox no longer fans out across every subscribed channel itself -- it reads the
     * shared cached feed. Tests therefore seed [FakeSubscriptionsFeedStore] and assert the
     * annotation, with [channelResults] only mattering when the cache is deliberately left stale.
     */
    private fun buildViewModel(
        cachedFeed: List<Video> = emptyList(),
        cacheRefreshedAt: Long = now,
        channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
        subscriptions: List<SubscribedChannel> = emptyList(),
        lastOpenedMillis: Long = 0L,
        cache: SubscriptionsFeedCache = SubscriptionsFeedCache(),
    ): Harness {
        val inboxStateRepository = FakeInboxStateRepository(lastOpenedMillis)
        val contentSource = FakeContentSource(channelResults)
        val refresher = SubscriptionsFeedRefresher(
            contentSource = contentSource,
            subscriptionsRepository = FakeSubscriptionsRepository(subscriptions),
            feedStore = FakeSubscriptionsFeedStore(cachedFeed, cacheRefreshedAt),
            subscriptionsFeedCache = cache,
            kidsModeSettings = FakeKidsModeSettings(),
        )
        val viewModel = NotificationsViewModel(
            feedRefresher = refresher,
            inboxStateRepository = inboxStateRepository,
        )
        return Harness(viewModel, inboxStateRepository, cache, contentSource)
    }

    @Test
    fun `entries uploaded after lastOpenedMillis are marked new, others are not`() = runTest {
        val harness = buildViewModel(
            cachedFeed = listOf(
                video("new", channelId = "ch1", uploadedAtMillis = 500),
                video("old", channelId = "ch1", uploadedAtMillis = 100),
                video("no-date", channelId = "ch1", uploadedAtMillis = null),
            ),
            lastOpenedMillis = 200L,
        )

        val itemsById = harness.viewModel.items.value.associateBy { it.video.id }
        assertTrue(itemsById.getValue("new").isNew)
        assertTrue(!itemsById.getValue("old").isNew)
        assertTrue(!itemsById.getValue("no-date").isNew)
    }

    @Test
    fun `markOpened is called exactly once, after items have been computed against the old lastOpenedMillis`() = runTest {
        val beforeMillis = System.currentTimeMillis()
        val harness = buildViewModel(
            cachedFeed = listOf(video("v1", channelId = "ch1", uploadedAtMillis = 500)),
            lastOpenedMillis = 200L,
        )
        val afterMillis = System.currentTimeMillis()

        assertEquals(1, harness.inboxStateRepository.markOpenedCalls.size)
        val markedAt = harness.inboxStateRepository.markOpenedCalls.single()
        assertTrue(markedAt in beforeMillis..afterMillis)
        // The item was computed as "new" against the OLD lastOpenedMillis (200), not the new one
        // markOpened just wrote -- proving the read-then-mark ordering the class KDoc documents.
        assertTrue(harness.viewModel.items.value.single().isNew)
    }

    @Test
    fun `a fresh cache means opening the inbox costs no channel fetches`() = runTest {
        // The reason this screen was moved onto the shared feed: it used to fan out across every
        // subscribed channel on every open, on top of Home and Subscriptions doing the same.
        val harness = buildViewModel(
            cachedFeed = listOf(video("v1", channelId = "ch1", uploadedAtMillis = now - hourMs)),
            cacheRefreshedAt = now,
            subscriptions = listOf(subscribedChannel("ch1")),
        )

        assertEquals(listOf("v1"), harness.viewModel.items.value.map { it.video.id })
        assertTrue(harness.contentSource.fetchedChannelIds.isEmpty())
    }

    @Test
    fun `a stale cache is refreshed before the inbox is annotated`() = runTest {
        val harness = buildViewModel(
            cachedFeed = emptyList(),
            cacheRefreshedAt = now - 60 * 60 * 1000L,
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(video("fetched", channelId = "ch1", uploadedAtMillis = now - hourMs)),
                    ),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1")),
        )

        assertEquals(listOf("ch1"), harness.contentSource.fetchedChannelIds)
        assertEquals(listOf("fetched"), harness.viewModel.items.value.map { it.video.id })
    }

    @Test
    fun `a per-channel fetch failure is tolerated -- other channels videos still show`() = runTest {
        val harness = buildViewModel(
            cacheRefreshedAt = now - 60 * 60 * 1000L,
            channelResults = mapOf(
                "ch-ok" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-ok", "Ok", ""),
                        listOf(video("ok", channelId = "ch-ok", uploadedAtMillis = now - hourMs)),
                    ),
                ),
                "ch-fail" to AppResult.Failure(AppError("channel unavailable")),
            ),
            subscriptions = listOf(subscribedChannel("ch-fail"), subscribedChannel("ch-ok")),
        )

        assertEquals(listOf("ok"), harness.viewModel.items.value.map { it.video.id })
    }

    @Test
    fun `items and cache stay empty when there are no subscriptions`() = runTest {
        val cache = SubscriptionsFeedCache()
        val harness = buildViewModel(subscriptions = emptyList(), cache = cache)

        assertTrue(harness.viewModel.items.value.isEmpty())
        assertEquals(0L, cache.newestUploadMillis.value)
        assertEquals(1, harness.inboxStateRepository.markOpenedCalls.size)
    }
}

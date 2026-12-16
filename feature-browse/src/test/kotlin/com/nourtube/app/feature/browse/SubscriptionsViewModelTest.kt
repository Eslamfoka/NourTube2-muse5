package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.DispatcherProvider
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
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
class SubscriptionsViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /** Mirrors [com.nourtube.app.feature.browse.BrowseViewModelTest]'s `FakeContentSource`: a channelId with no entry fails, matching an unresolvable channel. */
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
            AppResult.Failure(AppError("not used by SubscriptionsViewModel"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not used by SubscriptionsViewModel"))
    }

    private class FakeSubscriptionsRepository(
        initial: List<SubscribedChannel> = emptyList(),
    ) : SubscriptionsRepository {
        private val state = MutableStateFlow(initial)
        override val subscriptions: Flow<List<SubscribedChannel>> = state.asStateFlow()

        /** Records every [subscribeAll] call's argument list -- lets tests assert a bulk import performs exactly one batch call, not one per row. */
        val subscribeAllCalls = mutableListOf<List<SubscribedChannel>>()

        override suspend fun subscribe(channel: SubscribedChannel) {
            state.value = listOf(channel) + state.value.filterNot { it.channelId == channel.channelId }
        }
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) {
            subscribeAllCalls += channels
            if (channels.isEmpty()) return
            // Mirrors SubscriptionsRepositoryImpl.subscribeAll's real semantics: dedupe the batch
            // by channelId (last occurrence wins), then merge it in front of any pre-existing
            // subscriptions the batch doesn't touch.
            val deduped = LinkedHashMap<String, SubscribedChannel>()
            channels.forEach { deduped[it.channelId] = it }
            val withoutBatch = state.value.filterNot { it.channelId in deduped.keys }
            state.value = deduped.values.toList() + withoutBatch
        }
        override suspend fun unsubscribe(channelId: String) {
            state.value = state.value.filterNot { it.channelId == channelId }
        }
        override fun isSubscribed(channelId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by SubscriptionsViewModel")

        private val orderState = MutableStateFlow(emptyList<String>())
        override val channelOrder: Flow<List<String>> = orderState.asStateFlow()

        /** Every order written, so a test can assert the whole list is persisted rather than a delta. */
        val setChannelOrderCalls = mutableListOf<List<String>>()

        override suspend fun setChannelOrder(channelIds: List<String>) {
            setChannelOrderCalls += channelIds
            orderState.value = channelIds
            // Mirrors SubscriptionsRepositoryImpl: the emitted subscription order follows the saved
            // order, with anything unordered after it. (The real reconciliation lives in
            // :library-impl's orderSubscriptions, which this module cannot see -- it has its own
            // seven-case test suite there.)
            val byId = state.value.associateBy { it.channelId }
            val ordered = channelIds.distinct().mapNotNull { byId[it] }
            val orderedIds = ordered.map { it.channelId }.toSet()
            state.value = ordered + state.value.filterNot { it.channelId in orderedIds }
        }
    }

    /** Routes every [DispatcherProvider] dispatcher to a single test dispatcher, so `withContext(dispatcherProvider.io)` in [SubscriptionsViewModel.importFromTakeout] doesn't hop onto a real background thread during tests. */
    private class FakeDispatcherProvider(dispatcher: CoroutineDispatcher) : DispatcherProvider {
        override val io: CoroutineDispatcher = dispatcher
        override val default: CoroutineDispatcher = dispatcher
        override val main: CoroutineDispatcher = dispatcher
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

    private fun subscribedChannel(channelId: String, subscribedAtMillis: Long) =
        SubscribedChannel(channelId = channelId, name = "Name $channelId", avatarUrl = "avatar-$channelId", subscribedAtMillis = subscribedAtMillis)

    /** Opened-but-not-finished videos live here; the feed reads it so a video you've seen leaves. */
    private class FakeWatchHistoryRepository(initial: List<HistoryEntry> = emptyList()) : WatchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: kotlinx.coroutines.flow.Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) {
            state.value = listOf(HistoryEntry(video, watchedAtMillis)) + state.value.filterNot { it.video.id == video.id }
        }
        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class Harness(
        val viewModel: SubscriptionsViewModel,
        val contentSource: FakeContentSource,
        val repository: FakeSubscriptionsRepository,
        val cache: SubscriptionsFeedCache,
        val feedStore: FakeSubscriptionsFeedStore,
        val watched: FakeWatchedVideosRepository,
        val kidsMode: FakeKidsModeSettings,
    )

    /**
     * Builds the view model over a REAL [SubscriptionsFeedRefresher] wired to fake stores, so the
     * cache-first / refresh-when-stale behaviour under test is the shipping one rather than a stub.
     */
    private fun buildViewModel(
        channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
        subscriptions: List<SubscribedChannel> = emptyList(),
        cache: SubscriptionsFeedCache = SubscriptionsFeedCache(),
        feedStore: FakeSubscriptionsFeedStore = FakeSubscriptionsFeedStore(),
        watched: FakeWatchedVideosRepository = FakeWatchedVideosRepository(),
        watchHistory: FakeWatchHistoryRepository = FakeWatchHistoryRepository(),
        dispatcherProvider: DispatcherProvider = FakeDispatcherProvider(dispatcher),
        // ONE instance, shared by the refresher and the view model. Two would be two copies of the
        // state: the view model would flip a switch the refresher never sees, and the kids tests
        // would pass while the shipping wiring (a @Singleton binding) was broken.
        kidsMode: FakeKidsModeSettings = FakeKidsModeSettings(),
    ): Harness {
        val contentSource = FakeContentSource(channelResults)
        val repository = FakeSubscriptionsRepository(subscriptions)
        val refresher = SubscriptionsFeedRefresher(
            contentSource = contentSource,
            subscriptionsRepository = repository,
            feedStore = feedStore,
            subscriptionsFeedCache = cache,
            kidsModeSettings = kidsMode,
        )
        val viewModel = SubscriptionsViewModel(
            subscriptionsRepository = repository,
            feedRefresher = refresher,
            watchedVideosRepository = watched,
            watchHistoryRepository = watchHistory,
            dispatcherProvider = dispatcherProvider,
            kidsModeSettings = kidsMode,
        )
        return Harness(viewModel, contentSource, repository, cache, feedStore, watched, kidsMode)
    }

    // --- v1.11.8: the 48-hour feed, cache-first, unwatched only ---------------------------
    //
    // The old tests here asserted a 3-videos-per-channel cap and an overall cap of 50. Both were
    // DELETED in v1.11.8 -- they were the reason the owner could not see everything their channels
    // posted -- so the tests asserting them are replaced rather than adjusted.

    /** Inside the real 48-hour window, since the view model reads the wall clock. */
    private val now = System.currentTimeMillis()
    private val hourMs = 60L * 60L * 1000L

    @Test
    fun `channels reflects the subscriptions repository's list`() = runTest {
        val subscriptions = listOf(subscribedChannel("ch1", 1000), subscribedChannel("ch2", 2000))
        val harness = buildViewModel(subscriptions = subscriptions)

        assertEquals(subscriptions, harness.viewModel.channels.value)
    }

    @Test
    fun `feed and channels are empty when there are no subscriptions`() = runTest {
        val harness = buildViewModel(subscriptions = emptyList())
        harness.viewModel.onOpened()

        assertTrue(harness.viewModel.channels.value.isEmpty())
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())
        assertTrue(harness.contentSource.fetchedChannelIds.isEmpty())
    }

    @Test
    fun `every subscription is fetched, not just a few`() = runTest {
        val subscriptions = (1..7).map { subscribedChannel("ch$it", subscribedAtMillis = it.toLong()) }
        val channelResults = subscriptions.associate { sub ->
            sub.channelId to AppResult.Success(
                ChannelContent(
                    Channel(sub.channelId, sub.name, ""),
                    listOf(video("v-" + sub.channelId, channelId = sub.channelId, uploadedAtMillis = now - hourMs)),
                ),
            )
        }
        val harness = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        harness.viewModel.onOpened()

        assertEquals(7, harness.contentSource.fetchedChannelIds.size)
        assertEquals(7, harness.viewModel.feedVideos.value.size)
    }

    @Test
    fun `there is no per-channel cap -- all of a channel's recent uploads show`() = runTest {
        // The old contract took 3. A channel that posts 10 times in two days now shows 10.
        val uploads = (1..10).map { video("v$it", channelId = "ch1", uploadedAtMillis = now - it * hourMs) }
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), uploads)),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        harness.viewModel.onOpened()

        assertEquals(10, harness.viewModel.feedVideos.value.size)
    }

    @Test
    fun `there is no overall cap -- a hundred recent uploads all show`() = runTest {
        val subscriptions = (1..20).map { subscribedChannel("ch$it", subscribedAtMillis = it.toLong()) }
        val channelResults = subscriptions.associate { sub ->
            val videos = (1..5).map { i ->
                video("v-" + sub.channelId + "-" + i, channelId = sub.channelId, uploadedAtMillis = now - i * hourMs)
            }
            sub.channelId to AppResult.Success(ChannelContent(Channel(sub.channelId, sub.name, ""), videos))
        }
        val harness = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        harness.viewModel.onOpened()

        assertEquals(100, harness.viewModel.feedVideos.value.size)
    }

    @Test
    fun `uploads older than 48 hours are excluded`() = runTest {
        val fresh = video("fresh", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val stale = video("stale", channelId = "ch1", uploadedAtMillis = now - 100 * hourMs)
        val undated = video("undated", channelId = "ch1", uploadedAtMillis = null)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(fresh, stale, undated))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("fresh"), harness.viewModel.feedVideos.value.map { it.id })
    }

    // --- v1.11.12: an OPENED video leaves the feed ------------------------------------------

    /**
     * The owner's report: "the new video, when I see it, still appears as new."
     *
     * `WatchedRule`'s 60% threshold (their own earlier correction — a two-hour film is not watched
     * after two minutes) governs Library ▸ Watched and is deliberately unchanged. What was missing
     * is that opening a video is ALSO a signal, already recorded in watch history by
     * `PlayerLibraryBridge.onVideoOpened`, and the feed was ignoring it.
     */
    @Test
    fun `a video that was opened but not finished leaves both the feed and the New category`() = runTest {
        val history = FakeWatchHistoryRepository()
        val opened = video("opened", channelId = "ch1", uploadedAtMillis = now - 2 * hourMs)
        val untouched = video("untouched", channelId = "ch1", uploadedAtMillis = now - 30 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(opened, untouched))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watchHistory = history,
        )
        harness.viewModel.onOpened()
        assertEquals(listOf("opened"), harness.viewModel.feedVideos.value.map { it.id })

        // Opening it records history -- no 60% watch, no markWatched.
        history.record(opened, now)

        assertTrue(harness.viewModel.feedVideos.value.isEmpty())
        assertEquals(listOf("untouched"), harness.viewModel.newCategoryVideos.value.map { it.id })
    }

    /** Opening one video must not disturb the rest of the feed. */
    @Test
    fun `opening one video leaves the other unwatched ones in place`() = runTest {
        val history = FakeWatchHistoryRepository()
        val a = video("a", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val b = video("b", channelId = "ch1", uploadedAtMillis = now - 2 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(a, b))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watchHistory = history,
        )
        harness.viewModel.onOpened()

        history.record(a, now)

        assertEquals(listOf("b"), harness.viewModel.feedVideos.value.map { it.id })
    }

    // --- v1.11.9: 24-hour main feed, 48-hour New category ------------------------------------

    /**
     * The change the owner asked for, end to end through the view model: one cache, two windows.
     * The 30-hour-old upload is the discriminator -- in New, absent from the main feed.
     */
    @Test
    fun `the main feed is 24 hours and the New category is 48`() = runTest {
        val today = video("today", channelId = "ch1", uploadedAtMillis = now - 3 * hourMs)
        val yesterday = video("yesterday", channelId = "ch1", uploadedAtMillis = now - 30 * hourMs)
        val old = video("old", channelId = "ch1", uploadedAtMillis = now - 60 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(Channel("ch1", "Ch1", ""), listOf(today, yesterday, old)),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("today"), harness.viewModel.feedVideos.value.map { it.id })
        assertEquals(listOf("today", "yesterday"), harness.viewModel.newCategoryVideos.value.map { it.id })
    }

    /** Watched state is persistent and applies to both partitions identically. */
    @Test
    fun `a watched video leaves both the feed and the New category`() = runTest {
        val watched = FakeWatchedVideosRepository()
        val recent = video("recent", channelId = "ch1", uploadedAtMillis = now - 2 * hourMs)
        val older = video("older", channelId = "ch1", uploadedAtMillis = now - 30 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(recent, older))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watched = watched,
        )
        harness.viewModel.onOpened()
        assertEquals(listOf("recent"), harness.viewModel.feedVideos.value.map { it.id })
        assertEquals(listOf("recent", "older"), harness.viewModel.newCategoryVideos.value.map { it.id })

        watched.markWatched(older, now)

        assertEquals(listOf("recent"), harness.viewModel.feedVideos.value.map { it.id })
        assertEquals(listOf("recent"), harness.viewModel.newCategoryVideos.value.map { it.id })
    }

    /** The New category obeys the drag order too, then newest-first inside each channel. */
    @Test
    fun `the New category keeps the user's channel order and sorts newest first within a channel`() = runTest {
        val subscriptions = listOf(subscribedChannel("ch-first", 1000), subscribedChannel("ch-second", 2000))
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch-first" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-first", "First", ""),
                        listOf(
                            video("first-old", channelId = "ch-first", uploadedAtMillis = now - 40 * hourMs),
                            video("first-new", channelId = "ch-first", uploadedAtMillis = now - 2 * hourMs),
                        ),
                    ),
                ),
                "ch-second" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-second", "Second", ""),
                        listOf(video("second", channelId = "ch-second", uploadedAtMillis = now - hourMs)),
                    ),
                ),
            ),
            subscriptions = subscriptions,
        )
        harness.repository.setChannelOrder(listOf("ch-first", "ch-second"))

        harness.viewModel.refresh()

        // ch-first's two, newest first, then ch-second's -- even though "second" is the most recent.
        assertEquals(
            listOf("first-new", "first-old", "second"),
            harness.viewModel.newCategoryVideos.value.map { it.id },
        )
    }

    /** No duplicates, even when two channels surface the same video (a collaboration re-upload). */
    @Test
    fun `the New category contains no duplicate videos`() = runTest {
        val shared = video("shared", channelId = "ch1", uploadedAtMillis = now - 30 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(shared))),
                "ch2" to AppResult.Success(ChannelContent(Channel("ch2", "Ch2", ""), listOf(shared))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000), subscribedChannel("ch2", 2000)),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("shared"), harness.viewModel.newCategoryVideos.value.map { it.id })
    }

    /** No cap on the New category either -- it is the "show me everything recent" surface. */
    @Test
    fun `the New category applies no video-count cap`() = runTest {
        val subscriptions = (1..20).map { subscribedChannel("ch$it", subscribedAtMillis = it.toLong()) }
        // Ages deliberately avoid the exact 24h and 48h boundaries: `now` is captured when the test
        // class is constructed and the view model reads the wall clock a few milliseconds later, so
        // a boundary-exact age lands on whichever side the clock happens to be on.
        val ages = listOf(6L, 12L, 18L, 30L, 40L)
        val channelResults = subscriptions.associate { sub ->
            val videos = ages.mapIndexed { i, age ->
                video("v-" + sub.channelId + "-" + i, channelId = sub.channelId, uploadedAtMillis = now - age * hourMs)
            }
            sub.channelId to AppResult.Success(ChannelContent(Channel(sub.channelId, sub.name, ""), videos))
        }
        val harness = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        harness.viewModel.onOpened()

        // All five per channel are inside 48h; the 6/12/18-hour ones are inside 24h.
        assertEquals(100, harness.viewModel.newCategoryVideos.value.size)
        assertEquals(60, harness.viewModel.feedVideos.value.size)
    }

    /** Switching tabs is pure view state and must never trigger a fetch. */
    @Test
    fun `selecting a tab does not fetch`() = runTest {
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), emptyList())),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )
        harness.viewModel.onOpened()
        val fetchesAfterOpen = harness.contentSource.fetchedChannelIds.size

        harness.viewModel.selectTab(SubscriptionsTab.New)
        harness.viewModel.selectTab(SubscriptionsTab.Recent)

        assertEquals(SubscriptionsTab.Recent, harness.viewModel.selectedTab.value)
        assertEquals(fetchesAfterOpen, harness.contentSource.fetchedChannelIds.size)
    }

    @Test
    fun `the user's channel order drives the feed, ahead of recency`() = runTest {
        val subscriptions = listOf(subscribedChannel("ch-first", 1000), subscribedChannel("ch-second", 2000))
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch-first" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-first", "First", ""),
                        listOf(video("older", channelId = "ch-first", uploadedAtMillis = now - 10 * hourMs)),
                    ),
                ),
                "ch-second" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-second", "Second", ""),
                        listOf(video("newer", channelId = "ch-second", uploadedAtMillis = now - hourMs)),
                    ),
                ),
            ),
            subscriptions = subscriptions,
        )
        harness.repository.setChannelOrder(listOf("ch-first", "ch-second"))

        harness.viewModel.refresh()

        // "newer" is more recent, but ch-first is ordered first -- which is the point of dragging.
        assertEquals(listOf("older", "newer"), harness.viewModel.feedVideos.value.map { it.id })
    }

    @Test
    fun `a watched video leaves the feed but is not deleted from the cache`() = runTest {
        val watched = FakeWatchedVideosRepository()
        val seen = video("seen", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val unseen = video("unseen", channelId = "ch1", uploadedAtMillis = now - 2 * hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(seen, unseen))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watched = watched,
        )
        harness.viewModel.onOpened()
        assertEquals(listOf("seen", "unseen"), harness.viewModel.feedVideos.value.map { it.id })

        watched.markWatched(seen, now)

        assertEquals(listOf("unseen"), harness.viewModel.feedVideos.value.map { it.id })
        // Still cached, so un-marking restores it and a refresh cannot resurface it as new.
        assertEquals(listOf("seen", "unseen"), harness.feedStore.feed.first().map { it.id })
    }

    @Test
    fun `un-marking a video returns it to the feed`() = runTest {
        val watched = FakeWatchedVideosRepository()
        val seen = video("seen", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(seen))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watched = watched,
        )
        harness.viewModel.onOpened()
        watched.markWatched(seen, now)
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())

        watched.unmarkWatched("seen")

        assertEquals(listOf("seen"), harness.viewModel.feedVideos.value.map { it.id })
    }

    @Test
    fun `opening the page renders the cache without fetching when it is fresh`() = runTest {
        val cached = video("cached", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val harness = buildViewModel(
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            feedStore = FakeSubscriptionsFeedStore(initialFeed = listOf(cached), initialRefreshedAt = now),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("cached"), harness.viewModel.feedVideos.value.map { it.id })
        assertTrue("a fresh cache must not cost a network fetch", harness.contentSource.fetchedChannelIds.isEmpty())
    }

    @Test
    fun `opening the page refreshes behind a stale cache`() = runTest {
        val stale = video("stale-cached", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val fresh = video("fresh-fetched", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(fresh))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            feedStore = FakeSubscriptionsFeedStore(
                initialFeed = listOf(stale),
                initialRefreshedAt = now - 60 * 60 * 1000L, // an hour old
            ),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("ch1"), harness.contentSource.fetchedChannelIds)
        assertEquals(listOf("fresh-fetched"), harness.viewModel.feedVideos.value.map { it.id })
    }

    @Test
    fun `pull-to-refresh always re-fetches, however fresh the cache`() = runTest {
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(video("v1", channelId = "ch1", uploadedAtMillis = now - hourMs)),
                    ),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            feedStore = FakeSubscriptionsFeedStore(initialRefreshedAt = now),
        )

        harness.viewModel.refresh()

        assertEquals(listOf("ch1"), harness.contentSource.fetchedChannelIds)
    }

    @Test
    fun `a per-channel fetch failure is tolerated -- other channels videos still show`() = runTest {
        val okVideo = video("ok", channelId = "ch-ok", uploadedAtMillis = now - hourMs)
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch-ok" to AppResult.Success(ChannelContent(Channel("ch-ok", "Ok", ""), listOf(okVideo))),
                "ch-fail" to AppResult.Failure(AppError("channel unavailable")),
            ),
            subscriptions = listOf(subscribedChannel("ch-fail", 2000), subscribedChannel("ch-ok", 1000)),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf(okVideo), harness.viewModel.feedVideos.value)
    }

    @Test
    fun `the feed's newest upload is recorded into the shared cache`() = runTest {
        val cache = SubscriptionsFeedCache()
        val newest = now - hourMs
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(
                            video("older", channelId = "ch1", uploadedAtMillis = now - 5 * hourMs),
                            video("newer", channelId = "ch1", uploadedAtMillis = newest),
                        ),
                    ),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            cache = cache,
        )

        harness.viewModel.onOpened()

        assertEquals(newest, cache.newestUploadMillis.value)
    }

    @Test
    fun `subscribing to a channel re-fetches without waiting for staleness`() = runTest {
        val harness = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(video("v1", channelId = "ch1", uploadedAtMillis = now - hourMs)),
                    ),
                ),
            ),
            subscriptions = emptyList(),
            feedStore = FakeSubscriptionsFeedStore(initialRefreshedAt = now), // deliberately fresh
        )
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())

        harness.repository.subscribe(subscribedChannel("ch1", 1000))

        assertEquals(listOf("v1"), harness.viewModel.feedVideos.value.map { it.id })
        assertEquals(listOf("ch1"), harness.contentSource.fetchedChannelIds)
    }

    @Test
    fun `a refresh that comes back empty does not blank an existing feed`() = runTest {
        // Far more likely a network failure than two silent days across every channel.
        val cached = video("cached", channelId = "ch1", uploadedAtMillis = now - hourMs)
        val harness = buildViewModel(
            channelResults = mapOf("ch1" to AppResult.Failure(AppError("offline"))),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            feedStore = FakeSubscriptionsFeedStore(
                initialFeed = listOf(cached),
                initialRefreshedAt = now - 60 * 60 * 1000L,
            ),
        )

        harness.viewModel.onOpened()

        assertEquals(listOf("cached"), harness.viewModel.feedVideos.value.map { it.id })
    }

    // --- reordering -------------------------------------------------------------------------

    @Test
    fun `moveChannel persists the whole resulting order`() = runTest {
        val harness = buildViewModel(
            subscriptions = listOf(
                subscribedChannel("a", 3000),
                subscribedChannel("b", 2000),
                subscribedChannel("c", 1000),
            ),
        )

        harness.viewModel.moveChannel(fromIndex = 2, toIndex = 0)

        assertEquals(listOf("c", "a", "b"), harness.viewModel.channels.value.map { it.channelId })
        assertEquals(listOf(listOf("c", "a", "b")), harness.repository.setChannelOrderCalls)
    }

    @Test
    fun `moveChannel with an out-of-range index is a no-op`() = runTest {
        val harness = buildViewModel(subscriptions = listOf(subscribedChannel("a", 1000)))

        harness.viewModel.moveChannel(fromIndex = 0, toIndex = 5)
        harness.viewModel.moveChannel(fromIndex = -1, toIndex = 0)
        harness.viewModel.moveChannel(fromIndex = 0, toIndex = 0)

        assertTrue(harness.repository.setChannelOrderCalls.isEmpty())
    }

    private fun takeoutCsv(vararg rows: Pair<String, String>): String {
        val header = "Channel Id,Channel Url,Channel Title"
        val body = rows.joinToString("\n") { (id, title) -> "$id,https://www.youtube.com/channel/$id,$title" }
        return "$header\n$body"
    }

    @Test
    fun `importFromTakeout subscribes every parsed channel and reports them all as new`() = runTest {
        val harness = buildViewModel()
        val csv = takeoutCsv("UC1" to "First Channel", "UC2" to "Second Channel")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(2), harness.viewModel.importResult.value)
        assertEquals(
            setOf("https://www.youtube.com/channel/UC1", "https://www.youtube.com/channel/UC2"),
            harness.viewModel.channels.value.map { it.channelId }.toSet(),
        )
        // One batch call, not two -- this is the O(n^2) import-cascade fix.
        assertEquals(1, harness.repository.subscribeAllCalls.size)
    }

    @Test
    fun `importFromTakeout imports 1000 rows with exactly one repository batch call`() = runTest {
        val harness = buildViewModel()
        val rows = (1..1000).map { "UC$it" to "Channel $it" }.toTypedArray()
        val csv = takeoutCsv(*rows)

        harness.viewModel.importFromTakeout(nowMillis = 1_000_000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1000), harness.viewModel.importResult.value)
        // The whole point of subscribeAll: a 1000-row import is ONE repository write/emission,
        // not 1000 -- see the Critical finding this guards against (an O(n^2) network-fetch
        // cascade from a reactive collector re-running on every subscribe() emission).
        assertEquals(1, harness.repository.subscribeAllCalls.size)
        assertEquals(1000, harness.repository.subscribeAllCalls.single().size)
        assertEquals(1000, harness.viewModel.channels.value.size)
    }

    @Test
    fun `importFromTakeout only counts channels that weren't already subscribed`() = runTest {
        val harness = buildViewModel(
            subscriptions = listOf(subscribedChannel("https://www.youtube.com/channel/UC1", 1000)),
        )
        val csv = takeoutCsv("UC1" to "Already Subscribed", "UC2" to "Brand New")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1), harness.viewModel.importResult.value)
        assertEquals(2, harness.viewModel.channels.value.size)
    }

    @Test
    fun `importFromTakeout dedupes repeated channel ids within the same file`() = runTest {
        val harness = buildViewModel()
        val csv = takeoutCsv("UC1" to "First Row", "UC1" to "Duplicate Row")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }

        assertEquals(SubscriptionsImportResult.Imported(1), harness.viewModel.importResult.value)
    }

    @Test
    fun `importFromTakeout reports no subscriptions found for a file with no usable rows`() = runTest {
        val harness = buildViewModel()

        harness.viewModel.importFromTakeout(nowMillis = 5000) { "not,a,takeout,file\nfoo,bar,baz".byteInputStream() }

        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)
        assertTrue(harness.viewModel.channels.value.isEmpty())
    }

    @Test
    fun `importFromTakeout reports no subscriptions found when the stream can't be opened`() = runTest {
        val harness = buildViewModel()

        harness.viewModel.importFromTakeout(nowMillis = 5000) { null }

        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)
    }

    @Test
    fun `importResultShown clears the pending import result`() = runTest {
        val harness = buildViewModel()
        harness.viewModel.importFromTakeout(nowMillis = 5000) { null }
        assertEquals(SubscriptionsImportResult.NoneFound, harness.viewModel.importResult.value)

        harness.viewModel.importResultShown()

        assertEquals(null, harness.viewModel.importResult.value)
    }

    @Test
    fun `isImporting is false before and after a completed import`() = runTest {
        val harness = buildViewModel()
        assertFalse(harness.viewModel.isImporting.value)

        harness.viewModel.importFromTakeout(nowMillis = 5000) { takeoutCsv("UC1" to "First").byteInputStream() }

        assertFalse(harness.viewModel.isImporting.value)
    }

    @Test
    fun `a second importFromTakeout call while one is still in flight is ignored`() = runTest {
        // Uses a StandardTestDispatcher (queued, not eager) instead of the class-level
        // UnconfinedTestDispatcher so the first import's launched coroutine doesn't run to
        // completion synchronously inside the first importFromTakeout(...) call -- that's what
        // lets the second call below actually race a still-in-flight first import instead of an
        // already-finished one.
        val standardDispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(standardDispatcher)
        val harness = buildViewModel(dispatcherProvider = FakeDispatcherProvider(standardDispatcher))
        val csv = takeoutCsv("UC1" to "First Channel", "UC2" to "Second Channel")

        harness.viewModel.importFromTakeout(nowMillis = 5000) { csv.byteInputStream() }
        assertTrue(harness.viewModel.isImporting.value)

        // A second tap while the first import is still running -- must be a no-op, not a second
        // concurrent import racing the first.
        harness.viewModel.importFromTakeout(nowMillis = 6000) { csv.byteInputStream() }

        testScheduler.advanceUntilIdle()

        assertEquals(1, harness.repository.subscribeAllCalls.size)
        assertEquals(SubscriptionsImportResult.Imported(2), harness.viewModel.importResult.value)
        assertFalse(harness.viewModel.isImporting.value)
    }

    // --- v1.14.0: YouTube Kids Mode -------------------------------------------------------
    //
    // Wired through the REAL SubscriptionsFeedRefresher, so these exercise the shipping path:
    // the fetch is redirected to the catalogue AND the read is filtered. A test that only stubbed
    // the filter would pass while the fetch still pulled the user's own channels.

    /** Inside both the 24h feed and the 48h New window, since the view model reads the wall clock. */
    private fun recentVideo(id: String, channelId: String) =
        video(id, channelId = channelId, uploadedAtMillis = now - hourMs)

    private fun kidsVideo(id: String, catalogIndex: Int = 0) =
        recentVideo(id, KIDS_CHANNEL_CATALOG[catalogIndex].channelId)

    @Test
    fun `kids mode off shows the normal subscriptions feed`() = runTest {
        val harness = buildViewModel(
            feedStore = FakeSubscriptionsFeedStore(listOf(recentVideo("mine", channelId = "https://www.youtube.com/channel/UCmine0000000000000000"))),
        )

        assertEquals(listOf("mine"), harness.viewModel.feedVideos.value.map { it.id })
        assertFalse(harness.viewModel.kidsMode.value)
    }

    /** The dangerous transition: a cache full of the parent's own channels, the instant the switch flips. */
    @Test
    fun `turning kids mode on immediately hides non-approved cached videos`() = runTest {
        val harness = buildViewModel(
            feedStore = FakeSubscriptionsFeedStore(
                listOf(
                    recentVideo("general", channelId = "https://www.youtube.com/channel/UCgeneral00000000000000"),
                    kidsVideo("approved"),
                ),
            ),
        )
        assertEquals(listOf("general", "approved"), harness.viewModel.feedVideos.value.map { it.id })

        harness.viewModel.enableKidsMode()

        assertTrue(harness.viewModel.kidsMode.value)
        assertEquals(listOf("approved"), harness.viewModel.feedVideos.value.map { it.id })
    }

    @Test
    fun `turning kids mode off restores the normal subscriptions without deleting them`() = runTest {
        val subs = listOf(SubscribedChannel("https://www.youtube.com/channel/UCmine0000000000000000", "Mine", "", 1))
        val harness = buildViewModel(
            subscriptions = subs,
            feedStore = FakeSubscriptionsFeedStore(listOf(recentVideo("mine", channelId = subs.first().channelId))),
        )

        harness.viewModel.enableKidsMode()
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())

        harness.viewModel.disableKidsMode(pin = "")

        assertFalse(harness.viewModel.kidsMode.value)
        assertEquals(listOf("mine"), harness.viewModel.feedVideos.value.map { it.id })
        // The subscriptions themselves were never touched.
        assertEquals(subs, harness.repository.subscriptions.first())
    }

    /**
     * A refresh in kids mode must fetch the CATALOGUE, not the user's channels -- so a non-approved
     * video cannot enter the cache in the first place.
     */
    @Test
    fun `a refresh in kids mode never fetches a non-approved channel`() = runTest {
        val mine = "https://www.youtube.com/channel/UCmine0000000000000000"
        val harness = buildViewModel(
            subscriptions = listOf(SubscribedChannel(mine, "Mine", "", 1)),
            kidsMode = FakeKidsModeSettings(enabled = true),
        )

        harness.viewModel.refresh()

        assertTrue(harness.contentSource.fetchedChannelIds.isNotEmpty())
        assertFalse(mine in harness.contentSource.fetchedChannelIds)
        assertTrue(harness.contentSource.fetchedChannelIds.all { it in KIDS_ALLOWED_CHANNEL_IDS })
    }

    @Test
    fun `the new 48h category is filtered in kids mode too`() = runTest {
        val harness = buildViewModel(
            feedStore = FakeSubscriptionsFeedStore(
                listOf(
                    recentVideo("general", channelId = "https://www.youtube.com/channel/UCgeneral00000000000000"),
                    kidsVideo("approved"),
                ),
            ),
            kidsMode = FakeKidsModeSettings(enabled = true),
        )

        assertEquals(listOf("approved"), harness.viewModel.newCategoryVideos.value.map { it.id })
    }

    @Test
    fun `deselecting a kids channel removes its videos`() = runTest {
        val harness = buildViewModel(
            feedStore = FakeSubscriptionsFeedStore(listOf(kidsVideo("a", 0), kidsVideo("b", 1))),
            kidsMode = FakeKidsModeSettings(enabled = true),
        )
        assertEquals(listOf("a", "b"), harness.viewModel.feedVideos.value.map { it.id })

        harness.viewModel.setKidsChannelEnabled(KIDS_CHANNEL_CATALOG[0].channelId, enabled = false)

        assertEquals(listOf("b"), harness.viewModel.feedVideos.value.map { it.id })
    }

    /** A wrong PIN must leave the mode ON -- the failure mode that matters is failing open. */
    @Test
    fun `a wrong pin does not leave kids mode`() = runTest {
        val harness = buildViewModel(kidsMode = FakeKidsModeSettings(enabled = true, pin = "1234"))

        harness.viewModel.disableKidsMode(pin = "9999")

        assertTrue(harness.viewModel.kidsMode.value)
        assertTrue(harness.viewModel.kidsPinError.value)

        harness.viewModel.disableKidsMode(pin = "1234")

        assertFalse(harness.viewModel.kidsMode.value)
    }

    @Test
    fun `with no pin set kids mode can be turned off directly`() = runTest {
        val harness = buildViewModel(kidsMode = FakeKidsModeSettings(enabled = true))

        assertFalse(harness.viewModel.kidsPinRequired())
        harness.viewModel.disableKidsMode(pin = "")

        assertFalse(harness.viewModel.kidsMode.value)
    }

    /** The persisted state is the source of truth, so a fresh view model over it starts filtered. */
    @Test
    fun `kids mode survives a view model restart`() = runTest {
        val store = FakeKidsModeSettings(enabled = true)
        val harness = buildViewModel(
            feedStore = FakeSubscriptionsFeedStore(
                listOf(recentVideo("general", channelId = "https://www.youtube.com/channel/UCgeneral00000000000000")),
            ),
            kidsMode = store,
        )

        assertTrue(harness.viewModel.kidsMode.value)
        assertTrue(harness.viewModel.feedVideos.value.isEmpty())
    }
}

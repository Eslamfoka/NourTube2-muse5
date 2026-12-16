package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import app.cash.turbine.test
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchProgressStore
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
class BrowseViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()

    /**
     * [homeResult] backs [fetchHome] (the "Trending" section); [channelResults] backs
     * [fetchChannel] per canonical channel-URL key -- a channelId with no entry fails, matching
     * how a real, unresolvable channel would behave, and letting per-channel-failure-tolerance
     * tests omit an entry instead of wiring an explicit failure.
     */
    private class FakeContentSource(
        homeResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
        private val channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
    ) : ContentSource {
        val fetchedChannelIds = mutableListOf<String>()
        var fetchHomeCallCount = 0
            private set
        private var homeResult = homeResult

        /** Lets a test simulate content changing server-side between the initial load and a [BrowseViewModel.refresh] call. */
        fun setHomeResult(result: AppResult<List<Video>>) {
            homeResult = result
        }

        override suspend fun fetchHome(): AppResult<List<Video>> {
            fetchHomeCallCount++
            return homeResult
        }
        override suspend fun fetchMusic(): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun search(query: String): AppResult<List<Video>> = AppResult.Success(emptyList())
        override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> {
            fetchedChannelIds += channelId
            return channelResults[channelId] ?: AppResult.Failure(AppError("no fake result for $channelId"))
        }
        override suspend fun searchSuggestions(query: String): AppResult<List<String>> =
            AppResult.Success(emptyList())
        override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
            AppResult.Failure(AppError("not used by BrowseViewModel"))
        override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
            AppResult.Failure(AppError("not used by BrowseViewModel"))
    }

    private class FakeSubscriptionsRepository(
        initial: List<SubscribedChannel> = emptyList(),
    ) : SubscriptionsRepository {
        private val state = MutableStateFlow(initial)
        override val subscriptions: Flow<List<SubscribedChannel>> = state.asStateFlow()
        override suspend fun subscribe(channel: SubscribedChannel) {
            state.value = listOf(channel) + state.value.filterNot { it.channelId == channel.channelId }
        }
        override suspend fun subscribeAll(channels: List<SubscribedChannel>) =
            throw UnsupportedOperationException("not used by BrowseViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun unsubscribe(channelId: String) {
            state.value = state.value.filterNot { it.channelId == channelId }
        }
        override fun isSubscribed(channelId: String): Flow<Boolean> =
            throw UnsupportedOperationException("not used by BrowseViewModel; kept unimplemented so an accidental future call fails loudly")

        private val orderState = MutableStateFlow(emptyList<String>())
        override val channelOrder: Flow<List<String>> = orderState.asStateFlow()

        /** Mirrors the real repository: the emitted order follows the saved one, unordered last. */
        override suspend fun setChannelOrder(channelIds: List<String>) {
            orderState.value = channelIds
            val byId = state.value.associateBy { it.channelId }
            val ordered = channelIds.distinct().mapNotNull { byId[it] }
            val orderedIds = ordered.map { it.channelId }.toSet()
            state.value = ordered + state.value.filterNot { it.channelId in orderedIds }
        }
    }

    private class FakeWatchHistoryRepository(initial: List<HistoryEntry> = emptyList()) : WatchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<HistoryEntry>> = state.asStateFlow()
        override suspend fun record(video: Video, watchedAtMillis: Long) =
            throw UnsupportedOperationException("not used by BrowseViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class FakeSearchHistoryRepository(initial: List<String> = emptyList()) : SearchHistoryRepository {
        private val state = MutableStateFlow(initial)
        override val history: Flow<List<String>> = state.asStateFlow()
        override suspend fun record(query: String) =
            throw UnsupportedOperationException("not used by BrowseViewModel; kept unimplemented so an accidental future call fails loudly")
        override suspend fun clear() {
            state.value = emptyList()
        }
    }

    private class FakeWatchProgressStore(initial: Map<String, Long> = emptyMap()) : WatchProgressStore {
        override val progress: Flow<Map<String, Long>> = MutableStateFlow(initial).asStateFlow()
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

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /**
     * v1.11.8: the subscriptions feed only keeps the last 48 hours, so the small ordinal timestamps
     * these tests use (100, 200, 900 ...) would all fall outside the window and be filtered out.
     * [uploadedAtMillis] is therefore treated as an **offset from a point half a day ago** rather
     * than an absolute epoch: relative ordering -- which is what every assertion here actually cares
     * about -- is preserved exactly, and every video lands inside the window.
     *
     * `null` still means "upload time unknown" and is still excluded by the window filter.
     */
    private val windowBase = System.currentTimeMillis() - 12L * 60L * 60L * 1000L

    private fun video(
        id: String,
        channelId: String? = null,
        uploadedAtMillis: Long? = null,
        title: String = "Video $id",
        channelName: String = "Channel",
    ) = Video(
        id = id,
        title = title,
        channelName = channelName,
        thumbnailUrl = "",
        durationSeconds = 100,
        channelId = channelId,
        uploadedAtMillis = uploadedAtMillis?.let { windowBase + it },
    )

    private fun subscribedChannel(channelId: String, subscribedAtMillis: Long) =
        SubscribedChannel(channelId = channelId, name = "Name $channelId", avatarUrl = "", subscribedAtMillis = subscribedAtMillis)

    private fun buildViewModel(
        homeResult: AppResult<List<Video>> = AppResult.Success(emptyList()),
        channelResults: Map<String, AppResult<ChannelContent>> = emptyMap(),
        subscriptions: List<SubscribedChannel> = emptyList(),
        hiddenVideoIds: Set<String> = emptySet(),
        hiddenChannelIds: Set<String> = emptySet(),
        subscriptionsFeedCache: SubscriptionsFeedCache = SubscriptionsFeedCache(),
        watchHistory: List<HistoryEntry> = emptyList(),
        searchHistory: List<String> = emptyList(),
        watched: FakeWatchedVideosRepository = FakeWatchedVideosRepository(),
        feedStore: FakeSubscriptionsFeedStore = FakeSubscriptionsFeedStore(),
        // ONE instance shared by the refresher and the view model -- two would be two copies of
        // the state, and a kids test could pass while the shipping @Singleton wiring was broken.
        kidsModeSettings: FakeKidsModeSettings = FakeKidsModeSettings(),
    ): Pair<BrowseViewModel, FakeContentSource> {
        val contentSource = FakeContentSource(homeResult, channelResults)
        val subscriptionsRepository = FakeSubscriptionsRepository(subscriptions)
        // v1.11.8: Home reads the shared 48-hour feed instead of running its own channel fetch.
        // The REAL refresher is wired over fake stores so the behaviour under test ships.
        val refresher = SubscriptionsFeedRefresher(
            contentSource = contentSource,
            subscriptionsRepository = subscriptionsRepository,
            feedStore = feedStore,
            subscriptionsFeedCache = subscriptionsFeedCache,
            kidsModeSettings = kidsModeSettings,
        )
        val viewModel = BrowseViewModel(
            contentSource = contentSource,
            subscriptionsRepository = subscriptionsRepository,
            hiddenContentRepository = FakeHiddenContentRepository(hiddenVideoIds, hiddenChannelIds),
            feedRefresher = refresher,
            watchedVideosRepository = watched,
            watchHistoryRepository = FakeWatchHistoryRepository(watchHistory),
            searchHistoryRepository = FakeSearchHistoryRepository(searchHistory),
            watchProgressStore = FakeWatchProgressStore(),
            kidsModeSettings = kidsModeSettings,
        )
        return viewModel to contentSource
    }

    @Test
    fun `trending videos are populated from fetchHome on init`() = runTest {
        val sample = listOf(video("1"))
        val (viewModel, _) = buildViewModel(homeResult = AppResult.Success(sample))

        assertEquals(sample, viewModel.trendingVideos.value)
        assertNull(viewModel.errorMessage.value)
    }

    @Test
    fun `trending is re-ranked so interest matches float up and the section is marked For you`() = runTest {
        val cooking = video("cook", title = "Amazing Pasta Cooking Tutorial", channelName = "")
        val random = video("rand", title = "Random Unrelated Clip", channelName = "")
        val moreCooking = video("cook2", title = "Cooking Steak Perfectly", channelName = "")
        val (viewModel, _) = buildViewModel(
            homeResult = AppResult.Success(listOf(random, cooking, moreCooking)),
            watchHistory = listOf(HistoryEntry(video("h", title = "Best Cooking Recipes", channelName = ""), 1L)),
        )

        // "cooking" is the interest signal; both cooking videos (original indices 1 and 2) outrank
        // the unrelated one (index 0), and the two equal-score matches keep their original relative
        // order (stable sort).
        assertEquals(listOf(cooking, moreCooking, random), viewModel.trendingVideos.value)
        assertTrue(viewModel.isTrendingPersonalized.value)
    }

    @Test
    fun `search history drives the For you ranking too`() = runTest {
        val cats = video("c", title = "Funny Cats", channelName = "")
        val guitar = video("g", title = "Electric Guitar Solo", channelName = "")
        val (viewModel, _) = buildViewModel(
            homeResult = AppResult.Success(listOf(cats, guitar)),
            searchHistory = listOf("guitar tutorials"),
        )

        assertEquals(listOf(guitar, cats), viewModel.trendingVideos.value)
        assertTrue(viewModel.isTrendingPersonalized.value)
    }

    @Test
    fun `subscribed videos are prioritized in For you and deduped from the subscriptions block`() = runTest {
        // ch1 is subscribed. Its recent upload u1 appears in the subscriptions block AND in trending;
        // an older ch1 upload u2 is only in trending (not in the channel's recent-fetch). Expect:
        // u1 shown once (subscriptions block, deduped out of For you), u2 (subscribed) boosted above
        // the unrelated video in the For-you feed.
        val u1 = video("u1", channelId = "ch1", uploadedAtMillis = 100)
        val u2 = video("u2", channelId = "ch1", uploadedAtMillis = 50)
        val other = video("other", channelId = "chOther")
        val (viewModel, _) = buildViewModel(
            homeResult = AppResult.Success(listOf(other, u1, u2)),
            channelResults = mapOf("ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(u1)))),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        assertEquals(listOf(u1), viewModel.subscriptionsVideos.value)
        assertEquals(listOf(u2, other), viewModel.trendingVideos.value)
        assertTrue(viewModel.isTrendingPersonalized.value)
    }

    @Test
    fun `with no interest signals the trending order is unchanged and the section stays Trending`() = runTest {
        val a = video("a", title = "Alpha", channelName = "")
        val b = video("b", title = "Beta", channelName = "")
        val (viewModel, _) = buildViewModel(homeResult = AppResult.Success(listOf(a, b)))

        assertEquals(listOf(a, b), viewModel.trendingVideos.value)
        assertFalse(viewModel.isTrendingPersonalized.value)
    }

    @Test
    fun `a fetchHome failure clears trending videos and surfaces the error message`() = runTest {
        val (viewModel, _) = buildViewModel(homeResult = AppResult.Failure(AppError("network is down")))

        assertEquals(emptyList<Video>(), viewModel.trendingVideos.value)
        assertEquals("network is down", viewModel.errorMessage.value)
    }

    @Test
    fun `hidden video ids are filtered out of both trending and subscriptions sections`() = runTest {
        val trending = listOf(video("keep"), video("hide-me"))
        val subsVideo1 = video("sub-keep", channelId = "ch1", uploadedAtMillis = 200)
        val subsVideo2 = video("sub-hide", channelId = "ch1", uploadedAtMillis = 100)
        val (viewModel, _) = buildViewModel(
            homeResult = AppResult.Success(trending),
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(subsVideo1, subsVideo2))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            hiddenVideoIds = setOf("hide-me", "sub-hide"),
        )

        assertEquals(listOf(video("keep")), viewModel.trendingVideos.value)
        assertEquals(listOf(subsVideo1), viewModel.subscriptionsVideos.value)
    }

    @Test
    fun `hidden channel ids are filtered out of both trending and subscriptions sections`() = runTest {
        val trending = listOf(video("keep", channelId = "safe"), video("blocked", channelId = "blocked-channel"))
        val subsVideo = video("sub1", channelId = "ch1", uploadedAtMillis = 100)
        val (viewModel, _) = buildViewModel(
            homeResult = AppResult.Success(trending),
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(subsVideo))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            hiddenChannelIds = setOf("blocked-channel", "ch1"),
        )

        assertEquals(listOf(video("keep", channelId = "safe")), viewModel.trendingVideos.value)
        assertTrue(viewModel.subscriptionsVideos.value.isEmpty())
    }

    @Test
    fun `subscriptions section is empty when there are no subscriptions`() = runTest {
        val (viewModel, contentSource) = buildViewModel(subscriptions = emptyList())

        assertTrue(viewModel.subscriptionsVideos.value.isEmpty())
        assertTrue(contentSource.fetchedChannelIds.isEmpty())
    }

    @Test
    fun `every subscription now reaches Home, not just the 15 newest`() = runTest {
        // v1.11.8 deleted MAX_SUBSCRIBED_CHANNELS. Home reads the shared 48-hour feed, which covers
        // every subscribed channel -- the 16th channel used to be invisible on Home entirely.
        val subscriptions = (1..16).map { subscribedChannel("ch$it", subscribedAtMillis = (100 - it).toLong()) }
        val channelResults = subscriptions.associate { sub ->
            sub.channelId to AppResult.Success(
                ChannelContent(
                    Channel(sub.channelId, sub.name, ""),
                    listOf(
                        // Fresh timestamp: the 48-hour feed window (v1.11.8) filters by
                        // upload time, so an epoch fixture never reaches the section.
                        video(
                            "v-" + sub.channelId,
                            channelId = sub.channelId,
                            uploadedAtMillis = System.currentTimeMillis(),
                        ),
                    ),
                ),
            )
        }
        val (viewModel, contentSource) = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        // fetchedChannelIds also counts the bounded avatar-backfill fetches (up to 8 per session
        // on top of the 16 feed fetches), so assert coverage by set membership, not raw count.
        assertEquals((1..16).map { "ch$it" }.toSet(), contentSource.fetchedChannelIds.toSet())
        assertTrue("ch16" in contentSource.fetchedChannelIds)
        // The 15-item display cap still stands: the section is recencyShuffledFeed (take 15)
        // over the shared 24-hour window. What v1.11.8 removed was the 15-CHANNEL fetch cap.
        assertEquals(15, viewModel.subscriptionsVideos.value.size)
    }

    @Test
    fun `there is no per-channel cap on Home either`() = runTest {
        // The old contract took 3 per channel. One channel posting 5 times in two days now
        // contributes all 5. Undated uploads are still excluded -- we cannot place them in the window.
        val dated = (1..5).map { video("v$it", channelId = "ch1", uploadedAtMillis = it * 100L) }
        val noDate = video("no-date", channelId = "ch1", uploadedAtMillis = null)
        val (viewModel, _) = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), dated + noDate)),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
        )

        assertEquals(
            setOf("v1", "v2", "v3", "v4", "v5"),
            viewModel.subscriptionsVideos.value.map { it.id }.toSet(),
        )
    }

    @Test
    fun `the Home section shows at most 15 of the ordered feed`() = runTest {
        val subscriptions = (1..5).map { subscribedChannel("ch$it", subscribedAtMillis = (100 - it).toLong()) }
        val channelResults = subscriptions.associate { sub ->
            val n = sub.channelId.removePrefix("ch").toInt()
            val videos = (0..3).map { i ->
                video("v-$n-$i", channelId = sub.channelId, uploadedAtMillis = (n * 10 - i).toLong())
            }
            sub.channelId to AppResult.Success(ChannelContent(Channel(sub.channelId, sub.name, ""), videos))
        }
        val (viewModel, _) = buildViewModel(channelResults = channelResults, subscriptions = subscriptions)

        assertEquals(15, viewModel.subscriptionsVideos.value.size)
    }

    @Test
    fun `Home honours the user's channel order, not just recency`() = runTest {
        // The owner asked for their manual ordering to apply on Home as well as on Subscriptions.
        val subscriptions = listOf(subscribedChannel("ch-first", 1000), subscribedChannel("ch-second", 2000))
        val repository = FakeSubscriptionsRepository(subscriptions)
        repository.setChannelOrder(listOf("ch-first", "ch-second"))
        val contentSource = FakeContentSource(
            homeResult = AppResult.Success(emptyList()),
            channelResults = mapOf(
                "ch-first" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-first", "First", ""),
                        listOf(video("older", channelId = "ch-first", uploadedAtMillis = 10)),
                    ),
                ),
                "ch-second" to AppResult.Success(
                    ChannelContent(
                        Channel("ch-second", "Second", ""),
                        listOf(video("newer", channelId = "ch-second", uploadedAtMillis = 900)),
                    ),
                ),
            ),
        )
        val viewModel = BrowseViewModel(
            contentSource = contentSource,
            subscriptionsRepository = repository,
            hiddenContentRepository = FakeHiddenContentRepository(),
            feedRefresher = SubscriptionsFeedRefresher(
                contentSource = contentSource,
                subscriptionsRepository = repository,
                feedStore = FakeSubscriptionsFeedStore(),
                subscriptionsFeedCache = SubscriptionsFeedCache(),
                kidsModeSettings = FakeKidsModeSettings(),
            ),
            watchedVideosRepository = FakeWatchedVideosRepository(),
            watchHistoryRepository = FakeWatchHistoryRepository(),
            searchHistoryRepository = FakeSearchHistoryRepository(),
            watchProgressStore = FakeWatchProgressStore(),
            kidsModeSettings = FakeKidsModeSettings(),
        )

        assertEquals(listOf("older", "newer"), viewModel.subscriptionsVideos.value.map { it.id })
    }

    @Test
    fun `a watched video leaves the Home section`() = runTest {
        val watched = FakeWatchedVideosRepository()
        val seen = video("seen", channelId = "ch1", uploadedAtMillis = 200)
        val unseen = video("unseen", channelId = "ch1", uploadedAtMillis = 100)
        val (viewModel, _) = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(ChannelContent(Channel("ch1", "Ch1", ""), listOf(seen, unseen))),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            watched = watched,
        )
        assertEquals(listOf("seen", "unseen"), viewModel.subscriptionsVideos.value.map { it.id })

        watched.markWatched(seen, System.currentTimeMillis())

        assertEquals(listOf("unseen"), viewModel.subscriptionsVideos.value.map { it.id })
    }

    @Test
    fun `the Home section takes a prefix and no longer re-sorts by recency`() {
        // v1.11.8: the pool arrives already ordered (channel order, then recency), so re-sorting
        // here would throw the user's ordering away. Taking a prefix is the whole operation.
        val pool = (1..30).map { video("v$it", uploadedAtMillis = (30 - it) * 1_000L) }

        val feed = recencyShuffledFeed(pool)

        assertEquals(pool.take(15), feed)
    }

    @Test
    fun `the Home section order does not change between refreshes`() {
        val pool = (1..30).map { video("v$it", uploadedAtMillis = it * 1_000L) }

        assertEquals(
            recencyShuffledFeed(pool, kotlin.random.Random(1)),
            recencyShuffledFeed(pool, kotlin.random.Random(2)),
        )
    }

    @Test
    fun `a per-channel fetch failure is tolerated -- other channels videos still show`() = runTest {
        val okVideo = video("ok", channelId = "ch-ok", uploadedAtMillis = 100)
        val (viewModel, _) = buildViewModel(
            channelResults = mapOf(
                "ch-ok" to AppResult.Success(ChannelContent(Channel("ch-ok", "Ok", ""), listOf(okVideo))),
                "ch-fail" to AppResult.Failure(AppError("channel unavailable")),
            ),
            subscriptions = listOf(subscribedChannel("ch-fail", 2000), subscribedChannel("ch-ok", 1000)),
        )

        assertEquals(listOf(okVideo), viewModel.subscriptionsVideos.value)
        assertNull(viewModel.errorMessage.value)
    }

    @Test
    fun `the newest upload seen in the subscriptions feed is recorded into the shared cache`() = runTest {
        val cache = SubscriptionsFeedCache()
        val (_, _) = buildViewModel(
            channelResults = mapOf(
                "ch1" to AppResult.Success(
                    ChannelContent(
                        Channel("ch1", "Ch1", ""),
                        listOf(video("older", channelId = "ch1", uploadedAtMillis = 100), video("newer", channelId = "ch1", uploadedAtMillis = 500)),
                    ),
                ),
            ),
            subscriptions = listOf(subscribedChannel("ch1", 1000)),
            subscriptionsFeedCache = cache,
        )

        // Rebased by the video() helper onto the live 48-hour window -- assert the value it built,
        // not the raw ordinal.
        assertEquals(video("newer", uploadedAtMillis = 500).uploadedAtMillis, cache.newestUploadMillis.value)
    }

    @Test
    fun `the cache is left untouched when there are no subscriptions to fetch`() = runTest {
        val cache = SubscriptionsFeedCache()
        val (_, _) = buildViewModel(subscriptions = emptyList(), subscriptionsFeedCache = cache)

        assertEquals(0L, cache.newestUploadMillis.value)
    }

    @Test
    fun `isRefreshing starts false`() = runTest {
        val (viewModel, _) = buildViewModel()

        assertFalse(viewModel.isRefreshing.value)
    }

    @Test
    fun `refresh re-fetches the feed and flips isRefreshing true then false around it`() = runTest {
        val (viewModel, contentSource) = buildViewModel()
        assertEquals(1, contentSource.fetchHomeCallCount)

        viewModel.isRefreshing.test {
            assertFalse(awaitItem())

            viewModel.refresh()

            assertTrue(awaitItem())
            assertFalse(awaitItem())
        }
        assertEquals(2, contentSource.fetchHomeCallCount)
    }

    @Test
    fun `refresh picks up content that changed since the initial load`() = runTest {
        val cache = SubscriptionsFeedCache()
        val contentSource = FakeContentSource(homeResult = AppResult.Success(listOf(video("stale"))))
        val subscriptionsRepository = FakeSubscriptionsRepository()
        val viewModel = BrowseViewModel(
            contentSource = contentSource,
            subscriptionsRepository = subscriptionsRepository,
            hiddenContentRepository = FakeHiddenContentRepository(),
            feedRefresher = SubscriptionsFeedRefresher(
                contentSource = contentSource,
                subscriptionsRepository = subscriptionsRepository,
                feedStore = FakeSubscriptionsFeedStore(),
                subscriptionsFeedCache = cache,
                kidsModeSettings = FakeKidsModeSettings(),
            ),
            watchedVideosRepository = FakeWatchedVideosRepository(),
            watchHistoryRepository = FakeWatchHistoryRepository(),
            searchHistoryRepository = FakeSearchHistoryRepository(),
            watchProgressStore = FakeWatchProgressStore(),
            kidsModeSettings = FakeKidsModeSettings(),
        )
        assertEquals(listOf(video("stale")), viewModel.trendingVideos.value)

        contentSource.setHomeResult(AppResult.Success(listOf(video("fresh"))))
        viewModel.refresh()

        assertEquals(listOf(video("fresh")), viewModel.trendingVideos.value)
    }
}

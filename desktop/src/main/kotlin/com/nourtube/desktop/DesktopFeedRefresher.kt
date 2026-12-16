package com.nourtube.desktop

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.feature.browse.FEED_FETCH_CONCURRENCY
import com.nourtube.app.feature.browse.orderFeed
import com.nourtube.app.feature.browse.withinFeedWindow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How a refresh is going, for the progress line on the feed. */
data class FeedRefreshState(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val lastError: AppError? = null,
)

/**
 * Fetches every subscribed channel and assembles the feed.
 *
 * The phone's `SubscriptionsFeedRefresher` is **not** shared: it is written against `library-api`'s
 * repository interfaces and `extractor-api`'s `ContentSource`, a graph that exists to be wired by
 * Hilt. Importing all of that to reuse ~130 lines would drag the phone's storage architecture into
 * an app that keeps its state in a JSON file. What *is* shared is the part that matters — the
 * window and ordering rules, from the phone's own source.
 *
 * ## Bounded concurrency, and why it is not negotiable
 *
 * Channels are fetched [FEED_FETCH_CONCURRENCY] at a time, the same constant the phone uses. That
 * constant exists because the phone once started one extraction per subscribed channel at once, and
 * the resulting burst got the owner's IP throttled — with the visible symptom being a feed that
 * showed some channels and not others, differently on each run. With 61 bundled subscriptions the
 * desktop would make that worse, not better.
 *
 * A channel that fails is **dropped from this refresh but reported**: one rate-limited channel must
 * not blank out the other sixty, and equally must not vanish without trace, which is the failure
 * mode slice 1 existed to remove.
 */
class DesktopFeedRefresher(
    private val store: DesktopFeedStore = DesktopFeedStore(),
) {
    private val mutex = Mutex()

    private val _state = MutableStateFlow(FeedRefreshState())
    val state: StateFlow<FeedRefreshState> = _state.asStateFlow()

    private val _videos = MutableStateFlow<List<Video>>(emptyList())

    /** The cached feed. Populated from disk by [loadCached] and replaced by [refresh]. */
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    /** Reads the persisted feed so a launch shows something before any network call. */
    fun loadCached(nowMillis: Long = System.currentTimeMillis()) {
        _videos.value = store.load(nowMillis)
    }

    /** Whether the cache is old enough to be worth refreshing on its own. */
    fun isStale(nowMillis: Long = System.currentTimeMillis()): Boolean =
        feedIsStale(store.lastRefreshedAtMillis(), nowMillis)

    /**
     * Refreshes every channel in [subscriptions], newest first, and persists the result.
     *
     * Re-entrant calls are serialised rather than stacked: two refreshes at once would double the
     * request burst the concurrency limit exists to prevent.
     */
    suspend fun refresh(subscriptions: List<YtSubscription>, nowMillis: Long = System.currentTimeMillis()) {
        mutex.withLock {
            _state.value = FeedRefreshState(running = true, done = 0, total = subscriptions.size)
            var lastError: AppError? = null
            var completed = 0

            val fetched = coroutineScope {
                subscriptions
                    .chunked(FEED_FETCH_CONCURRENCY)
                    .flatMap { batch ->
                        batch.map { subscription ->
                            async { subscription to YouTube.channelVideos(subscription.url) }
                        }.awaitAll()
                    }
                    .flatMap { (_, result) ->
                        completed++
                        _state.value = _state.value.copy(done = completed)
                        when (result) {
                            is AppResult.Success -> withinFeedWindow(result.value, nowMillis)
                            is AppResult.Failure -> {
                                lastError = result.error
                                emptyList()
                            }
                        }
                    }
            }

            val ordered = orderFeed(fetched, subscriptions.map { it.url })
            _videos.value = ordered
            store.save(ordered, nowMillis)
            _state.value = FeedRefreshState(running = false, done = completed, total = subscriptions.size, lastError = lastError)
        }
    }
}

/**
 * Whether a feed last written at [lastRefreshedAtMillis] should be refreshed.
 *
 * A never-written cache is always stale. Pulled out as a plain function so the decision is testable
 * without a clock, a disk or a network.
 */
fun feedIsStale(
    lastRefreshedAtMillis: Long?,
    nowMillis: Long,
    maxAgeMs: Long = FEED_STALE_AFTER_MS,
): Boolean {
    val last = lastRefreshedAtMillis ?: return true
    return nowMillis - last >= maxAgeMs
}

/**
 * Thirty minutes. Short enough that the feed is worth calling live, long enough that reopening the
 * tab a few times in an evening does not re-run 61 extractions each time.
 */
const val FEED_STALE_AFTER_MS: Long = 30 * 60 * 1000L

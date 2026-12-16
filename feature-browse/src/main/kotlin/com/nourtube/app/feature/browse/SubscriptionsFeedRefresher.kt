package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.KidsModeSettings
import com.nourtube.app.library.api.SubscriptionsFeedStore
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.shouldRefreshFeed
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the one copy of "show the cached subscriptions feed, and re-fetch it only when it's stale"
 * (v1.11.8), shared by the three screens built on subscriptions: Home, Subscriptions and
 * Notifications.
 *
 * A refresh is one `fetchChannel` extraction **per subscribed channel** -- twenty network round
 * trips for the owner's list. Before this, each of those three screens fetched independently on
 * every open, which is a large part of the standing "the app feels heavy" complaint. Now the cache
 * renders instantly and the fetch is shared, deduplicated and skipped when recent.
 *
 * `@Singleton` rather than per-ViewModel precisely so the three screens share both the [mutex] and
 * the timestamp: switching Home -> Subscriptions -> Notifications inside ten minutes now costs one
 * fetch in total rather than three.
 *
 * The `nowMillis` parameters on [refreshIfStale]/[refreshNow] are the clock seam -- tests pass a
 * fixed clock so a 48-hour window is something they can reason about rather than a race against the
 * wall clock. A defaulted parameter rather than an injected clock because Dagger would need a
 * binding for `() -> Long`; this is the same shape `SubscriptionsViewModel.importFromTakeout`
 * already uses.
 */
@Singleton
class SubscriptionsFeedRefresher @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val feedStore: SubscriptionsFeedStore,
    private val subscriptionsFeedCache: SubscriptionsFeedCache,
    private val kidsModeSettings: KidsModeSettings,
) {

    /**
     * The cached 48-hour window, already in the user's channel order. Renders with no network.
     *
     * **v1.14.0 — this is where YouTube Kids Mode is enforced for every subscriptions surface at
     * once.** Home, Subscriptions and Notifications all read this one flow, so filtering here means
     * none of the three can be the one that forgets. Filtering at each screen instead would be
     * three places to get right and three places for a future screen to miss.
     *
     * The filter is applied on **read**, not only at fetch, because the persisted cache still holds
     * the previous mode's videos the moment the switch is flipped and renders before any refresh
     * can land -- see [kidsFilteredFeed] for the full list of paths this covers. With Kids Mode off
     * it is a pass-through, so the normal feed is returned byte-for-byte as before.
     */
    val feed: Flow<List<Video>> = combine(
        feedStore.feed,
        kidsModeSettings.kidsModeEnabled,
        kidsModeSettings.disabledChannelIds,
    ) { feed, kidsMode, disabled ->
        kidsFilteredFeed(feed, kidsMode, allowedKidsChannelIds(disabled))
    }

    private val _isRefreshing = MutableStateFlow(false)

    /** True while a refresh is in flight, for the screens' spinners. */
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * Serialises refreshes. Two screens opening back-to-back (Home, then Subscriptions before Home's
     * fetch lands) would otherwise both see a stale timestamp and both fan out across every
     * channel -- forty extractions for one user action, and exactly the request burst that got the
     * device IP throttled in v1.11.3.
     */
    private val mutex = Mutex()

    /**
     * Re-fetches only if the cache is older than [com.nourtube.app.library.api.FEED_STALE_AFTER_MS].
     * What every screen calls on open. Returns whether a fetch actually ran.
     *
     * The staleness check is repeated *inside* the lock: a caller that queued behind another
     * refresh would otherwise fetch again immediately on the strength of the timestamp it read
     * before waiting.
     */
    suspend fun refreshIfStale(nowMillis: Long = System.currentTimeMillis()): Boolean = mutex.withLock {
        if (!shouldRefreshFeed(feedStore.lastRefreshedAtMillis.first(), nowMillis)) return@withLock false
        fetchAndSave(nowMillis)
        true
    }

    /**
     * Re-fetches unconditionally -- the manual pull-to-refresh, which must always do something
     * visible even when the cache is a minute old. Still takes the lock, so it cannot race a
     * refresh already running.
     */
    suspend fun refreshNow(nowMillis: Long = System.currentTimeMillis()) =
        mutex.withLock { fetchAndSave(nowMillis) }

    private suspend fun fetchAndSave(now: Long) {
        _isRefreshing.value = true
        try {
            // v1.14.0: in Kids Mode the fetch itself is redirected to the approved catalogue, so a
            // refresh cannot pull down a single video from a channel the parent has not approved --
            // "refresh does not introduce non-approved channels" holds because the request is never
            // made, not because the result is filtered afterwards. The user's real subscriptions are
            // untouched: nothing is written to SubscriptionsRepository here, and switching the mode
            // off goes straight back to reading it.
            val kidsMode = kidsModeSettings.kidsModeEnabled.first()
            val subscriptions = if (kidsMode) {
                kidsSubscriptions(kidsModeSettings.disabledChannelIds.first(), now)
            } else {
                subscriptionsRepository.subscriptions.first()
            }
            val feed = fetchSubscriptionsFeedWindow(contentSource, subscriptions, now)
            // An empty result from a user who HAS subscriptions is far more likely to be a network
            // failure than a genuine two days of silence across every channel, and overwriting a
            // good cache with it would blank the feed. Keep what we had; the timestamp is not
            // stamped either, so the next open retries.
            if (feed.isEmpty() && subscriptions.isNotEmpty() && feedStore.feed.first().isNotEmpty()) return
            feedStore.save(feed, now)
            subscriptionsFeedCache.recordFeed(feed)
        } finally {
            _isRefreshing.value = false
        }
    }
}

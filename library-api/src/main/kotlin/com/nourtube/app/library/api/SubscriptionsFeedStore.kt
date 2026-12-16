package com.nourtube.app.library.api

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.Flow

/** Default staleness threshold for [shouldRefreshFeed] -- ten minutes. */
const val FEED_STALE_AFTER_MS = 10 * 60 * 1000L

/**
 * Whether the cached subscriptions feed is old enough to be worth re-fetching on open.
 *
 * Refreshing means one `fetchChannel` extraction **per subscribed channel** -- twenty network round
 * trips for the owner's list -- so doing it on every open of Home and Subscriptions is exactly the
 * kind of cost behind their standing "the app feels heavy" complaint. The cached feed renders
 * immediately either way; this only decides whether a refresh runs behind it.
 *
 * A [lastRefreshedAtMillis] in the future (a clock change, or a restore from a device set
 * ahead) reads as fresh rather than stale. Treating it as stale would mean refreshing on every
 * single open until real time caught up -- the worst possible reading of an unreliable clock.
 *
 * Pure and defaulted so both `SubscriptionsViewModel` and the weekly `FeedMaintenanceWorker` apply
 * one definition of "stale".
 */
fun shouldRefreshFeed(
    lastRefreshedAtMillis: Long,
    nowMillis: Long,
    staleAfterMs: Long = FEED_STALE_AFTER_MS,
): Boolean {
    if (lastRefreshedAtMillis <= 0L) return true          // never refreshed
    if (lastRefreshedAtMillis > nowMillis) return false    // clock skew
    return nowMillis - lastRefreshedAtMillis >= staleAfterMs
}

/**
 * The subscriptions feed as last assembled, persisted so opening Home or Subscriptions can render
 * instantly from disk while a refresh (if any) runs behind it.
 *
 * Distinct from `:feature-browse`'s in-memory `SubscriptionsFeedCache`, which holds only the newest
 * upload timestamp for the top bar's bell dot and deliberately resets every process start. This one
 * holds the feed itself and is meant to survive.
 *
 * Holds the **whole** 48-hour window, including videos the user has since watched. Watched videos
 * are filtered out at the view layer instead, so a refresh can never resurrect one as new and
 * un-marking a video returns it to the feed immediately.
 */
interface SubscriptionsFeedStore {
    val feed: Flow<List<Video>>

    /** Epoch millis of the last successful [save]; `0` when the feed has never been assembled. */
    val lastRefreshedAtMillis: Flow<Long>

    /** Replaces the cached feed with [videos] (deduped by id) and stamps [nowMillis]. */
    suspend fun save(videos: List<Video>, nowMillis: Long)

    /**
     * Drops cached entries whose upload time has fallen out of a [windowMs] window ending at
     * [nowMillis]. Called by the weekly maintenance worker; [windowMs] is passed in rather than
     * read from a constant here because the window belongs to the feed feature, not to storage.
     */
    suspend fun trimToWindow(nowMillis: Long, windowMs: Long)
}

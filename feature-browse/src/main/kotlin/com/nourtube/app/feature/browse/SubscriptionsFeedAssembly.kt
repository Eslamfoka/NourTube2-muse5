package com.nourtube.app.feature.browse

import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * Fetching the subscriptions feed.
 *
 * The feed's *rules* — the windows, the ordering, the badges — live next door in
 * `SubscriptionsFeedRules.kt`, which is pure Kotlin and is compiled by the desktop build too. This
 * file is the half that needs [ContentSource] and the repository types, so it stays Android-side.
 * Same package, so nothing here or at any call site needed an import change when they were split.
 */

/**
 * Fetches every subscribed channel's uploads concurrently and assembles the [FEED_CACHE_WINDOW_HOURS]
 * feed: window-filtered, deduped, and ordered by [orderFeed].
 *
 * Keeps the per-channel-failure-tolerant `async`/[awaitAll] shape of the assembly it replaces -- a
 * channel that fails to resolve is dropped rather than failing the whole feed, because one
 * rate-limited channel should not blank out the other nineteen.
 *
 * [subscriptions] arrives already in the user's manual order (see `orderSubscriptions`), so the
 * channel ranking is simply its index.
 */
suspend fun fetchSubscriptionsFeedWindow(
    contentSource: ContentSource,
    subscriptions: List<SubscribedChannel>,
    nowMillis: Long,
): List<Video> = coroutineScope {
    // v1.11.12: fetched in BOUNDED batches, not all at once.
    //
    // This previously started one extraction per subscribed channel simultaneously -- twenty-odd
    // concurrent YouTube extractions for one screen open. That is precisely the request burst
    // documented in v1.11.3 as having got the device's IP throttled, and a throttled channel fetch
    // FAILS, and a failed channel is dropped silently below. The visible result is exactly the
    // owner's report: the feed shows some subscribed channels and not others, differing run to run.
    //
    // Four at a time keeps a twenty-channel refresh quick while staying well under the burst that
    // triggers throttling.
    val fetched = subscriptions
        .chunked(FEED_FETCH_CONCURRENCY)
        .flatMap { batch ->
            batch.map { subscription -> async { contentSource.fetchChannel(subscription.channelId) } }.awaitAll()
        }
        .filterIsInstance<AppResult.Success<ChannelContent>>()
        .flatMap { success -> withinFeedWindow(success.value.videos, nowMillis) }

    orderFeed(fetched, subscriptions.map { it.channelId })
}

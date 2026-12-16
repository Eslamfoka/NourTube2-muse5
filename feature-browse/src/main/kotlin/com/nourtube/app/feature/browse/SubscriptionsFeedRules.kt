package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.FeedBadge

/**
 * The feed's **rules**: which uploads fall in which window, what order they appear in, and which
 * badge each one earns.
 *
 * Split out of `SubscriptionsFeedAssembly.kt`, which keeps the half that actually *fetches* — that
 * half needs `ContentSource` and the repository types, and exists to be wired up by Hilt. Nothing
 * here touches the network, storage or Android.
 *
 * That separation is what lets the **desktop build compile this file directly**, so "what counts as
 * the last 24 hours" and "what New means" have one definition across both apps rather than two that
 * quietly disagree.
 */

/**
 * How far back the feed **cache** reaches: the superset that is fetched from the network and
 * persisted. Unchanged at 48 hours since v1.11.8.
 *
 * v1.11.9 splits the two windows the user actually sees out of this one cache
 * ([SUBSCRIPTIONS_WINDOW_HOURS] and [NEW_CATEGORY_WINDOW_HOURS]) rather than fetching twice. One
 * fetch, one cache, two views: the New category costs no network of its own, and cache-first plus
 * stale-background-refresh apply to both surfaces for free because there is still only one thing
 * being refreshed.
 */
const val FEED_CACHE_WINDOW_HOURS = 48

internal const val FEED_WINDOW_MS = FEED_CACHE_WINDOW_HOURS * 60L * 60L * 1000L

/**
 * The main Subscriptions feed (and Home's "From your subscriptions" block): **the last 24 hours**.
 *
 * v1.11.9, at the owner's request. The 24-hour feed is the "what happened today" surface; anything
 * older but still recent lives in the New category below, so nothing is lost by narrowing this --
 * it moves one tab across rather than out of the app.
 */
const val SUBSCRIPTIONS_WINDOW_HOURS = 24

internal const val SUBSCRIPTIONS_WINDOW_MS = SUBSCRIPTIONS_WINDOW_HOURS * 60L * 60L * 1000L

/**
 * The **New** category: the last 48 hours, i.e. the whole cache window.
 *
 * Deliberately equal to [FEED_CACHE_WINDOW_HOURS] rather than defined in terms of it -- they answer
 * different questions (how far back we *fetch* versus how far back this *category shows*), and a
 * later change to one must not silently move the other.
 */
const val NEW_CATEGORY_WINDOW_HOURS = 48

internal const val NEW_CATEGORY_WINDOW_MS = NEW_CATEGORY_WINDOW_HOURS * 60L * 60L * 1000L

/** Uploads newer than this are badged NEW; the rest of the window is badged UNWATCHED. */
const val FEED_NEW_BADGE_HOURS = 24

internal const val FEED_NEW_BADGE_MS = FEED_NEW_BADGE_HOURS * 60L * 60L * 1000L

/**
 * Sorts by [Video.uploadedAtMillis] descending, with `null` (unknown upload date) always last
 * regardless of direction -- substituting [Long.MIN_VALUE] for `null` achieves that in a
 * descending sort without a custom nulls-aware [Comparator], and can never collide with a real
 * epoch-millis timestamp.
 */
internal fun List<Video>.sortedByUploadDateDescNullsLast(): List<Video> =
    sortedByDescending { it.uploadedAtMillis ?: Long.MIN_VALUE }

/**
 * Keeps only uploads inside the [FEED_CACHE_WINDOW_HOURS] window ending at [nowMillis].
 *
 * A video whose upload time is unknown (`uploadedAtMillis == null`) is **excluded**: we cannot
 * confirm it is recent, and the whole point of this feed is "what went up in the last two days".
 * That is the same call `recentUploadsWithin` already makes for upload notifications, kept
 * deliberately consistent -- a video that does not merit a notification does not merit a NEW badge.
 *
 * Note there is no per-channel or overall cap here, unlike the pre-v1.11.8 assembly this replaces
 * (which took 3 per channel and 50 overall). If three videos went up, three are shown; if a hundred
 * did, a hundred are.
 */
fun withinFeedWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, FEED_WINDOW_MS)

/**
 * Keeps only uploads inside a [windowMs] window ending at [nowMillis].
 *
 * The one window rule the whole feature shares, so the 24-hour feed, the 48-hour New category and
 * the 48-hour fetch filter cannot drift apart in how they treat a boundary or an unknown date. An
 * unknown upload time is excluded everywhere -- see [withinFeedWindow] for why.
 *
 * There is no cap of any kind here: if a channel published a hundred videos in the window, a
 * hundred come back.
 */
fun withinWindow(videos: List<Video>, nowMillis: Long, windowMs: Long): List<Video> {
    val cutoff = nowMillis - windowMs
    return videos.filter { (it.uploadedAtMillis ?: return@filter false) >= cutoff }
}

/**
 * The main Subscriptions feed's window: the last [SUBSCRIPTIONS_WINDOW_HOURS] hours of the cache.
 */
fun subscriptionsWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, SUBSCRIPTIONS_WINDOW_MS)

/**
 * The New category's window: the last [NEW_CATEGORY_WINDOW_HOURS] hours of the cache.
 *
 * A superset of [subscriptionsWindow] by construction, which is what makes "in the feed" and "in
 * New" a single consistent story: everything in the 24-hour feed is also in New, and New adds the
 * previous day on top.
 */
fun newCategoryWindow(videos: List<Video>, nowMillis: Long): List<Video> =
    withinWindow(videos, nowMillis, NEW_CATEGORY_WINDOW_MS)

/**
 * Orders the feed by the user's manual channel ordering first, then newest-upload-first within each
 * channel.
 *
 * The owner picked this over a plain newest-first merge precisely so the drag order is visible: a
 * merged feed sorted only by time would make reordering twenty channels change nothing anyone could
 * see. [channelOrder] holds canonical channel URLs (matching [Video.channelId]); a video whose
 * channel is not in [channelOrder] -- an unordered channel, or one whose id did not resolve -- sorts
 * after every ordered one, still newest-first among its peers.
 *
 * Deduped by [Video.id]: two channels can legitimately surface the same video (a collaboration
 * re-upload), and the same fetch can be folded in twice across a refresh.
 */
fun orderFeed(videos: List<Video>, channelOrder: List<String>): List<Video> {
    val rankByChannel = channelOrder.withIndex().associate { (index, id) -> id to index }
    val unordered = Int.MAX_VALUE
    return videos
        .distinctBy { it.id }
        .sortedWith(
            compareBy<Video> { rankByChannel[it.channelId] ?: unordered }
                .thenByDescending { it.uploadedAtMillis ?: Long.MIN_VALUE },
        )
}

/**
 * True when [channelVideos] (one channel's fetched uploads, newest first) may have been truncated
 * by the extractor's page size rather than by the window -- i.e. every video it returned is still
 * inside the window, so there is no older video proving we reached the end.
 *
 * `ContentSource.fetchChannel` returns roughly one page (~30 uploads), which covers 48 hours for
 * any ordinary channel. This is how the feed can say so honestly when it doesn't, instead of
 * implying it showed everything.
 */
fun mayHaveMoreInWindow(channelVideos: List<Video>, nowMillis: Long): Boolean =
    channelVideos.isNotEmpty() && withinFeedWindow(channelVideos, nowMillis).size == channelVideos.size

/**
 * Which badge a feed card shows (v1.11.8).
 *
 * Every video reaching the feed is unwatched -- watched ones leave it for Library ▸ Watched -- so
 * the badge distinguishes *how new* rather than whether it has been seen: NEW inside
 * [FEED_NEW_BADGE_HOURS], UNWATCHED for the rest of the window. An unknown upload time cannot be
 * placed on that scale, so it gets no badge rather than a guessed one (it also never reaches the
 * feed, since [withinFeedWindow] excludes it -- this is defence for other callers).
 */
fun feedBadgeFor(uploadedAtMillis: Long?, nowMillis: Long): FeedBadge {
    val uploaded = uploadedAtMillis ?: return FeedBadge.None
    if (uploaded < nowMillis - FEED_WINDOW_MS) return FeedBadge.None
    return if (uploaded >= nowMillis - FEED_NEW_BADGE_MS) FeedBadge.New else FeedBadge.Unwatched
}

/**
 * How many channels a feed refresh fetches at once.
 *
 * Bounded rather than "all of them" because the phone once started one extraction per subscribed
 * channel simultaneously, and that burst got the owner's IP throttled. A throttled channel fetch
 * fails, and a failed channel is dropped — so the visible symptom was a feed showing some
 * subscribed channels and not others, differing run to run.
 *
 * A rule rather than an implementation detail, and shared for that reason: the desktop has 61
 * bundled subscriptions and would make the same mistake worse.
 */
const val FEED_FETCH_CONCURRENCY = 4

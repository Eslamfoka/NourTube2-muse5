package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video

/**
 * The one rule that decides whether a video may be shown while YouTube Kids Mode is on (v1.14.0).
 *
 * ## Why a filter *as well as* fetching only kids channels
 *
 * When Kids Mode is on, `SubscriptionsFeedRefresher` fetches the approved catalogue instead of the
 * user's subscriptions, so in the normal case nothing unapproved is ever downloaded. This filter is
 * the second line, and it is not redundant -- it covers the moments where the fetch is not the thing
 * producing the list:
 *
 * - the **persisted cache** still holds the previous mode's videos the instant the switch is
 *   flipped, and renders before any refresh completes;
 * - a refresh that fails, or is skipped as still-fresh, leaves that cache in place;
 * - `orderFeed` dedupes by video id, and a **collaboration re-upload** can carry a different
 *   channelId than the one it was fetched from.
 *
 * Filtering at the point of *reading* the feed means every one of those paths is covered by the
 * same rule, rather than each being remembered separately.
 *
 * ## Unknown channel means blocked
 *
 * A video whose [Video.channelId] is `null` is **excluded** in Kids Mode. That is the same
 * default-closed direction `isRouteAllowedInKidsMode` already takes for unknown routes, and for the
 * same reason: the cost of wrongly hiding a video is that a child sees one fewer cartoon, and the
 * cost of wrongly showing one is a child watching something nobody approved. Only one of those is
 * worth risking.
 */

/** Whether [channelId] is one of the approved kids channels. `null` is never allowed -- see the file doc. */
fun isChannelAllowedInKidsMode(channelId: String?, allowedChannelIds: Set<String>): Boolean =
    channelId != null && channelId in allowedChannelIds

/**
 * [videos] restricted to [allowedChannelIds] when [kidsModeEnabled], and returned untouched when it
 * is not.
 *
 * The pass-through when the mode is off is what makes "turning Kids Mode off restores the normal
 * subscriptions immediately" true: nothing about the normal feed is rewritten, reordered or
 * re-fetched on the way through, so the list the user had is the list they get back.
 */
fun kidsFilteredFeed(
    videos: List<Video>,
    kidsModeEnabled: Boolean,
    allowedChannelIds: Set<String>,
): List<Video> {
    if (!kidsModeEnabled) return videos
    return videos.filter { isChannelAllowedInKidsMode(it.channelId, allowedChannelIds) }
}

/**
 * The approved channel URLs currently switched on, given the persisted [disabledChannelIds].
 *
 * Kept next to the filter rather than derived at each call site so "which channels count as
 * allowed" has exactly one definition shared by the feed filter, the fetch, and the queue guard.
 */
fun allowedKidsChannelIds(disabledChannelIds: Set<String>): Set<String> =
    activeKidsChannels(disabledChannelIds).mapTo(LinkedHashSet()) { it.channelId }

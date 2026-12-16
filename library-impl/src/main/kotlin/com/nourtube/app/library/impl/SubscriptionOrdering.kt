package com.nourtube.app.library.impl

import com.nourtube.app.library.api.SubscribedChannel

/**
 * Applies the user's manual channel [order] (a list of channelIds -- see
 * `SubscriptionsRepository.channelOrder`) to [channels].
 *
 * Channels named in [order] come first, in that order; everything else follows newest-subscribed
 * first, which is the ordering the app used before v1.11.8 and therefore what an un-reordered
 * install still sees.
 *
 * [order] and [channels] are written independently -- the order is saved by the reorder screen,
 * while channels are added and removed by subscribing, importing and unsubscribing -- so the two
 * routinely disagree. Both directions of disagreement are absorbed here rather than at call sites:
 *
 * - An id in [order] with no matching channel (the user unsubscribed after ordering) is skipped.
 * - A channel absent from [order] (subscribed after the order was saved) falls into the tail.
 * - A repeated id in [order] is applied at its first position only.
 *
 * The invariant that matters: **every channel in [channels] appears exactly once in the result**.
 * A stale order must never be able to hide a channel from the user's own feed.
 */
fun orderSubscriptions(
    channels: List<SubscribedChannel>,
    order: List<String>,
): List<SubscribedChannel> {
    if (order.isEmpty()) return channels.sortedByDescending { it.subscribedAtMillis }

    val byId = channels.associateBy { it.channelId }
    val placed = LinkedHashSet<String>()
    val ordered = ArrayList<SubscribedChannel>(channels.size)
    for (channelId in order) {
        if (!placed.add(channelId)) continue
        byId[channelId]?.let(ordered::add)
    }

    val remainder = channels
        .filterNot { it.channelId in placed }
        .sortedByDescending { it.subscribedAtMillis }

    return ordered + remainder
}

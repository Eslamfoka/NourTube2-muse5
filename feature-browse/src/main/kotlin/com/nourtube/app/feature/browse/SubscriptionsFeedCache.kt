package com.nourtube.app.feature.browse

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Process-lifetime cache of the newest [Video.uploadedAtMillis] seen across any
 * subscriptions-backed feed assembly -- [BrowseViewModel]'s "From your subscriptions" section,
 * [SubscriptionsViewModel]'s combined feed, and [NotificationsViewModel]'s feed all call
 * [recordFeed] with whatever they just fetched.
 *
 * This is the app module's `InboxViewModel`'s other half of the bell-dot decision: comparing
 * [newestUploadMillis] against `InboxStateRepository.lastOpenedMillis` tells `NourTubeTopBar`
 * whether to show its unseen dot, without any of the three feed screens needing to know about
 * each other or about the inbox state directly.
 *
 * A plain `@Singleton`/`@Inject constructor()` class rather than an interface behind an api
 * module -- there's exactly one implementation, it holds no persisted state (resets every process
 * start, which is fine: the dot only needs to reflect uploads discovered *this session*), and
 * nothing needs to fake it in tests (its logic is trivial enough to exercise directly).
 */
@Singleton
class SubscriptionsFeedCache @Inject constructor() {

    val newestUploadMillis = MutableStateFlow(0L)

    /**
     * Folds [videos]' [Video.uploadedAtMillis] values (ignoring `null`s, i.e. unknown upload
     * dates) into [newestUploadMillis] -- but only ever raises it, never lowers it. A later feed
     * assembly can legitimately omit a previously-seen newer video (a per-channel/overall cap, or
     * the user unsubscribing from that video's channel); that must never make the bell dot
     * disappear for an upload the user hasn't actually opened Notifications to see yet.
     */
    fun recordFeed(videos: List<Video>) {
        val maxSeen = videos.mapNotNull { it.uploadedAtMillis }.maxOrNull() ?: return
        if (maxSeen > newestUploadMillis.value) {
            newestUploadMillis.value = maxSeen
        }
    }
}

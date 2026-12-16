package com.nourtube.app.maintenance

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nourtube.app.feature.browse.FEED_CACHE_WINDOW_HOURS
import com.nourtube.app.feature.browse.SubscriptionsFeedRefresher
import com.nourtube.app.library.api.SubscriptionsFeedStore
import com.nourtube.app.library.api.WatchedVideosRepository
import com.nourtube.app.library.impl.WATCHED_LIMIT
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * The weekly maintenance cycle (v1.11.8), scheduled by [applyFeedMaintenanceSchedule].
 *
 * Three jobs, in this order:
 *
 * 1. **Trim the feed cache to the 48-hour window.** Between runs the cache accumulates videos that
 *    have aged out; they are already invisible (the view filters by window) but still occupy the
 *    stored JSON.
 * 2. **Refresh the feed**, so opening the app after a week away is not a cold twenty-channel fetch
 *    in front of the user.
 * 3. **Compact the watched list** to its newest [WATCHED_LIMIT] entries, recording what it removed
 *    into [FeedMaintenanceReport] so the Watched screen can say so. At roughly ten videos a day
 *    that limit is over half a year of watching, so most users will never see a non-zero count --
 *    but when one happens the user is told, because "do not silently delete" was the requirement.
 *
 * Every step is wrapped so one failure cannot cost the others: a refresh needs the network and can
 * legitimately fail, and there is no reason for that to also skip the pruning.
 */
@HiltWorker
class FeedMaintenanceWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val feedStore: SubscriptionsFeedStore,
    private val feedRefresher: SubscriptionsFeedRefresher,
    private val watchedVideosRepository: WatchedVideosRepository,
    private val report: FeedMaintenanceReport,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val now = System.currentTimeMillis()

        runCatching { feedStore.trimToWindow(now, FEED_CACHE_WINDOW_HOURS * 60L * 60L * 1000L) }

        // refreshNow rather than refreshIfStale: a weekly run is by definition past any staleness
        // threshold, and the point is to have fresh content waiting.
        runCatching { feedRefresher.refreshNow(now) }

        runCatching {
            val removed = watchedVideosRepository.prune(WATCHED_LIMIT)
            report.recordPrune(removed, now)
        }

        return Result.success()
    }
}

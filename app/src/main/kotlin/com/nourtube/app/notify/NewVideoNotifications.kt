package com.nourtube.app.notify

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nourtube.app.core.model.Video
import java.util.concurrent.TimeUnit
import com.nourtube.app.R

/**
 * Pure selection used by [NewVideoNotificationWorker]: from [uploads], keep only those uploaded at
 * or after [cutoffMillis] (an unknown upload time — `null` — is excluded, since we can't confirm
 * it's recent), de-duplicated by id, newest first. Extracted as a pure function so the "last 24h"
 * rule is unit-tested without Android. The already-notified filter is applied separately by the
 * worker (the seed path needs this un-deduped-against-history list to adopt the full backlog).
 */
fun recentUploadsWithin(uploads: List<Video>, cutoffMillis: Long): List<Video> =
    uploads.filter { (it.uploadedAtMillis ?: 0L) >= cutoffMillis }
        .distinctBy { it.id }
        .sortedByDescending { it.uploadedAtMillis ?: 0L }

/**
 * Round 25: phone notifications for new uploads from subscribed channels (last 24h). The heavy
 * lifting is in [NewVideoNotificationWorker]; this file holds the channel + the periodic schedule.
 */

/** Notification channel id for the "new video from your subscriptions" alerts. */
const val NEW_VIDEOS_CHANNEL_ID = "new_videos"

/** Unique periodic-work name, so re-scheduling replaces rather than stacks the job. */
private const val NEW_VIDEOS_WORK = "new_videos_check"

/** How often the background check runs — the owner picked every 3 hours (WorkManager min is 15m). */
/**
 * How often subscribed channels are checked for new uploads.
 *
 * 0.20.2: was 3 hours, which meant a notification could land long after the video went up — the
 * owner asked to be told when something is posted, not hours later. One hour is the balance: it's
 * WorkManager's practical floor for a job that fans out network requests across every subscribed
 * channel (the 15-minute minimum would triple the battery cost for little gain, since uploads aren't
 * that frequent), and Android batches it with other wakeups anyway.
 */
private const val CHECK_INTERVAL_HOURS = 1L

/** Creates the notification channel (idempotent). Called from `NourTubeApplication.onCreate()`. */
fun createNewVideosNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(
            NEW_VIDEOS_CHANNEL_ID,
            context.getString(R.string.notif_channel_new_videos),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.notif_channel_new_videos_desc) },
    )
}

/**
 * Schedules (or cancels, when [enabled] is false) the periodic new-videos check. A unique periodic
 * work keeps toggling from stacking duplicate jobs; [ExistingPeriodicWorkPolicy.KEEP] means an
 * already-running schedule isn't reset on every app launch. Requires network — there's nothing to
 * extract offline.
 */
fun applyNewVideosSchedule(context: Context, enabled: Boolean) {
    val workManager = WorkManager.getInstance(context)
    if (!enabled) {
        workManager.cancelUniqueWork(NEW_VIDEOS_WORK)
        return
    }
    val request = PeriodicWorkRequestBuilder<NewVideoNotificationWorker>(
        CHECK_INTERVAL_HOURS, TimeUnit.HOURS,
    ).setConstraints(
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
    ).build()
    workManager.enqueueUniquePeriodicWork(NEW_VIDEOS_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

package com.nourtube.app.notify

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.nourtube.app.MainActivity
import com.nourtube.app.R
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.player.EXTRA_OPEN_VIDEO_ID
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first

/**
 * Round 25: the periodic background check behind "notify me of new videos from my subscriptions".
 * Every run (scheduled every 3h — see [applyNewVideosSchedule]) it fetches each subscribed
 * channel's latest uploads, keeps those uploaded in the last 24h that haven't been alerted before,
 * and posts a grouped phone notification; tapping one opens the app straight to that video (via
 * [EXTRA_OPEN_VIDEO_ID], the same deep-link `MainActivity` already handles for the media
 * notification).
 *
 * Dedup + first-run seeding live in [NewVideoNotifierStore]: the very first run adopts the
 * enable-time backlog as "seen" without notifying, so the user is only alerted about uploads that
 * land AFTER they turned the feature on. Per-channel fetch failures are tolerated (that channel
 * just contributes nothing), matching the app's own subscriptions-feed assembly.
 */
@HiltWorker
class NewVideoNotificationWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val notifierStore: NewVideoNotifierStore,
    private val kidsModeSettings: com.nourtube.app.library.api.KidsModeSettings,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        // v1.14.0: this worker fetches subscriptions INDEPENDENTLY of SubscriptionsFeedRefresher,
        // so the feed's Kids Mode filter does not reach it. Left alone it would notify about the
        // parent's own channels while the mode was on, and tapping the notification deep-links
        // straight into that video -- a bypass of the whole feature, from the lock screen.
        //
        // Same substitution the refresher makes: in Kids Mode the approved catalogue IS the
        // subscription list, so no non-approved channel is even fetched.
        val kidsMode = kidsModeSettings.kidsModeEnabled.first()
        val subscriptions = if (kidsMode) {
            com.nourtube.app.feature.browse.kidsSubscriptions(
                kidsModeSettings.disabledChannelIds.first(),
                System.currentTimeMillis(),
            )
        } else {
            subscriptionsRepository.subscriptions.first()
        }
        if (subscriptions.isEmpty()) return Result.success()

        val cutoff = System.currentTimeMillis() - LAST_24H_MS
        val allVideos = coroutineScope {
            subscriptions.map { sub -> async { channelVideos(sub.channelId) } }.awaitAll()
        }.flatten()
        val recentUploads = recentUploadsWithin(allVideos, cutoff)

        // First run after enabling: adopt whatever is already in the last-24h window as "seen"
        // WITHOUT notifying, so only uploads from now on trigger an alert (no backlog flood).
        if (!notifierStore.hasSeeded) {
            notifierStore.markNotified(recentUploads.map { it.id })
            notifierStore.hasSeeded = true
            return Result.success()
        }

        val alreadyNotified = notifierStore.notifiedIds()
        val fresh = recentUploads.filter { it.id !in alreadyNotified }
        if (fresh.isEmpty()) return Result.success()

        if (NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()) {
            postNotifications(fresh.take(MAX_NOTIFICATIONS))
        }
        // Remember ALL fresh ids (even beyond the display cap) so a capped-out overflow is never
        // re-alerted on the next run.
        notifierStore.markNotified(fresh.map { it.id })
        return Result.success()
    }

    private suspend fun channelVideos(channelId: String): List<Video> =
        // Tolerate a channel that fails to resolve OR throws outright (a network/extractor blip):
        // it just contributes nothing, rather than failing the whole run's awaitAll.
        runCatching {
            when (val result = contentSource.fetchChannel(channelId)) {
                is AppResult.Success -> result.value.videos
                is AppResult.Failure -> emptyList()
            }
        }.getOrDefault(emptyList())

    private fun postNotifications(videos: List<Video>) {
        val manager = NotificationManagerCompat.from(applicationContext)
        videos.forEach { video ->
            runCatching { manager.notify(video.id.hashCode(), buildVideoNotification(video)) }
        }
        // A group summary tidies multiple alerts into one collapsible stack (Android groups them).
        if (videos.size > 1) {
            runCatching { manager.notify(SUMMARY_ID, buildSummaryNotification(videos)) }
        }
    }

    private fun buildVideoNotification(video: Video): Notification =
        NotificationCompat.Builder(applicationContext, NEW_VIDEOS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(video.channelName)
            .setContentText(video.title)
            .setStyle(NotificationCompat.BigTextStyle().bigText(video.title))
            .setAutoCancel(true)
            .setGroup(GROUP_KEY)
            .setContentIntent(openVideoIntent(video.id))
            .build()

    private fun buildSummaryNotification(videos: List<Video>): Notification {
        val inbox = NotificationCompat.InboxStyle().setSummaryText(applicationContext.getString(R.string.notif_new_videos_summary))
        // Channel names and video titles are YouTube's; only the separator is ours.
        videos.forEach {
            inbox.addLine(applicationContext.getString(R.string.notif_new_videos_line, it.channelName, it.title))
        }
        return NotificationCompat.Builder(applicationContext, NEW_VIDEOS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_new_videos_title, videos.size))
            .setContentText(applicationContext.getString(R.string.notif_new_videos_text))
            .setStyle(inbox)
            .setGroup(GROUP_KEY)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(openVideoIntent(videos.first().id))
            .build()
    }

    /** Tapping opens (or brings to front) the app and deep-links to this video's player. */
    private fun openVideoIntent(videoId: String): PendingIntent {
        val intent = Intent(applicationContext, MainActivity::class.java).apply {
            // FLAG_ACTIVITY_NEW_TASK is REQUIRED when a PendingIntent launches an Activity from a
            // non-Activity context (a notification): without it, tapping the notification while the
            // app has no running task throws AndroidRuntimeException. SINGLE_TOP reuses the running
            // MainActivity via onNewIntent when it's already up (both read EXTRA_OPEN_VIDEO_ID) --
            // the same flag pair PlaybackService/IptvPlaybackService use for their deep links.
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_VIDEO_ID, videoId)
        }
        return PendingIntent.getActivity(
            applicationContext,
            videoId.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private companion object {
        const val LAST_24H_MS = 24L * 60 * 60 * 1000
        const val MAX_NOTIFICATIONS = 5
        const val SUMMARY_ID = 424242
        const val GROUP_KEY = "com.nourtube.app.NEW_VIDEOS"
    }
}

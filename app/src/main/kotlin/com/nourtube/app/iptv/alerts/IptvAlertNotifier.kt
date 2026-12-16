package com.nourtube.app.iptv.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nourtube.app.R
import com.nourtube.app.iptv.EXTRA_OPEN_IPTV_ROUTE
import com.nourtube.app.iptv.IptvMovie
import dagger.hilt.android.qualifiers.ApplicationContext
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Episodes and films — informative, but not worth interrupting anything for. */
const val IPTV_CONTENT_CHANNEL_ID = "iptv_new_content"

/**
 * Kick-offs — a separate channel on purpose. A match alert is worthless five minutes late, so it
 * gets `IMPORTANCE_HIGH` (it can appear as a heads-up), while a new film sits quietly in the shade.
 * Splitting them also lets the owner silence one without losing the other from Android's settings.
 */
const val IPTV_MATCH_CHANNEL_ID = "iptv_matches"

private const val IPTV_ALERTS_WORK = "iptv_alerts_check"

/** Fixed class name so this module needn't depend on `:app`'s Activity. */
private const val MAIN_ACTIVITY_CLASS = "com.nourtube.app.MainActivity"

/**
 * Posts the Live TV alerts and builds the tap-through that opens exactly what was announced.
 *
 * Every notification carries an in-app route in [EXTRA_OPEN_IPTV_ROUTE] — the same mechanism the
 * IPTV playback notification already uses — so tapping "New episode" lands on that series and
 * tapping a fixture opens that channel, rather than dumping the owner on the home screen to find it
 * themselves. That was the explicit ask.
 */
@Singleton
class IptvAlertNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    fun notifyNewEpisodes(alert: NewEpisodeAlert) {
        val title = if (alert.newEpisodeCount == 1) {
            context.getString(R.string.iptv_notif_new_episode)
        } else {
            context.getString(R.string.iptv_notif_new_episodes, alert.newEpisodeCount)
        }
        val body = buildString {
            append(alert.seriesName)
            if (alert.latestLabel.isNotBlank()) append(" · ${alert.latestLabel}")
        }
        post(
            channelId = IPTV_CONTENT_CHANNEL_ID,
            notificationId = ("ep" + alert.seriesId).hashCode(),
            title = title,
            body = body,
            route = seriesRoute(alert.seriesId, alert.seriesName, alert.coverUrl),
        )
    }

    fun notifyNewMovie(movie: IptvMovie) {
        post(
            channelId = IPTV_CONTENT_CHANNEL_ID,
            notificationId = ("movie" + movie.streamId).hashCode(),
            title = context.getString(R.string.iptv_notif_new_movie),
            body = movie.name,
            route = movieRoute(movie),
        )
    }

    fun notifyMatch(alert: MatchAlert, nowUnixSeconds: Long) {
        post(
            channelId = IPTV_MATCH_CHANNEL_ID,
            notificationId = alert.dedupeKey.hashCode(),
            title = alert.title,
            body = matchAlertText(alert, nowUnixSeconds),
            route = liveRoute(alert.categoryId, alert.channelStreamId),
            highPriority = true,
        )
    }

    private fun post(
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        route: String,
        highPriority: Boolean = false,
    ) {
        val intent = Intent().apply {
            setClassName(context.packageName, MAIN_ACTIVITY_CLASS)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(EXTRA_OPEN_IPTV_ROUTE, route)
        }
        val pending = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            // Distinct request codes above keep one alert from replacing another's intent;
            // IMMUTABLE is required from Android 12 and nothing here needs to mutate it.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(if (highPriority) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        // POST_NOTIFICATIONS may be denied on Android 13+; notify() throws rather than no-ops.
        runCatching { NotificationManagerCompat.from(context).notify(notificationId, notification) }
    }

    private fun seriesRoute(seriesId: String, name: String, cover: String) =
        "iptvSeries/$seriesId/${encode(name)}?cover=${encode(cover)}"

    private fun movieRoute(movie: IptvMovie) =
        "iptvMovie/${movie.streamId}/${movie.containerExtension}/${encode(movie.name)}" +
            "?poster=${encode(movie.iconUrl.orEmpty())}"

    private fun liveRoute(categoryId: String, streamId: String) =
        "iptvLive?categoryId=$categoryId&streamId=$streamId"

    private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")
}

/** Registers both channels. Idempotent, so it's safe to call on every launch. */
fun createIptvAlertChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    runCatching {
        manager.createNotificationChannel(
            NotificationChannel(
                IPTV_CONTENT_CHANNEL_ID,
                context.getString(R.string.iptv_notif_channel_content),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.iptv_notif_channel_content_desc) },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                IPTV_MATCH_CHANNEL_ID,
                context.getString(R.string.iptv_notif_channel_matches),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.iptv_notif_channel_matches_desc) },
        )
    }
}

/**
 * Applies the periodic check, or cancels it when [enabled] is false.
 *
 * [ALERT_POLL_MINUTES] rather than something longer because a fixture alert has a short shelf life —
 * being told about kick-off an hour after it happened is worse than not being told. `KEEP` so
 * re-applying on every launch doesn't reset the cycle and delay the next run indefinitely.
 */
fun applyIptvAlertSchedule(context: Context, enabled: Boolean) {
    val workManager = WorkManager.getInstance(context)
    if (!enabled) {
        workManager.cancelUniqueWork(IPTV_ALERTS_WORK)
        return
    }
    val request = PeriodicWorkRequestBuilder<IptvAlertWorker>(ALERT_POLL_MINUTES, TimeUnit.MINUTES).build()
    workManager.enqueueUniquePeriodicWork(IPTV_ALERTS_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

/**
 * Runs the alert check right now, off the periodic schedule.
 *
 * Behind Settings ▸ "Check now". Without it there is no way to answer "are the alerts working?" —
 * the periodic run is silent and up to 15 minutes away, and the interesting outcomes (a new episode,
 * a kick-off) only happen when they happen. Running it on demand and showing what it found turns an
 * invisible background job into something the owner can actually confirm.
 */
fun runIptvAlertCheckNow(context: Context) {
    WorkManager.getInstance(context).enqueue(OneTimeWorkRequestBuilder<IptvAlertWorker>().build())
}

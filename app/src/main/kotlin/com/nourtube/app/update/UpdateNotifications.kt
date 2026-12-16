package com.nourtube.app.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nourtube.app.MainActivity
import com.nourtube.app.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

const val UPDATES_CHANNEL_ID = "app_updates"
private const val UPDATES_WORK = "nourtube_update_check"
private const val UPDATE_NOTIFICATION_ID = 4711

/** How often to look for a new version. Updates are rare — this only has to beat "next launch". */
private const val CHECK_INTERVAL_HOURS = 6L

/** Remembers the version we last told the user about, so one release notifies once, not every 6h. */
private const val PREFS = "nourtube_update_notify"
private const val KEY_NOTIFIED_VERSION = "notified_version_code"

fun createUpdatesNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(
            UPDATES_CHANNEL_ID,
            context.getString(R.string.notif_channel_updates),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.notif_channel_updates_desc) },
    )
}

/**
 * Schedules the periodic "is there a new version?" check.
 *
 * Owner request (v1.9.5): *"i need to send notification for update like new video posted
 * notification"* — until now a new release was only discovered when the app happened to be opened,
 * because [RemoteUpdateGate] runs on launch. This is the same shape as the new-videos check: a
 * unique periodic job, `KEEP` so relaunching doesn't reset the cycle, network-constrained because
 * there's nothing to check offline.
 */
fun applyUpdateCheckSchedule(context: Context) {
    // Same kill switch the update gate honours: a flavour with auto-update off shouldn't be
    // nagging about updates it won't install either.
    if (!context.resources.getBoolean(R.bool.auto_update_enabled)) {
        WorkManager.getInstance(context).cancelUniqueWork(UPDATES_WORK)
        return
    }
    val request = PeriodicWorkRequestBuilder<UpdateNotificationWorker>(
        CHECK_INTERVAL_HOURS, TimeUnit.HOURS,
    ).setConstraints(
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
    ).build()
    WorkManager.getInstance(context)
        .enqueueUniquePeriodicWork(UPDATES_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

/**
 * Fetches this flavour's update config in the background and posts a notification when it announces
 * a version newer than the one installed. Tapping it opens the app, where [RemoteUpdateGate] runs
 * its normal download-and-install flow — so the notification is purely the *heads-up* the owner
 * asked for, and the install path stays in one place.
 *
 * Fails silently in every direction ([Result.success] on a bad fetch, a `runCatching` around the
 * post): a background job that can't reach the config is not worth a retry storm, and the launch
 * gate still catches everything on next open.
 */
@HiltWorker
class UpdateNotificationWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!context.resources.getBoolean(R.bool.auto_update_enabled)) return Result.success()
        val configUrl = context.getString(R.string.update_config_url)
        if (configUrl.isBlank()) return Result.success()

        val config = fetchRemoteConfig(configUrl) ?: return Result.success()
        val installed = installedVersionCode(context)
        val available = config.availableVersionCode()
        if (available <= installed) return Result.success()

        // One notification per release, not one every six hours.
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_NOTIFIED_VERSION, 0L) >= available) return Result.success()

        if (NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            runCatching {
                NotificationManagerCompat.from(context)
                    .notify(UPDATE_NOTIFICATION_ID, buildNotification(config.message))
            }
        }
        prefs.edit().putLong(KEY_NOTIFIED_VERSION, available).apply()
        return Result.success()
    }

    private fun buildNotification(message: String) =
        NotificationCompat.Builder(applicationContext, UPDATES_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(applicationContext.getString(R.string.notif_update_title))
            .setContentText(
                // The release notes are the owner's own text, shown as written; only the fallback
                // sentence, when there are none, is ours.
                message.lineSequence().firstOrNull { it.isNotBlank() }
                    ?: applicationContext.getString(R.string.notif_update_fallback),
            )
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    /**
     * FLAG_ACTIVITY_NEW_TASK is required for a PendingIntent launching an Activity from a
     * notification; SINGLE_TOP reuses a running MainActivity — the same pair every other deep link
     * in the app uses.
     */
    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        UPDATE_NOTIFICATION_ID,
        Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

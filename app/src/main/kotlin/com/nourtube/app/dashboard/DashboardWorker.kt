package com.nourtube.app.dashboard

import com.nourtube.app.BuildAudience
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nourtube.app.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

const val DASHBOARD_CHANNEL_ID = "owner_dashboard"
private const val DASHBOARD_WORK = "owner_dashboard_poll"
private const val POLL_INTERVAL_HOURS = 2L

/**
 * Polls the dashboard in the **owner's** build and raises a notification when something the owner
 * would want to know happens: a new person opened the Shared app, or a channel became popular enough
 * to consider bundling.
 *
 * Runs only in the personal build ([BuildAudience.isOwnerBuild]); the schedule isn't even applied
 * in the builds the owner hands out. Each poll compares against what was already
 * announced ([DashboardSeenState]) so the same install or trend is never notified twice. Best-effort
 * — a failed fetch just waits for the next poll.
 */
@HiltWorker
class DashboardWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val repository: DashboardRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val snapshot = runCatching { repository.loadSnapshot() }.getOrNull() ?: return Result.success()
        val state = DashboardSeenState(applicationContext)
        val notifier = DashboardNotifier(applicationContext)

        val knownInstalls = state.knownInstallIds()
        val newInstalls = snapshot.installs.filter { it.installId !in knownInstalls }
        // Suppress the very first poll after install: without a baseline it would announce every
        // existing user at once. Recording the ids without notifying establishes that baseline.
        if (knownInstalls.isNotEmpty()) {
            newInstalls.forEach { notifier.notifyNewUser(it.name) }
        }
        state.putKnownInstallIds(snapshot.installs.map { it.installId }.toSet())

        val alreadyTrending = state.notifiedTrending()
        val fresh = newlyTrending(snapshot.topChannels, alreadyTrending)
        fresh.forEach { notifier.notifyTrending(it) }
        if (fresh.isNotEmpty()) {
            state.putNotifiedTrending(alreadyTrending + fresh.map { it.name })
        }

        // Notify the owner of new problem reports. First poll records a baseline silently.
        val knownFeedback = state.knownFeedbackIds()
        val newFeedback = snapshot.feedback.filter { it.id !in knownFeedback }
        if (knownFeedback.isNotEmpty()) newFeedback.forEach { notifier.notifyFeedback(it) }
        state.putKnownFeedbackIds(snapshot.feedback.map { it.id }.toSet())

        return Result.success()
    }
}

/** Remembers what's already been announced, so notifications don't repeat. */
class DashboardSeenState(context: Context) {
    private val prefs = context.getSharedPreferences("dashboard_seen", Context.MODE_PRIVATE)
    fun knownInstallIds(): Set<String> = prefs.getStringSet(KEY_INSTALLS, emptySet()).orEmpty()
    fun putKnownInstallIds(ids: Set<String>) = prefs.edit().putStringSet(KEY_INSTALLS, ids).apply()
    fun notifiedTrending(): Set<String> = prefs.getStringSet(KEY_TRENDING, emptySet()).orEmpty()
    fun putNotifiedTrending(names: Set<String>) = prefs.edit().putStringSet(KEY_TRENDING, names).apply()
    fun knownFeedbackIds(): Set<String> = prefs.getStringSet(KEY_FEEDBACK, emptySet()).orEmpty()
    fun putKnownFeedbackIds(ids: Set<String>) = prefs.edit().putStringSet(KEY_FEEDBACK, ids).apply()

    private companion object {
        const val KEY_INSTALLS = "known_install_ids"
        const val KEY_TRENDING = "notified_trending"
        const val KEY_FEEDBACK = "known_feedback_ids"
    }
}

/** Posts the dashboard notifications. Plain [NotificationCompat], same shape as the app's others. */
class DashboardNotifier(private val context: Context) {

    fun notifyNewUser(name: String) {
        post(
            ("newuser" + name).hashCode(),
            context.getString(R.string.dash_notif_new_user),
            if (name.isBlank()) {
                context.getString(R.string.dash_notif_someone_opened)
            } else {
                context.getString(R.string.dash_notif_name_opened, name)
            },
        )
    }

    fun notifyTrending(entry: PopularityEntry) {
        post(
            ("trend" + entry.name).hashCode(),
            context.getString(R.string.dash_notif_trending),
            // entry.name is the CHANNEL's own name and is never translated.
            context.getString(R.string.dash_notif_trending_body, entry.name, entry.count.toInt()),
        )
    }

    fun notifyFeedback(fb: FeedbackEntry) {
        val preview = fb.text.take(120).ifBlank { "(no description)" }
        post(("fb" + fb.id).hashCode(), "New problem report",
            if (fb.device.isBlank()) preview else "$preview\n— ${fb.device}")
    }

    private fun post(id: Int, title: String, body: String) {
        val notification = NotificationCompat.Builder(context, DASHBOARD_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }
}

/** Registers the dashboard notification channel. Idempotent. */
fun createDashboardChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    runCatching {
        manager.createNotificationChannel(
            NotificationChannel(
                DASHBOARD_CHANNEL_ID,
                context.getString(R.string.dash_notif_channel),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply { description = context.getString(R.string.dash_notif_channel_desc) },
        )
    }
}

/**
 * Applies the dashboard poll — **owner's build only.** A no-op in the Shared build, whose users must
 * not poll a dashboard about themselves.
 */
fun applyDashboardSchedule(context: Context) {
    if (!BuildAudience.isOwnerBuild) return
    createDashboardChannel(context)
    val request = PeriodicWorkRequestBuilder<DashboardWorker>(POLL_INTERVAL_HOURS, TimeUnit.HOURS).build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        DASHBOARD_WORK, ExistingPeriodicWorkPolicy.KEEP, request,
    )
}

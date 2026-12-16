package com.nourtube.app.football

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
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.nourtube.app.MainActivity
import com.nourtube.app.R
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.util.concurrent.TimeUnit

const val GOALS_CHANNEL_ID = "football_goals"
private const val GOALS_PERIODIC_WORK = "nourtube_goal_scout"
private const val GOALS_TIGHT_WORK = "nourtube_goal_tight"

/**
 * WorkManager's floor for periodic work. Too slow on its own for a goal alert, which is why a run
 * that finds a match in play chains the tighter one-off below.
 */
private const val SCOUT_INTERVAL_MINUTES = 15L

/** The tight loop while a followed match is actually being played. */
private const val TIGHT_INTERVAL_MINUTES = 2L

fun createGoalsNotificationChannel(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    manager.createNotificationChannel(
        NotificationChannel(
            GOALS_CHANNEL_ID,
            context.getString(R.string.fb_goals_channel),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.fb_goals_channel_desc) },
    )
}

/**
 * Starts (or stops) the goal-alert schedule.
 *
 * Two-stage on purpose. WorkManager's minimum periodic interval is 15 minutes, and a goal announced
 * a quarter of an hour late is worse than no alert at all — so the periodic job is only a *scout*:
 * it notices that a followed match has kicked off and hands over to a 2-minute one-off chain that
 * re-arms itself until the last followed match is out of its play window. Between matches nothing
 * polls at all, which is what keeps this off the battery and off a shared API quota.
 */
fun applyGoalAlertSchedule(context: Context, enabled: Boolean) {
    val workManager = WorkManager.getInstance(context)
    if (!enabled) {
        workManager.cancelUniqueWork(GOALS_PERIODIC_WORK)
        workManager.cancelUniqueWork(GOALS_TIGHT_WORK)
        return
    }
    val request = PeriodicWorkRequestBuilder<GoalNotificationWorker>(
        SCOUT_INTERVAL_MINUTES, TimeUnit.MINUTES,
    ).setConstraints(
        Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
    ).build()
    workManager.enqueueUniquePeriodicWork(GOALS_PERIODIC_WORK, ExistingPeriodicWorkPolicy.KEEP, request)
}

/**
 * Checks followed teams' matches and posts a notification when the score changes.
 *
 * **Only teams, never whole competitions.** The follow list drives the *screen* with competitions
 * too, but a goal alert for every Champions League fixture is spam — the owner asked for their
 * teams, and this is the one place the distinction matters.
 */
@HiltWorker
class GoalNotificationWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val repository: FootballRepository,
    private val followStore: FootballFollowStore,
    private val scoreStore: LastScoreStore,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!scoreStore.goalAlertsEnabled) return Result.success()
        // No premium key means no live scores at all; there is nothing to compare.
        if (!repository.hasLiveScoreKey()) return Result.success()
        val teams = followStore.followedTeams
        if (teams.isEmpty()) return Result.success()

        val live = runCatching { repository.liveScores() }.getOrDefault(emptyList())
        val mine = live.filter { match ->
            teams.any { it.equalsTeam(match.homeTeam) || it.equalsTeam(match.awayTeam) }
        }

        mine.forEach { match ->
            if (!match.hasScore) return@forEach
            val current = "${match.homeScore}-${match.awayScore}"
            val previous = scoreStore.lastScore(match.id)
            // A first sighting is recorded WITHOUT notifying: joining a match at 2-1 must not fire
            // three phantom goal alerts for goals that were scored before we were watching.
            if (previous != null && previous != current) notifyGoal(match)
            scoreStore.putScore(match.id, current)
        }

        // Keep the tight loop alive only while a followed match is actually being played.
        if (mine.any { it.status == MatchStatus.Live || it.status == MatchStatus.HalfTime }) {
            scheduleTightCheck()
        } else {
            scoreStore.clearFinished(mine.filter { it.status == MatchStatus.Finished }.map { it.id })
        }
        return Result.success()
    }

    private fun scheduleTightCheck() {
        val request = OneTimeWorkRequestBuilder<GoalNotificationWorker>()
            .setInitialDelay(TIGHT_INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        // REPLACE, so two overlapping runs can't build two parallel chains polling the same match.
        WorkManager.getInstance(applicationContext)
            .enqueueUniqueWork(GOALS_TIGHT_WORK, ExistingWorkPolicy.REPLACE, request)
    }

    private fun notifyGoal(match: FootballMatch) {
        val context = applicationContext
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val minute = match.minute?.let { " $it'" }.orEmpty()
        val notification = NotificationCompat.Builder(context, GOALS_CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(context.getString(R.string.fb_goal_title, minute))
            .setContentText(
                context.getString(
                    R.string.fb_goal_body,
                    match.homeTeam,
                    match.homeScore.toString(),
                    match.awayScore.toString(),
                    match.awayTeam,
                ),
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(match.id.hashCode()))
            .build()
        runCatching {
            NotificationManagerCompat.from(context).notify(match.id.hashCode(), notification)
        }
    }

    private fun openAppIntent(requestCode: Int): PendingIntent = PendingIntent.getActivity(
        applicationContext,
        requestCode,
        Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

/**
 * Remembers the last score seen per match, which is the whole basis for "did someone just score?".
 *
 * Also owns the goal-alerts toggle, because the two are the same feature and splitting the state
 * across two stores buys nothing.
 */
@javax.inject.Singleton
class LastScoreStore @javax.inject.Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var goalAlertsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit().putBoolean(KEY_ENABLED, value).apply()

    fun lastScore(matchId: String): String? = prefs.getString(scoreKey(matchId), null)

    fun putScore(matchId: String, score: String) {
        prefs.edit().putString(scoreKey(matchId), score).apply()
    }

    /** Drops finished matches so the file doesn't grow one entry per fixture, forever. */
    fun clearFinished(matchIds: List<String>) {
        if (matchIds.isEmpty()) return
        prefs.edit().apply { matchIds.forEach { remove(scoreKey(it)) } }.apply()
    }

    private fun scoreKey(matchId: String) = "score_$matchId"

    private companion object {
        const val PREFS = "nourtube_football_scores"
        const val KEY_ENABLED = "goal_alerts_enabled"
    }
}

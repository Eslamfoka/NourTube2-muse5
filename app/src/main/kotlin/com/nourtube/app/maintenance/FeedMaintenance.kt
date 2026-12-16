package com.nourtube.app.maintenance

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nourtube.app.library.api.WatchedMaintenanceNotice
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Unique periodic-work name, so re-scheduling replaces rather than stacks the job. */
private const val FEED_MAINTENANCE_WORK = "feed_maintenance"

/**
 * The weekly maintenance cycle (v1.11.8). Seven days is the cadence the owner asked for; there is
 * nothing here that benefits from running more often, and the feed is already refreshed on open.
 *
 * `KEEP` so an already-scheduled cycle is not reset on every app launch -- with a 7-day period,
 * `REPLACE` on each launch would mean it effectively never runs for anyone who opens the app
 * weekly.
 */
fun applyFeedMaintenanceSchedule(context: Context) {
    val request = PeriodicWorkRequestBuilder<FeedMaintenanceWorker>(7, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(
        FEED_MAINTENANCE_WORK,
        ExistingPeriodicWorkPolicy.KEEP,
        request,
    )
}

/**
 * What the last maintenance run removed, so the Watched screen can tell the user.
 *
 * The owner was promised watched videos would not be silently deleted. Trimming a list that has
 * grown past [com.nourtube.app.library.impl.WATCHED_LIMIT] is acceptable; doing it invisibly is
 * not, so the count and the date are persisted here and surfaced until dismissed.
 */
@Singleton
class FeedMaintenanceReport @Inject constructor(
    @ApplicationContext private val context: Context,
) : WatchedMaintenanceNotice {
    private val store = context.feedMaintenanceDataStore

    /** Human-readable notice, or `null` when the last run removed nothing (the normal case). */
    override val notice: Flow<String?> = store.data.map { prefs ->
        val removed = prefs[KEY_REMOVED_COUNT] ?: 0
        if (removed <= 0) return@map null
        val at = prefs[KEY_REMOVED_AT] ?: 0L
        val date = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
            .format(java.util.Date(at))
        "$removed older watched ${if (removed == 1) "entry" else "entries"} removed on $date to save space."
    }

    suspend fun recordPrune(removedCount: Int, nowMillis: Long) {
        if (removedCount <= 0) return
        store.edit { prefs ->
            prefs[KEY_REMOVED_COUNT] = (prefs[KEY_REMOVED_COUNT] ?: 0) + removedCount
            prefs[KEY_REMOVED_AT] = nowMillis
        }
    }

    /** Called when the user has seen the notice. */
    override suspend fun dismiss() {
        store.edit { prefs ->
            prefs[KEY_REMOVED_COUNT] = 0
        }
    }

    private companion object {
        val KEY_REMOVED_COUNT = intPreferencesKey("watched_pruned_count")
        val KEY_REMOVED_AT = longPreferencesKey("watched_pruned_at")
    }
}

private val Context.feedMaintenanceDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "feed_maintenance")

/** Binds [FeedMaintenanceReport] as the notice `:feature-library`'s WatchedViewModel reads. */
@Module
@InstallIn(SingletonComponent::class)
abstract class FeedMaintenanceModule {
    @Binds
    abstract fun bindWatchedMaintenanceNotice(impl: FeedMaintenanceReport): WatchedMaintenanceNotice
}

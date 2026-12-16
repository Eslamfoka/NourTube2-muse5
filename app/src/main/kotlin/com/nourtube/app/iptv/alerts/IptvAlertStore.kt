package com.nourtube.app.iptv.alerts

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val KEY_SERIES_COUNTS = stringPreferencesKey("series_episode_counts")
private val KEY_LAST_MOVIE_SEEN = longPreferencesKey("last_movie_added_seen")
private val KEY_NOTIFIED_MATCHES = stringPreferencesKey("notified_match_keys")
private val KEY_LAST_RUN_AT = longPreferencesKey("last_run_at_millis")
private val KEY_LAST_RUN_SUMMARY = stringPreferencesKey("last_run_summary")

/** How long a fired match alert is remembered, so the same kick-off is never announced twice. */
private const val MATCH_MEMORY_SECONDS = 12 * 3600L

/** Cap on remembered match keys, so the record can't grow without bound over a season. */
private const val MAX_REMEMBERED_MATCHES = 200

private val Context.iptvAlertDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_alerts")

/**
 * What the alert worker already knows, so it can tell *new* from *seen*.
 *
 * This is the whole difference between a useful notification and spam: without a persisted baseline
 * every run would re-announce the same episodes, the same films and the same kick-off. Everything
 * here is a small, self-pruning record — episode counts per series, the newest film timestamp seen,
 * and recently-fired match keys.
 */
@Singleton
class IptvAlertStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val store = context.iptvAlertDataStore

    /**
     * When the last check ran and what it found, as a flow the settings screen shows live.
     *
     * Exists because without it there is no way to tell a working alert system from a broken one:
     * the check is silent, the first run deliberately announces nothing, and match alerts only fire
     * when a match is actually due. The owner asked exactly this — "how do I know it's working?" —
     * and the honest answer before this was that they couldn't.
     */
    val lastRun: Flow<IptvAlertRun?> = store.data.map { prefs ->
        val at = prefs[KEY_LAST_RUN_AT] ?: return@map null
        IptvAlertRun(atMillis = at, summary = prefs[KEY_LAST_RUN_SUMMARY].orEmpty())
    }

    suspend fun recordRun(atMillis: Long, summary: String) {
        store.edit {
            it[KEY_LAST_RUN_AT] = atMillis
            it[KEY_LAST_RUN_SUMMARY] = summary
        }
    }

    /** seriesId -> episode count at the last check. */
    suspend fun seriesCounts(): Map<String, Int> =
        decodeCounts(store.data.first()[KEY_SERIES_COUNTS])

    suspend fun putSeriesCounts(counts: Map<String, Int>) {
        store.edit { it[KEY_SERIES_COUNTS] = encodeCounts(counts) }
    }

    /** Newest VOD `added` timestamp already seen; 0 on a fresh install (which suppresses alerts). */
    suspend fun lastMovieSeen(): Long = store.data.first()[KEY_LAST_MOVIE_SEEN] ?: 0L

    suspend fun putLastMovieSeen(unixSeconds: Long) {
        store.edit { it[KEY_LAST_MOVIE_SEEN] = unixSeconds }
    }

    /**
     * Filters [alerts] down to the ones not yet announced, and records them.
     *
     * Done in a single `edit` so two overlapping worker runs can't both decide the same match is
     * new. Old keys are pruned by their embedded start time rather than a separate timestamp — the
     * key already carries it.
     */
    suspend fun claimUnnotifiedMatches(alerts: List<MatchAlert>, nowUnixSeconds: Long): List<MatchAlert> {
        if (alerts.isEmpty()) return emptyList()
        var claimed: List<MatchAlert> = emptyList()
        store.edit { prefs ->
            val known = decodeKeys(prefs[KEY_NOTIFIED_MATCHES])
            claimed = alerts.filterNot { it.dedupeKey in known }
            if (claimed.isEmpty()) return@edit
            val kept = (known + claimed.map { it.dedupeKey })
                .filter { startTimeOfKey(it)?.let { start -> nowUnixSeconds - start < MATCH_MEMORY_SECONDS } ?: true }
                .takeLast(MAX_REMEMBERED_MATCHES)
            prefs[KEY_NOTIFIED_MATCHES] = encodeKeys(kept)
        }
        return claimed
    }
}

/** The outcome of one alert check, for the settings screen's "last checked" line. */
data class IptvAlertRun(val atMillis: Long, val summary: String)

/** `streamId@start@KIND` -> start, or null if the key isn't in that shape. Pure. */
internal fun startTimeOfKey(key: String): Long? = key.split('@').getOrNull(1)?.toLongOrNull()

internal fun encodeCounts(counts: Map<String, Int>): String =
    counts.entries.joinToString("\n") { "${it.key}\t${it.value}" }

internal fun decodeCounts(raw: String?): Map<String, Int> =
    raw?.split("\n")?.mapNotNull { line ->
        val parts = line.split("\t")
        val id = parts.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val count = parts.getOrNull(1)?.toIntOrNull() ?: return@mapNotNull null
        id to count
    }?.toMap().orEmpty()

internal fun encodeKeys(keys: List<String>): String = keys.joinToString("\n")

internal fun decodeKeys(raw: String?): List<String> =
    raw?.split("\n")?.filter { it.isNotBlank() }.orEmpty()

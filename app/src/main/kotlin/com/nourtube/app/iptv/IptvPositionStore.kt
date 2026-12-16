package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists movie/episode playback positions for "Continue Watching" (Nova redesign T4). One entry
 * per [IptvPlaybackPosition.key]; a save at ≥95% watched REMOVES the entry instead — a finished
 * item has nothing left to continue. Interface + InMemory default follows [IptvFavoritesStore].
 *
 * Round 29 (owner request): finished items are also REMEMBERED as keys in [finishedKeys], so the
 * series page can mark watched episodes (and the movie grid could too). A partial re-watch clears
 * the finished mark again.
 */
interface IptvPositionStore {
    /** Saved positions, most recently updated first. */
    val positions: Flow<List<IptvPlaybackPosition>>

    /**
     * Keys ("kind:contentId") watched to the end (≥95% or a natural playback-end event), most
     * recently finished last. Capped — see FINISHED_CAP.
     */
    val finishedKeys: Flow<Set<String>> get() = kotlinx.coroutines.flow.flowOf(emptySet())

    /** Upserts by key — or removes the key and marks it finished when the position is ≥95%. */
    suspend fun save(position: IptvPlaybackPosition)

    /** Natural playback end: drops the resume entry and marks the key finished. */
    suspend fun remove(key: String)
    suspend fun clearAll()
}

/** The finished-set cap: long series-binge histories stay a few hundred keys, not thousands. */
private const val FINISHED_CAP = 500

/** Pure upsert/finished policy shared by both implementations. */
private fun List<IptvPlaybackPosition>.applying(position: IptvPlaybackPosition): List<IptvPlaybackPosition> {
    val without = filterNot { it.key == position.key }
    val finished = position.durationMs > 0 &&
        position.positionMs.toDouble() / position.durationMs.toDouble() >= 0.95
    return if (finished) without else without + position
}

private fun List<IptvPlaybackPosition>.newestFirst(): List<IptvPlaybackPosition> =
    sortedByDescending { it.updatedAt }

private val Context.iptvPositionsDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_positions")

/** DataStore-backed [IptvPositionStore]; the list is JSON in a single preference key. */
@Singleton
class DataStoreIptvPositionStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvPositionStore {
    private val store = context.iptvPositionsDataStore

    override val positions: Flow<List<IptvPlaybackPosition>> = store.data.map { prefs ->
        (prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()).newestFirst()
    }

    override val finishedKeys: Flow<Set<String>> = store.data.map { prefs ->
        prefs[KEY_FINISHED]?.let { parseFinishedKeys(it) } ?: emptySet()
    }

    override suspend fun save(position: IptvPlaybackPosition) {
        store.edit { prefs ->
            val current = prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()
            prefs[KEY_POSITIONS] = encodePlaybackPositions(current.applying(position))
            val finishedNow = current.applying(position).none { it.key == position.key }
            val finished = (prefs[KEY_FINISHED]?.let { parseFinishedKeys(it) } ?: emptySet()).toMutableSet()
            if (finishedNow) finished.add(position.key) else finished.remove(position.key)
            prefs[KEY_FINISHED] = finished.toList().takeLast(FINISHED_CAP).joinToString("\n")
        }
    }

    override suspend fun remove(key: String) {
        store.edit { prefs ->
            val current = prefs[KEY_POSITIONS]?.let { parsePlaybackPositions(it) } ?: emptyList()
            prefs[KEY_POSITIONS] = encodePlaybackPositions(current.filterNot { it.key == key })
            // A natural playback end is a finish — remember it for the watched marks.
            val finished = (prefs[KEY_FINISHED]?.let { parseFinishedKeys(it) } ?: emptySet()).toMutableSet()
            finished.add(key)
            prefs[KEY_FINISHED] = finished.toList().takeLast(FINISHED_CAP).joinToString("\n")
        }
    }

    override suspend fun clearAll() {
        store.edit {
            it.remove(KEY_POSITIONS)
            it.remove(KEY_FINISHED)
        }
    }

    private companion object {
        val KEY_POSITIONS = stringPreferencesKey("playback_positions_json")
        val KEY_FINISHED = stringPreferencesKey("finished_keys")
    }
}

/** Defensive reader for the finished-keys preference (newline-joined); malformed → empty. */
private fun parseFinishedKeys(raw: String): Set<String> =
    raw.split("\n").map { it.trim() }.filter { it.isNotBlank() }.toSet()

/** In-memory [IptvPositionStore] for ViewModel constructor defaults / tests (see [InMemoryIptvFavoritesStore]). */
class InMemoryIptvPositionStore : IptvPositionStore {
    private val state = MutableStateFlow<List<IptvPlaybackPosition>>(emptyList())
    private val finished = MutableStateFlow<Set<String>>(emptySet())
    override val positions: Flow<List<IptvPlaybackPosition>> = state.map { it.sortedByDescending { p -> p.updatedAt } }
    override val finishedKeys: Flow<Set<String>> = finished
    override suspend fun save(position: IptvPlaybackPosition) {
        val next = state.value.applying(position)
        state.value = next
        finished.value =
            if (next.none { it.key == position.key }) finished.value + position.key else finished.value - position.key
    }
    override suspend fun remove(key: String) {
        state.value = state.value.filterNot { it.key == key }
        finished.value = finished.value + key
    }
    override suspend fun clearAll() {
        state.value = emptyList()
        finished.value = emptySet()
    }
}

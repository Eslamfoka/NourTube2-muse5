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

/** How many played live channels "CHANNELS HISTORY" remembers. */
private const val HISTORY_CAP = 30

/**
 * Persists the recently-played live channels for the Nova sidebar's CHANNELS HISTORY row (redesign
 * T4). Most recent first, deduped by streamId (replaying moves to front), capped at [HISTORY_CAP].
 * Persistence round-trips through [encodeFavoriteChannels]/[parseXtreamLiveStreams] exactly like
 * [IptvFavoritesStore] — no separate channel codec to keep in sync.
 */
interface IptvHistoryStore {
    /** Recently played channels, most recent FIRST. */
    val channels: Flow<List<IptvChannel>>

    suspend fun record(channel: IptvChannel)
    suspend fun clearAll()
}

/** Pure move-to-front/cap policy shared by both implementations. */
private fun List<IptvChannel>.recording(channel: IptvChannel): List<IptvChannel> =
    (listOf(channel) + filterNot { it.streamId == channel.streamId }).take(HISTORY_CAP)

private val Context.iptvHistoryDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_channel_history")

/** DataStore-backed [IptvHistoryStore]; the channel list is JSON in a single preference key. */
@Singleton
class DataStoreIptvHistoryStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : IptvHistoryStore {
    private val store = context.iptvHistoryDataStore

    override val channels: Flow<List<IptvChannel>> = store.data.map { prefs ->
        // distinctBy: same duplicate-key crash defense as IptvFavoritesStore (Round 8).
        (prefs[KEY_HISTORY]?.let { parseXtreamLiveStreams(it) } ?: emptyList()).distinctBy { it.streamId }
    }

    override suspend fun record(channel: IptvChannel) {
        store.edit { prefs ->
            val current = prefs[KEY_HISTORY]?.let { parseXtreamLiveStreams(it) } ?: emptyList()
            prefs[KEY_HISTORY] = encodeFavoriteChannels(current.recording(channel))
        }
    }

    override suspend fun clearAll() {
        store.edit { it.remove(KEY_HISTORY) }
    }

    private companion object {
        val KEY_HISTORY = stringPreferencesKey("channel_history_json")
    }
}

/** In-memory [IptvHistoryStore] for ViewModel constructor defaults / tests. */
class InMemoryIptvHistoryStore : IptvHistoryStore {
    private val state = MutableStateFlow<List<IptvChannel>>(emptyList())
    override val channels: Flow<List<IptvChannel>> = state
    override suspend fun record(channel: IptvChannel) {
        state.value = state.value.recording(channel)
    }
    override suspend fun clearAll() {
        state.value = emptyList()
    }
}

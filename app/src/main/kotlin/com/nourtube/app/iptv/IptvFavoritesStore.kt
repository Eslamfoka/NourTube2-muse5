package com.nourtube.app.iptv

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Persists the user's favorite live channels (Phase 6 slice). Stores the full lightweight channel
 * (id + name + icon) so the Favorites view renders across categories without re-fetching. Interface
 * so the ViewModel can be unit-tested with a fake.
 */
interface IptvFavoritesStore {
    /** The favorited channels, most-recently-added last. */
    val favorites: Flow<List<IptvChannel>>

    /** Adds [channel] if not already favorited, or removes it (matched by [IptvChannel.streamId]). */
    suspend fun toggle(channel: IptvChannel)

    /**
     * Favorited movie/series ids (Nova redesign T6 — the browse grid's heart toggles). Ids only:
     * unlike live favorites, the full catalogs are always in memory (IptvCatalogRepository), so
     * there's nothing to re-render without a fetch. Defaults keep pre-existing fakes compiling.
     */
    val movieIds: Flow<Set<String>> get() = kotlinx.coroutines.flow.flowOf(emptySet())
    val seriesIds: Flow<Set<String>> get() = kotlinx.coroutines.flow.flowOf(emptySet())
    suspend fun toggleMovie(id: String) {}
    suspend fun toggleSeries(id: String) {}
}

private val Context.iptvFavoritesDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "iptv_favorites")

/** DataStore-backed [IptvFavoritesStore]; the channel list is JSON in a single preference key. */
@Singleton
class DataStoreIptvFavoritesStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dashboardReporter: com.nourtube.app.dashboard.DashboardReporter,
) : IptvFavoritesStore {
    private val store = context.iptvFavoritesDataStore

    override val favorites: Flow<List<IptvChannel>> = store.data.map { prefs ->
        // distinctBy: defensive against older persisted data — a duplicate streamId would crash
        // the browse grid's keyed lazy items (Round 8 crash fix).
        (prefs[KEY_FAVORITES]?.let { parseXtreamLiveStreams(it) } ?: emptyList()).distinctBy { it.streamId }
    }

    override suspend fun toggle(channel: IptvChannel) {
        store.edit { prefs ->
            val current = prefs[KEY_FAVORITES]?.let { parseXtreamLiveStreams(it) } ?: emptyList()
            val isAdding = current.none { it.streamId == channel.streamId }
            // Shared build only, de-duped, anonymous: favouriting a channel is the "subscribed to a
            // channel" signal the owner's dashboard aggregates. A no-op in the owner's build.
            if (isAdding) dashboardReporter.onChannelFavorited(channel.streamId, channel.name)
            val next = if (current.any { it.streamId == channel.streamId }) {
                current.filterNot { it.streamId == channel.streamId }
            } else {
                current + channel
            }
            prefs[KEY_FAVORITES] = encodeFavoriteChannels(next)
        }
    }

    override val movieIds: Flow<Set<String>> = store.data.map { it[KEY_MOVIE_IDS] ?: emptySet() }
    override val seriesIds: Flow<Set<String>> = store.data.map { it[KEY_SERIES_IDS] ?: emptySet() }

    override suspend fun toggleMovie(id: String) {
        store.edit { prefs ->
            val current = prefs[KEY_MOVIE_IDS] ?: emptySet()
            prefs[KEY_MOVIE_IDS] = if (id in current) current - id else current + id
        }
    }

    override suspend fun toggleSeries(id: String) {
        store.edit { prefs ->
            val current = prefs[KEY_SERIES_IDS] ?: emptySet()
            prefs[KEY_SERIES_IDS] = if (id in current) current - id else current + id
        }
    }

    private companion object {
        val KEY_FAVORITES = stringPreferencesKey("favorite_channels_json")
        val KEY_MOVIE_IDS = stringSetPreferencesKey("favorite_movie_ids")
        val KEY_SERIES_IDS = stringSetPreferencesKey("favorite_series_ids")
    }
}

/**
 * In-memory [IptvFavoritesStore] used as [IptvViewModel]'s constructor default, so the ViewModel's
 * existing unit tests need no favorites wiring. Hilt always injects the real
 * [DataStoreIptvFavoritesStore] in production (it supplies every constructor arg, ignoring defaults).
 */
class InMemoryIptvFavoritesStore : IptvFavoritesStore {
    private val state = MutableStateFlow<List<IptvChannel>>(emptyList())
    private val movieState = MutableStateFlow<Set<String>>(emptySet())
    private val seriesState = MutableStateFlow<Set<String>>(emptySet())
    override val favorites: Flow<List<IptvChannel>> = state
    override val movieIds: Flow<Set<String>> = movieState
    override val seriesIds: Flow<Set<String>> = seriesState
    override suspend fun toggle(channel: IptvChannel) {
        state.value = if (state.value.any { it.streamId == channel.streamId }) {
            state.value.filterNot { it.streamId == channel.streamId }
        } else {
            state.value + channel
        }
    }
    override suspend fun toggleMovie(id: String) {
        movieState.value = if (id in movieState.value) movieState.value - id else movieState.value + id
    }
    override suspend fun toggleSeries(id: String) {
        seriesState.value = if (id in seriesState.value) seriesState.value - id else seriesState.value + id
    }
}

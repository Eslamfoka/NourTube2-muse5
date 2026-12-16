package com.nourtube.app.tiktok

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
 * Round 14: every video the user pulls in by pasting a link (TikTok, Facebook, X, any public
 * site) is remembered here, newest first, so the Imported tab can replay them anytime — the
 * paste isn't a one-shot view that vanishes on the next search. Mirrors [TikTokFavoritesStore].
 */
interface TikTokImportedStore {
    val imported: Flow<List<TikTokVideo>>
    suspend fun add(video: TikTokVideo)
    suspend fun remove(id: String)
}

/** Newest-first, deduped by id (a re-import moves to the front), capped. Pure for tests. */
fun mergeImported(current: List<TikTokVideo>, video: TikTokVideo, cap: Int = IMPORTED_CAP): List<TikTokVideo> =
    (listOf(video) + current.filterNot { it.id == video.id }).take(cap)

const val IMPORTED_CAP = 200

private val Context.tiktokImportedDataStore: DataStore<Preferences> by
    preferencesDataStore(name = "tiktok_imported")

@Singleton
class DataStoreTikTokImportedStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : TikTokImportedStore {
    private val store = context.tiktokImportedDataStore

    override val imported: Flow<List<TikTokVideo>> = store.data.map { prefs ->
        prefs[KEY]?.let(::parseTikTokVideos) ?: emptyList()
    }

    override suspend fun add(video: TikTokVideo) {
        store.edit { prefs ->
            val current = prefs[KEY]?.let(::parseTikTokVideos) ?: emptyList()
            prefs[KEY] = encodeTikTokVideos(mergeImported(current, video))
        }
    }

    override suspend fun remove(id: String) {
        store.edit { prefs ->
            val current = prefs[KEY]?.let(::parseTikTokVideos) ?: emptyList()
            prefs[KEY] = encodeTikTokVideos(current.filterNot { it.id == id })
        }
    }

    private companion object {
        val KEY = stringPreferencesKey("tiktok_imported_json")
    }
}

/** In-memory default for ViewModel construction defaults / tests. */
class InMemoryTikTokImportedStore : TikTokImportedStore {
    private val state = MutableStateFlow<List<TikTokVideo>>(emptyList())
    override val imported: Flow<List<TikTokVideo>> = state
    override suspend fun add(video: TikTokVideo) {
        state.value = mergeImported(state.value, video)
    }
    override suspend fun remove(id: String) {
        state.value = state.value.filterNot { it.id == id }
    }
}

package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchedEntry
import com.nourtube.app.library.api.WatchedVideosRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_WATCHED = stringPreferencesKey("watched_json")

@Serializable
internal data class StoredWatchedEntry(val video: StoredVideo, val watchedAtMillis: Long)

internal fun StoredWatchedEntry.toWatchedEntry(): WatchedEntry = WatchedEntry(video.toVideo(), watchedAtMillis)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeWatched(raw: String?): List<StoredWatchedEntry> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredWatchedEntry>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class WatchedVideosRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : WatchedVideosRepository {

    override val watched: Flow<List<WatchedEntry>> = dataStore.data.map { prefs ->
        decodeWatched(prefs[KEY_WATCHED]).map { it.toWatchedEntry() }
    }

    /**
     * Decodes to ids only. The subscriptions feed collects this on every emission to filter watched
     * videos out, and rebuilding a full [Video] for each of up to 2000 entries just to read its id
     * would be paid on every feed render.
     */
    override val watchedIds: Flow<Set<String>> = dataStore.data.map { prefs ->
        decodeWatched(prefs[KEY_WATCHED]).mapTo(mutableSetOf()) { it.video.id }
    }

    override suspend fun markWatched(video: Video, watchedAtMillis: Long) {
        dataStore.edit { prefs ->
            val withoutExisting = decodeWatched(prefs[KEY_WATCHED]).filterNot { it.video.id == video.id }
            val updated = listOf(StoredWatchedEntry(StoredVideo.fromVideo(video), watchedAtMillis)) + withoutExisting
            // Not trimmed here: trimming belongs to the weekly maintenance cycle, which reports what
            // it removed. Dropping an entry inside an ordinary write would be exactly the silent
            // deletion this feature promises not to do.
            prefs[KEY_WATCHED] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun unmarkWatched(videoId: String) {
        dataStore.edit { prefs ->
            val updated = decodeWatched(prefs[KEY_WATCHED]).filterNot { it.video.id == videoId }
            prefs[KEY_WATCHED] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun prune(limit: Int): Int {
        var removed = 0
        dataStore.edit { prefs ->
            val result = pruneWatched(decodeWatched(prefs[KEY_WATCHED]), limit)
            removed = result.removedCount
            if (removed > 0) prefs[KEY_WATCHED] = libraryJson.encodeToString(result.kept)
        }
        return removed
    }
}

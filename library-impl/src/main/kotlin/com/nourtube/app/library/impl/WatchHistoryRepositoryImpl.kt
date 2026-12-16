package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HistoryEntry
import com.nourtube.app.library.api.WatchHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal const val HISTORY_LIMIT = 500

internal val KEY_HISTORY = stringPreferencesKey("history_json")

@Serializable
internal data class StoredHistoryEntry(val video: StoredVideo, val watchedAtMillis: Long)

internal fun StoredHistoryEntry.toHistoryEntry(): HistoryEntry = HistoryEntry(video.toVideo(), watchedAtMillis)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeHistory(raw: String?): List<StoredHistoryEntry> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredHistoryEntry>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class WatchHistoryRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : WatchHistoryRepository {

    override val history: Flow<List<HistoryEntry>> = dataStore.data.map { prefs ->
        decodeHistory(prefs[KEY_HISTORY]).map { it.toHistoryEntry() }
    }

    override suspend fun record(video: Video, watchedAtMillis: Long) {
        dataStore.edit { prefs ->
            // Re-watching an already-recorded video moves it to the front instead of duplicating it.
            val withoutExisting = decodeHistory(prefs[KEY_HISTORY]).filterNot { it.video.id == video.id }
            val updated = (listOf(StoredHistoryEntry(StoredVideo.fromVideo(video), watchedAtMillis)) + withoutExisting)
                .take(HISTORY_LIMIT)
            prefs[KEY_HISTORY] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun clear() {
        dataStore.edit { prefs -> prefs[KEY_HISTORY] = libraryJson.encodeToString(emptyList<StoredHistoryEntry>()) }
    }
}

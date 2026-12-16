package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.SearchHistoryRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal const val SEARCH_HISTORY_LIMIT = 20

internal val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history_json")

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeSearchHistory(raw: String?): List<String> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<String>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class SearchHistoryRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : SearchHistoryRepository {

    override val history: Flow<List<String>> = dataStore.data.map { prefs ->
        decodeSearchHistory(prefs[KEY_SEARCH_HISTORY])
    }

    override suspend fun record(query: String) {
        dataStore.edit { prefs ->
            // Re-searching an already-recorded query moves it to the front instead of duplicating it.
            val withoutExisting = decodeSearchHistory(prefs[KEY_SEARCH_HISTORY]).filterNot { it == query }
            val updated = (listOf(query) + withoutExisting).take(SEARCH_HISTORY_LIMIT)
            prefs[KEY_SEARCH_HISTORY] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun clear() {
        dataStore.edit { prefs -> prefs[KEY_SEARCH_HISTORY] = libraryJson.encodeToString(emptyList<String>()) }
    }
}

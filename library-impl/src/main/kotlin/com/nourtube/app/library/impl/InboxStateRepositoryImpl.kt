package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import com.nourtube.app.library.api.InboxStateRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_LAST_OPENED = longPreferencesKey("inbox_last_opened_millis")

@Singleton
class InboxStateRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : InboxStateRepository {

    override val lastOpenedMillis: Flow<Long> = dataStore.data.map { prefs -> prefs[KEY_LAST_OPENED] ?: 0L }

    override suspend fun markOpened(nowMillis: Long) {
        dataStore.edit { prefs -> prefs[KEY_LAST_OPENED] = nowMillis }
    }
}

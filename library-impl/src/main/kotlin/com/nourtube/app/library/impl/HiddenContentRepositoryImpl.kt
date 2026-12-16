package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.library.api.HiddenContentRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_HIDDEN_VIDEOS = stringPreferencesKey("hidden_video_ids_json")
internal val KEY_HIDDEN_CHANNELS = stringPreferencesKey("hidden_channel_ids_json")

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty set instead. */
internal fun decodeIdSet(raw: String?): Set<String> {
    if (raw == null) return emptySet()
    return try {
        libraryJson.decodeFromString<List<String>>(raw).toSet()
    } catch (e: Exception) {
        emptySet()
    }
}

internal fun encodeIdSet(ids: Set<String>): String = libraryJson.encodeToString(ids.toList())

@Singleton
class HiddenContentRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : HiddenContentRepository {

    override val hiddenVideoIds: Flow<Set<String>> =
        dataStore.data.map { prefs -> decodeIdSet(prefs[KEY_HIDDEN_VIDEOS]) }

    override val hiddenChannelIds: Flow<Set<String>> =
        dataStore.data.map { prefs -> decodeIdSet(prefs[KEY_HIDDEN_CHANNELS]) }

    override suspend fun hideVideo(videoId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_HIDDEN_VIDEOS] = encodeIdSet(decodeIdSet(prefs[KEY_HIDDEN_VIDEOS]) + videoId)
        }
    }

    override suspend fun hideChannel(channelId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_HIDDEN_CHANNELS] = encodeIdSet(decodeIdSet(prefs[KEY_HIDDEN_CHANNELS]) + channelId)
        }
    }
}

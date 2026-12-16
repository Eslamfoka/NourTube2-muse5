package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchLaterRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_WATCH_LATER = stringPreferencesKey("watch_later_json")

@Singleton
class WatchLaterRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : WatchLaterRepository {

    override val videos: Flow<List<Video>> = videoListFlow(dataStore, KEY_WATCH_LATER)

    override suspend fun add(video: Video) = addVideoIdempotent(dataStore, KEY_WATCH_LATER, video)

    override suspend fun remove(videoId: String) = removeVideoFromList(dataStore, KEY_WATCH_LATER, videoId)

    override fun contains(videoId: String): Flow<Boolean> = videoListContains(dataStore, KEY_WATCH_LATER, videoId)
}

package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.LikedVideosRepository
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_LIKED_VIDEOS = stringPreferencesKey("liked_videos_json")

@Singleton
class LikedVideosRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : LikedVideosRepository {

    override val videos: Flow<List<Video>> = videoListFlow(dataStore, KEY_LIKED_VIDEOS)

    override suspend fun add(video: Video) = addVideoIdempotent(dataStore, KEY_LIKED_VIDEOS, video)

    override suspend fun remove(videoId: String) = removeVideoFromList(dataStore, KEY_LIKED_VIDEOS, videoId)

    override fun contains(videoId: String): Flow<Boolean> = videoListContains(dataStore, KEY_LIKED_VIDEOS, videoId)
}

package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Shared JSON codec for every `:library-impl` store. Tolerant of unknown keys for forward-compat. */
internal val libraryJson: Json = Json { ignoreUnknownKeys = true }

/**
 * Mirrors every field of [Video]. `Video` itself cannot be `@Serializable` because the
 * kotlinx-serialization compiler plugin is only applied in this module, not in `:core-model`.
 */
@Serializable
internal data class StoredVideo(
    val id: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Int,
    val channelId: String? = null,
    val channelAvatarUrl: String? = null,
    val viewCount: Long? = null,
    val uploadedText: String? = null,
    val uploadedAtMillis: Long? = null,
) {
    companion object
}

internal fun StoredVideo.toVideo(): Video = Video(
    id = id,
    title = title,
    channelName = channelName,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    channelId = channelId,
    channelAvatarUrl = channelAvatarUrl,
    viewCount = viewCount,
    uploadedText = uploadedText,
    uploadedAtMillis = uploadedAtMillis,
)

internal fun StoredVideo.Companion.fromVideo(video: Video): StoredVideo = StoredVideo(
    id = video.id,
    title = video.title,
    channelName = video.channelName,
    thumbnailUrl = video.thumbnailUrl,
    durationSeconds = video.durationSeconds,
    channelId = video.channelId,
    channelAvatarUrl = video.channelAvatarUrl,
    viewCount = video.viewCount,
    uploadedText = video.uploadedText,
    uploadedAtMillis = video.uploadedAtMillis,
)

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodeVideoList(raw: String?): List<StoredVideo> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredVideo>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

internal fun encodeVideoList(videos: List<StoredVideo>): String = libraryJson.encodeToString(videos)

/** Shared read/write plumbing for the two plain [com.nourtube.app.library.api.VideoListRepository]s. */
internal fun videoListFlow(dataStore: DataStore<Preferences>, key: Preferences.Key<String>): Flow<List<Video>> =
    dataStore.data.map { prefs -> decodeVideoList(prefs[key]).map { it.toVideo() } }

internal suspend fun addVideoIdempotent(
    dataStore: DataStore<Preferences>,
    key: Preferences.Key<String>,
    video: Video,
) {
    dataStore.edit { prefs ->
        val current = decodeVideoList(prefs[key])
        if (current.none { it.id == video.id }) {
            prefs[key] = encodeVideoList(listOf(StoredVideo.fromVideo(video)) + current)
        }
    }
}

internal suspend fun removeVideoFromList(
    dataStore: DataStore<Preferences>,
    key: Preferences.Key<String>,
    videoId: String,
) {
    dataStore.edit { prefs ->
        val current = decodeVideoList(prefs[key])
        prefs[key] = encodeVideoList(current.filterNot { it.id == videoId })
    }
}

internal fun videoListContains(
    dataStore: DataStore<Preferences>,
    key: Preferences.Key<String>,
    videoId: String,
): Flow<Boolean> = dataStore.data.map { prefs -> decodeVideoList(prefs[key]).any { it.id == videoId } }

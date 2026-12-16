package com.nourtube.app.library.impl

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

internal val KEY_PLAYLISTS = stringPreferencesKey("playlists_json")

@Serializable
internal data class StoredPlaylist(val id: String, val name: String, val videos: List<StoredVideo>)

internal fun StoredPlaylist.toPlaylist(): Playlist = Playlist(id, name, videos.map { it.toVideo() })

/** Corrupt/unparseable JSON must never crash the app -- it decodes to an empty list instead. */
internal fun decodePlaylists(raw: String?): List<StoredPlaylist> {
    if (raw == null) return emptyList()
    return try {
        libraryJson.decodeFromString<List<StoredPlaylist>>(raw)
    } catch (e: Exception) {
        emptyList()
    }
}

@Singleton
class PlaylistsRepositoryImpl @Inject constructor(
    @LibraryDataStore private val dataStore: DataStore<Preferences>,
) : PlaylistsRepository {

    override val playlists: Flow<List<Playlist>> = dataStore.data.map { prefs ->
        decodePlaylists(prefs[KEY_PLAYLISTS]).map { it.toPlaylist() }
    }

    override suspend fun create(name: String): String {
        val id = UUID.randomUUID().toString()
        dataStore.edit { prefs ->
            val updated = decodePlaylists(prefs[KEY_PLAYLISTS]) + StoredPlaylist(id, name, emptyList())
            prefs[KEY_PLAYLISTS] = libraryJson.encodeToString(updated)
        }
        return id
    }

    override suspend fun rename(id: String, name: String) {
        dataStore.edit { prefs ->
            val updated = decodePlaylists(prefs[KEY_PLAYLISTS]).map {
                if (it.id == id) it.copy(name = name) else it
            }
            prefs[KEY_PLAYLISTS] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun delete(id: String) {
        dataStore.edit { prefs ->
            val updated = decodePlaylists(prefs[KEY_PLAYLISTS]).filterNot { it.id == id }
            prefs[KEY_PLAYLISTS] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun addVideo(playlistId: String, video: Video) {
        dataStore.edit { prefs ->
            val updated = decodePlaylists(prefs[KEY_PLAYLISTS]).map { playlist ->
                if (playlist.id == playlistId && playlist.videos.none { it.id == video.id }) {
                    playlist.copy(videos = listOf(StoredVideo.fromVideo(video)) + playlist.videos)
                } else {
                    playlist
                }
            }
            prefs[KEY_PLAYLISTS] = libraryJson.encodeToString(updated)
        }
    }

    override suspend fun removeVideo(playlistId: String, videoId: String) {
        dataStore.edit { prefs ->
            val updated = decodePlaylists(prefs[KEY_PLAYLISTS]).map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(videos = playlist.videos.filterNot { it.id == videoId })
                } else {
                    playlist
                }
            }
            prefs[KEY_PLAYLISTS] = libraryJson.encodeToString(updated)
        }
    }
}

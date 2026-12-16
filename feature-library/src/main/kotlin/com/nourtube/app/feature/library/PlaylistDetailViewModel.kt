package com.nourtube.app.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val NAV_ARG_PLAYLIST_ID = "playlistId"

/**
 * Playlist detail screen's view model. `playlistId` arrives as the `playlist/{playlistId}` nav
 * argument -- a plain UUID string (per [PlaylistsRepository.create]'s contract), unlike
 * `ChannelViewModel`'s channelId it needs no URL-encode/decode round trip since a UUID never
 * contains characters a nav route segment can't carry.
 *
 * [PlaylistsRepository] has no single "get playlist by id" accessor, only the full [playlists]
 * list, so [playlist] is derived by finding this id within it on every emission -- naturally
 * becoming `null` after [delete] removes it (the screen navigates back itself rather than relying
 * on this to drive that).
 */
@HiltViewModel
class PlaylistDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playlistsRepository: PlaylistsRepository,
) : ViewModel() {

    private val playlistId: String = checkNotNull(savedStateHandle.get<String>(NAV_ARG_PLAYLIST_ID)) {
        "PlaylistDetailViewModel requires a '$NAV_ARG_PLAYLIST_ID' navigation argument"
    }

    private val _playlist = MutableStateFlow<Playlist?>(null)
    val playlist: StateFlow<Playlist?> = _playlist.asStateFlow()

    init {
        viewModelScope.launch {
            playlistsRepository.playlists.collect { playlists ->
                _playlist.value = playlists.find { it.id == playlistId }
            }
        }
    }

    fun rename(name: String) {
        viewModelScope.launch { playlistsRepository.rename(playlistId, name) }
    }

    fun delete() {
        // PlaylistDetailScreen's delete-confirm dialog calls this and then immediately calls
        // onBack(), which pops the nav back stack entry and cancels this viewModelScope. Without
        // NonCancellable, that cancellation can land mid-write and leave the DataStore delete
        // half-applied (the playlist would survive). NonCancellable lets the write finish even
        // though the scope that started it is already being torn down.
        viewModelScope.launch { withContext(NonCancellable) { playlistsRepository.delete(playlistId) } }
    }

    fun removeVideo(videoId: String) {
        viewModelScope.launch { playlistsRepository.removeVideo(playlistId, videoId) }
    }
}

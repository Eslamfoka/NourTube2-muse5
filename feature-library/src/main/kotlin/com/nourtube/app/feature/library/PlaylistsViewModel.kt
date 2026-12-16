package com.nourtube.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Playlists screen's view model: the full playlist list, plus the "New playlist" dialog's create action. */
@HiltViewModel
class PlaylistsViewModel @Inject constructor(
    private val playlistsRepository: PlaylistsRepository,
) : ViewModel() {

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    init {
        viewModelScope.launch {
            playlistsRepository.playlists.collect { playlists -> _playlists.value = playlists }
        }
    }

    fun createPlaylist(name: String) {
        viewModelScope.launch { playlistsRepository.create(name) }
    }
}

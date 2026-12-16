package com.nourtube.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Cap on the Library tab's "Recent Videos" row -- [WatchHistoryRepository.history] is already newest-first. */
private const val MAX_RECENT_VIDEOS = 10

/**
 * Library tab's view model: the "Recent Videos" row (the [MAX_RECENT_VIDEOS] newest history
 * entries, mapped down to their [Video]), the liked-videos count (feeds the "Liked Videos" row's
 * "N Videos" subtitle), and the full playlist list (feeds both the inline playlist rows and the
 * "New playlist" dialog's [createPlaylist] action).
 *
 * Each source is collected independently into its own [MutableStateFlow] -- mirroring
 * [com.nourtube.app.feature.browse.SubscriptionsViewModel]'s style -- rather than combined into one
 * state object, since the three sections render and update independently of each other.
 */
@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val watchHistoryRepository: WatchHistoryRepository,
    private val likedVideosRepository: LikedVideosRepository,
    private val playlistsRepository: PlaylistsRepository,
) : ViewModel() {

    private val _recentVideos = MutableStateFlow<List<Video>>(emptyList())
    val recentVideos: StateFlow<List<Video>> = _recentVideos.asStateFlow()

    private val _likedCount = MutableStateFlow(0)
    val likedCount: StateFlow<Int> = _likedCount.asStateFlow()

    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()

    init {
        viewModelScope.launch {
            watchHistoryRepository.history.collect { entries ->
                _recentVideos.value = entries.take(MAX_RECENT_VIDEOS).map { it.video }
            }
        }
        viewModelScope.launch {
            likedVideosRepository.videos.collect { videos ->
                _likedCount.value = videos.size
            }
        }
        viewModelScope.launch {
            playlistsRepository.playlists.collect { playlists ->
                _playlists.value = playlists
            }
        }
    }

    /** Creates a new empty playlist named [name]; the "New playlist" dialog's confirm action. */
    fun createPlaylist(name: String) {
        viewModelScope.launch { playlistsRepository.create(name) }
    }
}

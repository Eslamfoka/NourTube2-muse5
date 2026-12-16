package com.nourtube.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchedMaintenanceNotice
import com.nourtube.app.library.api.WatchedVideosRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Library ▸ Watched (v1.11.8): everything the user has meaningfully watched, newest first, from
 * every source -- YouTube, shared links, local media and IPTV movies/episodes.
 *
 * This is where a video *goes* when it leaves the 48-hour subscriptions feed. That is the whole
 * reason the screen exists: the feed shows only unwatched videos, so without somewhere to land, a
 * watched video would look deleted.
 *
 * Per-item removal is "Mark as unwatched", not "delete" -- it returns the video to the feed. The
 * distinction matters: the owner was promised watched videos are never silently discarded.
 */
@HiltViewModel
class WatchedViewModel @Inject constructor(
    private val watchedVideosRepository: WatchedVideosRepository,
    private val maintenanceNotice: WatchedMaintenanceNotice,
) : ViewModel() {

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    private val _notice = MutableStateFlow<String?>(null)

    /** The weekly cycle's trimming report, or null when it removed nothing. */
    val notice: StateFlow<String?> = _notice.asStateFlow()

    init {
        viewModelScope.launch {
            watchedVideosRepository.watched.collect { entries ->
                _videos.value = entries.map { it.video }
            }
        }
        viewModelScope.launch {
            maintenanceNotice.notice.collect { _notice.value = it }
        }
    }

    /** Clears the trimming report once the user has read it. */
    fun dismissNotice() {
        viewModelScope.launch { maintenanceNotice.dismiss() }
    }

    /** Returns [videoId] to the unwatched subscriptions feed. */
    fun markUnwatched(videoId: String) {
        viewModelScope.launch { watchedVideosRepository.unmarkWatched(videoId) }
    }
}

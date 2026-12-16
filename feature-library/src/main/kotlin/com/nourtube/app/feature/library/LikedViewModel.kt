package com.nourtube.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.LikedVideosRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Liked Videos screen's view model: a thin passthrough over [LikedVideosRepository]. */
@HiltViewModel
class LikedViewModel @Inject constructor(
    private val repository: LikedVideosRepository,
) : ViewModel() {

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    init {
        viewModelScope.launch {
            repository.videos.collect { videos -> _videos.value = videos }
        }
    }

    fun remove(videoId: String) {
        viewModelScope.launch { repository.remove(videoId) }
    }
}

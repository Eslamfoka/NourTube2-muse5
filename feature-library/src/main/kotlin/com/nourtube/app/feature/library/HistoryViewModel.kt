package com.nourtube.app.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * History screen's view model: [WatchHistoryRepository.history] mapped down to its videos
 * (already newest-first, per the repository's contract).
 *
 * Unlike Watch Later/Liked, there is no per-item removal here -- [WatchHistoryRepository] only
 * exposes [WatchHistoryRepository.clear] (wipe everything), not a per-video remove. [HistoryScreen]
 * surfaces that as a "Clear history" action in its top row (behind a confirmation dialog) rather
 * than a trailing remove icon per row.
 */
@HiltViewModel
class HistoryViewModel @Inject constructor(
    private val watchHistoryRepository: WatchHistoryRepository,
) : ViewModel() {

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    init {
        viewModelScope.launch {
            watchHistoryRepository.history.collect { entries ->
                _videos.value = entries.map { it.video }
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch { watchHistoryRepository.clear() }
    }
}

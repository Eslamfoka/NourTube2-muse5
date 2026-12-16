package com.nourtube.app.feature.downloads

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class DownloadsViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val downloadManager: DownloadManager,
    featureGate: FeatureGate,
) : ViewModel() {

    val downloadsUnlocked: StateFlow<Boolean> = featureGate.observeUnlocked(Feature.DOWNLOADS)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), featureGate.isUnlocked(Feature.DOWNLOADS))

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    /** Keyed by [downloadStatusKey], so a video's "download video" and "download audio" jobs are tracked independently. */
    private val _downloadStatusByKey = MutableStateFlow<Map<String, DownloadStatus>>(emptyMap())
    val downloadStatusByKey: StateFlow<Map<String, DownloadStatus>> = _downloadStatusByKey.asStateFlow()

    init {
        viewModelScope.launch {
            when (val result = contentSource.fetchHome()) {
                is AppResult.Success -> _videos.value = result.value
                is AppResult.Failure -> _videos.value = emptyList()
            }
        }
    }

    fun downloadVideo(videoId: String, videoTitle: String) {
        startDownload(videoId, videoTitle, audioOnly = false)
    }

    fun downloadAudio(videoId: String, videoTitle: String) {
        startDownload(videoId, videoTitle, audioOnly = true)
    }

    private fun startDownload(videoId: String, videoTitle: String, audioOnly: Boolean) {
        val key = downloadStatusKey(videoId, audioOnly)
        _downloadStatusByKey.value = _downloadStatusByKey.value + (key to DownloadStatus.Queued)

        val workId = downloadManager.enqueueDownload(videoId, videoTitle, audioOnly)
        viewModelScope.launch {
            downloadManager.observeDownload(workId).collect { status ->
                _downloadStatusByKey.value = _downloadStatusByKey.value + (key to status)
            }
        }
    }
}

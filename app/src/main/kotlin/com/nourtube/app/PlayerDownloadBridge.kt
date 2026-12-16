package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.downloads.DownloadManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * How long [PlayerDownloadBridge.isDownloadingFullVideo] stays `true` after an enqueue, purely to
 * absorb a burst of rapid repeat taps on the "Download full video" button. [DownloadManager
 * .enqueueDownload] itself is synchronous, so there's no real in-flight duration to key off of —
 * this is a debounce window, not a progress indicator for the download itself.
 */
private const val ENQUEUE_DEBOUNCE_MS = 1_000L

/**
 * Bridges the Player screen's "download full video" action to `:feature-downloads`'
 * [DownloadManager], without giving `:player` a dependency on `:feature-downloads` (the two
 * modules are deliberately isolated from each other). This ViewModel lives in `:app` — the
 * composition root, which already depends on both modules — so [PlayerScreen]'s
 * `onDownloadFullVideo` callback can be wired to a real download enqueue call in `NourTubeApp.kt`
 * while [com.nourtube.app.player.PlayerViewModel] itself stays ignorant of how the download
 * actually happens.
 *
 * Fire-and-forget by design: the enqueued job runs for real via WorkManager and completes
 * independent of this ViewModel's lifecycle, but its progress is intentionally not surfaced back
 * here or into the Downloads tab. The Downloads tab's own `DownloadsViewModel` only tracks jobs it
 * personally enqueued (keyed by its in-memory `downloadStatusKey` map), so a job started from the
 * Player screen won't show a live progress row there this session — see the feature report for why
 * that's an accepted, deliberate limitation rather than an oversight.
 */
@HiltViewModel
class PlayerDownloadBridge @Inject constructor(
    private val downloadManager: DownloadManager,
    private val externalVideos: com.nourtube.app.extractor.impl.ExternalVideoRegistry,
) : ViewModel() {

    /**
     * What the quality sheet should download for the video in the player. A YouTube id becomes
     * its watch URL, so every quality is offered (NewPipe reads them, yt-dlp downloads and merges).
     * A pasted/shared video (external id) has one resolved media URL, which is downloaded as it is.
     * Null when an external id is no longer known.
     */
    fun qualityRequestFor(videoId: String): com.nourtube.app.feature.downloads.ytdlp.QualityRequest? {
        if (!com.nourtube.app.extractor.impl.ExternalVideoRegistry.isExternalId(videoId)) {
            return com.nourtube.app.feature.downloads.ytdlp.QualityRequest(
                pageUrl = "https://www.youtube.com/watch?v=$videoId",
                title = videoId,
            )
        }
        val external = externalVideos.resolve(videoId) ?: return null
        return com.nourtube.app.feature.downloads.ytdlp.QualityRequest(
            pageUrl = external.url,
            title = external.title,
            directUrl = external.url,
            startIfSingle = true,
        )
    }

    private val _isDownloadingFullVideo = MutableStateFlow(false)

    /**
     * Whether a "download full video" enqueue is in flight — drives the disabled/loading state of
     * [com.nourtube.app.player.PlayerScreen]'s "Download full video" button, mirroring how
     * `PlayerViewModel.isExportingClip` guards the sibling "Download segment" button, so repeated
     * taps can't enqueue more than one WorkManager job per tap burst.
     */
    val isDownloadingFullVideo: StateFlow<Boolean> = _isDownloadingFullVideo.asStateFlow()

    /** Download the default (best available) muxed quality. */
    fun downloadFullVideo(videoId: String, videoTitle: String) =
        enqueue(videoId, videoTitle, audioOnly = false, streamUrl = null)

    /** Download a specific chosen quality variant by its [streamUrl] (N6). */
    fun downloadVideoQuality(videoId: String, videoTitle: String, streamUrl: String) =
        enqueue(videoId, videoTitle, audioOnly = false, streamUrl = streamUrl)

    /** Download just the audio track (N6). */
    fun downloadAudio(videoId: String, videoTitle: String) =
        enqueue(videoId, videoTitle, audioOnly = true, streamUrl = null)

    private fun enqueue(videoId: String, videoTitle: String, audioOnly: Boolean, streamUrl: String?) {
        if (_isDownloadingFullVideo.value) return

        _isDownloadingFullVideo.value = true
        try {
            downloadManager.enqueueDownload(videoId, videoTitle, audioOnly, streamUrl)
        } finally {
            viewModelScope.launch {
                delay(ENQUEUE_DEBOUNCE_MS)
                _isDownloadingFullVideo.value = false
            }
        }
    }
}

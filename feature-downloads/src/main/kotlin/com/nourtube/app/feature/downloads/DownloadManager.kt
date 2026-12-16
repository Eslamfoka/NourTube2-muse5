package com.nourtube.app.feature.downloads

import kotlinx.coroutines.flow.Flow
import java.util.UUID

/** Current state of an enqueued download, as observed from [DownloadManager.observeDownload]. */
sealed class DownloadStatus {
    data object Queued : DownloadStatus()

    /** [fractionComplete] is `null` when the connection never reported a usable content length. */
    data class Running(val fractionComplete: Float?) : DownloadStatus()

    data object Succeeded : DownloadStatus()

    /** [reasonRes] is a translated "why", when the worker reported one (link downloads do). */
    data class Failed(val cancelled: Boolean = false, @androidx.annotation.StringRes val reasonRes: Int? = null) : DownloadStatus()
}

/**
 * UI-facing abstraction over WorkManager download jobs.
 *
 * The ViewModel and Composable layer talk only to this interface — never to `WorkManager`/
 * `WorkInfo` directly — mirroring the `PlayerConnection` abstraction in `:player`, so downloads
 * keep running independent of this connection's lifecycle and tests can substitute a fake.
 */
interface DownloadManager {

    /**
     * Enqueues a download of [videoId] (using [videoTitle] for the saved filename) and returns the
     * WorkManager job id. [audioOnly] downloads just the audio track. [streamUrl], when non-null,
     * downloads that exact URL (a specific quality variant chosen in the UI) instead of re-resolving
     * the default -- see [DownloadWorker].
     */
    fun enqueueDownload(videoId: String, videoTitle: String, audioOnly: Boolean, streamUrl: String? = null): UUID

    /** Observes the status of the job previously returned by [enqueueDownload]. */
    fun observeDownload(workId: UUID): Flow<DownloadStatus>
}

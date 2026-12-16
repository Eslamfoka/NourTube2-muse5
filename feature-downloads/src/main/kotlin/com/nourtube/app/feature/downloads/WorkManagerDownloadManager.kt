package com.nourtube.app.feature.downloads

import android.content.Context
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** Real [DownloadManager] backed by [androidx.work.WorkManager], enqueueing [DownloadWorker] jobs. */
@Singleton
class WorkManagerDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
    private val links: com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloads,
) : DownloadManager {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueueDownload(videoId: String, videoTitle: String, audioOnly: Boolean, streamUrl: String?): UUID {
        // A YouTube video (Downloads screen, video options "Download"): the link-download engine,
        // best quality (or MP3 for audio), with pause/resume and the Download Manager's controls.
        // Pasted/shared videos ("ext_" ids) and a specific chosen stream URL keep the original path,
        // which resolves them through StreamResolver.
        if (streamUrl == null && !videoId.startsWith(EXTERNAL_ID_PREFIX)) {
            return links.enqueueDirect(
                url = "https://www.youtube.com/watch?v=$videoId",
                title = videoTitle,
                userAgent = null,
                kind = if (audioOnly) DownloadKind.AUDIO else DownloadKind.VIDEO,
                audioOnly = audioOnly,
            )
        }
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(
                workDataOf(
                    KEY_VIDEO_ID to videoId,
                    KEY_VIDEO_TITLE to videoTitle,
                    KEY_AUDIO_ONLY to audioOnly,
                    KEY_STREAM_URL to streamUrl,
                ),
            )
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build(),
            )
            .build()
        workManager.enqueue(request)
        // Round 21: remember it for the Download Manager screen.
        registry.record(request.id, videoTitle, if (audioOnly) DownloadKind.AUDIO else DownloadKind.VIDEO)
        return request.id
    }

    override fun observeDownload(workId: UUID): Flow<DownloadStatus> =
        workManager.getWorkInfoByIdFlow(workId).map { it.toDownloadStatus() }
}

private fun WorkInfo?.toDownloadStatus(): DownloadStatus {
    val info = this ?: return DownloadStatus.Queued
    return when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.Queued
        WorkInfo.State.RUNNING -> DownloadStatus.Running(fractionComplete = info.progressFraction())
        WorkInfo.State.SUCCEEDED -> DownloadStatus.Succeeded
        WorkInfo.State.CANCELLED -> DownloadStatus.Failed(cancelled = true)
        WorkInfo.State.FAILED -> DownloadStatus.Failed(cancelled = false)
    }
}

private fun WorkInfo.progressFraction(): Float? {
    val totalBytes = progress.getLong(KEY_TOTAL_BYTES, -1L)
    val bytesDownloaded = progress.getLong(KEY_BYTES_DOWNLOADED, -1L)
    if (totalBytes <= 0 || bytesDownloaded < 0) return null
    return (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

/** Must match ExternalVideoRegistry.ID_PREFIX in :extractor-impl (this module cannot depend on it). */
private const val EXTERNAL_ID_PREFIX = "ext_"

package com.nourtube.app.iptv

import android.content.Context
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.DownloadKind
import com.nourtube.app.feature.downloads.DownloadRegistry
import com.nourtube.app.feature.downloads.DownloadStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * UI-facing abstraction over the [IptvDownloadWorker] WorkManager job -- mirrors
 * [com.nourtube.app.feature.downloads.DownloadManager]'s shape exactly (down to reusing its
 * [DownloadStatus] sealed class) but scoped to a plain playable URL + title rather than a
 * videoId+StreamResolver, since IPTV movies/episodes are already directly playable URLs
 * ([IptvSource.movieUrl]/[IptvSource.episodeUrl]) with no separate resolve step.
 */
interface IptvDownloadManager {
    /** Enqueues a download of the HLS stream at [url] (saved using [title] for the filename); returns the WorkManager job id. */
    fun enqueueDownload(url: String, title: String): UUID

    /**
     * Part download (redesign T12): like [enqueueDownload] but limited to the segments overlapping
     * `[startMs, endMs]` (endMs <= 0 = to the end). The default delegates to the full download and
     * IGNORES the range — only there so test fakes need no update; the production WorkManager impl
     * overrides it properly.
     */
    fun enqueueDownload(url: String, title: String, startMs: Long, endMs: Long): UUID =
        enqueueDownload(url, title)

    /**
     * Direct-file download (Round 9 browser download): copies a plain video URL (mp4/webm from a
     * web page) byte-for-byte rather than treating it as HLS. Default delegates to [enqueueDownload]
     * so test fakes need no update; the production impl passes the direct-file flag to the worker.
     */
    fun enqueueDirectDownload(url: String, title: String): UUID = enqueueDownload(url, title)

    /** Observes the status of the job previously returned by [enqueueDownload]. */
    fun observeDownload(workId: UUID): Flow<DownloadStatus>

    // Round 32: pause / resume / cancel for whole-file downloads (the Download Manager's link-download
    // jobs). The defaults are no-ops so test fakes need no update.

    /** The Download Manager job key behind [workId], or null for a download that has no resumable job. */
    fun jobKeyForWork(workId: UUID): String? = null

    /** The job key of an existing, still-listed download with exactly this [title], if any. */
    fun jobKeyForTitle(title: String): String? = null

    /** Live state of a job; emits null once the job is gone (cancelled or removed from the manager). */
    fun observeJob(key: String): Flow<IptvJobState?> = flowOf(null)

    fun pauseJob(key: String) {}
    fun resumeJob(key: String) {}
    fun cancelJob(key: String) {}

    /** Stops a download that has no resumable job (a part download on the old worker). */
    fun cancelWork(workId: UUID) {}
}

/** [status] of a Download Manager job plus whether the user paused it. */
data class IptvJobState(val status: DownloadStatus, val paused: Boolean)

@Singleton
class WorkManagerIptvDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
    private val links: com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloads,
    private val jobStore: com.nourtube.app.feature.downloads.ytdlp.LinkJobStore,
) : IptvDownloadManager {

    private val workManager: WorkManager
        get() = WorkManager.getInstance(context)

    override fun enqueueDownload(url: String, title: String): UUID =
        enqueueDownload(url, title, startMs = 0, endMs = 0)

    override fun enqueueDownload(url: String, title: String, startMs: Long, endMs: Long): UUID {
        // Whole movies/episodes go through the link-download engine (yt-dlp): pause/resume, speed
        // limit, Wi-Fi only, the Download Manager's controls. Xtream portals only serve their
        // player's User-Agent. A part download (a time range) stays on IptvDownloadWorker, which
        // knows how to pick the HLS segments in that window.
        // Local files (the sample catalogue's bundled video) have no URL the link engine could
        // fetch — yt-dlp can only fail them ("Failed - Something went wrong" in sample mode).
        // They go to IptvDownloadWorker's local-copy branch instead. Real portal URLs are http(s).
        val isLocalFile = !url.startsWith("http://") && !url.startsWith("https://")
        if (startMs <= 0L && endMs <= 0L && !isLocalFile) {
            return links.enqueueDirect(url, title, userAgent = IPTV_USER_AGENT, kind = DownloadKind.STREAM)
        }
        val requestBuilder = OneTimeWorkRequestBuilder<IptvDownloadWorker>()
            .setInputData(
                workDataOf(
                    KEY_IPTV_DOWNLOAD_URL to url,
                    KEY_IPTV_DOWNLOAD_TITLE to title,
                    KEY_IPTV_RANGE_START_MS to startMs,
                    KEY_IPTV_RANGE_END_MS to endMs,
                ),
            )
        if (!isLocalFile) {
            // A local copy needs no network; demanding one would only stall it without a link.
            requestBuilder.setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        }
        val request = requestBuilder.build()
        workManager.enqueue(request)
        // Round 21: an HLS/movie/episode stream download — remember it for the Download Manager.
        registry.record(request.id, title, DownloadKind.STREAM)
        return request.id
    }

    // A direct file (TikTok / resolver / browser): also the link-download engine, so it can pause.
    override fun enqueueDirectDownload(url: String, title: String): UUID =
        links.enqueueDirect(url, title, userAgent = null, kind = DownloadKind.FILE)

    override fun observeDownload(workId: UUID): Flow<DownloadStatus> =
        workManager.getWorkInfoByIdFlow(workId).map { it.toDownloadStatus() }

    override fun jobKeyForWork(workId: UUID): String? = jobStore.byWorkId(workId.toString())?.key

    override fun jobKeyForTitle(title: String): String? =
        jobStore.jobs.value.values.firstOrNull { it.title == title }?.key

    // Follows the JOB, not one WorkManager id: pause cancels the work and resume starts a new work
    // id for the same job, so a work-id observer would show a paused download as "cancelled".
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    override fun observeJob(key: String): Flow<IptvJobState?> =
        jobStore.jobs.map { it[key] }.distinctUntilChanged().flatMapLatest { job ->
            when {
                job == null -> flowOf(null)
                job.paused -> flowOf(IptvJobState(DownloadStatus.Queued, paused = true))
                job.workId.isBlank() -> flowOf(IptvJobState(DownloadStatus.Queued, paused = false))
                else -> workManager.getWorkInfoByIdFlow(UUID.fromString(job.workId))
                    .map { IptvJobState(it.toDownloadStatus(), paused = false) }
            }
        }

    override fun pauseJob(key: String) = links.pause(key)
    override fun resumeJob(key: String) = links.resume(key)
    override fun cancelJob(key: String) = links.cancel(key)

    override fun cancelWork(workId: UUID) {
        workManager.cancelWorkById(workId)
        registry.remove(workId.toString())
    }
}

private fun WorkInfo?.toDownloadStatus(): DownloadStatus {
    val info = this ?: return DownloadStatus.Queued
    return when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.Queued
        WorkInfo.State.RUNNING -> DownloadStatus.Running(fractionComplete = info.segmentProgressFraction())
        WorkInfo.State.SUCCEEDED -> DownloadStatus.Succeeded
        WorkInfo.State.CANCELLED -> DownloadStatus.Failed(cancelled = true)
        WorkInfo.State.FAILED -> DownloadStatus.Failed(cancelled = false)
    }
}

private fun WorkInfo.segmentProgressFraction(): Float? {
    // Link-download jobs report 0..1000 under the byte keys (YtDlpDownloadWorker).
    val bytesTotal = progress.getLong("totalBytes", -1L)
    val bytesDone = progress.getLong("bytesDownloaded", -1L)
    if (bytesTotal > 0 && bytesDone >= 0) return (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
    val total = progress.getInt(KEY_IPTV_TOTAL_SEGMENTS, -1)
    val completed = progress.getInt(KEY_IPTV_COMPLETED_SEGMENTS, -1)
    if (total <= 0 || completed < 0) return null
    return (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

/**
 * No-op [IptvDownloadManager] used as [IptvViewModel]'s constructor default, so the ViewModel's
 * existing unit tests need no download wiring. Hilt always injects the real
 * [WorkManagerIptvDownloadManager] in production (it supplies every constructor arg, ignoring
 * defaults).
 */
class InMemoryIptvDownloadManager : IptvDownloadManager {
    override fun enqueueDownload(url: String, title: String): UUID = UUID.randomUUID()
    override fun observeDownload(workId: UUID): Flow<DownloadStatus> = flowOf(DownloadStatus.Queued)
}

/** Xtream portals refuse other agents (the old worker sends the same one). */
private const val IPTV_USER_AGENT = "IPTVSmartersPro"

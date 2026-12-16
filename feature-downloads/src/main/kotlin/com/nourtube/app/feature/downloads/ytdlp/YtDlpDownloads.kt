package com.nourtube.app.feature.downloads.ytdlp

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.DownloadKind
import com.nourtube.app.feature.downloads.DownloadRegistry
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Starts and controls link downloads. An interface so the screens' ViewModels are testable without WorkManager. */
interface LinkDownloadQueue {
    /** Starts a download and returns its job key (stable across pause and resume). */
    fun enqueue(media: AnalyzedMedia, option: QualityOption, userAgent: String? = null): String
    fun pause(key: String)
    fun resume(key: String)
    /** Stops the job, deletes its partial file and forgets it. */
    fun cancel(key: String)
}

/**
 * Link downloads on WorkManager + [LinkJobStore]. Each job is also listed in the unified
 * [DownloadRegistry], so the Download Manager shows it with every other download.
 *
 * Pause cancels the WorkManager request but keeps the job and its temp folder. Resume queues a new
 * request for the same job (new work id, same folder), and yt-dlp continues the `.part` file.
 */
@Singleton
class YtDlpDownloads @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
    private val store: LinkJobStore,
    private val settings: LinkDownloadSettings,
) : LinkDownloadQueue {

    private val workManager get() = WorkManager.getInstance(context)

    init {
        pruneOrphanJobDirs()
    }

    /**
     * Deletes temp folders that belong to no known job: downloads that failed or were cancelled in
     * older builds, which used the WorkManager id as the folder name. On the device this was about
     * 100 MB of dead `.part` files.
     */
    private fun pruneOrphanJobDirs() {
        // Off the main thread (this runs at injection), and only folders untouched for an hour, so a
        // download that is starting right now can never lose its folder.
        kotlin.concurrent.thread(name = "ytdlp-prune", isDaemon = true) {
            val cutoff = System.currentTimeMillis() - ORPHAN_MIN_AGE_MS
            File(context.cacheDir, "ytdlp-jobs").listFiles()
                ?.filter { dir -> isOrphanJobDir(dir.name, dir.lastModified(), cutoff) { store.get(it)?.savedUri == null && store.get(it) != null } }
                ?.forEach { it.deleteRecursively() }
        }
    }

    override fun enqueue(media: AnalyzedMedia, option: QualityOption, userAgent: String?): String {
        val audioOnly = option.kind == QualityOption.Kind.AUDIO
        val key = UUID.randomUUID().toString()
        val job = LinkJob(
            key = key,
            sourceUrl = media.sourceUrl,
            title = media.title,
            formatSelector = option.formatSelector,
            audioOnly = audioOnly,
            infoJsonPath = media.infoJsonPath,
            estimatedBytes = option.estimatedBytes,
            workId = "",
            userAgent = userAgent,
        )
        val workId = startWork(job)
        store.upsert(job.copy(workId = workId.toString()))
        val label = if (audioOnly) media.title else "${media.title} (${option.label})"
        registry.record(workId, label, if (audioOnly) DownloadKind.AUDIO else DownloadKind.VIDEO)
        return key
    }

    /**
     * Downloads one known media URL (an IPTV movie/episode, a resolved TikTok file) with no quality
     * sheet: the best stream it offers. Returns the WorkManager id so existing callers can keep
     * observing it. Pause/resume, speed limit, Wi-Fi only and the Download Manager all apply.
     */
    fun enqueueDirect(
        url: String,
        title: String,
        userAgent: String?,
        kind: DownloadKind,
        audioOnly: Boolean = false,
    ): UUID {
        val job = LinkJob(
            key = UUID.randomUUID().toString(),
            sourceUrl = url,
            title = title,
            formatSelector = if (audioOnly) "ba/b" else "bv*+ba/b",
            audioOnly = audioOnly,
            infoJsonPath = null,
            estimatedBytes = null,
            workId = "",
            userAgent = userAgent,
        )
        val workId = startWork(job)
        store.upsert(job.copy(workId = workId.toString()))
        registry.record(workId, title, kind)
        return workId
    }

    override fun pause(key: String) {
        val job = store.get(key) ?: return
        if (job.paused || job.savedUri != null) return
        // Mark first: the worker sees cancellation and must not treat it as a user cancel.
        store.update(key) { it.copy(paused = true) }
        workManager.cancelWorkById(UUID.fromString(job.workId))
    }

    override fun resume(key: String) {
        val job = store.get(key) ?: return
        if (job.savedUri != null) return
        val newWorkId = startWork(job)
        registry.replaceWorkId(job.workId, newWorkId)
        store.update(key) { it.copy(paused = false, workId = newWorkId.toString()) }
    }

    override fun cancel(key: String) {
        val job = store.get(key) ?: return
        store.remove(key)
        registry.remove(job.workId)
        workManager.cancelWorkById(UUID.fromString(job.workId))
        jobDir(context, key).deleteRecursively()
    }

    fun pauseAll() = store.jobs.value.values.filter { !it.paused && it.savedUri == null }.forEach { pause(it.key) }

    fun resumeAll() = store.jobs.value.values.filter { it.paused }.forEach { resume(it.key) }

    /** Deletes the saved file from the phone and forgets the job. Returns false when the file could not be deleted. */
    fun deleteFromDevice(key: String): Boolean {
        val job = store.get(key) ?: return false
        val uri = job.savedUri?.let(Uri::parse) ?: return false
        val deleted = runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        }.getOrDefault(false)
        if (deleted) forget(key)
        return deleted
    }

    /** Removes from the list only; the saved file stays. */
    fun forget(key: String) {
        val job = store.get(key) ?: return
        store.remove(key)
        registry.remove(job.workId)
        jobDir(context, key).deleteRecursively()
    }

    private fun startWork(job: LinkJob): UUID {
        val network = if (settings.wifiOnly.value) NetworkType.UNMETERED else NetworkType.CONNECTED
        val request = OneTimeWorkRequestBuilder<YtDlpDownloadWorker>()
            .setInputData(
                workDataOf(
                    YtDlpDownloadWorker.KEY_JOB_KEY to job.key,
                    YtDlpDownloadWorker.KEY_SOURCE_URL to job.sourceUrl,
                    YtDlpDownloadWorker.KEY_TITLE to job.title,
                    YtDlpDownloadWorker.KEY_FORMAT to job.formatSelector,
                    YtDlpDownloadWorker.KEY_AUDIO_ONLY to job.audioOnly,
                    YtDlpDownloadWorker.KEY_INFO_JSON to job.infoJsonPath,
                    YtDlpDownloadWorker.KEY_ESTIMATED_BYTES to (job.estimatedBytes ?: -1L),
                    YtDlpDownloadWorker.KEY_RATE_LIMIT to (settings.speedLimit.value ?: -1L),
                    YtDlpDownloadWorker.KEY_FOLDER_URI to settings.folderUri.value,
                    YtDlpDownloadWorker.KEY_USER_AGENT to job.userAgent,
                ),
            )
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag(TAG)
            .build()
        workManager.enqueue(request)
        return request.id
    }

    companion object {
        const val TAG = "ytdlp-download"
        private const val ORPHAN_MIN_AGE_MS = 60 * 60 * 1000L
    }
}

/** A temp folder is an orphan when no unfinished job owns it and it has been idle past [cutoffMs]. */
fun isOrphanJobDir(name: String, lastModifiedMs: Long, cutoffMs: Long, ownedByActiveJob: (String) -> Boolean): Boolean =
    lastModifiedMs < cutoffMs && !ownedByActiveJob(name)

/** The job's temp folder. Named after the job key so a resume finds the `.part` file. */
fun jobDir(context: Context, key: String): File = File(context.cacheDir, "ytdlp-jobs/$key")

@Module
@InstallIn(SingletonComponent::class)
abstract class LinkDownloadModule {
    @Binds
    @Singleton
    abstract fun bindLinkDownloadQueue(impl: YtDlpDownloads): LinkDownloadQueue
}

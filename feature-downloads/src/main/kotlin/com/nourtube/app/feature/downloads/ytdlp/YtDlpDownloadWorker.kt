package com.nourtube.app.feature.downloads.ytdlp

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nourtube.app.feature.downloads.KEY_BYTES_DOWNLOADED
import com.nourtube.app.feature.downloads.KEY_TOTAL_BYTES
import com.nourtube.app.feature.downloads.R
import com.nourtube.app.ytdlp.YtDlpDownloadRequest
import com.nourtube.app.ytdlp.YtDlpEngine
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import com.nourtube.app.ytdlp.isTransient
import com.yausername.youtubedl_android.YoutubeDL
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Downloads one link through yt-dlp, then copies the result into Movies/NourTube or Music/NourTube
 * via MediaStore, the same folders [com.nourtube.app.feature.downloads.DownloadWorker] uses.
 *
 * Runs as a **foreground** worker (dataSync). Without it WorkManager stops a job after
 * 10 minutes, and HD downloads regularly take longer.
 *
 * Progress is published under the byte keys the Download Manager already reads, scaled to 0–1000,
 * so this worker needs no change in the manager to show a progress bar.
 *
 * On failure the output data carries [KEY_YTDLP_FAILURE] (a [YtDlpFailure] name), and the manager
 * turns it into a translated reason.
 */
@HiltWorker
class YtDlpDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val engine: YtDlpEngine,
    private val store: LinkJobStore,
) : CoroutineWorker(context, params) {

    private val processId: String get() = id.toString()

    override suspend fun doWork(): Result {
        val sourceUrl = inputData.getString(KEY_SOURCE_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_TITLE).orEmpty().ifBlank { sourceUrl }
        val selector = inputData.getString(KEY_FORMAT) ?: "bv*+ba/b"
        val audioOnly = inputData.getBoolean(KEY_AUDIO_ONLY, false)
        val estimatedBytes = inputData.getLong(KEY_ESTIMATED_BYTES, -1L)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return fail(YtDlpFailure.UNKNOWN)

        // Free-space check before starting. The temp copy and the MediaStore copy both live on internal storage.
        if (estimatedBytes > 0 && freeBytes() < estimatedBytes * 2 + SPACE_MARGIN_BYTES) {
            return fail(YtDlpFailure.NO_SPACE)
        }

        runCatching { setForeground(foregroundInfo(title, null)) }

        val jobKey = inputData.getString(KEY_JOB_KEY)
        val workDir = jobKey?.let { jobDir(applicationContext, it) } ?: File(applicationContext.cacheDir, "ytdlp-jobs/$id")
        val rateLimit = inputData.getLong(KEY_RATE_LIMIT, -1L).takeIf { it > 0 }
        val folderUri = inputData.getString(KEY_FOLDER_URI)
        return try {
            var lastPercent = -1
            val file = engine.download(
                YtDlpDownloadRequest(
                    sourceUrl = sourceUrl,
                    infoJsonPath = inputData.getString(KEY_INFO_JSON),
                    formatSelector = selector,
                    audioOnly = audioOnly,
                    rateLimitBytesPerSecond = rateLimit,
                    userAgent = inputData.getString(KEY_USER_AGENT),
                ),
                workDir = workDir,
                processId = processId,
            ) { progress ->
                // The library calls back for EVERY output line and passes -1 when the line is not a
                // progress line. Treating -1 as 0 reset the bar to 0% all the time (seen on device).
                if (progress.percent < 0f) return@download
                val percent = progress.percent.toInt().coerceIn(0, 100)
                if (percent != lastPercent) {
                    lastPercent = percent
                    setProgressAsync(workDataOf(KEY_BYTES_DOWNLOADED to percent * 10L, KEY_TOTAL_BYTES to 1000L))
                    runCatching { setForegroundAsync(foregroundInfo(title, percent)) }
                }
            }
            val saved = folderUri?.let { saveToFolder(file, title, audioOnly, Uri.parse(it)) }
                ?: saveToMediaStore(file, title, audioOnly)
            workDir.deleteRecursively()
            jobKey?.let { key -> store.update(key) { it.copy(savedUri = saved.toString(), paused = false) } }
            Result.success(workDataOf(KEY_SAVED_URI to saved.toString()))
        } catch (e: YoutubeDL.CanceledException) {
            Result.failure()
        } catch (e: CancellationException) {
            engine.cancel(processId)
            throw e
        } catch (e: YtDlpException) {
            if (e.failure.isTransient() && runAttemptCount < MAX_RETRIES) Result.retry() else fail(e.failure, e.detail)
        } catch (e: Exception) {
            fail(YtDlpFailure.UNKNOWN, e.message)
        }
    }

    private fun fail(failure: YtDlpFailure, detail: String? = null): Result =
        Result.failure(workDataOf(KEY_YTDLP_FAILURE to failure.name, KEY_YTDLP_DETAIL to detail?.take(2000)))

    /**
     * Saves into the folder the user picked (Storage Access Framework tree). If the folder is gone or
     * permission was revoked, falls back to the default MediaStore folders, so the download is kept.
     */
    private fun saveToFolder(file: File, title: String, audioOnly: Boolean, tree: Uri): Uri? {
        val ext = file.extension.ifBlank { if (audioOnly) "mp3" else "mp4" }
        val resolver = applicationContext.contentResolver
        return runCatching {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            val target = DocumentsContract.createDocument(resolver, parent, mimeForExtension(ext), ytDlpFileName(title, ext))!!
            try {
                resolver.openOutputStream(target)!!.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            } catch (e: Exception) {
                runCatching { DocumentsContract.deleteDocument(resolver, target) }
                throw e
            }
            target
        }.getOrNull()
    }

    private fun saveToMediaStore(file: File, title: String, audioOnly: Boolean): Uri {
        val ext = file.extension.ifBlank { if (audioOnly) "mp3" else "mp4" }
        val isAudio = audioOnly || ext in AUDIO_EXTS
        val collection = if (isAudio) MediaStore.Audio.Media.EXTERNAL_CONTENT_URI else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val dir = if (isAudio) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        val resolver = applicationContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, ytDlpFileName(title, ext))
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$dir/NourTube")
            put(MediaStore.MediaColumns.MIME_TYPE, mimeForExtension(ext))
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw YtDlpException(YtDlpFailure.UNKNOWN, "MediaStore insert failed")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out, 256 * 1024) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            val noSpace = e.message?.contains("ENOSPC") == true || e.message?.contains("No space", true) == true
            throw YtDlpException(if (noSpace) YtDlpFailure.NO_SPACE else YtDlpFailure.UNKNOWN, e.message, e)
        }
    }

    private fun freeBytes(): Long = runCatching { StatFs(applicationContext.cacheDir.path).availableBytes }.getOrDefault(Long.MAX_VALUE)

    private fun foregroundInfo(title: String, percent: Int?): ForegroundInfo {
        val manager = applicationContext.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, applicationContext.getString(R.string.ytdl_channel_name), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(
                percent?.let { applicationContext.getString(R.string.dl_status_downloading_pct, it) }
                    ?: applicationContext.getString(R.string.ytdl_preparing),
            )
            .setProgress(100, percent ?: 0, percent == null)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        val notificationId = id.hashCode()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        const val KEY_JOB_KEY = "ytdlpJobKey"
        const val KEY_USER_AGENT = "ytdlpUserAgent"
        const val KEY_RATE_LIMIT = "ytdlpRateLimit"
        const val KEY_FOLDER_URI = "ytdlpFolderUri"
        const val KEY_SAVED_URI = "ytdlpSavedUri"
        const val KEY_SOURCE_URL = "ytdlpSourceUrl"
        const val KEY_TITLE = "ytdlpTitle"
        const val KEY_FORMAT = "ytdlpFormat"
        const val KEY_AUDIO_ONLY = "ytdlpAudioOnly"
        const val KEY_INFO_JSON = "ytdlpInfoJson"
        const val KEY_ESTIMATED_BYTES = "ytdlpEstimatedBytes"
        const val KEY_YTDLP_FAILURE = "ytdlpFailure"
        const val KEY_YTDLP_DETAIL = "ytdlpDetail"
        private const val CHANNEL_ID = "nourtube_ytdlp_downloads"
        private const val MAX_RETRIES = 3
        private const val SPACE_MARGIN_BYTES = 50L * 1024 * 1024
        private val AUDIO_EXTS = setOf("mp3", "m4a", "opus", "ogg", "aac", "wav", "flac")
    }
}

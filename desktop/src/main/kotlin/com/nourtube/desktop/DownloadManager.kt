package com.nourtube.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

enum class DownloadStatus { Queued, Running, Completed, Failed, Cancelled }

/** One item in the download queue. Compose-observable fields so the manager screen updates live. */
class DownloadItem(
    val id: Long,
    val title: String,
    val url: String,
    val target: File,
) {
    var status by mutableStateOf(DownloadStatus.Queued)
    var progress by mutableStateOf(0)
    @Volatile var cancelled = false
}

/**
 * A download queue like the phone's download manager: add items, they run **one at a time** in the
 * background with live progress, and land in `~/NourTube/Downloads`. Queued → Running → Completed /
 * Failed / Cancelled, mirroring the Android `DownloadStatus`. A singleton so the queue survives
 * switching tabs; the Downloads screen just renders [items].
 *
 * Direct streams (`.mp4`, `.ts`) save cleanly; a live/HLS URL that isn't a single file will fail
 * (reported as such) — segment stitching (ffmpeg) is a later addition.
 */
object DownloadManager {
    val items = mutableStateListOf<DownloadItem>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queueLock = Mutex()
    private var nextId = 1L

    fun enqueue(title: String, url: String) {
        val ext = url.substringAfterLast('.', "mp4").substringBefore('?').ifBlank { "mp4" }.take(5)
        val item = DownloadItem(nextId++, title.ifBlank { "download" }, url, MediaFiles.downloadFile(title, ext))
        items.add(0, item)
        scope.launch { runNext() }
    }

    fun cancel(item: DownloadItem) {
        item.cancelled = true
        if (item.status == DownloadStatus.Queued) item.status = DownloadStatus.Cancelled
    }

    fun remove(item: DownloadItem) {
        item.cancelled = true
        items.remove(item)
    }

    fun clearFinished() {
        items.removeAll { it.status == DownloadStatus.Completed || it.status == DownloadStatus.Failed || it.status == DownloadStatus.Cancelled }
    }

    /** Runs the queue one item at a time. The lock guarantees serial execution. */
    private suspend fun runNext() = queueLock.withLock {
        while (true) {
            val next = items.lastOrNull { it.status == DownloadStatus.Queued } ?: break
            if (next.cancelled) { next.status = DownloadStatus.Cancelled; continue }
            next.status = DownloadStatus.Running
            val ok = Downloader.download(next.url, next.target) { read, total ->
                if (total > 0) next.progress = ((read * 100) / total).toInt()
                if (next.cancelled) throw kotlinx.coroutines.CancellationException("cancelled")
            }
            next.status = when {
                next.cancelled -> { runCatching { next.target.delete() }; DownloadStatus.Cancelled }
                ok -> DownloadStatus.Completed
                else -> DownloadStatus.Failed
            }
        }
    }
}

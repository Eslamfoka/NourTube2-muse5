package com.nourtube.app.feature.downloads

/**
 * [androidx.work.Data] keys shared between [WorkManagerDownloadManager] (which writes the input
 * data when enqueuing) and [DownloadWorker] (which reads it in `doWork()`), and between
 * [DownloadWorker] (which writes progress) and [WorkManagerDownloadManager] (which reads it back
 * as [DownloadStatus.Running]).
 */
internal const val KEY_VIDEO_ID = "videoId"
internal const val KEY_VIDEO_TITLE = "videoTitle"
internal const val KEY_AUDIO_ONLY = "audioOnly"

/** Optional direct stream URL to download (a specific chosen quality variant); when set the worker skips re-resolving. */
internal const val KEY_STREAM_URL = "streamUrl"
internal const val KEY_BYTES_DOWNLOADED = "bytesDownloaded"
internal const val KEY_TOTAL_BYTES = "totalBytes"

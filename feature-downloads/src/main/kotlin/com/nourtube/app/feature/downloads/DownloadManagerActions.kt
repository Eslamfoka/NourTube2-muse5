package com.nourtube.app.feature.downloads

import com.nourtube.app.feature.downloads.ytdlp.LinkJob

/** A button on a Download Manager row. */
enum class RowAction { PAUSE, RESUME, RETRY, CANCEL, OPEN, OPEN_FOLDER, SHARE, DELETE_FILE, REMOVE }

/**
 * Which buttons a row shows. Pure, so the rules are unit-tested.
 *
 * Only link downloads ([job] non-null) can pause, resume or retry, because only they keep a
 * resumable job. YouTube, IPTV and external downloads keep the original Cancel/Remove pair.
 */
fun rowActions(status: DownloadStatus, job: LinkJob?): List<RowAction> {
    if (job == null) {
        return when (status) {
            is DownloadStatus.Queued, is DownloadStatus.Running -> listOf(RowAction.CANCEL)
            else -> listOf(RowAction.REMOVE)
        }
    }
    if (job.paused) return listOf(RowAction.RESUME, RowAction.CANCEL)
    return when (status) {
        is DownloadStatus.Queued, is DownloadStatus.Running -> listOf(RowAction.PAUSE, RowAction.CANCEL)
        is DownloadStatus.Succeeded ->
            if (job.savedUri != null) listOf(RowAction.OPEN, RowAction.OPEN_FOLDER, RowAction.SHARE, RowAction.DELETE_FILE, RowAction.REMOVE) else listOf(RowAction.REMOVE)
        is DownloadStatus.Failed ->
            if (status.cancelled) listOf(RowAction.REMOVE) else listOf(RowAction.RETRY, RowAction.REMOVE)
    }
}

/** Search box filter: every word must appear in the title, in any case. */
fun matchesSearch(title: String, query: String): Boolean {
    val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return true
    val haystack = title.lowercase()
    return words.all { it in haystack }
}

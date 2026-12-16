package com.nourtube.app.iptv

/** Characters invalid (or awkward) in a filename across common filesystems -- mirrors DownloadRouting's list. */
private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/** Mirrors `ScreenshotSaver`/`ClipTrimming`/`downloadFileName`'s cap so a pathological title can't blow filesystem limits. */
private const val MAX_SANITIZED_TITLE_LENGTH = 200

/**
 * Builds the display filename for a downloaded IPTV movie/episode.
 *
 * [extension] must match what is actually written, because the phone's own video player picks its
 * demuxer from the extension as much as from the MIME type. Downloads now default to `mp4`:
 * [IptvDownloadWorker] concatenates MPEG-TS segments and then remuxes them into a real MP4
 * container, and only falls back to `ts` (the honest name for raw concatenated segments) when that
 * remux can't run. The direct-file path passes `mp4` too — it always copied MP4 bytes, but used to
 * label them `.ts`, which left the stock player guessing.
 *
 * Extracted as a pure function -- mirrors the established `downloadFileName`/`screenRecordingFileName`
 * pattern elsewhere in this codebase -- so sanitization stays unit-testable without touching
 * MediaStore.
 */
fun iptvDownloadFileName(title: String, timestampMillis: Long, extension: String = "mp4"): String {
    val safeTitle = title
        .trim()
        .replace(INVALID_FILENAME_CHARS, "_")
        .ifBlank { "NourTube Download" }
        .take(MAX_SANITIZED_TITLE_LENGTH)
    return "${safeTitle}_$timestampMillis.$extension"
}

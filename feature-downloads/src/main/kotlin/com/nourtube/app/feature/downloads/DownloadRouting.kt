package com.nourtube.app.feature.downloads

/** Characters that are invalid (or awkward) in a filename across common filesystems. */
private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/**
 * Cap on the sanitized-title portion of the generated filename — mirrors
 * `ScreenshotSaver.MAX_SANITIZED_TITLE_LENGTH` / `ClipTrimming.MAX_SANITIZED_TITLE_LENGTH` in
 * `:player` so a pathologically long video title can't produce a filename that exceeds filesystem
 * limits and fail the MediaStore insert.
 */
private const val MAX_SANITIZED_TITLE_LENGTH = 200

/** Which MediaStore collection / storage folder a download belongs to. */
enum class DownloadMediaKind { VIDEO, AUDIO }

/**
 * Chooses the [DownloadMediaKind] — and therefore the destination folder — for a download based
 * on [isAudioOnly].
 *
 * Deliberately free of any `android.*` import (unlike [DownloadWorker], which maps this enum onto
 * the real `MediaStore.Video`/`Audio.Media.EXTERNAL_CONTENT_URI` and
 * `Environment.DIRECTORY_MOVIES`/`DIRECTORY_MUSIC` constants at the actual Android call site), so
 * this routing decision is unit-testable in a plain JVM test without Robolectric.
 */
fun downloadMediaKind(isAudioOnly: Boolean): DownloadMediaKind =
    if (isAudioOnly) DownloadMediaKind.AUDIO else DownloadMediaKind.VIDEO

/**
 * MIME type recorded in MediaStore for a download.
 *
 * See [FakeStreamResolver]'s KDoc: today's fake extractor serves the same sample MP4 container
 * regardless of [isAudioOnly] (there is no genuinely separate audio-only track to extract yet),
 * but this still records an audio MIME type for audio-only downloads so the MediaStore entry —
 * and this routing plumbing — is shaped correctly for when a real extractor resolves an actual
 * audio-only container.
 */
fun downloadMimeType(isAudioOnly: Boolean): String = if (isAudioOnly) "audio/mp4" else "video/mp4"

/**
 * Builds the display filename for a downloaded file, sanitizing [videoTitle] for filesystem
 * safety and appending the extension appropriate to [isAudioOnly].
 *
 * Extracted as a pure function — mirrors the established `ScreenshotSaver.screenshotFileName`
 * pattern in `:player` — so sanitization stays unit-testable without touching MediaStore.
 */
fun downloadFileName(videoTitle: String, isAudioOnly: Boolean): String {
    val sanitizedTitle = videoTitle
        .trim()
        .replace(INVALID_FILENAME_CHARS, "_")
        .ifBlank { "download" }
        .take(MAX_SANITIZED_TITLE_LENGTH)
    val extension = if (isAudioOnly) "m4a" else "mp4"
    return "$sanitizedTitle.$extension"
}

/**
 * Key distinguishing a video's "download video" job from its "download audio" job in
 * [DownloadsViewModel]'s per-video status map — a single [com.nourtube.app.core.model.Video] can
 * have both an in-flight video download and an in-flight audio download simultaneously.
 */
fun downloadStatusKey(videoId: String, audioOnly: Boolean): String =
    "$videoId:${if (audioOnly) "audio" else "video"}"

package com.nourtube.app.player

/** Characters that are invalid (or awkward) in a filename across common filesystems. */
private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/**
 * Cap on the sanitized-title portion of the generated filename — mirrors
 * [ScreenshotSaver]'s `MAX_SANITIZED_TITLE_LENGTH` so a pathologically long video title can't
 * produce a filename that exceeds filesystem limits and fail the MediaStore insert.
 */
private const val MAX_SANITIZED_TITLE_LENGTH = 200

/**
 * Formats [ms] as a zero-padded `mm:ss` label for display, e.g. in the clip range-selection UI.
 * Negative values are clamped to zero.
 */
fun formatClipTimeLabel(ms: Long): String {
    val totalSeconds = ms.coerceAtLeast(0L) / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%02d:%02d".format(minutes, seconds)
}

/**
 * Builds the display filename for an exported clip, combining a filesystem-safe version of
 * [videoTitle] with the formatted `[startMs, endMs)` range and [timestampMillis] (so repeated
 * exports of the same range don't collide).
 *
 * Sanitization mirrors [ScreenshotSaver.screenshotFileName] exactly (same regex, same length cap,
 * same blank-title fallback approach) so filename conventions stay consistent across the two
 * MediaStore-writing features in this module. Extracted as a pure function — free of any
 * `android.*` import, matching `:feature-downloads`'s `DownloadRouting.kt` pattern — so it's
 * unit-testable without touching MediaStore or any Android runtime API.
 */
fun clipFileName(videoTitle: String, startMs: Long, endMs: Long, timestampMillis: Long): String {
    val sanitizedTitle = videoTitle
        .trim()
        .replace(INVALID_FILENAME_CHARS, "_")
        .ifBlank { "clip" }
        .take(MAX_SANITIZED_TITLE_LENGTH)
    val startLabel = formatClipTimeLabel(startMs).replace(':', '-')
    val endLabel = formatClipTimeLabel(endMs).replace(':', '-')
    return "${sanitizedTitle}_${startLabel}_${endLabel}_$timestampMillis.mp4"
}

/** The minutes part of [ms] for the clip editor's numeric fields (N5), e.g. 125000ms -> 2. */
fun clipMinutesPart(ms: Long): Int = (ms.coerceAtLeast(0L) / 60_000L).toInt()

/** The seconds part (0..59) of [ms] for the clip editor's numeric fields (N5), e.g. 125000ms -> 5. */
fun clipSecondsPart(ms: Long): Int = ((ms.coerceAtLeast(0L) / 1_000L) % 60L).toInt()

/** Builds milliseconds from [minutes]:[seconds] numeric-field input (negatives clamped to 0) -- N5. */
fun clipTimeToMs(minutes: Int, seconds: Int): Long =
    (minutes.coerceAtLeast(0) * 60L + seconds.coerceAtLeast(0)) * 1_000L

/**
 * Whether `[startMs, endMs)` is a usable clip range within a video of [durationMs]: both bounds
 * non-negative, [endMs] strictly after [startMs], and [endMs] no later than the video's actual
 * duration. Used to gate the "Download segment" button and as a defensive check before invoking
 * [ClipExporter].
 */
fun isValidClipRange(startMs: Long, endMs: Long, durationMs: Long): Boolean {
    if (durationMs <= 0L) return false
    if (startMs < 0L || endMs < 0L) return false
    if (startMs >= endMs) return false
    if (endMs > durationMs) return false
    return true
}

/**
 * Whether [PlayerScreen]'s clip/segment `RangeSlider` + "Download segment" button overlay should
 * be rendered. Round 6 Task 3: that overlay used to render unconditionally as soon as the video's
 * duration was known (`durationMs > 0L` alone) -- permanently sitting over the seek bar and
 * blocking normal seeking/watching (user complaint, screenshots 18/19). Requiring [showClipEditor]
 * as well hides it by default; only the download chooser's "Download part" option sets
 * [showClipEditor] to `true` ([DownloadChooserSheet] in `PlayerScreen.kt`), and the clip editor's
 * own "X" close button sets it back to `false`.
 */
fun shouldShowClipEditor(showClipEditor: Boolean, durationMs: Long): Boolean =
    showClipEditor && durationMs > 0L

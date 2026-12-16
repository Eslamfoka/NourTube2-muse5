package com.nourtube.app.feature.downloads.ytdlp

import androidx.annotation.StringRes
import com.nourtube.app.feature.downloads.R
import com.nourtube.app.ytdlp.YtDlpFailure

private val INVALID_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\r\\n\\t]")

/** Safe display filename for a yt-dlp result. Same sanitizing rules as `downloadFileName`. */
fun ytDlpFileName(title: String, extension: String): String {
    val base = title.trim().replace(INVALID_FILENAME_CHARS, "_").ifBlank { "download" }.take(200)
    return "$base.${extension.ifBlank { "mp4" }}"
}

fun mimeForExtension(extension: String): String = when (extension.lowercase()) {
    "mp4", "m4v" -> "video/mp4"
    "webm" -> "video/webm"
    "mkv" -> "video/x-matroska"
    "mov" -> "video/quicktime"
    "3gp" -> "video/3gpp"
    "mp3" -> "audio/mpeg"
    "m4a", "aac" -> "audio/mp4"
    "opus", "ogg" -> "audio/ogg"
    "wav" -> "audio/wav"
    "flac" -> "audio/flac"
    else -> "application/octet-stream"
}

/** "720p · MP4", but just "MP3" when the label already is the format. */
fun qualityRowLabel(option: com.nourtube.app.ytdlp.QualityOption): String {
    val ext = option.extension.uppercase()
    return if (option.label.equals(ext, ignoreCase = true)) option.label else "${option.label} · $ext"
}

/** "12.3 MB"-style size for the quality sheet. Null stays null (the sheet then shows no size). */
fun formatBytes(bytes: Long?): String? {
    if (bytes == null || bytes <= 0) return null
    val units = listOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (unit <= 1) "${value.toLong()} ${units[unit]}" else String.format(java.util.Locale.US, "%.1f %s", value, units[unit])
}

/** The translated sentence for each failure, in the user's chosen language. */
@StringRes
fun YtDlpFailure.messageRes(): Int = when (this) {
    YtDlpFailure.PRIVATE -> R.string.ytdl_err_private
    YtDlpFailure.LOGIN_REQUIRED -> R.string.ytdl_err_login
    YtDlpFailure.AGE_RESTRICTED -> R.string.ytdl_err_age
    YtDlpFailure.GEO_BLOCKED -> R.string.ytdl_err_geo
    YtDlpFailure.DRM -> R.string.ytdl_err_drm
    YtDlpFailure.NOT_FOUND -> R.string.ytdl_err_not_found
    YtDlpFailure.FORBIDDEN -> R.string.ytdl_err_forbidden
    YtDlpFailure.TOO_MANY_REQUESTS -> R.string.ytdl_err_too_many
    YtDlpFailure.UNSUPPORTED_URL -> R.string.ytdl_err_unsupported
    YtDlpFailure.NO_VIDEO -> R.string.ytdl_err_no_video
    YtDlpFailure.LIVE_NOT_STARTED -> R.string.ytdl_err_not_started
    YtDlpFailure.FORMAT_UNAVAILABLE -> R.string.ytdl_err_format
    YtDlpFailure.BOT_CHECK -> R.string.ytdl_err_bot
    YtDlpFailure.NO_SPACE -> R.string.ytdl_err_no_space
    YtDlpFailure.NETWORK -> R.string.ytdl_err_network
    YtDlpFailure.TIMEOUT -> R.string.ytdl_err_timeout
    YtDlpFailure.ENGINE_NOT_READY -> R.string.ytdl_err_engine
    YtDlpFailure.UNKNOWN -> R.string.ytdl_err_unknown
}

/** Parses the worker's failure output back into a [YtDlpFailure]. Unknown or missing returns null. */
fun ytDlpFailureOrNull(name: String?): YtDlpFailure? = name?.let { n -> YtDlpFailure.entries.firstOrNull { it.name == n } }

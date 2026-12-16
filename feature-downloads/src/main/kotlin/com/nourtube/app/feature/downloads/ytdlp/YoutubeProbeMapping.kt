package com.nourtube.app.feature.downloads.ytdlp

import com.nourtube.app.extractor.api.YoutubeDownloadInfo
import com.nourtube.app.extractor.api.YoutubeTrack
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.YtDlpFormat
import com.nourtube.app.ytdlp.buildQualityOptions

/**
 * NewPipe's view of a YouTube video as the same quality sheet yt-dlp would produce. The same
 * [buildQualityOptions] rules apply, so the rows and their yt-dlp selectors are identical either way.
 * No info JSON: the download worker lets yt-dlp read the link itself, in the background.
 */
fun youtubeInfoToMedia(info: YoutubeDownloadInfo): AnalyzedMedia = AnalyzedMedia(
    sourceUrl = "https://www.youtube.com/watch?v=${info.videoId}",
    title = info.title.ifBlank { info.videoId },
    thumbnailUrl = info.thumbnailUrl,
    durationSeconds = info.durationSeconds,
    uploader = info.uploader,
    site = "Youtube",
    options = buildQualityOptions((info.videoTracks + info.audioTracks).map { it.toFormat() }),
    infoJsonPath = null,
)

private fun YoutubeTrack.toFormat() = YtDlpFormat(
    formatId = null,
    ext = if (height != null) "mp4" else "m4a",
    hasVideo = height != null,
    hasAudio = hasAudio,
    height = height,
    fps = fps?.toDouble(),
    sizeBytes = sizeBytes,
    bitrateKbps = bitrate?.let { it / 1000.0 },
)

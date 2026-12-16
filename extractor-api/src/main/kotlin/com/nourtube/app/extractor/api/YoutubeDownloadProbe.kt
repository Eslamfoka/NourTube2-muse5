package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppResult

/**
 * Fast "what qualities does this YouTube video have" for the Download-from-a-link screen.
 *
 * yt-dlp can answer this too, but on a phone it starts Python and tries several YouTube clients,
 * which takes tens of seconds. NourTube's NewPipe extractor answers in a second or two from the same
 * cached `StreamInfo` the player uses. yt-dlp still does the download itself.
 */
interface YoutubeDownloadProbe {
    /** The video id when [url] is a YouTube watch / youtu.be / shorts / live / embed link, else null. */
    fun youtubeVideoId(url: String): String?

    suspend fun probe(videoId: String): AppResult<YoutubeDownloadInfo>
}

data class YoutubeDownloadInfo(
    val videoId: String,
    val title: String,
    val thumbnailUrl: String?,
    val durationSeconds: Long?,
    val uploader: String?,
    val videoTracks: List<YoutubeTrack>,
    val audioTracks: List<YoutubeTrack>,
)

/** One stream NewPipe found. [height] is null for audio. Sizes and bitrates may be unknown. */
data class YoutubeTrack(
    val height: Int?,
    val fps: Int?,
    val sizeBytes: Long?,
    val bitrate: Int?,
    /** True for muxed (video + audio in one file) streams. */
    val hasAudio: Boolean,
)

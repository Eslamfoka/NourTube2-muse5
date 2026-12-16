package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.extractor.api.YoutubeDownloadInfo
import com.nourtube.app.extractor.api.YoutubeDownloadProbe
import com.nourtube.app.extractor.api.YoutubeTrack
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.VideoStream
import javax.inject.Inject
import javax.inject.Singleton

/** [YoutubeDownloadProbe] on the shared [StreamInfoCache], the same fetch the player uses (often already cached). */
@Singleton
class NewPipeYoutubeDownloadProbe @Inject constructor(
    // Constructed first so NewPipe.init(...) has run, same as NewPipeStreamResolver.
    @Suppress("unused") private val initializer: NewPipeInitializer,
    private val streamInfoCache: StreamInfoCache,
) : YoutubeDownloadProbe {

    override fun youtubeVideoId(url: String): String? = youtubeIdFromAnyLink(url)

    override suspend fun probe(videoId: String): AppResult<YoutubeDownloadInfo> =
        streamInfoCache.get(videoId).fold(
            onSuccess = { info -> AppResult.Success(info.toDownloadInfo(videoId)) },
            onFailure = { AppResult.Failure(AppError(it.message ?: "YouTube extraction failed", it)) },
        )
}

private fun StreamInfo.toDownloadInfo(videoId: String) = YoutubeDownloadInfo(
    videoId = videoId,
    title = name.orEmpty(),
    thumbnailUrl = bestThumbnailUrl(thumbnails).ifBlank { null },
    durationSeconds = duration.takeIf { it > 0 },
    uploader = uploaderName,
    videoTracks = (videoOnlyStreams.map { it.toTrack(hasAudio = false) } + videoStreams.map { it.toTrack(hasAudio = true) }),
    audioTracks = audioStreams.map { it.toTrack() },
)

private fun VideoStream.toTrack(hasAudio: Boolean) = YoutubeTrack(
    height = height.takeIf { it > 0 },
    fps = fps.takeIf { it > 0 },
    sizeBytes = runCatching { itagItem?.contentLength }.getOrNull()?.takeIf { it > 0 },
    bitrate = bitrate.takeIf { it > 0 },
    hasAudio = hasAudio,
)

private fun AudioStream.toTrack() = YoutubeTrack(
    height = null,
    fps = null,
    sizeBytes = runCatching { itagItem?.contentLength }.getOrNull()?.takeIf { it > 0 },
    bitrate = averageBitrate.takeIf { it > 0 } ?: bitrate.takeIf { it > 0 },
    hasAudio = true,
)

private val SHORTS_LIVE_EMBED = Regex("""youtube\.com/(?:shorts|live|embed)/([A-Za-z0-9_-]{11})""")

/** watch?v= and youtu.be (the existing parser), plus /shorts/, /live/ and /embed/. Only on YouTube hosts. */
fun youtubeIdFromAnyLink(url: String): String? {
    val host = Regex("""^https?://([^/?#]+)""", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)?.lowercase() ?: return null
    val isYoutube = host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")
    if (!isYoutube) return null
    SHORTS_LIVE_EMBED.find(url)?.let { return it.groupValues[1] }
    return videoIdFromYoutubeUrl(url)
}

package com.nourtube.app.extractor.impl

import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/**
 * Maps a resolved [StreamInfo] (NewPipeExtractor's single-video detail payload, from
 * `StreamInfo.getInfo()`) to this app's [VideoDetails], for
 * [com.nourtube.app.extractor.api.ContentSource.fetchVideoDetails].
 *
 * [toRelatedVideo] maps each related [StreamInfoItem] to a [Video] -- passed in rather than called
 * directly, so this function stays a pure, directly-unit-testable mapper independent of
 * [NewPipeContentSource]'s private `toVideo`, the same per-item mapper every other list-fetching
 * method in that class already uses for [StreamInfoItem]s.
 *
 * Returns `null` (rather than throwing or defaulting) when [StreamInfo.getName] is `null` -- a
 * Java-interop platform type that, per this app's convention (see `NewPipeContentSource.toVideo`'s
 * class-level rationale), can't be trusted non-null. A video whose own title can't be resolved
 * isn't worth showing at all; the caller turns a `null` here into an
 * [com.nourtube.app.core.common.AppResult.Failure].
 *
 * Every other getter on [streamInfo]/its nested lists is likewise a Java-interop platform type,
 * treated as nullable-safe the same way. Numeric "unknown" sentinels (`-1` for view/like/subscriber
 * counts, as NewPipeExtractor itself uses) are mapped to `null`, the same `>= 0` convention every
 * other NewPipeExtractor count field in this module uses.
 */
fun toVideoDetails(
    videoId: String,
    streamInfo: StreamInfo,
    toRelatedVideo: (StreamInfoItem) -> Video?,
): VideoDetails? {
    val title = streamInfo.name ?: return null
    val channelId = streamInfo.uploaderUrl
    val channelAvatarUrl = bestThumbnailUrl(streamInfo.uploaderAvatars ?: emptyList())
    val video = Video(
        id = videoId,
        title = title,
        channelName = streamInfo.uploaderName ?: "",
        thumbnailUrl = bestThumbnailUrl(streamInfo.thumbnails ?: emptyList()),
        durationSeconds = streamInfo.duration.toInt().coerceAtLeast(0),
        channelId = channelId,
        channelAvatarUrl = channelAvatarUrl,
        viewCount = streamInfo.viewCount.takeIf { it >= 0 },
        uploadedText = streamInfo.textualUploadDate,
        uploadedAtMillis = uploadedAtMillis(streamInfo.uploadDate),
    )
    val channel = Channel(
        id = channelId ?: "",
        name = streamInfo.uploaderName ?: "",
        avatarUrl = channelAvatarUrl,
    )
    val relatedVideos = (streamInfo.relatedItems ?: emptyList())
        .filterIsInstance<StreamInfoItem>()
        .mapNotNull(toRelatedVideo)
    return VideoDetails(
        video = video,
        likeCount = streamInfo.likeCount.takeIf { it >= 0 },
        description = streamInfo.description?.content?.takeIf { it.isNotBlank() },
        channel = channel,
        channelSubscriberCount = streamInfo.uploaderSubscriberCount.takeIf { it >= 0 },
        relatedVideos = relatedVideos,
    )
}

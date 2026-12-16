package com.nourtube.app.library.impl

import com.nourtube.app.core.model.Video

internal fun sampleVideo(
    id: String,
    title: String = "Title $id",
    channelName: String = "Channel",
    thumbnailUrl: String = "https://example.com/$id.jpg",
    durationSeconds: Int = 120,
    channelId: String? = "https://www.youtube.com/channel/UC$id",
    channelAvatarUrl: String? = "https://example.com/avatar_$id.jpg",
    viewCount: Long? = 1000L,
    uploadedText: String? = "1 day ago",
    uploadedAtMillis: Long? = 1_700_000_000_000L,
): Video = Video(
    id = id,
    title = title,
    channelName = channelName,
    thumbnailUrl = thumbnailUrl,
    durationSeconds = durationSeconds,
    channelId = channelId,
    channelAvatarUrl = channelAvatarUrl,
    viewCount = viewCount,
    uploadedText = uploadedText,
    uploadedAtMillis = uploadedAtMillis,
)

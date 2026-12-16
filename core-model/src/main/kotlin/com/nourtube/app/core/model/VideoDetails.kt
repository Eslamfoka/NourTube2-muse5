package com.nourtube.app.core.model

/**
 * Rich, single-video detail payload backing the GreenTuber-style info panel shown under the player
 * (title/description, view/like counts, channel row, related videos) -- everything
 * [com.nourtube.app.extractor.api.ContentSource.fetchVideoDetails] resolves beyond the plain
 * [Video] every list screen already works with.
 *
 * [video] is the same [Video] shape used everywhere else in the app (history, likes, watch later,
 * the options sheet) -- carrying its *real* title/thumbnail/channelId here (not the id-only stub
 * [com.nourtube.app.core.model.Video]'s other callers sometimes fall back to) is what lets a
 * player-screen open upgrade a previously-stub watch-history entry once details finish loading.
 *
 * Nullable fields mirror NewPipeExtractor's own "unknown" sentinel (`-1` for counts): a video with
 * likes disabled/hidden, or a channel that doesn't expose a subscriber count, maps to `null` here
 * rather than a misleading `0`/`-1`.
 *
 * No dislike count is modeled: YouTube stopped exposing public dislike counts years ago, so the UI
 * only ever renders a plain (uncounted) dislike icon -- there is nothing meaningful to carry here.
 */
data class VideoDetails(
    val video: Video,
    val likeCount: Long?,
    val description: String?,
    val channel: Channel,
    val channelSubscriberCount: Long?,
    val relatedVideos: List<Video>,
)

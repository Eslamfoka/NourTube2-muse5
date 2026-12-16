package com.nourtube.app.player

/**
 * A snapshot of what the shared [PlaybackService] session is currently playing, exposed reactively
 * by [PlayerConnection.nowPlaying] so app-level UI (Round 6 Task 5's media notification aside, this
 * is Round 6 Task 6's in-app mini-player) can show a thumbnail/title/channel and reopen the video
 * without depending on Media3 types directly.
 *
 * Non-`null` [PlayerConnection.nowPlaying] means a video is loaded and live (not idle/ended); the
 * fields mirror the [androidx.media3.common.MediaMetadata] `MediaControllerPlayerConnection`
 * stamps onto the media item ([videoId] = media id, [title], [channelName] = artist). [title] and
 * [channelName] may be blank if the extractor never resolved them.
 */
data class NowPlaying(
    val videoId: String,
    val title: String,
    val channelName: String,
)

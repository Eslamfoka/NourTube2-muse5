package com.nourtube.app.player

/**
 * Records that a video has been **meaningfully watched** (v1.11.8) -- see [isMeaningfullyWatched]
 * for the rule. Marking a video removes it from the 48-hour subscriptions feed and adds it to
 * Library ▸ Watched.
 *
 * Defined here in `:player` but implemented in `:app` (which owns the DataStore and the library
 * repositories) and provided via Hilt -- the same `:player`-interface / `:app`-implementation split
 * [ResumePositionSource], [StreamResolver] and [PlayerConnection] already use, since `:player`
 * deliberately has no dependency on `:library-api`.
 *
 * Note this is a **different question** from [ResumePositionSource.save]'s near-complete rule.
 * Resume progress and watched status are independent: a film 60% through is watched and still
 * resumable at the same time, and marking it watched must never clear where the viewer had got to.
 */
interface WatchedMarker {
    /**
     * Marks [videoId] watched. Idempotent -- the caller may invoke it repeatedly as playback
     * continues past the threshold, and doing so must not create duplicate entries.
     *
     * [title], [channelName] and [thumbnailUrl] let the implementation store something the Watched
     * screen can render without a second lookup; blanks are acceptable when the player only knows
     * the id (the implementation falls back to watch history for the richer record).
     */
    suspend fun markWatched(
        videoId: String,
        title: String,
        channelName: String,
        thumbnailUrl: String,
        durationSeconds: Int,
    )
}

/** No-op default for [PlayerViewModel]'s unit tests; Hilt injects the real `:app` impl in production. */
object NoOpWatchedMarker : WatchedMarker {
    override suspend fun markWatched(
        videoId: String,
        title: String,
        channelName: String,
        thumbnailUrl: String,
        durationSeconds: Int,
    ) = Unit
}

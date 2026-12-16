package com.nourtube.app

/**
 * How long before the end of the current video the next one's stream is resolved.
 *
 * Bounded above by [com.nourtube.app.extractor.impl.StreamInfoCache]'s 120s TTL — prefetch earlier
 * than that and the entry expires before the advance can use it, which would spend a request and
 * change nothing. 45s leaves ample margin while still being long enough to cover a slow extraction
 * (a cold `nsig` evaluation through Rhino's interpreted mode is the dominant cost and can take
 * several seconds on a mid-range phone).
 */
const val PREFETCH_LEAD_MS = 45_000L

/**
 * Whether now is the moment to resolve the next queued video's stream.
 *
 * **The problem this exists to fix.** [QueueAutoAdvancer.onPlaybackEnded] resolves the next video
 * *at the instant the current one ends* — a full YouTube extraction, performed while the user looks
 * at a finished video. The owner: *"if video finish and the queue next take also time"*. Resolving
 * it slightly early puts the answer in the shared [StreamInfoCache], so the advance itself becomes a
 * cache hit and starts immediately. The extraction still happens; it just stops happening in front
 * of the user.
 *
 * Pure, and separate from the polling that drives it, for the same reason as
 * [com.nourtube.app.player.foregroundStartOutcome] and `iptvEndOfStreamOutcome`: a `MediaController`
 * cannot be constructed in a unit test, so the decision has to live somewhere a test can reach.
 *
 * @param currentMediaId what is playing now; `null` when nothing is loaded.
 * @param lastPrefetchedForId the id this rule last returned true for. **This is what makes it fire
 *   at most once per video.** Without it a 5s poll inside a 45s window would fire nine times, and
 *   nine identical extraction requests in under a minute is precisely the burst pattern that got the
 *   device's IP throttled by YouTube in v1.11.3.
 */
fun shouldPrefetchNext(
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    currentMediaId: String?,
    lastPrefetchedForId: String?,
): Boolean {
    if (!isPlaying) return false
    if (currentMediaId == null || currentMediaId == lastPrefetchedForId) return false
    // A live stream or a not-yet-known duration has no "end" to lead up to. Guessing would mean
    // prefetching against a video that may run for hours, wasting the request and the cache entry.
    if (durationMs <= 0L) return false
    val remainingMs = durationMs - positionMs
    // Already finished: the advance is either running or about to, and there is nothing left to be
    // early for. Prefetching here would race the very request it is meant to replace.
    if (remainingMs <= 0L) return false
    return remainingMs <= PREFETCH_LEAD_MS
}

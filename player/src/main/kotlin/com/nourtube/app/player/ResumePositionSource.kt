package com.nourtube.app.player

/**
 * Persists and reads a per-video playback position so an incomplete video RESUMES where the user
 * left off instead of restarting from zero (Round 9). Defined here in `:player` but implemented in
 * `:app` (which owns the DataStore) and provided via Hilt -- the same `:player`-interface /
 * `:app`-or-extractor-implementation split [StreamResolver] and [PlayerConnection] use, since
 * `:player` deliberately has no dependency on `:library-api` or `:app`.
 */
interface ResumePositionSource {
    /** Saved position in ms for [videoId], or 0 to start from the beginning. */
    suspend fun positionFor(videoId: String): Long

    /**
     * Records [positionMs] within a [durationMs]-long video. A near-complete position (>=95%) should
     * CLEAR the entry instead — a finished video has nothing to resume. A no-op for durationMs <= 0.
     */
    suspend fun save(videoId: String, positionMs: Long, durationMs: Long)
}

/** No-op default, used by [PlayerViewModel]'s unit tests (Hilt injects the real `:app` impl in production). */
object NoOpResumePositionSource : ResumePositionSource {
    override suspend fun positionFor(videoId: String): Long = 0
    override suspend fun save(videoId: String, positionMs: Long, durationMs: Long) {}
}

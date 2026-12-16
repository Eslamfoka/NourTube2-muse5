package com.nourtube.app.library.api

import com.nourtube.app.core.model.Video
import kotlinx.coroutines.flow.Flow

/** A video the user has meaningfully watched, and when they finished doing so. */
data class WatchedEntry(val video: Video, val watchedAtMillis: Long)

/**
 * Videos the user has **meaningfully watched** (v1.11.8) -- see `isMeaningfullyWatched` in
 * `:player` for the rule, which is 60% of anything over ten minutes, or 60%-or-two-minutes under.
 *
 * Deliberately separate from [WatchHistoryRepository], which records a video the moment it is
 * *opened* (`PlayerLibraryBridge.onVideoOpened`) and therefore cannot answer "did they actually
 * watch this". It is also separate from the resume-position store: a film 60% through is watched
 * *and* still resumable, and both facts are true at once.
 *
 * This is what removes a video from the 48-hour subscriptions feed and puts it in Library ▸ Watched.
 * Nothing is ever deleted silently -- see [prune], whose removal count is surfaced to the user.
 */
interface WatchedVideosRepository {
    /** Newest-watched first. */
    val watched: Flow<List<WatchedEntry>>

    /** Just the ids -- what the feed filters against, without paying to decode every stored video. */
    val watchedIds: Flow<Set<String>>

    /** Idempotent by [Video.id]: re-watching updates the timestamp and moves the entry to the front. */
    suspend fun markWatched(video: Video, watchedAtMillis: Long)

    /** Returns the video to the unwatched feed. The user-facing "Mark as unwatched" action. */
    suspend fun unmarkWatched(videoId: String)

    /**
     * Trims the list to its newest [limit] entries, returning **how many were removed** so the
     * caller can tell the user. The weekly maintenance worker is the only caller; the count it
     * returns is persisted and shown on the Watched screen, because a list the user was promised
     * would not silently lose entries must say when it does.
     */
    suspend fun prune(limit: Int): Int
}

/**
 * The weekly maintenance cycle's trimming report (v1.11.8), surfaced on Library ▸ Watched.
 *
 * Defined here rather than in `:app` so `:feature-library`'s `WatchedViewModel` can read it --
 * `:app` owns the DataStore and implements this, the same split [WatchProgressStore] uses.
 *
 * Exists because the owner was promised watched videos are never silently deleted. Trimming a list
 * past its cap is fine; doing it invisibly is not.
 */
interface WatchedMaintenanceNotice {
    /** Human-readable notice, or `null` when nothing has been removed (the normal case). */
    val notice: Flow<String?>

    /** Called once the user has seen it. */
    suspend fun dismiss()
}

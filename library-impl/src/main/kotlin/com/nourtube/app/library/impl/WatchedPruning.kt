package com.nourtube.app.library.impl

/**
 * How many watched entries are kept before the weekly maintenance cycle starts trimming. At roughly
 * ten videos a day this is over half a year of watching, so a normal user never reaches it.
 */
const val WATCHED_LIMIT = 2000

/** What [pruneWatched] did: the entries to keep, and how many were dropped to get there. */
data class WatchedPruneResult<T>(val kept: List<T>, val removedCount: Int)

/**
 * Keeps the newest [limit] of [entries] (which arrive newest-first) and reports how many were
 * dropped.
 *
 * The count is the point. The owner was promised watched videos would not be silently deleted, so
 * the caller persists this number and the Watched screen shows it -- trimming a list is acceptable,
 * doing it invisibly is not.
 *
 * A non-positive [limit] is treated as "keep nothing", and a list already at or under the limit is
 * returned untouched with a count of zero.
 */
fun <T> pruneWatched(entries: List<T>, limit: Int = WATCHED_LIMIT): WatchedPruneResult<T> {
    val safeLimit = limit.coerceAtLeast(0)
    if (entries.size <= safeLimit) return WatchedPruneResult(entries, 0)
    return WatchedPruneResult(entries.take(safeLimit), entries.size - safeLimit)
}

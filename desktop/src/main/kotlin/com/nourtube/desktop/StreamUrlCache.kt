package com.nourtube.desktop

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A short-lived cache of resolved stream URLs, with a working way to throw them all away.
 *
 * ## Why this has to exist
 *
 * YouTube signs its `googlevideo` URLs against the exit address that asked for them — the `ip` is
 * inside the `sparams` blob, verified live during the phone's v1.15.0 round. So the moment the
 * network changes (a VPN connecting, or dropping), every URL already handed out is dead, and the
 * CDN answers 403.
 *
 * That makes [invalidateAll] the whole point of this class rather than a nicety. On the phone,
 * `StreamInfoCache.invalidate()` existed but had **zero callers** and nothing watched the network
 * at all, so a stale entry was served for its full lifetime after a VPN change. [NetworkWatcher]
 * is the caller here.
 *
 * ## Why [get] takes `forceRefresh`
 *
 * A player recovering from a 403 must not be handed the very link the CDN just refused. Without
 * this flag the retry is served from cache and the recovery is a silent no-op — the same trap the
 * phone's `resolveOptions(forceRefresh)` was added to close.
 *
 * [nowMs] is injectable so expiry is testable without sleeping.
 */
class StreamUrlCache<V : Any>(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private class Entry<V>(val value: V, val storedAtMs: Long)

    private val mutex = Mutex()
    private val entries = mutableMapOf<String, Entry<V>>()

    /**
     * Returns the cached value for [key] if one is present and unexpired, otherwise runs [load] and
     * caches what it returns.
     *
     * [load] is **not** called under the lock: it performs network I/O that can take seconds, and
     * holding the mutex across it would serialise every unrelated lookup behind it. The cost is
     * that two callers racing on a cold key can both load — wasteful, never wrong, and far cheaper
     * than the alternative. A failed [load] (an exception, or whatever the caller treats as a
     * failure) is not cached: only a returned value is stored, so a transient failure cannot be
     * pinned in place for the whole TTL.
     */
    suspend fun get(key: String, forceRefresh: Boolean = false, load: suspend () -> V?): V? {
        if (!forceRefresh) {
            val hit = mutex.withLock { entries[key]?.takeIf { nowMs() - it.storedAtMs < ttlMs } }
            if (hit != null) return hit.value
        }
        val loaded = load() ?: return null
        mutex.withLock { entries[key] = Entry(loaded, nowMs()) }
        return loaded
    }

    /** Drops every entry. Called when the network changes — see the class doc. */
    suspend fun invalidateAll() = mutex.withLock { entries.clear() }

    /** How many unexpired entries are held. For tests and diagnostics. */
    suspend fun size(): Int = mutex.withLock {
        entries.count { nowMs() - it.value.storedAtMs < ttlMs }
    }

    companion object {
        /**
         * Ten minutes, matching the phone's `StreamInfoCache`. Long enough that reopening a video
         * is instant, short enough that a signed URL is unlikely to expire inside it on its own.
         */
        const val DEFAULT_TTL_MS: Long = 10 * 60 * 1000L
    }
}

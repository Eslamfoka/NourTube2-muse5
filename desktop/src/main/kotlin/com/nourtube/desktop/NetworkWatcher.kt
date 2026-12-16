package com.nourtube.desktop

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.NetworkInterface

/**
 * Notices when this PC's network changes underneath a running player, and throws away the stream
 * URLs that the change just killed.
 *
 * The phone had nothing watching the network at all before v1.15.0 — a VPN could connect mid-video
 * and the app would keep serving links signed against the old exit address for ten more minutes.
 * The desktop had the same hole plus no cache invalidation to call.
 *
 * There is no Windows equivalent of Android's `ConnectivityManager` callback available to a plain
 * JVM app without native bindings, so this polls. A [POLL_INTERVAL_MS] tick is cheap —
 * [NetworkInterface.getNetworkInterfaces] is a local syscall, not I/O — and the thing being caught
 * (a human toggling a VPN) happens on human timescales, so a few seconds' latency costs nothing.
 */
object NetworkWatcher {

    /**
     * Starts polling in [scope], calling [onChange] whenever the adapter set changes.
     *
     * The first reading is taken as the baseline and does **not** fire [onChange]: an app that has
     * just launched has nothing stale to discard, and firing here would clear a cache the user just
     * populated by opening a video.
     */
    fun start(scope: CoroutineScope, onChange: suspend () -> Unit) {
        scope.launch {
            var previous = currentFingerprint()
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                val current = currentFingerprint()
                if (current != previous) {
                    previous = current
                    onChange()
                }
            }
        }
    }

    /**
     * A snapshot of every live adapter, as a set of `name|displayName` strings.
     *
     * Never throws — an unreadable adapter list yields an empty set, which simply reads as "no
     * change" against the previous empty set rather than firing a spurious invalidation.
     */
    fun currentFingerprint(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            ?.filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
            ?.map { "${it.name}|${it.displayName}" }
            ?.toSet()
            ?: emptySet()
    }.getOrDefault(emptySet())

    /**
     * Four seconds. Fast enough that a video opened right after a VPN toggle gets fresh URLs,
     * slow enough to be invisible in CPU terms.
     */
    const val POLL_INTERVAL_MS: Long = 4_000L
}

/**
 * Whether [before] and [after] describe a different network — the decision [NetworkWatcher] makes
 * on every tick, pulled out so it can be tested without any adapters at all.
 *
 * An adapter appearing or disappearing both count: a VPN connecting adds a tunnel adapter, and a
 * VPN dropping removes one. Both invalidate the signed URLs, in opposite directions.
 */
fun networkChanged(before: Set<String>, after: Set<String>): Boolean = before != after

package com.nourtube.app.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import java.util.concurrent.atomic.AtomicLong

/**
 * Muse 5, team "solution 4": bound the player's own load retries by *consecutive failures with
 * no data arriving*, on top of the extraction/buffering recovery already in place.
 *
 * ## Why the default policy was not enough
 *
 * Media3's [DefaultLoadErrorHandlingPolicy] retries a failed load with backoff, and its retry
 * counting is per loadable: every new segment / chunk request starts its own error count. A CDN
 * that accepts the connection and then delivers nothing can therefore keep the player retrying
 * load after load — each individual load "only" failing a few times — while the user watches a
 * spinner and no `onPlayerError` ever fires. The buffering watchdog in `PlayerViewModel` is the
 * one owner of the switch-to-fallback decision; this policy deliberately does **not** switch
 * anything itself and starts no timer of its own. It only stops the silent retrying and surfaces
 * the failure as a player error, which that same watchdog/recovery path then handles.
 *
 * ## The rule
 *
 * Failures are counted across loads, not per segment. A failure only counts toward the cap when
 * no bytes arrived since the previous failure; any delivered data resets the streak, so a slow
 * connection that is still moving bytes is never cut off by this cap (the read timeout in
 * [MediaHttpFactory] is likewise a no-progress timeout, not a total-download deadline). After
 * [MAX_CONSECUTIVE_NO_DATA_FAILURES] consecutive no-data failures the load is not retried again.
 */

/** Consecutive load failures with zero bytes delivered between them before giving up the load. */
internal const val MAX_CONSECUTIVE_NO_DATA_FAILURES = 3

/**
 * A no-data streak older than this is forgotten: a failure long after the previous one (the user
 * opened another video minutes later) starts a fresh streak instead of inheriting a spent cap.
 */
internal const val NO_DATA_STREAK_RESET_MS = 90_000L

/** Total bytes the player's network data sources have delivered. Thread-safe; loads run off-main. */
internal class LoadProgressTracker {
    private val totalBytes = AtomicLong(0L)

    fun onBytes(count: Int) {
        if (count > 0) totalBytes.addAndGet(count.toLong())
    }

    fun snapshot(): Long = totalBytes.get()
}

/**
 * The pure decision: given the delivered-byte total at each failure, may the load retry?
 *
 * Kept free of Media3 types (same split as `classifyPlaybackFailure`) so the streak rules are
 * unit-testable on a plain JVM. [nowMs] is injected for the same reason.
 */
internal class ConsecutiveNoDataFailureGate(
    private val maxConsecutiveFailures: Int = MAX_CONSECUTIVE_NO_DATA_FAILURES,
    private val streakResetMs: Long = NO_DATA_STREAK_RESET_MS,
) {
    private var consecutiveNoDataFailures = 0
    private var bytesAtLastFailure: Long? = null
    private var lastFailureAtMs: Long? = null

    /**
     * Records one failed load attempt at which [bytesDelivered] bytes had arrived in total.
     * Returns true when another retry is allowed, false when the cap is spent and the failure
     * must surface instead of retrying silently.
     */
    @Synchronized
    fun onLoadFailure(bytesDelivered: Long, nowMs: Long): Boolean {
        val lastBytes = bytesAtLastFailure
        val lastAt = lastFailureAtMs
        val progressed = lastBytes != null && bytesDelivered > lastBytes
        val stale = lastAt == null || nowMs - lastAt > streakResetMs
        consecutiveNoDataFailures = if (progressed || stale) 1 else consecutiveNoDataFailures + 1
        bytesAtLastFailure = bytesDelivered
        lastFailureAtMs = nowMs
        return consecutiveNoDataFailures < maxConsecutiveFailures
    }
}

/**
 * [DefaultLoadErrorHandlingPolicy] backoff and non-retryable cases, plus the no-data cap above.
 * One instance per player (created in [MediaHttpFactory.mediaSourceFactory]) so the streak spans
 * every load that player makes — video and audio of a merged source included: bytes from either
 * track are progress.
 */
@UnstableApi
internal class NoDataCappedLoadErrorPolicy(
    private val progress: LoadProgressTracker,
    private val gate: ConsecutiveNoDataFailureGate = ConsecutiveNoDataFailureGate(),
    private val delegate: LoadErrorHandlingPolicy = DefaultLoadErrorHandlingPolicy(),
    private val nowMs: () -> Long = System::currentTimeMillis,
) : LoadErrorHandlingPolicy {

    override fun getMinimumLoadableRetryCount(dataType: Int): Int =
        delegate.getMinimumLoadableRetryCount(dataType)

    // Manager fix (Muse 1): media3 1.4.1's LoadErrorHandlingPolicy has a third abstract
    // member; the class as committed did not implement it and :player failed to compile.
    // Fallback selection is the delegate's business, unchanged.
    override fun getFallbackSelectionFor(
        fallbackOptions: LoadErrorHandlingPolicy.FallbackOptions,
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): LoadErrorHandlingPolicy.FallbackSelection? =
        delegate.getFallbackSelectionFor(fallbackOptions, loadErrorInfo)

    override fun getRetryDelayMsFor(
        loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo,
    ): Long {
        val retryDelayMs = delegate.getRetryDelayMsFor(loadErrorInfo)
        // Non-retryable failures (404/410, malformed container, ...) surface immediately and do
        // not spend the streak: they are already a final answer for this load.
        if (retryDelayMs == C.TIME_UNSET) return retryDelayMs
        return if (gate.onLoadFailure(progress.snapshot(), nowMs())) {
            retryDelayMs
        } else {
            C.TIME_UNSET
        }
    }
}

/** Delegating [DataSource] that reports every delivered byte to [progress]. */
@UnstableApi
internal class ProgressTrackingDataSource(
    private val upstream: DataSource,
    private val progress: LoadProgressTracker,
) : DataSource {

    override fun addTransferListener(transferListener: TransferListener) =
        upstream.addTransferListener(transferListener)

    override fun open(dataSpec: DataSpec): Long = upstream.open(dataSpec)

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val read = upstream.read(buffer, offset, length)
        progress.onBytes(read)
        return read
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() = upstream.close()
}

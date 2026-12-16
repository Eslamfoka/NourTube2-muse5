package com.nourtube.app

import com.nourtube.app.player.PlaybackCommands
import com.nourtube.app.player.PlayerConnection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/**
 * Listens, for the whole life of the process, for the two signals that mean "play the next queued
 * video": a video running to its end, and the media notification's ⏭.
 *
 * **v1.11.4 — why this exists.** Both signals are `MutableSharedFlow`s with `replay = 0`, emitted
 * with `tryEmit`. That combination **discards the value when nobody is collecting** — the buffer
 * exists to keep a slow *existing* subscriber from blocking the emitter, not to hold events for a
 * future one. (`PlaybackCommands`' own KDoc claimed the opposite; it has been corrected.) Until this
 * version the only collectors were two `LaunchedEffect`s inside `NourTubeApp`'s Compose scaffold, so
 * both signals existed only while a composition did.
 *
 * That is the wrong lifetime for this app. Playback deliberately outlives the UI here — background
 * audio, the mini-player, the popup player, notification transport controls — and `PlaybackService`
 * happily keeps going after Android has destroyed `MainActivity`, which EMUI does eagerly on the
 * owner's phone. Every video that finished after that point emitted into nothing, and the queue
 * simply stopped: *"I put a video in the queue list but after the running video finishes the next
 * one doesn't work."*
 *
 * Subscribing from `Application.onCreate` costs one coroutine per signal and creates nothing:
 * [PlayerConnection] is a cheap singleton (it holds a Context; the `MediaController` is only built
 * when something calls `connect()`), and [QueueAutoAdvancer] is behind a [Provider] so its half of
 * the graph — the stream resolver, watch history, resume positions — is not constructed during cold
 * start, which this app guards carefully (see `NourTubeApplication.onCreate`). It is built the first
 * time a video actually ends.
 */
@Singleton
class QueueAdvanceTrigger @Inject constructor(
    private val playerConnection: PlayerConnection,
    private val autoAdvancer: Provider<QueueAutoAdvancer>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var started = false

    /** The id the prefetch has already fired for, so it happens once per video. */
    private var lastPrefetchedForId: String? = null

    /** Idempotent: `Application.onCreate` is the only caller, but a second call must not double-subscribe. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            playerConnection.playbackEndedSignal().collect { autoAdvancer.get().onPlaybackEnded() }
        }
        scope.launch {
            PlaybackCommands.skipNext.collect { autoAdvancer.get().onPlaybackEnded() }
        }
        scope.launch { watchForPrefetch() }
    }

    /**
     * Resolves the next queued video slightly BEFORE the current one ends, so the advance itself is
     * a cache hit rather than a fresh YouTube extraction.
     *
     * The owner's report was *"if video finish and the queue next take also time"*: the extraction —
     * dominated by running YouTube's obfuscated `nsig` script through Rhino, which Android forces
     * into interpreted mode — was happening with the user already looking at a finished video. The
     * work is unavoidable; doing it while they are still watching is not.
     *
     * Polling rather than reacting to a position callback because [PlayerConnection] exposes
     * position as a plain getter, not a flow. It is cheap: two calls on an already-connected
     * `MediaController`, only while something is actually playing — `collectLatest` cancels the
     * inner loop the moment playback stops, so a paused or idle app polls nothing at all.
     *
     * Lives here, at process scope, for the reason v1.11.4 established: this app plays in the
     * background by design, and anything scoped to a composition stops existing exactly when it is
     * needed most.
     */
    private suspend fun watchForPrefetch() {
        playerConnection.isPlaying.collectLatest { playing ->
            if (!playing) return@collectLatest
            while (true) {
                val mediaId = playerConnection.currentMediaId()
                val shouldPrefetch = shouldPrefetchNext(
                    isPlaying = true,
                    positionMs = playerConnection.currentPositionMs(),
                    durationMs = playerConnection.durationMs(),
                    currentMediaId = mediaId,
                    lastPrefetchedForId = lastPrefetchedForId,
                )
                if (shouldPrefetch) {
                    // Marked BEFORE the call, not after: resolving is a network round trip, and the
                    // next poll would otherwise fire again while the first is still in flight.
                    lastPrefetchedForId = mediaId
                    autoAdvancer.get().prefetchNext()
                }
                delay(PREFETCH_POLL_INTERVAL_MS)
            }
        }
    }
}

/**
 * How often to check whether the current video is near its end.
 *
 * Five seconds is far finer than the 45s lead window it is looking for, so the prefetch lands with
 * plenty of margin, while being coarse enough that the cost is irrelevant — two getter calls on a
 * `MediaController` the app already holds.
 */
private const val PREFETCH_POLL_INTERVAL_MS = 5_000L

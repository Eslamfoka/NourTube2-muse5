package com.nourtube.app.player

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The one-way channel from [PlaybackService]'s media notification to whoever owns the play queue.
 *
 * The notification's ⏭ (v1.9.2) has to advance to the next queued video, but the queue is app-level
 * state (`:app`'s `PlayQueue`/`QueueAutoAdvancer`), and `:app` depends on `:player`, never the other
 * way round — the service cannot reach it. So the service just says "skip requested" here and the
 * app shell, which already collects [PlayerConnection.playbackEndedSignal] to auto-advance, collects
 * this too and runs the identical advance.
 *
 * A process singleton (like `:app`'s `QueuePlaybackController`) rather than an injected type: both
 * ends live in the same process, and the service is created by the system, not by whoever wants to
 * listen. `extraBufferCapacity = 1` with `tryEmit` keeps [requestSkipNext] from ever blocking the
 * service on a slow collector.
 *
 * **It does NOT hold a tap for a collector that isn't there yet.** With `replay = 0`, an emission
 * with no active subscriber is discarded — the buffer is there for slow subscribers, not future
 * ones. This KDoc claimed otherwise until v1.11.4, and `:app` acted on that claim by collecting
 * only from inside its Compose scaffold, so ⏭ (and the matching "video ended" signal on
 * [PlayerConnection.playbackEndedSignal]) did nothing whenever the Activity had been destroyed
 * under still-running background playback. The subscriber is now started from
 * `NourTubeApplication.onCreate` and lives as long as the process; anything else that listens here
 * must have at least that lifetime.
 */
object PlaybackCommands {

    private val _skipNext = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emits every time the notification's ⏭ is tapped. */
    val skipNext: Flow<Unit> = _skipNext.asSharedFlow()

    fun requestSkipNext() {
        _skipNext.tryEmit(Unit)
    }
}

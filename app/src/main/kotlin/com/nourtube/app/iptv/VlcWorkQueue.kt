package com.nourtube.app.iptv

import android.util.Log
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred

/**
 * Runs the libVLC calls that can block on the network, off the Android main thread.
 *
 * **The bug this exists for** (owner report, v1.15.1 build 85, Android 12 / HONOR VNE-N41):
 *
 * ```
 * android.app.ForegroundServiceDidNotStartInTimeException: Context.startForegroundService()
 *   did not then call Service.startForeground(): ServiceRecord{… .iptv.IptvPlaybackService}
 * ```
 *
 * `MediaPlayer.stop()`, `MediaPlayer.setMedia()` and `MediaPlayer.release()` are *synchronous* in
 * libVLC 3.x: each one joins the input/demux thread before returning. When the portal or the CDN
 * has stopped answering — the state the "The connection timed out" overlay reports — that thread is
 * sitting in a network read that `--http-reconnect`/`--http-continuous` keeps retrying, so those
 * calls block for tens of seconds.
 *
 * Every one of them used to run on the main thread. The fatal ordering was in the player screen's
 * `ON_STOP`: hand off to background audio with `ContextCompat.startForegroundService(…)`, then, on
 * the very next line, `mediaPlayer.stop()`. `IptvPlaybackService.onStartCommand` — the only place
 * `startForeground()` is called — is dispatched on that same main thread, so it could not run until
 * `stop()` returned. Android's 10-second foreground-start deadline expired first and it threw the
 * exception above into the main looper, killing the process. The same block is what put the
 * "NourTube isn't responding — wait / close" dialog on screen just before it.
 *
 * So the fix is not a bigger deadline or a placeholder notification (the service already posts its
 * notification first thing, and a watchdog would be stuck on the blocked thread too): it is to stop
 * blocking the main thread at all.
 *
 * One queue per MediaPlayer. Steps on a queue run one at a time, in order — libVLC needs stop before
 * release, and set-media before play — while separate players stay independent, so one dead stream
 * can't stall another player's teardown (four Multi-Screen cells share nothing but the engine).
 */
class VlcWorkQueue internal constructor(
    private val name: String,
    private val executor: Executor,
) {

    private val pending = ArrayDeque<Step>()
    private var draining = false
    private val outstanding = AtomicInteger(0)

    private class Step(val label: String, val block: () -> Unit)

    /**
     * True while a queued step is waiting or running — and therefore while `player.time`,
     * `player.length` and friends must not be touched from the main thread.
     *
     * Moving the blocking calls off main is only half the job: libVLC guards a player with one
     * lock, and `libvlc_media_player_stop`/`set_media` hold it for as long as they take to join the
     * demux thread and hand the hardware decoder back. A getter called meanwhile waits on that same
     * lock, which would put the freeze straight back on the main thread through the position poll.
     * The polls skip a tick instead; nothing on screen moves during a teardown anyway.
     */
    val isBusy: Boolean get() = outstanding.get() > 0

    /**
     * Queue one blocking libVLC call (or a short sequence of them) and return immediately.
     *
     * [label] names the step in the log if it throws; it is the only thing distinguishing a stuck
     * teardown from a stuck open when a report comes back from a device.
     */
    fun post(label: String, block: () -> Unit) {
        outstanding.incrementAndGet()
        synchronized(pending) {
            pending.addLast(Step(label, block))
            if (draining) return
            draining = true
        }
        executor.execute(::drain)
    }

    /**
     * Suspending form of [post]: queues [block] and resumes when it has actually run.
     *
     * Suspends the *coroutine*, never the thread — so a caller on the main dispatcher stays out of
     * the way while it waits. Used where something is timed from the moment libVLC really starts:
     * the player screen's stall watchdog would otherwise count 15 seconds of a *previous* stream's
     * teardown against the new one and report a timeout that never happened.
     *
     * Cancelling the caller does not cancel the step — a native call in flight cannot be taken back.
     */
    suspend fun await(label: String, block: () -> Unit) {
        val done = CompletableDeferred<Unit>()
        post(label) {
            try {
                block()
            } finally {
                done.complete(Unit)
            }
        }
        done.await()
    }

    private fun drain() {
        while (true) {
            val step = synchronized(pending) {
                pending.removeFirstOrNull() ?: run {
                    draining = false
                    return
                }
            }
            val startedAt = System.currentTimeMillis()
            // Teardown is best-effort by nature — every call site wrapped these in runCatching when
            // they ran inline. A native call that blows up must not strand what is queued behind it
            // (typically the release() that follows a stop()), or the player leaks for the session.
            runCatching(step.block).onFailure { log("$name: ${step.label} failed", it) }
            outstanding.decrementAndGet()
            // The evidence line for next time. A step over this threshold IS the freeze this class
            // exists to move off the main thread, so a report of "it went slow" can be checked
            // against `adb logcat -s IptvVlcWork` instead of reasoned about.
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed >= SLOW_STEP_MS) {
                log("$name: ${step.label} blocked for ${elapsed}ms", SlowStep(name, step.label, elapsed))
            }
        }
    }

    /**
     * Logging is itself best-effort. This class runs on a worker thread with no supervisor: an
     * exception escaping [drain] would kill the thread mid-queue and leave [draining] stuck true,
     * jamming every step behind it — a diagnostic that can strand a teardown is worse than none.
     */
    private fun log(message: String, error: Throwable) {
        runCatching { logger(message, error) }
    }

    /** Not thrown — carried to [logger] so a slow step logs with the same shape as a failure. */
    internal class SlowStep(name: String, label: String, elapsedMs: Long) :
        RuntimeException("$name: $label blocked for ${elapsedMs}ms")

    companion object {
        /** Substituted in unit tests, where `android.util.Log` is not mocked. */
        internal val DEFAULT_LOGGER: (String, Throwable) -> Unit = { message, error ->
            Log.w(IPTV_VLC_WORK_LOG_TAG, message, error)
        }

        internal var logger: (String, Throwable) -> Unit = DEFAULT_LOGGER

        /**
         * Shared, unbounded, daemon pool. Unbounded on purpose: a queue only occupies a thread while
         * a step is actually running, and the whole point is that a hung `stop()` must never make
         * another player wait. Threads are daemons so a stuck native call can't hold the process up.
         */
        private val pool: Executor = Executors.newCachedThreadPool { runnable ->
            Thread(runnable, "iptv-vlc").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
        }

        /** A fresh serial queue for one player. Remember it next to the MediaPlayer it drives. */
        fun forPlayer(name: String): VlcWorkQueue = VlcWorkQueue(name, pool)

        /** How long a single libVLC call has to take before it is worth a line in logcat. */
        internal const val SLOW_STEP_MS = 2_000L
    }
}

private const val IPTV_VLC_WORK_LOG_TAG = "IptvVlcWork"

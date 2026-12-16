package com.nourtube.app.player

import androidx.media3.common.Player

/**
 * What [PlaybackService] should do when its foreground-start deadline expires.
 *
 * @see foregroundStartOutcome
 */
enum class ForegroundStartOutcome {
    /** Media3 already took the service into the foreground. Nothing owed, nothing to do. */
    ALREADY_FOREGROUND,

    /**
     * Nothing is loaded to play. Post a placeholder to keep the `startForegroundService()` promise,
     * take it straight back down, and drop the started state.
     */
    RELEASE_AND_STOP,

    /**
     * Media is loaded, the user has just paused it. Keep the promise and come back out of the
     * foreground, but leave the service started — the session is still live and the user is one tap
     * from resuming it. Stopping here would be the crash fix quietly costing them their paused video
     * whenever they paused within the deadline of a start command.
     */
    RELEASE_ONLY,

    /**
     * The player is genuinely still starting (a slow stream that hasn't reached BUFFERING yet). Post
     * the placeholder to keep the promise, but leave the service up — Media3's own `startForeground`
     * replaces the placeholder as soon as playback lands.
     */
    HOLD_UNTIL_PLAYBACK_LANDS,
}

/**
 * Decides [PlaybackService]'s answer to an unanswered `startForegroundService()`, kept as a pure
 * function for the same reason [PlaybackEndedGuard] is: the rule is the part that has to be right,
 * and a `Service` + `MediaSessionService` + `ActivityManager` is not something a unit test can stand
 * up.
 *
 * The three inputs are exactly what the service can observe at the deadline:
 *
 * - [isPlaybackOngoing] — `MediaSessionService.isPlaybackOngoing()`, which reports whether Media3's
 *   own `MediaNotificationManager` has called `startForeground`. When true the promise is already
 *   kept and touching anything would only risk breaking it.
 * - [playWhenReady] / [playbackState] — Media3 goes foreground on `playWhenReady && (READY ||
 *   BUFFERING)`. A player that wants to play and is neither IDLE nor ENDED is on its way to that, so
 *   stopping the service would kill a slow-but-working start. An IDLE player has failed or has
 *   nothing loaded (the expired-stream-URL case that produced the original
 *   `ForegroundServiceDidNotStartInTimeException`) and an ENDED one has finished — both are done.
 *   A paused player with media still loaded is neither: it keeps the promise but keeps its session.
 *
 * Every branch except [ForegroundStartOutcome.ALREADY_FOREGROUND] posts the placeholder, because
 * that is the part that prevents the crash. What differs is only how much the service tears down
 * afterwards.
 */
fun foregroundStartOutcome(
    isPlaybackOngoing: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
): ForegroundStartOutcome = when {
    isPlaybackOngoing -> ForegroundStartOutcome.ALREADY_FOREGROUND
    playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED ->
        ForegroundStartOutcome.RELEASE_AND_STOP
    playWhenReady -> ForegroundStartOutcome.HOLD_UNTIL_PLAYBACK_LANDS
    else -> ForegroundStartOutcome.RELEASE_ONLY
}

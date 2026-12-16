package com.nourtube.app.player

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The rule behind v1.11.4's fix for `ForegroundServiceDidNotStartInTimeException`, which was killing
 * the app on the owner's Android 12 / HONOR phone.
 *
 * Media3 starts [PlaybackService] as a foreground service from places it does not guarantee to
 * follow up on — the media notification's ▶ is a `PendingIntent.getForegroundService`, and a
 * `START_STICKY` restart re-delivers a null intent — but only ever calls `startForeground()` when
 * playback actually reaches READY/BUFFERING. Every combination below is a start that has NOT been
 * answered by the deadline; what matters is that the service keeps the promise in all of them, and
 * only stands down when the promise is already kept.
 */
class ForegroundStartGuardTest {

    @Test
    fun `does nothing once Media3 has taken the service foreground`() {
        // The normal case by far: playback started, Media3 called startForeground within
        // milliseconds. Posting anything here would replace a real media notification with a blank.
        assertEquals(
            ForegroundStartOutcome.ALREADY_FOREGROUND,
            foregroundStartOutcome(isPlaybackOngoing = true, playWhenReady = true, playbackState = Player.STATE_READY),
        )
    }

    @Test
    fun `an idle player is the crash case and must be released, not waited on`() {
        // The reported crash, reconstructed: the notification outlived a video whose YouTube stream
        // URL had since expired, the user tapped play, prepare() failed straight back to IDLE, and
        // nothing was ever going to call startForeground. This is where the app used to die.
        assertEquals(
            ForegroundStartOutcome.RELEASE_AND_STOP,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = true, playbackState = Player.STATE_IDLE),
        )
    }

    @Test
    fun `a finished video is released rather than held`() {
        // playWhenReady stays true after a video runs out, so "wants to play" alone is not enough to
        // tell a working start from a dead one -- ENDED has to be excluded explicitly.
        assertEquals(
            ForegroundStartOutcome.RELEASE_AND_STOP,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = true, playbackState = Player.STATE_ENDED),
        )
    }

    @Test
    fun `a player the user just paused keeps its session`() {
        // Media3 leaves the foreground the instant playback pauses, so pausing inside the deadline
        // of any start command lands here. The promise still has to be kept -- but stopping the
        // service would make the crash fix cost the user their paused video, which is why this is a
        // separate outcome from RELEASE_AND_STOP rather than folded in with "not playing".
        assertEquals(
            ForegroundStartOutcome.RELEASE_ONLY,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = false, playbackState = Player.STATE_READY),
        )
        assertEquals(
            ForegroundStartOutcome.RELEASE_ONLY,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = false, playbackState = Player.STATE_BUFFERING),
        )
    }

    @Test
    fun `a slow but working start is held, not killed`() {
        // A stream that is still buffering past the deadline is a real playback attempt. Stopping
        // the service here would turn the crash fix into a "playback randomly dies" bug -- so this
        // one keeps the foreground promise AND leaves the service running.
        assertEquals(
            ForegroundStartOutcome.HOLD_UNTIL_PLAYBACK_LANDS,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = true, playbackState = Player.STATE_BUFFERING),
        )
    }

    @Test
    fun `an idle player is released even when it is not trying to play`() {
        // IDLE is "nothing loaded / preparation failed" whichever way playWhenReady happens to sit,
        // so both spellings of it must reach the same outcome.
        assertEquals(
            ForegroundStartOutcome.RELEASE_AND_STOP,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = false, playbackState = Player.STATE_IDLE),
        )
    }

    @Test
    fun `a sticky restart with no session at all is released`() {
        // PlaybackService passes STATE_IDLE when there is no session/player yet, which is what a
        // null-intent START_STICKY restart looks like: the process was killed while a foreground
        // start was outstanding, and the system still expects startForeground().
        assertEquals(
            ForegroundStartOutcome.RELEASE_AND_STOP,
            foregroundStartOutcome(isPlaybackOngoing = false, playWhenReady = false, playbackState = Player.STATE_IDLE),
        )
    }
}

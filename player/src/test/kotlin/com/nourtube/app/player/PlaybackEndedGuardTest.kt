package com.nourtube.app.player

import androidx.media3.common.Player
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackEndedGuardTest {

    @Test
    fun `fires exactly once on transition into STATE_ENDED`() {
        val guard = PlaybackEndedGuard()

        assertTrue(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `does not fire again while playbackState stays STATE_ENDED`() {
        val guard = PlaybackEndedGuard()
        guard.onPlaybackStateChanged(Player.STATE_ENDED)

        assertFalse(guard.onPlaybackStateChanged(Player.STATE_ENDED))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `fires again after leaving and re-entering STATE_ENDED`() {
        val guard = PlaybackEndedGuard()
        guard.onPlaybackStateChanged(Player.STATE_ENDED)

        guard.onPlaybackStateChanged(Player.STATE_READY)

        assertTrue(guard.onPlaybackStateChanged(Player.STATE_ENDED))
    }

    @Test
    fun `non-ended states never fire and reset the guard`() {
        val guard = PlaybackEndedGuard()

        assertFalse(guard.onPlaybackStateChanged(Player.STATE_IDLE))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_BUFFERING))
        assertFalse(guard.onPlaybackStateChanged(Player.STATE_READY))
    }

    // ---- Repeat-one vs. queue auto-advance (documented decision, Round 5 Task 8 review) ----

    /**
     * Pins the documented, intentional interaction between the settings sheet's "Repeat" toggle and
     * T3's queue auto-advance (see [PlayerViewModel.setRepeatEnabled]'s and
     * [PlayerConnection.setRepeatMode]'s class docs): `Player.REPEAT_MODE_ONE` is a Media3/ExoPlayer
     * guarantee -- trusted here, not re-verified, since this repo has no fake `Player`/Robolectric
     * harness capable of driving a real playback-state machine -- that the player loops the current
     * item indefinitely without ever transitioning into `Player.STATE_ENDED`. What *is* this
     * codebase's own responsibility, and what this test actually exercises, is [PlaybackEndedGuard]:
     * given a state stream that (per that guarantee) simply never reaches `STATE_ENDED` while
     * looping -- modeled here as repeated `STATE_READY`/`STATE_BUFFERING` cycles standing in for
     * "the video restarting under repeat-one" -- the guard must never report a transition into
     * `STATE_ENDED`, and therefore `PlayerScreen`'s `onPlaybackEnded` / `NourTubeApp.kt`'s
     * `libraryBridge.advanceToNext` (T3's queue auto-advance) never fires for as long as repeat
     * stays on. This is desired: an explicit user request to loop this video wins over an implicit
     * queue auto-advance.
     */
    @Test
    fun `never fires across a simulated repeat-one loop that never reaches STATE_ENDED`() {
        val guard = PlaybackEndedGuard()

        // Several loop iterations, each modeled as the state cycling READY -> BUFFERING -> READY
        // the way a repeat-one restart does -- STATE_ENDED never appears anywhere in this stream,
        // matching Player.REPEAT_MODE_ONE's documented behavior.
        repeat(3) {
            assertFalse(guard.onPlaybackStateChanged(Player.STATE_READY))
            assertFalse(guard.onPlaybackStateChanged(Player.STATE_BUFFERING))
            assertFalse(guard.onPlaybackStateChanged(Player.STATE_READY))
        }
    }
}

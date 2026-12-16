package com.nourtube.app.player

import androidx.media3.common.Player

/**
 * Tracks one-shot delivery of a "playback ended" signal off a raw `Player.Listener
 * .onPlaybackStateChanged` stream.
 *
 * [PlayerScreen]'s existing `DisposableEffect(connectedPlayer)` already attaches a
 * [Player.Listener] directly to the connected [Player] for duration tracking (see
 * `refreshDurationIfReady`) -- this guard slots into that same listener rather than introducing a
 * second, ViewModel-level observation path. A raw listener can in principle report the same state
 * more than once (or a caller could poll [Player.getPlaybackState] directly), so this guard --
 * not the listener itself -- is what guarantees [PlayerScreen]'s `onPlaybackEnded` callback fires
 * exactly once per transition into [Player.STATE_ENDED], never repeatedly while playback stays
 * ended. Any transition away from [Player.STATE_ENDED] resets it, so a later replay (e.g. the user
 * seeks back and lets it play through again) correctly fires once more next time playback ends.
 *
 * Documented, intentional consequence (Round 5 Task 8 review): when repeat is on
 * ([Player.REPEAT_MODE_ONE], see [PlayerViewModel.setRepeatEnabled]), the underlying player never
 * reaches [Player.STATE_ENDED] at all, so [onPlaybackStateChanged] correctly never returns `true`
 * for as long as repeat stays on -- meaning `onPlaybackEnded` (T3's queue auto-advance) never fires
 * either. An explicit user request to loop the current video wins over an implicit queue
 * auto-advance.
 */
class PlaybackEndedGuard {

    private var hasFiredForCurrentEndedRun = false

    /**
     * Feeds the latest `playbackState` from [Player.Listener.onPlaybackStateChanged]. Returns
     * `true` exactly once per transition into [Player.STATE_ENDED] -- `false` for every other
     * state, and for every repeat call while [Player.STATE_ENDED] persists.
     */
    fun onPlaybackStateChanged(playbackState: Int): Boolean {
        if (playbackState != Player.STATE_ENDED) {
            hasFiredForCurrentEndedRun = false
            return false
        }
        if (hasFiredForCurrentEndedRun) return false
        hasFiredForCurrentEndedRun = true
        return true
    }
}

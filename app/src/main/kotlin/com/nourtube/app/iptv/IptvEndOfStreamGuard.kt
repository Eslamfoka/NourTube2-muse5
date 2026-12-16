package com.nourtube.app.iptv

/**
 * How far short of the reported duration playback may stop and still count as a real ending.
 *
 * Containers commonly report a length a few seconds away from the last decodable frame, so an exact
 * `position == duration` test would misread genuine endings as interruptions. Thirty seconds
 * absorbs that without coming close to hiding a real cut-off: the owner's report was a two-hour
 * film stopping in the middle, which is three orders of magnitude outside this window.
 */
const val END_OF_STREAM_TOLERANCE_MS = 30_000L

/**
 * What libVLC's `EndReached` actually meant for this piece of content.
 *
 * @property clearsSavedPosition whether this outcome may delete the Continue Watching entry. Only a
 *   genuine completion may — see [IptvPlayerViewModel.onPlaybackEnded], which both removes the entry
 *   and latches a flag that stops `onStopped` from ever re-saving it.
 */
enum class IptvEndOfStream(val clearsSavedPosition: Boolean) {
    /** Playback reached the end of the movie/episode. Normal completion. */
    Completed(clearsSavedPosition = true),

    /** The stream ended before the content did — a dropped transfer, not an ending. */
    Interrupted(clearsSavedPosition = false),

    /** A live channel went away. No end to reach, no position to resume to. */
    LiveDropped(clearsSavedPosition = false),
}

/**
 * Decides what an `EndReached` event meant, from state the player already tracks.
 *
 * **Why this exists.** libVLC raises
 * [EndReached][org.videolan.libvlc.MediaPlayer.Event.EndReached] whenever its demuxer hits EOF on
 * the input, and a dropped HTTP transfer is indistinguishable from a real end at that level. Xtream
 * VOD is served as progressive HTTP, so a portal idle-timeout, a Wi-Fi/mobile handover or a
 * connection cap all surface as the same event as the closing credits. The player screen used to
 * treat every non-live `EndReached` as completion, which announced
 * `Finished playing "<title>"` over a film that was still running — and, worse, deleted the
 * viewer's saved position on the way out, so reopening it started from zero.
 *
 * The evidence to tell the two apart was already being collected and thrown away: the screen polls
 * `time` and `length` into its own state every 500ms. This function is the rule that reads them.
 *
 * Pure and total by design, for the same reason as
 * [ForegroundStartGuard][com.nourtube.app.player.foregroundStartOutcome] and
 * [PlaybackEndedGuard][com.nourtube.app.player.PlaybackEndedGuard]: a libVLC `MediaPlayer` is not
 * something a unit test can stand up, so the decision lives somewhere a test can reach it.
 *
 * @param positionMs the last polled playback position. Deliberately NOT read live from the player
 *   inside the event callback — libVLC is already tearing the media down by then and reports 0 or
 *   -1. Up to 500ms stale is correct here; "wrong by an entire film" is what this replaces.
 * @param durationMs the last polled duration, or <= 0 if libVLC never reported one.
 */
fun iptvEndOfStreamOutcome(
    isLiveChannel: Boolean,
    isSeekable: Boolean,
    positionMs: Long,
    durationMs: Long,
): IptvEndOfStream = when {
    isLiveChannel -> IptvEndOfStream.LiveDropped

    // Catch-up windows are a seekable kind that carries no saved position, and non-seekable content
    // reports no position at all: there is nothing to protect and nothing to resume to, so the
    // pre-existing "it ended" behaviour is still the right one.
    !isSeekable -> IptvEndOfStream.Completed

    // No duration means no way to prove the content finished. Erring toward Interrupted costs one
    // tap on Back when a film really did end; erring the other way costs the viewer their place in
    // it. Only one of those is recoverable by the person holding the phone.
    durationMs <= 0L -> IptvEndOfStream.Interrupted

    positionMs >= durationMs - END_OF_STREAM_TOLERANCE_MS -> IptvEndOfStream.Completed

    else -> IptvEndOfStream.Interrupted
}

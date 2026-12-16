package com.nourtube.app.player

import androidx.media3.common.Player
import com.nourtube.app.core.model.SubtitleTrack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

/**
 * UI-side abstraction over the connection to [PlaybackService]'s [androidx.media3.session.MediaSession].
 *
 * The ViewModel and Composable layer talk only to this interface — never to `ExoPlayer` or
 * `MediaController` directly — so that playback can keep running in [PlaybackService] independent
 * of this connection's lifecycle (e.g. background playback), and so tests can substitute a fake.
 */
interface PlayerConnection {

    /** Whether the underlying player is currently playing. */
    val isPlaying: StateFlow<Boolean>

    /**
     * Whether this connection currently holds a live [androidx.media3.session.MediaController]
     * connection to [PlaybackService]'s session -- `true` once [connect] establishes it, `false`
     * before that and again if the underlying session is torn down out from under this connection
     * (e.g. Media3's `MediaSessionService.onTaskRemoved()` default `pauseAllPlayersAndStopSelf()`
     * when the app's task is swiped from Recents while nothing is playing -- see
     * [MediaControllerPlayerConnection]'s `onDisconnected` listener doc).
     *
     * Exists for long-lived consumers that hold onto [player]'s reference directly instead of
     * re-reading it on every access -- [com.nourtube.app.popup.PopupPlayerService] hands the
     * `Player` straight to a `PlayerView` once at show time, so it needs an explicit signal to
     * notice the session dying underneath it and tear itself down, rather than freezing silently
     * on the last frame.
     */
    val isConnected: StateFlow<Boolean>

    /**
     * What the session is currently playing, or `null` when nothing is loaded/live (never
     * connected, stopped via [stop], or the current item has run to [Player.STATE_ENDED]/reset to
     * [Player.STATE_IDLE]). Reactive so app-level UI can appear/disappear as playback starts and
     * stops -- Round 6 Task 6's in-app mini-player is the consumer: it shows this video's
     * thumbnail/title/channel above the nav bar whenever the user is off the full player screen but
     * something is still playing, and reopens the player on tap (a reattach, since the session
     * keeps running). Driven off the same [MediaController] listeners that back [isPlaying].
     */
    val nowPlaying: StateFlow<NowPlaying?>

    /** The connected [Player] instance, or `null` until [connect] has completed. */
    val player: Player?

    /** Connects to [PlaybackService], creating the [Player] if not already connected. */
    suspend fun connect()

    /**
     * Sets and starts playback of [streamUrl] for [videoId], with [title] and [channelName] as
     * media metadata ([title] -> [androidx.media3.common.MediaMetadata.title], [channelName] ->
     * [androidx.media3.common.MediaMetadata.artist]) -- this is what the Media3 media-session
     * notification renders as its title and subtitle line, instead of the raw [videoId] (Round 6
     * Task 5). [videoId] is stamped onto the underlying media item as its media ID (see
     * [MediaControllerPlayerConnection]'s `buildMediaItem`) so a later caller can ask
     * [currentMediaId] "is this same video already loaded?" -- the reattach check
     * [PlayerViewModel.init] uses to tell "leave and come back to the same video" apart from "open
     * a different video", fixed by Round 5 Task 9's review (the Critical finding: every open used
     * to restart playback from zero, even a reattach to a still-running session). [subtitles], when
     * non-empty, are attached to the media item as selectable text tracks (off by default) -- see
     * [selectSubtitle] to turn one on.
     *
     * [startPositionMs] is where playback begins — the saved resume position, or 0 to start at the
     * beginning. **Every caller that starts a video must pass it** (v1.9.3). It used to be applied
     * by the player screen alone, as a `seekTo` issued *after* this call, which meant the two
     * `:app` entry points that start a stream themselves — background/popup playback and queue
     * auto-advance — always began at zero. Worse, once they had, the player screen saw the video
     * already live on the session, took its "reattach, don't restart" path, and never applied the
     * resume either: the owner's "I closed the app, opened the video again and it started from the
     * beginning". Handing the position to `setMediaItem` also removes the flash of frame 0 the
     * seek-after-play ordering left behind.
     */
    fun playStream(
        streamUrl: String,
        videoId: String,
        title: String,
        channelName: String = "",
        subtitles: List<SubtitleTrack> = emptyList(),
        startPositionMs: Long = 0L,
    )

    /**
     * Switches the currently playing media to [streamUrl] (a different quality of the same video)
     * while preserving playback position and play/pause state -- used by the quality selector.
     * [subtitles] are re-attached the same way [playStream] attaches them, since replacing the
     * media item also replaces its subtitle configurations.
     */
    fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack> = emptyList())

    /**
     * Sets the playback speed (e.g. `1f` = normal, `1.5f` = 1.5x). Like [setVolume]/
     * [setVideoTrackDisabled], this is a *player-level* [Player.getPlaybackParameters] setting on
     * the singleton session player -- see [getPlaybackSpeed]'s doc for the reset-on-fresh-open/
     * sync-on-reattach handling [PlayerViewModel.init] gives it.
     */
    fun setPlaybackSpeed(speed: Float)

    /**
     * Selects the text track for [languageCode] (matching [SubtitleTrack.languageCode]), or turns
     * captions off entirely when [languageCode] is `null`.
     */
    fun selectSubtitle(languageCode: String?)

    /** Pauses playback. */
    fun pause()

    /**
     * Stops playback and clears the loaded media item entirely, so the session becomes empty:
     * [nowPlaying] flips to `null` and the Media3 media notification is dismissed. Backs Round 6
     * Task 6's mini-player "close" (✕) button -- unlike [pause] (which leaves the video loaded and
     * resumable, mini-player still showing), this is the honest "get rid of it" action, mirroring
     * [com.nourtube.app.popup.PopupPlayerService]'s Close button semantics for the popup.
     */
    fun stop()

    /**
     * Resumes playback if paused -- the counterpart to [pause]. Exists for
     * [com.nourtube.app.VideoActionsViewModel]'s reattach path (this review's Important finding
     * 1): when the options sheet's "Start playing in the background"/"Start playing in a popup"
     * entries are tapped for a video that's already loaded on the connected session (see
     * [currentMediaId]/[isIdleOrEnded]), skipping [playStream] avoids restarting it from zero, but
     * a *paused* video still needs to actually resume -- this does that without touching the media
     * item at all, unlike [playStream].
     */
    fun play()

    /**
     * Loops the current video ([Player.REPEAT_MODE_ONE]) when [enabled], otherwise turns repeat off
     * ([Player.REPEAT_MODE_OFF]) -- backs the settings sheet's "Repeat" toggle.
     *
     * [Player.REPEAT_MODE_ONE] never transitions the player into [Player.STATE_ENDED], so `enabled
     * = true` inherently (and, per a Round 5 Task 8 review decision, intentionally) blocks T3's
     * queue auto-advance for as long as repeat stays on -- see
     * [PlayerViewModel.setRepeatEnabled]'s doc for the full rationale.
     */
    fun setRepeatMode(enabled: Boolean)

    /**
     * Sets player volume directly (`0f` = muted, `1f` = full) -- backs the settings sheet's "Sound"
     * toggle. A *player-level* [Player.getTrackSelectionParameters]-adjacent setting on the
     * singleton session player, same category as [setPlaybackSpeed]/[setVideoTrackDisabled]: it
     * persists across [playStream]'s `setMediaItem` and across a [PlayerViewModel] being
     * destroyed/recreated, which is why [PlayerViewModel.init] resets it to `1f` on every fresh
     * video open and syncs [PlayerViewModel.isMuted] from [getVolume] on a reattach, instead of
     * either leaking across videos or being silently "remembered" by anything outside this one
     * mechanism.
     *
     * **Correction (this review):** an earlier version of this doc claimed [setPlaybackSpeed] had
     * a "persisted-elsewhere counterpart" that made this comparatively session-only -- that was
     * never true; nothing reset speed either, until this review's Critical finding fixed it to
     * match this method's own reset-on-fresh-open/sync-on-reattach handling exactly.
     */
    fun setVolume(volume: Float)

    /**
     * Disables (`disabled = true`) or re-enables (`false`) the video track via
     * [Player.getTrackSelectionParameters]/[Player.setTrackSelectionParameters] -- the same
     * mechanism [selectSubtitle] already uses for the text track type, applied to the video track
     * type instead. Backs the "Music player" (audio-only) toggle ([PlayerViewModel.setMusicPlayerMode]):
     * with the video track disabled, Media3 stops selecting/decoding/rendering the video renderer
     * entirely (a real CPU/battery saving), while the audio track keeps playing uninterrupted
     * through the same [PlaybackService] session -- this never touches [playStream]/[pause].
     *
     * **Known limitation, documented rather than silently claimed away:** this app's streams are
     * progressive/muxed -- video and audio interleaved in one file (see `NewPipeStreamResolver`'s
     * class doc for why: no DASH adaptive-set merging is implemented). Disabling the video track
     * this way stops decode/render work, but does **not** reduce the network bytes already being
     * fetched for that one file, unlike it would for a genuinely adaptive (DASH) source with
     * separate video/audio representations. It is still the correct, real mechanism the task calls
     * for (as opposed to only hiding the UI surface), just not a network-bandwidth saving on top of
     * the CPU/battery one in this codebase's current stream architecture.
     */
    fun setVideoTrackDisabled(disabled: Boolean)

    /**
     * The media ID of whatever [MediaItem][androidx.media3.common.MediaItem] is currently loaded
     * on the connected session (the [videoId] a prior [playStream] call was given), or `null` if
     * nothing is loaded yet (never connected, or connected but idle).
     *
     * Paired with [isIdleOrEnded] by [PlayerViewModel.init]'s reattach check -- see [playStream]'s
     * doc for why this exists (Round 5 Task 9 review, Critical finding).
     */
    fun currentMediaId(): String?

    /**
     * Whether the connected session has no playable media loaded, or has run off the end of the
     * current item ([Player.STATE_IDLE] / [Player.STATE_ENDED]) -- `true` means [currentMediaId]
     * can't be trusted as "this video is actually live/resumable right now" even if it happens to
     * match. `true` when not yet connected.
     *
     * Named for what it reports, not for the check it enables, so it reads correctly at every call
     * site (`!isIdleOrEnded()` in [PlayerViewModel.init]'s reattach check, but potentially other
     * uses later).
     */
    fun isIdleOrEnded(): Boolean

    /**
     * The player's current volume (`0f`..`1f`), the counterpart getter to [setVolume]. Lets
     * [PlayerViewModel.init]'s reattach path sync [PlayerViewModel.isMuted] from whatever the
     * *already-connected* session's volume actually is (e.g. a mute set before backgrounding),
     * instead of assuming unmuted -- the Round 5 Task 8 fix's "single authoritative reset point" in
     * `init` only fires for a genuinely fresh video now, so this is what keeps the T8 UI/state
     * agreement holding for a reattach too.
     */
    fun getVolume(): Float

    /**
     * Whether the video track is currently disabled on the connected session, the counterpart
     * getter to [setVideoTrackDisabled] -- same role [getVolume] plays for [setVolume]. Like
     * volume, video-track-disabled is a *player-level* [Player.getTrackSelectionParameters]
     * setting on the singleton session player: it persists across [playStream]'s `setMediaItem`
     * and across a [PlayerViewModel] being destroyed/recreated, so it needs the same
     * sync-on-reattach / reset-on-fresh-open handling [getVolume] gets. Lets
     * [PlayerViewModel.init]'s reattach path sync [PlayerViewModel.isMusicPlayerMode] from whatever
     * the *already-connected* session's track-disabled state actually is (e.g. Music player mode
     * left on before backgrounding), instead of assuming enabled -- see Round 5 Task 9's fix-pass
     * re-review, remaining Important finding.
     */
    fun isVideoTrackDisabled(): Boolean

    /**
     * The player's current playback speed multiplier (e.g. `1f` = normal, `2f` = 2x), the
     * counterpart getter to [setPlaybackSpeed] -- same role [getVolume] plays for [setVolume].
     * Like volume and video-track-disabled, playback speed is a *player-level*
     * [Player.getPlaybackParameters] setting on the singleton session player: it persists across
     * [playStream]'s `setMediaItem` and across a [PlayerViewModel] being destroyed/recreated, so
     * it needs the exact same sync-on-reattach / reset-on-fresh-open handling [getVolume]/
     * [isVideoTrackDisabled] get -- this review's Critical finding: speed was the one player-level
     * singleton setting T9's reset/sync pass never got around to. Lets [PlayerViewModel.init]'s
     * reattach path sync [PlayerControlsUiState.speed] from whatever the *already-connected*
     * session's actual speed is (e.g. 2x set via the T7 speed chip, or a T8 hold-speed gesture,
     * before backgrounding), instead of assuming `1f`.
     *
     * Default `1f` when not connected, matching [Player.getPlaybackParameters]'s own default
     * speed.
     */
    fun getPlaybackSpeed(): Float

    /**
     * Seeks the connected session to [positionMs] (Round 9 resume-on-rewatch). Default no-op so
     * test fakes need no update; the real [MediaControllerPlayerConnection] overrides it. Safe to
     * call right after [playStream] -- Media3 applies it as the start position once prepared.
     */
    fun seekTo(positionMs: Long) {}

    /** Current playback position in ms (Round 9). Default 0 for fakes; real impl reads the controller. */
    fun currentPositionMs(): Long = 0

    /** Current media duration in ms, or 0 if unknown (Round 9). Default 0 for fakes. */
    fun durationMs(): Long = 0

    /**
     * Emits once each time playback runs to its natural end ([Player.STATE_ENDED]). Round 20: drives
     * queue auto-advance from an APP-scoped collector that outlives the player screen — the old
     * trigger lived inside the player composable + a player-back-stack-scoped coroutine, so a video
     * ending while the user had browsed away (mini-player) never advanced, and an advance racing the
     * screen being torn down could be cancelled. This signal fixes that "sometimes the next video
     * plays, sometimes not" intermittency. Default empty for test fakes.
     *
     * **The collector must outlive the UI.** This is a `replay = 0` hot flow: an end that happens
     * with nobody subscribed is gone, not queued. Round 20's collector lived in the Compose scaffold,
     * which is not long enough — playback here routinely continues after Android has destroyed the
     * Activity. Since v1.11.4 the subscriber is `:app`'s `QueueAdvanceTrigger`, started from
     * `Application.onCreate`.
     */
    fun playbackEndedSignal(): Flow<Unit> = emptyFlow()

    /**
     * Emits when the underlying player fails to play what it was given — a failure that happens
     * *after* extraction already succeeded.
     *
     * **This whole stage used to be silent.** `onPlayerError` was not implemented anywhere in the
     * app before v1.15.0, so a video that resolved fine and then refused to play produced no
     * message, no log line and nothing to retry into. The player just sat there.
     *
     * The failure that made this matter is the VPN one: YouTube signs `googlevideo` URLs against
     * the exit address that requested them, so a stream resolved before a tunnel came up is
     * answered with 403 when the player fetches it afterwards. The emitted
     * [com.nourtube.app.core.common.NetworkFailureKind] is what tells that apart from a timeout,
     * a dead connection, or a genuinely missing file.
     *
     * Same hot-flow contract as [playbackEndedSignal]: `replay = 0`, so a failure with nobody
     * subscribed is gone rather than queued. The player screen subscribes while it is open, which
     * is the only place this is shown.
     */
    fun playbackFailureSignal(): Flow<PlaybackFailure> = emptyFlow()

    /**
     * Muse 5: true while the player sits in STATE_BUFFERING. A stream URL the CDN throttles
     * or refuses slowly may never raise onPlayerError — it just buffers forever — so the
     * player screen needs this signal to run a buffering watchdog. Default false for fakes.
     */
    val isBuffering: StateFlow<Boolean> get() = MutableStateFlow(false)

    /**
     * Resumes playback if (and only if) it was auto-paused by an audio-focus LOSS — i.e. another
     * app (Facebook, a call, another player) took the audio output while we were playing (Round
     * 15). Called when the user returns to the app, so their video picks back up without a manual
     * tap. A user-initiated pause is respected and NOT resumed. Default no-op for fakes.
     */
    fun resumeIfPausedByAudioFocusLoss() {}
}

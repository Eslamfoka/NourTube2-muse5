package com.nourtube.app.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.nourtube.app.core.model.SubtitleTrack
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.guava.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real [PlayerConnection] backed by a [MediaController] connected to [PlaybackService]'s session.
 */
@Singleton
class MediaControllerPlayerConnection @Inject constructor(
    @ApplicationContext private val context: Context,
) : PlayerConnection {

    private var controller: MediaController? = null

    /**
     * The title of the media item currently playing, cached here so [switchVariant] (which has no
     * title of its own -- it's only ever given a new stream URL for the *same* video) can carry it
     * over onto the rebuilt [MediaItem] instead of losing the title on a quality switch.
     */
    private var currentTitle: String = ""

    /**
     * The channel/uploader name of the media item currently playing, cached here for the same
     * reason [currentTitle] is: [switchVariant] rebuilds the [MediaItem] from scratch and would
     * otherwise drop the artist metadata (the notification's subtitle line) on a quality switch.
     */
    private var currentChannelName: String = ""

    /**
     * The video ID of the media item currently playing, cached here for the same reason
     * [currentTitle] is: [switchVariant] rebuilds the [MediaItem] from scratch (a fresh
     * [MediaItem.Builder]) and would otherwise drop the media ID [playStream] stamped on it,
     * breaking [currentMediaId] the moment a quality switch happens.
     */
    private var currentVideoId: String? = null

    /**
     * True while playback is paused because another app took audio focus (Round 15) — set by the
     * listener below (Media3 reports the pause with reason AUDIO_FOCUS_LOSS), cleared by any other
     * playWhenReady change (a user play/pause overrides it) and by [resumeIfPausedByAudioFocusLoss].
     */
    @Volatile
    private var pausedByFocusLoss = false

    private val _isPlaying = MutableStateFlow(false)
    override val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    override val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _nowPlaying = MutableStateFlow<NowPlaying?>(null)
    override val nowPlaying: StateFlow<NowPlaying?> = _nowPlaying.asStateFlow()

    // Round 20: emits once per genuine transition into STATE_ENDED (armed-flag guard below), so the
    // app-level collector advances the queue exactly once per finished video — never repeatedly
    // while it stays ended, and never while REPEAT_MODE_ONE keeps it from ever reaching STATE_ENDED.
    private val _playbackEnded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override fun playbackEndedSignal(): Flow<Unit> = _playbackEnded.asSharedFlow()

    private val _playbackFailure = MutableSharedFlow<PlaybackFailure>(extraBufferCapacity = 1)
    private val _isBuffering = MutableStateFlow(false)
    override val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()
    override fun playbackFailureSignal(): Flow<PlaybackFailure> = _playbackFailure.asSharedFlow()

    @Volatile
    private var playbackEndArmed = true

    override val player: Player?
        get() = controller

    override suspend fun connect() {
        if (controller != null) return
        val sessionToken = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val newController = MediaController.Builder(context, sessionToken)
            .setListener(object : MediaController.Listener {
                // Without this, a disconnected session (PlaybackService stopped/killed, or the
                // session otherwise torn down) would leave `controller` pointing at a dead
                // MediaController forever: connect()'s early-return above only rebuilds when
                // `controller == null`, so a subsequent connect() call would be a permanent no-op.
                // Clearing the cache here lets the next connect() actually establish a fresh
                // connection instead. Also flips isConnected false so any long-lived consumer
                // holding the old Player directly (see isConnected's doc -- PopupPlayerService)
                // finds out the session died instead of freezing on it silently.
                override fun onDisconnected(controller: MediaController) {
                    this@MediaControllerPlayerConnection.controller = null
                    _isPlaying.value = false
                    _isConnected.value = false
                }
            })
            .buildAsync()
            .await()
        newController.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }

            // Keep nowPlaying in sync with the session for the mini-player (Round 6 Task 6): a new
            // video (or a switchVariant rebuild) fires onMediaItemTransition; running off the end
            // (STATE_ENDED) or a stop()/reset (STATE_IDLE) fires onPlaybackStateChanged. Both just
            // recompute from the controller's current item + state via refreshNowPlaying().
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshNowPlaying()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _isBuffering.value = playbackState == Player.STATE_BUFFERING
                refreshNowPlaying()
                // Fire the app-level auto-advance signal once per transition INTO ended.
                if (playbackState == Player.STATE_ENDED) {
                    if (playbackEndArmed) {
                        playbackEndArmed = false
                        _playbackEnded.tryEmit(Unit)
                    }
                } else {
                    playbackEndArmed = true
                }
            }

            /**
             * The stage that used to fail silently.
             *
             * Media3 reports a load failure here and then sits in `STATE_IDLE` forever. Nothing in
             * the app implemented this callback before v1.15.0, so the user saw a player that
             * never started and there was no log line to debug from afterwards. Now the failure is
             * classified (see [classifyPlaybackFailure]) and both logged and forwarded to whoever
             * is watching the player screen.
             */
            override fun onPlayerError(error: PlaybackException) {
                val failure = playbackFailure(error)
                Log.w(
                    "NourTubePlayback",
                    "playback failed: ${failure.kind} — errorCode=${failure.errorCode} ${error.message.orEmpty().take(160)}",
                )
                _playbackFailure.tryEmit(failure)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                pausedByFocusLoss = !playWhenReady &&
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
            }
        })
        controller = newController
        _isConnected.value = true
        refreshNowPlaying()
    }

    /**
     * Recomputes [nowPlaying] from the connected [controller]'s current media item and playback
     * state: a loaded item that isn't idle/ended becomes a [NowPlaying] snapshot (id + the T5
     * title/channel metadata); anything else (no controller, no item, idle, or ended) becomes
     * `null` so the mini-player hides. The single source of truth for the flow, called from the
     * listeners above and after [connect]/[stop].
     */
    private fun refreshNowPlaying() {
        val activeController = controller
        val item = activeController?.currentMediaItem
        val state = activeController?.playbackState
        _nowPlaying.value = if (item != null && state != Player.STATE_IDLE && state != Player.STATE_ENDED) {
            NowPlaying(
                videoId = item.mediaId,
                title = item.mediaMetadata.title?.toString().orEmpty(),
                channelName = item.mediaMetadata.artist?.toString().orEmpty(),
            )
        } else {
            null
        }
    }

    override fun playStream(
        streamUrl: String,
        videoId: String,
        title: String,
        channelName: String,
        subtitles: List<SubtitleTrack>,
        startPositionMs: Long,
    ) {
        val activeController = controller ?: return
        currentTitle = title
        currentChannelName = channelName
        currentVideoId = videoId
        // The startPositionMs overload, exactly as switchVariant uses it below: playback begins at
        // the resume point instead of starting at zero and being seeked afterwards.
        activeController.setMediaItem(
            buildMediaItem(streamUrl, videoId, title, channelName, subtitles),
            startPositionMs.coerceAtLeast(0L),
        )
        activeController.prepare()
        activeController.play()
        // Set eagerly (rather than waiting for onMediaItemTransition) so the mini-player reflects
        // the new video immediately; the listener keeps it correct through later transitions/ends.
        _nowPlaying.value = NowPlaying(videoId, title, channelName)
    }

    /**
     * Replaces the current media item's URI with [streamUrl] (a different quality of the same
     * video) via [Player.setMediaItem]'s `startPositionMs` overload, so playback resumes at
     * [Player.getCurrentPosition] rather than restarting from zero. Media3 always requires a fresh
     * [Player.prepare] after [Player.setMediaItem] (it resets to `STATE_IDLE`); [Player.isPlaying]
     * is captured beforehand and explicitly restored afterward (rather than relying on
     * `playWhenReady` implicitly carrying over) so the switch can't silently start playback that
     * was paused, or leave playback paused that should have kept playing.
     *
     * This flows through [controller] (the [MediaController] connected to [PlaybackService]'s
     * session) exactly like every other playback command here -- the actual [Player]/[MediaItem]
     * live in the service, not in this UI-side connection.
     */
    override fun switchVariant(streamUrl: String, subtitles: List<SubtitleTrack>) {
        val activeController = controller ?: return
        val positionMs = activeController.currentPosition
        val wasPlaying = activeController.isPlaying
        activeController.setMediaItem(
            buildMediaItem(streamUrl, currentVideoId.orEmpty(), currentTitle, currentChannelName, subtitles),
            positionMs,
        )
        activeController.prepare()
        if (wasPlaying) activeController.play() else activeController.pause()
    }

    override fun setPlaybackSpeed(speed: Float) {
        controller?.setPlaybackSpeed(speed)
    }

    /**
     * Selects (or clears) the preferred text-track language via [Player.getTrackSelectionParameters]/
     * [Player.setTrackSelectionParameters] rather than rebuilding the media item -- the
     * Media3-recommended way to change which already-attached subtitle track is active, and (unlike
     * [switchVariant]) doesn't need to touch playback position/state at all.
     */
    override fun selectSubtitle(languageCode: String?) {
        val activeController = controller ?: return
        val current = activeController.trackSelectionParameters
        activeController.trackSelectionParameters = if (languageCode == null) {
            current.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        } else {
            current.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage(languageCode)
                .build()
        }
    }

    override fun pause() {
        controller?.pause()
    }

    override fun play() {
        controller?.play()
    }

    override fun resumeIfPausedByAudioFocusLoss() {
        if (!pausedByFocusLoss) return
        pausedByFocusLoss = false
        controller?.play()
    }

    override fun stop() {
        val activeController = controller ?: return
        activeController.stop()
        activeController.clearMediaItems()
        // clearMediaItems() leaves no current item, so refreshNowPlaying() would null it anyway --
        // set it explicitly too so the mini-player hides synchronously with the tap, not only once
        // the listener callback lands.
        _nowPlaying.value = null
    }

    override fun setRepeatMode(enabled: Boolean) {
        controller?.repeatMode = if (enabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    override fun setVolume(volume: Float) {
        controller?.volume = volume
    }

    override fun setVideoTrackDisabled(disabled: Boolean) {
        val activeController = controller ?: return
        val current = activeController.trackSelectionParameters
        activeController.trackSelectionParameters =
            current.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled).build()
    }

    override fun currentMediaId(): String? = controller?.currentMediaItem?.mediaId

    override fun isIdleOrEnded(): Boolean {
        val state = controller?.playbackState ?: return true
        return state == Player.STATE_IDLE || state == Player.STATE_ENDED
    }

    override fun getVolume(): Float = controller?.volume ?: 1f

    override fun isVideoTrackDisabled(): Boolean {
        val activeController = controller ?: return false
        return activeController.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)
    }

    override fun getPlaybackSpeed(): Float = controller?.playbackParameters?.speed ?: 1f

    override fun seekTo(positionMs: Long) {
        controller?.seekTo(positionMs)
    }

    override fun currentPositionMs(): Long = controller?.currentPosition ?: 0L

    override fun durationMs(): Long {
        val duration = controller?.duration ?: 0L
        // Media3 reports C.TIME_UNSET (a large negative) before the media is prepared.
        return if (duration > 0L) duration else 0L
    }

    private fun buildMediaItem(streamUrl: String, videoId: String, title: String, channelName: String, subtitles: List<SubtitleTrack>): MediaItem {
        val builder = MediaItem.Builder()
            .setMediaId(videoId)
            .setUri(streamUrl)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(channelName)
                    .build(),
            )
        if (streamUrl.contains(".m3u8") || streamUrl.contains("/hls_")) {
            builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
        }
        if (subtitles.isNotEmpty()) {
            builder.setSubtitleConfigurations(subtitles.map(::toSubtitleConfiguration))
        }
        return builder.build()
    }

    private fun toSubtitleConfiguration(track: SubtitleTrack): MediaItem.SubtitleConfiguration =
        MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
            .setMimeType(toMedia3SubtitleMimeType(track.mimeType))
            .setLanguage(track.languageCode)
            .setLabel(track.languageName)
            .build()
}

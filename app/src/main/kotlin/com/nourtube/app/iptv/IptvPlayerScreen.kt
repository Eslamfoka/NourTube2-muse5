package com.nourtube.app.iptv

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.annotation.StringRes
import com.nourtube.app.core.ui.text.asString
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.core.common.cleanProviderName

/**
 * UI-side playback status for the overlays (buffering spinner / error + retry / finished /
 * interrupted).
 *
 * [Interrupted] is deliberately distinct from both [Finished] and [Error]: the stream ended before
 * the content did, which is neither a completed film nor an unplayable one — the video is fine and
 * the viewer's place in it is known, so the overlay offers to carry on from there.
 */
private enum class VlcStatus { Buffering, Playing, Error, Finished, Interrupted }

/**
 * logcat tag for IPTV playback lifecycle decisions: `adb logcat -s NourTubeIptv`.
 *
 * Same reasoning as v1.11.3's `NourTubeExtract` tag — when a stream ends early the app is the only
 * thing that knows where it stopped and how long the content was, and a report of "it said finished
 * but it wasn't" is otherwise undiagnosable after the fact.
 */
private const val IPTV_PLAYBACK_LOG_TAG = "NourTubeIptv"

/** How long to wait for a channel to start before showing the error/retry overlay (stall watchdog). */
private const val STALL_TIMEOUT_MS = 15_000L

/**
 * How many times a mid-content stream drop is reconnected silently before the viewer is shown the
 * "connection lost" card.
 *
 * Two, because the common case the owner hit is a single transient drop (a portal idle-timeout or a
 * Wi-Fi/mobile handover) that reconnects instantly and is best not mentioned at all — while a
 * provider that has genuinely stopped serving the file would otherwise reconnect in a loop forever,
 * which looks like a frozen player rather than a problem the viewer can act on.
 */
private const val MAX_AUTO_RECONNECTS = 2

/**
 * How much uninterrupted progress after a reconnect counts as "the connection recovered", resetting
 * the attempt budget. Without this, a long film with three unrelated drops an hour apart would
 * exhaust its two attempts on the first two and show a card for the third.
 */
private const val RECONNECT_RESET_PROGRESS_MS = 60_000L

/** How long the controls overlay stays up after the last tap/interaction. 10s (owner, v1.9.4). */
private const val CONTROLS_AUTO_HIDE_MS = 10_000L

/** The ±10s skip buttons' step (redesign T11). */
private const val SEEK_STEP_MS = 10_000L

/** Round 26: full-width horizontal seek-swipe maps to this much time (edge-to-edge = ±this/2). */
private const val SWIPE_SEEK_SPAN_MS = 120_000L

/**
 * Round 25: seconds to wait on the "finished" card before auto-playing the next episode of a series.
 * Short enough to feel like continuous binge-watching, long enough to cancel (Back) or skip ahead
 * (Play now). Netflix/YouTube use a similar few-second countdown.
 */
private const val AUTO_NEXT_SECONDS = 5

/** The playback-speed menu's options (redesign T11). */
private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** Aspect-ratio/zoom cycle for the video surface. Each mode maps directly to a libVLC call pair. */
private enum class AspectMode(@StringRes val labelRes: Int) {
    Fit(R.string.iptv_player_scale_fit),
    Fill(R.string.iptv_player_scale_fill),
    Ratio16x9(R.string.iptv_player_scale_16_9),
    Ratio4x3(R.string.iptv_player_scale_4_3),
}

private fun AspectMode.next(): AspectMode {
    val values = AspectMode.entries
    return values[(ordinal + 1) % values.size]
}

private fun MediaPlayer.applyAspectMode(mode: AspectMode) {
    // READ THE LIBRARY SOURCE BEFORE TOUCHING THIS (org.videolan.libvlc.VideoHelper, libvlc-all
    // 3.6.5): SURFACE_BEST_FIT is the letterbox fit-inside mode — it is literally
    // setAspectRatio(null)+setScale(0), the behaviour Fit wants. SURFACE_FIT_SCREEN is the
    // OPPOSITE of what its name suggests: it uniformly scales the video to COVER the screen,
    // cropping the overflow (a 16:9 movie in portrait went full-bleed, emulator Dec 4 2026).
    // An earlier comment here claimed FIT_SCREEN equalled the old null/0 behaviour; it does not.
    when (mode) {
        AspectMode.Fit -> setVideoScale(MediaPlayer.ScaleType.SURFACE_BEST_FIT)
        AspectMode.Fill -> setVideoScale(MediaPlayer.ScaleType.SURFACE_FILL)
        AspectMode.Ratio16x9 -> setVideoScale(MediaPlayer.ScaleType.SURFACE_16_9)
        AspectMode.Ratio4x3 -> setVideoScale(MediaPlayer.ScaleType.SURFACE_4_3)
    }
}

/**
 * Dedicated libVLC player for IPTV content (Nova controls rebuild, redesign T11). A [LibVLC] +
 * [MediaPlayer] live for the composition (released on dispose); the stream URL comes from
 * [IptvPlayerViewModel]. Controls layout follows the Nova reference: top scrim (back / title /
 * record / lock), center ±10s + play/pause (seekable kinds), seek bar, bottom row (Episodes /
 * Aspect Ratio / Speed / Subtitles / Next Episode).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvPlayerScreen(
    onBack: () -> Unit,
    isRecording: Boolean = false,
    onToggleScreenRecord: () -> Unit = {},
    /**
     * Reports the video surface's on-screen bounds (absolute display pixels) whenever they change,
     * and null when the player leaves the screen. Wired into ScreenRecordController so a screen
     * recording started here is cropped to just the playing video.
     */
    onVideoRectChanged: (android.graphics.Rect?) -> Unit = {},
    isFullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    /** Round 26: left-half vertical swipe adjusts the hosting Activity's screen brightness (0..1). */
    onSetBrightness: (Float) -> Unit = {},
    /**
     * Round 15: called when the app is backgrounded (Home / screen lock / app-switch) while a
     * video is playing. Returns true if background AUDIO playback was started (the floating window
     * is gone), in which case the in-app player stops so audio doesn't double.
     */
    onBackgroundedWhilePlaying: (positionMs: Long) -> Boolean = { false },
    onPlayInBackground: (url: String, kind: String, id: String, ext: String, title: String, positionMs: Long) -> Unit =
        { _, _, _, _, _, _ -> },
    onOpenEpisode: (episodeId: String, ext: String, title: String, seriesId: String, season: String) -> Unit =
        { _, _, _, _, _ -> },
    /** Round 11: open a sibling live channel (prev/next within the same category). */
    onOpenChannel: (streamId: String, title: String) -> Unit = { _, _ -> },
    /** Play a queue item (auto-advance / next / previous through the IPTV play queue). */
    onPlayQueueItem: (IptvQueueItem) -> Unit = {},
) {
    val vm: IptvPlayerViewModel = hiltViewModel()
    // Keep the screen awake while watching Live TV / movies / series (user complaint: screen slept).
    com.nourtube.app.KeepScreenOn()
    // The user's chosen player design — tints the controls (seek bar, play button).
    val settingsVm: com.nourtube.app.AppSettingsViewModel = hiltViewModel()
    val playerSkin by settingsVm.store.playerSkin.collectAsStateWithLifecycle()
    val skinAccent = com.nourtube.app.accent(playerSkin)
    // If this player was opened directly (not through the queue), end any leftover queue session so
    // its next/repeat/shuffle controls and auto-advance don't apply to a one-off play.
    LaunchedEffect(vm.kind, vm.id) {
        val cur = QueuePlaybackController.current()
        if (QueuePlaybackController.active && (cur == null || cur.kind != vm.kind || cur.id != vm.id)) {
            QueuePlaybackController.stop()
        }
    }
    val streamUrl by vm.streamUrl.collectAsStateWithLifecycle()
    val episodeContext by vm.episodeContext.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Round 12: one shared engine for the whole app (see SharedLibVlc — the Round 8 drop/skip-frames
    // desync fix lives in its args now). Never released here; only the MediaPlayer is.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember {
        VLCVideoLayout(context).apply {
            // Publish this surface's on-screen bounds so a screen recording started here crops to
            // just the playing video (the service falls back to a full-screen mirror without it).
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                val loc = IntArray(2)
                v.getLocationOnScreen(loc)
                onVideoRectChanged(android.graphics.Rect(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height))
            }
        }
    }
    // v1.15.2: open/stop/release go through here, never inline on the main thread. Each of those
    // joins libVLC's demux thread, which a portal that has stopped answering leaves stuck in a
    // network read for tens of seconds — that block is what produced the "isn't responding" dialog
    // and the ForegroundServiceDidNotStartInTimeException crash. See VlcWorkQueue.
    val vlcQueue = remember { VlcWorkQueue.forPlayer("IptvPlayerScreen") }
    // Round 15: libVLC doesn't participate in Android audio focus by itself — this does.
    val audioFocus = remember { VlcAudioFocus(context) }
    // Round 20: Back asks "keep playing in background or close" instead of silently closing.
    var showBackChoice by remember { mutableStateOf(false) }

    var status by remember { mutableStateOf(VlcStatus.Buffering) }
    // What actually went wrong, in the app-wide vocabulary. Null until something does.
    // UiText, not String: the ViewModel names the message and this screen resolves it, so the
    // sentence follows the app language rather than the language in force when it was produced.
    var errorMessage by remember { mutableStateOf<UiText?>(null) }
    var errorHeadline by remember { mutableStateOf<UiText?>(null) }
    // True while the user is dragging the seek bar: the 500ms position poll must not overwrite
    // the thumb mid-drag (review finding: scrubbing snapped back every half second).
    var isScrubbing by remember { mutableStateOf(false) }
    // True once the stream has actually started playing at least once. Live streams emit repeated
    // Buffering events mid-playback; without this flag every transient rebuffer would slam the
    // full-screen spinner back over already-playing video (the "loading circle on top of the match").
    var hasStarted by remember { mutableStateOf(false) }
    // Bumped by Retry to force the play LaunchedEffect to re-run for the same URL.
    var playToken by remember { mutableStateOf(0) }
    // One-shot HLS fallback for live channels (see liveHlsFallbackUrl): a dead .ts endpoint retries
    // once as .m3u8 before the viewer sees the error card (owner report: "Couldn't play ART+TARAB+USA").
    var urlOverride by remember { mutableStateOf<String?>(null) }
    var triedHlsFallback by remember { mutableStateOf(false) }
    // Continue Watching: the saved position is applied exactly once, on the first Playing event.
    var resumeApplied by remember { mutableStateOf(false) }
    // Mid-content stream drops (see IptvEndOfStreamGuard): where playback was cut off, and how many
    // silent reconnects have been spent since the connection last proved itself.
    var interruptedAtMs by remember { mutableStateOf(0L) }
    var reconnectAttempts by remember { mutableStateOf(0) }

    // --- Controls overlay state ---
    var isPlaying by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(false) }
    // Locked mode (redesign T11): every control hides; tapping shows only the unlock button.
    var isLocked by remember { mutableStateOf(false) }
    var unlockVisible by remember { mutableStateOf(false) }
    // Bumped on every tap/interaction so the auto-hide LaunchedEffect restarts its countdown.
    var interactionTick by remember { mutableStateOf(0) }
    var aspectMode by remember { mutableStateOf(AspectMode.Fit) }
    // Owner feedback (Dec 3, build 1050): FILL as the portrait default cropped a 16:9 stream to
    // a zoomed slice (scoreboard cut) - unusable as a default. FIT (fit to width, centered) is
    // the default in both orientations now; FILL stays an explicit pick on the aspect button.
    // NOTE: the mode is applied on Event.Playing below - setting it before the video output
    // starts has no effect (the layout resets it), which is why build 1050's default never showed.
    val orientation = LocalConfiguration.current.orientation
    var playbackRate by remember { mutableStateOf(1f) }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    // Round 26: swipe gestures (brightness left / volume right / horizontal seek), matching the
    // YouTube player. brightnessLevel/volumeLevel are 0..1; gestureOverlay is the on-screen feedback
    // chip shown while a swipe is in progress (null = hidden). Volume rides libVLC's own 0..100.
    var brightnessLevel by remember { mutableStateOf(0.6f) }
    var volumeLevel by remember { mutableStateOf(1f) }
    var gestureOverlay by remember { mutableStateOf<String?>(null) }
    // Round 26 (frozen-frame fix): when the app is backgrounded, the in-app libVLC player is STOPPED
    // and audio continues via IptvPlaybackService. Returning to the app must re-play the (frozen)
    // in-app video and hand audio back. These track the handoff so the re-played video can seek to
    // where the background audio actually reached (VOD), instead of leaving a frozen last frame.
    var wasBackgrounded by remember { mutableStateOf(false) }
    var bgHandoffMs by remember { mutableStateOf(0L) }
    var bgHandoffWallClock by remember { mutableStateOf(0L) }
    var pendingResumeSeekMs by remember { mutableStateOf<Long?>(null) }
    var audioTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentAudioTrackId by remember { mutableStateOf(-1) }
    var audioMenuExpanded by remember { mutableStateOf(false) }
    var spuTracks by remember { mutableStateOf(emptyList<MediaPlayer.TrackDescription>()) }
    var currentSpuTrackId by remember { mutableStateOf(-1) }
    var spuMenuExpanded by remember { mutableStateOf(false) }
    var speedMenuExpanded by remember { mutableStateOf(false) }
    var showEpisodesSheet by remember { mutableStateOf(false) }
    var showDownloadSheet by remember { mutableStateOf(false) }

    // Tracks aren't populated by libVLC until the stream is parsed, so they're queried lazily here
    // (whenever the overlay is (re)shown) rather than once at composition, and refreshed again right
    // before a menu opens in case they changed since (e.g. after a Retry).
    /**
     * A live .ts stream that failed to start gets ONE retry as .m3u8 before any error is shown —
     * portals often serve one but not the other. Returns true when the retry was started (the error
     * must NOT be surfaced yet).
     */
    fun failOrTryHlsFallback(): Boolean {
        val current = urlOverride ?: streamUrl
        val hls = current?.let { liveHlsFallbackUrl(it) }
        if (vm.kind == "live" && !triedHlsFallback && hls != null) {
            triedHlsFallback = true
            urlOverride = hls
            Log.i(IPTV_PLAYBACK_LOG_TAG, "live .ts failed; retrying once as .m3u8")
            playToken++
            return true
        }
        return false
    }

    fun refreshTracks() {
        // Tapping the video is exactly what a viewer does while a stream is stalling, and these are
        // main-thread reads of a player whose lock a queued stop/open may be holding. Keep the last
        // known tracks for a moment rather than freeze the screen asking for fresh ones.
        if (vlcQueue.isBusy) return
        audioTracks = mediaPlayer.audioTracks?.toList().orEmpty()
        currentAudioTrackId = mediaPlayer.audioTrack
        spuTracks = mediaPlayer.spuTracks?.toList().orEmpty()
        currentSpuTrackId = mediaPlayer.spuTrack
    }

    DisposableEffect(Unit) {
        // THE screen-record fix (redesign T11): render into a TextureView (last attachViews param),
        // not a SurfaceView. SurfaceView content is composited by SurfaceFlinger outside the app's
        // window and MediaProjection misses it on many devices -- the confirmed on-device symptom
        // was every live channel recording BLACK video with correct audio while the ExoPlayer
        // (YouTube) player recorded fine. TextureView draws in-window, so capture sees it.
        mediaPlayer.attachViews(videoLayout, null, false, true)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    hasStarted = true
                    status = VlcStatus.Playing
                    isPlaying = true
                    // The video layout resets the scale when the output starts; (re)apply the
                    // chosen aspect mode now that the video is actually rendering.
                    mediaPlayer.applyAspectMode(aspectMode)
                }
                // Vout fires when the video output (re)starts - including mid-stream variant
                // switches, which can leave the layout with a stale size and a pillarboxed
                // picture (build 1055 landscape feedback). Re-assert the aspect mode.
                MediaPlayer.Event.Vout -> if (event.voutCount > 0) mediaPlayer.applyAspectMode(aspectMode)
                MediaPlayer.Event.Paused -> isPlaying = false
                MediaPlayer.Event.Buffering ->
                    // Only cover the screen with the loading spinner during the INITIAL buffer.
                    // Once playback has started, a mid-stream rebuffer must not hide the video.
                    if (!hasStarted && event.buffering < 100f) status = VlcStatus.Buffering
                MediaPlayer.Event.EncounteredError -> if (!failOrTryHlsFallback()) status = VlcStatus.Error
                MediaPlayer.Event.EndReached -> {
                    // libVLC raises EndReached on ANY input EOF, and a dropped HTTP transfer is
                    // indistinguishable from a real ending at that level — so this asks the guard
                    // what actually happened instead of assuming completion (the owner's report: a
                    // two-hour film announcing "Finished playing" mid-scene, and losing its saved
                    // position on the way out). positionMs/durationMs come from the 500ms poll, NOT
                    // from the player: libVLC is already tearing the media down here and reports 0.
                    val outcome = iptvEndOfStreamOutcome(
                        isLiveChannel = vm.isLiveChannel,
                        isSeekable = vm.isSeekable,
                        positionMs = positionMs,
                        durationMs = durationMs,
                    )
                    Log.i(
                        IPTV_PLAYBACK_LOG_TAG,
                        "EndReached kind=${vm.kind} outcome=$outcome position=${positionMs}ms " +
                            "duration=${durationMs}ms reconnects=$reconnectAttempts",
                    )
                    when (outcome) {
                        IptvEndOfStream.LiveDropped -> if (!failOrTryHlsFallback()) status = VlcStatus.Error
                        IptvEndOfStream.Completed -> {
                            status = VlcStatus.Finished
                            vm.onPlaybackEnded()
                        }
                        IptvEndOfStream.Interrupted -> {
                            // Persist where it stopped BEFORE anything else: this is the value the
                            // old code destroyed. onStopped bypasses the 10s throttle, and the
                            // playbackEnded latch is still unset precisely because this was not an
                            // ending, so the save goes through.
                            interruptedAtMs = positionMs
                            vm.onStopped(positionMs, durationMs)
                            if (reconnectAttempts < MAX_AUTO_RECONNECTS) {
                                reconnectAttempts++
                                // Reuse the background-handoff re-play path: seek the fresh playback
                                // back to where the drop happened rather than restarting the film.
                                pendingResumeSeekMs = positionMs
                                resumeApplied = true // don't let Continue-Watching fight this seek
                                playToken++ // re-runs the play LaunchedEffect
                            } else {
                                status = VlcStatus.Interrupted
                            }
                        }
                    }
                }
            }
        }
        onDispose {
            onVideoRectChanged(null)
            // Persist the leave-off point before tearing the player down (Continue Watching).
            // From the 500ms poll, not from the player: asking libVLC here would wait on the lock a
            // stop/open already in flight is holding — and mid-teardown it reports 0 anyway, which
            // is the same trap the EndReached branch above documents.
            vm.onStopped(positionMs, durationMs)
            mediaPlayer.setEventListener(null)
            // detachViews stays on the main thread and stays FIRST: it is a view operation, and it
            // must happen before Compose takes videoLayout out of the hierarchy — otherwise the
            // framework's own surface teardown is what waits for libVLC, which would put the block
            // straight back on main. Dropping the video output while the stream keeps running is a
            // supported libVLC sequence (it is how VLC itself goes background-audio).
            runCatching { mediaPlayer.detachViews() }
            // stop() joins the demux thread; on a stalled stream that is the multi-second block.
            // "Keep playing" reaches here through popBackStack() straight after
            // startForegroundService(), so this is the second route to the crash, not a tidy-up.
            vlcQueue.post("dispose") {
                mediaPlayer.stop()
                mediaPlayer.release()
            }
            audioFocus.release()
        }
    }

    // Rotation keeps this composable (the activity handles configChanges), but the TextureView's
    // surface can be lost in the relayout while libVLC keeps rendering to the dead one — black
    // picture, audio carries on. Re-attaching recreates the vout on the same media (the supported
    // background-audio sequence), then the chosen aspect mode is re-asserted for the new size.
    LaunchedEffect(orientation) {
        if (mediaPlayer.media != null) {
            runCatching { mediaPlayer.detachViews() }
            mediaPlayer.attachViews(videoLayout, null, false, true)
            mediaPlayer.applyAspectMode(aspectMode)
        }
    }

    // The video layout resets the scale when the output actually starts; on a fast open (the
    // bundled sample file) that reset lands AFTER Event.Playing, silently replacing the chosen
    // mode with the layout default — the emulator's portrait movie played cropped full-bleed
    // (Dec 4 2026). Re-assert once the output has settled.
    LaunchedEffect(status) {
        if (status == VlcStatus.Playing) {
            delay(300)
            mediaPlayer.applyAspectMode(aspectMode)
        }
    }

    // Round 15 audio focus: pause when another app takes the audio output (a Facebook video, a
    // call), auto-resume when it lets go (transient) — and see ON_RESUME below for the permanent
    // case. Acquired once playback actually starts.
    LaunchedEffect(status) {
        if (status == VlcStatus.Playing) {
            audioFocus.acquire(
                onLoss = {
                    // Audio focus is delivered on the main thread; if a teardown/open is in flight
                    // there is nothing to pause and asking would wait on libVLC's player lock.
                    if (!vlcQueue.isBusy && mediaPlayer.isPlaying) {
                        runCatching { mediaPlayer.pause() }
                        true
                    } else {
                        false
                    }
                },
                onResume = { runCatching { mediaPlayer.play() } },
            )
        }
    }

    // The controls overlay only makes sense while actually playing: hide it the moment playback
    // isn't (a fresh load, a mid-stream stall, or a hard error), so it never sits on top of the
    // spinner or the error+Retry overlay.
    LaunchedEffect(status) {
        if (status != VlcStatus.Playing) controlsVisible = false
    }

    // Auto-hide: whenever the overlay (or the locked-mode unlock button) is showing, hide it again
    // after a few seconds of no interaction. Keyed on interactionTick so any tap restarts the countdown.
    // While PAUSED the overlay stays up instead: the viewer paused to inspect the frame or adjust
    // something (aspect/speed/subtitles), and a hide landing mid-adjustment reads as a bug.
    LaunchedEffect(controlsVisible, unlockVisible, interactionTick, isPlaying) {
        if ((controlsVisible || unlockVisible) && isPlaying) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
            unlockVisible = false
        }
    }

    // Refresh the track lists whenever the overlay is (re)shown, since they're only meaningful once
    // playback (and status == Playing, which is a precondition for controlsVisible) has begun.
    LaunchedEffect(controlsVisible) {
        if (controlsVisible) refreshTracks()
    }

    // Position/duration poll (seekable kinds): feeds the seek bar and the Continue Watching store
    // (the ViewModel throttles actual persistence to every 10s). Paused while the user scrubs.
    LaunchedEffect(status) {
        if (status == VlcStatus.Playing && vm.isSeekable) {
            while (true) {
                // vlcQueue.isBusy: a stop/open in flight holds libVLC's player lock, and these two
                // getters take the same one — reading them mid-teardown would move the block back
                // onto the main thread. Skipping a tick costs nothing; nothing is advancing anyway.
                if (!isScrubbing && !vlcQueue.isBusy) {
                    positionMs = mediaPlayer.time
                    durationMs = mediaPlayer.length
                    vm.onProgress(positionMs, durationMs)
                    // A stretch of uninterrupted playback means the connection recovered, so give
                    // the reconnect budget back: a two-hour film with unrelated drops an hour apart
                    // must not exhaust its attempts on the first two and give up on the third.
                    if (reconnectAttempts > 0 &&
                        positionMs - interruptedAtMs >= RECONNECT_RESET_PROGRESS_MS
                    ) {
                        reconnectAttempts = 0
                    }
                }
                delay(500)
            }
        }
    }

    // Round 25: auto-advance to the next episode when a series episode finishes (the owner's
    // request: "after episode finish auto go to next episode"). onOpenEpisode replaces this player
    // entry (popUpTo inclusive in NourTubeApp), so binging a season never stacks the back stack.
    // The countdown gives a moment to cancel (Back) or jump ahead (Play now); it's driven off the
    // Finished status and only fires when there IS a next episode (never for movies or a season's
    // last episode). Keyed on episodeContext too, so it still fires if the episode list finishes
    // loading after playback already reached the end.
    var autoNextSeconds by remember { mutableStateOf(0) }
    LaunchedEffect(status, episodeContext) {
        val next = episodeContext?.next
        when {
            // Repeat-one wins over everything, queue included (owner, v1.9.2): it loops the CURRENT
            // video in place — instantly, with no "next in Ns" countdown. Checked BEFORE the queue
            // branch, which would otherwise re-navigate to the same item behind a 5s countdown.
            status == VlcStatus.Finished && QueuePlaybackController.repeatMode == RepeatMode.ONE -> {
                runCatching { mediaPlayer.time = 0; mediaPlayer.play() }
                autoNextSeconds = 0
            }
            // Queue playback next: on finish, advance to the next queue item (honours shuffle/repeat-all).
            status == VlcStatus.Finished && QueuePlaybackController.active -> {
                val nextItem = QueuePlaybackController.next()
                if (nextItem != null) {
                    autoNextSeconds = AUTO_NEXT_SECONDS
                    while (autoNextSeconds > 0) { delay(1_000); autoNextSeconds-- }
                    onPlayQueueItem(nextItem)
                } else {
                    autoNextSeconds = 0
                }
            }
            status == VlcStatus.Finished && next != null -> {
                autoNextSeconds = AUTO_NEXT_SECONDS
                while (autoNextSeconds > 0) { delay(1_000); autoNextSeconds-- }
                onOpenEpisode(next.id, next.containerExtension, next.title, vm.seriesId, vm.seasonNumber)
            }
            else -> autoNextSeconds = 0
        }
    }

    // Continue Watching resume (review fix: don't race the DataStore read against a fast stream
    // start — once playback begins, wait up to 2s for a saved position to load, then seek once).
    LaunchedEffect(hasStarted) {
        if (hasStarted && vm.isSeekable && !resumeApplied) {
            val resumeAt = kotlinx.coroutines.withTimeoutOrNull(2_000) {
                vm.resumeFromMs.first { it > 0 }
            } ?: 0L
            if (resumeAt > 0 && !resumeApplied) {
                resumeApplied = true
                mediaPlayer.time = resumeAt
            }
        }
    }

    // Round 26 (frozen-frame fix): after the app returns from background audio and re-plays the
    // stream, seek the fresh playback to where the background audio had reached, so the video
    // catches up instead of restarting. Applied once, on the first Playing of the re-play.
    LaunchedEffect(hasStarted) {
        if (hasStarted) {
            val target = pendingResumeSeekMs
            if (target != null) {
                pendingResumeSeekMs = null
                if (target > 0) runCatching { mediaPlayer.time = target }
            }
        }
    }

    // Round 15: leaving the app (Home / screen lock / app-switch = ON_STOP) while playing hands
    // off to background AUDIO and stops the in-app player so audio doesn't double. Returning to
    // the app (ON_RESUME) resumes playback that was paused by an audio-focus loss (the permanent
    // loss case never gets a GAIN callback, so it must be handled on return).
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    if (status == VlcStatus.Playing) {
                        // Polled position, not a fresh libVLC read: ON_STOP is the one place that
                        // must not touch the player lock, because the very next thing it does is
                        // promise Android a foreground service (see the stop below).
                        val pos = if (vm.isSeekable) positionMs else 0L
                        if (onBackgroundedWhilePlaying(pos)) {
                            // Handed off to background AUDIO — remember where/when so returning can
                            // re-play the video (which we now stop, freezing its last frame) from
                            // where the background audio has reached.
                            wasBackgrounded = true
                            bgHandoffMs = pos
                            bgHandoffWallClock = System.currentTimeMillis()
                            // THE crash line (v1.15.1): onBackgroundedWhilePlaying above has just
                            // called startForegroundService, which gives the app ~10s to answer with
                            // startForeground from IptvPlaybackService.onStartCommand — dispatched on
                            // THIS thread. A stop() that joins a demux thread stuck on a dead portal
                            // ran out that clock and Android killed the process. Queue it instead;
                            // the handoff intent is then delivered in milliseconds.
                            vlcQueue.post("handoff-stop") { mediaPlayer.stop() }
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    if (wasBackgrounded) {
                        // FROZEN-FRAME FIX: hand playback back to the in-app player. Stop the
                        // background-audio service (so audio doesn't double), then re-play the stopped
                        // in-app stream — which unfreezes the video — seeking VOD to roughly where the
                        // background audio reached (handoff position + time spent away). Live restarts
                        // fresh (no meaningful position).
                        wasBackgrounded = false
                        runCatching {
                            context.startService(
                                Intent(context, IptvPlaybackService::class.java).apply {
                                    action = ACTION_IPTV_PLAYBACK_STOP
                                },
                            )
                        }
                        pendingResumeSeekMs = if (vm.isSeekable) {
                            (bgHandoffMs + (System.currentTimeMillis() - bgHandoffWallClock)).coerceAtLeast(0L)
                        } else {
                            null
                        }
                        resumeApplied = true // don't let Continue-Watching resume fight this seek
                        playToken++ // re-runs the play LaunchedEffect → the video starts again
                    } else {
                        audioFocus.resumeIfPausedByLoss { runCatching { mediaPlayer.play() } }
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Round 20: intercept Back while playing to offer "keep playing in background" vs "close".
    // Disabled in fullscreen so the scaffold's fullscreen-exit Back still wins there; if nothing is
    // playing yet there's nothing to background, so it just leaves.
    BackHandler(enabled = !isFullscreen) {
        if (status == VlcStatus.Playing && streamUrl != null) showBackChoice = true else onBack()
    }
    if (showBackChoice) {
        AlertDialog(
            onDismissRequest = { showBackChoice = false },
            title = { Text(stringResource(R.string.iptv_player_leave_title)) },
            text = { Text(stringResource(R.string.iptv_player_leave_body)) },
            confirmButton = {
                TextButton(onClick = {
                    showBackChoice = false
                    streamUrl?.let { onPlayInBackground(it, vm.kind, vm.id, vm.ext, vm.title, if (vm.isSeekable) positionMs else 0L) }
                }) { Text(stringResource(R.string.iptv_player_keep_playing)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showBackChoice = false
                    onBack()
                }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    LaunchedEffect(streamUrl, urlOverride, playToken) {
        hasStarted = false
        isPlaying = false
        controlsVisible = false
        status = VlcStatus.Buffering

        val url = urlOverride ?: streamUrl
        if (url == null) {
            // This used to `return` here — BEFORE the watchdog below was armed — so a null URL left
            // the spinner up with no timeout and no error, permanently. It is one of the two ways
            // the owner's black-screen-forever report could happen. The effect re-runs the moment
            // credentials arrive (streamUrl is a key), so this delay is simply cancelled then.
            errorMessage = null
            delay(STALL_TIMEOUT_MS)
            if (!hasStarted && streamUrl == null) {
                errorMessage = vm.missingCredentialsMessage()
                status = VlcStatus.Error
            }
            return@LaunchedEffect
        }

        errorMessage = null
        val isLive = vm.isLiveChannel
        val rate = playbackRate
        // Opening is queued for the same reason teardown is: `mediaPlayer.media = …` tears the
        // previous stream down first, so Retry on a stalled channel — the overlay's own button —
        // blocked the main thread for as long as the dead stream took to let go. Queued behind any
        // pending stop, so the ordering libVLC needs (stop → set media → play) still holds.
        //
        // `await`, not `post`: the stall watchdog below has to start counting from when playback was
        // really asked for. Returning from a background hand-off queues this behind that hand-off's
        // stop, and 15s of *that* must not be reported as this stream failing to start.
        vlcQueue.await("open") {
            val media = Media(libVLC, Uri.parse(playableMrl(url))).apply {
                setHWDecoderEnabled(true, false)
                // Live and VOD need DIFFERENT options, and getting that wrong is what made a live
                // channel spin forever here while the mini preview played it fine. See
                // iptvMediaOptions, which owns the distinction and is regression-tested.
                iptvMediaOptions(isLiveChannel = isLive, url = url).forEach { addOption(it) }
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
            // Re-apply the user's chosen speed after any media rebuild (Retry/URL change) — libVLC
            // resets the rate to 1x per media (review finding: label said 1.5x, playback ran 1x).
            if (rate != 1f) mediaPlayer.rate = rate
        }
        // Stall watchdog: a dead/offline channel can buffer forever without ever emitting an error,
        // leaving an endless spinner on a black screen. If playback hasn't started within the timeout,
        // surface the error + Retry overlay instead.
        delay(STALL_TIMEOUT_MS)
        if (!hasStarted) {
            // A stalled .ts live channel retries once as .m3u8 first; only a second failure shows.
            if (failOrTryHlsFallback()) return@LaunchedEffect
            errorMessage = vm.stallMessage()
            errorHeadline = vm.stallHeadline()
            status = VlcStatus.Error
        }
    }

    // System PiP: while this screen is up it owns the bridge — auto-enter on Home lands in the
    // PiP window (ON_STOP's background-audio handoff then never fires, correctly), and the PiP
    // window's play/pause drives THIS mediaPlayer. 16:9 covers IPTV; the window letterboxes otherwise.
    val isInPip by com.nourtube.app.player.PipBridge.isInPip.collectAsStateWithLifecycle()
    DisposableEffect(Unit) {
        com.nourtube.app.player.PipBridge.registration = com.nourtube.app.player.PipBridge.Registration(
            isPlaying = { mediaPlayer.isPlaying },
            togglePlayPause = { if (mediaPlayer.isPlaying) mediaPlayer.pause() else mediaPlayer.play() },
        )
        onDispose { com.nourtube.app.player.PipBridge.registration = null }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { videoLayout },
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = {
                            if (status == VlcStatus.Playing) {
                                if (isLocked) {
                                    unlockVisible = !unlockVisible
                                } else {
                                    controlsVisible = !controlsVisible
                                    // Build 1055: the picture could stay pillarboxed until the
                                    // next relayout; toggling controls re-asserts the mode so
                                    // the video layout recomputes against its current size.
                                    mediaPlayer.applyAspectMode(aspectMode)
                                }
                                interactionTick++
                            }
                        },
                    )
                }
                // Round 26: swipe gestures. Left-half vertical = brightness, right-half vertical =
                // volume, horizontal = seek (seekable content only). Disabled while locked — the lock
                // is an input lock, so accidental swipes are blocked but the stream keeps playing.
                .pointerInput(isLocked) {
                    if (isLocked) return@pointerInput
                    var mode = 0 // 0 none · 1 brightness · 2 volume · 3 seek
                    var startLeft = false
                    var accDx = 0f
                    var accDy = 0f
                    var startTime = 0L
                    detectDragGestures(
                        onDragStart = { off ->
                            mode = 0; accDx = 0f; accDy = 0f
                            startLeft = off.x < size.width / 2f
                            startTime = mediaPlayer.time
                        },
                        onDragEnd = { gestureOverlay = null },
                        onDragCancel = { gestureOverlay = null },
                        onDrag = { change, drag ->
                            change.consume()
                            accDx += drag.x; accDy += drag.y
                            if (mode == 0 && (kotlin.math.abs(accDx) > 24f || kotlin.math.abs(accDy) > 24f)) {
                                mode = when {
                                    kotlin.math.abs(accDx) > kotlin.math.abs(accDy) -> if (vm.isSeekable) 3 else 0
                                    startLeft -> 1
                                    else -> 2
                                }
                            }
                            when (mode) {
                                1 -> {
                                    brightnessLevel = (brightnessLevel - drag.y / size.height).coerceIn(0f, 1f)
                                    onSetBrightness(brightnessLevel)
                                    gestureOverlay = "☀  ${(brightnessLevel * 100).toInt()}%"
                                }
                                2 -> {
                                    volumeLevel = (volumeLevel - drag.y / size.height).coerceIn(0f, 1f)
                                    runCatching { mediaPlayer.volume = (volumeLevel * 100).toInt() }
                                    gestureOverlay = "♪  ${(volumeLevel * 100).toInt()}%"
                                }
                                3 -> {
                                    val deltaMs = (accDx / size.width * SWIPE_SEEK_SPAN_MS).toLong()
                                    val target = (startTime + deltaMs).coerceAtLeast(0L)
                                        .let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
                                    mediaPlayer.time = target
                                    val sign = if (deltaMs >= 0) "+" else "-"
                                    gestureOverlay = "$sign${formatMs(kotlin.math.abs(deltaMs))}"
                                }
                            }
                        },
                    )
                },
        )

        // System PiP: the window shows ONLY the video surface — every overlay below is app chrome.
        if (!isInPip) {
        // Round 26: swipe-gesture feedback chip (brightness / volume / seek).
        gestureOverlay?.let { label ->
            Text(
                text = label,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        when (status) {
            VlcStatus.Buffering -> CircularProgressIndicator(
                Modifier.align(Alignment.Center),
                color = IptvPalette.AccentRed,
            )
            VlcStatus.Error -> Column(
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // "The channel may be offline" was printed over every failure, and was a guess.
                // For the report that produced this fix it was simply false: the channel was fine.
                Text(
                    text = errorHeadline?.asString()
                        ?: stringResource(R.string.iptv_player_cant_play, vm.title),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                errorMessage?.let {
                    Text(
                        text = it.asString(),
                        color = Color.White.copy(alpha = 0.75f),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                TextButton(onClick = { playToken++ }) {
                    Text(stringResource(R.string.action_retry), color = IptvPalette.AccentRed)
                }
            }
            // The stream dropped mid-content and the silent reconnects were used up. This is NOT
            // "finished" and NOT "can't be played": the film is fine, and the exact spot it stopped
            // at is known and already saved — so the card names the real cause, shows the timestamp
            // as proof it wasn't lost, and offers to carry on from there.
            VlcStatus.Interrupted -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.iptv_player_connection_lost, formatMs(interruptedAtMs)),
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                TextButton(onClick = {
                    // Resume from the drop, with a fresh budget: the viewer asked for this one, so
                    // it isn't spent against the automatic-retry allowance.
                    reconnectAttempts = 0
                    pendingResumeSeekMs = interruptedAtMs
                    resumeApplied = true
                    playToken++
                }) { Text(stringResource(R.string.action_resume), color = IptvPalette.AccentRed) }
                TextButton(onClick = onBack) { Text(stringResource(R.string.action_back), color = Color.White) }
            }
            VlcStatus.Finished -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val next = episodeContext?.next
                Text(
                    text = if (next != null) {
                        stringResource(R.string.iptv_player_next_episode_in, autoNextSeconds, next.title)
                    } else {
                        stringResource(R.string.iptv_player_finished, vm.title)
                    },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (next != null) {
                    // "Play now" skips the countdown; "Back" leaves the player, cancelling the
                    // auto-advance (leaving the screen disposes the countdown LaunchedEffect).
                    TextButton(
                        onClick = { onOpenEpisode(next.id, next.containerExtension, next.title, vm.seriesId, vm.seasonNumber) },
                    ) { Text(stringResource(R.string.iptv_player_play_now), color = IptvPalette.AccentRed) }
                }
                TextButton(onClick = onBack) {
                    Text(
                        stringResource(if (next != null) R.string.action_cancel else R.string.action_back),
                        color = Color.White,
                    )
                }
            }
            VlcStatus.Playing -> Unit
        }

        // Always-reachable Back while the control scrim isn't on screen (review finding: the old
        // screen's unconditional back button was lost — Error/Buffering states had no exit).
        // Deliberately hidden in locked mode: lock means no accidental touches, incl. Back.
        if (!isLocked && !(status == VlcStatus.Playing && controlsVisible)) {
            IconButton(onClick = onBack, modifier = Modifier.align(Alignment.TopStart).padding(8.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                )
            }
        }

        // Locked mode: the only thing a tap reveals is the unlock button.
        if (isLocked && unlockVisible) {
            IconButton(
                onClick = {
                    isLocked = false
                    unlockVisible = false
                    controlsVisible = true
                    interactionTick++
                },
                modifier = Modifier.align(Alignment.Center),
            ) {
                Icon(Icons.Filled.LockOpen, stringResource(R.string.iptv_player_unlock_controls), tint = Color.White)
            }
        }

        // While locked the controls are hidden entirely, so a small persistent lock glyph keeps the
        // locked state visible (otherwise a locked player looks indistinguishable from a clean one).
        // Tapping anywhere still brings up the unlock button above.
        if (isLocked && !unlockVisible) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = stringResource(R.string.iptv_player_controls_locked),
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.align(Alignment.TopEnd).padding(14.dp).size(20.dp),
            )
        }

        // NourTube's unified player controls — the DEFAULT design for every player since v1.9.2, no
        // longer gated on the "Music" skin (the skins are now colour only): progress + times +
        // repeat · ⏮ · ⏯ · ⏭ · 🔀, with the secondary action row (episodes / aspect / speed /
        // subtitles) stacked directly above it in the same Column so the two bottom overlays can
        // never collide.
        //
        // v1.9.4: tap-to-show like the rest of the chrome, NOT persistent — the owner wants a clean
        // picture by default ("can i head it or appear it when i click"). One tap shows everything,
        // another hides it, and it auto-hides after CONTROLS_AUTO_HIDE_MS of no interaction.
        if (status == VlcStatus.Playing && !isLocked && controlsVisible) {
            val prevCh by vm.prevChannel.collectAsStateWithLifecycle()
            val nextCh by vm.nextChannel.collectAsStateWithLifecycle()
            val nourRepeat = when (QueuePlaybackController.repeatMode) {
                RepeatMode.ALL -> com.nourtube.app.core.ui.components.NourRepeat.ALL
                RepeatMode.ONE -> com.nourtube.app.core.ui.components.NourRepeat.ONE
                else -> com.nourtube.app.core.ui.components.NourRepeat.OFF
            }
            // ⏮/⏭ mean "previous/next ITEM", in the order that actually applies to what's playing:
            // the play queue first (it's an explicit user list), then sibling live channels, then
            // sibling series episodes. ±10s seeking stays on the tap-revealed centre row + the
            // horizontal swipe gesture.
            val queueActive = QueuePlaybackController.active
            // Peek (not next()/previous()) so the ENABLED state matches what a tap would do: an
            // active-but-exhausted queue (last item, repeat off) used to leave Next enabled while
            // the tap silently did nothing — the queue branch swallowed it and the live/episode
            // fallbacks behind it were unreachable (emulator, build 1072: Next dead in the series
            // player after a finished queue session).
            val queueHasNext = QueuePlaybackController.peekNext() != null
            val queueHasPrev = QueuePlaybackController.peekPrevious() != null
            val episodes = episodeContext
            val prevEpisode = episodes?.episodes?.getOrNull(episodes.currentIndex - 1)
            val nextEpisode = episodes?.next
            val hasPrev = queueHasPrev || (!queueActive && ((vm.isLiveChannel && prevCh != null) || prevEpisode != null))
            val hasNext = queueHasNext || (!queueActive && ((vm.isLiveChannel && nextCh != null) || nextEpisode != null))
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                IptvSecondaryActions(
                    hasEpisodes = episodes != null,
                    onOpenEpisodes = { showEpisodesSheet = true; interactionTick++ },
                    aspectLabel = stringResource(aspectMode.labelRes),
                    onCycleAspect = {
                        aspectMode = aspectMode.next()
                        mediaPlayer.applyAspectMode(aspectMode)
                        interactionTick++
                    },
                    isSeekable = vm.isSeekable,
                    speedLabel = formatSpeed(playbackRate),
                    speedMenuExpanded = speedMenuExpanded,
                    onOpenSpeedMenu = { speedMenuExpanded = true; interactionTick++ },
                    onDismissSpeedMenu = { speedMenuExpanded = false },
                    onSelectSpeed = { speed ->
                        mediaPlayer.rate = speed
                        playbackRate = speed
                        speedMenuExpanded = false
                        interactionTick++
                    },
                    currentSpeed = playbackRate,
                    spuTracks = spuTracks,
                    currentSpuTrackId = currentSpuTrackId,
                    spuMenuExpanded = spuMenuExpanded,
                    onOpenSpuMenu = { refreshTracks(); spuMenuExpanded = true; interactionTick++ },
                    onDismissSpuMenu = { spuMenuExpanded = false },
                    onSelectSpuTrack = { id ->
                        mediaPlayer.setSpuTrack(id)
                        currentSpuTrackId = id
                        spuMenuExpanded = false
                        interactionTick++
                    },
                )
                com.nourtube.app.core.ui.components.NourPlayerControls(
                    accent = skinAccent,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    durationMs = if (vm.isSeekable) durationMs else 0L,
                    onPlayPause = { if (isPlaying) mediaPlayer.pause() else mediaPlayer.play(); interactionTick++ },
                    onSeekTo = { pos -> runCatching { mediaPlayer.time = pos }; interactionTick++ },
                    onSkipPrevious = {
                        when {
                            queueActive -> QueuePlaybackController.previous()?.let { onPlayQueueItem(it) }
                            vm.isLiveChannel -> prevCh?.let { onOpenChannel(it.streamId, it.name) }
                            prevEpisode != null ->
                                onOpenEpisode(prevEpisode.id, prevEpisode.containerExtension, prevEpisode.title, vm.seriesId, vm.seasonNumber)
                        }
                        interactionTick++
                    },
                    onSkipNext = {
                        when {
                            queueActive -> QueuePlaybackController.next()?.let { onPlayQueueItem(it) }
                            vm.isLiveChannel -> nextCh?.let { onOpenChannel(it.streamId, it.name) }
                            nextEpisode != null ->
                                onOpenEpisode(nextEpisode.id, nextEpisode.containerExtension, nextEpisode.title, vm.seriesId, vm.seasonNumber)
                        }
                        interactionTick++
                    },
                    hasPrevious = hasPrev,
                    hasNext = hasNext,
                    repeat = nourRepeat,
                    onCycleRepeat = { QueuePlaybackController.cycleRepeat(); interactionTick++ },
                    shuffleOn = QueuePlaybackController.shuffle,
                    onToggleShuffle = { QueuePlaybackController.toggleShuffle(); interactionTick++ },
                    modifier = Modifier.padding(bottom = 12.dp, top = 4.dp),
                )
            }
        }

        if (status == VlcStatus.Playing && controlsVisible && !isLocked) {
            // --- Top scrim: back / title / record / lock / audio ---
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.action_back),
                        tint = Color.White,
                    )
                }
                Text(
                    // Live channel names arrive stuffed with quality tags
                    // ("BEIN+SPORT+2+H265+POWER+8M"); show the clean name. Movies/series
                    // titles are already clean and pass through unchanged.
                    // Clean names on every kind: series/movie titles carry the same provider
                    // tags ("SD+<arabic>+S01E01" - build 1055 feedback).
                    text = cleanProviderName(vm.title),
                    color = Color.White,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    // Portrait crowds the top bar with icons; two lines keep the name readable
                    // (build 1050 feedback: "BEIN S...").
                    maxLines = if (orientation == Configuration.ORIENTATION_LANDSCAPE) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = {
                        onToggleScreenRecord()
                        interactionTick++
                    },
                ) {
                    Icon(
                        Icons.Filled.FiberManualRecord,
                        contentDescription = stringResource(
                            if (isRecording) R.string.iptv_player_stop_recording else R.string.iptv_player_record_screen,
                        ),
                        tint = if (isRecording) Color.Red else Color.White,
                    )
                }
                if (vm.canDownload) {
                    IconButton(
                        onClick = {
                            showDownloadSheet = true
                            interactionTick++
                        },
                    ) {
                        Icon(Icons.Filled.Download, stringResource(R.string.iptv_detail_download), tint = Color.White)
                    }
                }
                IconButton(
                    onClick = {
                        onToggleFullscreen()
                        interactionTick++
                    },
                ) {
                    Icon(
                        if (isFullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                        contentDescription = stringResource(
                            if (isFullscreen) R.string.iptv_exit_fullscreen else R.string.iptv_fullscreen,
                        ),
                        tint = Color.White,
                    )
                }
                IconButton(
                    onClick = {
                        streamUrl?.let { onPlayInBackground(it, vm.kind, vm.id, vm.ext, vm.title, if (vm.isSeekable) positionMs else 0L) }
                    },
                ) {
                    Icon(
                        Icons.Filled.Headphones,
                        stringResource(R.string.iptv_player_background_audio),
                        tint = Color.White,
                    )
                }
                if (audioTracks.size >= 2) {
                    Box {
                        IconButton(
                            onClick = {
                                refreshTracks()
                                audioMenuExpanded = true
                                interactionTick++
                            },
                        ) {
                            Icon(
                                Icons.Filled.Audiotrack,
                                contentDescription = stringResource(R.string.iptv_player_audio_track),
                                tint = Color.White,
                            )
                        }
                        DropdownMenu(
                            expanded = audioMenuExpanded,
                            onDismissRequest = { audioMenuExpanded = false },
                        ) {
                            audioTracks.forEach { track ->
                                DropdownMenuItem(
                                    text = { Text(track.name) },
                                    leadingIcon = {
                                        if (track.id == currentAudioTrackId) {
                                            Icon(Icons.Filled.Check, contentDescription = null)
                                        }
                                    },
                                    onClick = {
                                        mediaPlayer.setAudioTrack(track.id)
                                        currentAudioTrackId = track.id
                                        audioMenuExpanded = false
                                        interactionTick++
                                    },
                                )
                            }
                        }
                    }
                }
                IconButton(
                    onClick = {
                        isLocked = true
                        controlsVisible = false
                        interactionTick++
                    },
                ) {
                    Icon(Icons.Filled.Lock, stringResource(R.string.iptv_player_lock_controls), tint = Color.White)
                }
                IconButton(
                    onClick = {
                        (context as? android.app.Activity)?.let { com.nourtube.app.player.PipBridge.enterPip(it) }
                    },
                ) {
                    Icon(Icons.Filled.PictureInPicture, stringResource(R.string.iptv_player_pip), tint = Color.White)
                }
            }

            // --- Center transport: ±10s only ---
            // Item skipping (prev/next channel, queue, episode) and play/pause now live in the
            // persistent unified control row along the bottom, so this row is purely the fine seek
            // that the unified 5-button layout deliberately has no room for.
            if (vm.isSeekable) Row(
                modifier = Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(48.dp),
            ) {
                IconButton(
                    onClick = {
                        mediaPlayer.time = (mediaPlayer.time - SEEK_STEP_MS).coerceAtLeast(0)
                        interactionTick++
                    },
                ) {
                    Icon(
                        Icons.Filled.Replay10,
                        stringResource(R.string.iptv_player_back_10),
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
                IconButton(
                    onClick = {
                        val target = mediaPlayer.time + SEEK_STEP_MS
                        mediaPlayer.time = if (durationMs > 0) target.coerceAtMost(durationMs) else target
                        interactionTick++
                    },
                ) {
                    Icon(
                        Icons.Filled.Forward10,
                        stringResource(R.string.iptv_player_forward_10),
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
        }

        if (showDownloadSheet) {
            IptvDownloadSheet(
                title = vm.title,
                durationMs = durationMs,
                onDismiss = { showDownloadSheet = false },
                onDownload = { startMs, endMs -> vm.download(startMs, endMs) },
            )
        }

        if (showEpisodesSheet) {
            val ctx = episodeContext
            ModalBottomSheet(onDismissRequest = { showEpisodesSheet = false }) {
                LazyColumn {
                    items(ctx?.episodes.orEmpty(), key = { it.id }) { episode ->
                        val isCurrent = ctx != null && ctx.currentIndex >= 0 &&
                            ctx.episodes.getOrNull(ctx.currentIndex)?.id == episode.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showEpisodesSheet = false
                                    if (!isCurrent) {
                                        onOpenEpisode(
                                            episode.id, episode.containerExtension, episode.title,
                                            vm.seriesId, vm.seasonNumber,
                                        )
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "E${episode.episodeNum}",
                                color = if (isCurrent) IptvPalette.AccentRed else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = episode.title,
                                color = if (isCurrent) IptvPalette.AccentRed else MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        }
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

/**
 * The tap-revealed secondary row (episodes / aspect / speed / subtitles), stacked directly above the
 * persistent [com.nourtube.app.core.ui.components.NourPlayerControls]. Split out of the player body
 * in v1.9.2 when the unified controls became the default: both used to be independent
 * `BottomCenter`-aligned overlays and would have drawn on top of each other.
 *
 * "Next episode" is deliberately not here any more — ⏭ in the unified row does it.
 */
@Composable
private fun IptvSecondaryActions(
    hasEpisodes: Boolean,
    onOpenEpisodes: () -> Unit,
    aspectLabel: String,
    onCycleAspect: () -> Unit,
    isSeekable: Boolean,
    speedLabel: String,
    currentSpeed: Float,
    speedMenuExpanded: Boolean,
    onOpenSpeedMenu: () -> Unit,
    onDismissSpeedMenu: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    spuTracks: List<MediaPlayer.TrackDescription>,
    currentSpuTrackId: Int,
    spuMenuExpanded: Boolean,
    onOpenSpuMenu: () -> Unit,
    onDismissSpuMenu: () -> Unit,
    onSelectSpuTrack: (Int) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hasEpisodes) {
            PlayerBottomAction(
                Icons.Filled.VideoLibrary,
                stringResource(R.string.iptv_detail_tab_episodes),
                onOpenEpisodes,
            )
        }
        PlayerBottomAction(Icons.Filled.AspectRatio, aspectLabel, onCycleAspect)
        if (isSeekable) {
            Box {
                PlayerBottomAction(
                    Icons.Filled.Speed,
                    stringResource(R.string.iptv_player_speed, speedLabel),
                    onOpenSpeedMenu,
                )
                DropdownMenu(expanded = speedMenuExpanded, onDismissRequest = onDismissSpeedMenu) {
                    SPEED_OPTIONS.forEach { speed ->
                        DropdownMenuItem(
                            text = { Text(formatSpeed(speed)) },
                            leadingIcon = { if (speed == currentSpeed) Icon(Icons.Filled.Check, null) },
                            onClick = { onSelectSpeed(speed) },
                        )
                    }
                }
            }
        }
        if (spuTracks.isNotEmpty()) {
            Box {
                PlayerBottomAction(
                    Icons.Filled.Subtitles,
                    stringResource(R.string.iptv_player_subtitles),
                    onOpenSpuMenu,
                )
                DropdownMenu(expanded = spuMenuExpanded, onDismissRequest = onDismissSpuMenu) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_off)) },
                        leadingIcon = { if (currentSpuTrackId == -1) Icon(Icons.Filled.Check, null) },
                        onClick = { onSelectSpuTrack(-1) },
                    )
                    spuTracks.forEach { track ->
                        DropdownMenuItem(
                            text = { Text(track.name) },
                            leadingIcon = { if (track.id == currentSpuTrackId) Icon(Icons.Filled.Check, null) },
                            onClick = { onSelectSpuTrack(track.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerBottomAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

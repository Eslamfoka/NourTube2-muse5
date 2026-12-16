package com.nourtube.app.player

import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Replay10
import androidx.compose.material.icons.outlined.ClosedCaption
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Forward10
import com.nourtube.app.core.model.isPlaceholder
import android.view.SurfaceView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.WatchLater
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.vip.ui.LockedFeatureGate
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.failure.networkFailureHeadlineText
import com.nourtube.app.core.ui.failure.networkFailureText

/** Thumbnail width for each [QueueRow] in [QueueSection] -- deliberately compact next to the 2-line title. */
private val QUEUE_THUMBNAIL_WIDTH = 100.dp

/** Background behind [PlayerControlsTopBar] so its white icons/text stay legible over any video frame. */
private val TOP_BAR_SCRIM = Color.Black.copy(alpha = 0.35f)

/** How far a double-tap on the right (forward) / left (rewind) half of the video seeks (Round 6 Task 7). */
private const val SEEK_INCREMENT_MS = 10_000L

/** How long the tap-revealed overlay chrome stays up before hiding itself again. 10s (v1.9.4). */
private const val CONTROLS_AUTO_HIDE_MS = 2_500L

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    // Round 6 Task 7's fullscreen (landscape) mode. Owned by :app's NourTubeScaffold (which drives
    // the Activity orientation/system bars and hides the app nav) -- this screen only reflects it in
    // its own layout (video fills the screen, info/queue/related panels hidden) and offers the
    // toggle button; see NourTubeApp.kt's applyPlayerFullscreen for the Activity-level half.
    isFullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    // Round 24: search from the player (a slim bar above the video) without leaving playback.
    onSearch: () -> Unit = {},
    isDownloadingFullVideo: Boolean = false,
    onDownloadFullVideo: () -> Unit = {},
    // N6: download a specific chosen quality variant (by stream URL), or the audio track only.
    onDownloadVideoQuality: (streamUrl: String) -> Unit = {},
    onDownloadAudio: () -> Unit = {},
    // The accent colour of NourTube's unified player controls (progress bar + play/pause + the
    // active repeat/shuffle state). v1.9.2: those controls are the DEFAULT for this player, no
    // longer a "Music skin" opt-in, so this is a plain colour rather than a nullable on/off flag —
    // the chosen skin only decides which colour arrives here.
    controlsAccent: androidx.compose.ui.graphics.Color = androidx.compose.ui.graphics.Color(0xFFE53935),
    onUpgradeClick: () -> Unit = {},
    isLiked: Boolean = false,
    onToggleLike: () -> Unit = {},
    isInWatchLater: Boolean = false,
    onToggleWatchLater: () -> Unit = {},
    isRecording: Boolean = false,
    isStartingScreenRecord: Boolean = false,
    onToggleScreenRecord: () -> Unit = {},
    /**
     * Reports the video surface's on-screen bounds (absolute display pixels) whenever they change,
     * and null when the surface leaves composition. Wired app-side into ScreenRecordController so a
     * screen recording started here is cropped to just the playing video.
     */
    onVideoRectChanged: (android.graphics.Rect?) -> Unit = {},
    queuedVideos: List<Video> = emptyList(),
    onPlayQueued: (Video) -> Unit = {},
    onRemoveQueued: (String) -> Unit = {},
    onMoveQueuedUp: (String) -> Unit = {},
    onMoveQueuedDown: (String) -> Unit = {},
    onPlaybackEnded: () -> Unit = {},
    // GreenTuber-style rich info panel (title/views/actions/channel/comments/related) -- see
    // VideoInfoPanel.kt's class doc for why these cross the :player/:app boundary as flat
    // values/callbacks rather than a shared sealed UI-state type.
    videoDetails: VideoDetails? = null,
    isDetailsLoading: Boolean = false,
    detailsErrorMessage: String? = null,
    isSubscribed: Boolean = false,
    onToggleSubscribe: () -> Unit = {},
    // A6: tapping the channel row (avatar/name/subs) under the title opens that channel's page. The
    // channel id is the video's own channel id, resolved app-side to the existing channel route.
    onOpenChannel: (channelId: String) -> Unit = {},
    onShare: () -> Unit = {},
    isCommentsExpanded: Boolean = false,
    onToggleComments: () -> Unit = {},
    isCommentsLoading: Boolean = false,
    comments: List<CommentItem>? = null,
    commentsErrorMessage: String? = null,
    onRelatedVideoClick: (Video) -> Unit = {},
    onRelatedVideoOptions: (Video) -> Unit = {},
    // Round 5 Task 9's "Background"/"Add To" panel actions, both rendered by
    // VideoInfoPanel.SecondaryActionRow -- see that composable's doc for the "Add To"/"Background"/
    // "Music player" three-way split (Add To/Background cross the :app boundary as plain callbacks
    // like every other app-wired action here; "Music player" is pure :player-internal
    // PlayerViewModel state, read directly below, so it needs no callback param at all). This
    // screen carries no playback-session code for either: onBackground's caller (NourTubeApp.kt's
    // player route) just pops this back-stack entry, since PlaybackService already keeps the
    // session/notification running independent of this screen's lifecycle -- see that service's
    // own class doc.
    onBackground: () -> Unit = {},
    // Round 5 Task 11's "Popup" panel button -- same "this screen carries no playback-session code"
    // shape as onBackground above: onPopup's caller (NourTubeApp.kt's player route) pops this
    // back-stack entry (playback keeps running, exactly like onBackground) and starts
    // com.nourtube.app.popup.PopupPlayerService, itself attached to the same already-running
    // session. Gated by isPopupPlayerUnlocked, read directly off this screen's own PlayerViewModel
    // (session-only-shaped state, like isBackgroundPlaybackUnlocked above) rather than hoisted as a
    // param -- see PlayerViewModel.isPopupPlayerUnlocked's doc.
    onPopup: () -> Unit = {},
    onAddToPlaylist: () -> Unit = {},
    // Round 5 Task 8's settings sheet + gesture params. Every value/callback pair here is plain
    // (no :library-api types) and, except for the sheet's own visibility (owned locally below,
    // since PlayerSettingsSheet lives in :player), ultimately round-trips through :app's
    // PlayerLibraryBridge to :library-api's persisted PlayerPrefs -- see PlayerSettingsSheet's and
    // PlayerLibraryBridge's class docs. Defaults match PlayerPrefs' own documented defaults.
    resizeMode: ResizeMode = ResizeMode.FIT,
    onSelectResizeMode: (ResizeMode) -> Unit = {},
    repeatEnabled: Boolean = false,
    onToggleRepeat: () -> Unit = {},
    brightnessGestureEnabled: Boolean = true,
    onToggleBrightnessGesture: () -> Unit = {},
    zoomGestureEnabled: Boolean = true,
    onToggleZoomGesture: () -> Unit = {},
    holdSpeed: HoldSpeedOption = HoldSpeedOption.X3,
    onSelectHoldSpeed: (HoldSpeedOption) -> Unit = {},
    // Round 5 Task 10's GreenTuber-style "Auto-queue" switch, shown on RelatedVideosSection's own
    // header (see that composable's doc for placement) -- round-trips through :app's
    // PlayerLibraryBridge to :library-api's persisted PlayerPrefs, the same as resizeMode/
    // repeatEnabled/etc. above.
    autoQueueEnabled: Boolean = false,
    onToggleAutoQueue: () -> Unit = {},
    // Left-half vertical drag over the video surface reports brightness this way rather than
    // touching the Activity window directly -- :player has no Activity dependency at all. See
    // NourTubeApp.kt's player route for the app-side implementation (mutates the hosting Activity's
    // Window.attributes.screenBrightness).
    onSetBrightness: (Float) -> Unit = {},
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val controlsUiState by viewModel.controlsUiState.collectAsStateWithLifecycle()
    val isExportingClip by viewModel.isExportingClip.collectAsStateWithLifecycle()
    val clipProgress by viewModel.clipProgress.collectAsStateWithLifecycle()
    val isDownloadsUnlocked by viewModel.isDownloadsUnlocked.collectAsStateWithLifecycle()
    val isScreenRecordUnlocked by viewModel.isScreenRecordUnlocked.collectAsStateWithLifecycle()
    // Session-only settings-sheet state (never persisted -- see PlayerViewModel.sleepTimerMinutes'
    // and .isMuted's class docs for why), as opposed to resizeMode/repeatEnabled/*GestureEnabled/
    // holdSpeed above, which are all hoisted params round-tripping through :app's PlayerPrefs.
    val isMuted by viewModel.isMuted.collectAsStateWithLifecycle()
    val sleepTimerMinutes by viewModel.sleepTimerMinutes.collectAsStateWithLifecycle()
    // Round 5 Task 9: "Music player" mode is pure :player-internal session state (like isMuted/
    // sleepTimerMinutes above) -- read directly from the ViewModel rather than hoisted from :app.
    // isBackgroundPlaybackUnlocked was already exposed by PlayerViewModel (Round 2) but never
    // consumed by any UI until now -- see its own class doc.
    val isMusicPlayerMode by viewModel.isMusicPlayerMode.collectAsStateWithLifecycle()
    val isBackgroundPlaybackUnlocked by viewModel.isBackgroundPlaybackUnlocked.collectAsStateWithLifecycle()
    val isPopupPlayerUnlocked by viewModel.isPopupPlayerUnlocked.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val frameCapture = remember { FrameCapture() }
    val screenshotSaver = remember { ScreenshotSaver(context.applicationContext) }
    var playerView by remember { mutableStateOf<PlayerView?>(null) }
    // Round 20: the custom overlay controls (top quality/CC/speed/settings/fullscreen row + the
    // right-side action icons) used to always show. Now they follow the PlayerView's own
    // tap-to-show/hide controller, so a tap on the video reveals/hides them together — a clean
    // video by default. Starts visible (matches the controller's initial shown state).
    var controlsVisible by remember { mutableStateOf(true) }
    // v1.9.3: the Live TV player's screen lock, now here too (owner: they want it on every player).
    // Input-only — the video keeps playing, every control just stops listening. See NourScreenLock.
    var isLocked by remember { mutableStateOf(false) }
    // Bumped on every tap so the auto-hide countdown below restarts, exactly like the IPTV player's
    // `interactionTick`. Needed since v1.9.2: with Media3's controller disabled, its auto-hide went
    // with it, and without this the top bar / action icons / ±10s row would never go away again.
    var controlsInteractionTick by remember { mutableStateOf(0) }
    LaunchedEffect(controlsVisible, controlsInteractionTick) {
        if (controlsVisible) {
            kotlinx.coroutines.delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }
    // Owned locally, unlike every other settings-sheet value above: PlayerSettingsSheet itself
    // lives in :player (it needs no app-level data to exist), so its visibility never needs to
    // cross the :app boundary the way its rows' persisted values do.
    var showSettingsSheet by remember { mutableStateOf(false) }
    // Round 6 Task 3: consolidates this screen's two separate "Download" icons -- the video
    // overlay's own icon below and VideoInfoPanel's ActionRow icon -- into a single chooser
    // ([DownloadChooserSheet]) offering "Full video" vs. "Download part", rather than each icon
    // triggering a full-video download directly. Both icons stay wrapped in the exact same
    // `LockedFeatureGate(isDownloadsUnlocked)` they always were, so reaching this chooser at all
    // already implies downloads are unlocked -- the chooser itself needs no gate of its own.
    var showDownloadChooser by remember { mutableStateOf(false) }
    // Whether the clip/segment RangeSlider + "Download segment" button overlay is showing.
    // Defaults to false -- this is the fix for the user complaint (screenshots 18/19): that
    // overlay used to render unconditionally over the video as soon as the duration was known,
    // permanently sitting on top of the seek bar and blocking normal seeking/watching. Only the
    // download chooser's "Download part" option sets this true (see DownloadChooserSheet below);
    // the clip editor's own "X" close button sets it back to false. See shouldShowClipEditor's
    // doc (ClipTrimming.kt) for the combined visibility rule against `durationMs`.
    var showClipEditor by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is PlayerUiEvent.Message -> snackbarHostState.showSnackbar(context.getString(event.textRes))
            }
        }
    }

    // "Resumed from 3:20 · Start over" — shown once, right after a part-watched video resumes, so
    // the owner always has a one-tap way back to the beginning (v1.9.3).
    val resumedFromMs by viewModel.resumedFromMs.collectAsStateWithLifecycle()
    LaunchedEffect(resumedFromMs) {
        if (resumedFromMs > 0) {
            val result = snackbarHostState.showSnackbar(
                message = "Resumed from ${com.nourtube.app.core.ui.components.formatTime(resumedFromMs)}",
                actionLabel = "Start over",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) viewModel.playerConnection.seekTo(0)
            viewModel.clearResumeNotice()
        }
    }

    // Round 9 resume-on-rewatch: persist the playback position every few seconds while the player
    // is open, and once more when it leaves composition (back/auto-advance), so reopening the video
    // resumes where the user stopped. The store clears the entry near completion (see
    // ResumePositionSource) so a finished video never reappears as "resume".
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(5_000)
            viewModel.saveProgress()
        }
    }
    DisposableEffect(Unit) {
        onDispose { viewModel.saveProgress() }
    }

    // Round 26: pressing Back while a video is playing asks "keep playing in the background or stop?"
    // (matching the IPTV player). "Keep playing" pops the screen but leaves the PlaybackService
    // session running — the mini-player continues from the SAME position (it's the same live
    // session, not a restart). "Stop" tears the session down. Only intercepted when actually playing
    // and not in fullscreen (the scaffold's fullscreen Back exits fullscreen there).
    var showBackChoice by remember { mutableStateOf(false) }
    // System PiP: while this full player is on screen it owns the bridge (the mini-player/popup
    // are unaffected — their playback lives in PlaybackService either way). Play/pause and
    // prev/next on the PiP window drive the SAME session player the on-screen controls use.
    val isInPip by PipBridge.isInPip.collectAsStateWithLifecycle()
    DisposableEffect(queuedVideos) {
        PipBridge.registration = PipBridge.Registration(
            isPlaying = { viewModel.playerConnection.isPlaying.value },
            togglePlayPause = {
                viewModel.playerConnection.player?.let { if (it.isPlaying) it.pause() else it.play() }
            },
            playNext = if (queuedVideos.isNotEmpty()) {
                { queuedVideos.firstOrNull()?.let(onPlayQueued) }
            } else {
                null
            },
            // Matches the on-screen ⏮: a watch session's "previous" restarts the current video.
            playPrevious = { viewModel.playerConnection.player?.seekTo(0) },
        )
        onDispose { PipBridge.registration = null }
    }

    androidx.activity.compose.BackHandler(enabled = uiState is PlayerUiState.Ready && !isFullscreen) {
        showBackChoice = true
    }
    if (showBackChoice) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showBackChoice = false },
            title = { Text("Leave the player?") },
            text = { Text("Keep playing in the background, or stop it?") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showBackChoice = false
                    onBackground()
                }) { Text("Keep playing") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = {
                    showBackChoice = false
                    viewModel.playerConnection.stop()
                    onBackground()
                }) { Text("Stop") }
            },
        )
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { innerPadding ->
        Box(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentAlignment = Alignment.Center,
        ) {
            when (val state = uiState) {
                is PlayerUiState.Loading -> CircularProgressIndicator()

                // Round 25 replaced a raw Text(state.message) -- the "Failed to resolve stream options
                // for videoId=…" screen -- with a friendly heading, Retry (transient blips recover) and
                // Go back (onBackground pops the player without stopping other playback). It also
                // dropped the message entirely, which cost more than it saved: every failure then read
                // the same, so a YouTube outage, a dead connection and a DASH-only live stream were
                // indistinguishable on screen and absent from the log. The messages themselves are
                // written for a person now, so the right fix is to show them, not to hide them.
                is PlayerUiState.Error -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // The Activity context, already wrapped in the app's chosen language.
                    val errorContext = LocalContext.current
                    Icon(
                        Icons.Outlined.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(48.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    // The headline moves with the failure now. It used to be the fixed string
                    // "This video can't be played", which was simply false for the failure this
                    // app was measured on: a device-level VPN whose exit address YouTube refuses.
                    // The video is fine there; the address isn't. See PlayerUiState.Error.
                    // state.headline/state.message are the ENGLISH sentences :core-common
                    // produced (it is compiled into the desktop build and has no resources). When
                    // the failure's kind came along with them, the same failure is looked up in
                    // this app's translated strings instead, so an Arabic app reads Arabic.
                    Text(
                        state.failureKind?.let { networkFailureHeadlineText(errorContext, it) }
                            ?: state.headline,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(4.dp))
                    // The specific reason, not a fixed guess. This line used to read "It may be
                    // unavailable, private, or restricted in your region." for every failure alike,
                    // which threw away the one thing the app had already worked out: videoDetailsErrorMessage()
                    // distinguishes a blocked video from a dropped connection from a YouTube refusal,
                    // and each wants a different response from the person reading it.
                    Text(
                        state.messageRes?.let { stringResource(it) }
                            ?: state.failureKind?.let {
                                networkFailureText(errorContext, it, state.vpnActive)
                            }
                            ?: state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                    // Muse 5 (solution 4): a final failure names its raw error code, so a report
                    // from the device says exactly what failed instead of "it just spins/errors".
                    state.errorCode?.let { code ->
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Code: $code",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBackground) { Text(stringResource(R.string.player_go_back)) }
                        Button(onClick = { viewModel.retry() }) { Text(stringResource(R.string.player_retry)) }
                    }
                }

                is PlayerUiState.Ready -> {
                    val connectedPlayer = viewModel.playerConnection.player

                    // Applies the settings sheet's "Repeat" toggle (bridged from :library-api's
                    // persisted PlayerPrefs) to the actual player -- see
                    // PlayerViewModel.setRepeatEnabled's class doc for why this specific
                    // LaunchedEffect, keyed on the bridged value, is what applies it: both on every
                    // toggle and once eagerly when a persisted "on" value first arrives for this
                    // freshly opened video (PlayerConnection.playStream itself never touches repeat
                    // mode).
                    LaunchedEffect(repeatEnabled) { viewModel.setRepeatEnabled(repeatEnabled) }

                    // Duration isn't available from any metadata field in this data path — it's
                    // read directly off the connected Player once playback reaches STATE_READY,
                    // per the player's own clock rather than a value plumbed through Stream/
                    // ContentSource.
                    var durationMs by remember { mutableStateOf(0L) }
                    var clipRange by remember { mutableStateOf(0f..0f) }
                    // Live position + playing state for the unified controls (below). Polled at 2Hz —
                    // the same rate the IPTV player uses — which is what drives the progress bar and
                    // the elapsed/remaining labels.
                    var nourPositionMs by remember { mutableStateOf(0L) }
                    var nourIsPlaying by remember { mutableStateOf(false) }
                    var nourShuffle by remember { mutableStateOf(false) }
                    LaunchedEffect(connectedPlayer) {
                        while (true) {
                            nourPositionMs = connectedPlayer?.currentPosition ?: 0L
                            nourIsPlaying = connectedPlayer?.isPlaying == true
                            nourShuffle = connectedPlayer?.shuffleModeEnabled == true
                            kotlinx.coroutines.delay(500)
                        }
                    }
                    // Round 21: the seek-gesture preview delta (ms), non-null only while a horizontal
                    // scrub drag is in progress — drives the centered "+Ns / -Ns" chip over the video.
                    var seekPreviewDeltaMs by remember { mutableStateOf<Long?>(null) }
                    // Target for the top bar's queue icon: "scrolls/reveals the queue" is
                    // implemented as bringing the (already-rendered, further down this same
                    // scrollable Column) QueueSection into view, rather than a separate expand/
                    // collapse mechanism -- the queue is always visible once populated, the icon
                    // just jumps to it.
                    val queueBringIntoViewRequester = remember { BringIntoViewRequester() }
                    // Read via rememberUpdatedState (not captured directly) so the DisposableEffect
                    // below -- keyed only on connectedPlayer, not on this lambda -- always invokes
                    // the latest onPlaybackEnded passed in, even across recompositions that give it
                    // a new lambda instance without the connected Player itself changing.
                    val latestOnPlaybackEnded by rememberUpdatedState(onPlaybackEnded)

                    DisposableEffect(connectedPlayer) {
                        fun refreshDurationIfReady() {
                            val duration = connectedPlayer?.duration ?: C.TIME_UNSET
                            if (duration != C.TIME_UNSET && duration > 0L && duration != durationMs) {
                                durationMs = duration
                                clipRange = 0f..duration.toFloat()
                            }
                        }
                        // One [PlaybackEndedGuard] per connected-player session (recreated whenever
                        // this effect's key changes) -- see its class doc for why the guard, not
                        // the listener itself, is what makes onPlaybackEnded fire exactly once per
                        // transition into STATE_ENDED.
                        val playbackEndedGuard = PlaybackEndedGuard()
                        val listener = object : Player.Listener {
                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_READY) refreshDurationIfReady()
                                if (playbackEndedGuard.onPlaybackStateChanged(playbackState)) {
                                    latestOnPlaybackEnded()
                                }
                            }
                        }
                        connectedPlayer?.addListener(listener)
                        // Covers the case where playback was already STATE_READY by the time this
                        // effect attaches the listener (no onPlaybackStateChanged fires for a state
                        // reached before the listener existed).
                        if (connectedPlayer?.playbackState == Player.STATE_READY) refreshDurationIfReady()
                        onDispose { connectedPlayer?.removeListener(listener) }
                    }

                    // N5: whenever the clip editor is opened, default the clip's *start* to the
                    // current playback position (read live off the connected Player, the same clock
                    // durationMs comes from). The end is left where it is -- at the video's end,
                    // from the DisposableEffect above -- for the user to set manually. This makes
                    // "clip from where I'm watching now" the one-tap default; the numeric fields and
                    // the "start = now" button below let the user adjust either bound afterwards.
                    LaunchedEffect(showClipEditor) {
                        if (showClipEditor && durationMs > 0L) {
                            val end = clipRange.endInclusive.toLong().coerceIn(1L, durationMs)
                            val pos = (connectedPlayer?.currentPosition ?: 0L)
                                .coerceIn(0L, (end - 1_000L).coerceAtLeast(0L))
                            clipRange = pos.toFloat()..end.toFloat()
                        }
                    }

                    // Video pinned at a fixed 16:9 aspect ratio at the top; the play queue (when
                    // non-empty) scrolls below it, GreenTuber-style -- the same "video on top,
                    // content below" shape Round 5's later rich-player-page task extends with
                    // title/description/related videos.
                    // Boxed so the screen lock can cover the WHOLE player — search bar, video, info
                    // panel, queue and related list — rather than only the video (owner: "make lock
                    // cover all screen in youtube"). Inline, the content below the video scrolls, so
                    // covering just the video would have left it scrollable while "locked".
                    Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        // Fullscreen (Round 6 Task 7): the video Box fills the whole screen and the
                        // scrolling info/queue/related content below is dropped entirely, so
                        // Fit/Fill/Zoom (and pinch) finally have a non-16:9 area to act on. Inline,
                        // the original 16:9-video-on-top, scroll-below layout is unchanged.
                        modifier = if (isFullscreen || isInPip) {
                            Modifier.fillMaxSize().background(Color.Black)
                        } else {
                            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        },
                    ) {
                        // Round 24: a slim search bar above the video (hidden in fullscreen). Tapping
                        // it opens search; the mini-player keeps this video playing meanwhile.
                        if (!isFullscreen && !isInPip) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(onClick = onSearch)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Outlined.Search,
                                    contentDescription = "Search",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "Search",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                        Box(
                            modifier = if (isFullscreen || isInPip) {
                                Modifier.fillMaxSize()
                            } else {
                                Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                            },
                        ) {
                            // Round 5 Task 9's "Music player" (audio-only) mode: the video surface
                            // is fully out of composition (not just hidden) while active -- see
                            // MusicPlayerCard's own doc and PlayerViewModel.setMusicPlayerMode's
                            // for why. Toggling back to false recreates a fresh AndroidView/
                            // PlayerView below ("re-attaches the surface"), which is safe: the
                            // underlying Player/session in PlaybackService was never paused or
                            // released, only its video track was disabled/re-enabled.
                            if (isMusicPlayerMode) {
                                MusicPlayerCard(
                                    thumbnailUrl = videoDetails?.video?.thumbnailUrl,
                                    title = videoDetails?.video?.title,
                                    onSwitchToVideo = { viewModel.setMusicPlayerMode(false) },
                                )
                            } else {
                                AndroidView(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .videoSurfaceGestures(
                                            brightnessGestureEnabled = brightnessGestureEnabled,
                                            onSetBrightness = onSetBrightness,
                                            // Round 21: always-on volume + seek gestures (per the
                                            // owner's request). Volume rides the player's own 0..1
                                            // level via PlayerConnection; seek reads the live player.
                                            volumeGestureEnabled = true,
                                            onGetVolume = { viewModel.playerConnection.getVolume() },
                                            onSetVolume = { viewModel.playerConnection.setVolume(it) },
                                            seekGestureEnabled = true,
                                            onSeekPreview = { seekPreviewDeltaMs = it },
                                            onSeekCommit = { deltaMs ->
                                                viewModel.playerConnection.player?.let { player ->
                                                    player.seekTo(seekTargetMs(player.currentPosition, deltaMs, player.duration))
                                                }
                                            },
                                            zoomGestureEnabled = zoomGestureEnabled,
                                            onPinchResize = { zoomIn ->
                                                onSelectResizeMode(if (zoomIn) ResizeMode.ZOOM else ResizeMode.FIT)
                                            },
                                            holdSpeedMultiplier = holdSpeed.multiplier,
                                            isPlaying = { connectedPlayer?.isPlaying == true },
                                            // Delegated to the ViewModel (rather than a local
                                            // speedBeforeHold var owned here, as this originally worked)
                                            // so the "restore only if the T7 speed menu didn't change
                                            // it mid-hold" guard is unit-testable -- see
                                            // PlayerViewModel.beginHoldSpeedGesture/
                                            // .endHoldSpeedGesture's docs (review finding 2, Round 5
                                            // Task 8).
                                            onHoldSpeedStart = viewModel::beginHoldSpeedGesture,
                                            onHoldSpeedEnd = viewModel::endHoldSpeedGesture,
                                            // Double-tap right = +10s, left = -10s. Reads the live
                                            // player each time (not a captured position) and clamps
                                            // to [0, duration] via the tested seekTargetMs helper.
                                            onDoubleTapSeek = { forward ->
                                                viewModel.playerConnection.player?.let { player ->
                                                    val delta = if (forward) SEEK_INCREMENT_MS else -SEEK_INCREMENT_MS
                                                    player.seekTo(seekTargetMs(player.currentPosition, delta, player.duration))
                                                }
                                            },
                                            onSingleTap = {
                                                controlsVisible = !controlsVisible
                                                controlsInteractionTick++
                                            },
                                        ),
                                    factory = { androidContext ->
                                        PlayerView(androidContext).apply {
                                            player = viewModel.playerConnection.player
                                            playerView = this
                                            // Publish this surface's on-screen bounds so a screen
                                            // recording started here crops to just the video (the
                                            // service falls back to a full-screen mirror without it).
                                            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                                                val loc = IntArray(2)
                                                v.getLocationOnScreen(loc)
                                                onVideoRectChanged(
                                                    android.graphics.Rect(
                                                        loc[0], loc[1], loc[0] + v.width, loc[1] + v.height,
                                                    ),
                                                )
                                            }
                                            // Keep the screen awake while watching (user complaint:
                                            // the phone dimmed/locked during YouTube playback).
                                            keepScreenOn = true
                                            // v1.9.2: Media3's built-in controller is OFF. NourTube's
                                            // unified controls (NourPlayerControls) are the player's
                                            // one control surface now, and the two bottom bars would
                                            // otherwise stack on top of each other. This View is just
                                            // the video surface; `controlsVisible` — which gates all
                                            // the Compose overlay chrome — is driven by the single-tap
                                            // handler in videoSurfaceGestures below instead of by this
                                            // controller's visibility listener.
                                            useController = false
                                        }
                                    },
                                    update = { view ->
                                        view.player = viewModel.playerConnection.player
                                        view.resizeMode = resizeMode.toPlayerViewResizeMode()
                                        playerView = view
                                    },
                                    // "Music player" mode (Round 5 Task 9) can now dispose this
                                    // AndroidView mid-session (toggling into audio-only mode removes
                                    // it from composition, toggling back creates a fresh one) far
                                    // more often than the old "once per player screen exit"
                                    // lifecycle -- so, unlike before, explicitly detach the Player
                                    // from the disposed PlayerView rather than leaving it bound to a
                                    // View that's about to be thrown away. The underlying
                                    // Player/session itself is untouched.
                                    onRelease = { view ->
                                        view.player = null
                                        onVideoRectChanged(null)
                                    },
                                )
                            }

                            // Round 21: seek-gesture preview chip — the "+1:15 / -0:20" bubble shown
                            // centered over the video while a horizontal scrub drag is in progress.
                            seekPreviewDeltaMs?.let { delta ->
                                val sign = if (delta >= 0) "+" else "-"
                                Text(
                                    text = "$sign${formatSeekMs(abs(delta))}",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier
                                        .align(Alignment.Center)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Color.Black.copy(alpha = 0.6f))
                                        .padding(horizontal = 18.dp, vertical = 10.dp),
                                )
                            }

                            // One flag for the whole overlay chrome — the unified control bar, the
                            // top bar, the ±10s row and the right-hand action column all show and
                            // hide together on a tap. Music mode has no video surface to tap (and
                            // nothing to keep clean), so its controls stay up.
                            val overlayControlsVisible = (isMusicPlayerMode || controlsVisible) && !isLocked

                            // NourTube's unified player controls over the video — progress + times +
                            // repeat · ⏮ · ⏯ · ⏭ · 🔀, identical to the IPTV player. Since v1.9.2
                            // this is the DEFAULT control layout (not a skin opt-in) and it replaces
                            // Media3's own controller UI, which is why `useController = false` above:
                            // two bottom control bars would otherwise draw on top of each other.
                            //
                            // ⏭ plays the next video in the play queue (a random one when shuffle is
                            // on); ⏮ restarts the current video, since a watch session has no
                            // "previous" item to step back to. Shuffle rides the session player's own
                            // `shuffleModeEnabled` so the in-app button and the notification's
                            // shuffle button are the same switch.
                            // v1.9.4: tap-to-show, not persistent — the owner wants the video clean
                            // until they ask for the controls. Shares `controlsVisible` (and its
                            // 10s auto-hide) with the top bar and the ±10s row, so one tap moves
                            // the whole chrome together. Music mode has no video to keep clean.
                            if (overlayControlsVisible) {
                                val nextQueued = when {
                                    queuedVideos.isEmpty() -> null
                                    nourShuffle -> queuedVideos.random()
                                    else -> queuedVideos.first()
                                }
                                com.nourtube.app.core.ui.components.NourPlayerControls(
                                    accent = controlsAccent,
                                    isPlaying = nourIsPlaying,
                                    positionMs = nourPositionMs,
                                    durationMs = durationMs,
                                    onPlayPause = { controlsInteractionTick++; connectedPlayer?.let { if (it.isPlaying) it.pause() else it.play() } },
                                    onSeekTo = { pos -> controlsInteractionTick++; connectedPlayer?.seekTo(pos) },
                                    onSkipPrevious = { connectedPlayer?.seekTo(0) },
                                    onSkipNext = { nextQueued?.let(onPlayQueued) },
                                    hasNext = nextQueued != null,
                                    repeat = if (repeatEnabled) {
                                        com.nourtube.app.core.ui.components.NourRepeat.ONE
                                    } else {
                                        com.nourtube.app.core.ui.components.NourRepeat.OFF
                                    },
                                    onCycleRepeat = onToggleRepeat,
                                    shuffleOn = nourShuffle,
                                    onToggleShuffle = {
                                        connectedPlayer?.let {
                                            it.shuffleModeEnabled = !it.shuffleModeEnabled
                                            nourShuffle = it.shuffleModeEnabled
                                        }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f))))
                                        .padding(bottom = 8.dp, top = 6.dp),
                                )
                            }

                            // ±10s, revealed by a tap like the rest of the overlay chrome. The
                            // unified 5-button row deliberately has no room for these (owner's
                            // reference layout), and Media3's own rewind/fast-forward buttons went
                            // away with its controller — the double-tap and horizontal-swipe seek
                            // gestures still work regardless.
                            if (controlsVisible && !isMusicPlayerMode && !isLocked) {
                                Row(
                                    modifier = Modifier.align(Alignment.Center),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                                ) {
                                    IconButton(onClick = {
                                        connectedPlayer?.let { it.seekTo(seekTargetMs(it.currentPosition, -SEEK_INCREMENT_MS, it.duration)) }
                                    }) {
                                        Icon(
                                            Icons.Outlined.Replay10,
                                            "Back 10 seconds",
                                            tint = Color.White,
                                            modifier = Modifier.size(40.dp),
                                        )
                                    }
                                    IconButton(onClick = {
                                        connectedPlayer?.let { it.seekTo(seekTargetMs(it.currentPosition, SEEK_INCREMENT_MS, it.duration)) }
                                    }) {
                                        Icon(
                                            Icons.Outlined.Forward10,
                                            "Forward 10 seconds",
                                            tint = Color.White,
                                            modifier = Modifier.size(40.dp),
                                        )
                                    }
                                }
                            }

                            // GreenTuber-style top overlay row: quality/speed/caption chips plus
                            // queue/settings icons — shown with the rest of the chrome, so the video
                            // is clean until tapped.
                            if (overlayControlsVisible) {
                                PlayerControlsTopBar(
                                    controlsUiState = controlsUiState,
                                    onSelectVariant = viewModel::selectVariant,
                                    onSelectSpeed = viewModel::selectSpeed,
                                    onSelectSubtitle = viewModel::selectSubtitle,
                                    hasQueue = queuedVideos.isNotEmpty(),
                                    onQueueClick = {
                                        coroutineScope.launch { queueBringIntoViewRequester.bringIntoView() }
                                    },
                                    onOpenSettings = { showSettingsSheet = true },
                                    isFullscreen = isFullscreen,
                                    onToggleFullscreen = onToggleFullscreen,
                                    modifier = Modifier.align(Alignment.TopStart),
                                )
                            }

                            // LAST child of the video Box, so it covers every control above and
                            // swallows the touches that would otherwise reach them.
                            if (isLocked) {
                                com.nourtube.app.core.ui.components.NourScreenLock(
                                    onUnlock = {
                                        isLocked = false
                                        controlsVisible = true
                                        controlsInteractionTick++
                                    },
                                )
                            }
                        }

                        if (!isFullscreen && !isInPip && shouldShowClipEditor(showClipEditor, durationMs)) {
                            val startMs = clipRange.start.toLong()
                            val endMs = clipRange.endInclusive.toLong()
                            LockedFeatureGate(unlocked = isDownloadsUnlocked, onLockedClick = onUpgradeClick) {
                                // Sits BELOW the video (not over it), so the picture stays visible
                                // and the Download button is always on screen.
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "Download part",
                                            style = MaterialTheme.typography.titleMedium,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(onClick = { showClipEditor = false }) {
                                            Icon(Icons.Outlined.Close, contentDescription = "Close clip editor")
                                        }
                                    }
                                    Text(
                                        text = "${formatClipTimeLabel(startMs)} – ${formatClipTimeLabel(endMs)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ClipTimeField(
                                            label = "Start",
                                            ms = startMs,
                                            onChange = { newStart ->
                                                val clamped = newStart
                                                    .coerceIn(0L, (endMs - 1_000L).coerceAtLeast(0L))
                                                clipRange = clamped.toFloat()..clipRange.endInclusive
                                            },
                                        )
                                        Spacer(modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            val pos = (connectedPlayer?.currentPosition ?: 0L)
                                                .coerceIn(0L, (endMs - 1_000L).coerceAtLeast(0L))
                                            clipRange = pos.toFloat()..clipRange.endInclusive
                                        }) { Text("Use current time") }
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        ClipTimeField(
                                            label = "End",
                                            ms = endMs,
                                            onChange = { newEnd ->
                                                val clamped = newEnd.coerceIn(startMs + 1_000L, durationMs)
                                                clipRange = clipRange.start..clamped.toFloat()
                                            },
                                        )
                                        Spacer(modifier = Modifier.weight(1f))
                                        TextButton(onClick = {
                                            val pos = (connectedPlayer?.currentPosition ?: 0L)
                                                .coerceIn(startMs + 1_000L, durationMs)
                                            clipRange = clipRange.start..pos.toFloat()
                                        }) { Text("Use current time") }
                                    }
                                    RangeSlider(
                                        value = clipRange,
                                        onValueChange = { clipRange = it },
                                        valueRange = 0f..durationMs.toFloat(),
                                    )
                                    Button(
                                        onClick = {
                                            val src = viewModel.clipSource()
                                            if (src != null) {
                                                ClipExportService.start(
                                                    context.applicationContext, src.first, src.second, startMs, endMs,
                                                )
                                                showClipEditor = false
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        "\u062c\u0627\u0631\u064a \u0627\u0644\u062a\u062d\u0645\u064a\u0644 \u0641\u064a \u0627\u0644\u0625\u0634\u0639\u0627\u0631\u0627\u062a",
                                                    )
                                                }
                                            }
                                        },
                                        enabled = !isExportingClip && isValidClipRange(startMs, endMs, durationMs),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        if (isExportingClip) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(18.dp),
                                                    strokeWidth = 2.dp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = "\u062c\u0627\u0631\u064a \u0627\u0644\u062a\u062d\u0645\u064a\u0644 $clipProgress%",
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                )
                                            }
                                        } else {
                                            Text("Download this part")
                                        }
                                    }
                                }
                            }
                        }

                        // Fullscreen (Round 6 Task 7) drops all below-video content -- the video
                        // Box above fills the screen, so there's nothing to scroll to anyway.
                        if (!isFullscreen && !isInPip) {
                            VideoInfoPanel(
                                besideDownloadActions = {
                                    // Owner request: Cut and Snapshot sit right beside Download.
                                    // Snapshot grabs the decoded VIDEO frame from the SurfaceView
                                    // (PixelCopy), never a screenshot of the app's UI.
                                    IconButton(onClick = {
                                        val surfaceView = playerView?.videoSurfaceView as? SurfaceView
                                        if (surfaceView != null) {
                                            viewModel.captureScreenshot(
                                                frameCapture = frameCapture,
                                                screenshotSaver = screenshotSaver,
                                                surfaceView = surfaceView,
                                                width = surfaceView.width,
                                                height = surfaceView.height,
                                            )
                                        } else {
                                            viewModel.onScreenshotSurfaceNotReady()
                                        }
                                    }) {
                                        Icon(Icons.Outlined.CameraAlt, contentDescription = "\u0644\u0642\u0637\u0629")
                                    }
                                    LockedFeatureGate(unlocked = isDownloadsUnlocked, onLockedClick = onUpgradeClick) {
                                        IconButton(onClick = { showClipEditor = true }) {
                                            Icon(Icons.Outlined.ContentCut, contentDescription = "\u0642\u0635")
                                        }
                                    }
                                },
                                extraActions = {
                                    PanelActionButton(
                                        icon = Icons.Outlined.WatchLater,
                                        tint = if (isInWatchLater) MaterialTheme.colorScheme.primary else null,
                                        label = "\u0644\u0627\u062d\u0642\u0627\u064b",
                                        onClick = onToggleWatchLater,
                                    )
                                    LockedFeatureGate(unlocked = isScreenRecordUnlocked, onLockedClick = onUpgradeClick) {
                                        PanelActionButton(
                                            icon = Icons.Outlined.FiberManualRecord,
                                            label = if (isRecording) "\u0625\u064a\u0642\u0627\u0641" else "\u062a\u0633\u062c\u064a\u0644",
                                            onClick = onToggleScreenRecord,
                                        )
                                    }
                                    PanelActionButton(
                                        icon = Icons.Outlined.Lock,
                                        label = "\u0642\u0641\u0644",
                                        onClick = {
                                            isLocked = true
                                            controlsVisible = false
                                        },
                                    )
                                },
                                videoDetails = videoDetails,
                                isDetailsLoading = isDetailsLoading,
                                detailsErrorMessage = detailsErrorMessage,
                                isLiked = isLiked,
                                onToggleLike = onToggleLike,
                                isDownloadsUnlocked = isDownloadsUnlocked,
                                isDownloadingFullVideo = isDownloadingFullVideo,
                                // Round 6 Task 3: this info-panel icon now opens the same download
                                // chooser as the video overlay's own Download icon above, instead of
                                // downloading the full video directly -- see showDownloadChooser's doc.
                                onDownloadFullVideo = { showDownloadChooser = true },
                                onUpgradeClick = onUpgradeClick,
                                onShare = onShare,
                                isSubscribed = isSubscribed,
                                onToggleSubscribe = onToggleSubscribe,
                                onOpenChannel = onOpenChannel,
                                isCommentsExpanded = isCommentsExpanded,
                                onToggleComments = onToggleComments,
                                isCommentsLoading = isCommentsLoading,
                                comments = comments,
                                commentsErrorMessage = commentsErrorMessage,
                                isBackgroundPlaybackUnlocked = isBackgroundPlaybackUnlocked,
                                onBackground = onBackground,
                                isPopupPlayerUnlocked = isPopupPlayerUnlocked,
                                onPopup = onPopup,
                                onAddToPlaylist = onAddToPlaylist,
                                isMusicPlayerMode = isMusicPlayerMode,
                                onToggleMusicPlayerMode = { viewModel.setMusicPlayerMode(!isMusicPlayerMode) },
                            )
                        }

                        if (!isFullscreen && !isInPip && queuedVideos.isNotEmpty()) {
                            QueueSection(
                                queuedVideos = queuedVideos,
                                onPlayQueued = onPlayQueued,
                                onRemoveQueued = onRemoveQueued,
                                onMoveQueuedUp = onMoveQueuedUp,
                                onMoveQueuedDown = onMoveQueuedDown,
                                // Lets the top bar's queue icon scroll this section into view --
                                // see queueBringIntoViewRequester's doc above.
                                modifier = Modifier.bringIntoViewRequester(queueBringIntoViewRequester),
                            )
                        }

                        val relatedVideos = videoDetails?.relatedVideos.orEmpty().filterNot { it.isPlaceholder() }
                        if (!isFullscreen && !isInPip && relatedVideos.isNotEmpty()) {
                            RelatedVideosSection(
                                relatedVideos = relatedVideos,
                                onVideoClick = onRelatedVideoClick,
                                onVideoOptions = onRelatedVideoOptions,
                                autoQueueEnabled = autoQueueEnabled,
                                onToggleAutoQueue = onToggleAutoQueue,
                            )
                        }
                    }

                    // LAST child of the full-screen Box, so it covers every part of the player and
                    // swallows the touches — including the scroll — that would reach them.
                    if (isLocked) {
                        com.nourtube.app.core.ui.components.NourScreenLock(
                            onUnlock = {
                                isLocked = false
                                controlsVisible = true
                                controlsInteractionTick++
                            },
                        )
                    }
                    }

                    if (showSettingsSheet) {
                        PlayerSettingsSheet(
                            onDismissRequest = { showSettingsSheet = false },
                            resizeMode = resizeMode,
                            onSelectResizeMode = onSelectResizeMode,
                            subtitles = controlsUiState.subtitles,
                            selectedSubtitleTrack = controlsUiState.selectedSubtitleTrack,
                            onSelectSubtitle = viewModel::selectSubtitle,
                            repeatEnabled = repeatEnabled,
                            onToggleRepeat = onToggleRepeat,
                            sleepTimerMinutes = sleepTimerMinutes,
                            onSelectSleepTimer = viewModel::selectSleepTimer,
                            isMuted = isMuted,
                            onToggleMute = viewModel::toggleMute,
                            brightnessGestureEnabled = brightnessGestureEnabled,
                            onToggleBrightnessGesture = onToggleBrightnessGesture,
                            zoomGestureEnabled = zoomGestureEnabled,
                            onToggleZoomGesture = onToggleZoomGesture,
                            holdSpeed = holdSpeed,
                            onSelectHoldSpeed = onSelectHoldSpeed,
                            variants = controlsUiState.variants,
                            selectedVariantIndex = controlsUiState.selectedVariantIndex,
                            onSelectVariant = viewModel::selectVariant,
                            speed = controlsUiState.speed,
                            onSelectSpeed = viewModel::selectSpeed,
                        )
                    }

                    if (showDownloadChooser) {
                        DownloadChooserSheet(
                            variants = controlsUiState.variants,
                            onSelectQuality = { variant ->
                                showDownloadChooser = false
                                coroutineScope.launch { snackbarHostState.showSnackbar("Downloading ${variant.qualityLabel}…") }
                                onDownloadVideoQuality(variant.url)
                            },
                            onSelectFullVideo = {
                                showDownloadChooser = false
                                coroutineScope.launch { snackbarHostState.showSnackbar("Downloading full video…") }
                                onDownloadFullVideo()
                            },
                            onSelectAudio = {
                                showDownloadChooser = false
                                coroutineScope.launch { snackbarHostState.showSnackbar("Downloading audio…") }
                                onDownloadAudio()
                            },
                            onSelectDownloadPart = {
                                showDownloadChooser = false
                                showClipEditor = true
                            },
                            onDismissRequest = { showDownloadChooser = false },
                        )
                    }
                }
            }
        }
    }
}

/**
 * N5: a compact `min : sec` numeric editor for one bound of the clip range. It reads its current
 * value from [ms] (split via [clipMinutesPart]/[clipSecondsPart]) and reports edits back as
 * milliseconds through [onChange] (rebuilt with [clipTimeToMs]), letting the user type an exact
 * start/end -- e.g. "from minute 0, second 12 to minute 2, second 7" -- rather than only dragging
 * the RangeSlider. Both this and the slider read/write the same `clipRange`, so they stay in sync.
 */
@Composable
private fun ClipTimeField(label: String, ms: Long, onChange: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
        )
        Spacer(modifier = Modifier.width(6.dp))
        ClipNumberField(value = clipMinutesPart(ms)) { minutes ->
            onChange(clipTimeToMs(minutes, clipSecondsPart(ms)))
        }
        Text(
            text = ":",
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        ClipNumberField(value = clipSecondsPart(ms)) { seconds ->
            onChange(clipTimeToMs(clipMinutesPart(ms), seconds))
        }
    }
}

/** A single small, digits-only [OutlinedTextField] backing one half of a [ClipTimeField] (N5). */
@Composable
private fun ClipNumberField(value: Int, onChange: (Int) -> Unit) {
    OutlinedTextField(
        value = value.toString(),
        onValueChange = { text ->
            // Keep only digits (drop a leading typed sign, letters, etc.) and cap the length so a
            // runaway value can't overflow the Long math in clipTimeToMs.
            onChange(text.filter(Char::isDigit).take(3).toIntOrNull() ?: 0)
        },
        singleLine = true,
        modifier = Modifier.width(64.dp),
        textStyle = LocalTextStyle.current,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
    )
}

/**
 * The player's "Download" chooser (Round 6 Task 3), opened by [PlayerScreen]'s
 * `showDownloadChooser` from either of its two Download icons -- the video overlay's own icon and
 * [VideoInfoPanel]'s `ActionRow` icon -- both still wrapped in the same
 * `LockedFeatureGate(isDownloadsUnlocked)` they always were, so reaching this sheet at all already
 * implies downloads are unlocked; it needs no gate of its own.
 *
 * - **Full video** ([onSelectFullVideo]) reuses the existing gated full-video download path
 *   unchanged (`PlayerScreen`'s `onDownloadFullVideo` -> `PlayerDownloadBridge`, wired in
 *   `NourTubeApp.kt`'s player route) -- not duplicated here.
 * - **Download part** ([onSelectDownloadPart]) doesn't download anything itself: it just reveals
 *   the clip/segment `RangeSlider` + "Download segment" button overlay (`showClipEditor`) so the
 *   user can pick a range first -- the actual clip export still goes through
 *   [PlayerViewModel.downloadSegment] from that overlay's own button.
 *
 * Replaces that clip overlay's old always-visible presentation, which used to permanently overlap
 * the seek bar and block normal seeking/watching (user complaint, screenshots 18/19) -- see
 * `showClipEditor`'s doc in [PlayerScreen] and [shouldShowClipEditor]'s doc (`ClipTrimming.kt`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DownloadChooserSheet(
    variants: List<StreamVariant>,
    onSelectQuality: (StreamVariant) -> Unit,
    onSelectFullVideo: () -> Unit,
    onSelectAudio: () -> Unit,
    onSelectDownloadPart: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest, sheetState = sheetState, modifier = modifier) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                text = stringResource(R.string.player_download),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            // One row per available (progressive/muxed) quality -- e.g. "720p", "360p" (N6).
            if (variants.isEmpty()) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.player_download_full)) },
                    leadingContent = { Icon(Icons.Outlined.Download, contentDescription = null) },
                    modifier = Modifier.clickable(onClick = onSelectFullVideo),
                )
            } else {
                variants.forEach { variant ->
                    ListItem(
                        headlineContent = {
                        Text(stringResource(R.string.player_download_video_quality, variant.qualityLabel))
                    },
                        leadingContent = { Icon(Icons.Outlined.Download, contentDescription = null) },
                        modifier = Modifier.clickable { onSelectQuality(variant) },
                    )
                }
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.player_download_audio_only)) },
                leadingContent = { Icon(Icons.Outlined.MusicNote, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onSelectAudio),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.player_download_part)) },
                leadingContent = { Icon(Icons.Outlined.ContentCut, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onSelectDownloadPart),
            )
        }
    }
}

/**
 * Shown instead of the video [AndroidView] while "Music player" (audio-only) mode is active
 * ([PlayerViewModel.isMusicPlayerMode]) -- fills the same 16:9 area the video surface normally
 * occupies with a centered thumbnail (or a music-note fallback when none is available), the
 * video's title, and a button to switch back to the video player. Real audio keeps playing
 * through the same [PlaybackService] session throughout -- this composable has zero interaction
 * with [PlayerViewModel]/[PlayerConnection]/playback state itself, matching [VideoInfoPanel]'s own
 * "pure params" contract; [onSwitchToVideo] is the only callback, wired by [PlayerScreen] directly
 * to `viewModel.setMusicPlayerMode(false)`.
 */
@Composable
private fun MusicPlayerCard(
    thumbnailUrl: String?,
    title: String?,
    onSwitchToVideo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(120.dp).clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Icon(
                    Icons.Outlined.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(120.dp),
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = title ?: stringResource(R.string.player_now_playing),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Spacer(modifier = Modifier.height(16.dp))
            Button(onClick = onSwitchToVideo) {
                Icon(Icons.Outlined.Videocam, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.player_switch_to_video))
            }
        }
    }
}

/**
 * GreenTuber-style top overlay row shown over the video: a scrollable row of quality/speed/caption
 * chips on the left, and a queue icon (only when [hasQueue]) plus a settings icon on the right.
 *
 * The caption chip is only shown when [PlayerControlsUiState.subtitles] is non-empty (most videos
 * have no captions at all) and the quality chip only when [PlayerControlsUiState.variants] is
 * non-empty (a still-loading or failed-to-resolve video) -- the speed chip has no such
 * precondition, since every video is speed-adjustable.
 *
 * [onOpenSettings] opens [PlayerSettingsSheet] (Round 5 Task 8) -- owned by [PlayerScreen] itself as
 * local `showSettingsSheet` state, not threaded in from `:app`, since the sheet needs no app-level
 * data to exist at all.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerControlsTopBar(
    controlsUiState: PlayerControlsUiState,
    onSelectVariant: (Int) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onSelectSubtitle: (SubtitleTrack?) -> Unit,
    hasQueue: Boolean,
    onQueueClick: () -> Unit,
    onOpenSettings: () -> Unit,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(modifier = Modifier.weight(1f))
        IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)),
        ) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = stringResource(R.string.player_settings),
                tint = Color.White,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        IconButton(
            onClick = onToggleFullscreen,
            modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.45f)),
        ) {
            Icon(
                if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                contentDescription = stringResource(
                if (isFullscreen) R.string.player_exit_fullscreen else R.string.player_enter_fullscreen,
            ),
                tint = Color.White,
            )
        }
    }
}

/** Caption-language chip: shows the selected language name (or "CC" when off) and opens a language/"Off" menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CaptionChip(
    subtitles: List<SubtitleTrack>,
    selected: SubtitleTrack?,
    onSelect: (SubtitleTrack?) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(selected?.languageName ?: stringResource(R.string.player_captions_none)) },
            leadingIcon = {
                Icon(Icons.Outlined.ClosedCaption, contentDescription = null, modifier = Modifier.size(18.dp))
            },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SubtitleMenuItems(subtitles = subtitles, selected = selected, onSelect = onSelect) { expanded = false }
        }
    }
}

/**
 * Shared "Off" + one-item-per-track subtitle menu content -- used by both [CaptionChip] (top bar)
 * and [PlayerSettingsSheet]'s "Captions" row so both entry points select captions through
 * identical behavior, rather than maintaining two copies of the same list. [onSelected] fires once
 * either item is clicked (regardless of which), letting each caller collapse its own `expanded`
 * state without this shared content needing to know about it.
 */
@Composable
fun SubtitleMenuItems(
    subtitles: List<SubtitleTrack>,
    selected: SubtitleTrack?,
    onSelect: (SubtitleTrack?) -> Unit,
    onSelected: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(R.string.player_off)) },
        leadingIcon = if (selected == null) {
            { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
        } else {
            null
        },
        onClick = {
            onSelect(null)
            onSelected()
        },
    )
    subtitles.forEach { track ->
        DropdownMenuItem(
            text = { Text(track.languageName) },
            leadingIcon = if (track == selected) {
                { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
            } else {
                null
            },
            onClick = {
                onSelect(track)
                onSelected()
            },
        )
    }
}

/** Quality chip: shows the selected quality's label (e.g. "720p") and opens a menu of every available quality. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QualityChip(
    variants: List<StreamVariant>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(variants.getOrNull(selectedIndex)?.qualityLabel ?: "") },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            variants.forEachIndexed { index, variant ->
                DropdownMenuItem(
                    text = { Text(variant.qualityLabel) },
                    leadingIcon = if (index == selectedIndex) {
                        { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    },
                )
            }
        }
    }
}

/** Speed chip: shows the current speed (e.g. "1x") and opens a menu of [PLAYBACK_SPEED_OPTIONS]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpeedChip(speed: Float, onSelect: (Float) -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        AssistChip(
            onClick = { expanded = true },
            label = { Text(formatSpeedLabel(speed)) },
            leadingIcon = { Icon(Icons.Outlined.Speed, contentDescription = null, modifier = Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            PLAYBACK_SPEED_OPTIONS.forEach { option ->
                DropdownMenuItem(
                    text = { Text(formatSpeedLabel(option)) },
                    leadingIcon = if (option == speed) {
                        { Icon(Icons.Outlined.CheckCircle, contentDescription = null) }
                    } else {
                        null
                    },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}

/**
 * The play-queue section shown below the video once [queuedVideos] is non-empty: a "Queue" header
 * followed by one [QueueRow] per queued video, in play order (the video that auto-plays next when
 * the current one ends is first). Queued videos come from the per-video options sheet's "Enqueue"
 * action (see `com.nourtube.app.VideoActionsViewModel`/`PlayQueue`, both in `:app`) -- `:player`
 * itself never depends on either; this section only receives the already-resolved [Video] list and
 * plain [onRemoveQueued]/[onMoveQueuedUp]/[onMoveQueuedDown] callbacks, same as every other
 * app-wired callback on [PlayerScreen].
 *
 * Round 6 Task 4: [onMoveQueuedUp]/[onMoveQueuedDown] let the user reorder the queue (promote/demote
 * a video so it plays sooner/later), each row wiring up/down arrows to
 * `com.nourtube.app.PlayQueue.moveUp`/`.moveDown` via `PlayerLibraryBridge`. Up/down arrows were
 * picked over drag-and-drop as the more robust option to land without a device to validate
 * touch-drag gesture handling on -- see that class's doc for the fuller rationale. A future
 * drag-to-reorder affordance could still be layered on top of the same [PlayQueue.move] this bridges
 * to, without touching [PlayQueue.moveUp]/[PlayQueue.moveDown] or this call site.
 */
@Composable
private fun QueueSection(
    queuedVideos: List<Video>,
    onPlayQueued: (Video) -> Unit,
    onRemoveQueued: (String) -> Unit,
    onMoveQueuedUp: (String) -> Unit,
    onMoveQueuedDown: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth().padding(16.dp)) {
        // Round 15: the count makes it obvious the WHOLE queue is here (scroll for the rest).
        Text(
            text = stringResource(R.string.player_queue_count, queuedVideos.size),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(8.dp))
        queuedVideos.forEachIndexed { index, video ->
            QueueRow(
                video = video,
                onPlay = { onPlayQueued(video) },
                onRemove = { onRemoveQueued(video.id) },
                canMoveUp = index > 0,
                onMoveUp = { onMoveQueuedUp(video.id) },
                canMoveDown = index < queuedVideos.lastIndex,
                onMoveDown = { onMoveQueuedDown(video.id) },
            )
        }
    }
}

/**
 * A single queued-video row: a small [QUEUE_THUMBNAIL_WIDTH]-wide thumbnail, a 2-line title, and
 * up/down/remove buttons. [canMoveUp]/[canMoveDown] disable the corresponding arrow at the queue's
 * ends (see [QueueSection]'s `forEachIndexed` call) rather than hiding it outright, so the row's
 * layout -- and every other row's horizontal alignment -- stays stable as videos move to/from an end.
 */
@Composable
private fun QueueRow(
    video: Video,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    canMoveUp: Boolean,
    onMoveUp: () -> Unit,
    canMoveDown: Boolean,
    onMoveDown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Round 9: tapping the thumbnail or title jumps straight to playing this queued video,
        // instead of the queue rows only supporting reorder/remove.
        AsyncImage(
            model = video.thumbnailUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(QUEUE_THUMBNAIL_WIDTH)
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(4.dp))
                .clickable(onClick = onPlay),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = video.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f).clickable(onClick = onPlay),
        )
        IconButton(onClick = onMoveUp, enabled = canMoveUp) {
            Icon(
                Icons.Outlined.KeyboardArrowUp,
                contentDescription = stringResource(R.string.player_move_up_in_queue),
            )
        }
        IconButton(onClick = onMoveDown, enabled = canMoveDown) {
            Icon(
                Icons.Outlined.KeyboardArrowDown,
                contentDescription = stringResource(R.string.player_move_down_in_queue),
            )
        }
        IconButton(onClick = onRemove) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = stringResource(R.string.player_remove_from_queue),
            )
        }
    }
}

/** Maps [ResizeMode] onto [PlayerView.setResizeMode]'s underlying [AspectRatioFrameLayout.RESIZE_MODE_*] ints -- applied on every recomposition via the video [AndroidView]'s `update` block. */
private fun ResizeMode.toPlayerViewResizeMode(): Int = when (this) {
    ResizeMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
    ResizeMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
    ResizeMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
}

/** Which of [videoSurfaceGestures]' three gestures a touch sequence has committed to, if any -- a fresh instance is tracked per gesture (per [awaitEachGesture] iteration), never shared across gestures. Not `private` (unlike the rest of this file's gesture internals) so [shouldStartPinch] is directly unit-testable. */
internal enum class VideoGestureMode { NONE, BRIGHTNESS, VOLUME, SEEK, PINCH, HOLD_SPEED }

/** Round 21: full-width horizontal drag maps to this much seek time (edge-to-edge = ±this/2). */
private const val SEEK_GESTURE_SPAN_MS = 120_000L

/**
 * Whether a second pointer joining mid-gesture inside [videoSurfaceGestures]'s `awaitEachGesture`
 * loop should switch [currentMode] to [VideoGestureMode.PINCH]. Pulled out as a pure, directly
 * unit-testable function to pin down review finding 1 (Round 5 Task 8): the pinch branch used to
 * fire unconditionally whenever `pointerCount >= 2`, even while [currentMode] was already
 * [VideoGestureMode.HOLD_SPEED] (i.e. a long-press-hold had already jumped playback to the hold
 * multiplier). A second finger landing anywhere on the surface mid-hold silently reassigned `mode`
 * away from `HOLD_SPEED`, so `videoSurfaceGestures`' `finally` block (which only called
 * `onHoldSpeedEnd()` `if (mode == VideoGestureMode.HOLD_SPEED)`) never ran it, leaving the video
 * stuck at the hold multiplier permanently.
 *
 * Documented choice, picked over the alternative: **hold-speed always wins over a same-touch pinch
 * once started.** A second finger touching down during an active hold is treated as inert noise on
 * top of the hold (the caller still consumes it via the `mode == VideoGestureMode.HOLD_SPEED`
 * branch, it just doesn't switch modes) rather than as a request to end the hold and hand off to
 * pinch. The rejected alternative -- calling `onHoldSpeedEnd()` first, then letting the pinch
 * proceed -- would make a second finger merely *resting* on the surface (plausible two-handed
 * usage, not necessarily deliberate pinch intent) silently cancel a hold-speed the user is still
 * actively performing with the first finger.
 */
internal fun shouldStartPinch(
    currentMode: VideoGestureMode,
    zoomGestureEnabled: Boolean,
    pointerCount: Int,
): Boolean = zoomGestureEnabled && pointerCount >= 2 && currentMode != VideoGestureMode.HOLD_SPEED

/**
 * Where playback should jump after a double-tap seek: [currentMs] plus [deltaMs] (negative =
 * rewind), clamped to `[0, durationMs]`. A non-positive [durationMs] (duration not known yet) means
 * only the lower bound applies. Pure/internal so [videoSurfaceGestures]' double-tap wiring stays
 * unit-testable without a Compose UI harness (Round 6 Task 7).
 */
internal fun seekTargetMs(currentMs: Long, deltaMs: Long, durationMs: Long): Long {
    val upperBound = if (durationMs > 0L) durationMs else Long.MAX_VALUE
    return (currentMs + deltaMs).coerceIn(0L, upperBound)
}

/**
 * Whether a tap whose pointer went down at [thisDownUptimeMs] falls within the double-tap window of
 * a previous tap recorded at [lastTapUptimeMs] (`0L` = no prior tap). The same-half (left/right)
 * check is applied separately at the call site, since the two together are what make a double-tap
 * *seek* (as opposed to two unrelated taps). Pure/internal for unit testing.
 */
internal fun isWithinDoubleTapWindow(lastTapUptimeMs: Long, thisDownUptimeMs: Long, doubleTapTimeoutMs: Long): Boolean =
    lastTapUptimeMs != 0L && (thisDownUptimeMs - lastTapUptimeMs) <= doubleTapTimeoutMs

/**
 * GreenTuber-style gestures over the video surface (Round 5 Task 8): a left-half vertical drag
 * adjusts screen brightness via the hoisted [onSetBrightness] (`:player` never touches the
 * Activity window directly -- see [PlayerScreen]'s own `onSetBrightness` param doc and
 * `NourTubeApp.kt`'s player route for the app-side implementation that actually applies it to the
 * hosting Activity's `Window`), a two-finger pinch toggles between [ResizeMode.ZOOM] and
 * [ResizeMode.FIT] via [onPinchResize] (`true` = pinch-out/zoom-in gesture), and long-pressing while
 * [isPlaying] temporarily jumps to [holdSpeedMultiplier] (`null` disables the gesture entirely --
 * [HoldSpeedOption.OFF]), restoring the previous speed via [onHoldSpeedEnd] on release.
 * [brightnessGestureEnabled]/[zoomGestureEnabled] independently gate their own gesture, matching
 * the settings sheet's two toggles. A second finger landing mid-*hold* never hands off to pinch --
 * see [shouldStartPinch]'s doc for why, and [PlayerViewModel.endHoldSpeedGesture]'s doc for the
 * matching rule on the speed-restore side.
 *
 * Round 6 Task 7 adds a fourth gesture: a **double-tap** on the right half seeks forward, on the
 * left half rewinds ([onDoubleTapSeek]`(forward)`). It's detected across gesture iterations via the
 * persistent `lastTap*` state below -- the *first* tap of a pair is left un-consumed (so it still
 * reaches [PlayerView]'s native tap-to-show-controls, per the "never swallow plain taps" contract
 * below), and only the confirmed *second* tap is consumed and turned into a seek.
 *
 * Hand-rolled (one manual [awaitEachGesture] loop) rather than composed from
 * `detectDragGestures`/`detectTapGestures`/`detectTransformGestures`: all three unconditionally
 * consume the initial pointer down as part of claiming the gesture (e.g. `detectTapGestures` calls
 * `down.consume()` immediately after `awaitFirstDown()`), which would swallow every plain tap
 * before it ever reaches [PlayerView]'s own native tap-to-show/hide-controls handling on this same
 * surface. This detector instead only calls `consume()` once a touch is actually recognized as one
 * of the gestures above -- movement past [ViewConfiguration.touchSlop][androidx.compose.ui.platform.ViewConfiguration.touchSlop]
 * for the drag/pinch, elapsed [ViewConfiguration.longPressTimeoutMillis][androidx.compose.ui.platform.ViewConfiguration.longPressTimeoutMillis]
 * for the long-press, or a confirmed second tap for the double-tap seek -- so an ordinary single
 * tap is never touched by it and falls through untouched.
 */
private fun Modifier.videoSurfaceGestures(
    brightnessGestureEnabled: Boolean,
    onSetBrightness: (Float) -> Unit,
    // Round 21: right-half vertical drag = player volume; horizontal drag = scrub-seek. onGetVolume
    // seeds the drag from the current level (no jump); onSeekPreview drives the on-screen "+Ns" chip
    // while dragging (null clears it); onSeekCommit applies the final seek on release.
    volumeGestureEnabled: Boolean,
    onGetVolume: () -> Float,
    onSetVolume: (Float) -> Unit,
    seekGestureEnabled: Boolean,
    onSeekPreview: (deltaMs: Long?) -> Unit,
    onSeekCommit: (deltaMs: Long) -> Unit,
    zoomGestureEnabled: Boolean,
    onPinchResize: (zoomIn: Boolean) -> Unit,
    holdSpeedMultiplier: Float?,
    isPlaying: () -> Boolean,
    onHoldSpeedStart: (multiplier: Float) -> Unit,
    onHoldSpeedEnd: () -> Unit,
    onDoubleTapSeek: (forward: Boolean) -> Unit,
    // v1.9.2: a plain tap toggles the overlay chrome. This used to fall through to PlayerView's own
    // controller (hence the "never swallow plain taps" contract documented above -- still honoured:
    // the tap is reported, never consumed), but that controller is disabled now that NourTube's
    // unified controls replaced it, so nothing else would react to a tap.
    onSingleTap: () -> Unit,
): Modifier = pointerInput(brightnessGestureEnabled, volumeGestureEnabled, seekGestureEnabled, zoomGestureEnabled, holdSpeedMultiplier) {
    // Persists across gestures within this same pointerInput instance (reset only when one of the
    // keys above changes) so a second drag continues from where the first left off, rather than
    // snapping back to the arbitrary 0.5f starting midpoint every time. There's no better initial
    // value to seed this from: onSetBrightness has no matching getter -- :player never reads the
    // Activity's actual current brightness, by design (see the class doc).
    var brightnessLevel = 0.5f
    // Volume, unlike brightness, HAS a getter (onGetVolume), so seed the drag from the player's
    // actual level so the first drag doesn't jump. Re-seeded at each gesture's start below.
    var volumeLevel = onGetVolume()
    // Accumulated horizontal-seek delta for the current SEEK gesture, committed on release.
    var seekDeltaMs = 0L

    // Persist the last plain tap across gestures (within this same pointerInput instance) so the
    // next gesture can tell whether it's the second tap of a double-tap. `0L` = no pending first
    // tap. `lastTapForward` records which half that first tap hit, so a left-then-right pair isn't
    // treated as a double-tap seek (Round 6 Task 7).
    var lastTapUptimeMs = 0L
    var lastTapForward = false

    // Wraps awaitEachGesture (rather than nesting inside it) because AwaitPointerEventScope --
    // awaitEachGesture's block receiver -- is a restricted-suspension scope: only its own
    // await*/consume members may be suspended on from inside it, so a plain kotlinx.coroutines
    // `coroutineScope`/`launch` call is illegal there. Wrapping it here instead makes `launch`
    // (itself a non-suspending call -- it just schedules a child coroutine and returns) available
    // for the long-press timer below, exactly how `detectTapGestures` itself is structured.
    coroutineScope {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val isLeftHalf = down.position.x < size.width / 2f
            val downForward = !isLeftHalf
            // Re-seed the volume drag from the live level and clear the seek accumulator per gesture.
            volumeLevel = onGetVolume()
            seekDeltaMs = 0L

            // Fast path: this down lands within the double-tap window of a prior same-half tap, so
            // it's the second tap of a double-tap. Seek, consume this whole gesture (so PlayerView's
            // native controller doesn't also toggle on it), and reset so a third quick tap starts a
            // fresh pair rather than chaining another seek off this one.
            if (isWithinDoubleTapWindow(lastTapUptimeMs, down.uptimeMillis, viewConfiguration.doubleTapTimeoutMillis) &&
                downForward == lastTapForward
            ) {
                lastTapUptimeMs = 0L
                onDoubleTapSeek(downForward)
                down.consume()
                while (true) {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                    if (event.changes.all { !it.pressed }) break
                }
                return@awaitEachGesture
            }

            var mode = VideoGestureMode.NONE
            // Whether this gesture drifted past touch slop or ever had a second pointer -- either
            // disqualifies it from being recorded as a plain tap (so a right-half swipe, which never
            // sets `mode` since only the left half has a brightness drag, isn't mistaken for one).
            var movedBeyondSlop = false
            var wasMultiPointer = false
            // Tracks "a hold-speed gesture is currently active" independently of `mode`, so the
            // `finally` block below never depends on `mode` still reading HOLD_SPEED by the time
            // the loop exits. [shouldStartPinch] already stops the pinch branch from reassigning
            // `mode` away from HOLD_SPEED today, but keeping this decoupled means a future change
            // to the `when` block below can't silently reopen review finding 1 (Round 5 Task 8) by
            // adding some other branch that reassigns `mode` mid-hold.
            var holdActive = false
            var pinchBaseSpan = 0f
            var pinchHandled = false

            // Only armed when the gesture could actually become a hold-speed: skips entirely for
            // HoldSpeedOption.OFF (holdSpeedMultiplier == null) or while paused, satisfying "skip
            // when OFF" / "while playing" without the main loop below needing to re-check either.
            val longPressJob = if (holdSpeedMultiplier != null && isPlaying()) {
                launch {
                    delay(viewConfiguration.longPressTimeoutMillis)
                    if (mode == VideoGestureMode.NONE) {
                        mode = VideoGestureMode.HOLD_SPEED
                        holdActive = true
                        onHoldSpeedStart(holdSpeedMultiplier)
                    }
                }
            } else {
                null
            }

            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val changes = event.changes
                    if (changes.size >= 2) wasMultiPointer = true
                    val primary = changes.firstOrNull { it.id == down.id }
                    if (primary != null && (primary.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                        movedBeyondSlop = true
                    }
                    if (changes.all { !it.pressed }) break

                    when {
                        // A second pointer joining mid-gesture normally reads as the start of a
                        // pinch, even if the first pointer's movement had already started drifting
                        // -- pinch takes priority over a same-gesture brightness drag. *Except*
                        // once a hold-speed is active: see [shouldStartPinch]'s doc for why a
                        // second finger during an active hold is deliberately not treated as a
                        // mode switch (it falls through to the HOLD_SPEED branch below instead,
                        // which still consumes it).
                        shouldStartPinch(mode, zoomGestureEnabled, changes.size) -> {
                            longPressJob?.cancel()
                            mode = VideoGestureMode.PINCH
                            val span = spanBetween(changes[0].position, changes[1].position)
                            when {
                                pinchBaseSpan == 0f -> pinchBaseSpan = span
                                !pinchHandled && span > pinchBaseSpan * 1.2f -> {
                                    onPinchResize(true)
                                    pinchHandled = true
                                }
                                !pinchHandled && span < pinchBaseSpan * 0.8f -> {
                                    onPinchResize(false)
                                    pinchHandled = true
                                }
                            }
                            changes.forEach { it.consume() }
                        }

                        mode == VideoGestureMode.HOLD_SPEED -> changes.forEach { it.consume() }

                        // Round 21: a single-pointer drag commits to one of three axes on first
                        // movement past slop — horizontal-dominant = SEEK, else left-half = BRIGHTNESS,
                        // right-half = VOLUME (each gated by its own enable flag). Once committed, the
                        // mode sticks for the rest of the gesture (no mid-drag axis flip-flop).
                        changes.size == 1 -> {
                            val change = changes[0]
                            val dragY = change.positionChange().y
                            if (mode == VideoGestureMode.NONE) {
                                val totalDx = change.position.x - down.position.x
                                val totalDy = change.position.y - down.position.y
                                val slop = viewConfiguration.touchSlop
                                mode = when {
                                    seekGestureEnabled && abs(totalDx) > abs(totalDy) && abs(totalDx) > slop ->
                                        VideoGestureMode.SEEK
                                    brightnessGestureEnabled && isLeftHalf && abs(totalDy) > slop ->
                                        VideoGestureMode.BRIGHTNESS
                                    volumeGestureEnabled && !isLeftHalf && abs(totalDy) > slop ->
                                        VideoGestureMode.VOLUME
                                    else -> VideoGestureMode.NONE
                                }
                                if (mode != VideoGestureMode.NONE) longPressJob?.cancel()
                            }
                            when (mode) {
                                VideoGestureMode.BRIGHTNESS -> {
                                    brightnessLevel = (brightnessLevel - dragY / size.height).coerceIn(0f, 1f)
                                    onSetBrightness(brightnessLevel)
                                    change.consume()
                                }
                                VideoGestureMode.VOLUME -> {
                                    volumeLevel = (volumeLevel - dragY / size.height).coerceIn(0f, 1f)
                                    onSetVolume(volumeLevel)
                                    change.consume()
                                }
                                VideoGestureMode.SEEK -> {
                                    val totalDx = change.position.x - down.position.x
                                    seekDeltaMs = (totalDx / size.width * SEEK_GESTURE_SPAN_MS).toLong()
                                    onSeekPreview(seekDeltaMs)
                                    change.consume()
                                }
                                else -> Unit
                            }
                        }
                    }
                }
                // The gesture ended without committing to brightness/pinch/hold and without
                // drifting or a second finger -- i.e. a plain tap. Record it as the potential first
                // tap of a double-tap (the second tap is caught by the fast path at the next down),
                // and toggle the overlay chrome: since v1.9.2 [PlayerView]'s own controller is
                // disabled, so this is the only thing that shows/hides the controls.
                if (mode == VideoGestureMode.NONE && !holdActive && !movedBeyondSlop && !wasMultiPointer) {
                    lastTapUptimeMs = down.uptimeMillis
                    lastTapForward = downForward
                    onSingleTap()
                }
            } finally {
                longPressJob?.cancel()
                if (holdActive) onHoldSpeedEnd()
                // Apply the accumulated horizontal-seek on release, then clear the preview chip.
                if (mode == VideoGestureMode.SEEK) {
                    onSeekCommit(seekDeltaMs)
                    onSeekPreview(null)
                }
            }
        }
    }
}

/** Straight-line distance between two touch points -- used to tell a pinch-out (zoom in) from a pinch-in (zoom out) in [videoSurfaceGestures]. */
private fun spanBetween(a: Offset, b: Offset): Float = hypot(a.x - b.x, a.y - b.y)

/** Formats a seek-gesture delta (ms) as `M:SS` for the preview chip (Round 21). */
private fun formatSeekMs(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

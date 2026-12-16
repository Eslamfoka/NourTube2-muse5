package com.nourtube.app.player

import android.os.Build
import android.util.Log
import android.view.SurfaceView
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.NoVpnState
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.common.networkFailureHeadline
import com.nourtube.app.core.common.networkFailureMessage
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import com.nourtube.app.player.R

private const val NAV_ARG_VIDEO_ID = "videoId"

/** Buffering longer than this is a stall, not a slow start — recover instead of spinning. */
private const val BUFFERING_STALL_MS = 15_000L

/** Converts the sleep timer's minute-granularity selection ([SleepTimerOption.minutes]) to the milliseconds [selectSleepTimer]'s `delay` needs. */
private const val MILLIS_PER_MINUTE = 60_000L

@HiltViewModel
class PlayerViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val streamResolver: StreamResolver,
    val playerConnection: PlayerConnection,
    featureGate: FeatureGate,
    private val resumePositions: ResumePositionSource = NoOpResumePositionSource,
    private val watchedMarker: WatchedMarker = NoOpWatchedMarker,
    // Read-only: only ever used to word a failure message. Nothing here routes around a VPN.
    private val vpnState: VpnState = NoVpnState,
) : ViewModel() {

    private val videoId: String = checkNotNull(savedStateHandle[NAV_ARG_VIDEO_ID]) {
        "PlayerViewModel requires a '$NAV_ARG_VIDEO_ID' navigation argument"
    }

    private val _uiState = MutableStateFlow<PlayerUiState>(PlayerUiState.Loading)
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<PlayerUiEvent>()

    /** One-off UI events (e.g. screenshot result messages) — collect from the Composable to show Snackbars. */
    val events: SharedFlow<PlayerUiEvent> = _events

    private val _resumedFromMs = MutableStateFlow(0L)

    /**
     * Non-zero for one shot right after this video resumed part-way through, carrying the position
     * it resumed at. [PlayerScreen] turns it into a "Resumed from 3:20 · Start over" Snackbar and
     * then calls [clearResumeNotice].
     *
     * The owner asked for "an icon to start from the beginning" after resume kept failing them —
     * this is that, offered exactly when it's useful rather than as another permanent button. (⏮ on
     * the control row also restarts the video, any time.)
     */
    val resumedFromMs: StateFlow<Long> = _resumedFromMs.asStateFlow()

    fun clearResumeNotice() {
        _resumedFromMs.value = 0L
    }

    /**
     * Whether the user has unlocked background playback.
     *
     * [PlaybackService] keeps the [androidx.media3.session.MediaSession] (and its media
     * notification) alive independent of any open [PlayerScreen]/[PlayerViewModel] for every user
     * (VIP or not) -- this flag was originally exposed with nothing reading it, as documented "dead
     * plumbing" awaiting "a future UI affordance/enforcement pass". Round 5 Task 9 is that pass:
     * [PlayerScreen] now gates its "Background" panel button behind this flag (wrapped in a
     * `LockedFeatureGate`, the same pattern [isDownloadsUnlocked]/[isScreenRecordUnlocked] use for
     * their own buttons), and `com.nourtube.app.VideoActionsViewModel.playInBackground` gates the
     * options sheet's "Start playing in the background" entry behind the same
     * [Feature.BACKGROUND_PLAYBACK] via its own `FeatureGate` (that ViewModel lives in `:app`, so it
     * can't share this exact [StateFlow], only the same underlying [Feature] check). Note this only
     * gates the *explicit* "run with nothing on screen" affordances -- it still doesn't pause
     * playback for a locked user who backgrounds the app by other means (home button, etc.); that
     * broader restriction remains out of scope, same as before.
     */
    val isBackgroundPlaybackUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.BACKGROUND_PLAYBACK)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK))

    /**
     * Whether the user has unlocked the popup/floating player -- gates [PlayerScreen]'s "Popup"
     * panel button the exact same way [isBackgroundPlaybackUnlocked] gates "Background" (wrapped in
     * a `LockedFeatureGate`), and `com.nourtube.app.VideoActionsViewModel.requestPopupPlayer` gates
     * the options sheet's "Start playing in a popup" entry behind the same [Feature.POPUP_PLAYER]
     * via its own `FeatureGate` -- same `:app`/`:player` split [isBackgroundPlaybackUnlocked]'s doc
     * explains (that ViewModel lives in `:app`, so it can't share this exact [StateFlow], only the
     * same underlying [Feature] check).
     */
    val isPopupPlayerUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.POPUP_PLAYER)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.POPUP_PLAYER))

    /**
     * Whether the user has unlocked the "downloads" capability — gates both clip export
     * ("Download segment") and the full-video download action in [PlayerScreen]. Both are the
     * same conceptual capability ("get video content onto the device") as the Downloads tab,
     * which gates on this same [Feature.DOWNLOADS].
     */
    val isDownloadsUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.DOWNLOADS)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.DOWNLOADS))

    /**
     * Whether the user has unlocked screen recording — gates [PlayerScreen]'s "Record screen"
     * action the exact same way [isDownloadsUnlocked] gates "Download full video"/"Download
     * segment": wrapped in a `LockedFeatureGate(unlocked = ..., onLockedClick = onUpgradeClick)`.
     */
    val isScreenRecordUnlocked: StateFlow<Boolean> = featureGate
        .observeUnlocked(Feature.SCREEN_RECORD)
        .stateIn(viewModelScope, SharingStarted.Eagerly, featureGate.isUnlocked(Feature.SCREEN_RECORD))

    /**
     * The resolved stream URL currently playing, cached from [streamResolver] so [downloadSegment]
     * can reuse it for clip export instead of re-resolving the stream. Kept in sync with whatever
     * quality is currently selected -- [selectVariant] updates it on every quality switch -- so a
     * clip export always matches what's actually on screen, not just the video's initial default
     * quality.
     */
    private var currentStreamUrl: String? = null

    private val _isExportingClip = MutableStateFlow(false)

    /** Whether a clip export is currently in progress — drives an indeterminate progress indicator. */
    val isExportingClip: StateFlow<Boolean> = _isExportingClip.asStateFlow()

    private val _clipProgress = MutableStateFlow(0)

    /** Clip export progress 0..100 (0 until the exporter reports one). */
    val clipProgress: StateFlow<Int> = _clipProgress.asStateFlow()

    private val _controlsUiState = MutableStateFlow(PlayerControlsUiState())

    /**
     * Backs the GreenTuber-style top overlay row's quality/speed/caption chips (see
     * [PlayerControlsUiState]'s class doc). Populated once [streamResolver]'s
     * [StreamResolver.resolveOptions] call succeeds, alongside [uiState] becoming
     * [PlayerUiState.Ready] -- both come from the exact same resolved [com.nourtube.app.core.model.StreamOptions],
     * not a separate network call.
     */
    val controlsUiState: StateFlow<PlayerControlsUiState> = _controlsUiState.asStateFlow()

    private val _sleepTimerMinutes = MutableStateFlow<Int?>(null)

    /**
     * The currently selected sleep-timer duration in minutes (`null` = off) -- backs the settings
     * sheet's "Timer" row trailing label via [SleepTimerOption]/[sleepTimerOptionForMinutes].
     * Session-only, unlike every other settings-sheet row: a timer set for one video should never
     * silently reappear and pause a *different* video the user opens next, or survive a process
     * death/relaunch -- so it lives here, in this per-video-open [PlayerViewModel], rather than in
     * `:library-api`'s persisted `PlayerPrefs` (which `:player` couldn't depend on anyway).
     */
    val sleepTimerMinutes: StateFlow<Int?> = _sleepTimerMinutes.asStateFlow()

    /** The in-flight delay-then-pause coroutine for [selectSleepTimer], cancelled by any later call (including selecting "Off"). */
    private var sleepTimerJob: Job? = null

    private val _isMuted = MutableStateFlow(false)

    /** Whether the "Sound" toggle is muted -- session-only, forwarded to [playerConnection] as `0f`/`1f` volume. See [toggleMute]. */
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()

    private val _isMusicPlayerMode = MutableStateFlow(false)

    /**
     * Whether "Music player" (audio-only) mode is active -- see [setMusicPlayerMode]. Session-only,
     * like [isMuted]/[sleepTimerMinutes]: never persisted, never shared across a fresh video open.
     * [PlayerScreen] reads this directly (no `:app`/`:library-api` round trip needed, unlike
     * `resizeMode`/`repeatEnabled`/etc.) to decide whether to render the video surface or the
     * artwork/title card in its place.
     */
    val isMusicPlayerMode: StateFlow<Boolean> = _isMusicPlayerMode.asStateFlow()

    init {
        viewModelScope.launch { connectThenLoad() }
        watchForPlaybackFailures()
        watchForBufferingStall()
    }

    /**
     * Whether this open has already re-resolved after a dead stream URL. One shot per video.
     *
     * Without this bound, a URL that keeps being refused would loop: fail -> re-resolve -> fail.
     * The second failure is a real answer, and the user is shown it.
     */
    private var reresolvedAfterFailure = false

    /** Muse 5 recovery stages: primary -> forced yt-dlp fallback -> single-file variant. */
    private var triedFallbackPath = false
    private var triedSingleFileVariant = false

    /**
     * Manager fix (Muse 1): serializes recovery. The failure collector and the buffering
     * watchdog can both ask for recovery; without this they could run stages concurrently.
     */
    private val recoveryMutex = Mutex()
    private var bufferingWatchdog: Job? = null

    /**
     * Surfaces failures from the playback stage — the ones that happen *after* extraction already
     * succeeded, and that produced no message at all before v1.15.0.
     *
     * One of them the app can fix by itself. YouTube signs `googlevideo` URLs against the exit
     * address that fetched them, so if the network changed between resolving and playing (a VPN
     * connecting or dropping mid-session), the link is refused with 403 while the video itself is
     * perfectly fine. Re-resolving produces a link signed for the address the app is on now, so
     * that case gets one silent retry rather than an error screen. Everything else is reported.
     */
    private fun watchForPlaybackFailures() {
        viewModelScope.launch {
            playerConnection.playbackFailureSignal().collect { failure ->
                val kind = failure.kind
                if (isWorthFallbackRecovery(kind) && recoverPlayback(kind)) {
                    // Recovery ran inline; the error screen is shown only if it also fails.
                } else {
                    // Final failure: show the raw error code with the message (solution 4).
                    _uiState.value = PlayerUiState.Error(
                        networkFailureMessage(kind, vpnState.isActive()),
                        networkFailureHeadline(kind),
                        failureKind = kind,
                        vpnActive = vpnState.isActive(),
                        errorCode = failure.errorCode ?: kind.name,
                    )
                }
            }
        }
    }

    /**
     * Muse 5 (team review): playback-stage recovery. Extraction succeeding does not mean the
     * issued googlevideo URL will be served — it can be refused or throttled at play time,
     * and the old recovery re-ran the same primary path, issuing the same kind of link, so
     * the yt-dlp fallback never intervened. Now: first failure/stall forces the yt-dlp
     * fallback once; if that stalls too (merged tracks), switch once to a single-file
     * variant when one is available. Returns false when no stage is left.
     */
    private suspend fun recoverPlayback(kind: NetworkFailureKind): Boolean = recoveryMutex.withLock {
        // Manager fix (Muse 1): recovery runs INLINE in the caller instead of in a launched
        // child coroutine. The launched version raced the failure collector: a recovery
        // launched for the first failure completed after the second failure had already
        // produced the Error state, overwrote it with Ready and replayed -- breaking the
        // one-shot bound (PlayerViewModelTest: second rejected URL / retry re-arms).
        if (!triedFallbackPath) {
            triedFallbackPath = true
            reresolvedAfterFailure = true
            runCatching { Log.w("NourTubePlayback", "recovering via yt-dlp fallback after $kind videoId=$videoId") }
            _uiState.value = PlayerUiState.Loading
            when (val result = streamResolver.resolveOptionsViaFallback(videoId)) {
                is AppResult.Success -> applyOptions(result.value)
                is AppResult.Failure -> {
                    // Backup path has nothing: one fresh primary attempt is still better
                    // than an immediate error screen.
                    runCatching { Log.w("NourTubePlayback", "yt-dlp fallback failed, retrying primary videoId=$videoId") }
                    connectThenLoad(forceRefresh = true)
                }
            }
            return@withLock true
        }
        // Only meaningful when the failing stream is merged separate tracks: if what failed is
        // already a single file, switching quality is not a recovery stage, it is a loop.
        if (!triedSingleFileVariant && currentStreamUrl?.startsWith("ntmerge://") == true) {
            val state = _controlsUiState.value
            val index = state.variants.indexOfFirst {
                !it.url.startsWith("ntmerge://") && it.url != currentStreamUrl
            }
            if (index >= 0) {
                triedSingleFileVariant = true
                runCatching { Log.w("NourTubePlayback", "recovering via single-file variant after $kind videoId=$videoId") }
                selectVariant(index)
                return@withLock true
            }
        }
        false
    }

    /**
     * Muse 5: a throttled/refused stream may sit in BUFFERING forever without ever raising
     * onPlayerError (the owner's "video keeps spinning" report). If buffering lasts beyond
     * [BUFFERING_STALL_MS] while this video is loaded, run the same recovery as a failure.
     */
    private fun watchForBufferingStall() {
        viewModelScope.launch {
            playerConnection.isBuffering.collect { buffering ->
                bufferingWatchdog?.cancel()
                if (!buffering) return@collect
                bufferingWatchdog = viewModelScope.launch {
                    delay(BUFFERING_STALL_MS)
                    if (playerConnection.isBuffering.value &&
                        playerConnection.currentMediaId() == videoId &&
                        _uiState.value !is PlayerUiState.Error
                    ) {
                        runCatching { Log.w("NourTubePlayback", "buffering stall >${BUFFERING_STALL_MS}ms videoId=$videoId") }
                        if (!recoverPlayback(NetworkFailureKind.TIMED_OUT)) {
                            _uiState.value = PlayerUiState.Error(
                                networkFailureMessage(NetworkFailureKind.TIMED_OUT, vpnState.isActive()),
                                networkFailureHeadline(NetworkFailureKind.TIMED_OUT),
                                failureKind = NetworkFailureKind.TIMED_OUT,
                                vpnActive = vpnState.isActive(),
                                errorCode = "BUFFERING_STALL",
                            )
                        }
                    }
                }
            }
        }
    }

    /** Plays resolved [options] and publishes them to the controls — shared by open + recovery. */
    private suspend fun applyOptions(options: com.nourtube.app.core.model.StreamOptions) {
        val defaultVariant = options.variants[options.defaultVariantIndex]
        currentStreamUrl = defaultVariant.url
        currentTitle = options.title.ifBlank { videoId }
        currentChannelName = options.channelName
        _controlsUiState.value = PlayerControlsUiState(
            variants = options.variants,
            selectedVariantIndex = options.defaultVariantIndex,
            subtitles = options.subtitles,
            selectedSubtitleTrack = null,
            speed = 1f,
        )
        val resumeMs = resumePositions.positionFor(videoId)
        playerConnection.playStream(
            defaultVariant.url,
            videoId,
            options.title.ifBlank { videoId },
            options.channelName,
            options.subtitles,
            startPositionMs = resumeMs,
        )
        if (resumeMs > 0) _resumedFromMs.value = resumeMs
        playerConnection.setVolume(1f)
        playerConnection.setVideoTrackDisabled(options.isAudioFile)
        _isMusicPlayerMode.value = options.isAudioFile
        AutoMusicMode.active = options.isAudioFile
        playerConnection.setPlaybackSpeed(1f)
        _uiState.value = PlayerUiState.Ready
    }

    /**
     * Re-runs the whole open after a failure -- the Error screen's "Retry" action. A transient
     * network blip, an age-gate that a later cookie clears, a momentarily-unavailable video, OR a
     * failed initial session connect can all succeed on a second try, so the dead-end Error screen
     * offers this instead of forcing the user to back all the way out. Returns to
     * [PlayerUiState.Loading] first so the spinner shows while the retry is in flight, then goes
     * through [connectThenLoad] -- including the connect step -- because the Error might be the
     * "Couldn't connect" one, in which case retrying stream resolution alone (on a still-absent
     * connection) would never recover. [PlayerConnection.connect] is idempotent, so re-running it
     * when already connected is a cheap no-op.
     */
    fun retry() {
        _uiState.value = PlayerUiState.Loading
        // An explicit user retry is a fresh start: allow the automatic one-shot re-resolve again,
        // since the user may well have changed VPN server between the failure and this tap.
        reresolvedAfterFailure = false
        triedFallbackPath = false
        triedSingleFileVariant = false
        viewModelScope.launch { connectThenLoad() }
    }

    /** Connects (guarding a connect failure into the Error state) then runs [loadOptions]. */
    private suspend fun connectThenLoad(forceRefresh: Boolean = false) {
        // playerConnection.connect() (MediaController.Builder(...).buildAsync().await() in the real
        // implementation) can fail — session-connect failure, OEM restriction, security exception —
        // and viewModelScope has no installed CoroutineExceptionHandler, so an uncaught throw here
        // would crash the process. Caught the same way ClipExporter.exportClip guards its own
        // suspending work: rethrow CancellationException so structured concurrency still sees
        // cancellation, but turn any real failure into the same Error state stream-resolution uses.
        try {
            playerConnection.connect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _uiState.value = PlayerUiState.Error(
                "Couldn't connect to the player",
                messageRes = R.string.player_couldnt_connect,
            )
            return
        }
        loadOptions(forceRefresh)
    }

    /**
     * The reattach-or-fresh-open stream-resolution sequence, extracted so both the initial open and
     * [retry] reach it through [connectThenLoad]. Assumes [playerConnection] is already connected.
     */
    private suspend fun loadOptions(forceRefresh: Boolean = false) {
            // Reattach check (Round 5 Task 9 review, Critical finding): init runs on *every*
            // PlayerViewModel construction, including re-navigating to a video already playing on
            // the connected session -- backgrounding and returning, tapping the mini-player, or
            // opening a video started via "Start playing in the background". A true reattach must
            // NOT restart playback (playStream's setMediaItem resets position to 0).
            val isReattach = playerConnection.currentMediaId() == videoId && !playerConnection.isIdleOrEnded()
            if (isReattach) {
                // Round 6 A3: the video is already playing on the session, so show the player
                // *immediately* and adopt the session's live state -- do NOT block Ready on a
                // network resolveOptions call (that was the noticeable delay reopening from the
                // mini-player). The quality/caption selectors are filled in afterwards by
                // loadStreamOptionsInBackground. This also fixes a latent bug: a resolveOptions
                // failure used to drop an Error screen over an already-playing video.
                //
                // Sync the player-level settings that persist on the singleton session player across
                // this ViewModel's lifetime -- isMuted from actual volume, Music-player mode from the
                // actual video-track state, speed from the actual playback speed -- rather than
                // assuming the fresh-open defaults (Round 5 Task 8/9 + final-review findings). The
                // reattach branch only *reads* this state; it never resets it (that's reserved for a
                // genuinely fresh open below), so a mute / music-mode / speed set before leaving
                // survives untouched.
                _isMuted.value = playerConnection.getVolume() == 0f
                _isMusicPlayerMode.value = playerConnection.isVideoTrackDisabled()
                _controlsUiState.value = _controlsUiState.value.copy(speed = playerConnection.getPlaybackSpeed())
                _uiState.value = PlayerUiState.Ready
                loadStreamOptionsInBackground()
                return
            }

            // Fresh open: resolveOptions (not resolveStream) so the quality/caption selectors have
            // every available option from the very same call that picks what actually starts playing
            // -- see NewPipeStreamResolver's class doc for why this isn't a further "double fetch".
            when (val result = streamResolver.resolveOptions(videoId, forceRefresh)) {
                is AppResult.Success -> {
                    val options = result.value
                    val defaultVariant = options.variants[options.defaultVariantIndex]
                    currentStreamUrl = defaultVariant.url
                    // Kept so saveProgress can mark this watched with a renderable record rather
                    // than an id-only stub (v1.11.8).
                    currentTitle = options.title.ifBlank { videoId }
                    currentChannelName = options.channelName
                    _controlsUiState.value = PlayerControlsUiState(
                        variants = options.variants,
                        selectedVariantIndex = options.defaultVariantIndex,
                        subtitles = options.subtitles,
                        selectedSubtitleTrack = null,
                        speed = 1f,
                    )
                    // Round 6 Task 5: pass the real resolved title + channel as media metadata, so the
                    // Media3 notification shows the video's title/channel instead of the raw videoId
                    // (videoId fallback only when the extractor returned a blank title).
                    // Round 9 resume-on-rewatch: a video watched partway and left incomplete
                    // resumes where the user stopped instead of restarting. Read BEFORE starting
                    // playback and handed to playStream (v1.9.3) rather than seeked afterwards —
                    // see PlayerConnection.playStream's doc for why that ordering mattered.
                    val resumeMs = resumePositions.positionFor(videoId)
                    playerConnection.playStream(
                        defaultVariant.url,
                        videoId,
                        options.title.ifBlank { videoId },
                        options.channelName,
                        options.subtitles,
                        startPositionMs = resumeMs,
                    )
                    // Tell the user it resumed, and offer one tap back to the start — the owner
                    // asked for a way to start from the beginning.
                    if (resumeMs > 0) _resumedFromMs.value = resumeMs
                    // Reset the player-level settings a *previous* video may have left on the singleton
                    // controller (mute, Music-player video-track-disable, speed), so a fresh video never
                    // silently inherits them -- the single authoritative reset point (Round 5 Task 8/9 +
                    // final-review). Only on the fresh path; the reattach branch above syncs from them.
                    playerConnection.setVolume(1f)
                    // v1.16.1: a phone AUDIO file opens in Music player mode; everything else gets
                    // the video surface, as before.
                    playerConnection.setVideoTrackDisabled(options.isAudioFile)
                    _isMusicPlayerMode.value = options.isAudioFile
                    AutoMusicMode.active = options.isAudioFile
                    playerConnection.setPlaybackSpeed(1f)
                    _uiState.value = PlayerUiState.Ready
                }
                is AppResult.Failure -> {
                    // Carry the resolver's headline when it supplied one -- a VPN rejection must
                    // not be titled "This video can't be played". Absent, the default stands.
                    _uiState.value = result.error.headline
                        ?.let {
                            PlayerUiState.Error(
                                result.error.message,
                                it,
                                failureKind = result.error.failureKind,
                                vpnActive = vpnState.isActive(),
                                errorCode = result.error.failureKind?.name,
                            )
                        }
                        ?: PlayerUiState.Error(
                            result.error.message,
                            failureKind = result.error.failureKind,
                            vpnActive = vpnState.isActive(),
                            errorCode = result.error.failureKind?.name,
                        )
                }
            }
    }

    /**
     * Resolves the stream's quality/caption options *after* an instant reattach (Round 6 A3), filling
     * in [controlsUiState] (variants/subtitles) and [currentStreamUrl] (for clip export) without
     * blocking the player from showing. Non-fatal on failure: the video is already playing, so the
     * selectors just stay empty (quality/caption/clip simply aren't available until a successful
     * resolve). Preserves the speed already synced from the live session.
     */
    private fun loadStreamOptionsInBackground() {
        viewModelScope.launch {
            when (val result = streamResolver.resolveOptions(videoId)) {
                is AppResult.Success -> {
                    val options = result.value
                    currentStreamUrl = options.variants[options.defaultVariantIndex].url
                    _controlsUiState.value = _controlsUiState.value.copy(
                        variants = options.variants,
                        selectedVariantIndex = options.defaultVariantIndex,
                        subtitles = options.subtitles,
                    )
                }
                is AppResult.Failure -> Unit
            }
        }
    }

    /**
     * Switches playback to the quality at [index] in [controlsUiState]'s `variants` -- a no-op for
     * an out-of-range index or the already-selected one. Routed through
     * [PlayerConnection.switchVariant] so Media3 preserves playback position/play-state (see that
     * method's doc) instead of restarting the video.
     */
    fun selectVariant(index: Int) {
        val state = _controlsUiState.value
        if (index == state.selectedVariantIndex) return
        val variant = state.variants.getOrNull(index) ?: return
        currentStreamUrl = variant.url
        _controlsUiState.value = state.copy(selectedVariantIndex = index)
        playerConnection.switchVariant(variant.url, state.subtitles)
    }

    /** Sets the playback speed to [speed] (one of [PLAYBACK_SPEED_OPTIONS]) via [playerConnection]. */
    fun selectSpeed(speed: Float) {
        _controlsUiState.value = _controlsUiState.value.copy(speed = speed)
        playerConnection.setPlaybackSpeed(speed)
    }

    /**
     * The speed in effect immediately before the currently active hold-speed gesture, paired with
     * the multiplier [beginHoldSpeedGesture] switched playback to -- both needed by
     * [endHoldSpeedGesture] to tell whether the user changed speed via the T7 speed menu mid-hold
     * (in which case that explicit choice wins) or not (in which case the pre-hold speed is
     * restored). `null` when no hold-speed gesture is currently in progress -- also doubles as the
     * no-op guard for a stray/duplicate [endHoldSpeedGesture] call.
     */
    private data class HoldSpeedGesture(val speedBeforeHold: Float, val appliedSpeed: Float)

    private var activeHoldSpeedGesture: HoldSpeedGesture? = null

    /**
     * Starts a long-press-hold-speed gesture (see `videoSurfaceGestures` in [PlayerScreen]):
     * remembers the speed in effect right now (to restore on [endHoldSpeedGesture]) together with
     * [multiplier] itself, then jumps playback to it via [selectSpeed].
     *
     * Owning this bookkeeping here (rather than in a local `var speedBeforeHold` inside
     * [PlayerScreen]'s Composable, as it originally lived) is what makes [endHoldSpeedGesture]'s
     * "only restore if unchanged" guard unit-testable without a Compose UI test harness -- see
     * review finding 2 (Round 5 Task 8).
     */
    fun beginHoldSpeedGesture(multiplier: Float) {
        activeHoldSpeedGesture = HoldSpeedGesture(
            speedBeforeHold = _controlsUiState.value.speed,
            appliedSpeed = multiplier,
        )
        selectSpeed(multiplier)
    }

    /**
     * Ends a long-press-hold-speed gesture started by [beginHoldSpeedGesture]. Restores the
     * pre-hold speed *only* if the current speed still equals the hold multiplier that was applied
     * -- i.e. the user didn't explicitly pick a different speed via the T7 speed menu while still
     * holding (reachable with a second finger, since the hold and the menu tap are independent
     * touches). If they did, [selectSpeed] was already called with that explicit choice and this
     * method leaves it alone rather than stomping it back to the stale pre-hold value.
     *
     * This is review finding 2 (Round 5 Task 8) fixed: unconditionally restoring
     * [HoldSpeedGesture.speedBeforeHold] here, like the original implementation did, would silently
     * discard a speed change made mid-hold the instant the holding finger lifts.
     *
     * A no-op if no [beginHoldSpeedGesture] is currently in progress (including a stray second call
     * after the first already cleared [activeHoldSpeedGesture]).
     */
    fun endHoldSpeedGesture() {
        val gesture = activeHoldSpeedGesture ?: return
        activeHoldSpeedGesture = null
        if (_controlsUiState.value.speed == gesture.appliedSpeed) {
            selectSpeed(gesture.speedBeforeHold)
        }
    }

    /** Selects [track] as the active caption, or turns captions off when [track] is `null`. */
    fun selectSubtitle(track: SubtitleTrack?) {
        _controlsUiState.value = _controlsUiState.value.copy(selectedSubtitleTrack = track)
        playerConnection.selectSubtitle(track?.languageCode)
    }

    /**
     * Applies the settings sheet's "Repeat" toggle to the actual player. The persisted on/off state
     * itself lives in `:library-api`'s `PlayerPrefs` (via `:app`'s `PlayerLibraryBridge` -- `:player`
     * has no dependency on `:library-api`), so [PlayerScreen] calls this from a
     * `LaunchedEffect(repeatEnabled)` keyed on that bridged value, both on every toggle and once
     * eagerly when a persisted "on" value first arrives for a freshly opened video.
     *
     * **Documented decision (Round 5 Task 8 review):** `enabled = true` forwards to
     * [PlayerConnection.setRepeatMode], which sets `Player.REPEAT_MODE_ONE` -- a Media3/ExoPlayer
     * mode that loops the current item indefinitely and *never* transitions the player into
     * `Player.STATE_ENDED`. Since `PlayerScreen`'s `onPlaybackEnded` (T3's queue auto-advance, wired
     * in `NourTubeApp.kt` to `libraryBridge.advanceToNext`) only fires off a transition into
     * `STATE_ENDED` (see [PlaybackEndedGuard]), turning Repeat on inherently and silently blocks
     * queue auto-advance for as long as it stays on. This is intentional, not an oversight: an
     * explicit user request to loop this video wins over an implicit queue auto-advance. See
     * `PlaybackEndedGuardTest`'s repeat-one pinning test for the guard-level half of this contract.
     */
    fun setRepeatEnabled(enabled: Boolean) {
        playerConnection.setRepeatMode(enabled)
    }

    /** Toggles the "Sound" row's mute state and forwards it to [playerConnection] as `0f`/`1f` volume. */
    fun toggleMute() {
        val muted = !_isMuted.value
        _isMuted.value = muted
        playerConnection.setVolume(if (muted) 0f else 1f)
    }

    /**
     * Toggles "Music player" (audio-only) mode: [enabled] disables the video track via
     * [PlayerConnection.setVideoTrackDisabled] (real decode/render savings -- see that method's
     * doc for the one caveat on this app's progressive-muxed streams) and [isMusicPlayerMode]
     * flips so [PlayerScreen] swaps the video surface for an artwork/title card in the same 16:9
     * area; `false` re-enables the track and lets [PlayerScreen] re-attach a fresh surface. Real
     * audio keeps playing through the same [PlaybackService] session throughout -- this never
     * calls [PlayerConnection.pause]/[PlayerConnection.playStream].
     */
    fun setMusicPlayerMode(enabled: Boolean) {
        // The user's own choice from here on: a background queue advance must not undo it.
        AutoMusicMode.active = false
        _isMusicPlayerMode.value = enabled
        playerConnection.setVideoTrackDisabled(enabled)
    }

    /**
     * Selects the sleep-timer duration ([SleepTimerOption.minutes], `null` for
     * [SleepTimerOption.OFF]) -- cancels any previously running timer first (covers both "Off" and
     * picking a new duration before the old one fired), then, for a non-null [minutes], starts a
     * fresh coroutine that delays and pauses playback via [playerConnection] once it elapses.
     * [sleepTimerMinutes] resets to `null` once the timer actually fires, so the row's label reverts
     * to "Off" instead of claiming a timer that already went off is still running.
     */
    fun selectSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        _sleepTimerMinutes.value = minutes
        if (minutes == null) return
        sleepTimerJob = viewModelScope.launch {
            delay(minutes * MILLIS_PER_MINUTE)
            playerConnection.pause()
            _sleepTimerMinutes.value = null
        }
    }

    /**
     * Saves the current playback position for resume-on-rewatch (Round 9). Called periodically by
     * [PlayerScreen] and once on dispose; the store clears the entry near completion so a finished
     * video doesn't reappear as "resume". A no-op while the position/duration aren't meaningful yet.
     */
    fun saveProgress() {
        val positionMs = playerConnection.currentPositionMs()
        val durationMs = playerConnection.durationMs()
        if (durationMs <= 0 || positionMs <= 0) return

        // v1.11.8: the same tick that saves a resume position also decides whether this counts as
        // meaningfully watched. One call site covers YouTube, external links and local files,
        // including background playback -- PlayerScreen already drives this periodically and once
        // on dispose, so no new polling is introduced.
        //
        // The two are deliberately INDEPENDENT: marking watched never clears the resume position,
        // so a film 60% through is both watched and still resumable. See WatchedRule's KDoc.
        val markWatched = !hasMarkedWatched && isMeaningfullyWatched(positionMs, durationMs)
        if (markWatched) hasMarkedWatched = true // set before the call, so a slow write can't double-fire

        // NonCancellable because the most important call is the one from PlayerScreen's onDispose,
        // which fires as this ViewModel is on its way out: a plain viewModelScope write can be
        // cancelled part-way and lose exactly the position the user just stopped at.
        viewModelScope.launch {
            withContext(NonCancellable) {
                resumePositions.save(videoId, positionMs, durationMs)
                if (markWatched) {
                    watchedMarker.markWatched(
                        videoId = videoId,
                        title = currentTitle,
                        channelName = currentChannelName,
                        thumbnailUrl = "",
                        durationSeconds = (durationMs / 1000L).toInt(),
                    )
                }
            }
        }
    }

    /**
     * Fires the watched mark at most once per playback run. [saveProgress] is called on a timer, so
     * without this every tick past the threshold would re-write the entry -- harmless for
     * correctness (the repository is idempotent by id) but a needless DataStore write every few
     * seconds for the rest of a two-hour film.
     */
    private var hasMarkedWatched = false

    /** Resolved metadata, kept so a watched entry renders as a real video rather than a bare id. */
    private var currentTitle: String = videoId
    private var currentChannelName: String = ""

    /** Guards against overlapping captures if the screenshot button is double-tapped. */
    private var isCapturingScreenshot = false

    /**
     * Reports that the screenshot button was tapped before the player surface was laid out.
     * Routed through the same [PlayerUiEvent]/Snackbar channel as every other screenshot outcome
     * so the Composable has a single place ([events]) to react to, rather than showing its own
     * Snackbar directly.
     */
    fun onScreenshotSurfaceNotReady() {
        viewModelScope.launch {
            _events.emit(PlayerUiEvent.Message(R.string.player_msg_screenshot_not_ready))
        }
    }

    /**
     * Captures the frame currently rendered on [surfaceView] and saves it as a JPEG via
     * [screenshotSaver], emitting a [PlayerUiEvent.Message] describing the outcome.
     *
     * [frameCapture] and [screenshotSaver] are passed in by the caller rather than
     * constructor-injected: [ScreenshotSaver] needs a real Android [android.content.Context] to
     * construct, which would force every [PlayerViewModel] unit test to provide one even though
     * they never exercise this path. Passing them as parameters keeps this ViewModel's plain-JVM
     * unit tests free of that dependency while still routing the async work and Snackbar event
     * through the ViewModel, matching the pattern used in `vip-ui`'s `VipViewModel`.
     */
    fun captureScreenshot(
        frameCapture: FrameCapture,
        screenshotSaver: ScreenshotSaver,
        surfaceView: SurfaceView,
        width: Int,
        height: Int,
    ) {
        if (isCapturingScreenshot) return
        isCapturingScreenshot = true

        viewModelScope.launch {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    // Below API 29, ScreenshotSaver.save() always returns null (no legacy
                    // WRITE_EXTERNAL_STORAGE fallback was built — an accepted scope decision, see
                    // the feature report). Surface a distinct, honest message here rather than
                    // letting it fall through to the generic "Failed to save screenshot" text,
                    // which would be indistinguishable from a real I/O bug on this project's own
                    // minSdk 26 floor.
                    _events.emit(PlayerUiEvent.Message(R.string.player_msg_screenshot_needs_q))
                    return@launch
                }

                val bitmap = frameCapture.captureFrame(surfaceView, width, height)
                if (bitmap == null) {
                    _events.emit(PlayerUiEvent.Message(R.string.player_msg_screenshot_failed))
                    return@launch
                }
                // `videoId` (e.g. "big-buck-bunny") is passed as the filename "title" here as a
                // stand-in for a real human-readable video title: the current Stream/ContentSource
                // data path (extractor-api) doesn't expose video titles to the player yet. Plumbing
                // a real title through is out of scope for this fix — revisit once Stream/
                // ContentSource carry title metadata.
                val uri = screenshotSaver.save(bitmap, videoId)
                _events.emit(
                    if (uri != null) {
                        PlayerUiEvent.Message(R.string.player_msg_screenshot_saved)
                    } else {
                        PlayerUiEvent.Message(R.string.player_msg_screenshot_save_failed)
                    },
                )
            } finally {
                isCapturingScreenshot = false
            }
        }
    }

    /**
     * Trims `[startMs, endMs)` out of the currently playing stream and saves it as its own video
     * via [clipExporter], emitting a [PlayerUiEvent.Message] describing the outcome through the
     * same [events] channel [captureScreenshot] uses.
     *
     * [clipExporter] is passed in by the caller rather than constructor-injected, for the same
     * reason [captureScreenshot] takes [ScreenshotSaver] as a parameter: it needs a real Android
     * [android.content.Context] to construct, which would force every [PlayerViewModel] unit test
     * to provide one even though they never exercise this path.
     *
     * `startMs`/`endMs` are re-validated here (cheaply, without knowing the video's duration) as a
     * defensive backstop — the "Download segment" button in [PlayerScreen] is only enabled when
     * [isValidClipRange] holds against the actual duration, but a stale/double-tap could still race
     * that gate.
     */
    /** (stream url, video id) for a background clip export, or null if nothing is playing. */
    fun clipSource(): Pair<String, String>? = currentStreamUrl?.let { it to videoId }

    fun downloadSegment(clipExporter: ClipExporter, startMs: Long, endMs: Long) {
        val streamUrl = currentStreamUrl
        if (streamUrl == null || startMs < 0 || endMs <= startMs) {
            viewModelScope.launch { _events.emit(PlayerUiEvent.Message(R.string.player_msg_clip_range)) }
            return
        }
        if (_isExportingClip.value) return

        _isExportingClip.value = true
        _clipProgress.value = 0
        viewModelScope.launch {
            try {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                    // Below API 29, ClipExporter.exportClip() always returns null (same accepted
                    // scope decision as ScreenshotSaver — no legacy WRITE_EXTERNAL_STORAGE
                    // fallback was built). Surface a distinct, honest message here rather than
                    // letting it fall through to the generic "Failed to save clip" text, which
                    // would be indistinguishable from a real export failure on this project's own
                    // minSdk 26 floor.
                    _events.emit(PlayerUiEvent.Message(R.string.player_msg_clip_needs_q))
                    return@launch
                }

                val uri = clipExporter.exportClip(streamUrl, videoId, startMs, endMs) { _clipProgress.value = it.coerceIn(0, 100) }
                _events.emit(
                    if (uri != null) {
                        PlayerUiEvent.Message(R.string.player_msg_clip_saved)
                    } else {
                        PlayerUiEvent.Message(R.string.player_msg_clip_save_failed)
                    },
                )
            } finally {
                _isExportingClip.value = false
            }
        }
    }
}

package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.HoldSpeed
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.PlayerPrefsRepository
import com.nourtube.app.library.api.PlayerResizeMode
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.player.HoldSpeedOption
import com.nourtube.app.player.ResizeMode
import com.nourtube.app.record.ScreenRecordController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Bridges the Player screen's library actions (watch-history recording, like, watch later, screen
 * recording) to `:library-api`'s repositories and [ScreenRecordController], without giving
 * `:player` a dependency on `:library-api` -- the same isolation [PlayerDownloadBridge] maintains
 * for `:feature-downloads`. This ViewModel lives in `:app` -- the composition root -- so
 * [com.nourtube.app.player.PlayerScreen]'s new `onToggleLike`/`onToggleWatchLater`/
 * `onToggleScreenRecord` callbacks and `isLiked`/`isInWatchLater`/`isRecording` params can be wired
 * to real repository calls in `NourTubeApp.kt`'s player route while the player module itself stays
 * ignorant of how any of it actually happens.
 *
 * Closes a gap left by `VideoActionsViewModel.recordAndPlay`: that path only records watch history
 * when a video is opened via the per-video options sheet's "Play" action (the one call site that
 * already holds a full [Video]). Direct `VideoCard` taps navigate straight to the player with only
 * a `videoId`, and never recorded a history entry at all -- [onVideoOpened], called once per player
 * screen open regardless of how the user got there, closes that gap.
 *
 * [onVideoOpened] used to always record an id-only stub (`title = videoId`, blank thumbnail),
 * which -- since [WatchHistoryRepository.record] replaces rather than merges -- silently clobbered
 * any real [Video] `VideoActionsViewModel.recordAndPlay` had just recorded for the same id moments
 * earlier. It now consults [bestKnownVideo] first, so a pre-existing rich history entry survives
 * the player open instead of being overwritten by the stub.
 *
 * Also bridges [PlayQueue] to [com.nourtube.app.player.PlayerScreen]'s "Queue" section
 * ([queuedVideos]/[removeQueued]/[moveQueuedUp]/[moveQueuedDown]) and drives auto-advance
 * ([advanceToNext], called from the player route's `onPlaybackEnded`) -- grouped here rather than
 * in a separate ViewModel since it's the same "player-scoped bridge into an `:app`-only
 * collaborator" role this class already plays for watch history/likes/watch-later.
 */
@HiltViewModel
class PlayerLibraryBridge @Inject constructor(
    private val watchHistoryRepository: WatchHistoryRepository,
    private val likedVideosRepository: LikedVideosRepository,
    private val watchLaterRepository: WatchLaterRepository,
    private val playQueue: PlayQueue,
    private val playerPrefsRepository: PlayerPrefsRepository,
    private val screenRecordController: ScreenRecordController,
) : ViewModel() {

    private val _currentVideo = MutableStateFlow<Video?>(null)

    /**
     * The video currently open in the player (from the most recent [onVideoOpened] call, itself
     * upgraded to the richest known [Video] via [bestKnownVideo]); `null` before any video has
     * opened this session. Backs the "Add To" panel button's playlist-picker wiring in
     * `NourTubeApp.kt`'s player route -- the same [_currentVideo] [isLiked]/[isInWatchLater]/
     * [toggleLike]/[toggleWatchLater] already key off of, just exposed read-only here instead of
     * re-derived.
     */
    val currentVideo: StateFlow<Video?> = _currentVideo.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val isLiked: StateFlow<Boolean> = _currentVideo
        .flatMapLatest { video -> video?.let { likedVideosRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    @OptIn(ExperimentalCoroutinesApi::class)
    val isInWatchLater: StateFlow<Boolean> = _currentVideo
        .flatMapLatest { video -> video?.let { watchLaterRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Mirrors [ScreenRecordController.isRecording] -- drives [com.nourtube.app.player.PlayerScreen]'s "Record screen" button state. */
    val isRecording: StateFlow<Boolean> = screenRecordController.isRecording

    /**
     * Publishes the player page's on-screen video-surface bounds (absolute display pixels) so
     * [ScreenRecordService] can crop a screen recording to just the video. `null` when the player
     * leaves the screen -- the recording then falls back to a full-screen mirror.
     */
    fun setVideoRect(rect: android.graphics.Rect?) {
        screenRecordController.videoRect.value = rect
    }

    /** Mirrors [PlayQueue.items] -- drives [com.nourtube.app.player.PlayerScreen]'s "Queue" section. */
    val queuedVideos: StateFlow<List<Video>> = playQueue.items

    /**
     * Bridges `:library-api`'s persisted `PlayerPrefs` to [com.nourtube.app.player.PlayerScreen]'s
     * settings-sheet params (Round 5 Task 8) -- [resizeMode]/[repeatEnabled]/
     * [brightnessGestureEnabled]/[zoomGestureEnabled]/[holdSpeed] below, plus their matching
     * `on*`/`toggle*`/`select*` update functions, are each individually mapped from/to
     * [PlayerPrefsRepository]'s enums here so `:player` never depends on `:library-api` -- it only
     * ever sees its own local [ResizeMode]/[HoldSpeedOption] (see `PlayerSettingsOptions.kt`'s class
     * doc for that isolation). Mirrors how [isLiked]/[isInWatchLater] above map a repository flow
     * into a plain value PlayerScreen can consume directly.
     */
    val resizeMode: StateFlow<ResizeMode> = playerPrefsRepository.prefs
        .map { it.resizeMode.toResizeMode() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, ResizeMode.FIT)

    val repeatEnabled: StateFlow<Boolean> = playerPrefsRepository.prefs
        .map { it.repeatEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val brightnessGestureEnabled: StateFlow<Boolean> = playerPrefsRepository.prefs
        .map { it.brightnessGestureEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val zoomGestureEnabled: StateFlow<Boolean> = playerPrefsRepository.prefs
        .map { it.zoomGestureEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val holdSpeed: StateFlow<HoldSpeedOption> = playerPrefsRepository.prefs
        .map { it.holdSpeed.toHoldSpeedOption() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HoldSpeedOption.X3)

    /**
     * Backs the "Auto-queue" switch on the player info panel's related-videos header (Round 5 Task
     * 10) -- same [PlayerPrefsRepository]-backed mapping shape as [resizeMode]/[repeatEnabled]/etc.
     * above. Read directly (`.value`) by [advanceToNext] below rather than collected as a
     * `StateFlow` param the way it's exposed to the UI, since that call site isn't composable.
     */
    val autoQueueEnabled: StateFlow<Boolean> = playerPrefsRepository.prefs
        .map { it.autoQueueEnabled }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** Persists the "Screen" row's tap-to-cycle selection. */
    fun onSelectResizeMode(mode: ResizeMode) {
        viewModelScope.launch { playerPrefsRepository.update { it.copy(resizeMode = mode.toPlayerResizeMode()) } }
    }

    /** Persists the "Repeat" row's toggle. */
    fun toggleRepeat() {
        viewModelScope.launch { playerPrefsRepository.update { it.copy(repeatEnabled = !it.repeatEnabled) } }
    }

    /** Persists the "Brightness gesture" row's toggle. */
    fun toggleBrightnessGesture() {
        viewModelScope.launch {
            playerPrefsRepository.update { it.copy(brightnessGestureEnabled = !it.brightnessGestureEnabled) }
        }
    }

    /** Persists the "Zoom gesture" row's toggle. */
    fun toggleZoomGesture() {
        viewModelScope.launch {
            playerPrefsRepository.update { it.copy(zoomGestureEnabled = !it.zoomGestureEnabled) }
        }
    }

    /** Persists the "Speed when holding" row's menu selection. */
    fun onSelectHoldSpeed(option: HoldSpeedOption) {
        viewModelScope.launch { playerPrefsRepository.update { it.copy(holdSpeed = option.toHoldSpeed()) } }
    }

    /** Persists the "Auto-queue" row's toggle (Round 5 Task 10). */
    fun toggleAutoQueue() {
        viewModelScope.launch { playerPrefsRepository.update { it.copy(autoQueueEnabled = !it.autoQueueEnabled) } }
    }

    /**
     * Records watch history for [videoId], called once from `NourTubeApp.kt`'s player route on
     * every player open -- direct `VideoCard` taps and the options-sheet "Play" action alike, since
     * both land here regardless of which path navigated to the player.
     *
     * [title] is `null` in every real call site today: this `:app`-level bridge is called from
     * `NourTubeApp.kt`'s player route, which has only the `videoId` nav argument, not a resolved
     * title. (The real title *is* resolved deeper in the player, inside
     * [com.nourtube.app.player.PlayerViewModel]'s `StreamResolver.resolveOptions` call, and stamped
     * onto the Media3 session metadata via `PlayerConnection.playStream` as of Round 6 Task 5 -- but
     * that lives in `:player` and isn't surfaced back up to this history call.) When [title] is
     * `null`, [bestKnownVideo] is consulted: if history already holds a real (non-stub) entry for
     * [videoId] -- e.g. one
     * `VideoActionsViewModel.recordAndPlay` just recorded via the options sheet -- that entry's
     * title/thumbnail/channel are preserved and simply moved to the front; otherwise the history
     * entry is recorded with `title = videoId`, same as before.
     *
     * The [title] parameter still exists, rather than being dropped, so this stays correct for a
     * future data path that *does* resolve a real title after the initial open: calling this again
     * with the same [videoId] and the resolved [title] safely *upgrades* the entry in place --
     * [WatchHistoryRepository.record] moves the matching entry to the front and replaces it rather
     * than duplicating it -- instead of leaving `title = videoId` stuck in history forever.
     */
    fun onVideoOpened(videoId: String, title: String? = null) {
        val fallback = Video(
            id = videoId,
            title = title ?: videoId,
            channelName = "",
            thumbnailUrl = "",
            durationSeconds = 0,
        )
        // Set synchronously so isLiked/isInWatchLater (keyed only on id) update immediately,
        // regardless of how long the bestKnownVideo() lookup below takes to complete.
        _currentVideo.value = fallback
        viewModelScope.launch {
            // A caller-supplied title is already real data (today, no call site provides one --
            // see the class doc -- but the parameter is kept for a future data path that does);
            // only fall back to history when nothing better was passed in.
            val video = if (title != null) fallback else bestKnownVideo(videoId)
            _currentVideo.value = video
            watchHistoryRepository.record(video, System.currentTimeMillis())
        }
    }

    /**
     * Looks up [videoId] in watch history for an entry that already carries real metadata (i.e.
     * wasn't itself recorded as an id-only stub -- see [onVideoOpened]'s doc), returning it in
     * preference to a fresh stub. This is what lets a re-open of a video the options-sheet "Play"
     * action (or an earlier watch this session) already recorded with a full [Video] keep its
     * title/thumbnail/channel instead of being clobbered by [onVideoOpened]'s id-only fallback,
     * and lets [toggleLike]/[toggleWatchLater] save the richest [Video] available rather than
     * whatever stub happened to be cached in [_currentVideo] at open time.
     */
    private suspend fun bestKnownVideo(videoId: String): Video {
        val known = watchHistoryRepository.history.first()
            .firstOrNull { it.video.id == videoId }
            ?.video
        return if (known != null && known.title != videoId) {
            known
        } else {
            Video(
                id = videoId,
                title = videoId,
                channelName = "",
                thumbnailUrl = "",
                durationSeconds = 0,
            )
        }
    }

    /** Toggles like status for the currently open video ([onVideoOpened]'s most recent call); a no-op if none is open. */
    fun toggleLike() {
        val video = _currentVideo.value ?: return
        val shouldRemove = isLiked.value
        viewModelScope.launch {
            if (shouldRemove) likedVideosRepository.remove(video.id) else likedVideosRepository.add(bestKnownVideo(video.id))
        }
    }

    /** Toggles Watch Later status for the currently open video; a no-op if none is open. */
    fun toggleWatchLater() {
        val video = _currentVideo.value ?: return
        val shouldRemove = isInWatchLater.value
        viewModelScope.launch {
            if (shouldRemove) watchLaterRepository.remove(video.id) else watchLaterRepository.add(bestKnownVideo(video.id))
        }
    }

    /** Removes [videoId] from the play queue -- backs each [com.nourtube.app.player.PlayerScreen] queue row's remove button. */
    fun removeQueued(videoId: String) {
        playQueue.remove(videoId)
    }

    /**
     * Promotes [videoId] one position earlier in the play queue -- backs each
     * [com.nourtube.app.player.PlayerScreen] queue row's up arrow (Round 6 Task 4).
     */
    fun moveQueuedUp(videoId: String) {
        playQueue.moveUp(videoId)
    }

    /**
     * Demotes [videoId] one position later in the play queue -- backs each
     * [com.nourtube.app.player.PlayerScreen] queue row's down arrow (Round 6 Task 4).
     */
    fun moveQueuedDown(videoId: String) {
        playQueue.moveDown(videoId)
    }

    /** Moves a queued video from [fromIndex] to [toIndex] -- backs drag-to-reorder in the queue panel. */
    fun moveQueued(fromIndex: Int, toIndex: Int) {
        playQueue.move(fromIndex, toIndex)
    }

    /** Randomises the pending queue (v1.11.8). Already-played history is left alone. */
    fun shuffleQueue() {
        playQueue.shuffle()
    }

    /** Whether an exhausted queue starts over instead of ending (v1.11.8). */
    val repeatQueue: StateFlow<Boolean> = playQueue.repeatQueue

    fun setRepeatQueue(enabled: Boolean) {
        playQueue.setRepeatQueue(enabled)
    }

    /**
     * Steps back to the video played before the current one (v1.11.8), returning its id for the
     * caller to navigate to, or `null` when there is nothing before it.
     *
     * The current video is pushed back onto the queue by [PlayQueue.previous], so skipping forward
     * afterwards returns to it rather than past it.
     */
    fun previousQueued(): String? = playQueue.previous()?.id

    /**
     * Advances to the next video once the current one finishes playing -- called from the player
     * route's `onPlaybackEnded` (itself driven by [com.nourtube.app.player.PlaybackEndedGuard]).
     * The user's explicit [PlayQueue] always takes precedence: if it holds a video, that one is
     * used exactly as this function always worked, and [relatedVideos]/[autoQueueEnabled] are
     * never even consulted. Only when the queue is *empty* does Round 5 Task 10's GreenTuber-style
     * "Auto-queue" toggle kick in: if [autoQueueEnabled] is on, this falls through to
     * [relatedVideos], advancing to the first entry that isn't the video which just finished
     * (avoiding an immediate self-loop -- a video's own related list not infrequently surfaces
     * itself) -- or no-ops if every related video is filtered out, the list is empty, or the
     * toggle is off. Either way, the chosen video is recorded into watch history with its full,
     * already-known metadata -- mirroring [VideoActionsViewModel.recordAndPlay], the only other
     * path that records history from a complete [Video] rather than [onVideoOpened]'s id-only
     * fallback (both the queued [Video] from the options sheet's "Enqueue" action and a related
     * [Video] from [com.nourtube.app.core.model.VideoDetails.relatedVideos] always have real
     * metadata in hand) -- then invokes [navigateToNext] with it so the caller can navigate,
     * replacing the current player back-stack entry so "back" from the auto-advanced video
     * doesn't return to the one that just ended.
     *
     * [relatedVideos] is passed in by the caller (NourTubeApp.kt's player route) rather than this
     * ViewModel reaching into `PlayerDetailsViewModel.details` itself: both ViewModels are
     * independently scoped to the same `player/{videoId}` back-stack entry already (see
     * `PlayerDetailsViewModel`'s own class doc for why it likewise doesn't coordinate with this
     * bridge for its watch-history write), and the one call site that wires `onPlaybackEnded`
     * already holds both values in scope. Giving this bridge a direct dependency on
     * `PlayerDetailsViewModel` -- or inventing some third shared holder -- would be strictly more
     * machinery than the caller just passing the list straight through, the same reasoning
     * `PlayerDetailsViewModel` itself already documents for not coordinating with this class.
     *
     * Deliberately does **not** filter [relatedVideos] against
     * `com.nourtube.app.library.api.HiddenContentRepository`: unlike [PlayQueue.items] (already an
     * in-memory `StateFlow`, safe to peek synchronously), `HiddenContentRepository.hiddenVideoIds`
     * is a suspending, DataStore-backed `Flow` -- consulting it here would add a real suspension
     * point (and a dependency this bridge doesn't otherwise need) to the hot `STATE_ENDED` decision
     * path for what's otherwise a nice-to-have filter. Left as a known, documented gap rather than
     * paying that cost; a hidden video can still surface as an auto-queued "up next" pick.
     *
     * Fixes the Round-5 Task-3 review's Important finding: this used to run as
     * `PlayQueue.popNext()` (synchronous) followed by a suspending `record()` call inside the
     * *caller's* `rememberCoroutineScope()`, which is scoped to the current back-stack entry. A
     * user tapping "back" at the exact moment playback ended could cancel that coroutine after
     * the pop but before the record/navigate, silently losing the video -- not played, not
     * recorded, no longer queued.
     *
     * Now: the queue head is only *peeked* ([PlayQueue.items] directly, not [PlayQueue.popNext]),
     * and the whole sequence runs in [viewModelScope] rather than the caller's scope -- though
     * that alone isn't sufficient, since this ViewModel is *also* back-stack-entry-scoped (its
     * `viewModelScope` is cancelled by the very same back-press). The write itself runs inside
     * `withContext(NonCancellable)`, so once started it always finishes -- mirroring
     * `PlaylistDetailViewModel.delete`'s fix for the same class of race -- guaranteeing the video
     * is never left half-recorded. [PlayQueue.remove] (only when the pick came from the queue) and
     * [navigateToNext] only run afterwards if this coroutine is still active; if the user's
     * back-press cancelled it while the write was in flight, both are skipped and, for a queued
     * pick, the video is left exactly where it was -- still the head of the queue, never removed,
     * never navigated to (an auto-queued pick, having never been queued, simply isn't navigated to
     * -- there's nothing else to leave untouched). Since those two steps run back-to-back with no
     * suspension in between, a concurrent back-press can't land between them either.
     */
    fun advanceToNext(relatedVideos: List<Video> = emptyList(), navigateToNext: (Video) -> Unit) {
        val queuedNext = playQueue.items.value.firstOrNull()
        val next = queuedNext
            ?: relatedVideos.takeIf { autoQueueEnabled.value }
                ?.firstOrNull { it.id != _currentVideo.value?.id }
            ?: return
        viewModelScope.launch {
            withContext(NonCancellable) {
                watchHistoryRepository.record(next, System.currentTimeMillis())
            }
            if (isActive) {
                if (queuedNext != null) playQueue.remove(next.id)
                navigateToNext(next)
            }
        }
    }
}

/** [PlayerResizeMode] <-> `:player`'s local [ResizeMode] -- both enums share identical case names by design, mapped explicitly (not by ordinal/name) so a future reordering on either side can't silently cross-wire the two. */
private fun PlayerResizeMode.toResizeMode(): ResizeMode = when (this) {
    PlayerResizeMode.FIT -> ResizeMode.FIT
    PlayerResizeMode.FILL -> ResizeMode.FILL
    PlayerResizeMode.ZOOM -> ResizeMode.ZOOM
}

private fun ResizeMode.toPlayerResizeMode(): PlayerResizeMode = when (this) {
    ResizeMode.FIT -> PlayerResizeMode.FIT
    ResizeMode.FILL -> PlayerResizeMode.FILL
    ResizeMode.ZOOM -> PlayerResizeMode.ZOOM
}

/** [HoldSpeed] <-> `:player`'s local [HoldSpeedOption] -- same explicit-mapping rationale as [PlayerResizeMode.toResizeMode]. */
private fun HoldSpeed.toHoldSpeedOption(): HoldSpeedOption = when (this) {
    HoldSpeed.OFF -> HoldSpeedOption.OFF
    HoldSpeed.X2 -> HoldSpeedOption.X2
    HoldSpeed.X3 -> HoldSpeedOption.X3
}

private fun HoldSpeedOption.toHoldSpeed(): HoldSpeed = when (this) {
    HoldSpeedOption.OFF -> HoldSpeed.OFF
    HoldSpeedOption.X2 -> HoldSpeed.X2
    HoldSpeedOption.X3 -> HoldSpeed.X3
}

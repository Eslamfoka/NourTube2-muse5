package com.nourtube.app

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AddToQueue
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.NotInterested
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Unsubscribe
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WatchLater
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Feature
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoOption
import com.nourtube.app.extractor.api.StreamResolver
import com.nourtube.app.feature.downloads.DownloadManager
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.LikedVideosRepository
import com.nourtube.app.library.api.Playlist
import com.nourtube.app.library.api.PlaylistsRepository
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchLaterRepository
import com.nourtube.app.player.PlayerConnection
import com.nourtube.app.vip.api.FeatureGate
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * One-shot events [VideoOptionsHost] reacts to, as opposed to the continuously-rendered
 * [VideoActionsViewModel.activeVideo]/[VideoActionsViewModel.options] state.
 */
sealed class VideoActionEvent {
    data class NavigateToPlayer(val videoId: String) : VideoActionEvent()

    /** Round 24: open the uploader's channel instead of playing the video. */
    data class NavigateToChannel(val channelId: String) : VideoActionEvent()
    /**
     * [messageRes] is a string resource id for the same reason [VideoOption.labelRes] is: this
     * `ViewModel` has no `Context`, so `VideoOptionsHost` resolves it against the locale-wrapped
     * Activity resources when it shows the snackbar.
     */
    data class ShowSnackbar(@StringRes val messageRes: Int) : VideoActionEvent()
    data class ShowPlaylistPicker(val video: Video) : VideoActionEvent()
    data object RequirePaywall : VideoActionEvent()

    /**
     * The options sheet's "Start playing in a popup" entry was tapped for [video] and
     * [Feature.POPUP_PLAYER] is unlocked -- [VideoOptionsHost]'s caller (`NourTubeApp.kt`) reacts by
     * checking/requesting the "draw over other apps" permission and, once granted, calling
     * [VideoActionsViewModel.startPopupPlayback]. Deliberately carries no playback side effect of
     * its own: unlike [ShowSnackbar]/[ShowPlaylistPicker], reacting to this event needs Activity-only
     * APIs ([android.provider.Settings.canDrawOverlays], `ActivityResultLauncher`) this `:app`-level
     * ViewModel has no business depending on -- see [VideoActionsViewModel.requestPopupPlayer]'s doc.
     */
    data class RequestPopupPlayer(val video: Video) : VideoActionEvent()
}

/**
 * Backs the global per-video options bottom sheet ([VideoOptionsHost]), hosted once at the
 * Scaffold level in [NourTubeApp] so every list screen's "3-dot"/long-press affordance
 * ([com.nourtube.app.core.ui.components.VideoCard]'s `onOptionsClick`/`onLongPress`) shares one
 * instance -- mirroring [InboxViewModel]/[AppShellViewModel]'s whole-app-shell scoping (both use
 * [SharingStarted.Eagerly] for the same reason: a single long-lived consumer for the process
 * lifetime, not a per-screen subscriber whose (dis)appearance should start/stop collection).
 *
 * Also owns watch-history recording for the one "open a video" path that has a full [Video] to
 * record up front ([recordAndPlay], invoked by the `play` option below): every screen's
 * `onVideoClick` is `(String) -> Unit` (id only), so there's no [Video] available at those direct
 * [VideoCard][com.nourtube.app.core.ui.components.VideoCard]-tap call sites to record without
 * changing feature-module screen signatures. [recordAndPlay] recording here is therefore
 * redundant-but-harmless with [PlayerLibraryBridge.onVideoOpened] (`WatchHistoryRepository.record`
 * de-dupes by `videoId`, moving the entry to front either way) -- [PlayerLibraryBridge] is what
 * actually closes the gap for every other, `videoId`-only path, including direct `VideoCard` taps.
 *
 * [downloadManager]/[featureGate] mirror [PlayerDownloadBridge]'s dependency shape rather than
 * injecting that ViewModel directly: [PlayerDownloadBridge] is scoped to the player's nav back
 * stack entry (via `hiltViewModel()` in [NourTubeApp]'s player route), so it isn't a shared
 * singleton this whole-app-shell ViewModel could reuse. Unlike the Player screen (which gates the
 * "Download" button behind a `LockedFeatureGate` composable wrapper), this sheet has no such UI
 * wrapper around each list row, so the gate check happens here instead, in [download].
 *
 * [playQueue] backs the "Enqueue" option ([enqueue]): unlike every other collaborator here, it's
 * injected directly rather than through a `:library-api` repository interface, since [PlayQueue]
 * is itself a plain process-wide `@Singleton` with no persistence/IO to abstract behind one (see
 * its own class doc). The queue it holds is read back out on the player route's `onPlaybackEnded`
 * (via [PlayerLibraryBridge]) to drive auto-advance.
 *
 * [playerConnection]/[streamResolver] (Round 5 Task 9) back the options sheet's "Start playing in
 * the background" entry ([playInBackground]) -- both are direct app-wide `@Singleton`s the same
 * way [downloadManager]/[featureGate] are, injected here rather than reusing
 * `PlayerLibraryBridge`/`PlayerViewModel` (both back-stack-entry-scoped to a *specific open player
 * screen*, which "start playback without opening the player screen" has no such thing). Round 5
 * Task 11's "Start playing in a popup" entry ([requestPopupPlayer]/[startPopupPlayback]) reuses the
 * exact same two collaborators via the shared [startPlaybackViaConnection] helper -- see
 * [VideoActionEvent.RequestPopupPlayer]'s doc for why *starting* that playback is split into a
 * separate, later-invoked [startPopupPlayback] rather than happening inline here the way
 * [playInBackground] does. [addToPlaylist] needs neither: it's a thin wrapper the Player screen's
 * "Add To" panel button shares with the sheet's own "Add to playlist" entry, both just opening
 * [VideoOptionsHost]'s picker dialog.
 */
@HiltViewModel
class VideoActionsViewModel @Inject constructor(
    private val watchLaterRepository: WatchLaterRepository,
    private val likedVideosRepository: LikedVideosRepository,
    private val playlistsRepository: PlaylistsRepository,
    private val hiddenContentRepository: HiddenContentRepository,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val downloadManager: DownloadManager,
    private val featureGate: FeatureGate,
    private val playQueue: PlayQueue,
    private val playerConnection: PlayerConnection,
    private val streamResolver: StreamResolver,
    private val resumePositions: com.nourtube.app.player.ResumePositionSource,
) : ViewModel() {

    private val _activeVideo = MutableStateFlow<Video?>(null)
    val activeVideo: StateFlow<Video?> = _activeVideo.asStateFlow()

    private val _events = MutableSharedFlow<VideoActionEvent>()
    val events: SharedFlow<VideoActionEvent> = _events

    /** Backs [VideoOptionsHost]'s "add to playlist" picker dialog. */
    val playlists: StateFlow<List<Playlist>> = playlistsRepository.playlists
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val isInWatchLater: StateFlow<Boolean> = _activeVideo
        .flatMapLatest { video -> video?.let { watchLaterRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val isLiked: StateFlow<Boolean> = _activeVideo
        .flatMapLatest { video -> video?.let { likedVideosRepository.contains(it.id) } ?: flowOf(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    @OptIn(ExperimentalCoroutinesApi::class)
    private val isSubscribed: StateFlow<Boolean> = _activeVideo
        .flatMapLatest { video ->
            val channelId = video?.channelId
            if (channelId != null) subscriptionsRepository.isSubscribed(channelId) else flowOf(false)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The options list for [activeVideo], reactively rebuilt from [buildOptions]; empty while no video is open. */
    val options: StateFlow<List<VideoOption>> = combine(
        _activeVideo,
        isInWatchLater,
        isLiked,
        isSubscribed,
    ) { video, inWatchLater, liked, subscribed ->
        video?.let { buildOptions(it, inWatchLater, liked, subscribed) } ?: emptyList()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Opens the sheet for [video] -- called from every list screen's `onVideoOptions`. */
    fun open(video: Video) {
        _activeVideo.value = video
    }

    /** Closes the sheet without performing any action (swipe-to-dismiss / scrim tap). */
    fun dismiss() {
        _activeVideo.value = null
    }

    /** Dispatches a tapped [VideoOption.key] for [activeVideo], then closes the sheet. */
    fun onOption(key: String) {
        val video = _activeVideo.value ?: return
        when (key) {
            "play" -> recordAndPlay(video)
            "go_to_channel" -> video.channelId?.takeIf { it.isNotBlank() }?.let {
                emitEvent(VideoActionEvent.NavigateToChannel(it))
            }
            "download" -> download(video)
            "add_playlist" -> addToPlaylist(video)
            "background" -> playInBackground(video)
            "play_popup" -> requestPopupPlayer(video)
            "enqueue" -> enqueue(video)
            "watch_later" -> toggleWatchLater(video)
            "like" -> toggleLike(video)
            "not_interested" -> notInterested(video)
            "dont_recommend" -> dontRecommendChannel(video)
            "subscribe" -> subscribeToChannel(video)
            "unsubscribe" -> unsubscribeFromChannel(video)
        }
        dismiss()
    }

    /**
     * Records [video] into watch history, then requests player navigation. This is the single
     * history-recording path in the app -- see the class doc for why direct `VideoCard` taps
     * elsewhere don't also record.
     */
    fun recordAndPlay(video: Video) {
        viewModelScope.launch {
            watchHistoryRepository.record(video, System.currentTimeMillis())
            _events.emit(VideoActionEvent.NavigateToPlayer(video.id))
        }
    }

    /**
     * Opens the playlist-picker dialog for [video] by emitting [VideoActionEvent.ShowPlaylistPicker]
     * -- shared by the options sheet's "Add to playlist" entry ([onOption]'s `"add_playlist"` case)
     * and the Player screen's dedicated "Add To" panel button (wired directly to this function in
     * `NourTubeApp.kt`'s player route, using [PlayerLibraryBridge.currentVideo] to know which video
     * is open -- see that property's doc). Both land on the same [VideoOptionsHost] picker dialog
     * since it's the same shared [VideoActionsViewModel] instance either way.
     */
    fun addToPlaylist(video: Video) {
        emitEvent(VideoActionEvent.ShowPlaylistPicker(video))
    }

    /**
     * Starts playback of [video] directly via [playerConnection]/[streamResolver] -- without
     * emitting [VideoActionEvent.NavigateToPlayer] or otherwise opening the Player screen -- and
     * records it into watch history exactly like [recordAndPlay] does (just without the navigation
     * half). Backs the options sheet's "Start playing in the background" entry ([onOption]'s
     * `"background"` key). Gated behind [Feature.BACKGROUND_PLAYBACK] the same way [download] gates
     * [Feature.DOWNLOADS] -- this is the "future UI affordance/enforcement pass"
     * [PlayerViewModel.isBackgroundPlaybackUnlocked]'s doc anticipated, now landed for both this
     * sheet entry and the Player screen's own "Background" panel button (which gates identically,
     * via [PlayerViewModel.isBackgroundPlaybackUnlocked] + `LockedFeatureGate`).
     *
     * This works with no separate "background service" plumbing because [PlaybackService] is a
     * real Media3 `MediaSessionService`: once [PlayerConnection.playStream] starts it, the session
     * (and its media notification) keeps running independent of any UI observing it -- there is no
     * further "enter background mode" step. A later Player screen open for this (or any) video
     * simply reattaches to this same `MediaController`/session rather than starting a new one --
     * see the real [PlayerConnection.connect]'s idempotent "already connected" early-return.
     *
     * [playerConnection.connect] failures are handled the same way [PlayerViewModel]'s own `init`
     * block handles them: rethrow [CancellationException] so structured concurrency still sees
     * cancellation, turn any other failure into a snackbar rather than letting it crash
     * [viewModelScope].
     */
    private fun playInBackground(video: Video) {
        if (!featureGate.isUnlocked(Feature.BACKGROUND_PLAYBACK)) {
            emitEvent(VideoActionEvent.RequirePaywall)
            return
        }
        viewModelScope.launch {
            watchHistoryRepository.record(video, System.currentTimeMillis())
            if (startPlaybackViaConnection(video)) {
                _events.emit(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playing_background))
            }
        }
    }

    /**
     * Emits [VideoActionEvent.RequestPopupPlayer] for [video] once [Feature.POPUP_PLAYER] is
     * confirmed unlocked -- backs the options sheet's "Start playing in a popup" entry ([onOption]'s
     * `"play_popup"` key). Unlike [playInBackground], this function deliberately does **not** itself
     * connect/resolve/play anything: showing the popup needs the "draw over other apps" permission
     * checked/requested *first* (an Activity-only concern this `:app`-level, non-Activity-scoped
     * ViewModel has no dependency on), and only once that's confirmed should playback actually start
     * -- see [startPopupPlayback], which [VideoOptionsHost]'s caller (`NourTubeApp.kt`) invokes after
     * the permission check succeeds, exactly mirroring the two-step "check permission, then act"
     * flow the player panel's own "Popup" button follows (there, playback is already running, so
     * that flow only needs the permission step before starting `PopupPlayerService`).
     */
    private fun requestPopupPlayer(video: Video) {
        if (!featureGate.isUnlocked(Feature.POPUP_PLAYER)) {
            emitEvent(VideoActionEvent.RequirePaywall)
            return
        }
        emitEvent(VideoActionEvent.RequestPopupPlayer(video))
    }

    /**
     * Starts playback of [video] via the same connect/resolve/play sequence [playInBackground] uses
     * ([startPlaybackViaConnection]), then invokes [onReady] instead of showing a snackbar -- called
     * by `NourTubeApp.kt` once the "draw over other apps" permission has been confirmed for a
     * [VideoActionEvent.RequestPopupPlayer] request, so it can start `PopupPlayerService` showing the
     * now-playing video. This function never touches `WindowManager`/overlay APIs itself -- like
     * every other collaborator here, [playerConnection]/[streamResolver] are the only "real"
     * side-effecting dependencies this ViewModel has.
     */
    fun startPopupPlayback(video: Video, onReady: () -> Unit) {
        viewModelScope.launch {
            watchHistoryRepository.record(video, System.currentTimeMillis())
            if (startPlaybackViaConnection(video)) {
                onReady()
            }
        }
    }

    /**
     * Connects [playerConnection] (idempotent -- a no-op if already connected) and, on success,
     * resolves and starts [video]'s default stream variant via [streamResolver]/
     * [PlayerConnection.playStream]. Shared by [playInBackground] and [startPopupPlayback], the two
     * "start playback without opening the Player screen" entry points, which differ only in what
     * happens *after* a successful start (a snackbar vs. invoking a caller-supplied [onReady]-style
     * callback) -- both already recorded [video] into watch history before calling this, matching
     * [recordAndPlay]'s "record first" ordering.
     *
     * Returns whether playback actually started, so callers can skip their own post-start step
     * (snackbar / `onReady`) on failure -- a connect failure or [AppResult.Failure] both surface a
     * "Couldn't start playback" snackbar from here directly (the one message both callers want on
     * failure) and return `false`.
     *
     * **Reattach guard (final-review Important finding 1):** mirrors
     * [com.nourtube.app.player.PlayerViewModel.init]'s reattach check -- if [playerConnection]
     * already has [video] loaded and live (not idle/ended), this skips [PlayerConnection.playStream]
     * entirely rather than re-resolving the stream and restarting it from position 0 via
     * `setMediaItem`. This is the identical bug class Round 5 Task 9 fixed at the Player-screen
     * call site (`PlayerViewModel.init`), just left open here until now: the same video can appear
     * in a list the user is browsing (recently watched, subscriptions, a related-videos row) while
     * already playing elsewhere (started via a prior Background/Popup tap, or the Player screen
     * itself), and tapping "Start playing in the background"/"Start playing in a popup" for it
     * used to blow that away every time. On a true reattach, [PlayerConnection.play] is called
     * only if the session isn't already playing -- resuming a paused video without touching the
     * media item, the same "adopt the existing state, don't restart" idea `switchVariant`/
     * `PlayerViewModel.init`'s own reattach branch already use elsewhere.
     */
    private suspend fun startPlaybackViaConnection(video: Video): Boolean {
        try {
            playerConnection.connect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            _events.emit(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playback_failed))
            return false
        }
        if (playerConnection.currentMediaId() == video.id && !playerConnection.isIdleOrEnded()) {
            if (!playerConnection.isPlaying.value) playerConnection.play()
            return true
        }
        return when (val result = streamResolver.resolveOptions(video.id)) {
            is AppResult.Success -> {
                val options = result.value
                val defaultVariant = options.variants[options.defaultVariantIndex]
                // Resume where the user left off, not at zero (v1.9.3). Background/popup playback
                // used to always restart the video, and — because the player screen then saw it
                // already live and took its reattach path — opening the player afterwards left it
                // at the beginning too. See PlayerConnection.playStream's doc.
                playerConnection.playStream(
                    defaultVariant.url,
                    video.id,
                    video.title,
                    video.channelName,
                    options.subtitles,
                    startPositionMs = resumePositions.positionFor(video.id),
                )
                true
            }
            is AppResult.Failure -> {
                _events.emit(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_playback_failed))
                false
            }
        }
    }

    /** Adds [video] to an existing playlist -- called from [VideoOptionsHost]'s picker dialog. */
    fun addToExistingPlaylist(playlistId: String, video: Video) {
        viewModelScope.launch { playlistsRepository.addVideo(playlistId, video) }
    }

    /** Creates a new playlist named [name] and adds [video] to it -- the picker dialog's "New playlist" flow. */
    fun createPlaylistAndAddVideo(name: String, video: Video) {
        viewModelScope.launch {
            val playlistId = playlistsRepository.create(name)
            playlistsRepository.addVideo(playlistId, video)
        }
    }

    private fun download(video: Video) {
        if (featureGate.isUnlocked(Feature.DOWNLOADS)) {
            downloadManager.enqueueDownload(video.id, video.title, audioOnly = false)
        } else {
            emitEvent(VideoActionEvent.RequirePaywall)
        }
    }

    /**
     * Appends [video] to [PlayQueue] -- the "Enqueue" option -- then reports whether it was
     * actually added or was already queued. Reads [PlayQueue.items] synchronously *before*
     * calling [PlayQueue.add], the same "read first, mutate after" ordering [toggleWatchLater]/
     * [toggleLike] use, since [PlayQueue.add] itself would otherwise already reflect the
     * just-added video by the time the dup check ran.
     */
    private fun enqueue(video: Video) {
        val alreadyQueued = playQueue.items.value.any { it.id == video.id }
        playQueue.add(video)
        emitEvent(
            VideoActionEvent.ShowSnackbar(
                if (alreadyQueued) R.string.vopt_snack_already_queued else R.string.vopt_snack_added_to_queue,
            ),
        )
    }

    private fun toggleWatchLater(video: Video) {
        // Read .value synchronously, before the queued coroutine runs and before dismiss() (in
        // onOption) flips activeVideo back to null -- reading it lazily inside the launch block
        // would race dismiss() resetting isInWatchLater back to its "no active video" default.
        val shouldRemove = isInWatchLater.value
        viewModelScope.launch {
            if (shouldRemove) watchLaterRepository.remove(video.id) else watchLaterRepository.add(video)
        }
    }

    private fun toggleLike(video: Video) {
        val shouldRemove = isLiked.value
        viewModelScope.launch {
            if (shouldRemove) likedVideosRepository.remove(video.id) else likedVideosRepository.add(video)
        }
    }

    private fun notInterested(video: Video) {
        viewModelScope.launch { hiddenContentRepository.hideVideo(video.id) }
        emitEvent(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_not_interested))
    }

    private fun dontRecommendChannel(video: Video) {
        val channelId = video.channelId ?: return
        viewModelScope.launch { hiddenContentRepository.hideChannel(channelId) }
        emitEvent(VideoActionEvent.ShowSnackbar(R.string.vopt_snack_dont_recommend))
    }

    private fun subscribeToChannel(video: Video) {
        val channelId = video.channelId ?: return
        viewModelScope.launch {
            subscriptionsRepository.subscribe(
                SubscribedChannel(
                    channelId = channelId,
                    name = video.channelName,
                    avatarUrl = video.channelAvatarUrl ?: "",
                    subscribedAtMillis = System.currentTimeMillis(),
                ),
            )
        }
    }

    private fun unsubscribeFromChannel(video: Video) {
        val channelId = video.channelId ?: return
        viewModelScope.launch { subscriptionsRepository.unsubscribe(channelId) }
    }

    private fun emitEvent(event: VideoActionEvent) {
        viewModelScope.launch { _events.emit(event) }
    }

    /**
     * Every label here is a **string resource id**, resolved by [VideoOptionsSheet] rather than
     * here. A `ViewModel` has no `Context`, so it cannot see the language the user picked in
     * Settings; building finished English strings here is exactly why this menu stayed English on
     * an Arabic phone. The sheet resolves each id against the Activity's (locale-wrapped)
     * resources, so the menu follows the app language with no further plumbing.
     */
    private fun buildOptions(video: Video, inWatchLater: Boolean, liked: Boolean, subscribed: Boolean): List<VideoOption> {
        val options = mutableListOf(
            VideoOption("play", R.string.vopt_play, Icons.Filled.PlayArrow),
            VideoOption("download", R.string.vopt_download, Icons.Filled.Download),
        )
        // Round 24: "Go to channel" — open the uploader's channel instead of playing (only when we
        // know the channel id).
        if (!video.channelId.isNullOrBlank()) {
            options += VideoOption("go_to_channel", R.string.vopt_go_to_channel, Icons.Filled.AccountCircle)
        }
        options += listOf(
            VideoOption("background", R.string.vopt_background, Icons.Filled.Headphones),
            VideoOption("play_popup", R.string.vopt_popup, Icons.Filled.PictureInPicture),
            VideoOption("add_playlist", R.string.vopt_add_playlist, Icons.AutoMirrored.Filled.PlaylistAdd),
            VideoOption("enqueue", R.string.vopt_enqueue, Icons.Filled.AddToQueue),
            VideoOption(
                key = "watch_later",
                labelRes = if (inWatchLater) R.string.vopt_watch_later_remove else R.string.vopt_watch_later_add,
                icon = Icons.Filled.WatchLater,
            ),
            VideoOption(
                key = "like",
                labelRes = if (liked) R.string.vopt_unlike else R.string.vopt_like,
                icon = Icons.Filled.ThumbUp,
            ),
            VideoOption("not_interested", R.string.vopt_not_interested, Icons.Filled.NotInterested),
        )
        if (video.channelId != null) {
            options += VideoOption("dont_recommend", R.string.vopt_dont_recommend, Icons.Filled.VisibilityOff)
            options += if (subscribed) {
                VideoOption("unsubscribe", R.string.vopt_unsubscribe, Icons.Filled.Unsubscribe)
            } else {
                VideoOption("subscribe", R.string.vopt_subscribe, Icons.Filled.Subscriptions)
            }
        }
        return options
    }
}

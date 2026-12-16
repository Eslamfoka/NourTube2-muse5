package com.nourtube.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.player.PlayerConnection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * What the in-app mini-player bar (Round 6 Task 6) renders. A `null` [MiniPlayerViewModel.uiState]
 * means "nothing playing -- hide the bar"; a non-null value carries everything the bar shows plus
 * the [videoId] it reopens on tap.
 */
data class MiniPlayerUiState(
    val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val isPlaying: Boolean,
    val progress: Float = 0f,
)

/**
 * YouTube's stable still-thumbnail URL for [videoId]. `hqdefault` (480x360) is the largest size
 * guaranteed to exist for every video (unlike `maxresdefault`, which 404s for many), which is why
 * the mini-player derives its thumbnail from the id this way rather than plumbing a real thumbnail
 * URL through the player session -- the session metadata (Round 6 Task 5) only carries title/channel.
 */
fun youtubeThumbnailUrl(videoId: String): String = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"

/**
 * How far into a video the user must be before tapping another one asks what to do. Below this,
 * switching costs nothing worth a dialog. (0.20.3, owner's call.)
 */
internal const val PROMPT_AFTER_MS = 30_000L

/**
 * Drives the in-app mini-player bar shown above the bottom nav on every screen except the full
 * player, whenever the shared [PlayerConnection] session has a live video. Reads only the
 * connection's reactive [PlayerConnection.nowPlaying]/[PlayerConnection.isPlaying] -- it never
 * starts playback itself, so it stays a thin projection of whatever the session is already doing
 * (started from the player screen, an options-sheet "background"/"popup" action, or auto-advance).
 *
 * [uiState] uses [SharingStarted.Eagerly] for the same reason [AppShellViewModel] does: this
 * ViewModel is constructed once at the scaffold level and is the sole, permanent consumer for the
 * whole process lifetime, so eager collection is simpler and more predictable than `WhileSubscribed`
 * (which would only start collecting once the bar first subscribes and stop again 5s after it's
 * hidden -- needless churn for a value the shell always wants current).
 */
@HiltViewModel
class MiniPlayerViewModel @Inject constructor(
    private val playerConnection: PlayerConnection,
    private val autoAdvancer: QueueAutoAdvancer,
    private val playQueue: PlayQueue,
    private val contentSource: com.nourtube.app.extractor.api.ContentSource,
) : ViewModel() {

    /**
     * Whether enough of the current video has been watched that interrupting it would actually cost
     * the user something.
     *
     * 0.20.3: the open-a-video prompt asked on *every* tap while anything was playing, which turned
     * fast browsing into a dialog on every thumbnail. Under [PROMPT_AFTER_MS] there's nothing much
     * to lose by just switching, so the tap goes straight through — the prompt is there to protect a
     * video you're invested in, not to confirm every tap.
     *
     * Reads the live position rather than a flow: it's only ever needed at the instant of a tap.
     */
    fun hasWatchedEnoughToPrompt(): Boolean = playerConnection.currentPositionMs() >= PROMPT_AFTER_MS

    /**
     * Queue [videoId] without disturbing what's playing — the "Add to queue" answer to the
     * open-a-video prompt (0.20.2).
     *
     * [PlayQueue] holds real [com.nourtube.app.core.model.Video]s so the queue can render titles and
     * thumbnails, but a tap only gives us an id, so the details are fetched. That's cheap now:
     * `StreamInfoCache` almost always has this video already (the prompt appears right after a tap,
     * and the same fetch backs the player), so this usually costs no network at all. A failed fetch
     * still queues an id-only stub rather than silently dropping the video — the title fills in when
     * it plays.
     */
    fun enqueueById(videoId: String, onResult: (String) -> Unit) {
        if (playQueue.items.value.any { it.id == videoId }) {
            onResult("Already in queue")
            return
        }
        viewModelScope.launch {
            val fetched = (contentSource.fetchVideoDetails(videoId) as? AppResult.Success)?.value?.video
            val queued = fetched ?: Video(
                id = videoId,
                title = videoId,
                channelName = "",
                thumbnailUrl = youtubeThumbnailUrl(videoId),
                durationSeconds = 0,
            )
            playQueue.add(queued)
            onResult("Added to queue")
        }
    }

    /**
     * The video an auto-advance has just started, for the shell to open the player screen on.
     *
     * v1.11.4: the advance itself no longer runs from the shell — [QueueAdvanceTrigger] drives it
     * for the whole process, because a video finishing while the Activity is destroyed must still
     * play the next one. All that is left here is the part that genuinely needs a UI. See
     * [QueueAutoAdvancer.pendingNavigation].
     */
    val pendingNavigation: StateFlow<QueueNavigationRequest?> = autoAdvancer.pendingNavigation

    /** Clears [request] once the shell has navigated to it. */
    fun consumeNavigation(request: QueueNavigationRequest) = autoAdvancer.consumeNavigation(request)

    // A 1s ticker so the mini-player's progress line advances (position isn't a flow on the session).
    private val progressTicker = kotlinx.coroutines.flow.flow {
        while (true) { emit(Unit); kotlinx.coroutines.delay(1_000) }
    }

    val uiState: StateFlow<MiniPlayerUiState?> =
        combine(playerConnection.nowPlaying, playerConnection.isPlaying, progressTicker) { nowPlaying, isPlaying, _ ->
            nowPlaying?.let {
                val dur = playerConnection.durationMs()
                MiniPlayerUiState(
                    videoId = it.videoId,
                    title = it.title,
                    channelName = it.channelName,
                    thumbnailUrl = youtubeThumbnailUrl(it.videoId),
                    isPlaying = isPlaying,
                    progress = if (dur > 0) (playerConnection.currentPositionMs().toFloat() / dur).coerceIn(0f, 1f) else 0f,
                )
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** The bar's play/pause button: toggles against the session's actual current play state. */
    fun onPlayPause() {
        if (playerConnection.isPlaying.value) playerConnection.pause() else playerConnection.play()
    }

    /** The bar's close (✕) button: stops playback and clears the session, so the bar (and the media notification) go away. */
    fun onClose() {
        playerConnection.stop()
    }

    /**
     * Round 25 (owner request): entering the IPTV section stops any YouTube video still playing in
     * NourTube, so two NourTube videos never play at once. Same effect as [onClose] — stops the
     * ExoPlayer, clears the session, and dismisses the media notification / [PlaybackService]'s
     * foreground state — a no-op when nothing is playing. Named for the caller's intent.
     */
    fun stopPlaybackForIptv() {
        playerConnection.stop()
    }
}

package com.nourtube.app

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val NAV_ARG_VIDEO_ID = "videoId"

/** [PlayerDetailsViewModel.details]'s state: in flight, loaded, or failed outright. */
sealed interface VideoDetailsUiState {
    data object Loading : VideoDetailsUiState
    data class Success(val details: VideoDetails) : VideoDetailsUiState
    data class Error(val message: String) : VideoDetailsUiState
}

/**
 * [PlayerDetailsViewModel.comments]' state: not yet requested (the "Show Comments" section is
 * still collapsed), in flight, loaded, or failed (including "comments disabled" -- see
 * [ContentSource.fetchComments]'s doc: both render the same "Comments unavailable" way).
 */
sealed interface CommentsUiState {
    data object Idle : CommentsUiState
    data object Loading : CommentsUiState
    data class Success(val comments: List<CommentItem>) : CommentsUiState
    data class Error(val message: String) : CommentsUiState
}

/**
 * Backs the GreenTuber-style rich info panel shown under the player: the video's own
 * title/description/like count, its channel (name/avatar/subscriber count) with a Subscribe
 * toggle, a lazily-loaded "Show Comments" section, and a related-videos list -- all sourced from
 * [ContentSource.fetchVideoDetails]/[ContentSource.fetchComments].
 *
 * `videoId` arrives the same way [com.nourtube.app.player.PlayerViewModel]'s does: as the
 * `player/{videoId}` nav argument, read off [SavedStateHandle]. This ViewModel is instantiated via
 * `hiltViewModel()` inside the same `player/{videoId}` composable destination in `NourTubeApp.kt`,
 * so Navigation Compose supplies it the identical, entry-scoped [SavedStateHandle] --
 * [com.nourtube.app.player.PlayerViewModel]/[PlayerDownloadBridge]/[PlayerLibraryBridge] all live
 * on that same back-stack entry already.
 *
 * **Known double-fetch, accepted for tonight's scope**: [ContentSource.fetchVideoDetails] calls
 * NewPipeExtractor's `StreamInfo.getInfo()` under the hood -- the exact same call
 * [com.nourtube.app.extractor.api.StreamResolver.resolveStream] makes (driven by
 * [com.nourtube.app.player.PlayerViewModel]) to resolve the playable stream URL for the same
 * video, at player-open time. This ViewModel doesn't attempt to share or cache that fetch with
 * `PlayerViewModel`'s; see `NewPipeContentSource.fetchVideoDetails`'s KDoc (`:extractor-impl`) for
 * the full tradeoff. In short: sharing the fetch would mean either giving `:extractor-impl` a
 * `:player` dependency to plumb the already-resolved `StreamInfo` across (a real architecture
 * change), or building a request-scoped, per-videoId cache with real invalidation semantics (a
 * bigger feature on its own) -- both out of scope for tonight given this only doubles *one*
 * request per player open, not a hot loop. A shared cache is the natural follow-up if this needs
 * to get cheaper later.
 *
 * **Watch-history upgrade, without coordinating with [PlayerLibraryBridge]**: when the player
 * screen opens, [PlayerLibraryBridge.onVideoOpened] already records an id-only *stub* history
 * entry (`title = videoId`, since the player's own stream-resolution data path has no title).
 * Once [details] loads here, [WatchHistoryRepository.record] is called again directly with the
 * *real* [VideoDetails.video] -- deliberately not routed back through [PlayerLibraryBridge] via
 * some new shared "current video" signal between the two ViewModels.
 * [WatchHistoryRepository.record] already replaces-by-id and moves the matching entry to front
 * rather than merging (see its own KDoc), so a second, independent `record()` call for the same
 * videoId from a second ViewModel is exactly as safe as two sequential calls from the same one
 * would be: there's no shared mutable state to race, just two writes to the same durable store,
 * where the later one (this one, once the network fetch completes) simply wins and carries the
 * richer data. Adding a cross-ViewModel signal instead would be strictly more machinery for the
 * same outcome.
 */
@HiltViewModel
class PlayerDetailsViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
) : ViewModel() {

    private val videoId: String = checkNotNull(savedStateHandle[NAV_ARG_VIDEO_ID]) {
        "PlayerDetailsViewModel requires a '$NAV_ARG_VIDEO_ID' navigation argument"
    }

    private val _details = MutableStateFlow<VideoDetailsUiState>(VideoDetailsUiState.Loading)
    val details: StateFlow<VideoDetailsUiState> = _details.asStateFlow()

    private val _comments = MutableStateFlow<CommentsUiState>(CommentsUiState.Idle)
    val comments: StateFlow<CommentsUiState> = _comments.asStateFlow()

    private val _commentsExpanded = MutableStateFlow(false)
    val commentsExpanded: StateFlow<Boolean> = _commentsExpanded.asStateFlow()

    /** Live subscribe state for the loaded video's channel; `false` while [details] hasn't resolved a channel id yet. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val isSubscribed: StateFlow<Boolean> = _details
        .flatMapLatest { state ->
            val channelId = (state as? VideoDetailsUiState.Success)?.details?.channel?.id?.takeIf { it.isNotBlank() }
            if (channelId != null) subscriptionsRepository.isSubscribed(channelId) else flowOf(false)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        viewModelScope.launch {
            when (val result = contentSource.fetchVideoDetails(videoId)) {
                is AppResult.Success -> {
                    _details.value = VideoDetailsUiState.Success(result.value)
                    // Upgrade the id-only stub PlayerLibraryBridge.onVideoOpened recorded when the
                    // player opened -- see class doc for why this writes directly rather than
                    // coordinating with that ViewModel.
                    watchHistoryRepository.record(result.value.video, System.currentTimeMillis())
                }
                is AppResult.Failure -> {
                    _details.value = VideoDetailsUiState.Error(result.error.message)
                }
            }
        }
    }

    /**
     * Toggles the "Show Comments" section open/closed. The first time it's expanded,
     * [ContentSource.fetchComments] is fetched and cached in [comments] for the rest of this
     * ViewModel's lifetime -- collapsing and re-expanding never re-fetches. Comments can be read
     * while the video keeps playing: this has no interaction whatsoever with
     * [com.nourtube.app.player.PlayerViewModel] or its playback state.
     */
    fun toggleComments() {
        val expanding = !_commentsExpanded.value
        _commentsExpanded.value = expanding
        if (expanding && _comments.value is CommentsUiState.Idle) {
            _comments.value = CommentsUiState.Loading
            viewModelScope.launch {
                _comments.value = when (val result = contentSource.fetchComments(videoId)) {
                    is AppResult.Success -> CommentsUiState.Success(result.value)
                    is AppResult.Failure -> CommentsUiState.Error(result.error.message)
                }
            }
        }
    }

    /**
     * Toggles subscription to the loaded video's channel, mirroring
     * [com.nourtube.app.feature.browse.ChannelViewModel.toggleSubscription]: a no-op while
     * [details] hasn't resolved a channel yet. Subscribing writes the channel's *real* name/avatar
     * (from [VideoDetails.channel], resolved via NewPipeExtractor) -- for a channel a Google
     * Takeout import previously subscribed to with only an id and a blank avatar, this backfills
     * the real metadata, since [SubscriptionsRepository.subscribe] replaces by channelId rather
     * than merging.
     */
    fun toggleSubscribe() {
        val channel = (_details.value as? VideoDetailsUiState.Success)?.details?.channel ?: return
        if (channel.id.isBlank()) return
        viewModelScope.launch {
            if (isSubscribed.value) {
                subscriptionsRepository.unsubscribe(channel.id)
            } else {
                subscriptionsRepository.subscribe(
                    SubscribedChannel(
                        channelId = channel.id,
                        name = channel.name,
                        avatarUrl = channel.avatarUrl,
                        subscribedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }
}

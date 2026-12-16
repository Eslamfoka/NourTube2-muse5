package com.nourtube.app.feature.browse

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SubscribedChannel
import com.nourtube.app.library.api.SubscriptionsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val NAV_ARG_CHANNEL_ID = "channelId"

/**
 * Channel screen's view model: the channel's own metadata + uploads (from
 * [ContentSource.fetchChannel]), and subscribe/unsubscribe state backed by
 * [SubscriptionsRepository].
 *
 * `channelId` arrives as the `channel/{channelId}` nav argument (per the plan's channel-id
 * convention -- `channelId` is the canonical channel URL, which can contain characters a nav
 * route segment can't, so the caller ([SubscriptionsScreen]'s `onChannelClick`) URL-encodes it
 * when building the route). Navigation Component already Uri-decodes route arguments before they
 * reach [SavedStateHandle], so it's read here as-is -- decoding it again would corrupt a
 * channelId containing a literal '+' and can throw on a literal '%'.
 */
@HiltViewModel
class ChannelViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
) : ViewModel() {

    private val channelId: String = checkNotNull(savedStateHandle.get<String>(NAV_ARG_CHANNEL_ID)) {
        "ChannelViewModel requires a '$NAV_ARG_CHANNEL_ID' navigation argument"
    }

    private val _channel = MutableStateFlow<Channel?>(null)
    val channel: StateFlow<Channel?> = _channel.asStateFlow()

    private val _videos = MutableStateFlow<List<Video>>(emptyList())
    val videos: StateFlow<List<Video>> = _videos.asStateFlow()

    /** Set to a user-facing message when [ContentSource.fetchChannel] fails outright, `null` otherwise. */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /** Live subscribe/unsubscribe state for this channel, reflecting [SubscriptionsRepository] directly. */
    val isSubscribed: StateFlow<Boolean> = subscriptionsRepository.isSubscribed(channelId)
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    private val _isRefreshing = MutableStateFlow(false)

    /** True during a pull-to-refresh re-fetch (Round 9) -- drives [ChannelScreen]'s spinner. */
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            when (val result = contentSource.fetchChannel(channelId)) {
                is AppResult.Success -> {
                    _channel.value = result.value.channel
                    // v1.11.9: chronological, newest first. The extractor returns a channel's
                    // uploads tab in whatever order the page happened to carry -- which is usually
                    // but NOT reliably newest-first (pinned uploads, shorts/live shelves and
                    // "popular" sort orders all disturb it), and the screen was rendering that
                    // verbatim. Sorting here rather than in the extractor keeps the fix local to
                    // the screen that has the requirement.
                    //
                    // Applies identically whether or not the channel is subscribed, and does NOT
                    // filter by any window or cap: a channel page is the whole channel, unlike the
                    // subscriptions feed. Unknown upload dates sort last rather than being dropped.
                    _videos.value = result.value.videos.sortedByUploadDateDescNullsLast()
                    _errorMessage.value = null
                }
                is AppResult.Failure -> {
                    _errorMessage.value = result.error.message
                }
            }
            _isRefreshing.value = false
        }
    }

    /** Pull-to-refresh: re-fetches the channel's uploads (the user's example — see the channel's new videos). */
    fun refresh() {
        _isRefreshing.value = true
        load()
    }

    /**
     * Toggles subscription state via [SubscriptionsRepository], based on [isSubscribed]'s current
     * value. Subscribing stores a [SubscribedChannel] built from the already-loaded [channel]
     * metadata (name/avatar) plus the current time -- a no-op if [channel] hasn't loaded yet (the
     * button that invokes this is only meaningfully shown once it has, since the header itself
     * needs that same metadata to render).
     */
    fun toggleSubscription() {
        viewModelScope.launch {
            if (isSubscribed.value) {
                subscriptionsRepository.unsubscribe(channelId)
            } else {
                val loadedChannel = _channel.value ?: return@launch
                subscriptionsRepository.subscribe(
                    SubscribedChannel(
                        channelId = channelId,
                        name = loadedChannel.name,
                        avatarUrl = loadedChannel.avatarUrl,
                        subscribedAtMillis = System.currentTimeMillis(),
                    ),
                )
            }
        }
    }
}

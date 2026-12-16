package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Cap on how many interest keywords drive the Music "For you" ranking (mirrors BrowseViewModel). */
private const val MAX_INTEREST_KEYWORDS = 15

/**
 * Music tab's view model: a single section fed by [ContentSource.fetchMusic] -- the music trending
 * kiosk -- then personalized (Round 9) with the same "For you" ranking Home uses. The trending
 * music is re-ranked so tracks matching the user's watch/search/subscription interests float up,
 * and already-watched videos sink; a brand-new user with no signals sees plain trending order.
 *
 * A final hidden-content filter -- by [Video.id] via [HiddenContentRepository.hiddenVideoIds] or by
 * [Video.channelId] via [HiddenContentRepository.hiddenChannelIds] -- is applied before ranking.
 */
@HiltViewModel
class MusicViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val hiddenContentRepository: HiddenContentRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val subscriptionsRepository: SubscriptionsRepository,
) : ViewModel() {

    private val _musicVideos = MutableStateFlow<List<Video>>(emptyList())
    val musicVideos: StateFlow<List<Video>> = _musicVideos.asStateFlow()

    /**
     * Set to a user-facing message when [ContentSource.fetchMusic] fails outright (no internet,
     * YouTube extraction breaking, rate-limiting, etc.), `null` otherwise.
     */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * Whether the music feed is currently being re-ranked by the user's interests (Round 9) --
     * `true` once there's any watch/search/subscription signal, which [MusicScreen] uses to relabel
     * the section "For you" instead of "Music" for a personalized feed.
     */
    private val _isPersonalized = MutableStateFlow(false)
    val isPersonalized: StateFlow<Boolean> = _isPersonalized.asStateFlow()

    /**
     * True from the moment [refresh] is called (a pull-to-refresh gesture on [MusicScreen]) until
     * the re-fetch it triggers lands. Never true for the automatic initial load, only for an
     * explicit [refresh] call -- same shape as `BrowseViewModel.isRefreshing`.
     */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /**
     * Bumped by [refresh] to force [musicResultFlow] to re-fetch. Also serves as the initial-load
     * trigger (its starting value 0), replacing the previous single-shot `flow { emit(...) }`
     * wrapper -- same shape as `BrowseViewModel.refreshSignal`.
     */
    private val refreshSignal = MutableStateFlow(0)

    init {
        val musicResultFlow = refreshSignal.map { contentSource.fetchMusic() }

        // The "For you" signals, recomputed whenever any signal source changes (a new watch, a new
        // search, a subscribe/unsubscribe). All local repos, so it re-ranks reactively without a
        // refresh. Empty for a brand-new user -> plain trending order.
        val forYouSignalsFlow = combine(
            watchHistoryRepository.history,
            searchHistoryRepository.history,
            subscriptionsRepository.subscriptions,
        ) { watchHistory, searchQueries, subscriptions ->
            ForYouSignals(
                keywords = extractInterestKeywords(
                    watchTitles = watchHistory.map { it.video.title },
                    watchChannels = watchHistory.map { it.video.channelName },
                    searchQueries = searchQueries,
                    subscribedChannelNames = subscriptions.map { it.name },
                    max = MAX_INTEREST_KEYWORDS,
                ),
                subscribedChannelIds = subscriptions.map { it.channelId }.toSet(),
                watchedVideoIds = watchHistory.map { it.video.id }.toSet(),
            )
        }

        viewModelScope.launch {
            combine(
                musicResultFlow,
                hiddenContentRepository.hiddenVideoIds,
                hiddenContentRepository.hiddenChannelIds,
                forYouSignalsFlow,
            ) { musicResult, hiddenVideoIds, hiddenChannelIds, signals ->
                fun isVisible(video: Video) =
                    video.id !in hiddenVideoIds && (video.channelId == null || video.channelId !in hiddenChannelIds)

                when (musicResult) {
                    is AppResult.Success -> {
                        val visible = musicResult.value.filter(::isVisible)
                        _musicVideos.value = rankByInterest(
                            visible,
                            signals.keywords,
                            signals.subscribedChannelIds,
                            signals.watchedVideoIds,
                        )
                        _isPersonalized.value =
                            signals.keywords.isNotEmpty() || signals.subscribedChannelIds.isNotEmpty()
                        _errorMessage.value = null
                    }
                    is AppResult.Failure -> {
                        _musicVideos.value = emptyList()
                        _isPersonalized.value = false
                        _errorMessage.value = musicResult.error.message
                    }
                }
                _isRefreshing.value = false
            }.collect {}
        }
    }

    /** Pull-to-refresh: re-fetches the feed from scratch. See [refreshSignal]'s doc. */
    fun refresh() {
        _isRefreshing.value = true
        refreshSignal.value += 1
    }
}

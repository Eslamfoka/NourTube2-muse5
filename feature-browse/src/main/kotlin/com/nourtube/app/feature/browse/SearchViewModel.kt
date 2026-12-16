package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.SearchHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/** [SearchViewModel.results]' state: nothing searched yet, in flight, a result list, or an error message. */
sealed interface SearchUiState {
    data object Idle : SearchUiState
    data object Loading : SearchUiState
    data class Success(val videos: List<Video>) : SearchUiState
    data class Error(val message: String) : SearchUiState
}

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val kidsModeSettings: com.nourtube.app.library.api.KidsModeSettings,
) : ViewModel() {

    /**
     * YouTube Kids Mode (v1.14.0): search results are restricted to approved children's channels.
     *
     * Search is the most direct way past a feed filter -- a child who can type reaches all of
     * YouTube regardless of what the Subscriptions page is showing. Filtering the RESULTS (rather
     * than removing the search box) keeps search useful inside the mode: searching for an approved
     * channel's name still finds its videos, and everything else simply is not there.
     *
     * A video with no channelId is dropped, same default-closed rule as the feed.
     */
    private suspend fun visibleResults(videos: List<Video>): List<Video> = kidsFilteredFeed(
        videos,
        kidsModeSettings.kidsModeEnabled.first(),
        allowedKidsChannelIds(kidsModeSettings.disabledChannelIds.first()),
    )

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _results = MutableStateFlow<SearchUiState>(SearchUiState.Idle)
    val results: StateFlow<SearchUiState> = _results.asStateFlow()

    private val _suggestions = MutableStateFlow<List<String>>(emptyList())
    val suggestions: StateFlow<List<String>> = _suggestions.asStateFlow()

    private val _history = MutableStateFlow<List<String>>(emptyList())

    /** Recent searches, newest first -- see [SearchHistoryRepository]. [SearchScreen] shows these as rows while [results] is [SearchUiState.Idle] and [suggestions] is empty. */
    val history: StateFlow<List<String>> = _history.asStateFlow()

    /** The in-flight [search] coroutine, if any -- cancelled when a newer search starts. */
    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            searchHistoryRepository.history.collect { _history.value = it }
        }
    }

    /**
     * The in-flight debounce-then-fetch coroutine for live suggestions, if any -- cancelled on
     * every [onQueryChange] (and on [search]/[onSuggestionClick]) so a slow, now-stale keystroke's
     * suggestions can never overwrite a newer one's, mirroring [searchJob]'s cancellation pattern.
     */
    private var suggestionsJob: Job? = null

    /**
     * Updates [query] immediately, then -- after a 300ms debounce -- fetches live
     * [ContentSource.searchSuggestions] for it. A blank query clears [suggestions] immediately and
     * skips the fetch entirely, same rationale as [search]'s blank-query short-circuit.
     *
     * Any previous suggestions fetch still pending or in flight is cancelled first, so a slower,
     * now-stale keystroke's suggestions can never overwrite a newer one's.
     */
    fun onQueryChange(newQuery: String) {
        _query.value = newQuery
        suggestionsJob?.cancel()
        val trimmedQuery = newQuery.trim()
        if (trimmedQuery.isEmpty()) {
            _suggestions.value = emptyList()
            return
        }
        suggestionsJob = viewModelScope.launch {
            delay(SUGGESTIONS_DEBOUNCE_MILLIS)
            _suggestions.value = when (val result = contentSource.searchSuggestions(trimmedQuery)) {
                is AppResult.Success -> result.value
                // Suggestions are a nice-to-have while typing, not worth interrupting the user
                // with an error state -- degrade silently to "no suggestions" instead.
                is AppResult.Failure -> emptyList()
            }
        }
    }

    /**
     * Runs [ContentSource.search] for the current [query], trimmed. A blank query resets state to
     * [SearchUiState.Idle] without calling the source -- there's nothing useful to search for, and
     * this avoids firing a network request every time the field is cleared.
     *
     * Any previous search still in flight is cancelled first, so a slow earlier request can never
     * overwrite the result of a newer one (last-completed-wins race). Also cancels any pending
     * suggestions fetch and clears [suggestions] -- once a search is running, the suggestion list
     * underneath the field is no longer relevant.
     *
     * Records the trimmed query into [searchHistoryRepository] -- re-submitting a query already in
     * [history] moves it to the front rather than duplicating it (see
     * [SearchHistoryRepository.record]).
     */
    fun search() {
        suggestionsJob?.cancel()
        _suggestions.value = emptyList()
        searchJob?.cancel()
        val trimmedQuery = _query.value.trim()
        if (trimmedQuery.isEmpty()) {
            _results.value = SearchUiState.Idle
            return
        }
        _results.value = SearchUiState.Loading
        searchJob = viewModelScope.launch {
            searchHistoryRepository.record(trimmedQuery)
            _results.value = when (val result = contentSource.search(trimmedQuery)) {
                is AppResult.Success -> SearchUiState.Success(visibleResults(result.value))
                is AppResult.Failure -> SearchUiState.Error(result.error.message)
            }
        }
    }

    /** Picks a suggestion row: sets it as the query, clears the suggestion list, and runs [search]. */
    fun onSuggestionClick(suggestion: String) {
        suggestionsJob?.cancel()
        _query.value = suggestion
        _suggestions.value = emptyList()
        search()
    }

    /** Picks a recent-search row: identical to [onSuggestionClick] -- sets it as the query and runs [search]. */
    fun onHistoryClick(query: String) = onSuggestionClick(query)

    /** Clears every entry in [history] (the search screen's "Clear all" affordance). */
    fun clearHistory() {
        viewModelScope.launch {
            searchHistoryRepository.clear()
        }
    }

    private companion object {
        const val SUGGESTIONS_DEBOUNCE_MILLIS = 300L
    }
}

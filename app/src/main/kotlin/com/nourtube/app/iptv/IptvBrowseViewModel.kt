package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The Nova browse screen's whole-screen state (redesign T6). */
sealed interface BrowseUiState {
    data object Loading : BrowseUiState
    data class Error(val message: String) : BrowseUiState

    /**
     * Exactly one of [channels]/[movies]/[series] is populated, matching the ViewModel's
     * [IptvBrowseViewModel.section]; the other two stay empty.
     */
    data class Content(
        val rows: List<IptvSidebarRow>,
        val selectedRowId: String,
        val channels: List<IptvChannel> = emptyList(),
        val movies: List<IptvMovie> = emptyList(),
        val series: List<IptvSeries> = emptyList(),
    ) : BrowseUiState
}

/**
 * Backs one Nova-style browse screen (Live, Movies, or Series — the `section` nav arg picks which).
 * Loads the section's FULL catalog once via [IptvCatalogRepository], then everything — sidebar rows
 * with counts, special buckets, category switching, both search fields — is a client-side
 * projection through the pure functions in IptvBuckets.kt.
 *
 * Parental rule: is_adult movies are hidden whenever a PIN is configured AND the app-scoped
 * session hasn't been unlocked (the PIN dialog lives on the IPTV home's top bar; unlocking there
 * reveals adult content here too via [IptvParentalSession]). A device without a PIN behaves as if
 * the feature doesn't exist.
 */
@HiltViewModel
class IptvBrowseViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
    private val favoritesStore: IptvFavoritesStore,
    private val historyStore: IptvHistoryStore,
    private val positionStore: IptvPositionStore,
    parentalStore: IptvParentalStore,
    savedStateHandle: SavedStateHandle,
    parentalSession: IptvParentalSession = IptvParentalSession(),
) : ViewModel() {

    val section: IptvSection = when (savedStateHandle.get<String>("section")) {
        "movies" -> IptvSection.Movies
        "series" -> IptvSection.Series
        else -> IptvSection.Live
    }

    /** The loaded catalog; only the field matching [section] is ever non-null. Null = still loading. */
    private data class Catalogs(
        val live: LiveCatalog? = null,
        val movies: MovieCatalog? = null,
        val series: SeriesCatalog? = null,
    )

    private val _catalogs = MutableStateFlow<Catalogs?>(null)
    private val _error = MutableStateFlow<String?>(null)
    // A divisions tile can open this screen with its portal category preselected (`rowId` nav
    // arg); the plain section entry starts on ALL as before.
    private val _selectedRowId = MutableStateFlow(
        savedStateHandle.get<String>("rowId")?.takeIf { it.isNotBlank() } ?: SPECIAL_ALL,
    )

    private val _sidebarQuery = MutableStateFlow("")
    val sidebarQuery: StateFlow<String> = _sidebarQuery.asStateFlow()

    private val _gridQuery = MutableStateFlow("")
    val gridQuery: StateFlow<String> = _gridQuery.asStateFlow()

    fun setSidebarQuery(q: String) { _sidebarQuery.value = q }
    fun setGridQuery(q: String) { _gridQuery.value = q }
    fun selectRow(rowId: String) { _selectedRowId.value = rowId }

    private var loadJob: Job? = null

    init {
        load(force = false)
    }

    /** Force-refetches this section's catalog from the portal (home-card refresh / pull gesture). */
    fun refresh() = load(force = true)

    /** Re-runs the load after an Error state (which only happens with a cold cache). */
    fun retry() = load(force = false)

    private fun load(force: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _error.value = null
            _catalogs.value = null
            runCatching {
                when (section) {
                    IptvSection.Live -> Catalogs(live = repository.liveCatalog(force))
                    IptvSection.Movies -> Catalogs(movies = repository.movieCatalog(force))
                    IptvSection.Series -> Catalogs(series = repository.seriesCatalog(force))
                }
            }.fold(
                onSuccess = { _catalogs.value = it },
                onFailure = { _error.value = "Couldn't load. Tap to retry." },
            )
        }
    }

    /** Everything persisted that shapes the buckets, combined to stay under combine's arity limit. */
    private data class Prefs(
        val favChannels: List<IptvChannel>,
        val favMovieIds: Set<String>,
        val favSeriesIds: Set<String>,
        val history: List<IptvChannel>,
        val positions: List<IptvPlaybackPosition>,
        val hideAdult: Boolean,
    )

    private val prefs = combine(
        favoritesStore.favorites,
        favoritesStore.movieIds,
        favoritesStore.seriesIds,
        historyStore.channels,
        combine(
            positionStore.positions,
            parentalStore.pin,
            parentalSession.adultUnlocked,
        ) { positions, pin, unlocked -> positions to (pin != null && !unlocked) },
    ) { favChannels, favMovieIds, favSeriesIds, history, (positions, hideAdult) ->
        Prefs(favChannels, favMovieIds, favSeriesIds, history, positions, hideAdult)
    }

    val uiState: StateFlow<BrowseUiState> = combine(
        _catalogs, _error, _selectedRowId, prefs,
        combine(_sidebarQuery, _gridQuery) { s, g -> s to g },
    ) { catalogs, error, selectedRowId, p, (sidebarQ, gridQ) ->
        when {
            error != null -> BrowseUiState.Error(error)
            catalogs == null -> BrowseUiState.Loading
            else -> buildContent(catalogs, selectedRowId, p, sidebarQ, gridQ)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, BrowseUiState.Loading)

    private fun buildContent(
        catalogs: Catalogs,
        selectedRowId: String,
        p: Prefs,
        sidebarQuery: String,
        gridQuery: String,
    ): BrowseUiState.Content {
        val continueMovieIds = p.positions.filter { it.kind == "movie" }.map { it.contentId }
        val continueSeriesIds = p.positions.filter { it.kind == "series" }
            .map { it.seriesId }.filter { it.isNotBlank() }.distinct()

        val rows = when (section) {
            IptvSection.Live -> liveSidebarRows(catalogs.live!!, p.favChannels, p.history)
            IptvSection.Movies ->
                movieSidebarRows(catalogs.movies!!, p.favMovieIds, continueMovieIds, hideAdult = p.hideAdult)
            IptvSection.Series -> seriesSidebarRows(catalogs.series!!, p.favSeriesIds, continueSeriesIds)
        }
        // The sidebar search filters portal categories only; the special buckets always stay.
        val filteredRows = rows.filter { it.id.startsWith("__") } +
            filterByQuery(rows.filterNot { it.id.startsWith("__") }, sidebarQuery) { it.name }

        return when (section) {
            IptvSection.Live -> BrowseUiState.Content(
                rows = filteredRows,
                selectedRowId = selectedRowId,
                channels = filterByQuery(
                    channelsForRow(selectedRowId, catalogs.live!!, p.favChannels, p.history),
                    gridQuery,
                ) { it.name },
            )
            IptvSection.Movies -> BrowseUiState.Content(
                rows = filteredRows,
                selectedRowId = selectedRowId,
                movies = filterByQuery(
                    moviesForRow(selectedRowId, catalogs.movies!!, p.favMovieIds, continueMovieIds, p.hideAdult),
                    gridQuery,
                ) { it.name },
            )
            IptvSection.Series -> BrowseUiState.Content(
                rows = filteredRows,
                selectedRowId = selectedRowId,
                series = filterByQuery(
                    seriesForRow(selectedRowId, catalogs.series!!, p.favSeriesIds, continueSeriesIds),
                    gridQuery,
                ) { it.name },
            )
        }
    }

    /** Saved positions for this section, for CONTINUE WATCHING taps to resume with full context. */
    val positions: StateFlow<List<IptvPlaybackPosition>> = positionStore.positions
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun toggleChannelFavorite(channel: IptvChannel) {
        viewModelScope.launch { favoritesStore.toggle(channel) }
    }

    fun toggleMovieFavorite(id: String) {
        viewModelScope.launch { favoritesStore.toggleMovie(id) }
    }

    fun toggleSeriesFavorite(id: String) {
        viewModelScope.launch { favoritesStore.toggleSeries(id) }
    }

    /** Records a played live channel into CHANNELS HISTORY (called on channel tap). */
    fun recordChannelPlayed(channel: IptvChannel) {
        viewModelScope.launch { historyStore.record(channel) }
    }

    val favoriteChannelIds: StateFlow<Set<String>> = favoritesStore.favorites
        .map { list -> list.map { it.streamId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val favoriteMovieIds: StateFlow<Set<String>> = favoritesStore.movieIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    val favoriteSeriesIds: StateFlow<Set<String>> = favoritesStore.seriesIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())
}

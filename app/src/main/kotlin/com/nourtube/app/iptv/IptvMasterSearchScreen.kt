package com.nourtube.app.iptv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** Grouped results of one Master Search query (redesign T13). */
data class MasterSearchResults(
    val channels: List<IptvChannel> = emptyList(),
    val movies: List<IptvMovie> = emptyList(),
    val series: List<IptvSeries> = emptyList(),
) {
    val isEmpty: Boolean get() = channels.isEmpty() && movies.isEmpty() && series.isEmpty()
}

/** Each section's result list is capped so one broad query doesn't render thousands of rows. */
private const val RESULTS_PER_SECTION = 20

/**
 * Backs Master Search (redesign T13): one query across all three cached catalogs. Sections are
 * fetched lazily on the first non-blank query and independently — one section's portal failure
 * must not blank the others. Adult movies are hidden when a parental PIN is configured and the
 * app-scoped session isn't unlocked (same rule as the browse screen, via [IptvParentalSession]).
 */
@OptIn(FlowPreview::class)
@HiltViewModel
class IptvMasterSearchViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
    parentalStore: IptvParentalStore,
    parentalSession: IptvParentalSession = IptvParentalSession(),
) : ViewModel() {

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val catalogs = MutableStateFlow<Triple<LiveCatalog?, MovieCatalog?, SeriesCatalog?>?>(null)

    fun setQuery(q: String) {
        _query.value = q
        if (q.isNotBlank() && catalogs.value == null && !_isLoading.value) loadCatalogs()
    }

    private fun loadCatalogs() {
        viewModelScope.launch {
            _isLoading.value = true
            // Each section fetched independently: a failure yields null (that section just has no
            // results) rather than killing the whole search.
            val live = runCatching { repository.liveCatalog() }.getOrNull()
            val movies = runCatching { repository.movieCatalog() }.getOrNull()
            val series = runCatching { repository.seriesCatalog() }.getOrNull()
            // A total failure (e.g. a network blip on the very first search) must stay retryable:
            // leave the cache null so the next keystroke re-fetches, instead of latching a
            // permanently-empty search for the whole session (review finding).
            catalogs.value = if (live == null && movies == null && series == null) {
                null
            } else {
                Triple(live, movies, series)
            }
            _isLoading.value = false
        }
    }

    private val hideAdult: StateFlow<Boolean> = combine(
        parentalStore.pin,
        parentalSession.adultUnlocked,
    ) { pin, unlocked -> pin != null && !unlocked }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val results: StateFlow<MasterSearchResults> = combine(
        _query.debounce(300),
        catalogs,
        hideAdult,
    ) { query, cats, hideAdult ->
        if (query.isBlank() || cats == null) return@combine MasterSearchResults()
        val (live, movies, series) = cats
        val visibleMovies = movies?.movies.orEmpty().let { if (hideAdult) it.filterNot { m -> m.isAdult } else it }
        MasterSearchResults(
            channels = filterByQuery(live?.channels.orEmpty(), query) { it.name }.take(RESULTS_PER_SECTION),
            movies = filterByQuery(visibleMovies, query) { it.name }.take(RESULTS_PER_SECTION),
            series = filterByQuery(series?.series.orEmpty(), query) { it.name }.take(RESULTS_PER_SECTION),
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, MasterSearchResults())
}

/** Master Search screen: header + query box, grouped Live/Movies/Series results. */
@Composable
fun IptvMasterSearchScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onOpenMovie: (movie: IptvMovie) -> Unit,
    onOpenSeries: (series: IptvSeries) -> Unit,
) {
    val vm: IptvMasterSearchViewModel = hiltViewModel()
    val query by vm.query.collectAsStateWithLifecycle()
    val results by vm.results.collectAsStateWithLifecycle()
    val isLoading by vm.isLoading.collectAsStateWithLifecycle()

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        stringResource(R.string.action_back),
                        tint = IptvPalette.TextPrimary,
                    )
                }
                NourTubeLogo()
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.iptv_master_search),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = vm::setQuery,
                placeholder = {
                    Text(stringResource(R.string.iptv_search_placeholder), color = IptvPalette.TextSecondary)
                },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = IptvPalette.TextSecondary) },
                // Speak a channel, film or series name -- quicker than typing on a TV-sized list.
                trailingIcon = {
                    com.nourtube.app.core.ui.voice.VoiceSearchButton(
                        uiLanguage = java.util.Locale.getDefault().language,
                        onResult = { spoken -> vm.setQuery(spoken) },
                        tint = IptvPalette.TextSecondary,
                    )
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = IptvPalette.TextPrimary,
                    unfocusedTextColor = IptvPalette.TextPrimary,
                    cursorColor = IptvPalette.AccentRed,
                    focusedBorderColor = IptvPalette.AccentRed,
                    unfocusedBorderColor = IptvPalette.CardWhite,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )

            when {
                isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                query.isNotBlank() && results.isEmpty -> Box(
                    Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.iptv_no_results), color = IptvPalette.TextSecondary)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    if (results.channels.isNotEmpty()) {
                        item { SearchSectionHeader(stringResource(R.string.iptv_section_live_channels)) }
                        items(results.channels, key = { "ch-${it.streamId}" }) { channel ->
                            SearchResultRow(
                                imageUrl = channel.iconUrl,
                                name = channel.name,
                                onClick = { onPlayChannel(channel.streamId, channel.name) },
                            )
                        }
                    }
                    if (results.movies.isNotEmpty()) {
                        item { SearchSectionHeader(stringResource(R.string.iptv_search_movies)) }
                        items(results.movies, key = { "mv-${it.streamId}" }) { movie ->
                            SearchResultRow(
                                imageUrl = movie.iconUrl,
                                name = movie.name,
                                onClick = { onOpenMovie(movie) },
                            )
                        }
                    }
                    if (results.series.isNotEmpty()) {
                        item { SearchSectionHeader(stringResource(R.string.iptv_search_series)) }
                        items(results.series, key = { "sr-${it.seriesId}" }) { series ->
                            SearchResultRow(
                                imageUrl = series.coverUrl,
                                name = series.name,
                                onClick = { onOpenSeries(series) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSectionHeader(label: String) {
    Text(
        text = label,
        color = IptvPalette.AccentRed,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun SearchResultRow(imageUrl: String?, name: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(IptvPalette.CardWhite),
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = name,
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

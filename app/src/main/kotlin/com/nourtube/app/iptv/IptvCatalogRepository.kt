package com.nourtube.app.iptv

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The three IPTV content sections the Nova-style UI is built around. */
enum class IptvSection { Live, Movies, Series }

/** One section's fully-loaded catalog: every item + every category, fetched in one pass. */
data class LiveCatalog(val categories: List<IptvCategory>, val channels: List<IptvChannel>)
data class MovieCatalog(val categories: List<IptvCategory>, val movies: List<IptvMovie>)
data class SeriesCatalog(val categories: List<IptvCategory>, val series: List<IptvSeries>)

/**
 * App-scoped cache of each section's FULL catalog (Nova redesign T3). The Nova browse UI needs
 * every category's item count up front and instant category switching, so instead of the old
 * fetch-per-category flow, each section is fetched once in full (categoryId = null → ALL, which
 * Xtream supports) and filtered client-side. Real-portal sizes (1.6k live / 19k movies / 7.3k
 * series) parse and hold in memory fine — they're small flat data classes.
 *
 * Not persisted: cache and [lastUpdated] reset on process death, so "Last updated" on the home
 * screen reflects this session's loads (first open of a section shows "never" until it loads).
 */
@Singleton
class IptvCatalogRepository @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    private val credentialStore: IptvCredentialStore,
) {

    private val _lastUpdated = MutableStateFlow<Map<IptvSection, Long>>(emptyMap())

    /** Epoch millis of each section's last successful full load (absent = never this session). */
    val lastUpdated: StateFlow<Map<IptvSection, Long>> = _lastUpdated.asStateFlow()

    private var liveCache: LiveCatalog? = null
    private var movieCache: MovieCatalog? = null
    private var seriesCache: SeriesCatalog? = null

    // One mutex per section: a concurrent Movies load must not block a Live load, but two
    // concurrent Live loads must collapse into one fetch.
    private val liveMutex = Mutex()
    private val movieMutex = Mutex()
    private val seriesMutex = Mutex()

    // Every list is deduped by its id (Round 8 crash fix): real portals DO return duplicate
    // category ids and duplicate stream ids in their full listings, and Compose's lazy lists
    // hard-crash the app on a duplicate item key — the user-reported "tap a row and the app
    // closes". Dedup at the single choke point every screen reads from.
    suspend fun liveCatalog(force: Boolean = false): LiveCatalog = liveMutex.withLock {
        loadSection(IptvSection.Live, force, cached = { liveCache }, store = { liveCache = it }) { source ->
            LiveCatalog(
                source.liveCategories().distinctBy { it.id },
                source.liveStreams(null).distinctBy { it.streamId },
            )
        }
    }

    suspend fun movieCatalog(force: Boolean = false): MovieCatalog = movieMutex.withLock {
        loadSection(IptvSection.Movies, force, cached = { movieCache }, store = { movieCache = it }) { source ->
            MovieCatalog(
                source.vodCategories().distinctBy { it.id },
                source.vodStreams(null).distinctBy { it.streamId },
            )
        }
    }

    suspend fun seriesCatalog(force: Boolean = false): SeriesCatalog = seriesMutex.withLock {
        loadSection(IptvSection.Series, force, cached = { seriesCache }, store = { seriesCache = it }) { source ->
            SeriesCatalog(
                source.seriesCategories().distinctBy { it.id },
                source.seriesList(null).distinctBy { it.seriesId },
            )
        }
    }

    /** Drops every cache + lastUpdated (logout). */
    fun invalidateAll() {
        liveCache = null
        movieCache = null
        seriesCache = null
        _lastUpdated.value = emptyMap()
    }

    /**
     * Cache-or-fetch with the repository's failure policy: a refresh failure with a warm cache
     * returns the stale cache (the user keeps browsing what they had); a failure with a cold cache
     * rethrows (the caller shows its Error state).
     */
    private suspend fun <T : Any> loadSection(
        section: IptvSection,
        force: Boolean,
        cached: () -> T?,
        store: (T) -> Unit,
        fetch: suspend (IptvSource) -> T,
    ): T {
        if (!force) cached()?.let { return it }
        val creds = credentialStore.credentials.first() ?: throw IOException("not logged in")
        val result = runCatching { fetch(sourceFactory.create(creds)) }
        result.fold(
            onSuccess = { catalog ->
                store(catalog)
                _lastUpdated.value = _lastUpdated.value + (section to System.currentTimeMillis())
                return catalog
            },
            onFailure = { error ->
                cached()?.let { return it }
                throw error
            },
        )
    }
}

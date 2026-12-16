package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.downloads.DownloadStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** The seasons/episodes detail state for one series. */
sealed interface SeriesDetailState {
    data object Loading : SeriesDetailState
    data class Content(val info: IptvSeriesInfo) : SeriesDetailState
    data class Error(val message: String) : SeriesDetailState
}

/**
 * Backs the series detail screen (Phase 2): loads one series' seasons/episodes ([get_series_info])
 * from the persisted credentials + the `seriesId` nav arg, and tracks the selected season. Episode
 * playback is handled by navigating to the shared libVLC player route (kind = "series"); this
 * ViewModel only supplies the season/episode listing, mirroring [IptvPlayerViewModel]'s
 * credentials-derived shape.
 */
@HiltViewModel
class IptvSeriesDetailViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
    private val favoritesStore: IptvFavoritesStore = InMemoryIptvFavoritesStore(),
    positionStore: IptvPositionStore = InMemoryIptvPositionStore(),
) : ViewModel() {

    val seriesId: String = checkNotNull(savedStateHandle["seriesId"]) { "seriesId nav arg missing" }

    /**
     * Watched-progress fraction (0..1) per episode id (Round 11), from [IptvPositionStore]. Drives
     * the yellow progress bar on each episode thumbnail + resume. Keyed by episode id (the store's
     * contentId for kind "series").
     */
    val episodeProgress: StateFlow<Map<String, Float>> = positionStore.positions
        .map { list ->
            list.filter { it.kind == "series" && it.durationMs > 0 }
                .associate { it.contentId to (it.positionMs.toFloat() / it.durationMs.toFloat()).coerceIn(0f, 1f) }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /**
     * Full saved positions for THIS series' episodes (Round 29): drives the pinned last-watched
     * episode card — the one with the newest [IptvPlaybackPosition.updatedAt].
     */
    val episodePositions: StateFlow<Map<String, IptvPlaybackPosition>> = positionStore.positions
        .map { list -> list.filter { it.kind == "series" && it.seriesId == seriesId }.associateBy { it.contentId } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Episode ids watched to the end (see IptvPositionStore.finishedKeys) — the watched marks. */
    val finishedEpisodeIds: StateFlow<Set<String>> = positionStore.finishedKeys
        .map { keys -> keys.filter { it.startsWith("series:") }.map { k -> k.removePrefix("series:") }.toSet() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // Read raw -- Navigation already URI-decodes route args (see IptvPlayerViewModel/ChannelViewModel).
    val seriesName: String = savedStateHandle["name"] ?: ""

    /** Poster for the Nova hero (optional `cover` query arg; "" when the caller had none). */
    val coverUrl: String = savedStateHandle["cover"] ?: ""

    /** Heart state on the detail hero (redesign T9). */
    val isFavorite: StateFlow<Boolean> = favoritesStore.seriesIds
        .map { seriesId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun toggleFavorite() {
        viewModelScope.launch { favoritesStore.toggleSeries(seriesId) }
    }

    private val _detailState = MutableStateFlow<SeriesDetailState>(SeriesDetailState.Loading)
    val detailState: StateFlow<SeriesDetailState> = _detailState.asStateFlow()

    private val _selectedSeasonNumber = MutableStateFlow<String?>(null)
    val selectedSeasonNumber: StateFlow<String?> = _selectedSeasonNumber.asStateFlow()

    // Drives the credentials flow the same way the other IPTV ViewModels do; the collector below is
    // the subscriber that starts it. Loads the series info once credentials are available.
    private val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            credentials.collect { creds ->
                if (creds != null && _detailState.value !is SeriesDetailState.Content) load(creds)
            }
        }
    }

    fun selectSeason(seasonNumber: String) {
        _selectedSeasonNumber.value = seasonNumber
    }

    /** Keyed by [IptvEpisode.id], so each episode's own download job status is tracked independently. */
    private val _episodeDownloadStatusByEpisodeId = MutableStateFlow<Map<String, DownloadStatus>>(emptyMap())
    val episodeDownloadStatusByEpisodeId: StateFlow<Map<String, DownloadStatus>> =
        _episodeDownloadStatusByEpisodeId.asStateFlow()

    /** Episodes whose download the user paused (Round 32); drives Resume vs Pause on the row. */
    private val _pausedEpisodeIds = MutableStateFlow<Set<String>>(emptySet())
    val pausedEpisodeIds: StateFlow<Set<String>> = _pausedEpisodeIds.asStateFlow()

    private val jobKeyByEpisodeId = HashMap<String, String>()
    private val workIdByEpisodeId = HashMap<String, java.util.UUID>()
    private val watchers = HashMap<String, kotlinx.coroutines.Job>()

    private fun downloadTitleFor(episode: IptvEpisode): String =
        listOf(seriesName, episode.title).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * Follows a Download Manager job for [episode]: status + paused flag live, and the row goes back
     * to "Download" when the job disappears (cancelled / removed in the manager).
     */
    private fun watchJob(episode: IptvEpisode, key: String) {
        jobKeyByEpisodeId[episode.id] = key
        watchers.remove(episode.id)?.cancel()
        watchers[episode.id] = viewModelScope.launch {
            downloadManager.observeJob(key).collect { state ->
                if (state == null) {
                    _episodeDownloadStatusByEpisodeId.value = _episodeDownloadStatusByEpisodeId.value - episode.id
                    _pausedEpisodeIds.value = _pausedEpisodeIds.value - episode.id
                    jobKeyByEpisodeId.remove(episode.id)
                } else {
                    _episodeDownloadStatusByEpisodeId.value = _episodeDownloadStatusByEpisodeId.value + (episode.id to state.status)
                    _pausedEpisodeIds.value = if (state.paused) _pausedEpisodeIds.value + episode.id else _pausedEpisodeIds.value - episode.id
                }
            }
        }
    }

    /** Re-attaches rows to downloads that were started earlier (leaving and re-opening the page). */
    private fun restoreDownloads(info: IptvSeriesInfo) {
        info.episodesBySeason.values.flatten().forEach { ep ->
            downloadManager.jobKeyForTitle(downloadTitleFor(ep))?.let { watchJob(ep, it) }
        }
    }

    fun pauseDownload(episode: IptvEpisode) { jobKeyByEpisodeId[episode.id]?.let(downloadManager::pauseJob) }
    fun resumeDownload(episode: IptvEpisode) { jobKeyByEpisodeId[episode.id]?.let(downloadManager::resumeJob) }

    /** Stops the download and deletes its partial file; the row returns to "Download". */
    fun cancelDownload(episode: IptvEpisode) {
        val key = jobKeyByEpisodeId[episode.id]
        if (key != null) {
            downloadManager.cancelJob(key)
        } else {
            workIdByEpisodeId[episode.id]?.let(downloadManager::cancelWork)
            watchers.remove(episode.id)?.cancel()
            _episodeDownloadStatusByEpisodeId.value = _episodeDownloadStatusByEpisodeId.value - episode.id
        }
    }

    /**
     * Downloads [episode] via [IptvDownloadWorker] (fetches its HLS stream, concatenates segments,
     * saves into Movies/NourTubeDownloads). Mirrors [IptvViewModel.downloadMovie]'s exact shape.
     */
    fun downloadEpisode(episode: IptvEpisode, startMs: Long = 0, endMs: Long = 0) {
        val creds = credentials.value ?: return
        // A retry after a failure replaces the old job instead of leaving a dead one in the manager.
        jobKeyByEpisodeId[episode.id]?.let(downloadManager::cancelJob)
        val url = sourceFactory.create(creds).episodeUrl(episode)
        _episodeDownloadStatusByEpisodeId.value = _episodeDownloadStatusByEpisodeId.value + (episode.id to DownloadStatus.Queued)
        // "SeriesName EpisodeTitle" so the saved filename identifies the show, not just "E1";
        // a range download (redesign T12) also carries its window in the name.
        val downloadTitle = listOf(seriesName, episode.title).filter { it.isNotBlank() }.joinToString(" ") +
            if (startMs > 0 || endMs > 0) partSuffix(startMs, endMs) else ""
        val workId = downloadManager.enqueueDownload(url, downloadTitle, startMs, endMs)
        workIdByEpisodeId[episode.id] = workId
        val jobKey = downloadManager.jobKeyForWork(workId)
        if (jobKey != null) {
            // A whole-episode download is a Download Manager job: pausable, resumable, cancellable.
            watchJob(episode, jobKey)
            return
        }
        watchers.remove(episode.id)?.cancel()
        watchers[episode.id] = viewModelScope.launch {
            downloadManager.observeDownload(workId).collect { status ->
                _episodeDownloadStatusByEpisodeId.value = _episodeDownloadStatusByEpisodeId.value + (episode.id to status)
            }
        }
    }

    private fun load(creds: IptvCredentials) {
        viewModelScope.launch {
            _detailState.value = runCatching { sourceFactory.create(creds).seriesInfo(seriesId) }.fold(
                onSuccess = { info ->
                    if (info.seasons.isEmpty()) {
                        SeriesDetailState.Error("Couldn't load episodes.")
                    } else {
                        _selectedSeasonNumber.value = info.seasons.first().seasonNumber
                        restoreDownloads(info)
                        SeriesDetailState.Content(info)
                    }
                },
                onFailure = { SeriesDetailState.Error("Couldn't load episodes.") },
            )
        }
    }
}

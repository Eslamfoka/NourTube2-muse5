package com.nourtube.app.iptv

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.feature.downloads.DownloadStatus
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * Backs the Nova movie detail page (redesign T9): loads `get_vod_info` metadata once credentials
 * are available, and owns the heart toggle + the (interim, T12 replaces with the part-download
 * sheet) full-download action. Args come from the iptvMovie route: streamId/ext/name(+poster).
 */
@HiltViewModel
class IptvMovieDetailViewModel @Inject constructor(
    private val sourceFactory: IptvSourceFactory,
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
    private val favoritesStore: IptvFavoritesStore = InMemoryIptvFavoritesStore(),
) : ViewModel() {

    val streamId: String = checkNotNull(savedStateHandle["streamId"]) { "streamId nav arg missing" }
    val ext: String = savedStateHandle["ext"] ?: "mp4"

    // Read raw -- Navigation already URI-decodes route args (see IptvPlayerViewModel).
    val name: String = savedStateHandle["name"] ?: ""
    val posterUrl: String = savedStateHandle["poster"] ?: ""

    private val credentials: StateFlow<IptvCredentials?> =
        credentialStore.credentials.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _details = MutableStateFlow<IptvContentDetails?>(null)
    val details: StateFlow<IptvContentDetails?> = _details.asStateFlow()

    val isFavorite: StateFlow<Boolean> = favoritesStore.movieIds
        .map { streamId in it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** This movie's stream URL (needs the login), so the page can find its download job. */
    val movieUrl: StateFlow<String?> = credentials
        .map { creds -> creds?.let { sourceFactory.create(it).movieUrl(IptvMovie(streamId, name, null, null, ext)) } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _downloadStatus = MutableStateFlow<DownloadStatus?>(null)
    val downloadStatus: StateFlow<DownloadStatus?> = _downloadStatus.asStateFlow()

    init {
        viewModelScope.launch {
            val creds = credentials.first { it != null } ?: return@launch
            _details.value = runCatching { sourceFactory.create(creds).vodInfo(streamId) }.getOrNull()
        }
    }

    fun toggleFavorite() {
        viewModelScope.launch { favoritesStore.toggleMovie(streamId) }
    }

    /** Download via the shared IPTV HLS pipeline; a non-zero range (T12) captures only that window. */
    fun downloadMovie(startMs: Long = 0, endMs: Long = 0) {
        val creds = credentials.value ?: return
        val movie = IptvMovie(streamId, name, null, null, ext)
        val url = sourceFactory.create(creds).movieUrl(movie)
        _downloadStatus.value = DownloadStatus.Queued
        val downloadTitle = name + if (startMs > 0 || endMs > 0) partSuffix(startMs, endMs) else ""
        val workId = downloadManager.enqueueDownload(url, downloadTitle, startMs, endMs)
        viewModelScope.launch {
            downloadManager.observeDownload(workId).collect { _downloadStatus.value = it }
        }
    }
}

/** Nova movie detail (redesign T9): the series hero layout minus seasons/episodes, plus Play + Download. */
@Composable
fun IptvMovieDetailScreen(
    onBack: () -> Unit,
    onPlayMovie: (streamId: String, ext: String, title: String) -> Unit,
    onOpenDownloadManager: () -> Unit = {},
) {
    val vm: IptvMovieDetailViewModel = hiltViewModel()
    val details by vm.details.collectAsStateWithLifecycle()
    val isFavorite by vm.isFavorite.collectAsStateWithLifecycle()
    val movieUrl by vm.movieUrl.collectAsStateWithLifecycle()
    var showDownloadSheet by remember { mutableStateOf(false) }

    IptvGradientBackground {
        // Landscape: even with the compact poster the stacked layout clips the action row (only a
        // red sliver of Play visible, Download below the fold - emulator, Dec 4 2026). Put the
        // actions BESIDE the hero there so nothing needs a scroll; portrait keeps the stack.
        val landscape =
            LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            IptvDetailHeader(title = vm.name, onBack = onBack)

            val actions: @Composable () -> Unit = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    IptvPrimaryButton(
                        text = stringResource(R.string.iptv_detail_play),
                        onClick = { onPlayMovie(vm.streamId, vm.ext, vm.name) },
                    )
                    val queueContext = androidx.compose.ui.platform.LocalContext.current
                    val queueStore = remember { IptvQueueStore(queueContext) }
                    var queued by remember { mutableStateOf(queueStore.contains("movie", vm.streamId)) }
                    androidx.compose.material3.TextButton(
                        onClick = {
                            queueStore.add(IptvQueueItem("movie", vm.streamId, vm.ext, vm.name))
                            queued = true
                        },
                        enabled = !queued,
                    ) { Text(stringResource(if (queued) R.string.iptv_in_queue else R.string.iptv_add_to_queue)) }
                }
                // The download, as a Download Manager row (percent, Pause/Resume/Cancel, Open), found by
                // this movie's stream URL so it is right every time the page opens. The Download button
                // shows while there is none.
                movieUrl?.let { url ->
                    com.nourtube.app.feature.downloads.DownloadControlCard(
                        sourceUrl = url,
                        onOpenManager = onOpenDownloadManager,
                        modifier = Modifier.padding(horizontal = 16.dp),
                        whenNone = {
                            Row(Modifier.padding(horizontal = 16.dp)) {
                                IptvPrimaryButton(
                                    text = stringResource(R.string.iptv_detail_download),
                                    onClick = { showDownloadSheet = true },
                                )
                            }
                        },
                    )
                }
            }

            if (landscape) {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        IptvDetailHero(
                            posterUrl = vm.posterUrl.ifBlank { null },
                            details = details,
                            isFavorite = isFavorite,
                            onToggleFavorite = vm::toggleFavorite,
                        )
                    }
                    Column(Modifier.weight(1f)) { actions() }
                }
            } else {
                IptvDetailHero(
                    posterUrl = vm.posterUrl.ifBlank { null },
                    details = details,
                    isFavorite = isFavorite,
                    onToggleFavorite = vm::toggleFavorite,
                )
                actions()
            }
        }
    }

    if (showDownloadSheet) {
        IptvDownloadSheet(
            title = vm.name,
            durationMs = 0, // Unknown before playback; the player offers the full range picker.
            onDismiss = { showDownloadSheet = false },
            onDownload = { startMs, endMs -> vm.downloadMovie(startMs, endMs) },
        )
    }
}

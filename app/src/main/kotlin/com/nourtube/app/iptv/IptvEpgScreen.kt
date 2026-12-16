package com.nourtube.app.iptv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** Per-channel EPG entry state for the Live-with-EPG list (redesign T14). */
sealed interface EpgEntryState {
    data object NotLoaded : EpgEntryState
    data object Loading : EpgEntryState

    /**
     * [nowPlaying] null = the portal has no data for this channel ("No program info"). [nextUp]
     * (Round 21) is the following programme, null when nothing upcoming is known.
     */
    data class Loaded(val nowPlaying: IptvEpgProgram?, val nextUp: IptvEpgProgram? = null) : EpgEntryState
}

/**
 * Backs the Live-with-EPG list (redesign T14). The N+1 problem — one `get_short_epg` call per
 * channel across potentially thousands — is contained three ways: EPG loads ONLY for rows the UI
 * reports visible ([requestEpg] from each row's LaunchedEffect), at most [MAX_CONCURRENT_EPG]
 * fetches run at once (portal-friendly), and every result (including failure → Loaded(null)) is
 * session-cached so scrolling back never refetches.
 */
@HiltViewModel
class IptvEpgViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
    private val credentialStore: IptvCredentialStore,
    private val sourceFactory: IptvSourceFactory,
) : ViewModel() {

    private val _channels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val channels: StateFlow<List<IptvChannel>> = _channels.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private val _epgByStreamId = MutableStateFlow<Map<String, EpgEntryState>>(emptyMap())
    val epgByStreamId: StateFlow<Map<String, EpgEntryState>> = _epgByStreamId.asStateFlow()

    private val fetchGate = Semaphore(MAX_CONCURRENT_EPG)

    init {
        viewModelScope.launch {
            _channels.value = runCatching { repository.liveCatalog().channels }.getOrDefault(emptyList())
            _isLoading.value = false
        }
    }

    /** Pull-to-refresh: force-reloads the live channel list and clears cached EPG entries. */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            _channels.value = runCatching { repository.liveCatalog(force = true).channels }.getOrDefault(_channels.value)
            _epgByStreamId.value = emptyMap()
            _isRefreshing.value = false
        }
    }

    /** Called by each visible row. Dedupes (a channel already loading/loaded is never refetched). */
    fun requestEpg(streamId: String) {
        val current = _epgByStreamId.value[streamId]
        if (current != null && current != EpgEntryState.NotLoaded) return
        _epgByStreamId.value = _epgByStreamId.value + (streamId to EpgEntryState.Loading)
        viewModelScope.launch {
            val loaded = fetchGate.withPermit {
                val creds = credentialStore.credentials.first()
                    ?: return@withPermit EpgEntryState.Loaded(null)
                val programs = runCatching { sourceFactory.create(creds).shortEpg(streamId) }
                    .getOrDefault(emptyList())
                val nowSec = System.currentTimeMillis() / 1000
                EpgEntryState.Loaded(pickNowPlaying(programs, nowSec), pickNextUp(programs, nowSec))
            }
            _epgByStreamId.value = _epgByStreamId.value + (streamId to loaded)
        }
    }

    private companion object {
        const val MAX_CONCURRENT_EPG = 4
    }
}

/** Live channel list with each channel's current programme underneath (redesign T14). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvEpgScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
) {
    val vm: IptvEpgViewModel = hiltViewModel()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val isLoading by vm.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val epgByStreamId by vm.epgByStreamId.collectAsStateWithLifecycle()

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
                    stringResource(R.string.iptv_epg_title),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }

            when {
                isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = IptvPalette.AccentRed)
                }
                channels.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.iptv_epg_no_channels), color = IptvPalette.TextSecondary)
                }
                else -> PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        items(channels, key = { it.streamId }) { channel ->
                            // Lazy EPG: only rows that actually compose (i.e. become visible) request.
                            LaunchedEffect(channel.streamId) { vm.requestEpg(channel.streamId) }
                            EpgChannelRow(
                                channel = channel,
                                entry = epgByStreamId[channel.streamId] ?: EpgEntryState.NotLoaded,
                                onClick = { onPlayChannel(channel.streamId, channel.name) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpgChannelRow(
    channel: IptvChannel,
    entry: EpgEntryState,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(IptvPalette.CardWhite),
        ) {
            AsyncImage(
                model = channel.iconUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            when (entry) {
                EpgEntryState.NotLoaded, EpgEntryState.Loading ->
                    Text(
                        stringResource(R.string.iptv_epg_loading),
                        color = IptvPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                    )
                is EpgEntryState.Loaded -> {
                    // Round 21 Now/Next: current programme in accent, the following one dimmer below.
                    val now = entry.nowPlaying
                    if (now == null) {
                        Text(
                            stringResource(R.string.iptv_epg_no_info),
                            color = IptvPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    } else {
                        EpgProgramLine(stringResource(R.string.iptv_epg_now), now, IptvPalette.AccentRed)
                        entry.nextUp?.let { EpgProgramLine(stringResource(R.string.iptv_epg_next), it, IptvPalette.TextSecondary) }
                    }
                }
            }
        }
    }
}

/** One "NOW/NEXT · HH:mm–HH:mm  Title" line in the EPG row (Round 21). */
@Composable
private fun EpgProgramLine(tag: String, program: IptvEpgProgram, tagColor: androidx.compose.ui.graphics.Color) {
    val window = formatEpgWindow(program.startUnixSeconds, program.endUnixSeconds)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = tag,
            color = tagColor,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = if (window.isEmpty()) program.title else "$window  ${program.title}",
            color = IptvPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun formatEpgWindow(startUnixSeconds: Long?, endUnixSeconds: Long?): String {
    if (startUnixSeconds == null || endUnixSeconds == null) return ""
    val formatter = DateTimeFormatter.ofPattern("HH:mm")
    fun fmt(s: Long) = Instant.ofEpochSecond(s).atZone(ZoneId.systemDefault()).format(formatter)
    return "${fmt(startUnixSeconds)} – ${fmt(endUnixSeconds)}"
}

package com.nourtube.app.iptv

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.R
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.inject.Inject

/** Per-channel program-list state for the Guide grid. */
sealed interface GuideEpgState {
    data object NotLoaded : GuideEpgState
    data object Loading : GuideEpgState

    /** [programs] empty = the portal has no EPG for this channel ("No program info"). */
    data class Loaded(val programs: List<IptvEpgProgram>) : GuideEpgState
}

/**
 * Orders guide rows: favourite channels first, then recent history, then the rest of the live
 * catalog, deduped by streamId (guide spec: "start on favourites and recent history").
 */
fun orderGuideChannels(
    favorites: List<IptvChannel>,
    history: List<IptvChannel>,
    catalog: List<IptvChannel>,
): List<IptvChannel> {
    val seen = LinkedHashSet<String>()
    val ordered = mutableListOf<IptvChannel>()
    fun addAll(list: List<IptvChannel>) {
        for (channel in list) if (seen.add(channel.streamId)) ordered.add(channel)
    }
    addAll(favorites)
    addAll(history)
    addAll(catalog)
    return ordered
}

/** One program's pixel window inside the guide row, clamped to the visible time window. */
fun guideProgramWindow(
    program: IptvEpgProgram,
    windowStartSec: Long,
    windowEndSec: Long,
): LongRange? {
    val start = program.startUnixSeconds ?: return null
    val end = program.endUnixSeconds ?: return null
    if (end <= windowStartSec || start >= windowEndSec || end <= start) return null
    return maxOf(start, windowStartSec)..minOf(end, windowEndSec)
}

/**
 * Backs the TV Guide grid. EPG loads ONLY for rows the UI reports visible ([requestEpg] from each
 * row's LaunchedEffect), at most [MAX_CONCURRENT_EPG] fetches run at once, and every fetched list
 * is session-cached for [EPG_TTL_MS] so revisiting a channel inside the TTL never refetches.
 * The portal's whole catalog is NEVER eagerly fetched.
 */
@HiltViewModel
class IptvGuideViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
    private val credentialStore: IptvCredentialStore,
    private val sourceFactory: IptvSourceFactory,
    private val favoritesStore: IptvFavoritesStore,
    private val historyStore: IptvHistoryStore,
) : ViewModel() {

    private data class CachedEpg(val fetchedAtMs: Long, val programs: List<IptvEpgProgram>)

    private val _channels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val channels = _channels.asStateFlow()

    private val _isLoading = MutableStateFlow(true)
    val isLoading = _isLoading.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing = _isRefreshing.asStateFlow()

    private val _epgByStreamId = MutableStateFlow<Map<String, GuideEpgState>>(emptyMap())
    val epgByStreamId = _epgByStreamId.asStateFlow()

    private val epgCache = mutableMapOf<String, CachedEpg>()
    private val fetchGate = Semaphore(MAX_CONCURRENT_EPG)

    init {
        viewModelScope.launch {
            val catalog = runCatching { repository.liveCatalog().channels }.getOrDefault(emptyList())
            val favorites = runCatching { favoritesStore.favorites.first() }.getOrDefault(emptyList())
            val history = runCatching { historyStore.channels.first() }.getOrDefault(emptyList())
            _channels.value = orderGuideChannels(favorites, history, catalog)
            _isLoading.value = false
        }
    }

    /** Pull-to-refresh: force-reloads the channel list and clears cached EPG entries. */
    fun refresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            val catalog = runCatching { repository.liveCatalog(force = true).channels }
                .getOrDefault(_channels.value)
            val favorites = runCatching { favoritesStore.favorites.first() }.getOrDefault(emptyList())
            val history = runCatching { historyStore.channels.first() }.getOrDefault(emptyList())
            _channels.value = orderGuideChannels(favorites, history, catalog)
            epgCache.clear()
            _epgByStreamId.value = emptyMap()
            _isRefreshing.value = false
        }
    }

    /** Called by each visible row. Dedupes; a cached entry younger than [EPG_TTL_MS] is reused. */
    fun requestEpg(streamId: String) {
        val current = _epgByStreamId.value[streamId]
        if (current != null && current != GuideEpgState.NotLoaded) return
        val cached = epgCache[streamId]
        if (cached != null && System.currentTimeMillis() - cached.fetchedAtMs < EPG_TTL_MS) {
            _epgByStreamId.value = _epgByStreamId.value + (streamId to GuideEpgState.Loaded(cached.programs))
            return
        }
        _epgByStreamId.value = _epgByStreamId.value + (streamId to GuideEpgState.Loading)
        viewModelScope.launch {
            val loaded = fetchGate.withPermit {
                val creds = credentialStore.credentials.first()
                    ?: return@withPermit GuideEpgState.Loaded(emptyList())
                val programs = runCatching { sourceFactory.create(creds).shortEpg(streamId) }
                    .getOrDefault(emptyList())
                epgCache[streamId] = CachedEpg(System.currentTimeMillis(), programs)
                GuideEpgState.Loaded(programs)
            }
            _epgByStreamId.value = _epgByStreamId.value + (streamId to loaded)
        }
    }

    private companion object {
        const val MAX_CONCURRENT_EPG = 4
        const val EPG_TTL_MS = 3 * 60 * 60 * 1000L
    }
}

private const val GUIDE_WINDOW_HOURS = 6
private const val GUIDE_DP_PER_MINUTE = 4f
private val GUIDE_CHANNEL_CELL_WIDTH = 132.dp
private val GUIDE_ROW_HEIGHT = 64.dp

/**
 * TV program guide (daily grid): channels as rows sharing ONE horizontal scroll with the time
 * ruler, a red "now" line, the current program highlighted. Tapping a channel or its current
 * program plays it; tapping any other program opens its details; a past program on an
 * archive-capable channel offers catch-up playback through the existing route.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvGuideScreen(
    onBack: () -> Unit,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onPlayCatchup: (streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) -> Unit,
) {
    val vm: IptvGuideViewModel = hiltViewModel()
    val channels by vm.channels.collectAsStateWithLifecycle()
    val isLoading by vm.isLoading.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val epgByStreamId by vm.epgByStreamId.collectAsStateWithLifecycle()

    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            nowSec = System.currentTimeMillis() / 1000
        }
    }
    // Fixed grid window: from the top of the current hour, GUIDE_WINDOW_HOURS ahead.
    val windowStartSec = remember { System.currentTimeMillis() / 1000 / 3600 * 3600 }
    val windowEndSec = windowStartSec + GUIDE_WINDOW_HOURS * 3600L
    val sharedScroll = rememberScrollState()
    var detailsTarget by remember { mutableStateOf<Pair<IptvChannel, IptvEpgProgram>?>(null) }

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
                    stringResource(R.string.iptv_guide_title),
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
                    Text(stringResource(R.string.iptv_guide_no_channels), color = IptvPalette.TextSecondary)
                }
                else -> PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = vm::refresh) {
                    Column(Modifier.fillMaxSize()) {
                        GuideTimeRuler(windowStartSec, sharedScroll)
                        LazyColumn(Modifier.fillMaxSize()) {
                            items(channels, key = { it.streamId }) { channel ->
                                LaunchedEffect(channel.streamId) { vm.requestEpg(channel.streamId) }
                                GuideChannelRow(
                                    channel = channel,
                                    state = epgByStreamId[channel.streamId] ?: GuideEpgState.NotLoaded,
                                    windowStartSec = windowStartSec,
                                    windowEndSec = windowEndSec,
                                    nowSec = nowSec,
                                    sharedScroll = sharedScroll,
                                    onPlayChannel = onPlayChannel,
                                    onShowDetails = { program -> detailsTarget = channel to program },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    detailsTarget?.let { (channel, program) ->
        val start = program.startUnixSeconds
        val end = program.endUnixSeconds
        val isCurrent = start != null && end != null && nowSec in start..end
        val isPast = end != null && end <= nowSec
        AlertDialog(
            onDismissRequest = { detailsTarget = null },
            title = { Text(program.title.ifBlank { stringResource(R.string.iptv_epg_no_info) }) },
            text = {
                Column {
                    val window = formatEpgWindow(program.startUnixSeconds, program.endUnixSeconds)
                    if (window.isNotEmpty()) Text(window, style = MaterialTheme.typography.bodyMedium)
                    if (program.description.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(program.description, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                if (isCurrent) {
                    TextButton(onClick = {
                        detailsTarget = null
                        onPlayChannel(channel.streamId, channel.name)
                    }) { Text(stringResource(R.string.iptv_guide_play_now)) }
                } else if (isPast && channel.tvArchive && channel.tvArchiveDurationDays > 0 && start != null) {
                    val durationMinutes = (((minOf(end ?: nowSec, nowSec) - start) / 60).toInt())
                        .coerceIn(1, channel.tvArchiveDurationDays * 24 * 60)
                    TextButton(onClick = {
                        detailsTarget = null
                        onPlayCatchup(channel.streamId, start, durationMinutes, program.title)
                    }) { Text(stringResource(R.string.iptv_guide_play_catchup)) }
                }
            },
            dismissButton = {
                TextButton(onClick = { detailsTarget = null }) {
                    Text(stringResource(R.string.iptv_guide_close))
                }
            },
        )
    }
}

/** Hour labels across the top; shares its ScrollState with every channel row. */
@Composable
private fun GuideTimeRuler(windowStartSec: Long, sharedScroll: ScrollState) {
    val hourWidth = (60 * GUIDE_DP_PER_MINUTE).dp
    val formatter = remember { DateTimeFormatter.ofPattern("HH:00") }
    Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(GUIDE_CHANNEL_CELL_WIDTH))
        Box(Modifier.weight(1f).fillMaxHeight().horizontalScroll(sharedScroll)) {
            Row(Modifier.fillMaxHeight()) {
                for (hour in 0 until GUIDE_WINDOW_HOURS) {
                    val label = Instant.ofEpochSecond(windowStartSec + hour * 3600L)
                        .atZone(ZoneId.systemDefault()).format(formatter)
                    Box(Modifier.width(hourWidth).fillMaxHeight()) {
                        Text(
                            label,
                            color = IptvPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(start = 4.dp, top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** One channel row: fixed channel cell + its program cards on the shared timeline. */
@Composable
private fun GuideChannelRow(
    channel: IptvChannel,
    state: GuideEpgState,
    windowStartSec: Long,
    windowEndSec: Long,
    nowSec: Long,
    sharedScroll: ScrollState,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onShowDetails: (IptvEpgProgram) -> Unit,
) {
    val totalWidth = (GUIDE_WINDOW_HOURS * 60 * GUIDE_DP_PER_MINUTE).dp
    Row(Modifier.fillMaxWidth().height(GUIDE_ROW_HEIGHT)) {
        // Fixed channel cell: logo + name; tapping plays the channel.
        Row(
            modifier = Modifier
                .width(GUIDE_CHANNEL_CELL_WIDTH)
                .fillMaxHeight()
                .clickable { onPlayChannel(channel.streamId, channel.name) }
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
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
            Spacer(Modifier.width(8.dp))
            Text(
                text = channel.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Program timeline for this channel; scrolls with the shared ScrollState.
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .horizontalScroll(sharedScroll)
                .padding(vertical = 4.dp),
        ) {
            GuideProgramTrack(
                channel = channel,
                state = state,
                windowStartSec = windowStartSec,
                windowEndSec = windowEndSec,
                nowSec = nowSec,
                totalWidth = totalWidth,
                onPlayChannel = onPlayChannel,
                onShowDetails = onShowDetails,
            )
        }
    }
}

@Composable
private fun GuideProgramTrack(
    channel: IptvChannel,
    state: GuideEpgState,
    windowStartSec: Long,
    windowEndSec: Long,
    nowSec: Long,
    totalWidth: Dp,
    onPlayChannel: (streamId: String, title: String) -> Unit,
    onShowDetails: (IptvEpgProgram) -> Unit,
) {
    Box(Modifier.width(totalWidth).fillMaxHeight()) {
        when (state) {
            GuideEpgState.NotLoaded, GuideEpgState.Loading -> Box(
                Modifier.fillMaxSize().padding(start = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    stringResource(R.string.iptv_epg_loading),
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
            is GuideEpgState.Loaded -> {
                if (state.programs.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(start = 8.dp), contentAlignment = Alignment.CenterStart) {
                        Text(
                            stringResource(R.string.iptv_epg_no_info),
                            color = IptvPalette.TextSecondary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                } else {
                    state.programs.forEach { program ->
                        val window = guideProgramWindow(program, windowStartSec, windowEndSec) ?: return@forEach
                        val startMin = (window.first - windowStartSec) / 60f
                        val widthMin = (window.last - window.first) / 60f
                        val isNow = nowSec in window
                        GuideProgramCard(
                            program = program,
                            isNow = isNow,
                            x = (startMin * GUIDE_DP_PER_MINUTE).dp,
                            width = (widthMin * GUIDE_DP_PER_MINUTE).dp.coerceAtLeast(28.dp),
                            onClick = {
                                if (isNow) onPlayChannel(channel.streamId, channel.name) else onShowDetails(program)
                            },
                        )
                    }
                }
            }
        }
        // The red "now" line; aligns across rows because every track shares the window + scroll.
        val nowMin = (nowSec - windowStartSec) / 60f
        if (nowMin in 0f..(GUIDE_WINDOW_HOURS * 60f)) {
            Box(
                Modifier
                    .offset(x = (nowMin * GUIDE_DP_PER_MINUTE).dp)
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(IptvPalette.AccentRed),
            )
        }
    }
}

@Composable
private fun GuideProgramCard(
    program: IptvEpgProgram,
    isNow: Boolean,
    x: Dp,
    width: Dp,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .offset(x = x)
            .width(width)
            .fillMaxHeight()
            .padding(horizontal = 1.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (isNow) IptvPalette.AccentRed.copy(alpha = 0.30f) else IptvPalette.CardWhite,
            )
            .then(
                if (isNow) Modifier.border(1.dp, IptvPalette.AccentRed, RoundedCornerShape(6.dp))
                else Modifier,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        val window = formatEpgWindow(program.startUnixSeconds, program.endUnixSeconds)
        Text(
            text = window,
            color = if (isNow) IptvPalette.AccentRed else IptvPalette.TextSecondary,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Clip,
        )
        Text(
            text = program.title.ifBlank { stringResource(R.string.iptv_epg_no_info) },
            color = IptvPalette.TextPrimary,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

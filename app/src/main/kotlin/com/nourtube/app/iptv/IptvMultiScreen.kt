package com.nourtube.app.iptv

import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.util.VLCVideoLayout
import javax.inject.Inject
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * One multi-screen cell's content (Round 8: no longer live-only — a cell can play a live channel,
 * a movie, or a series episode; the URL is resolved when the item is assigned).
 */
data class MultiScreenItem(val id: String, val name: String, val url: String)

/**
 * Pure multi-screen slot state: 4 fixed slots (null = empty) and which one owns the audio.
 * Removing the focused slot moves focus to the first remaining item (or slot 0). The UI may show
 * only the first N slots (the 2/3/4 selector); hidden slots keep their assignment.
 */
data class MultiScreenSlots(
    val slots: List<MultiScreenItem?> = listOf(null, null, null, null),
    val focusedIndex: Int = 0,
) {
    fun withItem(index: Int, item: MultiScreenItem): MultiScreenSlots {
        if (index !in slots.indices) return this
        return copy(slots = slots.toMutableList().also { it[index] = item })
    }

    fun without(index: Int): MultiScreenSlots {
        if (index !in slots.indices) return this
        val newSlots = slots.toMutableList().also { it[index] = null }
        val newFocus = if (index == focusedIndex) {
            newSlots.indexOfFirst { it != null }.takeIf { it >= 0 } ?: 0
        } else {
            focusedIndex
        }
        return MultiScreenSlots(newSlots, newFocus)
    }

    fun focused(index: Int): MultiScreenSlots =
        if (index in slots.indices && slots[index] != null) copy(focusedIndex = index) else this
}

/** Which content list the multi-screen picker sheet is showing. */
enum class MultiPickerTab { Live, Movies, Series }

/** Backs the multi-screen grid: slot assignment, audio focus, and the Live/Movies/Series pickers. */
@HiltViewModel
class IptvMultiScreenViewModel @Inject constructor(
    private val repository: IptvCatalogRepository,
    credentialStore: IptvCredentialStore,
    private val sourceFactory: IptvSourceFactory,
    parentalStore: IptvParentalStore,
    parentalSession: IptvParentalSession = IptvParentalSession(),
) : ViewModel() {

    private val _slots = MutableStateFlow(MultiScreenSlots())
    val slots: StateFlow<MultiScreenSlots> = _slots.asStateFlow()

    private val _pickerChannels = MutableStateFlow<List<IptvChannel>>(emptyList())
    val pickerChannels: StateFlow<List<IptvChannel>> = _pickerChannels.asStateFlow()

    private val _pickerMoviesRaw = MutableStateFlow<List<IptvMovie>>(emptyList())
    private val _pickerSeries = MutableStateFlow<List<IptvSeries>>(emptyList())
    val pickerSeries: StateFlow<List<IptvSeries>> = _pickerSeries.asStateFlow()

    /** Movies for the picker with the same parental rule as everywhere else. */
    val pickerMovies: StateFlow<List<IptvMovie>> = combine(
        _pickerMoviesRaw,
        parentalStore.pin,
        parentalSession.adultUnlocked,
    ) { movies, pin, unlocked ->
        if (pin != null && !unlocked) movies.filterNot { it.isAdult } else movies
    }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Episodes of the series currently expanded inside the picker (null = not browsing a series). */
    private val _pickerEpisodes = MutableStateFlow<Pair<IptvSeries, List<IptvEpisode>>?>(null)
    val pickerEpisodes: StateFlow<Pair<IptvSeries, List<IptvEpisode>>?> = _pickerEpisodes.asStateFlow()

    private val credentials: StateFlow<IptvCredentials?> = credentialStore.credentials
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            _pickerChannels.value = runCatching { repository.liveCatalog().channels }.getOrDefault(emptyList())
        }
        viewModelScope.launch {
            _pickerMoviesRaw.value = runCatching { repository.movieCatalog().movies }.getOrDefault(emptyList())
        }
        viewModelScope.launch {
            _pickerSeries.value = runCatching { repository.seriesCatalog().series }.getOrDefault(emptyList())
        }
    }

    // All three assign paths ask the SOURCE for the URL (XtreamIptvSource returns exactly the
    // builder output these used before, so portal playback is unchanged): the sample catalogue's
    // credentials are synthetic, and an Xtream URL built from them reached libVLC as
    // sample://local/... — a scheme it cannot open (emulator report, Dec 4 2026).
    fun assignChannel(index: Int, channel: IptvChannel) {
        val creds = credentials.value ?: return
        assign(index, MultiScreenItem(channel.streamId, channel.name, sourceFactory.create(creds).liveStreamUrl(channel)))
    }

    fun assignMovie(index: Int, movie: IptvMovie) {
        val creds = credentials.value ?: return
        assign(
            index,
            MultiScreenItem(movie.streamId, movie.name, sourceFactory.create(creds).movieUrl(movie)),
        )
    }

    fun assignEpisode(index: Int, series: IptvSeries, episode: IptvEpisode) {
        val creds = credentials.value ?: return
        assign(
            index,
            MultiScreenItem(
                episode.id,
                "${series.name} ${episode.title}",
                sourceFactory.create(creds).episodeUrl(episode),
            ),
        )
        _pickerEpisodes.value = null
    }

    private fun assign(index: Int, item: MultiScreenItem) {
        _slots.value = _slots.value.withItem(index, item).focused(index)
    }

    fun remove(index: Int) {
        _slots.value = _slots.value.without(index)
    }

    fun focus(index: Int) {
        _slots.value = _slots.value.focused(index)
    }

    /** Loads a series' first-season episodes for the picker (browsing into a series). */
    fun openSeriesInPicker(series: IptvSeries) {
        viewModelScope.launch {
            val creds = credentials.value ?: return@launch
            val info = runCatching { sourceFactory.create(creds).seriesInfo(series.seriesId) }.getOrNull()
            val episodes = info?.episodesBySeason?.values?.flatten()?.sortedWith(
                compareBy({ it.seasonNumber.toIntOrNull() ?: 0 }, { it.episodeNum }),
            ).orEmpty()
            _pickerEpisodes.value = series to episodes
        }
    }

    fun closeSeriesInPicker() {
        _pickerEpisodes.value = null
    }
}

/**
 * Multi-Screen (Round 8): 2, 3, or 4 simultaneous players — each cell can hold a live channel, a
 * movie, or a series episode. Tap a cell = audio focus (red border, others muted); long-press =
 * remove; empty cell = "+" opens the tabbed picker. Each cell owns an independent libVLC player.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvMultiScreen(onBack: () -> Unit) {
    val vm: IptvMultiScreenViewModel = hiltViewModel()
    val slots by vm.slots.collectAsStateWithLifecycle()
    var pickerForSlot by remember { mutableStateOf<Int?>(null) }
    var cellCount by rememberSaveable { mutableStateOf(2) }

    IptvGradientBackground {
        Column(Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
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
                    stringResource(R.string.iptv_multi_title),
                    color = IptvPalette.TextPrimary,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                listOf(2, 3, 4).forEach { count ->
                    FilterChip(
                        selected = cellCount == count,
                        onClick = { cellCount = count },
                        label = { Text("$count") },
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                }
            }

            BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
                val isWide = maxWidth > maxHeight

                @Composable
                fun cell(index: Int, modifier: Modifier) {
                    MultiScreenCell(
                        item = slots.slots[index],
                        isFocused = slots.focusedIndex == index && slots.slots[index] != null,
                        onTap = {
                            if (slots.slots[index] == null) pickerForSlot = index else vm.focus(index)
                        },
                        onLongPress = { vm.remove(index) },
                        modifier = modifier,
                    )
                }

                if (isWide) {
                    Column(Modifier.fillMaxSize()) {
                        val topCount = if (cellCount >= 3) 2 else cellCount
                        Row(Modifier.weight(1f)) {
                            (0 until topCount).forEach { cell(it, Modifier.weight(1f).fillMaxSize().padding(3.dp)) }
                        }
                        if (cellCount > 2) {
                            Row(Modifier.weight(1f)) {
                                (2 until cellCount).forEach {
                                    cell(it, Modifier.weight(1f).fillMaxSize().padding(3.dp))
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize()) {
                        (0 until cellCount).forEach {
                            cell(it, Modifier.weight(1f).fillMaxWidth().padding(3.dp))
                        }
                    }
                }
            }
        }
    }

    pickerForSlot?.let { slotIndex ->
        MultiScreenPickerSheet(
            vm = vm,
            onPickChannel = { channel ->
                vm.assignChannel(slotIndex, channel)
                pickerForSlot = null
            },
            onPickMovie = { movie ->
                vm.assignMovie(slotIndex, movie)
                pickerForSlot = null
            },
            onPickEpisode = { series, episode ->
                vm.assignEpisode(slotIndex, series, episode)
                pickerForSlot = null
            },
            onDismiss = {
                vm.closeSeriesInPicker()
                pickerForSlot = null
            },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MultiScreenPickerSheet(
    vm: IptvMultiScreenViewModel,
    onPickChannel: (IptvChannel) -> Unit,
    onPickMovie: (IptvMovie) -> Unit,
    onPickEpisode: (IptvSeries, IptvEpisode) -> Unit,
    onDismiss: () -> Unit,
) {
    val channels by vm.pickerChannels.collectAsStateWithLifecycle()
    val movies by vm.pickerMovies.collectAsStateWithLifecycle()
    val series by vm.pickerSeries.collectAsStateWithLifecycle()
    val episodes by vm.pickerEpisodes.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(MultiPickerTab.Live) }
    var query by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        val browsing = episodes
        if (browsing != null) {
            // Inside a series: its episode list (tap to fill the cell).
            Text(
                text = browsing.first.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            LazyColumn {
                items(browsing.second, key = { it.id }) { episode ->
                    Text(
                        text = "S${episode.seasonNumber} E${episode.episodeNum}  ${episode.title}",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPickEpisode(browsing.first, episode) }
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                    )
                }
            }
            return@ModalBottomSheet
        }

        TabRow(selectedTabIndex = tab.ordinal) {
            MultiPickerTab.entries.forEach { entry ->
                Tab(
                    selected = tab == entry,
                    onClick = { tab = entry },
                    text = { Text(entry.name) },
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text(stringResource(R.string.action_search)) },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyColumn {
            when (tab) {
                MultiPickerTab.Live -> items(
                    filterByQuery(channels, query) { it.name },
                    key = { "ch-${it.streamId}" },
                ) { channel ->
                    PickerRow(channel.name) { onPickChannel(channel) }
                }
                MultiPickerTab.Movies -> items(
                    filterByQuery(movies, query) { it.name },
                    key = { "mv-${it.streamId}" },
                ) { movie ->
                    PickerRow(movie.name) { onPickMovie(movie) }
                }
                MultiPickerTab.Series -> items(
                    filterByQuery(series, query) { it.name },
                    key = { "sr-${it.seriesId}" },
                ) { s ->
                    PickerRow(s.name) { vm.openSeriesInPicker(s) }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
    )
}

/** libVLC state of one grid cell, kept tiny: buffering spinner, error retry, playing. */
private enum class CellStatus { Buffering, Playing, Error }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MultiScreenCell(
    item: MultiScreenItem?,
    isFocused: Boolean,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black)
            .border(
                width = 2.dp,
                color = if (isFocused) IptvPalette.AccentRed else IptvPalette.CardWhite,
                shape = RoundedCornerShape(10.dp),
            )
            .combinedClickable(onClick = onTap, onLongClick = onLongPress),
    ) {
        if (item == null) {
            Icon(
                Icons.Filled.Add,
                contentDescription = stringResource(R.string.iptv_multi_add_content),
                tint = IptvPalette.TextSecondary,
                modifier = Modifier.align(Alignment.Center).size(36.dp),
            )
        } else {
            // key() so swapping the content disposes the old player and builds a fresh one.
            key(item.id, item.url) {
                CellPlayer(item = item, isFocused = isFocused)
            }
            Text(
                text = item.name,
                color = IptvPalette.TextPrimary,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CellPlayer(
    item: MultiScreenItem,
    isFocused: Boolean,
) {
    val context = LocalContext.current
    // Round 12: shared engine — four per-cell LibVLC instances was a heavy native-memory hit.
    val libVLC = remember { SharedLibVlc.get(context) }
    val mediaPlayer = remember { MediaPlayer(libVLC) }
    val videoLayout = remember { VLCVideoLayout(context) }
    // v1.15.2: blocking libVLC calls off the main thread (see VlcWorkQueue). Worst case in the app
    // is right here — four cells, so one dead channel used to block main four times over on the way
    // out of the grid. One queue per cell, so a stuck cell can't hold up its neighbours either.
    val vlcQueue = remember { VlcWorkQueue.forPlayer("MultiScreenCell") }
    var status by remember { mutableStateOf(CellStatus.Buffering) }
    var retryToken by remember { mutableStateOf(0) }

    // Focus drives audio: only the focused cell is audible. Re-applied on every Playing event too,
    // because libVLC can reset the volume when new media opens.
    fun applyVolume() {
        // Queued: the volume setter takes the same libVLC player lock a stop/open holds, and this
        // runs on the main thread every time the focused cell changes.
        val target = if (isFocused) 100 else 0
        vlcQueue.post("volume") { mediaPlayer.volume = target }
    }

    DisposableEffect(Unit) {
        // TextureView rendering, same rationale as IptvPlayerScreen's record fix — and multiple
        // SurfaceViews in one window stack/z-fight badly, which a multi-cell grid would hit head-on.
        mediaPlayer.attachViews(videoLayout, null, false, true)
        mediaPlayer.setEventListener { event ->
            when (event.type) {
                MediaPlayer.Event.Playing -> {
                    status = CellStatus.Playing
                    applyVolume()
                }
                MediaPlayer.Event.EncounteredError, MediaPlayer.Event.EndReached ->
                    status = CellStatus.Error
            }
        }
        onDispose {
            mediaPlayer.setEventListener(null)
            // View call, so it stays on this thread and stays first — before Compose removes
            // videoLayout. The two calls that block on the network go to the queue.
            runCatching { mediaPlayer.detachViews() }
            vlcQueue.post("dispose") {
                mediaPlayer.stop()
                mediaPlayer.release()
            }
        }
    }

    LaunchedEffect(item.url, retryToken) {
        status = CellStatus.Buffering
        vlcQueue.post("open") {
            val media = Media(libVLC, Uri.parse(playableMrl(item.url))).apply {
                setHWDecoderEnabled(true, false)
                // A cell carries only a URL, not a kind, so it has always opened everything with the
                // live option set -- and that is exactly why Multi-Screen never suffered the fullscreen
                // player's bug. Behaviour is unchanged here; it simply stops being a third copy.
                iptvMediaOptions(isLiveChannel = true).forEach { addOption(it) }
            }
            mediaPlayer.media = media
            media.release()
            mediaPlayer.play()
        }
    }

    // Re-apply audio focus whenever it changes (not only on Playing).
    DisposableEffect(isFocused) {
        applyVolume()
        onDispose { }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { videoLayout }, modifier = Modifier.fillMaxSize())
        when (status) {
            CellStatus.Buffering -> CircularProgressIndicator(
                modifier = Modifier.align(Alignment.Center).size(24.dp),
                color = IptvPalette.AccentRed,
                strokeWidth = 2.dp,
            )
            CellStatus.Error -> IconButton(
                onClick = { retryToken++ },
                modifier = Modifier.align(Alignment.Center),
            ) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.action_retry), tint = IptvPalette.AccentRed)
            }
            CellStatus.Playing -> Unit
        }
    }
}

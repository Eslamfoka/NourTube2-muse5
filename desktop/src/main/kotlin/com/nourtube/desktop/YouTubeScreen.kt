package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.FeedBadge
import com.nourtube.app.feature.browse.feedBadgeFor
import com.nourtube.app.feature.browse.kidsFilteredFeed
import com.nourtube.app.feature.browse.newCategoryWindow
import com.nourtube.app.feature.browse.subscriptionsWindow
import kotlinx.coroutines.launch

private enum class YtMode(val label: String) {
    Feed("Home"),
    New("New"),
    Subscriptions("Subscriptions"),
    Search("Search"),
}

/**
 * YouTube: the **24-hour subscriptions feed**, the **New** category over the same cache, per-channel
 * browsing, and search.
 *
 * Every rule about what belongs in which window, what order it appears in, and which badge it earns
 * is the phone's own, compiled from `SubscriptionsFeedRules.kt`. What is written here is the desktop
 * side of it: a JSON cache instead of DataStore, and a refresher instead of Hilt-wired repositories.
 *
 * Three states are kept apart on purpose, because collapsing them is what made the old screen
 * useless when anything went wrong:
 *
 * - [failure] — something refused. There is a cause, and it is shown with matching advice.
 * - [emptyNote] — YouTube answered and had nothing. Not an error.
 * - a running refresh — neither of the above; it is simply not finished yet.
 */
@Composable
fun YouTubeScreen(vlcAvailable: Boolean, state: NourTubeState) {
    val scope = rememberCoroutineScope()
    val refresher = remember { DesktopFeedRefresher() }
    val watchedStore = remember { WatchedStore() }
    var watched by remember { mutableStateOf(watchedStore.load()) }

    var mode by remember { mutableStateOf(YtMode.Feed) }
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<Video>>(emptyList()) }
    var channelResults by remember { mutableStateOf<List<Video>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var loadingStream by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AppError?>(null) }
    var emptyNote by remember { mutableStateOf<String?>(null) }
    var options by remember { mutableStateOf<DesktopStreamOptions?>(null) }
    var qualityIndex by remember { mutableStateOf(0) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var reResolved by remember { mutableStateOf(false) }
    var resumeMs by remember { mutableStateOf(0L) }
    var queueOpen by remember { mutableStateOf(false) }

    val subscriptions = remember { Subscriptions.bundled }
    val controller = rememberVlcController()
    val feedVideos by refresher.videos.collectAsState()
    val refreshState by refresher.state.collectAsState()
    val queued by DesktopQueue.queue.items.collectAsState()

    // Cache first, network second: a launch shows the last feed immediately and refreshes behind it.
    LaunchedEffect(Unit) {
        DesktopQueue.restore()
        refresher.loadCached()
        if (refresher.isStale()) refresher.refresh(subscriptions)
    }

    fun applyList(result: AppResult<List<Video>>, whenEmpty: String, into: (List<Video>) -> Unit) {
        when (result) {
            is AppResult.Success -> {
                into(result.value)
                failure = null
                emptyNote = whenEmpty.takeIf { result.value.isEmpty() }
            }
            is AppResult.Failure -> {
                into(emptyList())
                emptyNote = null
                failure = result.error
            }
        }
    }

    fun applyStream(result: AppResult<DesktopStreamOptions>) {
        when (result) {
            is AppResult.Success -> {
                options = result.value
                qualityIndex = result.value.defaultIndex
                failure = null
            }
            is AppResult.Failure -> {
                options = null
                failure = result.error
            }
        }
    }

    fun play(video: Video) {
        failure = null; emptyNote = null; loadingStream = true
        options = null; playingId = video.id; reResolved = false; resumeMs = 0L
        // Opening a video takes it out of the feed, as on the phone: the feed is a list of things
        // not yet seen, and a watched video sitting in it makes the list a liar.
        watched = (watched + video.id).also { watchedStore.save(it) }
        scope.launch {
            applyStream(YouTube.resolve(video.id))
            loadingStream = false
        }
    }

    /** Bounded re-resolve after a playback error — see slice 1. */
    LaunchedEffect(controller.errorTick) {
        val id = playingId
        if (controller.errorTick > 0 && id != null && !reResolved) {
            reResolved = true
            loadingStream = true
            applyStream(YouTube.resolve(id, forceRefresh = true))
            loadingStream = false
        }
    }

    /** Autoplay: the item ended, so take the next one off the queue. */
    LaunchedEffect(controller.finishedTick) {
        if (controller.finishedTick > 0) {
            DesktopQueue.popNext()?.let { play(it) }
        }
    }

    val allowedKidsChannels = remember(state.kidsModeEnabled, state.kidsDisabledChannelIds.size) {
        state.allowedKidsChannels()
    }

    val shown: List<Video> = remember(
        mode, feedVideos, searchResults, channelResults, watched,
        state.kidsModeEnabled, allowedKidsChannels,
    ) {
        val now = System.currentTimeMillis()
        val base = when (mode) {
            YtMode.Feed -> subscriptionsWindow(feedVideos, now).filterNot { it.id in watched }
            YtMode.New -> newCategoryWindow(feedVideos, now).filterNot { it.id in watched }
            YtMode.Subscriptions -> channelResults
            YtMode.Search -> searchResults
        }
        kidsFilteredFeed(base, state.kidsModeEnabled, allowedKidsChannels)
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Text("YouTube", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            if (queued.isNotEmpty()) {
                TextButton(onClick = { queueOpen = !queueOpen }) { Text("Queue (${queued.size})") }
            }
            IconButton(
                enabled = !refreshState.running,
                onClick = { scope.launch { refresher.refresh(subscriptions) } },
            ) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh feed") }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            YtMode.entries.forEach { m ->
                FilterChip(
                    selected = mode == m,
                    onClick = { mode = m; failure = null; emptyNote = null },
                    label = { Text(m.label) },
                )
            }
        }

        if (refreshState.running) {
            Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                Text(
                    "Refreshing subscriptions… ${refreshState.done} of ${refreshState.total}",
                    style = MaterialTheme.typography.labelSmall,
                    color = NourColors.TextDim,
                )
                LinearProgressIndicator(
                    progress = { if (refreshState.total == 0) 0f else refreshState.done / refreshState.total.toFloat() },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        // A channel that failed during a refresh is reported rather than silently missing: the
        // symptom of the phone's old unbounded fetch was exactly "some channels, differently each
        // run", with nothing said about it.
        refreshState.lastError?.takeIf { !refreshState.running }?.let {
            Text(
                "Some channels didn't load: ${it.message}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        when (mode) {
            YtMode.Search -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.weight(1f), placeholder = { Text("Search YouTube") })
                Button(enabled = !loading && query.isNotBlank(), onClick = {
                    failure = null; emptyNote = null; loading = true
                    scope.launch {
                        applyList(YouTube.search(query.trim()), "No results for that search.") { searchResults = it }
                        loading = false
                    }
                }) {
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Icon(Icons.Filled.Search, contentDescription = "Search")
                }
            }
            YtMode.Subscriptions -> LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                items(subscriptions, key = { it.url }) { sub ->
                    SuggestionChip(
                        onClick = {
                            failure = null; emptyNote = null; loading = true
                            scope.launch {
                                applyList(YouTube.channelVideos(sub.url), "${sub.name} has no recent videos.") { channelResults = it }
                                loading = false
                            }
                        },
                        label = { Text(sub.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    )
                }
            }
            else -> Unit
        }

        failure?.let { FailureNote(it) }
        emptyNote?.let {
            Text(it, color = NourColors.TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(bottom = 8.dp))
        }

        Row(Modifier.fillMaxSize()) {
            if (!FullscreenController.active) {
                Box(Modifier.width(360.dp).fillMaxHeight()) {
                    when {
                        loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                        queueOpen -> QueuePanel(
                            queued = queued,
                            onPlay = { play(it) },
                            onRemove = { DesktopQueue.remove(it) },
                            onClear = { DesktopQueue.clear() },
                        )
                        shown.isEmpty() && failure == null && !refreshState.running -> Text(
                            when (mode) {
                                YtMode.Feed -> "Nothing new in the last 24 hours."
                                YtMode.New -> "Nothing new in the last 48 hours."
                                YtMode.Subscriptions -> "Pick a channel."
                                YtMode.Search -> "Search for something."
                            },
                            color = NourColors.TextDim,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        else -> LazyColumn(Modifier.fillMaxSize()) {
                            items(shown, key = { it.id }) { video ->
                                VideoRow(
                                    video = video,
                                    onPlay = { play(video) },
                                    onQueue = { DesktopQueue.add(video) },
                                )
                            }
                        }
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = if (FullscreenController.active) 0.dp else 12.dp)) {
                val opts = options
                val playback = opts?.playbacks?.getOrNull(qualityIndex)
                when {
                    loadingStream -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) { CircularProgressIndicator() }
                    playback != null && vlcAvailable -> {
                        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
                            VlcVideo(
                                mrl = playback.videoUrl,
                                modifier = Modifier.fillMaxSize(),
                                controller = controller,
                                audioSlaveUrl = playback.audioUrl,
                                startAtMs = resumeMs,
                            )
                        }
                        PlayerControlBar(
                            controller = controller,
                            // These stop being dimmed the moment the queue has something in it —
                            // the desktop finally has somewhere to skip to.
                            onSkipPrevious = if (queued.isEmpty()) null else {
                                { DesktopQueue.previous()?.let { play(it) } }
                            },
                            onSkipNext = if (queued.isEmpty()) null else {
                                { DesktopQueue.popNext()?.let { play(it) } }
                            },
                            onToggleShuffle = if (queued.isEmpty()) null else {
                                { DesktopQueue.shuffle() }
                            },
                        ) {
                            QualityPicker(
                                playbacks = opts.playbacks,
                                selectedIndex = qualityIndex,
                                onSelect = { resumeMs = controller.timeMs(); qualityIndex = it },
                            )
                        }
                    }
                    else -> Box(Modifier.fillMaxSize().background(Color.Black), Alignment.Center) {
                        Text(
                            if (!vlcAvailable) "Video engine unavailable." else "Pick a video.",
                            color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoRow(video: Video, onPlay: () -> Unit, onQueue: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val badge = feedBadgeFor(video.uploadedAtMillis, System.currentTimeMillis())
                if (badge != FeedBadge.None) {
                    Surface(color = badge.color, shape = RoundedCornerShape(4.dp), modifier = Modifier.padding(end = 6.dp)) {
                        Text(
                            badge.label,
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
                Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
            if (video.channelName.isNotBlank()) {
                Text(
                    listOfNotNull(video.channelName.ifBlank { null }, video.uploadedText).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = NourColors.TextDim,
                )
            }
        }
        IconButton(onClick = onQueue) {
            Icon(Icons.Filled.PlaylistAdd, contentDescription = "Add to queue", tint = NourColors.TextDim)
        }
    }
}

@Composable
private fun QueuePanel(
    queued: List<Video>,
    onPlay: (Video) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Text("Up next", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear") }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(queued, key = { it.id }) { video ->
                Row(
                    Modifier.fillMaxWidth().clickable { onPlay(video) }.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(video.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(video.channelName, style = MaterialTheme.typography.labelSmall, color = NourColors.TextDim)
                    }
                    TextButton(onClick = { onRemove(video.id) }) { Text("Remove") }
                }
            }
        }
    }
}

@Composable
private fun QualityPicker(
    playbacks: List<DesktopPlayback>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val current = playbacks.getOrNull(selectedIndex)
    Box {
        TextButton(onClick = { open = true }) {
            Text(current?.qualityLabel ?: "Quality", color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            playbacks.forEachIndexed { index, playback ->
                DropdownMenuItem(
                    text = {
                        Text(
                            playback.qualityLabel + if (playback.isAdaptive) "  ·  adaptive" else "",
                            fontWeight = if (index == selectedIndex) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    onClick = { onSelect(index); open = false },
                )
            }
        }
    }
}

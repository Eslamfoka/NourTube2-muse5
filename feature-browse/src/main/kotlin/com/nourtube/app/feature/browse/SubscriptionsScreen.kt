package com.nourtube.app.feature.browse

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import com.nourtube.app.library.api.SubscribedChannel
import kotlinx.coroutines.launch

/** SAF mime types accepted by the import picker: Takeout CSV exports arrive under all sorts of odd mimes, so we ask for everything and let [TakeoutSubscriptionsParser] validate the content instead of the mime type. */
private val IMPORT_MIME_TYPES = arrayOf("text/*", "application/json", "application/octet-stream", "*/*")

/**
 * Subscriptions tab: a horizontal row of subscribed-channel avatars (tapping one opens its
 * [ChannelScreen] via [onChannelClick]) above the combined "latest uploads across all
 * subscriptions" feed ([SubscriptionsViewModel.feedVideos]), rendered as [VideoCard]s the same way
 * every other feed screen does. When there are no subscriptions at all, shows a single centered
 * empty-state message instead.
 *
 * Both the empty and non-empty states carry an "Import" action: since NewPipeExtractor can't do
 * authenticated YouTube access, bulk-importing a Google Takeout `subscriptions.csv` export (see
 * [TakeoutSubscriptionsParser]) is the only way real subscriptions get into this app. Tapping it
 * launches the system SAF file picker; the picked file is read and parsed by
 * [SubscriptionsViewModel.importFromTakeout], and the result is reported via a snackbar.
 *
 * [snackbarHostState] is the app-shell-level host ([com.nourtube.app.VideoOptionsHost] shares the
 * same instance for its own snackbar events) rather than a screen-local `Scaffold` -- this screen is
 * itself hosted inside `NourTubeApp`'s outer `Scaffold`/`NavHost`, so a nested `Scaffold` here would
 * double up the top/bottom bar insets and stack a second snackbar host on top of the app-level one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubscriptionsScreen(
    viewModel: SubscriptionsViewModel = hiltViewModel(),
    snackbarHostState: SnackbarHostState,
    onChannelClick: (String) -> Unit,
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onReorderChannels: () -> Unit = {},
    onManageKidsChannels: () -> Unit = {},
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    // v1.14.0 — YouTube Kids Mode. The feed itself is already filtered upstream (see
    // SubscriptionsFeedRefresher.feed); what this screen adds is the control, the visible
    // indicator, and hiding the actions that would reach past the mode.
    val kidsMode by viewModel.kidsMode.collectAsStateWithLifecycle()
    val kidsDisabled by viewModel.kidsDisabledChannelIds.collectAsStateWithLifecycle()
    val kidsPinError by viewModel.kidsPinError.collectAsStateWithLifecycle()
    var showKidsPinDialog by rememberSaveable { mutableStateOf(false) }
    val activeKidsChannels = remember(kidsDisabled) { activeKidsChannels(kidsDisabled) }
    val recentVideos by viewModel.feedVideos.collectAsStateWithLifecycle()
    val newVideos by viewModel.newCategoryVideos.collectAsStateWithLifecycle()
    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    // The tab picks which of the two windows over the one cache is on screen; both are already
    // collected above, so switching is instant and never touches the network.
    val feedVideos = when (selectedTab) {
        SubscriptionsTab.Recent -> recentVideos
        SubscriptionsTab.New -> newVideos
    }
    val importResult by viewModel.importResult.collectAsStateWithLifecycle()
    val isImporting by viewModel.isImporting.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val exportResult by viewModel.exportResult.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    // v1.11.8: opening the page renders the cached feed instantly and re-fetches behind it only
    // when stale. LaunchedEffect(Unit) rather than on every recomposition -- the refresher itself
    // then decides whether any network happens at all.
    LaunchedEffect(Unit) { viewModel.onOpened() }
    val nowMillis = remember { System.currentTimeMillis() }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            viewModel.importFromTakeout { context.contentResolver.openInputStream(uri) }
        }
    }

    // CreateDocument opens the system "save as" sheet, so the file lands wherever the owner wants
    // and is immediately shareable from there — which is the point of exporting.
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportSubscriptions { context.contentResolver.openOutputStream(uri) }
        }
    }

    LaunchedEffect(exportResult) {
        val result = exportResult ?: return@LaunchedEffect
        val message = when (result) {
            is SubscriptionsExportResult.Exported ->
                context.getString(R.string.browse_exported, result.count)
            SubscriptionsExportResult.NothingToExport -> context.getString(R.string.browse_nothing_to_export)
            SubscriptionsExportResult.Failed -> context.getString(R.string.browse_export_failed)
        }
        coroutineScope.launch { snackbarHostState.showSnackbar(message) }
        viewModel.exportResultShown()
    }

    LaunchedEffect(importResult) {
        val result = importResult ?: return@LaunchedEffect
        val message = when (result) {
            is SubscriptionsImportResult.Imported ->
                context.getString(R.string.browse_imported, result.newCount)
            SubscriptionsImportResult.NoneFound -> context.getString(R.string.browse_import_none_found)
        }
        coroutineScope.launch { snackbarHostState.showSnackbar(message) }
        viewModel.importResultShown()
    }

    // The PIN gate for LEAVING Kids Mode. Hoisted above every early return below so it is reachable
    // in the empty-subscriptions state too -- otherwise a parent with no subscriptions of their own
    // could turn the mode on and have no way to turn it off.
    if (showKidsPinDialog) {
        // Closed by the STATE going off, not by the submit call returning: disableKidsMode writes
        // through a coroutine, so reading kidsMode straight after submitting would still see the
        // old value and leave the dialog up over a mode that had just been turned off. A wrong PIN
        // never changes the state, so the dialog correctly stays open and shows the error.
        LaunchedEffect(kidsMode) { if (!kidsMode) showKidsPinDialog = false }
        KidsPinDialog(
            error = kidsPinError,
            onSubmit = viewModel::disableKidsMode,
            onDismiss = {
                viewModel.kidsPinErrorShown()
                showKidsPinDialog = false
            },
        )
    }

    val onRequestDisableKids = {
        if (viewModel.kidsPinRequired()) {
            viewModel.kidsPinErrorShown()
            showKidsPinDialog = true
        } else {
            viewModel.disableKidsMode(pin = "")
        }
    }

    // Kids Mode has its own channel list, so "you aren't subscribed to anything" is not the right
    // screen while it is on -- the feed is the catalogue's, not the user's.
    if (channels.isEmpty() && !kidsMode) {
        Column(modifier = Modifier.fillMaxSize()) {
            KidsModeCard(
                kidsMode = false,
                activeChannelCount = activeKidsChannels.size,
                totalChannelCount = KIDS_CHANNEL_CATALOG.size,
                onEnable = viewModel::enableKidsMode,
                onRequestDisable = onRequestDisableKids,
                onManageChannels = onManageKidsChannels,
            )
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(stringResource(R.string.browse_subs_empty))
                    Text(
                        text = stringResource(R.string.browse_subs_import_prompt),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    TextButton(
                        onClick = { importLauncher.launch(IMPORT_MIME_TYPES) },
                        // Guards against a second picker invocation racing an import still in
                        // flight -- the same debounce role isDownloadingFullVideo /
                        // isExportingClip play for their own buttons (see
                        // SubscriptionsViewModel.isImporting's KDoc).
                        enabled = !isImporting,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text(stringResource(if (isImporting) R.string.browse_importing else R.string.browse_import))
                    }
                }
            }
        }
        return
    }

    // NourTube2: the pull spinner shows only for a user pull. Background/auto refreshes use a thin
    // progress line instead, so a circle never sits idle above the Kids Mode card.
    var userPulled by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val refreshingNow by androidx.compose.runtime.rememberUpdatedState(isRefreshing)
    androidx.compose.runtime.LaunchedEffect(userPulled) {
        if (userPulled) {
            kotlinx.coroutines.delay(400)
            androidx.compose.runtime.snapshotFlow { refreshingNow }.first { !it }
            userPulled = false
        }
    }
    PullToRefreshBox(
        isRefreshing = userPulled,
        onRefresh = { userPulled = true; viewModel.refresh() },
    ) {
        val spinnerRoom by androidx.compose.animation.core.animateDpAsState(
            targetValue = if (userPulled) 56.dp else 0.dp,
            label = "refreshSpinnerRoom",
        )
        if (isRefreshing && !userPulled) {
            androidx.compose.material3.LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = spinnerRoom),
        ) {
            item {
                KidsModeCard(
                    kidsMode = kidsMode,
                    activeChannelCount = activeKidsChannels.size,
                    totalChannelCount = KIDS_CHANNEL_CATALOG.size,
                    onEnable = viewModel::enableKidsMode,
                    onRequestDisable = onRequestDisableKids,
                    onManageChannels = onManageKidsChannels,
                )
                if (kidsMode) {
                    // Import/Export and Reorder all act on the user's REAL subscriptions, which
                    // Kids Mode is not showing -- leaving them here would let a child reorder or
                    // overwrite a list they cannot even see, and would read as if the kids
                    // catalogue were the thing being edited.
                    KidsChannelRow(channels = activeKidsChannels, onChannelClick = onChannelClick)
                } else {
                    ImportHeader(
                        isImporting = isImporting,
                        onImportClick = { importLauncher.launch(IMPORT_MIME_TYPES) },
                        isExporting = isExporting,
                        onExportClick = { exportLauncher.launch(viewModel.exportFileName()) },
                    )
                    SubscribedChannelRow(channels = channels, onChannelClick = onChannelClick)
                    if (channels.size > 1) {
                        TextButton(onClick = onReorderChannels, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text(stringResource(R.string.browse_reorder_channels))
                        }
                    }
                }
                FeedTabRow(selected = selectedTab, onSelect = viewModel::selectTab, newCount = newVideos.size)
                val windowLabel = stringResource(
                    when (selectedTab) {
                        SubscriptionsTab.Recent -> R.string.browse_window_24h
                        SubscriptionsTab.New -> R.string.browse_window_48h
                    },
                )
                Text(
                    text = when {
                        // In Kids Mode an empty feed usually means the catalogue is switched off,
                        // not that everything has been watched -- saying the wrong one sends the
                        // parent looking in Library for videos that were never fetched.
                        kidsMode && activeKidsChannels.isEmpty() ->
                            stringResource(R.string.kids_mode_no_channels)
                        kidsMode && feedVideos.isEmpty() ->
                            stringResource(R.string.kids_mode_empty_feed)
                        feedVideos.isEmpty() ->
                            stringResource(R.string.browse_nothing_unwatched, windowLabel)
                        else ->
                            stringResource(R.string.browse_unwatched_count, feedVideos.size, windowLabel)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
            items(feedVideos, key = { it.id }) { video ->
                VideoCard(
                    video = video,
                    onClick = { onVideoClick(video.id) },
                    onLongPress = { onVideoOptions(video) },
                    onOptionsClick = { onVideoOptions(video) },
                    badge = feedBadgeFor(video.uploadedAtMillis, nowMillis),
                )
            }
        }
    }
}

/**
 * The v1.11.9 partition control: the 24-hour main feed, and the 48-hour **New** category.
 *
 * A plain two-item `TabRow` rather than a chip row or a nav destination -- both lists are already
 * in memory, so this is a view switch, and making it a separate screen would imply a separate fetch
 * it does not need. The New tab carries its count so the wider window is worth a look without
 * tapping it.
 */
@Composable
private fun FeedTabRow(
    selected: SubscriptionsTab,
    onSelect: (SubscriptionsTab) -> Unit,
    newCount: Int,
) {
    TabRow(selectedTabIndex = selected.ordinal, modifier = Modifier.fillMaxWidth()) {
        SubscriptionsTab.entries.forEach { tab ->
            Tab(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                text = {
                    Text(
                        text = if (tab == SubscriptionsTab.New && newCount > 0) {
                            stringResource(R.string.browse_tab_with_count, stringResource(tab.labelRes), newCount)
                        } else {
                            stringResource(tab.labelRes)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun ImportHeader(
    isImporting: Boolean,
    onImportClick: () -> Unit,
    isExporting: Boolean,
    onExportClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Export writes the same NewPipe-shaped JSON the importer reads, so a file exported here
        // imports straight back — on this phone, on another one, or into a future build's bundled
        // starter list.
        TextButton(onClick = onExportClick, enabled = !isExporting) {
            Text(stringResource(if (isExporting) R.string.browse_exporting else R.string.browse_export))
        }
        TextButton(onClick = onImportClick, enabled = !isImporting) {
            Text(
                stringResource(
                    if (isImporting) R.string.browse_importing else R.string.browse_import_subscriptions,
                ),
            )
        }
    }
}

@Composable
private fun SubscribedChannelRow(channels: List<SubscribedChannel>, onChannelClick: (String) -> Unit) {
    LazyRow(modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        items(channels) { channel ->
            Column(
                modifier = Modifier
                    .width(72.dp)
                    .padding(horizontal = 8.dp)
                    .clickable { onChannelClick(channel.channelId) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (channel.avatarUrl.isNullOrBlank()) {
                    // NourTube2: imported subscriptions often have no avatar; show the first letter.
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = channel.name.trim().take(1).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                } else {
                AsyncImage(
                    model = channel.avatarUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape),
                )
                }
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.labelSmall.copy(
                        textDirection = androidx.compose.ui.text.style.TextDirection.Content,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

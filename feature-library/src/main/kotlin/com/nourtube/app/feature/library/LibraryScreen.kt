package com.nourtube.app.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WatchLater
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.withoutPlaceholders
import com.nourtube.app.core.ui.components.formatVideoDuration
import androidx.compose.ui.res.stringResource

/** Width of each small card in the "Recent Videos" row. */
private val RECENT_VIDEO_CARD_WIDTH = 140.dp

/**
 * Library tab: GreenTuber-style layout --
 * 1. "Recent Videos": a horizontal row of small cards from [LibraryViewModel.recentVideos]
 *    (shown only when history is non-empty).
 * 2. Fixed destination rows: History, Watched, Watch Later, Liked Videos (with a live "N Videos" count),
 *    Downloads (navigates to the existing Downloads screen via [onDownloadsClick]).
 * 3. "Playlists": a tappable section header (calls [onPlaylistsClick], for a dedicated full-list
 *    view) followed by every playlist inline and a "New playlist" row that opens a name dialog.
 */
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel = hiltViewModel(),
    onHistoryClick: () -> Unit,
    onWatchedClick: () -> Unit,
    onWatchLaterClick: () -> Unit,
    onLikedClick: () -> Unit,
    onDownloadsClick: () -> Unit,
    onPlaylistsClick: () -> Unit,
    onPlaylistClick: (String) -> Unit,
    onVideoClick: (String) -> Unit,
    onPhoneMediaClick: () -> Unit = {},
) {
    val recentVideos by viewModel.recentVideos.collectAsStateWithLifecycle()
    val likedCount by viewModel.likedCount.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var showNewPlaylistDialog by remember { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        if (recentVideos.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.lib_recent_videos),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(16.dp),
                )
                LazyRow(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    items(recentVideos.withoutPlaceholders(), key = { it.id }) { video ->
                        RecentVideoCard(
                            video = video,
                            onClick = { onVideoClick(video.id) },
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
            }
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_history)) },
                leadingContent = { Icon(Icons.Filled.History, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onHistoryClick),
            )
        }
        item {
            // v1.11.8: where a video goes when it leaves the 48-hour subscriptions feed. Sits next
            // to History deliberately -- History is "opened", this is "actually watched".
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_watched)) },
                supportingContent = { Text(stringResource(R.string.lib_watched_note)) },
                leadingContent = { Icon(Icons.Filled.CheckCircle, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onWatchedClick),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_watch_later)) },
                leadingContent = { Icon(Icons.Filled.WatchLater, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onWatchLaterClick),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_liked_videos)) },
                supportingContent = { Text(stringResource(R.string.lib_video_count, likedCount)) },
                leadingContent = { Icon(Icons.Filled.ThumbUp, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onLikedClick),
            )
        }
        item {
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_downloads)) },
                leadingContent = { Icon(Icons.Filled.Download, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onDownloadsClick),
            )
        }
        item {
            // v1.16.0: the phone's own videos and audio, played in NourTube's player.
            ListItem(
                headlineContent = { Text(stringResource(R.string.lib_on_this_phone)) },
                supportingContent = { Text(stringResource(R.string.lib_on_this_phone_note)) },
                leadingContent = { Icon(Icons.Filled.PhoneAndroid, contentDescription = null) },
                modifier = Modifier.clickable(onClick = onPhoneMediaClick),
            )
        }
        item {
            // The header itself doubles as a "see all" affordance for the dedicated
            // PlaylistsScreen, on top of listing every playlist inline right below it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onPlaylistsClick)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(text = stringResource(R.string.lib_playlists), style = MaterialTheme.typography.titleMedium)
                Text(
                    text = stringResource(R.string.lib_see_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            PlaylistRow(playlist = playlist, onClick = { onPlaylistClick(playlist.id) })
        }
        item {
            NewPlaylistRow(onClick = { showNewPlaylistDialog = true })
        }
    }

    if (showNewPlaylistDialog) {
        PlaylistNameDialog(
            title = stringResource(R.string.lib_new_playlist),
            initialName = "",
            confirmLabel = stringResource(R.string.lib_create),
            onConfirm = { name ->
                viewModel.createPlaylist(name)
                showNewPlaylistDialog = false
            },
            onDismiss = { showNewPlaylistDialog = false },
        )
    }
}

/**
 * A small 140dp-wide card for the "Recent Videos" row: a 16:9 thumbnail with a duration badge,
 * then a 2-line title -- deliberately not the full-width [com.nourtube.app.core.ui.components.VideoCard]
 * (which includes a channel-avatar metadata row this compact card has no room for).
 */
@Composable
private fun RecentVideoCard(video: Video, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .width(RECENT_VIDEO_CARD_WIDTH)
            .clickable(onClick = onClick),
    ) {
        Box(modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
            AsyncImage(
                model = video.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Text(
                text = formatVideoDuration(video.durationSeconds),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        // Item 3 (NourTube2): an unresolved external video carries a raw id as its title.
        val rawId = Regex("ext_[0-9a-fA-F]{6,}")
        Text(
            text = if (rawId.matches(video.title.trim())) stringResource(R.string.lib_untitled_video) else video.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Content),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

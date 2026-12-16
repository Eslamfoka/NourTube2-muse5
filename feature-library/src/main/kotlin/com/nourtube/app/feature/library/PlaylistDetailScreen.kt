package com.nourtube.app.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import androidx.compose.ui.res.stringResource

/**
 * Playlist detail: a header (back arrow, the playlist's name, rename + delete actions) followed
 * by its videos as [VideoCard]s with a trailing remove icon each (mirrors [VideoListScreen]'s row
 * shape, but not reused directly -- this screen's header needs the rename/delete actions
 * [VideoListScreen]'s plain title row has no slot for).
 *
 * Renders nothing below the header while [PlaylistDetailViewModel.playlist] is `null` (not yet
 * loaded, or -- fleetingly, right before [onBack] fires -- just deleted).
 */
@Composable
fun PlaylistDetailScreen(
    viewModel: PlaylistDetailViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
) {
    val playlist by viewModel.playlist.collectAsStateWithLifecycle()
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }

    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.lib_back))
                }
                Text(
                    text = playlist?.name.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                IconButton(onClick = { showRenameDialog = true }) {
                    Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.lib_rename_playlist))
                }
                IconButton(onClick = { showDeleteDialog = true }) {
                    Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.lib_delete_playlist))
                }
            }
        }
        val videos = playlist?.videos.orEmpty()
        if (videos.isEmpty()) {
            item {
                Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.lib_no_videos_in_playlist))
                }
            }
        } else {
            items(videos, key = { it.id }) { video ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    VideoCard(
                        video = video,
                        onClick = { onVideoClick(video.id) },
                        onLongPress = { onVideoOptions(video) },
                        onOptionsClick = { onVideoOptions(video) },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { viewModel.removeVideo(video.id) }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.lib_remove_from_playlist))
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        PlaylistNameDialog(
            title = stringResource(R.string.lib_rename_playlist),
            initialName = playlist?.name.orEmpty(),
            confirmLabel = stringResource(R.string.lib_rename),
            onConfirm = { name ->
                viewModel.rename(name)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text(stringResource(R.string.lib_delete_playlist_title)) },
            text = { Text(stringResource(R.string.lib_cant_be_undone)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.delete()
                    showDeleteDialog = false
                    onBack()
                }) { Text(stringResource(R.string.lib_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) { Text(stringResource(R.string.lib_cancel)) }
            },
        )
    }
}

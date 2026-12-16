package com.nourtube.app.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nourtube.app.library.api.Playlist
import androidx.compose.ui.res.stringResource

/**
 * One playlist row, shared by [LibraryScreen]'s inline "Playlists" section and the standalone
 * [PlaylistsScreen]: a small leading thumbnail from the playlist's first video (a generic
 * playlist icon when it's empty), the name, and a "N videos" count.
 */
@Composable
internal fun PlaylistRow(playlist: Playlist, onClick: () -> Unit) {
    val thumbnailUrl = playlist.videos.firstOrNull()?.thumbnailUrl
    ListItem(
        headlineContent = { Text(playlist.name) },
        supportingContent = { Text(stringResource(R.string.lib_playlist_video_count, playlist.videos.size)) },
        leadingContent = {
            if (!thumbnailUrl.isNullOrBlank()) {
                AsyncImage(
                    model = thumbnailUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 64.dp, height = 40.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            } else {
                Icon(Icons.Filled.PlaylistPlay, contentDescription = null)
            }
        },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/** The "New playlist" row, shared by [LibraryScreen] and [PlaylistsScreen]. */
@Composable
internal fun NewPlaylistRow(onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(stringResource(R.string.lib_new_playlist)) },
        leadingContent = { Icon(Icons.Filled.Add, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}

/**
 * Name-entry dialog shared by "New playlist" ([initialName] = `""`, [confirmLabel] = "Create")
 * and [PlaylistDetailScreen]'s rename action ([initialName] = the current name, [confirmLabel] =
 * "Rename"). The confirm button is disabled while the trimmed name is blank -- an empty/
 * whitespace-only playlist name is never allowed through this dialog.
 */
@Composable
internal fun PlaylistNameDialog(
    title: String,
    initialName: String,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.lib_name)) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.lib_cancel)) }
        },
    )
}

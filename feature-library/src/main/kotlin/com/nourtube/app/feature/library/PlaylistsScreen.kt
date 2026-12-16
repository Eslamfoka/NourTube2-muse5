package com.nourtube.app.feature.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource

/**
 * Full playlist list: a back arrow + title row, every playlist as a [PlaylistRow] (same rows
 * [LibraryScreen]'s inline section shows), and a "New playlist" row opening the same name dialog.
 */
@Composable
fun PlaylistsScreen(
    viewModel: PlaylistsViewModel = hiltViewModel(),
    onPlaylistClick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var showNewPlaylistDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.lib_back))
            }
            Text(text = stringResource(R.string.lib_playlists), style = MaterialTheme.typography.titleMedium)
        }
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (playlists.isEmpty()) {
                item {
                    Box(modifier = Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.lib_no_playlists))
                    }
                }
            }
            items(playlists, key = { it.id }) { playlist ->
                PlaylistRow(playlist = playlist, onClick = { onPlaylistClick(playlist.id) })
            }
            item {
                NewPlaylistRow(onClick = { showNewPlaylistDialog = true })
            }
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

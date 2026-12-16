package com.nourtube.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoOptionsSheet
import kotlinx.coroutines.launch

/**
 * Hosts the global per-video options bottom sheet ([VideoOptionsSheet]) + its "add to playlist"
 * follow-up dialog, mounted once at [NourTubeScaffold] level so every screen's `onVideoOptions`
 * (wired to [VideoActionsViewModel.open]) shares this single sheet, picker, and snackbar host.
 *
 * [onNavigateToPlayer]/[onPaywall] delegate to the caller's `NavHostController` -- this composable
 * never touches `NavController` directly, per the plan's "callbacks, never NavController" rule for
 * new Compose screens. [onRequestPopupPlayer] (Round 5 Task 11) is the same "delegate to the
 * caller" shape for a third Activity-only concern: reacting to
 * [VideoActionEvent.RequestPopupPlayer] needs `Settings.canDrawOverlays`/an
 * `ActivityResultLauncher`, neither of which this composable (or [VideoActionsViewModel]) has any
 * business depending on -- see that event's own doc.
 */
@Composable
fun VideoOptionsHost(
    snackbarHostState: SnackbarHostState,
    onNavigateToPlayer: (String) -> Unit,
    onNavigateToChannel: (String) -> Unit = {},
    onPaywall: () -> Unit,
    onRequestPopupPlayer: (Video) -> Unit,
    viewModel: VideoActionsViewModel = hiltViewModel(),
) {
    val activeVideo by viewModel.activeVideo.collectAsStateWithLifecycle()
    val options by viewModel.options.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    var playlistPickerVideo by remember { mutableStateOf<Video?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    // Snackbar text arrives as a string resource id (the ViewModel has no Context); this is the
    // Activity context, already wrapped in the user's chosen language by AppLocale.
    val context = LocalContext.current

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is VideoActionEvent.NavigateToPlayer -> onNavigateToPlayer(event.videoId)
                is VideoActionEvent.NavigateToChannel -> onNavigateToChannel(event.channelId)
                is VideoActionEvent.ShowSnackbar ->
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar(context.getString(event.messageRes))
                    }
                is VideoActionEvent.ShowPlaylistPicker -> playlistPickerVideo = event.video
                VideoActionEvent.RequirePaywall -> onPaywall()
                is VideoActionEvent.RequestPopupPlayer -> onRequestPopupPlayer(event.video)
            }
        }
    }

    val sheetVideo = activeVideo
    if (sheetVideo != null) {
        VideoOptionsSheet(
            videoTitle = sheetVideo.title,
            videoChannel = sheetVideo.channelName,
            options = options,
            onOptionSelected = viewModel::onOption,
            onDismiss = viewModel::dismiss,
        )
    }

    val pickerVideo = playlistPickerVideo
    if (pickerVideo != null && !showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { playlistPickerVideo = null },
            title = { Text(stringResource(R.string.playlist_picker_title)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(playlists, key = { it.id }) { playlist ->
                        ListItem(
                            headlineContent = { Text(playlist.name) },
                            supportingContent = {
                                Text(stringResource(R.string.playlist_picker_video_count, playlist.videos.size))
                            },
                            modifier = Modifier.fillMaxWidth().clickable {
                                viewModel.addToExistingPlaylist(playlist.id, pickerVideo)
                                playlistPickerVideo = null
                            },
                        )
                    }
                    item {
                        ListItem(
                            headlineContent = { Text(stringResource(R.string.playlist_picker_new)) },
                            modifier = Modifier.fillMaxWidth().clickable { showNewPlaylistDialog = true },
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPickerVideo = null }) { Text(stringResource(R.string.action_close)) }
            },
        )
    }

    if (pickerVideo != null && showNewPlaylistDialog) {
        NewPlaylistDialog(
            onConfirm = { name ->
                viewModel.createPlaylistAndAddVideo(name, pickerVideo)
                showNewPlaylistDialog = false
                playlistPickerVideo = null
            },
            onDismiss = { showNewPlaylistDialog = false },
        )
    }
}

/**
 * Local re-implementation of `:feature-library`'s `PlaylistNameDialog` (that one is `internal` to
 * its module, so not reachable from `:app`): a name-entry dialog with the confirm button disabled
 * while the trimmed name is blank.
 */
@Composable
private fun NewPlaylistDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.playlist_picker_new)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text(stringResource(R.string.playlist_dialog_name)) },
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name.trim()) },
                enabled = name.isNotBlank(),
            ) { Text(stringResource(R.string.action_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

package com.nourtube.app.feature.library

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import androidx.compose.ui.res.stringResource

/**
 * History screen: [VideoListScreen] with no per-item remove (see [HistoryViewModel]'s KDoc for
 * why) and a "Clear" top-bar action that wipes the whole history behind a confirmation dialog.
 */
@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    var showClearDialog by remember { mutableStateOf(false) }

    VideoListScreen(
        title = stringResource(R.string.lib_history),
        videos = videos,
        onVideoClick = onVideoClick,
        onVideoOptions = onVideoOptions,
        onRemove = null,
        onBack = onBack,
        topBarAction = {
            if (videos.isNotEmpty()) {
                TextButton(onClick = { showClearDialog = true }) { Text(stringResource(R.string.lib_clear)) }
            }
        },
    )

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text(stringResource(R.string.lib_clear_history_title)) },
            text = { Text(stringResource(R.string.lib_cant_be_undone)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.clearHistory()
                    showClearDialog = false
                }) { Text(stringResource(R.string.lib_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearDialog = false }) { Text(stringResource(R.string.lib_cancel)) }
            },
        )
    }
}

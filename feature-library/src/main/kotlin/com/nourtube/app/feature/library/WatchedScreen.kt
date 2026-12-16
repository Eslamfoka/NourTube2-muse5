package com.nourtube.app.feature.library

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import androidx.compose.ui.res.stringResource

/**
 * Library ▸ Watched (v1.11.8): [VideoListScreen] backed by [WatchedViewModel].
 *
 * The per-item action is **Mark as unwatched**, which returns the video to the subscriptions feed --
 * it is not a delete. The weekly cycle's trimming report appears above the list when there is one,
 * so a list the owner was promised would not silently lose entries says when it has.
 */
@Composable
fun WatchedScreen(
    viewModel: WatchedViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val notice by viewModel.notice.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxWidth()) {
        notice?.let { text ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = viewModel::dismissNotice) { Text(stringResource(R.string.lib_ok)) }
            }
        }
        VideoListScreen(
            title = stringResource(R.string.lib_watched),
            videos = videos,
            onVideoClick = onVideoClick,
            onVideoOptions = onVideoOptions,
            onRemove = viewModel::markUnwatched,
            onBack = onBack,
        )
    }
}

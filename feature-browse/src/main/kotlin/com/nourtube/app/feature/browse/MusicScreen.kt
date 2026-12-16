package com.nourtube.app.feature.browse

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import androidx.compose.ui.res.stringResource

/**
 * Music tab: a single [LazyColumn] fed by the music trending kiosk ([MusicViewModel.musicVideos]).
 * Deliberately the same rich-card pattern as [BrowseScreen] minus the "From your subscriptions"
 * section -- there is no music-specific subscriptions concept. Tapping a row opens the video
 * ([onVideoClick]); either long-pressing it or tapping its 3-dot button opens the shared
 * video-options sheet ([onVideoOptions] -- a no-op from the caller until Task 10 wires the global
 * sheet, same as [BrowseScreen] and [SearchScreen]'s). Wrapped in a [PullToRefreshBox] (Round 6
 * Task 1), same as [BrowseScreen]'s.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicScreen(
    viewModel: MusicViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
) {
    val musicVideos by viewModel.musicVideos.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val isRefreshing by viewModel.isRefreshing.collectAsStateWithLifecycle()
    val isPersonalized by viewModel.isPersonalized.collectAsStateWithLifecycle()

    PullToRefreshBox(isRefreshing = isRefreshing, onRefresh = viewModel::refresh) {
        LazyColumn {
            val message = errorMessage
            if (message != null) {
                item {
                    Text(
                        text = message,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            if (musicVideos.isNotEmpty()) {
                item {
                    // "For you" once there's a personalization signal, else plain "Music" -- same
                    // relabel convention Home uses for its Trending/For-you section (Round 9).
                    Text(
                        text = stringResource(
                            if (isPersonalized) R.string.browse_for_you else R.string.browse_music,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(musicVideos) { video ->
                VideoCard(
                    video = video,
                    onClick = { onVideoClick(video.id) },
                    onLongPress = { onVideoOptions(video) },
                    onOptionsClick = { onVideoOptions(video) },
                )
            }
        }
    }
}

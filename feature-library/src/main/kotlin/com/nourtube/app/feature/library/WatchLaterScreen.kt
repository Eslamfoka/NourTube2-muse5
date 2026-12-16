package com.nourtube.app.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import androidx.compose.ui.res.stringResource

/** Watch Later screen: [VideoListScreen] backed by [WatchLaterViewModel], with per-item remove. */
@Composable
fun WatchLaterScreen(
    viewModel: WatchLaterViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()

    VideoListScreen(
        title = stringResource(R.string.lib_watch_later),
        videos = videos,
        onVideoClick = onVideoClick,
        onVideoOptions = onVideoOptions,
        onRemove = viewModel::remove,
        onBack = onBack,
    )
}

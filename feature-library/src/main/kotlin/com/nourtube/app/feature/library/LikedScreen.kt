package com.nourtube.app.feature.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import androidx.compose.ui.res.stringResource

/** Liked Videos screen: [VideoListScreen] backed by [LikedViewModel], with per-item remove. */
@Composable
fun LikedScreen(
    viewModel: LikedViewModel = hiltViewModel(),
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onBack: () -> Unit,
) {
    val videos by viewModel.videos.collectAsStateWithLifecycle()

    VideoListScreen(
        title = stringResource(R.string.lib_liked_videos),
        videos = videos,
        onVideoClick = onVideoClick,
        onVideoOptions = onVideoOptions,
        onRemove = viewModel::remove,
        onBack = onBack,
    )
}

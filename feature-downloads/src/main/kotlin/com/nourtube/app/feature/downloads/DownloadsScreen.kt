package com.nourtube.app.feature.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.core.model.Video
import com.nourtube.app.vip.ui.LockedFeatureGate
import androidx.compose.ui.res.stringResource

@Composable
fun DownloadsScreen(
    onUpgradeClick: () -> Unit,
    onOpenManager: () -> Unit = {},
    viewModel: DownloadsViewModel = hiltViewModel(),
) {
    val unlocked by viewModel.downloadsUnlocked.collectAsStateWithLifecycle()
    val videos by viewModel.videos.collectAsStateWithLifecycle()
    val statusByKey by viewModel.downloadStatusByKey.collectAsStateWithLifecycle()

    Column(modifier = Modifier.padding(16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.dl_downloads), style = MaterialTheme.typography.titleLarge)
            // Round 21: jump to the unified Download Manager (all downloads + status + cancel/remove).
            TextButton(onClick = onOpenManager) { Text(stringResource(R.string.dl_manage)) }
        }
        LockedFeatureGate(unlocked = unlocked, onLockedClick = onUpgradeClick) {
            LazyColumn {
                items(videos, key = { it.id }) { video ->
                    DownloadListItem(
                        video = video,
                        videoStatus = statusByKey[downloadStatusKey(video.id, audioOnly = false)],
                        audioStatus = statusByKey[downloadStatusKey(video.id, audioOnly = true)],
                        onDownloadVideo = { viewModel.downloadVideo(video.id, video.title) },
                        onDownloadAudio = { viewModel.downloadAudio(video.id, video.title) },
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadListItem(
    video: Video,
    videoStatus: DownloadStatus?,
    audioStatus: DownloadStatus?,
    onDownloadVideo: () -> Unit,
    onDownloadAudio: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(video.title) },
        supportingContent = { Text(video.channelName) },
        trailingContent = {
            Row {
                DownloadActionButton(
                    label = stringResource(R.string.dl_kind_video),
                    status = videoStatus,
                    onClick = onDownloadVideo,
                )
                Spacer(modifier = Modifier.width(8.dp))
                DownloadActionButton(
                    label = stringResource(R.string.dl_kind_audio),
                    status = audioStatus,
                    onClick = onDownloadAudio,
                )
            }
        },
    )
}

@Composable
private fun DownloadActionButton(label: String, status: DownloadStatus?, onClick: () -> Unit) {
    when (status) {
        null -> TextButton(onClick = onClick) { Text(label) }
        is DownloadStatus.Queued ->
            TextButton(onClick = {}, enabled = false) { Text(stringResource(R.string.dl_status_queued)) }
        is DownloadStatus.Running -> TextButton(onClick = {}, enabled = false) {
            val percentText = status.fractionComplete
                ?.let { stringResource(R.string.dl_status_downloading_pct, (it * 100).toInt()) }
                ?: stringResource(R.string.dl_status_downloading)
            Text(percentText)
        }
        is DownloadStatus.Succeeded -> TextButton(onClick = onClick) { Text(stringResource(R.string.dl_status_saved)) }
        is DownloadStatus.Failed -> TextButton(onClick = onClick) { Text(stringResource(R.string.dl_retry)) }
    }
}

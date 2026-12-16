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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.ui.components.VideoCard
import androidx.compose.ui.res.stringResource

/**
 * Shared list UI reused by the History/Watch Later/Liked Videos screens: a back arrow + title
 * top row (with an optional extra [topBarAction], e.g. History's "Clear" button), then [videos]
 * as [VideoCard]s.
 *
 * [onRemove] is nullable rather than a required callback: History has no per-item removal in
 * [com.nourtube.app.library.api.WatchHistoryRepository] (only a wipe-everything `clear()`), so its
 * wrapper screen passes `null` here to omit the trailing remove icon entirely, surfacing "clear
 * everything" through [topBarAction] instead. Watch Later/Liked, which back onto
 * [com.nourtube.app.library.api.VideoListRepository.remove], pass a real callback.
 */
@Composable
fun VideoListScreen(
    title: String,
    videos: List<Video>,
    onVideoClick: (String) -> Unit,
    onVideoOptions: (Video) -> Unit,
    onRemove: ((String) -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    topBarAction: (@Composable () -> Unit)? = null,
) {
    LazyColumn(modifier = modifier.fillMaxSize()) {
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
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                )
                topBarAction?.invoke()
            }
        }
        if (videos.isEmpty()) {
            item {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(stringResource(R.string.lib_nothing_here_yet))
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
                    if (onRemove != null) {
                        IconButton(onClick = { onRemove(video.id) }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.lib_remove))
                        }
                    }
                }
            }
        }
    }
}

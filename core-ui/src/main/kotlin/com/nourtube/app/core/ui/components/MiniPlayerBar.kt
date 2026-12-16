package com.nourtube.app.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.compose.ui.res.stringResource
import com.nourtube.app.core.ui.R

/**
 * The in-app mini-player bar (Round 6 Task 6): a compact thumbnail + title/channel + play-pause +
 * close row, shown above the bottom nav while a video plays but the full player isn't open. A dumb,
 * stateless component -- all state (what's playing, play/pause) and actions come from the caller
 * (`:app`'s `MiniPlayerViewModel`), so `:core-ui` stays ignorant of the player session.
 *
 * The whole row (minus the two buttons) is [onClick]-able to reopen the full player. [channelName]
 * is hidden when blank (the extractor may not have resolved one), the same isBlank() discipline
 * [VideoCard] uses for its avatar.
 */
@Composable
fun MiniPlayerBar(
    title: String,
    channelName: String,
    thumbnailUrl: String,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayPause: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    // Unified NourTube design: a thin progress line + accent play/pause, matching the full players.
    progress: Float = 0f,
    accent: androidx.compose.ui.graphics.Color? = null,
) {
    Surface(
        tonalElevation = 2.dp,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth(),
    ) {
      Column {
        // Thin progress line at the very top of the bar (the consistent NourTube progress indicator).
        if (accent != null && progress > 0f) {
            androidx.compose.material3.LinearProgressIndicator(
                progress = { progress },
                color = accent,
                trackColor = accent.copy(alpha = 0.2f),
                modifier = Modifier.fillMaxWidth().height(2.dp),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // AsyncImage renders nothing for a blank/failed URL -- fine as a fallback for the rare
            // video whose derived thumbnail 404s.
            AsyncImage(
                model = thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(width = 64.dp, height = 36.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.titleSmall,
                )
                if (channelName.isNotBlank()) {
                    Text(
                        text = channelName,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onPlayPause) {
                Icon(
                    imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (isPlaying) R.string.cui_pause else R.string.cui_play),
                    tint = accent ?: androidx.compose.material3.LocalContentColor.current,
                )
            }
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.cui_close_mini_player))
            }
        }
      }
    }
}

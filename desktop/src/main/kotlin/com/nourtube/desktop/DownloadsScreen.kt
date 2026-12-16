package com.nourtube.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.awt.Desktop

/**
 * Downloads — the queue, like the phone's download manager. Items run one at a time with live
 * progress; each shows its state (Queued / Downloading n% / Completed / Failed / Cancelled) and can
 * be cancelled or removed. "Open folder" reveals the saved files.
 */
@Composable
fun DownloadsScreen() {
    val items = DownloadManager.items
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            Text("Downloads", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                runCatching { MediaFiles.downloads.mkdirs(); Desktop.getDesktop().open(MediaFiles.downloads) }
            }) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                Text("Open folder")
            }
            if (items.any { it.status == DownloadStatus.Completed || it.status == DownloadStatus.Failed || it.status == DownloadStatus.Cancelled }) {
                TextButton(onClick = { DownloadManager.clearFinished() }) { Text("Clear finished") }
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text(
                    "No downloads yet. Use the ⬇ button on a movie, episode or TikTok to add one here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.id }) { item -> DownloadRow(item) }
            }
        }
    }
}

@Composable
private fun DownloadRow(item: DownloadItem) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Text(statusLine(item), style = MaterialTheme.typography.labelSmall, color = statusColor(item))
                if (item.status == DownloadStatus.Running) {
                    LinearProgressIndicator(
                        progress = { item.progress / 100f },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
            }
            when (item.status) {
                DownloadStatus.Queued, DownloadStatus.Running ->
                    IconButton(onClick = { DownloadManager.cancel(item) }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel")
                    }
                else -> IconButton(onClick = { DownloadManager.remove(item) }) {
                    Icon(Icons.Filled.Close, contentDescription = "Remove")
                }
            }
        }
    }
}

@Composable
private fun statusLine(item: DownloadItem): String = when (item.status) {
    DownloadStatus.Queued -> "Queued"
    DownloadStatus.Running -> "Downloading… ${item.progress}%"
    DownloadStatus.Completed -> "Completed · ${item.target.name}"
    DownloadStatus.Failed -> "Failed (a live/HLS stream can't be saved directly)"
    DownloadStatus.Cancelled -> "Cancelled"
}

@Composable
private fun statusColor(item: DownloadItem) = when (item.status) {
    DownloadStatus.Completed -> MaterialTheme.colorScheme.tertiary
    DownloadStatus.Failed -> MaterialTheme.colorScheme.error
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

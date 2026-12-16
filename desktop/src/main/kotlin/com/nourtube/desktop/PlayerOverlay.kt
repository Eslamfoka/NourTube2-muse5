package com.nourtube.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * A full-screen player laid over Movies/Series. The VLCJ surface, a title bar, the shared
 * [PlayerControlBar] (−10s / play-pause / +10s / stop / seek), plus screenshot and download.
 */
@Composable
fun PlayerOverlay(url: String, title: String, vlcAvailable: Boolean, onClose: () -> Unit) {
    val controller = rememberVlcController()
    var status by remember { mutableStateOf<String?>(null) }

    // Stacked regions (title / video / controls) so nothing overlaps the native video surface, which
    // on Compose Desktop always renders above overlaid Compose content.
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = { FullscreenController.exit(); onClose() }) { Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White) }
            Text(title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        }

        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (vlcAvailable) {
                VlcVideo(url, Modifier.fillMaxSize(), controller)
            } else {
                Text("Video engine unavailable.", color = Color.White.copy(alpha = 0.7f), textAlign = TextAlign.Center, modifier = Modifier.padding(24.dp))
            }
        }

        status?.let {
            Text(
                it, color = Color.White, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
        PlayerControlBar(controller) {
            IconButton(enabled = vlcAvailable, onClick = {
                val file = MediaFiles.screenshotFile()
                status = if (controller.snapshot(file)) "Screenshot saved: ${file.name}" else "Screenshot failed"
            }) { Icon(Icons.Filled.PhotoCamera, contentDescription = "Screenshot", tint = Color.White) }
            IconButton(onClick = {
                DownloadManager.enqueue(title, url)
                status = "Added to Downloads"
            }) { Icon(Icons.Filled.Download, contentDescription = "Download", tint = Color.White) }
        }
    }
}

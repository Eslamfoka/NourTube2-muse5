package com.nourtube.app.iptv

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * The IPTV play queue — the list the user built with "Add to queue" across movies, series and live.
 * Tapping an item opens the player for it; each can be removed, and the whole queue cleared.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IptvQueueScreen(
    onBack: () -> Unit,
    onPlay: (IptvQueueItem) -> Unit,
) {
    val context = LocalContext.current
    val store = remember { IptvQueueStore(context) }
    val items by remember { store.flow() }.collectAsStateWithLifecycle(initialValue = store.all())

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.iptv_queue_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back),
                        )
                    }
                },
                actions = {
                    if (items.isNotEmpty()) {
                        TextButton(onClick = {
                            QueuePlaybackController.start(items, 0)
                            onPlay(items.first())
                        }) { Text(stringResource(R.string.iptv_queue_play_all)) }
                        TextButton(onClick = { store.clear() }) { Text(stringResource(R.string.iptv_queue_clear)) }
                    }
                },
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) {
                Text(
                    stringResource(R.string.iptv_queue_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                items(items, key = { it.kind + it.id }) { item ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clickable {
                            QueuePlaybackController.start(items, items.indexOf(item))
                            onPlay(item)
                        }.padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(iconFor(item.kind), contentDescription = null, modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(item.title.ifBlank { item.id }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            Text(
                                labelFor(item.kind),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { store.remove(item) }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.action_remove),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun iconFor(kind: String): ImageVector = when (kind) {
    "movie" -> Icons.Filled.Movie
    "series" -> Icons.Filled.Tv
    else -> Icons.Filled.LiveTv
}

/**
 * The kind line under a queue entry. Composable because the label is a string resource: the four
 * kinds are ours to name, so they follow the app language (see IptvLabels).
 */
@Composable
private fun labelFor(kind: String): String = when (kind) {
    "movie", "series", "live", "catchup" -> stringResource(iptvQueueKindLabelRes(kind))
    // An unknown kind is data, not a label of ours -- show it as-is rather than invent a translation.
    else -> kind
}

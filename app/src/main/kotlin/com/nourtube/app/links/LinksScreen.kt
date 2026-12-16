package com.nourtube.app.links

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.core.ui.components.formatVideoDuration
import com.nourtube.app.tiktok.TikTokVideo
import androidx.compose.ui.platform.LocalContext

/**
 * **Links & Shared** (v1.11.8): TikTok, Facebook, Instagram, X and other public links pasted or
 * shared into NourTube, plus local WhatsApp Status media.
 *
 * A list, not a swipe feed, and deliberately so: every row opens the **shared NourTube player** via
 * [onOpenInPlayer], which is the whole point of the section. Nothing here draws a player.
 */
@Composable
fun LinksScreen(
    viewModel: LinksViewModel = hiltViewModel(),
    snackbarHostState: SnackbarHostState,
    onOpenInPlayer: (String) -> Unit,
    sharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
) {
    val rows by viewModel.rows.collectAsStateWithLifecycle()
    val statusMedia by viewModel.statusMedia.collectAsStateWithLifecycle()
    val isResolving by viewModel.isResolving.collectAsStateWithLifecycle()
    val importResult by viewModel.importResult.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    // The Activity context, already wrapped in the app's language — snackbar text is resolved from
    // it because it is raised inside a LaunchedEffect, which is not a composable scope.
    val context = LocalContext.current
    var pasted by remember { mutableStateOf("") }
    // Download opens the quality sheet (all qualities, pause/resume in the Download Manager).
    var qualityFor by remember { mutableStateOf<com.nourtube.app.tiktok.TikTokVideo?>(null) }
    qualityFor?.let { item ->
        com.nourtube.app.feature.downloads.ytdlp.LinkQualitySheet(
            request = com.nourtube.app.feature.downloads.ytdlp.QualityRequest(
                pageUrl = item.webUrl,
                title = item.description.takeIf { it.isNotBlank() }?.take(120) ?: item.webUrl,
                directUrl = item.playUrl,
            ),
            onDismiss = { qualityFor = null },
        )
    }

    // A URL arriving from the Android share sheet resolves straight away -- the user already chose
    // NourTube, so making them tap again would be pointless.
    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            viewModel.resolveLink(sharedUrl)
            onSharedUrlConsumed()
        }
    }

    LaunchedEffect(Unit) { viewModel.loadWhatsAppStatus() }

    // v1.11.12: a link that was just shared or pasted opens and plays straight away. Consumed once
    // so returning to this list later does not re-open the player.
    val autoPlayId by viewModel.autoPlayId.collectAsStateWithLifecycle()
    LaunchedEffect(autoPlayId) {
        val id = autoPlayId ?: return@LaunchedEffect
        viewModel.autoPlayConsumed()
        onOpenInPlayer(id)
    }

    LaunchedEffect(importResult) {
        val result = importResult ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            when (result) {
                is LinkImportResult.Imported -> context.getString(R.string.links_added, result.title)
                is LinkImportResult.Failed -> result.message
            },
        )
        viewModel.importResultShown()
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                OutlinedTextField(
                    value = pasted,
                    onValueChange = { pasted = it },
                    label = { Text(stringResource(R.string.links_paste_label)) },
                    placeholder = { Text(stringResource(R.string.links_paste_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            clipboard.getText()?.text?.let { pasted = it }
                        },
                    ) { Text(stringResource(R.string.links_paste_from_clipboard)) }
                    Spacer(Modifier.width(4.dp))
                    TextButton(
                        onClick = {
                            viewModel.resolveLink(pasted)
                            pasted = ""
                        },
                        enabled = pasted.isNotBlank() && !isResolving,
                    ) { Text(stringResource(R.string.links_add)) }
                    if (isResolving) {
                        Spacer(Modifier.width(8.dp))
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    }
                }
                Text(
                    text = stringResource(R.string.links_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (rows.isEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.links_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        items(rows, key = { it.item.externalId() }) { row ->
            SharedMediaRowItem(
                row = row,
                // v1.11.9: re-resolves first if the saved Facebook/Instagram media URL has expired
                // (they are signed and last hours). A URL with no expiry, or one still valid, takes
                // the synchronous fast path inside and costs no request.
                onPlay = { coroutineScope.launch { onOpenInPlayer(viewModel.freshPlayerIdFor(row.item)) } },
                onQueue = { viewModel.addToQueue(row.item) },
                onDownload = { qualityFor = row.item },
                partialSupport = { viewModel.partialSupportFor(row.item) },
                onRemove = { viewModel.remove(row.item) },
                onMarkUnwatched = { viewModel.markUnwatched(row.item) },
                snackbarHostState = snackbarHostState,
            )
        }

        if (statusMedia.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.links_whatsapp_status),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
                )
                Text(
                    text = stringResource(R.string.links_whatsapp_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
                )
            }
            items(statusMedia, key = { "status-" + it.item.id }) { row ->
                SharedMediaRowItem(
                    row = row,
                    onPlay = { onOpenInPlayer(viewModel.playerIdFor(row.item)) },
                    onQueue = { viewModel.addToQueue(row.item) },
                    onDownload = null, // already on the device; downloading it again is meaningless
                    partialSupport = { viewModel.partialSupportFor(row.item) },
                    onRemove = null,
                    onMarkUnwatched = { viewModel.markUnwatched(row.item) },
                    snackbarHostState = snackbarHostState,
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun SharedMediaRowItem(
    row: SharedMediaRow,
    onPlay: () -> Unit,
    onQueue: () -> Unit,
    onDownload: (() -> Unit)?,
    partialSupport: () -> PartialSupport,
    onRemove: (() -> Unit)?,
    onMarkUnwatched: () -> Unit,
    snackbarHostState: SnackbarHostState,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var pendingMessage by remember { mutableStateOf<String?>(null) }
    // Same reason as in LinksScreen: this row's messages are set from click handlers.
    val context = LocalContext.current
    // Cast to TV: the picker for THIS row, so the device list appears where it was asked for.
    var showCastSheet by remember { mutableStateOf(false) }
    if (showCastSheet) {
        com.nourtube.app.cast.CastDeviceSheet(
            streamUrl = row.item.playUrl,
            title = row.item.description.ifBlank { row.source.label },
            onDismiss = { showCastSheet = false },
        )
    }

    LaunchedEffect(pendingMessage) {
        val message = pendingMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        pendingMessage = null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 120.dp, height = 68.dp).clip(RoundedCornerShape(6.dp))) {
            AsyncImage(
                model = row.item.coverUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
            row.item.durationSeconds?.takeIf { it > 0 }?.let { seconds ->
                Text(
                    text = formatVideoDuration(seconds),
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = row.item.description.ifBlank {
                    // The SOURCE name is a brand ("TikTok", "Facebook") and stays as it is; only
                    // the word around it is ours to translate.
                    stringResource(R.string.links_source_video, row.source.label)
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = row.source.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Same badge vocabulary as the subscriptions feed, so the two read consistently.
                when {
                    row.isWatched -> Badge(stringResource(R.string.links_badge_watched), Color(0xFF616161))
                    row.isNew -> Badge(stringResource(R.string.links_badge_new), Color(0xFFD32F2F))
                    else -> Badge(stringResource(R.string.links_badge_unwatched), Color(0xFF1565C0))
                }
                if (row.isDownloading) {
                    Text(
                        text = stringResource(R.string.links_downloading),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        IconButton(onClick = onQueue) {
            Icon(Icons.Filled.PlaylistAdd, contentDescription = stringResource(R.string.links_add_to_queue))
        }
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.links_more))
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                if (onDownload != null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (row.isDownloading) {
                                        R.string.links_already_downloading
                                    } else {
                                        R.string.links_download
                                    },
                                ),
                            )
                        },
                        enabled = !row.isDownloading,
                        onClick = {
                            onDownload()
                            menuOpen = false
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.links_download_part)) },
                        onClick = {
                            menuOpen = false
                            // Explains itself rather than sitting greyed out with no reason -- the
                            // owner asked for partial download to say clearly when it can't work.
                            pendingMessage = when (val support = partialSupport()) {
                                is PartialSupport.Supported ->
                                    context.getString(R.string.links_download_part_hint)
                                is PartialSupport.Unsupported -> support.reason
                            }
                        },
                    )
                }
                // Cast to TV. Offered here first because these rows already hold a direct media URL
                // -- a resolved fbcdn/tiktokcdn MP4 -- which is exactly what a renderer wants, and
                // what TVs handle most reliably.
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.cast_to_tv)) },
                    leadingIcon = { Icon(Icons.Filled.Cast, contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        showCastSheet = true
                    },
                )
                if (row.isWatched) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.links_mark_unwatched)) },
                        onClick = {
                            onMarkUnwatched()
                            menuOpen = false
                        },
                    )
                }
                if (onRemove != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.links_remove)) },
                        leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
                        onClick = {
                            onRemove()
                            menuOpen = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun Badge(label: String, color: Color) {
    Text(
        text = label,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .background(color, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}

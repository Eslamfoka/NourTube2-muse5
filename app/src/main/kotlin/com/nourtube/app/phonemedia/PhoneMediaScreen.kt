package com.nourtube.app.phonemedia

import android.Manifest
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nourtube.app.R
import com.nourtube.app.core.ui.components.formatVideoDuration
import java.text.DateFormat
import java.util.Date

/**
 * Library › On this phone (v1.16.0): the phone's videos and audio, by folder, newest first, with
 * search by name. Tapping a file opens it in NourTube's own player via [onOpenPlayer]; ⋮ or a
 * long-press offers Play next / Add to queue; a folder has Play all and Shuffle.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhoneMediaScreen(
    onOpenPlayer: (String) -> Unit,
    onBack: () -> Unit,
    onStartPlayAll: (String) -> Unit = onOpenPlayer,
    viewModel: PhoneMediaViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // Coming back from the "All files access" settings screen: re-check and load.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else viewModel.refresh()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        viewModel.refresh()
    }

    BackHandler(enabled = state.isSearching || state.openFolderPath != null) { viewModel.back() }

    val addedToQueue = stringResource(R.string.phone_media_added_to_queue)
    val willPlayNext = stringResource(R.string.phone_media_will_play_next)
    val rootName = stringResource(R.string.phone_media_internal_storage)
    fun folderLabel(name: String) = name.ifBlank { rootName }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Text(
                    text = state.openFolder?.let { folderLabel(it.name) } ?: stringResource(R.string.phone_media_title),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            navigationIcon = {
                IconButton(onClick = { if (!viewModel.back()) onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.phone_media_back))
                }
            },
        )

        if (!state.hasAccess && !state.isLoading) {
            AccessCard(onGrant = {
                if (viewModel.usesSettingsScreenForAccess) {
                    runCatching { context.startActivity(viewModel.allFilesAccessIntent()) }
                } else {
                    permissionLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            })
            return@Column
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            placeholder = { Text(stringResource(R.string.phone_media_search_hint)) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { viewModel.setQuery("") }) {
                        Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.phone_media_clear_search))
                    }
                }
            },
            singleLine = true,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChoice(state.filter, PhoneMediaFilter.All, R.string.phone_media_filter_all, viewModel::setFilter)
            FilterChoice(state.filter, PhoneMediaFilter.Video, R.string.phone_media_filter_video, viewModel::setFilter)
            FilterChoice(state.filter, PhoneMediaFilter.Audio, R.string.phone_media_filter_audio, viewModel::setFilter)
        }

        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.isSearching || state.openFolderPath != null -> {
                val folder = state.openFolder
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    if (!state.isSearching && folder != null && folder.items.isNotEmpty()) {
                        item(key = "actions") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Button(onClick = { viewModel.playAll(folder.items, shuffle = false)?.let(onStartPlayAll) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.phone_media_play_all))
                                }
                                OutlinedButton(onClick = { viewModel.playAll(folder.items, shuffle = true)?.let(onStartPlayAll) }) {
                                    Icon(Icons.Filled.Shuffle, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.phone_media_shuffle))
                                }
                            }
                        }
                    }
                    if (state.files.isEmpty()) {
                        item(key = "empty") {
                            EmptyText(
                                if (state.isSearching) stringResource(R.string.phone_media_no_results, state.query.trim())
                                else stringResource(R.string.phone_media_empty),
                            )
                        }
                    }
                    items(state.files, key = { it.uri }) { item ->
                        MediaFileRow(
                            item = item,
                            folderLabel = if (state.isSearching) folderLabel(item.folderName) else null,
                            loadThumbnail = viewModel::thumbnail,
                            onPlay = { onOpenPlayer(viewModel.playerIdFor(item)) },
                            onPlayNext = {
                                viewModel.playNext(item)
                                Toast.makeText(context, willPlayNext, Toast.LENGTH_SHORT).show()
                            },
                            onAddToQueue = {
                                viewModel.addToQueue(item)
                                Toast.makeText(context, addedToQueue, Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
            else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                if (state.folders.isEmpty()) {
                    item(key = "empty") { EmptyText(stringResource(R.string.phone_media_empty)) }
                }
                items(state.folders, key = { it.path }) { folder ->
                    ListItem(
                        headlineContent = { Text(folderLabel(folder.name), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        supportingContent = { Text(stringResource(R.string.phone_media_folder_count, folder.items.size)) },
                        leadingContent = { Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.combinedClickableCompat(onClick = { viewModel.openFolder(folder.path) }),
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChoice(current: PhoneMediaFilter, value: PhoneMediaFilter, label: Int, onSelect: (PhoneMediaFilter) -> Unit) {
    FilterChip(selected = current == value, onClick = { onSelect(value) }, label = { Text(stringResource(label)) })
}

@Composable
private fun AccessCard(onGrant: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(56.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.phone_media_access_title), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.phone_media_access_body), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onGrant) { Text(stringResource(R.string.phone_media_grant)) }
    }
}

@Composable
private fun EmptyText(text: String) {
    Text(
        text = text,
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun MediaFileRow(
    item: PhoneMediaItem,
    folderLabel: String?,
    loadThumbnail: suspend (PhoneMediaItem) -> android.graphics.Bitmap?,
    onPlay: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val thumbnail by produceState<android.graphics.Bitmap?>(null, item.uri) { value = loadThumbnail(item) }
    val details = remember(item, folderLabel) {
        listOfNotNull(
            item.durationMs.takeIf { it > 0 }?.let { formatVideoDuration((it / 1000).toInt()) },
            Formatter.formatShortFileSize(context, item.sizeBytes),
            item.modifiedAtMillis.takeIf { it > 0 }?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) },
            folderLabel,
        ).joinToString(" · ")
    }
    ListItem(
        headlineContent = { Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text(details, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingContent = {
            Box(
                modifier = Modifier
                    .size(width = 96.dp, height = 56.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = thumbnail
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        if (item.isAudio) Icons.Filled.Audiotrack else Icons.Filled.Movie,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        trailingContent = {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.phone_media_more))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.phone_media_play_next)) },
                        onClick = { menuOpen = false; onPlayNext() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.phone_media_add_to_queue)) },
                        onClick = { menuOpen = false; onAddToQueue() },
                    )
                }
            }
        },
        modifier = Modifier.combinedClickableCompat(onClick = onPlay, onLongClick = { menuOpen = true }),
    )
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(onClick: () -> Unit, onLongClick: (() -> Unit)? = null): Modifier =
    combinedClickable(onClick = onClick, onLongClick = onLongClick)

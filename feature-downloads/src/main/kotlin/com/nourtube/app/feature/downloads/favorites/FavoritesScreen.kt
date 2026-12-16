package com.nourtube.app.feature.downloads.favorites

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import android.widget.Toast
import coil3.compose.AsyncImage
import com.nourtube.app.feature.downloads.R
import com.nourtube.app.feature.downloads.matchesSearch
import com.nourtube.app.feature.downloads.ytdlp.LinkDownloadQueue
import com.nourtube.app.feature.downloads.ytdlp.formatBytes
import com.nourtube.app.feature.downloads.ytdlp.messageRes
import com.nourtube.app.feature.downloads.ytdlp.qualityRowLabel
import com.nourtube.app.ytdlp.QualityOption
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class FavoritesViewModel @Inject constructor(
    private val favorites: Favorites,
    private val downloads: LinkDownloadQueue,
) : ViewModel() {
    val query = MutableStateFlow("")

    val items: StateFlow<List<FavoriteItem>> = combine(favorites.items, query) { list, q ->
        list.filter { matchesSearch(it.title ?: it.url, q) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun download(item: FavoriteItem, option: QualityOption) {
        downloads.enqueue(item.toMedia(), option)
    }

    fun retry(id: String) = favorites.retry(id)
    fun remove(id: String) = favorites.remove(id)
    fun removeAll() = favorites.removeAll()
}

/** Saved links. Tap one to pick a quality and download it. */
@Composable
fun FavoritesScreen(
    onBack: () -> Unit,
    viewModel: FavoritesViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var picking by remember { mutableStateOf<FavoriteItem?>(null) }
    var confirmRemove by remember { mutableStateOf<FavoriteItem?>(null) }
    var confirmRemoveAll by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.dl_back)) }
            Text(
                stringResource(R.string.fav_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                showSearch = !showSearch
                if (!showSearch) viewModel.query.value = ""
            }) { Icon(Icons.Filled.Search, stringResource(R.string.dlm_search)) }
            IconButton(onClick = { confirmRemoveAll = true }, enabled = items.isNotEmpty()) {
                Icon(Icons.Filled.DeleteSweep, stringResource(R.string.fav_remove_all))
            }
        }
        if (showSearch) {
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.query.value = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.fav_search_hint)) },
            )
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (query.isBlank()) R.string.fav_empty else R.string.dlm_no_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item ->
                    FavoriteRow(
                        item = item,
                        onOpen = {
                            when (item.state) {
                                FavoriteItem.State.READY -> picking = item
                                FavoriteItem.State.FAILED -> viewModel.retry(item.id)
                                FavoriteItem.State.PROCESSING -> Unit
                            }
                        },
                        onRemove = { confirmRemove = item },
                    )
                }
            }
        }
    }

    picking?.let { item ->
        AlertDialog(
            onDismissRequest = { picking = null },
            title = { Text(item.title ?: item.url, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    item.options.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                viewModel.download(item, option)
                                picking = null
                                Toast.makeText(context, context.getString(R.string.ytdl_download_started, option.label), Toast.LENGTH_SHORT).show()
                            }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (option.kind == QualityOption.Kind.AUDIO) Icons.Filled.MusicNote else Icons.Filled.Videocam,
                                null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(qualityRowLabel(option), Modifier.weight(1f))
                            formatBytes(option.estimatedBytes)?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { picking = null }) { Text(stringResource(R.string.dl_cancel)) } },
        )
    }

    confirmRemove?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text(stringResource(R.string.fav_remove_q)) },
            text = { Text(item.title ?: item.url) },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(item.id); confirmRemove = null }) { Text(stringResource(R.string.dl_remove)) }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = null }) { Text(stringResource(R.string.dl_cancel)) } },
        )
    }

    if (confirmRemoveAll) {
        AlertDialog(
            onDismissRequest = { confirmRemoveAll = false },
            title = { Text(stringResource(R.string.fav_remove_all_q)) },
            text = { Text(stringResource(R.string.fav_remove_all_msg)) },
            confirmButton = {
                TextButton(onClick = { viewModel.removeAll(); confirmRemoveAll = false }) { Text(stringResource(R.string.fav_remove_all)) }
            },
            dismissButton = { TextButton(onClick = { confirmRemoveAll = false }) { Text(stringResource(R.string.dl_cancel)) } },
        )
    }
}

@Composable
private fun FavoriteRow(item: FavoriteItem, onOpen: () -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            if (item.thumbnailUrl != null) {
                AsyncImage(item.thumbnailUrl, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (item.state == FavoriteItem.State.PROCESSING) {
                CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title ?: item.url, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val sub = when (item.state) {
                FavoriteItem.State.PROCESSING -> stringResource(R.string.fav_processing)
                FavoriteItem.State.FAILED -> stringResource(item.failure?.messageRes() ?: R.string.ytdl_err_unknown) + " · " + stringResource(R.string.fav_tap_retry)
                FavoriteItem.State.READY -> listOfNotNull(
                    item.site,
                    item.options.mapNotNull { it.height }.maxOrNull()?.let { stringResource(R.string.fav_up_to, it) },
                ).joinToString(" · ")
            }
            Text(
                sub,
                style = MaterialTheme.typography.labelSmall,
                color = if (item.state == FavoriteItem.State.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (item.state == FavoriteItem.State.READY) {
            IconButton(onClick = onOpen) { Icon(Icons.Filled.Download, stringResource(R.string.ytdl_download)) }
        }
        IconButton(onClick = onRemove) { Icon(Icons.Filled.Close, stringResource(R.string.dl_remove)) }
    }
}

package com.nourtube.app.feature.downloads.ytdlp

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.feature.downloads.R
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpFailure

/**
 * "Download from a link": paste or share any public video link, see its qualities, and tap one to download.
 * Downloads go through [YtDlpDownloadWorker] and show up in the Download Manager.
 *
 * [sharedText] is the text from a share sheet or another screen (it may contain more than the link).
 * It is analyzed straight away.
 */
@Composable
fun AnalyzeLinkScreen(
    onBack: () -> Unit,
    onOpenManager: () -> Unit,
    sharedText: String? = null,
    viewModel: AnalyzeLinkViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val engineUpdating by viewModel.engineUpdating.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(sharedText) { sharedText?.takeIf { it.isNotBlank() }?.let(viewModel::analyzeShared) }
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            if (event is AnalyzeEvent.DownloadStarted) {
                val result = snackbar.showSnackbar(
                    message = context.getString(R.string.ytdl_download_started, event.label),
                    actionLabel = context.getString(R.string.dl_cancel),
                    duration = androidx.compose.material3.SnackbarDuration.Long,
                )
                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) viewModel.cancelDownload(event.key)
                return@collect
            }
            val text = when (event) {
                is AnalyzeEvent.EngineUpdated -> event.version?.let { context.getString(R.string.ytdl_engine_updated, it) }
                    ?: context.getString(R.string.ytdl_engine_current)
                AnalyzeEvent.EngineUpdateFailed -> context.getString(R.string.ytdl_engine_update_failed)
                AnalyzeEvent.FavoriteAdded -> context.getString(R.string.fav_added)
                AnalyzeEvent.FavoriteAlready -> context.getString(R.string.fav_already)
                is AnalyzeEvent.DownloadStarted -> return@collect // handled above, with its Cancel action
            }
            snackbar.showSnackbar(text)
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.dl_back)) }
                Text(
                    stringResource(R.string.ytdl_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenManager) { Text(stringResource(R.string.dl_manage)) }
            }

            Column(Modifier.padding(horizontal = 16.dp)) {
                OutlinedTextField(
                    value = state.input,
                    onValueChange = viewModel::onInputChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.ytdl_hint)) },
                    trailingIcon = {
                        IconButton(onClick = {
                            clipboardText(context)?.let { viewModel.analyzeShared(it) }
                        }) { Icon(Icons.Filled.ContentPaste, stringResource(R.string.ytdl_paste)) }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = viewModel::analyze,
                    enabled = state.input.isNotBlank() && state.phase !is AnalyzeUiState.Phase.Analyzing,
                    modifier = Modifier.fillMaxWidth(),
                    // The app theme sets only `primary` (NOUR red); Material's default onPrimary is a
                    // dark purple that reads as blue on red. White is the readable choice here.
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(contentColor = androidx.compose.ui.graphics.Color.White),
                ) { Text(stringResource(R.string.ytdl_analyze)) }
            }

            Spacer(Modifier.height(12.dp))
            when (val phase = state.phase) {
                AnalyzeUiState.Phase.Idle -> IdleHint()
                AnalyzeUiState.Phase.Analyzing -> Analyzing(engineUpdating)
                is AnalyzeUiState.Phase.Ready -> ReadyList(phase.media, viewModel::download, viewModel::addToFavorites)
                is AnalyzeUiState.Phase.Error -> ErrorCard(
                    failure = phase.failure,
                    detail = phase.detail,
                    updating = state.updatingEngine,
                    onRetry = viewModel::analyze,
                    onUpdateEngine = viewModel::updateEngine,
                )
            }
        }
    }
}

@Composable
private fun IdleHint() {
    Text(
        stringResource(R.string.ytdl_idle_hint),
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Analyzing(engineUpdating: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            stringResource(if (engineUpdating) R.string.ytdl_engine_updating else R.string.ytdl_analyzing),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun ReadyList(media: AnalyzedMedia, onDownload: (QualityOption) -> Unit, onFavorite: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                if (media.thumbnailUrl != null) {
                    AsyncImage(
                        model = media.thumbnailUrl,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Text(media.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(media.site, media.uploader, media.durationSeconds?.let(::formatDuration)).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = onFavorite, modifier = Modifier.padding(top = 8.dp)) {
                    Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.fav_add))
                }
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.ytdl_pick_quality), style = MaterialTheme.typography.labelLarge)
            }
        }
        items(media.options, key = { it.label + it.formatSelector }) { option ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onDownload(option) }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    if (option.kind == QualityOption.Kind.AUDIO) Icons.Filled.MusicNote else Icons.Filled.Videocam,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(qualityRowLabel(option), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    formatBytes(option.estimatedBytes)?.let {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(Icons.Filled.Download, stringResource(R.string.ytdl_download))
            }
        }
    }
}

@Composable
private fun ErrorCard(
    failure: YtDlpFailure,
    detail: String?,
    updating: Boolean,
    onRetry: () -> Unit,
    onUpdateEngine: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(failure.messageRes()), style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.dl_retry)) }
                if (failure.suggestsEngineUpdate()) {
                    OutlinedButton(onClick = onUpdateEngine, enabled = !updating) {
                        if (updating) {
                            Box(Modifier.size(16.dp)) { CircularProgressIndicator(strokeWidth = 2.dp) }
                        } else {
                            Text(stringResource(R.string.ytdl_update_engine))
                        }
                    }
                }
                if (!detail.isNullOrBlank()) {
                    TextButton(onClick = { clipboard.setText(AnnotatedString(detail)) }) {
                        Text(stringResource(R.string.ytdl_copy_details))
                    }
                }
            }
        }
    }
}

/** Failures that a newer yt-dlp often fixes, because the site changed under it. */
private fun YtDlpFailure.suggestsEngineUpdate(): Boolean = when (this) {
    YtDlpFailure.FORBIDDEN, YtDlpFailure.NO_VIDEO, YtDlpFailure.UNKNOWN, YtDlpFailure.BOT_CHECK,
    YtDlpFailure.FORMAT_UNAVAILABLE, YtDlpFailure.UNSUPPORTED_URL -> true
    else -> false
}

private fun clipboardText(context: Context): String? {
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return null
    return clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
}

private fun formatDuration(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

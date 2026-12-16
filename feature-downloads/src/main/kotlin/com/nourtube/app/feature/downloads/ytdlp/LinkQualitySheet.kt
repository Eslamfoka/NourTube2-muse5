package com.nourtube.app.feature.downloads.ytdlp

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.nourtube.app.feature.downloads.DownloadKind
import com.nourtube.app.feature.downloads.R
import com.nourtube.app.ytdlp.AnalyzedMedia
import com.nourtube.app.ytdlp.QualityOption
import com.nourtube.app.ytdlp.YtDlpException
import com.nourtube.app.ytdlp.YtDlpFailure
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What the sheet is downloading. [directUrl] is a known media file to fall back on (TikTok's play URL). */
data class QualityRequest(
    val pageUrl: String,
    val title: String,
    val directUrl: String? = null,
    val userAgent: String? = null,
    /** Start right away when there is only one quality (IPTV movies usually have one). */
    val startIfSingle: Boolean = false,
    val kind: DownloadKind = DownloadKind.VIDEO,
)

sealed interface QualitySheetState {
    data object Loading : QualitySheetState
    data class Ready(val media: AnalyzedMedia) : QualitySheetState
    /** Nothing could be read, but there is a direct file to download as-is. */
    data class DirectOnly(val failure: YtDlpFailure) : QualitySheetState
    data class Failed(val failure: YtDlpFailure) : QualitySheetState
    data object Started : QualitySheetState
}

@HiltViewModel
class LinkQualityViewModel @Inject constructor(
    private val analyzer: LinkAnalyzer,
    private val downloads: YtDlpDownloads,
) : ViewModel() {
    private val _state = MutableStateFlow<QualitySheetState>(QualitySheetState.Loading)
    val state: StateFlow<QualitySheetState> = _state.asStateFlow()
    private var request: QualityRequest? = null

    fun load(req: QualityRequest) {
        if (request == req) return
        request = req
        // The media file itself is already known and there is nothing to choose (a pasted video in
        // the player): start at once instead of making yt-dlp re-read a single file (slow).
        if (req.startIfSingle && req.directUrl != null && req.directUrl == req.pageUrl) {
            downloadDirect()
            return
        }
        _state.value = QualitySheetState.Loading
        viewModelScope.launch {
            _state.value = try {
                val media = analyzer.analyze(req.pageUrl, req.userAgent)
                // IPTV streams are named by number ("12345.mkv"): the movie/episode name is the real title.
                val useOurTitle = req.kind == DownloadKind.STREAM || media.title == req.pageUrl
                val withTitle = if (useOurTitle) media.copy(title = req.title) else media
                if (req.startIfSingle && withTitle.options.count { it.kind == QualityOption.Kind.VIDEO } <= 1) {
                    startDirectOrBest(req, withTitle)
                } else {
                    QualitySheetState.Ready(withTitle)
                }
            } catch (e: YtDlpException) {
                if (req.directUrl != null) QualitySheetState.DirectOnly(e.failure) else QualitySheetState.Failed(e.failure)
            }
        }
    }

    fun pick(option: QualityOption) {
        val req = request ?: return
        val media = (state.value as? QualitySheetState.Ready)?.media ?: return
        downloads.enqueue(media, option, req.userAgent)
        _state.value = QualitySheetState.Started
    }

    fun downloadDirect() {
        val req = request ?: return
        downloads.enqueueDirect(req.directUrl ?: req.pageUrl, req.title, req.userAgent, req.kind)
        _state.value = QualitySheetState.Started
    }

    private fun startDirectOrBest(req: QualityRequest, media: AnalyzedMedia): QualitySheetState {
        val best = media.options.firstOrNull { it.kind == QualityOption.Kind.VIDEO }
        if (best != null) downloads.enqueue(media.copy(title = req.title), best, req.userAgent)
        else downloads.enqueueDirect(req.directUrl ?: req.pageUrl, req.title, req.userAgent, req.kind)
        return QualitySheetState.Started
    }
}

/**
 * "Download" from anywhere in NourTube (TikTok feed, Links & Shared, IPTV): a sheet with the
 * qualities of [request]. The download then runs in the Download Manager (pause/resume, speed limit…).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkQualitySheet(
    request: QualityRequest,
    onDismiss: () -> Unit,
    viewModel: LinkQualityViewModel = hiltViewModel(key = "quality:" + request.pageUrl),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(request) { viewModel.load(request) }
    LaunchedEffect(state) {
        if (state is QualitySheetState.Started) {
            Toast.makeText(context, context.getString(R.string.qs_started), Toast.LENGTH_SHORT).show()
            onDismiss()
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 16.dp).navigationBarsPadding()) {
            Text(
                (state as? QualitySheetState.Ready)?.media?.title ?: request.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.padding(4.dp))
            when (val s = state) {
                QualitySheetState.Loading, QualitySheetState.Started -> Row(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(stringResource(R.string.ytdl_analyzing))
                }
                is QualitySheetState.Ready -> s.media.options.forEach { option ->
                    QualityRow(option) { viewModel.pick(option) }
                }
                is QualitySheetState.DirectOnly -> {
                    Text(stringResource(R.string.qs_direct_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = viewModel::downloadDirect, modifier = Modifier.padding(top = 12.dp)) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.qs_original))
                    }
                }
                is QualitySheetState.Failed -> Text(stringResource(s.failure.messageRes()), modifier = Modifier.padding(vertical = 16.dp))
            }
        }
    }
}

@Composable
private fun QualityRow(option: QualityOption, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (option.kind == QualityOption.Kind.AUDIO) Icons.Filled.MusicNote else Icons.Filled.Videocam,
            null,
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Text(qualityRowLabel(option), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
        formatBytes(option.estimatedBytes)?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.Filled.Download, stringResource(R.string.ytdl_download))
    }
}

package com.nourtube.app.feature.downloads

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkManager
import com.nourtube.app.feature.downloads.ytdlp.LinkDownloadSettings
import com.nourtube.app.feature.downloads.ytdlp.LinkJob
import com.nourtube.app.feature.downloads.ytdlp.LinkJobStore
import com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloads
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject

/** One download as the card shows it. */
data class DownloadCardState(val job: LinkJob, val status: DownloadStatus)

/**
 * The newest link-download job for [sourceUrl] (an IPTV movie's stream URL…), with its live status.
 * Unfinished jobs win over saved ones, so a re-download is the one shown.
 */
fun pickJobFor(jobs: Collection<LinkJob>, sourceUrl: String): LinkJob? {
    val matching = jobs.filter { it.sourceUrl == sourceUrl }
    return matching.firstOrNull { it.savedUri == null } ?: matching.firstOrNull()
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DownloadCardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: LinkJobStore,
    private val links: YtDlpDownloads,
    val settings: LinkDownloadSettings,
) : ViewModel() {

    fun observe(sourceUrl: String): Flow<DownloadCardState?> =
        store.jobs.map { pickJobFor(it.values, sourceUrl) }
            .distinctUntilChanged()
            .flatMapLatest { job ->
                if (job == null || job.workId.isBlank()) {
                    flowOf(null)
                } else {
                    WorkManager.getInstance(context).getWorkInfoByIdFlow(UUID.fromString(job.workId))
                        .map { DownloadCardState(job, it.toStatus()) }
                }
            }

    fun act(job: LinkJob, action: RowAction) {
        when (action) {
            RowAction.PAUSE -> links.pause(job.key)
            RowAction.RESUME, RowAction.RETRY -> links.resume(job.key)
            RowAction.CANCEL -> links.cancel(job.key)
            RowAction.REMOVE -> links.forget(job.key)
            RowAction.DELETE_FILE -> if (!links.deleteFromDevice(job.key)) toast(R.string.dlm_delete_failed)
            RowAction.OPEN -> job.savedUri?.let { open(Uri.parse(it)) }
            RowAction.OPEN_FOLDER -> job.savedUri?.let { openFolder(Uri.parse(it)) }
            RowAction.SHARE -> job.savedUri?.let { share(Uri.parse(it)) }
        }
    }

    private fun share(uri: Uri) {
        if (!SavedFileActions.canRead(context, uri)) {
            toast(R.string.dlm_open_failed)
            return
        }
        SavedFileActions.share(context, uri)
    }

    private fun openFolder(uri: Uri) {
        if (!SavedFileActions.openFolder(context, uri, settings.folderUri.value)) {
            val label = SavedFileActions.folderLabel(context, uri, settings.folderUri.value)
            if (label != null) {
                Toast.makeText(context, context.getString(R.string.dlm_folder_failed, label), Toast.LENGTH_SHORT).show()
            } else {
                toast(R.string.dlm_open_failed)
            }
        }
    }

    private fun open(uri: Uri) {
        // Same crash fix as DownloadManagerViewModel.openFile: a saved MediaStore URI we can no
        // longer read makes startActivity throw SecurityException, not ActivityNotFoundException.
        val readable = runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { } != null
        }.getOrDefault(false)
        if (!readable) {
            toast(R.string.dlm_open_failed)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, context.contentResolver.getType(uri) ?: "video/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.dlm_open_failed)
        } catch (e: SecurityException) {
            toast(R.string.dlm_open_failed)
        }
    }

    private fun toast(res: Int) = Toast.makeText(context, context.getString(res), Toast.LENGTH_SHORT).show()
}

/**
 * A Download Manager row for one item, shown where the item lives (an IPTV movie page…):
 * status and percent, a progress bar, and Pause / Resume / Cancel / Open, plus a way into the
 * full Download Manager. Shows [whenNone] (normally the Download button) while there is no job.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadControlCard(
    sourceUrl: String,
    onOpenManager: () -> Unit,
    modifier: Modifier = Modifier,
    whenNone: @Composable () -> Unit,
    viewModel: DownloadCardViewModel = hiltViewModel(key = "card:$sourceUrl"),
) {
    val flow = remember(sourceUrl) { viewModel.observe(sourceUrl) }
    val state by flow.collectAsStateWithLifecycle(initialValue = null)
    val wifiOnly by viewModel.settings.wifiOnly.collectAsStateWithLifecycle()
    val current = state
    if (current == null) {
        whenNone()
        return
    }
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(0x33FFFFFF), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(
            statusLabel(current.status, current.job, wifiOnly),
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
        )
        val running = current.status as? DownloadStatus.Running
        if (running != null && !current.job.paused) {
            val fraction = running.fractionComplete
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) {
            rowActions(current.status, current.job)
                .filter { it != RowAction.REMOVE && it != RowAction.DELETE_FILE }
                .forEach { action ->
                    TextButton(onClick = { viewModel.act(current.job, action) }) { Text(actionLabel(action)) }
                }
            TextButton(onClick = onOpenManager) { Text(stringResource(R.string.dl_manage)) }
        }
    }
}

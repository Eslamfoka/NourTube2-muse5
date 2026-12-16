package com.nourtube.app.feature.downloads

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.nourtube.app.core.common.cleanProviderName
import com.nourtube.app.feature.downloads.ytdlp.LinkDownloadSettings
import com.nourtube.app.feature.downloads.ytdlp.LinkJob
import com.nourtube.app.feature.downloads.ytdlp.LinkJobStore
import com.nourtube.app.feature.downloads.ytdlp.SPEED_LIMIT_CHOICES
import com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloadWorker
import com.nourtube.app.feature.downloads.ytdlp.YtDlpDownloads
import com.nourtube.app.feature.downloads.ytdlp.messageRes
import com.nourtube.app.feature.downloads.ytdlp.speedLimitLabel
import com.nourtube.app.feature.downloads.ytdlp.ytDlpFailureOrNull
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.util.UUID
import javax.inject.Inject

/**
 * A registry entry with its LIVE WorkManager status (Round 21 Download Manager). [job] is set for
 * link downloads, which can pause, resume, retry, open and delete their file.
 */
data class DownloadManagerItem(
    val entry: DownloadEntry,
    val status: DownloadStatus,
    val job: LinkJob? = null,
)

/**
 * Backs the unified Download Manager: the persistent [DownloadRegistry] joined with each job's live
 * [WorkManager] status and, for link downloads, its [LinkJob]. One list shows every download
 * (YouTube / IPTV / external / any link) with real-time progress.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DownloadManagerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val registry: DownloadRegistry,
    private val jobs: LinkJobStore,
    private val links: YtDlpDownloads,
    val settings: LinkDownloadSettings,
    private val bubble: com.nourtube.app.feature.downloads.ytdlp.FloatingBubbleControl,
) : ViewModel() {

    /** Turns the floating bubble on or off. Returns false when the overlay permission is still missing. */
    fun setBubble(on: Boolean): Boolean {
        if (on && !bubble.canDrawOverlays()) return false
        settings.setBubbleEnabled(on)
        if (on) bubble.start() else bubble.stop()
        return true
    }

    private val workManager get() = WorkManager.getInstance(context)

    val query = MutableStateFlow("")

    private val allItems: StateFlow<List<DownloadManagerItem>> = registry.entries.flatMapLatest { entries ->
        if (entries.isEmpty()) {
            flowOf(emptyList())
        } else {
            // One WorkInfo flow per entry, combined into a single list that re-emits on any change.
            combine(
                combine(
                    entries.map { entry ->
                        workManager.getWorkInfoByIdFlow(UUID.fromString(entry.workId))
                            .map { info -> entry to info.toStatus() }
                    },
                ) { it.toList() },
                jobs.jobs,
            ) { rows, jobMap ->
                val byWorkId = jobMap.values.associateBy { it.workId }
                rows.map { (entry, status) -> DownloadManagerItem(entry, status, byWorkId[entry.workId]) }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val items: StateFlow<List<DownloadManagerItem>> = combine(allItems, query) { list, q ->
        list.filter { matchesSearch(it.entry.title, q) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onAction(item: DownloadManagerItem, action: RowAction) {
        val job = item.job
        when (action) {
            RowAction.PAUSE -> job?.let { links.pause(it.key) }
            RowAction.RESUME, RowAction.RETRY -> job?.let { links.resume(it.key) }
            RowAction.CANCEL -> if (job != null) links.cancel(job.key) else {
                workManager.cancelWorkById(UUID.fromString(item.entry.workId))
                registry.remove(item.entry.workId)
            }
            RowAction.REMOVE -> if (job != null) links.forget(job.key) else registry.remove(item.entry.workId)
            RowAction.OPEN -> job?.savedUri?.let { openFile(Uri.parse(it)) }
            RowAction.OPEN_FOLDER -> job?.savedUri?.let { openFolder(Uri.parse(it)) }
            RowAction.SHARE -> job?.savedUri?.let { shareFile(Uri.parse(it)) }
            RowAction.DELETE_FILE -> job?.let {
                if (!links.deleteFromDevice(it.key)) toast(R.string.dlm_delete_failed)
            }
        }
    }

    fun pauseAll() = links.pauseAll()
    fun resumeAll() = links.resumeAll()

    /** Removes finished rows from the list. Their files stay on the phone. */
    fun clearCompleted() {
        allItems.value.filter { it.status is DownloadStatus.Succeeded }.forEach { item ->
            if (item.job != null) links.forget(item.job.key) else registry.remove(item.entry.workId)
        }
    }

    fun setFolder(uri: Uri?) {
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        settings.setFolderUri(uri?.toString())
    }

    private fun openFile(uri: Uri) {
        // Crash fix (owner report, Android 12): the saved MediaStore URI can outlive our read
        // access to it — the row survives the file being moved or deleted, or was written by an
        // install that no longer owns it — and then startActivity throws SecurityException (not
        // ActivityNotFoundException), which used to crash the screen. Verify we can actually read
        // the file first, and catch SecurityException as a normal failure either way.
        if (!canRead(uri)) {
            toast(R.string.dlm_open_failed)
            return
        }
        val mime = context.contentResolver.getType(uri) ?: "video/*"
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            toast(R.string.dlm_open_failed)
        } catch (e: SecurityException) {
            toast(R.string.dlm_open_failed)
        }
    }

    /** True when this install can still open the saved file for reading. */
    private fun canRead(uri: Uri): Boolean = SavedFileActions.canRead(context, uri)

    /** Share sheet for the saved file, so it can go to any app (e.g. WhatsApp) as a file. */
    private fun shareFile(uri: Uri) {
        if (!canRead(uri)) {
            toast(R.string.dlm_open_failed)
            return
        }
        SavedFileActions.share(context, uri)
    }

    /** Shows the folder holding the file; falls back to showing its path when no manager takes it. */
    private fun openFolder(uri: Uri) {
        if (!SavedFileActions.openFolder(context, uri, settings.folderUri.value)) {
            val label = SavedFileActions.folderLabel(context, uri, settings.folderUri.value)
            if (label != null) toast(R.string.dlm_folder_failed, label) else toast(R.string.dlm_open_failed)
        }
    }

    private fun toast(res: Int) = Toast.makeText(context, context.getString(res), Toast.LENGTH_SHORT).show()

    private fun toast(res: Int, arg: String) = Toast.makeText(context, context.getString(res, arg), Toast.LENGTH_SHORT).show()
}

/**
 * WorkManager status for the manager list. A null [WorkInfo] means WorkManager has pruned the job —
 * which only happens after it finished — so we treat null as [DownloadStatus.Succeeded] ("Saved").
 */
internal fun WorkInfo?.toStatus(): DownloadStatus {
    val info = this ?: return DownloadStatus.Succeeded
    return when (info.state) {
        WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED -> DownloadStatus.Queued
        WorkInfo.State.RUNNING -> DownloadStatus.Running(fractionComplete = info.anyProgressFraction())
        WorkInfo.State.SUCCEEDED -> DownloadStatus.Succeeded
        WorkInfo.State.CANCELLED -> DownloadStatus.Failed(cancelled = true)
        WorkInfo.State.FAILED -> DownloadStatus.Failed(
            cancelled = false,
            reasonRes = ytDlpFailureOrNull(info.outputData.getString(YtDlpDownloadWorker.KEY_YTDLP_FAILURE))?.messageRes(),
        )
    }
}

/** Reads whichever progress the two workers report (byte-based for YouTube, segment-based for IPTV). */
private fun WorkInfo.anyProgressFraction(): Float? {
    val bytesTotal = progress.getLong(KEY_TOTAL_BYTES, -1L)
    val bytesDone = progress.getLong(KEY_BYTES_DOWNLOADED, -1L)
    if (bytesTotal > 0 && bytesDone >= 0) return (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
    // The IPTV worker's segment-progress keys live in :app, which this module can't reference, so
    // read them by their literal names (must match IptvDownloadWorker's KEY_IPTV_*_SEGMENTS).
    val segTotal = progress.getInt("iptvTotalSegments", -1)
    val segDone = progress.getInt("iptvCompletedSegments", -1)
    if (segTotal > 0 && segDone >= 0) return (segDone.toFloat() / segTotal).coerceIn(0f, 1f)
    return null
}

@Composable
fun DownloadManagerScreen(
    onBack: () -> Unit,
    /** Opens the WhatsApp status/chat-media saver, which saves into this same downloads folder. */
    onOpenWhatsAppSaver: () -> Unit = {},
    /** Opens "Download from a link" (yt-dlp: paste any public video link and pick a quality). */
    onOpenLinkDownload: () -> Unit = {},
    /** Opens Favorites (links saved from the share sheet or the Analyze screen). */
    onOpenFavorites: () -> Unit = {},
    viewModel: DownloadManagerViewModel = hiltViewModel(),
) {
    val items by viewModel.items.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val wifiOnly by viewModel.settings.wifiOnly.collectAsStateWithLifecycle()
    var menuOpen by remember { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showSearch by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<DownloadManagerItem?>(null) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.dl_back))
            }
            Text(
                stringResource(R.string.dl_manager_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                // Five icons share the bar now: one line with "…", never a letter-per-line wrap.
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = {
                showSearch = !showSearch
                if (!showSearch) viewModel.query.value = ""
            }) { Icon(Icons.Filled.Search, stringResource(R.string.dlm_search)) }
            Box {
                IconButton(onClick = { menuOpen = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.dlm_options)) }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    // The three navigation entries (favourites / link download / WhatsApp saver)
                    // moved into this menu: five icons in the bar left the title ~70dp, so it
                    // rendered as "Downl...". Only Search stays in the bar. The WhatsApp saver
                    // writes into this same folder, so it stays reachable here as well as on the
                    // TikTok tab.
                    DropdownMenuItem(text = { Text(stringResource(R.string.fav_title)) }, onClick = { menuOpen = false; onOpenFavorites() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.ytdl_open_link)) }, onClick = { menuOpen = false; onOpenLinkDownload() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.dl_whatsapp_saver)) }, onClick = { menuOpen = false; onOpenWhatsAppSaver() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.dlm_pause_all)) }, onClick = { menuOpen = false; viewModel.pauseAll() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.dlm_resume_all)) }, onClick = { menuOpen = false; viewModel.resumeAll() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.dlm_clear_completed)) }, onClick = { menuOpen = false; viewModel.clearCompleted() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text(stringResource(R.string.dlm_settings)) }, onClick = { menuOpen = false; showSettings = true })
                }
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.query.value = it },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.dlm_search_hint)) },
            )
        }

        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(if (query.isBlank()) R.string.dl_none_yet else R.string.dlm_no_results),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                items(items, key = { it.entry.workId }) { item ->
                    DownloadManagerRow(
                        item = item,
                        wifiOnly = wifiOnly,
                        onAction = { action ->
                            if (action == RowAction.DELETE_FILE) confirmDelete = item else viewModel.onAction(item, action)
                        },
                    )
                }
            }
        }
    }

    confirmDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text(stringResource(R.string.dlm_delete_q)) },
            text = { Text(item.entry.title) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.onAction(item, RowAction.DELETE_FILE)
                    confirmDelete = null
                }) { Text(stringResource(R.string.dlm_delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text(stringResource(R.string.dl_cancel)) } },
        )
    }

    if (showSettings) DownloadSettingsDialog(viewModel, onDismiss = { showSettings = false })
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun DownloadManagerRow(
    item: DownloadManagerItem,
    wifiOnly: Boolean,
    onAction: (RowAction) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(
            // IPTV recordings keep the provider's raw channel name ("SD+BEIN+..."). Clean it
            // for display; the "+" sniff keeps YouTube/site titles (never stuffed with tags)
            // untouched.
            text = if ('+' in item.entry.title) cleanProviderName(item.entry.title) else item.entry.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val status = item.status
        Text(
            text = stringResource(R.string.dl_kind_and_status, kindLabel(item.entry.kind), statusLabel(status, item.job, wifiOnly)),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        // FlowRow: five actions on a saved row (Open / Open folder / Share / Delete / Remove)
        // no longer fit on one line.
        androidx.compose.foundation.layout.FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            rowActions(status, item.job).forEach { action ->
                TextButton(onClick = { onAction(action) }) { Text(actionLabel(action)) }
            }
        }
        val running = status as? DownloadStatus.Running
        if (running != null && item.job?.paused != true) {
            val fraction = running.fractionComplete
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun DownloadSettingsDialog(viewModel: DownloadManagerViewModel, onDismiss: () -> Unit) {
    val wifiOnly by viewModel.settings.wifiOnly.collectAsStateWithLifecycle()
    val speed by viewModel.settings.speedLimit.collectAsStateWithLifecycle()
    val folder by viewModel.settings.folderUri.collectAsStateWithLifecycle()
    val bubbleOn by viewModel.settings.bubbleEnabled.collectAsStateWithLifecycle()
    val context = LocalContext.current
    // "Display over other apps" has no result code: re-check when the user comes back.
    val askOverlay = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.setBubble(true)
    }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.setFolder(uri)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.dlm_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dlm_wifi_only), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.dlm_wifi_only_sub), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = wifiOnly, onCheckedChange = viewModel.settings::setWifiOnly)
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.dlm_bubble), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.dlm_bubble_sub), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = bubbleOn, onCheckedChange = { on ->
                        if (!viewModel.setBubble(on)) {
                            Toast.makeText(context, context.getString(R.string.dlm_bubble_permission), Toast.LENGTH_LONG).show()
                            askOverlay.launch(
                                Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")),
                            )
                        }
                    })
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.dlm_speed_limit), style = MaterialTheme.typography.bodyMedium)
                SPEED_LIMIT_CHOICES.forEach { choice ->
                    Row(
                        Modifier.fillMaxWidth().clickable { viewModel.settings.setSpeedLimit(choice) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = speed == choice, onClick = { viewModel.settings.setSpeedLimit(choice) })
                        Text(choice?.let(::speedLimitLabel) ?: stringResource(R.string.dlm_unlimited))
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(stringResource(R.string.dlm_folder), style = MaterialTheme.typography.bodyMedium)
                Text(
                    folder?.let { Uri.parse(it).lastPathSegment?.substringAfter(':') } ?: stringResource(R.string.dlm_folder_default),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row {
                    TextButton(onClick = { pickFolder.launch(null) }) { Text(stringResource(R.string.dlm_folder_pick)) }
                    if (folder != null) TextButton(onClick = { viewModel.setFolder(null) }) { Text(stringResource(R.string.dlm_folder_reset)) }
                }
                Text(stringResource(R.string.dlm_settings_note), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.dlm_done)) } },
    )
}

@Composable
internal fun actionLabel(action: RowAction): String = stringResource(
    when (action) {
        RowAction.PAUSE -> R.string.dlm_pause
        RowAction.RESUME -> R.string.dlm_resume
        RowAction.RETRY -> R.string.dl_retry
        RowAction.CANCEL -> R.string.dl_cancel
        RowAction.OPEN -> R.string.dlm_open
        RowAction.OPEN_FOLDER -> R.string.dlm_open_folder
        RowAction.SHARE -> R.string.dlm_share
        RowAction.DELETE_FILE -> R.string.dlm_delete
        RowAction.REMOVE -> R.string.dl_remove
    },
)

/** `@Composable` because these four labels are translated string resources now. */
@Composable
private fun kindLabel(kind: DownloadKind): String = when (kind) {
    DownloadKind.VIDEO -> stringResource(R.string.dl_kind_video)
    DownloadKind.AUDIO -> stringResource(R.string.dl_kind_audio)
    DownloadKind.STREAM -> stringResource(R.string.dl_kind_stream)
    DownloadKind.FILE -> stringResource(R.string.dl_kind_file)
}

/** `@Composable` for the same reason as [kindLabel]. */
@Composable
internal fun statusLabel(status: DownloadStatus, job: LinkJob?, wifiOnly: Boolean): String {
    if (job?.paused == true) return stringResource(R.string.dlm_status_paused)
    return when (status) {
        // A queued link download with Wi-Fi only on is almost always waiting for Wi-Fi.
        is DownloadStatus.Queued ->
            stringResource(if (job != null && wifiOnly) R.string.dlm_status_waiting_wifi else R.string.dl_status_queued)
        is DownloadStatus.Running -> status.fractionComplete
            ?.let { stringResource(R.string.dl_status_downloading_pct, (it * 100).toInt()) }
            ?: stringResource(R.string.dl_status_downloading)
        is DownloadStatus.Succeeded -> stringResource(R.string.dl_status_saved)
        is DownloadStatus.Failed -> when {
            status.cancelled -> stringResource(R.string.dl_status_cancelled)
            status.reasonRes != null -> stringResource(R.string.dl_status_failed) + " — " + stringResource(status.reasonRes)
            else -> stringResource(R.string.dl_status_failed)
        }
    }
}

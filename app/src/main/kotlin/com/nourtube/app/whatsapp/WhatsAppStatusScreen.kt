package com.nourtube.app.whatsapp

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * The WhatsApp saver: statuses you've viewed and media received in chats, with one tap to keep a
 * copy in your gallery.
 *
 * It only ever reads files WhatsApp has itself written to shared storage. Statuses live there for
 * about a day before WhatsApp deletes them, which is the whole reason saving one is useful. Access
 * comes from a folder grant the user makes in the system picker — there is no way around that on
 * Android 11+, and it's the right place for the consent to happen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WhatsAppStatusScreen(
    onBack: () -> Unit,
    viewModel: WhatsAppStatusViewModel = hiltViewModel(),
) {
    val source by viewModel.source.collectAsStateWithLifecycle()
    val folderKind by viewModel.folderKind.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoading.collectAsStateWithLifecycle()
    val hasAccess by viewModel.hasAccess.collectAsStateWithLifecycle()
    val saving by viewModel.saving.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val previewIndex by viewModel.previewIndex.collectAsStateWithLifecycle()
    val capturedTexts by viewModel.capturedTexts.collectAsStateWithLifecycle()
    val textCaptureEnabled by viewModel.textCaptureEnabled.collectAsStateWithLifecycle()
    val shareRequest by viewModel.shareRequest.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> viewModel.onFolderPicked(uri) }

    // Returning from Accessibility settings re-checks whether text capture was just turned on.
    val accessibilityLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refresh() }

    // A share was prepared (status copied through our FileProvider) — hand it to the system chooser.
    LaunchedEffect(shareRequest) {
        shareRequest?.let { req ->
            val send = Intent(Intent.ACTION_SEND).apply {
                type = req.mimeType
                putExtra(Intent.EXTRA_STREAM, req.uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.wa_share_via))) }
            viewModel.shareHandled()
        }
    }

    // 0.23.x auto-folder: returning from the All-files-access settings screen re-checks access, so
    // the grid fills in the moment the toggle is flipped — no folder picking needed.
    val allFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { viewModel.refresh() }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.messageShown()
        }
    }

    // Statuses expire, so coming back to this screen should show what's there now, not a stale grid.
    LaunchedEffect(Unit) { viewModel.refresh() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.wa_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.wa_back))
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.wa_refresh))
                    }
                    if (hasAccess && items.isNotEmpty()) {
                        IconButton(onClick = { viewModel.saveAll() }) {
                            Icon(Icons.Filled.Download, contentDescription = stringResource(R.string.wa_save_all))
                        }
                    }
                },
            )
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            Column(modifier = Modifier.fillMaxSize()) {
                SegmentedRow(
                    options = WhatsAppSource.entries.map { it to it.label },
                    selected = source,
                    onSelect = viewModel::selectSource,
                )
                SegmentedRow(
                    options = listOfNotNull(
                        WhatsAppFolderKind.Statuses to stringResource(R.string.wa_tab_statuses),
                        WhatsAppFolderKind.ChatMedia to stringResource(R.string.wa_tab_chats),
                        (WhatsAppFolderKind.Text to stringResource(R.string.wa_tab_text))
                            .takeIf { viewModel.textCaptureAvailable },
                    ),
                    selected = folderKind,
                    onSelect = viewModel::selectFolder,
                )

                when {
                    // Text statuses aren't files — this tab shows what the capture service read.
                    folderKind == WhatsAppFolderKind.Text -> TextTab(
                        enabled = textCaptureEnabled,
                        texts = capturedTexts,
                        onEnable = { accessibilityLauncher.launch(viewModel.accessibilitySettingsIntent()) },
                        onCopy = {
                            clipboard.setText(AnnotatedString(it.text))
                            viewModel.notify(context.getString(R.string.wa_copied))
                        },
                        onShareText = { ct ->
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, ct.text)
                            }
                            runCatching { context.startActivity(Intent.createChooser(send, context.getString(R.string.wa_share_via))) }
                        },
                        onDelete = { viewModel.deleteText(it.id) },
                        onClearAll = { viewModel.clearTexts() },
                    )
                    isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    !hasAccess -> GrantPrompt(
                        sourceLabel = source.label,
                        // The one-tap path: grant All-files access, and the app finds the folders itself.
                        onGrantAllFiles = { allFilesLauncher.launch(viewModel.allFilesAccessIntent()) },
                        // Kept as a fallback for anyone who'd rather pick the folder by hand.
                        onPickFolder = { folderPicker.launch(viewModel.pickerIntent().data) },
                    )
                    items.isEmpty() -> EmptyState(folderKind = folderKind, sourceLabel = source.label)
                    else -> LazyVerticalGrid(
                        columns = GridCells.Adaptive(minSize = 110.dp),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items, key = { it.uri.toString() }) { item ->
                            MediaTile(
                                item = item,
                                isSaving = item.uri in saving,
                                onOpen = { viewModel.openPreview(item) },
                                onSave = { viewModel.save(item) },
                            )
                        }
                    }
                }
            }

            // Tap a tile to review it full-screen, then decide to download or share.
            val idx = previewIndex
            if (idx != null && idx in items.indices) {
                FullScreenPreview(
                    items = items,
                    startIndex = idx,
                    saving = saving,
                    onClose = viewModel::closePreview,
                    onSave = viewModel::save,
                    onShare = viewModel::share,
                )
            }
        }
    }
}

@Composable
private fun <T> SegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent)
                    .clickable { onSelect(value) }
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The explain-then-grant state. It names the exact folder rather than saying "grant access",
 * because the system picker drops the user into a file browser with no indication of what to choose.
 */
/**
 * The explain-then-grant state. Leads with the one-tap path — grant All-files access and the app
 * finds WhatsApp's folders itself — because "pick the hidden .Statuses folder in the file browser"
 * is exactly what stumped users. Manual folder-picking is kept as a fallback.
 */
@Composable
private fun GrantPrompt(sourceLabel: String, onGrantAllFiles: () -> Unit, onPickFolder: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.FolderOpen,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.wa_find_media, sourceLabel),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.wa_all_files_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onGrantAllFiles) { Text(stringResource(R.string.wa_allow_access)) }
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.TextButton(onClick = onPickFolder) {
            Text(stringResource(R.string.wa_pick_folder), style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun EmptyState(folderKind: WhatsAppFolderKind, sourceLabel: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            when (folderKind) {
                // Saying *why* it's empty beats "nothing found" — statuses genuinely do disappear.
                WhatsAppFolderKind.Statuses ->
                    stringResource(R.string.wa_no_statuses, sourceLabel)
                WhatsAppFolderKind.ChatMedia ->
                    stringResource(R.string.wa_no_chat_media, sourceLabel)
                // Text has its own tab UI and never falls through to here.
                WhatsAppFolderKind.Text -> ""
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun MediaTile(item: WhatsAppMediaItem, isSaving: Boolean, onOpen: () -> Unit, onSave: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.72f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onOpen),
    ) {
        // Coil renders a video's first frame from a content:// URI, so one call covers both kinds.
        AsyncImage(
            model = item.uri,
            contentDescription = item.name,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        if (item.isVideo) {
            Icon(
                Icons.Filled.PlayCircle,
                contentDescription = stringResource(R.string.wa_video),
                tint = Color.White.copy(alpha = 0.9f),
                modifier = Modifier.align(Alignment.Center).size(34.dp),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(32.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(enabled = !isSaving) { onSave() },
            contentAlignment = Alignment.Center,
        ) {
            if (isSaving) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
            } else {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = stringResource(R.string.wa_save_item, item.name),
                    tint = Color.White,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
        Text(
            text = item.name,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

/**
 * Full-screen review of a status before deciding what to do with it. Swipe through the whole set;
 * images fit to screen, the visible video plays; Download and Share act on the one on screen.
 */
@Composable
private fun FullScreenPreview(
    items: List<WhatsAppMediaItem>,
    startIndex: Int,
    saving: Set<android.net.Uri>,
    onClose: () -> Unit,
    onSave: (WhatsAppMediaItem) -> Unit,
    onShare: (WhatsAppMediaItem) -> Unit,
) {
    val pagerState = rememberPagerState(initialPage = startIndex, pageCount = { items.size })
    androidx.activity.compose.BackHandler(onBack = onClose)
    val ocrContext = LocalContext.current
    val ocrScope = androidx.compose.runtime.rememberCoroutineScope()
    val ocrClipboard = LocalClipboardManager.current
    var ocrRunning by remember { mutableStateOf(false) }
    var ocrResult by remember { mutableStateOf<String?>(null) }
    var ocrShow by remember { mutableStateOf(false) }
    // v1.9.3: the same screen lock as the players (owner wanted it here too). Watching a status is
    // exactly when a stray touch is costly — one swipe skips to the next one and statuses expire.
    var isLocked by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.98f))) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val item = items[page]
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (item.isVideo && page == pagerState.currentPage) {
                    androidx.compose.runtime.key(item.uri) {
                        StatusVideo(item.uri, Modifier.fillMaxWidth())
                    }
                } else {
                    AsyncImage(
                        model = item.uri,
                        contentDescription = item.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit,
                    )
                    if (item.isVideo) {
                        Icon(
                            Icons.Filled.PlayCircle,
                            contentDescription = stringResource(R.string.wa_video),
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.TopStart).fillMaxWidth().statusBarsPadding().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.wa_close), tint = Color.White)
            }
            Text(
                stringResource(R.string.wa_page_of, pagerState.currentPage + 1, items.size),
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
            )
            Spacer(Modifier.weight(1f))
            com.nourtube.app.core.ui.components.NourLockButton(onClick = { isLocked = true })
        }

        val current = items[pagerState.currentPage]
        Row(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Button(
                onClick = { onSave(current) },
                enabled = current.uri !in saving,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(6.dp))
                Text(stringResource(if (current.uri in saving) R.string.wa_saving else R.string.wa_download))
            }
            OutlinedButton(onClick = { onShare(current) }, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                Spacer(Modifier.size(6.dp))
                Text(stringResource(R.string.wa_share), color = Color.White)
            }
            // Extract text (OCR) — photos only. Reads Arabic + English off the image so it can be copied.
            if (!current.isVideo) {
                OutlinedButton(
                    onClick = {
                        ocrRunning = true; ocrResult = null; ocrShow = true
                        ocrScope.launch {
                            // On-device OCR only: the photo never leaves the phone.
                            val text = OcrEngine.extractText(ocrContext, current.uri)
                            ocrRunning = false
                            ocrResult = text
                        }
                    },
                    enabled = !ocrRunning,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.TextFields, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.size(6.dp))
                    Text(stringResource(R.string.wa_extract_text), color = Color.White)
                }
            }
        }

        if (ocrShow) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { ocrShow = false },
                title = { Text(stringResource(R.string.wa_text_from_photo)) },
                text = {
                    when {
                        ocrRunning -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.size(10.dp))
                            Text(stringResource(R.string.wa_reading_text))
                        }
                        ocrResult.isNullOrBlank() -> Text(stringResource(R.string.wa_no_text_found))
                        else -> androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(ocrResult.orEmpty())
                        }
                    }
                },
                confirmButton = {
                    if (!ocrResult.isNullOrBlank()) {
                        androidx.compose.material3.TextButton(onClick = {
                            ocrClipboard.setText(androidx.compose.ui.text.AnnotatedString(ocrResult.orEmpty()))
                            ocrShow = false
                        }) { Text(stringResource(R.string.wa_copy)) }
                    } else {
                        androidx.compose.material3.TextButton(onClick = { ocrShow = false }) {
                            Text(stringResource(R.string.wa_ok))
                        }
                    }
                },
                dismissButton = {
                    if (!ocrResult.isNullOrBlank()) {
                        androidx.compose.material3.TextButton(onClick = { ocrShow = false }) {
                            Text(stringResource(R.string.wa_close))
                        }
                    }
                },
            )
        }

        // LAST child: covers the pager and the Download/Share/Extract row, swallowing every touch
        // (including the horizontal swipe that would otherwise page to the next status).
        if (isLocked) {
            com.nourtube.app.core.ui.components.NourScreenLock(onUnlock = { isLocked = false })
        }
    }
}

/** A short WhatsApp status clip, played with a standard [VideoView] (no extra player dependency). */
@Composable
private fun StatusVideo(uri: android.net.Uri, modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            VideoView(ctx).apply {
                val controller = MediaController(ctx)
                controller.setAnchorView(this)
                setMediaController(controller)
                setVideoURI(uri)
                setOnPreparedListener { mp ->
                    mp.isLooping = true
                    start()
                }
            }
        },
    )
}

/**
 * The "Text" tab. Text statuses have no file to browse, so this either explains how to turn capture
 * on, or lists what the capture service has read — each with Copy, Share and Delete.
 */
@Composable
private fun TextTab(
    enabled: Boolean,
    texts: List<CapturedText>,
    onEnable: () -> Unit,
    onCopy: (CapturedText) -> Unit,
    onShareText: (CapturedText) -> Unit,
    onDelete: (CapturedText) -> Unit,
    onClearAll: () -> Unit,
) {
    if (!enabled) {
        EnableCapturePrompt(onEnable)
        return
    }
    if (texts.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                stringResource(R.string.wa_text_capture_on),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        return
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onClearAll) { Text(stringResource(R.string.wa_clear_all)) }
        }
        texts.forEach { ct ->
            CapturedTextCard(
                item = ct,
                onCopy = { onCopy(ct) },
                onShare = { onShareText(ct) },
                onDelete = { onDelete(ct) },
            )
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun CapturedTextCard(
    item: CapturedText,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(item.text, style = MaterialTheme.typography.bodyLarge)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                capturedTimeLabel(item.capturedAtMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onCopy) {
                Icon(
                    Icons.Filled.ContentCopy,
                    contentDescription = stringResource(R.string.wa_copy),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onShare) {
                Icon(
                    Icons.Filled.Share,
                    contentDescription = stringResource(R.string.wa_share),
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.wa_delete),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun EnableCapturePrompt(onEnable: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            Icons.Filled.ContentCopy,
            contentDescription = null,
            modifier = Modifier.size(44.dp),
            tint = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.wa_enable_title),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            stringResource(R.string.wa_enable_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onEnable) { Text(stringResource(R.string.wa_enable_button)) }
    }
}

/** Short "MMM d, HH:mm" label for when a text status was captured. */
private fun capturedTimeLabel(ms: Long): String =
    java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault()).format(java.util.Date(ms))

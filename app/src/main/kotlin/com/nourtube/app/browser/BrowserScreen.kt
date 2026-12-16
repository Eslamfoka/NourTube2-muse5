package com.nourtube.app.browser

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.VpnService
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import coil3.compose.AsyncImage
import com.nourtube.app.record.ACTION_START_SCREEN_RECORD
import com.nourtube.app.record.ACTION_STOP_SCREEN_RECORD
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_DATA
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_RESULT_CODE
import com.nourtube.app.record.ScreenRecordService
import com.nourtube.app.vpn.VpnConnectionState
import com.nourtube.app.vpn.VpnCountry
import com.nourtube.app.vpn.VpnServerConfig
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/** The NOUR "light" gradient — gold → ember → red. The browser's one piece of brand colour. */
private val NourGold = Color(0xFFFFC46B)
private val NourEmber = Color(0xFFFF7A45)
private val NourRed = Color(0xFFE53935)
private val NourLight = listOf(NourGold, NourEmber, NourRed)
private val SecureGreen = Color(0xFF2E9E5B)

/**
 * JS that returns the playable source of the video the user is actually watching (or "" if none).
 *
 * Scans every `<video>` and prefers the one that's currently *playing* (largest, if several), falling
 * back to the largest element that has any source — so on feed sites (Facebook, Instagram, …) each
 * newly-opened video is picked up rather than a stale off-screen first element.
 */
/**
 * The YouTube video embedded in the page (youglish.com and many blogs use the YouTube iframe
 * player), or ''. The video inside a cross-origin iframe can't be pulled, but its id can be read
 * from the iframe's src and handed to the link downloader, which offers every quality.
 */
private const val FIND_YOUTUBE_EMBED_JS =
    "(function(){" +
        "var f=document.querySelector('iframe[src*=\"youtube.com/embed/\"],iframe[src*=\"youtube-nocookie.com/embed/\"]');" +
        "if(!f)return '';" +
        "var m=f.src.match(/embed[/]([A-Za-z0-9_-]{11})/);" +
        "return m?m[1]:'';" +
        "})()"

private const val GRAB_VIDEO_JS =
    "(function(){" +
        "var vids=Array.prototype.slice.call(document.querySelectorAll('video'));" +
        "if(!vids.length)return '';" +
        "function src(v){return v.currentSrc||v.src||'';}" +
        "function area(v){return (v.clientWidth||0)*(v.clientHeight||0);}" +
        "var playing=vids.filter(function(v){return !v.paused&&!v.ended&&v.readyState>2&&src(v);});" +
        "if(playing.length){playing.sort(function(a,b){return area(b)-area(a);});return src(playing[0]);}" +
        "var withSrc=vids.filter(function(v){return src(v);});" +
        "withSrc.sort(function(a,b){return area(b)-area(a);});" +
        "return withSrc.length?src(withSrc[0]):'';" +
    "})()"

/**
 * The Browser tab, rebuilt as a real browser (Round 26).
 *
 * What it now has that the single-WebView version didn't: multiple tabs with a switcher, an omnibox
 * that suggests as you type, pull-to-refresh, a page-load progress line, one menu sheet instead of
 * five crowded toolbar icons, find-in-page, bookmarks, a NOUR New Tab page, and a video pill that
 * only appears when there's genuinely something to grab.
 *
 * The WebViews live in [BrowserViewModel.tabManager], not here — this composable hosts whichever one
 * is active, which is what keeps returning to the browser instant with no reload.
 */
@Composable
fun BrowserScreen(
    onOpenVideo: (videoId: String) -> Unit,
    /** Opens "Download from a link" (yt-dlp) for this page: pick a quality, works for stream/blob pages. */
    onOpenLinkDownload: (pageUrl: String) -> Unit = {},
    viewModel: BrowserViewModel = hiltViewModel(),
) {
    val mode by viewModel.mode.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val currentUrl by viewModel.currentUrl.collectAsStateWithLifecycle()
    val progress by viewModel.loadProgress.collectAsStateWithLifecycle()
    val canGoBack by viewModel.canGoBack.collectAsStateWithLifecycle()
    val canGoForward by viewModel.canGoForward.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()
    val isOnNewTabPage by viewModel.isOnNewTabPage.collectAsStateWithLifecycle()
    val findQuery by viewModel.findQuery.collectAsStateWithLifecycle()
    val capturedMediaUrl by viewModel.capturedMediaUrl.collectAsStateWithLifecycle()
    val isScreenRecording by viewModel.isScreenRecording.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val activeTab = tabs.firstOrNull { it.id == activeTabId }

    var showMenu by remember { mutableStateOf(false) }
    var showVpnSheet by remember { mutableStateOf(false) }
    var showBookmarks by remember { mutableStateOf(false) }
    // v1.9.3: the same screen lock the players have (owner wanted it here too — a video playing in
    // a web page is still a video, and a stray touch on a page can navigate away from it).
    var isLocked by remember { mutableStateOf(false) }
    var isStartingScreenRecord by remember { mutableStateOf(false) }
    var pageHasPullableVideo by remember { mutableStateOf(false) }

    // Keep the omnibox's clipboard suggestion current whenever it opens.
    LaunchedEffect(mode) {
        if (mode == BrowserMode.OMNIBOX) {
            viewModel.onClipboardAvailable(clipboard.getText()?.text)
        }
    }

    // Poll the live page for a pullable <video> so the pill knows whether to appear. Only while a
    // real page is on screen — no polling on the New Tab page, in the switcher, or in the background.
    LaunchedEffect(activeTab, mode, isOnNewTabPage) {
        if (mode != BrowserMode.PAGE || isOnNewTabPage) {
            pageHasPullableVideo = false
            return@LaunchedEffect
        }
        while (true) {
            activeTab?.webView?.evaluateJavascript(GRAB_VIDEO_JS) { result ->
                pageHasPullableVideo = isPullableVideoSrc(parseEvaluatedJsString(result))
            }
            delay(1_500)
        }
    }

    // Find-in-page results come from the WebView, so the listener is installed on whichever tab is
    // active and torn down when it changes.
    LaunchedEffect(activeTab) {
        activeTab?.webView?.setFindListener { active, count, isDoneCounting ->
            if (isDoneCounting) viewModel.onFindResults(active, count)
        }
    }

    val detected = remember(currentUrl) { detectVideo(currentUrl) }
    val canPlayVideo = detected is DetectedVideo.YouTube || pageHasPullableVideo
    val canDownloadVideo = pageHasPullableVideo || capturedMediaUrl != null

    // Screen-record consent (MediaProjection): capture ANY on-screen web video — the universal
    // fallback for sites NourTube can't extract (Facebook/Instagram/TikTok).
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        isStartingScreenRecord = false
        val consentData = result.data
        if (result.resultCode == Activity.RESULT_OK && consentData != null) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, ScreenRecordService::class.java).apply {
                    action = ACTION_START_SCREEN_RECORD
                    putExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, result.resultCode)
                    putExtra(EXTRA_SCREEN_RECORD_DATA, consentData)
                },
            )
        }
    }
    // Ask for RECORD_AUDIO before the capture consent so the recording carries the video's own
    // audio. Audio is best-effort, so we proceed whether it's granted or denied.
    val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }
    // VpnService consent + connect: VpnService.prepare returns a consent Intent the first time (null
    // once granted); only after consent do we hand the config to the engine.
    var pendingVpnConfig by remember { mutableStateOf<VpnServerConfig?>(null) }
    val vpnConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            pendingVpnConfig?.let { viewModel.connectVpn(it) }
        } else {
            Toast.makeText(context, context.getString(R.string.br_vpn_denied), Toast.LENGTH_SHORT).show()
        }
    }
    fun requestVpnConnect(config: VpnServerConfig) {
        pendingVpnConfig = config
        val consentIntent = VpnService.prepare(context)
        if (consentIntent != null) vpnConsentLauncher.launch(consentIntent) else viewModel.connectVpn(config)
    }
    val importVpnConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            val config = runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (!config.isNullOrBlank()) {
                requestVpnConnect(VpnServerConfig(context.getString(R.string.br_imported_config), config, "manual"))
            } else {
                Toast.makeText(context, context.getString(R.string.br_ovpn_read_failed), Toast.LENGTH_LONG).show()
            }
        }
    }
    fun toggleScreenRecord() {
        when {
            isScreenRecording -> context.startService(
                Intent(context, ScreenRecordService::class.java).apply { action = ACTION_STOP_SCREEN_RECORD },
            )
            isStartingScreenRecord -> Unit
            else -> {
                isStartingScreenRecord = true
                recordAudioPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
            }
        }
    }

    // "Play in NourTube": a YouTube page opens by id; otherwise probe the page for a raw <video>
    // source and, if it's a pullable direct URL, open it in the real player. A blob:/protected
    // source (FB/IG/TikTok) can't be pulled -> point the user at screen record.
    fun playInNourTube() {
        val webView = activeTab?.webView
        val pageUrl = webView?.url ?: currentUrl
        youtubeVideoIdOrNull(pageUrl)?.let { onOpenVideo(it); return }
        webView?.evaluateJavascript(GRAB_VIDEO_JS) { result ->
            val src = parseEvaluatedJsString(result)
            if (isPullableVideoSrc(src)) {
                onOpenVideo(viewModel.registerExternal(src, webView.title ?: src))
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.br_no_pullable_video),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun downloadPageVideo(webView: android.webkit.WebView, pageUrl: String) {
        webView.evaluateJavascript(GRAB_VIDEO_JS) { result ->
            val src = parseEvaluatedJsString(result)
            val url = src.takeIf { isPullableVideoSrc(it) } ?: capturedMediaUrl
            if (url != null) {
                viewModel.downloadDetectedVideo(url, webView.title ?: context.getString(R.string.br_default_download_title))
                Toast.makeText(context, context.getString(R.string.br_downloading), Toast.LENGTH_SHORT).show()
            } else if (!isNewTabUrl(pageUrl)) {
                // No direct file (a blob:/stream page: Facebook, Instagram, X…). yt-dlp can usually
                // still read the page itself, so hand it over instead of a dead end.
                onOpenLinkDownload(pageUrl)
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.br_no_media_url),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    fun downloadCurrentVideo() {
        val webView = activeTab?.webView
        val pageUrl = webView?.url ?: currentUrl
        if (youtubeVideoIdOrNull(pageUrl) != null) {
            // YouTube: the link downloader reads every quality (NewPipe) and yt-dlp downloads it.
            onOpenLinkDownload(pageUrl)
            return
        }
        // An embedded YouTube player (youglish…): the link downloader with every quality.
        webView?.evaluateJavascript(FIND_YOUTUBE_EMBED_JS) { embedResult ->
            val embedId = parseEvaluatedJsString(embedResult)
            if (embedId.length == 11) {
                onOpenLinkDownload("https://www.youtube.com/watch?v=$embedId")
                return@evaluateJavascript
            }
            downloadPageVideo(webView, pageUrl)
        }
    }

    fun sharePage() {
        val url = currentUrl.takeUnless(::isNewTabUrl) ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
        }
        context.startActivity(Intent.createChooser(send, context.getString(R.string.br_share_link)))
    }

    // v1.9.2: the first time the browser is opened after an app launch, start over on one fresh
    // home tab instead of restoring the pile of tabs from last time (owner request). A no-op on
    // every later open in the same session — see BrowserSession.
    LaunchedEffect(Unit) { viewModel.onBrowserOpened() }

    // Back walks the browser's own layers first — omnibox, find bar, tab switcher, page history —
    // and only falls through to leaving the tab when there's nothing left to unwind.
    BackHandler(enabled = mode != BrowserMode.PAGE || findQuery != null || canGoBack) {
        when {
            mode == BrowserMode.OMNIBOX -> viewModel.dismissOmnibox()
            mode == BrowserMode.TABS -> viewModel.showPage()
            findQuery != null -> viewModel.closeFindInPage()
            canGoBack -> viewModel.goBack()
        }
    }

    // Boxed (v1.9.3) purely so the screen lock can sit over the whole browser — toolbar and bottom
    // bar included, not just the page — the way it covers every other player.
    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
        when {
            findQuery != null -> FindBar(viewModel = viewModel, query = findQuery.orEmpty())
            mode == BrowserMode.OMNIBOX -> OmniboxBar(viewModel = viewModel)
            else -> BrowserToolbar(
                url = currentUrl,
                isPrivate = isPrivate,
                isLoading = progress in 1..99,
                tabCount = tabs.count { it.isPrivate == isPrivate },
                onFocusOmnibox = { viewModel.focusOmnibox() },
                onReload = { if (progress in 1..99) viewModel.stopLoading() else viewModel.reload() },
                onShowTabs = { viewModel.showTabs() },
                onShowMenu = { showMenu = true },
            )
        }

        LoadProgressLine(progress = progress)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (mode) {
                BrowserMode.OMNIBOX -> SuggestionList(
                    viewModel = viewModel,
                    onPlay = { url -> youtubeVideoIdOrNull(url)?.let(onOpenVideo) },
                )
                BrowserMode.TABS -> TabSwitcher(viewModel = viewModel)
                BrowserMode.PAGE -> {
                    if (isOnNewTabPage) {
                        NewTabPage(
                            viewModel = viewModel,
                            onSearchClick = { viewModel.focusOmnibox() },
                        )
                    } else {
                        WebViewHost(viewModel = viewModel, webView = activeTab?.webView)
                    }
                    // The pill floats over the page and appears only when there's a video to take.
                    VideoPillHost(
                        visible = (canPlayVideo || canDownloadVideo) && !isOnNewTabPage,
                        canPlay = canPlayVideo,
                        canDownload = canDownloadVideo,
                        unsupportedSite = (detected as? DetectedVideo.UnsupportedSite)?.site,
                        onPlay = { playInNourTube() },
                        onDownload = { downloadCurrentVideo() },
                        onRecord = { toggleScreenRecord() },
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
                    )
                }
            }
        }

        if (mode != BrowserMode.OMNIBOX) {
            BrowserBottomBar(
                mode = mode,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                isPrivate = isPrivate,
                tabCount = tabs.count { it.isPrivate == isPrivate },
                onBack = { viewModel.goBack() },
                onForward = { viewModel.goForward() },
                onHome = { viewModel.goHome() },
                onNewTab = { viewModel.newTab(isPrivate = isPrivate) },
                onCloseAll = { viewModel.closeAllTabs(isPrivate) },
                onShowTabs = { viewModel.showTabs() },
                onShowPage = { viewModel.showPage() },
            )
        }
    }
    if (isLocked) {
        com.nourtube.app.core.ui.components.NourScreenLock(onUnlock = { isLocked = false })
    }
    }

    if (showMenu) {
        BrowserMenuSheet(
            viewModel = viewModel,
            canPlay = canPlayVideo,
            canDownload = canDownloadVideo,
            isScreenRecording = isScreenRecording,
            onDismiss = { showMenu = false },
            onPlay = { playInNourTube() },
            onDownload = { downloadCurrentVideo() },
            onRecord = { toggleScreenRecord() },
            onShare = { sharePage() },
            onOpenVpn = { showVpnSheet = true },
            onOpenBookmarks = { showBookmarks = true },
            onLockScreen = { isLocked = true },
            onDownloadWithQuality = {
                val page = currentUrl.takeUnless(::isNewTabUrl)
                val view = activeTab?.webView
                if (page != null && view != null) {
                    // Prefer an embedded YouTube video (its page URL means nothing to yt-dlp).
                    view.evaluateJavascript(FIND_YOUTUBE_EMBED_JS) { r ->
                        val id = parseEvaluatedJsString(r)
                        onOpenLinkDownload(if (id.length == 11) "https://www.youtube.com/watch?v=$id" else page)
                    }
                }
            },
        )
    }

    if (showBookmarks) {
        BookmarksAndHistorySheet(viewModel = viewModel, onDismiss = { showBookmarks = false })
    }

    if (showVpnSheet) {
        VpnSheet(viewModel = viewModel, onConnect = { requestVpnConnect(it) },
            onImportConfigFile = { importVpnConfigLauncher.launch("*/*") },
            onDismiss = { showVpnSheet = false })
    }
}

// ---------------------------------------------------------------------------------------------
// Toolbar
// ---------------------------------------------------------------------------------------------

/**
 * The idle toolbar: a security chip + the page's host, a reload/stop button, the tab counter and the
 * menu. Two controls beside the omnibox instead of the five icons the old version crowded in — which
 * is what leaves the address bar wide enough to actually read a URL in.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BrowserToolbar(
    url: String,
    isPrivate: Boolean,
    isLoading: Boolean,
    tabCount: Int,
    onFocusOmnibox: () -> Unit,
    onReload: () -> Unit,
    onShowTabs: () -> Unit,
    onShowMenu: () -> Unit,
) {
    val isSecure = url.startsWith("https://")
    val isNewTab = isNewTabUrl(url)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                .clickable { onFocusOmnibox() }
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when {
                isNewTab -> Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                isPrivate -> Icon(
                    Icons.Filled.Lock,
                    contentDescription = stringResource(R.string.br_private_tab),
                    modifier = Modifier.size(16.dp),
                    tint = NourGold,
                )
                isSecure -> Icon(
                    Icons.Filled.Lock,
                    contentDescription = stringResource(R.string.br_secure),
                    modifier = Modifier.size(16.dp),
                    tint = SecureGreen,
                )
                else -> Icon(
                    Icons.Filled.Warning,
                    contentDescription = stringResource(R.string.br_not_secure),
                    modifier = Modifier.size(16.dp),
                    tint = NourEmber,
                )
            }
            Text(
                // Idle shows the site, not the full URL — the host is what identifies a page, and
                // a query string pushes it off the end of a phone-width field.
                text = if (isNewTab) stringResource(R.string.br_search_or_type) else hostOf(url),
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = if (isNewTab) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (!isNewTab) {
                Icon(
                    imageVector = if (isLoading) Icons.Filled.Close else Icons.Filled.Refresh,
                    contentDescription = stringResource(
                        if (isLoading) R.string.br_stop_loading else R.string.br_reload,
                    ),
                    modifier = Modifier.size(17.dp).clickable { onReload() },
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        TabCounter(count = tabCount, isPrivate = isPrivate, onClick = onShowTabs)
        IconButton(onClick = onShowMenu) {
            Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.br_menu))
        }
    }
}

/** The rounded-square tab count. Gold when the active tab is private. */
@Composable
private fun TabCounter(count: Int, isPrivate: Boolean, onClick: () -> Unit) {
    val tint = if (isPrivate) NourGold else MaterialTheme.colorScheme.onSurface
    Box(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(21.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(tint.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = count.coerceAtMost(99).toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = tint,
            )
        }
    }
}

/** The gold→ember→red page-load line. Hidden at 100 (idle), so it only shows while something loads. */
@Composable
private fun LoadProgressLine(progress: Int) {
    val animated by animateFloatAsState(targetValue = progress / 100f, label = "loadProgress")
    if (progress in 1..99) {
        Box(modifier = Modifier.fillMaxWidth().height(2.5.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(animated)
                    .height(2.5.dp)
                    .background(Brush.horizontalGradient(NourLight)),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Omnibox
// ---------------------------------------------------------------------------------------------

/** The focused address bar: a back arrow out, the editable URL, and a clear button. */
@Composable
private fun OmniboxBar(viewModel: BrowserViewModel) {
    val text by viewModel.omniboxText.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { focusManager.clearFocus(); viewModel.dismissOmnibox() }) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.br_close_address_bar),
            )
        }
        TextField(
            value = text,
            onValueChange = viewModel::onOmniboxTextChanged,
            singleLine = true,
            modifier = Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.br_search_or_type)) },
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            trailingIcon = {
                if (text.isNotEmpty()) {
                    IconButton(onClick = { viewModel.onOmniboxTextChanged("") }) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.br_clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = {
                focusManager.clearFocus()
                viewModel.submitOmnibox()
            }),
        )
    }
}

/**
 * The suggestion list under a focused omnibox. Every row carries an icon and a subtitle saying why
 * it's offered — the ranking itself lives in the pure [buildOmniboxSuggestions].
 */
@Composable
private fun SuggestionList(viewModel: BrowserViewModel, onPlay: (String) -> Unit) {
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(suggestions) { suggestion ->
            val isPlay = suggestion.kind == OmniboxSuggestion.Kind.PLAY
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (isPlay) NourRed.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable {
                        if (isPlay) {
                            onPlay(suggestion.target)
                            viewModel.dismissOmnibox()
                        } else {
                            viewModel.loadUrl(suggestion.target)
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Icon(
                    imageVector = when (suggestion.kind) {
                        OmniboxSuggestion.Kind.PLAY -> Icons.Filled.PlayCircle
                        OmniboxSuggestion.Kind.OPEN_TAB -> Icons.Filled.Tab
                        OmniboxSuggestion.Kind.HISTORY -> Icons.Filled.History
                        OmniboxSuggestion.Kind.BOOKMARK -> Icons.Filled.Bookmark
                        OmniboxSuggestion.Kind.CLIPBOARD -> Icons.Filled.ContentPaste
                        OmniboxSuggestion.Kind.SEARCH -> Icons.Filled.Search
                    },
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (isPlay) NourRed else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        suggestion.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = if (isPlay) FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text(
                        suggestion.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Page host + pull to refresh
// ---------------------------------------------------------------------------------------------

/**
 * Hosts the active tab's WebView inside a [SwipeRefreshLayout], which is what gives the browser
 * pull-to-refresh.
 *
 * SwipeRefreshLayout asks its child whether it can still scroll up before it takes a drag, so the
 * gesture arms only at the top of the page and never fights in-page scrolling — the detail that
 * makes pull-to-refresh feel invisible rather than annoying. Its spinner is tinted with the NOUR
 * gradient's three stops (the widget cycles through them), and it's dismissed when the page reports
 * 100% loaded rather than on a timer.
 */
@Composable
private fun WebViewHost(viewModel: BrowserViewModel, webView: WebView?) {
    val progress by viewModel.loadProgress.collectAsStateWithLifecycle()
    var refreshing by remember { mutableStateOf(false) }
    val spinnerBackground = MaterialTheme.colorScheme.surface.toArgb()

    // The gesture starts the reload; the page finishing is what ends the spinner.
    LaunchedEffect(progress) {
        if (progress >= 100) refreshing = false
    }

    AndroidView(
        factory = { ctx ->
            SwipeRefreshLayout(ctx).apply {
                setColorSchemeColors(NourGold.toArgb(), NourEmber.toArgb(), NourRed.toArgb())
                setProgressBackgroundColorSchemeColor(spinnerBackground)
                setOnRefreshListener {
                    refreshing = true
                    viewModel.reload()
                }
            }
        },
        update = { layout ->
            layout.isRefreshing = refreshing
            val current = layout.getChildAt(0)
            if (current !== webView) {
                layout.removeAllViews()
                if (webView != null) {
                    // The same WebView instance is re-hosted across tab switches, so detach it from
                    // any previous parent first — that's what makes switching instant with no reload.
                    (webView.parent as? ViewGroup)?.removeView(webView)
                    layout.addView(webView)
                }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

// ---------------------------------------------------------------------------------------------
// New Tab page
// ---------------------------------------------------------------------------------------------

/**
 * NourTube's own landing page, replacing google.com. The wordmark, a search field, the sites the
 * user actually visits (ranked by their own visit counts, see [BrowserBookmarksStore]) and a card
 * back into the last page they were on.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NewTabPage(viewModel: BrowserViewModel, onSearchClick: () -> Unit) {
    val topSites by viewModel.topSites.collectAsStateWithLifecycle()
    val history by viewModel.historyEntries.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()
    val tiles = topSites.ifEmpty { defaultTopSites() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to NourRed.copy(alpha = 0.16f),
                    0.45f to Color.Transparent,
                ),
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(34.dp))
        Text(
            text = "NOUR",
            style = TextStyle(
                brush = Brush.horizontalGradient(NourLight),
                fontSize = 40.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1.5).sp,
            ),
        )
        Text(
            text = "نور",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            letterSpacing = 6.sp,
        )
        Spacer(Modifier.height(22.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f))
                .clickable { onSearchClick() }
                .padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                stringResource(R.string.br_search_or_type),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (isPrivate) {
            Spacer(Modifier.height(14.dp))
            Text(
                stringResource(R.string.br_private_tab_note),
                style = MaterialTheme.typography.labelSmall,
                color = NourGold,
                textAlign = TextAlign.Center,
            )
        }

        Spacer(Modifier.height(26.dp))
        SectionLabel(stringResource(R.string.br_top_sites))
        Spacer(Modifier.height(10.dp))

        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            userScrollEnabled = false,
        ) {
            items(tiles, key = { it.url }) { site ->
                // Long-press opens a menu rather than toggling. It used to pin whatever it touched,
                // so a long-press meant to remove a tile made it permanent instead — and pinned
                // tiles then survived every clear.
                var menuOpen by remember(site.url) { mutableStateOf(false) }
                Column(
                    modifier = Modifier.combinedClickable(
                        onClick = { viewModel.loadUrl(site.url) },
                        onLongClick = { menuOpen = true },
                    ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(if (site.isPinned) R.string.br_unpin else R.string.br_pin_first))
                            },
                            onClick = {
                                menuOpen = false
                                if (site.isPinned) viewModel.unpinTopSite(site.url)
                                else viewModel.pinTopSite(site.url)
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.br_remove)) },
                            onClick = {
                                menuOpen = false
                                viewModel.hideTopSite(site.url)
                            },
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = faviconUrl(site.url),
                            contentDescription = site.title,
                            modifier = Modifier.size(26.dp),
                            // Item 8 (NourTube2): a globe when the site's favicon is missing or fails.
                            error = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Public),
                            fallback = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Public),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = hostOf(site.url),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = if (site.isPinned) NourEmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item {
                Column(
                    modifier = Modifier.clickable { onSearchClick() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = stringResource(R.string.br_add_a_site),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        stringResource(R.string.br_add),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        val resume = history.firstOrNull()
        if (resume != null && !isPrivate) {
            Spacer(Modifier.height(24.dp))
            SectionLabel(stringResource(R.string.br_pick_up_where))
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .clickable { viewModel.loadUrl(resume.url) }
                    .padding(11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AsyncImage(
                    model = faviconUrl(resume.url),
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    error = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Public),
                    fallback = androidx.compose.ui.graphics.vector.rememberVectorPainter(Icons.Filled.Public),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(resume.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        hostOf(resume.url),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        letterSpacing = 1.6.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

// ---------------------------------------------------------------------------------------------
// Tab switcher
// ---------------------------------------------------------------------------------------------

/** The tab grid: live thumbnails, a private shelf, close buttons, and a slot to open a new tab. */
@Composable
private fun TabSwitcher(viewModel: BrowserViewModel) {
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val activeIsPrivate = tabs.firstOrNull { it.id == activeTabId }?.isPrivate ?: false
    var showPrivate by remember { mutableStateOf(activeIsPrivate) }
    val shown = tabs.filter { it.isPrivate == showPrivate }

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(false to R.string.br_tabs, true to R.string.br_private).forEach { (private, labelRes) ->
                val selected = showPrivate == private
                val count = tabs.count { it.isPrivate == private }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(
                            if (selected) Brush.horizontalGradient(listOf(NourEmber, NourRed))
                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)),
                        )
                        .clickable { showPrivate = private }
                        .padding(vertical = 7.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.br_tab_count, stringResource(labelRes), count),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(11.dp),
            verticalArrangement = Arrangement.spacedBy(11.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
            items(shown, key = { it.id }) { tab ->
                TabCard(
                    tab = tab,
                    isActive = tab.id == activeTabId,
                    onSelect = { viewModel.selectTab(tab.id) },
                    onClose = { viewModel.closeTab(tab.id) },
                )
            }
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(0.95f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                        .clickable { viewModel.newTab(isPrivate = showPrivate) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = stringResource(R.string.br_new_tab),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TabCard(tab: BrowserTab, isActive: Boolean, onSelect: () -> Unit, onClose: () -> Unit) {
    val title by tab.title.collectAsStateWithLifecycle()
    val url by tab.url.collectAsStateWithLifecycle()
    val thumbnail by tab.thumbnail.collectAsStateWithLifecycle()
    val accent = if (tab.isPrivate) NourGold else NourRed

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.95f)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .then(
                if (isActive) Modifier.background(accent.copy(alpha = 0.14f)) else Modifier,
            )
            .clickable { onSelect() },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (isNewTabUrl(url)) {
                Icon(Icons.Filled.Home, contentDescription = null, modifier = Modifier.size(14.dp), tint = accent)
            } else {
                AsyncImage(model = faviconUrl(url), contentDescription = null, modifier = Modifier.size(14.dp))
            }
            Text(
                text = title.ifBlank {
                    if (isNewTabUrl(url)) stringResource(R.string.br_new_tab) else hostOf(url)
                },
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.br_close_tab),
                modifier = Modifier.size(15.dp).clickable { onClose() },
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Private tabs deliberately show no thumbnail — a preview of a private page defeats the point.
        val bitmap = thumbnail?.takeUnless { tab.isPrivate || it.isRecycled }
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
            )
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    if (tab.isPrivate) Icons.Filled.Lock else Icons.Filled.Public,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Bottom bar, find bar, video pill
// ---------------------------------------------------------------------------------------------

/** Thumb-reachable navigation. In the tab switcher it swaps to switcher-specific actions. */
@Composable
private fun BrowserBottomBar(
    mode: BrowserMode,
    canGoBack: Boolean,
    canGoForward: Boolean,
    isPrivate: Boolean,
    tabCount: Int,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onHome: () -> Unit,
    onNewTab: () -> Unit,
    onCloseAll: () -> Unit,
    onShowTabs: () -> Unit,
    onShowPage: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (mode == BrowserMode.TABS) {
            IconButton(onClick = onNewTab) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.br_new_tab))
            }
            IconButton(onClick = onCloseAll) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = stringResource(R.string.br_close_all_tabs))
            }
            IconButton(onClick = onShowPage) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.br_back_to_page))
            }
        } else {
            IconButton(onClick = onBack, enabled = canGoBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.br_back))
            }
            IconButton(onClick = onForward, enabled = canGoForward) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = stringResource(R.string.br_forward))
            }
            // Home = the owner's site; "+" = a blank New Tab page to browse anywhere else.
            IconButton(onClick = onHome) {
                Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.br_home_page))
            }
            IconButton(onClick = onNewTab) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.br_new_tab))
            }
            IconButton(onClick = onShowTabs) {
                TabCounter(count = tabCount, isPrivate = isPrivate, onClick = onShowTabs)
            }
        }
    }
}

/** Find in page: the query, a live match counter, step arrows, dismiss. */
@Composable
private fun FindBar(viewModel: BrowserViewModel, query: String) {
    val matches by viewModel.findMatches.collectAsStateWithLifecycle()
    val current = matches.first
    val total = matches.second
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextField(
            value = query,
            onValueChange = viewModel::onFindQueryChanged,
            singleLine = true,
            modifier = Modifier.weight(1f),
            placeholder = { Text(stringResource(R.string.br_find_in_page)) },
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
        )
        Text(
            text = stringResource(R.string.br_find_counter, current, total),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton(onClick = { viewModel.findNext(false) }, enabled = total > 0) {
            Icon(Icons.Filled.KeyboardArrowUp, contentDescription = stringResource(R.string.br_previous_match))
        }
        IconButton(onClick = { viewModel.findNext(true) }, enabled = total > 0) {
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = stringResource(R.string.br_next_match))
        }
        IconButton(onClick = { viewModel.closeFindInPage() }) {
            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.br_close_find))
        }
    }
}

/**
 * Wraps [VideoPill] in its enter/exit animation. Its own composable so `AnimatedVisibility` resolves
 * to the plain overload — called inline it would bind to the enclosing `ColumnScope`'s version.
 */
@Composable
private fun VideoPillHost(
    visible: Boolean,
    canPlay: Boolean,
    canDownload: Boolean,
    unsupportedSite: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onRecord: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) {
        VideoPill(
            canPlay = canPlay,
            canDownload = canDownload,
            unsupportedSite = unsupportedSite,
            onPlay = onPlay,
            onDownload = onDownload,
            onRecord = onRecord,
        )
    }
}

/**
 * The floating control that replaced the always-on "Play in NourTube" banner. It rises only when the
 * page actually has a video, and on a site that only exposes a `blob:` (Facebook/Instagram) it offers
 * screen record instead of a Play button that would fail.
 */
@Composable
private fun VideoPill(
    canPlay: Boolean,
    canDownload: Boolean,
    unsupportedSite: String?,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onRecord: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Filled.PlayCircle, contentDescription = null, modifier = Modifier.size(18.dp), tint = NourEmber)
        Text(
            text = when {
                canPlay -> stringResource(R.string.br_video_on_page)
                unsupportedSite != null -> stringResource(R.string.br_record_site, unsupportedSite)
                else -> stringResource(R.string.br_media_found)
            },
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
        )
        if (canPlay) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(NourEmber, NourRed)))
                    .clickable { onPlay() }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    stringResource(R.string.br_play),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        } else {
            IconButton(onClick = onRecord, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Filled.FiberManualRecord,
                    contentDescription = stringResource(R.string.br_screen_record),
                    tint = NourRed,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        if (canDownload) {
            IconButton(onClick = onDownload, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Filled.Download,
                    contentDescription = stringResource(R.string.br_download_this_video),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Menu sheet
// ---------------------------------------------------------------------------------------------

/**
 * One sheet holding everything the old toolbar crowded in: page actions on top as big touch targets,
 * then a scannable list. Bottom-anchored, so it opens where the thumb already is.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserMenuSheet(
    viewModel: BrowserViewModel,
    canPlay: Boolean,
    canDownload: Boolean,
    isScreenRecording: Boolean,
    onDismiss: () -> Unit,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onRecord: () -> Unit,
    onShare: () -> Unit,
    onOpenVpn: () -> Unit,
    onOpenBookmarks: () -> Unit,
    onLockScreen: () -> Unit,
    onDownloadWithQuality: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val adBlock by viewModel.adBlockEnabled.collectAsStateWithLifecycle()
    val isBookmarked by viewModel.isCurrentPageBookmarked.collectAsStateWithLifecycle()
    val isDesktop by viewModel.isDesktopMode.collectAsStateWithLifecycle()
    val isPrivate by viewModel.isPrivate.collectAsStateWithLifecycle()
    val vpnState by viewModel.vpnState.collectAsStateWithLifecycle()
    val vpnServer by viewModel.vpnSelectedServer.collectAsStateWithLifecycle()

    fun close(action: () -> Unit) {
        action()
        onDismiss()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceAround,
            ) {
                QuickAction(
                    icon = if (isBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                    label = stringResource(if (isBookmarked) R.string.br_saved else R.string.br_save),
                    highlighted = isBookmarked,
                ) { close { viewModel.toggleBookmark() } }
                QuickAction(Icons.Filled.Share, stringResource(R.string.br_share)) { close(onShare) }
                QuickAction(
                    Icons.Filled.PlayCircle,
                    stringResource(R.string.br_play_here),
                    highlighted = canPlay,
                ) { close(onPlay) }
                QuickAction(
                    Icons.Filled.Download,
                    stringResource(R.string.br_download),
                    highlighted = canDownload,
                ) { close(onDownload) }
                QuickAction(
                    icon = Icons.Filled.FiberManualRecord,
                    label = stringResource(if (isScreenRecording) R.string.br_stop else R.string.br_record),
                    highlighted = isScreenRecording,
                ) { close(onRecord) }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            MenuRow(
                icon = Icons.Filled.Download,
                label = stringResource(R.string.br_download_quality),
                subtitle = stringResource(R.string.br_download_quality_sub),
            ) { close(onDownloadWithQuality) }
            MenuRow(
                icon = Icons.Filled.Block,
                label = stringResource(R.string.br_ad_block),
                subtitle = stringResource(R.string.br_ad_block_sub),
                trailing = { Switch(checked = adBlock, onCheckedChange = { viewModel.toggleAdBlock() }) },
            ) { viewModel.toggleAdBlock() }
            MenuRow(Icons.Filled.Add, stringResource(R.string.br_new_tab)) { close { viewModel.newTab() } }
            MenuRow(Icons.Filled.Lock, stringResource(R.string.br_new_private_tab)) {
                close { viewModel.newTab(isPrivate = true) }
            }
            MenuRow(Icons.Filled.Search, stringResource(R.string.br_find_in_page)) {
                close { viewModel.openFindInPage() }
            }
            MenuRow(Icons.Filled.Lock, stringResource(R.string.br_lock_screen)) { close { onLockScreen() } }
            MenuRow(
                icon = if (isDesktop) Icons.Filled.DesktopWindows else Icons.Filled.Public,
                label = stringResource(R.string.br_desktop_site),
                trailing = { Switch(checked = isDesktop, onCheckedChange = { close { viewModel.toggleDesktopMode() } }) },
            ) { close { viewModel.toggleDesktopMode() } }
            MenuRow(
                icon = Icons.Filled.VpnKey,
                label = stringResource(R.string.br_vpn),
                subtitle = when (vpnState) {
                    VpnConnectionState.Connected ->
                        vpnServer?.serverName ?: stringResource(R.string.br_vpn_connected)
                    VpnConnectionState.Connecting -> stringResource(R.string.br_vpn_connecting)
                    else -> stringResource(R.string.br_vpn_not_connected)
                },
                tint = if (vpnState == VpnConnectionState.Connected) SecureGreen else null,
            ) { close(onOpenVpn) }
            MenuRow(Icons.Filled.History, stringResource(R.string.br_bookmarks_history)) { close(onOpenBookmarks) }
            MenuRow(
                icon = Icons.Filled.DeleteSweep,
                label = stringResource(R.string.br_clear_data),
                subtitle = stringResource(R.string.br_clear_data_note),
            ) { close { viewModel.clearBrowsingData() } }
            if (isPrivate) {
                Text(
                    stringResource(R.string.br_private_cookie_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Column(
        modifier = Modifier.clickable { onClick() }.padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(
                    if (highlighted) Brush.linearGradient(listOf(NourEmber, NourRed))
                    else Brush.linearGradient(
                        listOf(
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
                        ),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (highlighted) Color.White else LocalContentColor.current,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
    }
}

@Composable
private fun MenuRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    subtitle: String? = null,
    tint: Color? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 18.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = tint ?: LocalContentColor.current)
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = tint ?: MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing?.invoke()
    }
}

/** Saved pages and recent history in one sheet — both previously buried in a dropdown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarksAndHistorySheet(viewModel: BrowserViewModel, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val bookmarks by viewModel.bookmarkEntries.collectAsStateWithLifecycle()
    val history by viewModel.historyEntries.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 16.dp)) {
            item {
                Text(
                    stringResource(R.string.br_bookmarks),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            if (bookmarks.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.br_no_bookmarks),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            items(bookmarks) { bookmark ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.loadUrl(bookmark.url); onDismiss() }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(model = faviconUrl(bookmark.url), contentDescription = null, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(bookmark.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stripScheme(bookmark.url), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(R.string.br_remove_bookmark),
                        modifier = Modifier.size(16.dp).clickable { viewModel.removeBookmark(bookmark.url) },
                    )
                }
            }
            item {
                HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.br_history),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(R.string.br_clear),
                        style = MaterialTheme.typography.labelMedium,
                        color = NourRed,
                        modifier = Modifier.clickable { viewModel.clearHistory() },
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            items(history) { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { viewModel.loadUrl(entry.url); onDismiss() }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AsyncImage(model = faviconUrl(entry.url), contentDescription = null, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(entry.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(stripScheme(entry.url), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// VPN sheet
// ---------------------------------------------------------------------------------------------

/**
 * The browser's VPN control: live status, the real country/server catalog from VPN Gate, and the
 * import-your-own-`.ovpn` path. Stays honest — when the list can't be fetched it says why rather
 * than silently showing nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun VpnSheet(
    viewModel: BrowserViewModel,
    onConnect: (VpnServerConfig) -> Unit,
    onImportConfigFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val state by viewModel.vpnState.collectAsStateWithLifecycle()
    val statusMessage by viewModel.vpnStatusMessage.collectAsStateWithLifecycle()
    val selectedServer by viewModel.vpnSelectedServer.collectAsStateWithLifecycle()
    val countries by viewModel.vpnCountries.collectAsStateWithLifecycle()
    val isLoading by viewModel.isLoadingVpnServers.collectAsStateWithLifecycle()
    val loadError by viewModel.vpnLoadError.collectAsStateWithLifecycle()
    val connectionLog by viewModel.vpnConnectionLog.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) { viewModel.loadVpnServers() }
    var expandedCountry by remember { mutableStateOf<String?>(null) }
    var pastedConfig by remember { mutableStateOf("") }
    // The name shown for a hand-pasted config; a label, so it follows the app language.
    val pastedConfigName = stringResource(R.string.br_pasted_config)
    var showImport by remember { mutableStateOf(false) }

    val statusColor = when (state) {
        VpnConnectionState.Connected -> SecureGreen
        VpnConnectionState.Connecting -> Color(0xFFF9A825)
        VpnConnectionState.Failed -> Color(0xFFC62828)
        VpnConnectionState.Disconnected -> Color.Gray
    }
    val statusLabel = when (state) {
        VpnConnectionState.Connected -> stringResource(R.string.br_vpn_connected)
        VpnConnectionState.Connecting -> stringResource(R.string.br_vpn_connecting)
        else -> stringResource(R.string.br_vpn_not_connected)
    }

    // One LazyColumn for the whole sheet. 0.20.0 nested a LazyColumn inside the sheet's own Column,
    // which is a scrollable inside a scrollable — the arrangement Compose measures badly and the
    // most likely reason tapping a country took the app down. Everything is items() now, so there is
    // exactly one scrolling container.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            contentPadding = PaddingValues(bottom = 28.dp),
        ) {
            item {
                Text(stringResource(R.string.br_vpn), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(statusColor))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = buildString {
                            append(statusLabel)
                            selectedServer?.let { append(" · ${it.serverName}") }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = statusColor,
                    )
                }
                statusMessage?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state == VpnConnectionState.Connecting || state == VpnConnectionState.Connected) {
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { viewModel.disconnectVpn() }) {
                        Text(stringResource(R.string.br_disconnect))
                    }
                }
                // 0.20.4: OpenVPN's own log, in the app. The tunnel not coming up is invisible
                // otherwise — the status line can say "Connecting…" forever without saying why.
                // Only shown once there's something to show, so it never clutters a clean sheet.
                if (connectionLog.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(R.string.br_connection_log),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            clipboard.setText(AnnotatedString(connectionLog.joinToString(separator = "\n")))
                        }) { Text(stringResource(R.string.br_copy)) }
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                            .verticalScroll(rememberScrollState())
                            .padding(10.dp),
                    ) {
                        // Newest last, matching how a log reads.
                        connectionLog.forEach { line ->
                            Text(
                                line,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.br_log_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    stringResource(R.string.br_vpn_gate_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showImport = !showImport }.padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.br_import_ovpn),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Icon(if (showImport) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                }
                if (showImport) {
                    Text(
                        stringResource(R.string.br_import_ovpn_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onImportConfigFile) { Text(stringResource(R.string.br_pick_ovpn)) }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = pastedConfig,
                        onValueChange = { pastedConfig = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp, max = 200.dp),
                        placeholder = { Text(stringResource(R.string.br_paste_ovpn)) },
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            onConnect(
                                VpnServerConfig(pastedConfigName, pastedConfig, "manual"),
                            )
                        },
                        enabled = pastedConfig.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.br_connect_pasted)) }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(8.dp))
            }

            when {
                isLoading -> item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp))
                        Text(
                            stringResource(R.string.br_fetching_servers),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                countries.isEmpty() -> item {
                    Text(
                        loadError ?: stringResource(R.string.br_servers_failed),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = { viewModel.loadVpnServers(forceRefresh = true) }) {
                        Text(stringResource(R.string.br_retry))
                    }
                }
                else -> {
                    items(countries, key = { it.country }) { country ->
                        val expanded = expandedCountry == country.country
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedCountry = if (expanded) null else country.country }
                                    .padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (country.flag.isNotBlank()) {
                                    Text(country.flag, style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.width(10.dp))
                                }
                                Text(country.country, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${country.servers.size}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                                Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
                            }
                            if (expanded) {
                                country.servers.forEach { server ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onConnect(server) }
                                            .padding(start = 16.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(server.serverName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

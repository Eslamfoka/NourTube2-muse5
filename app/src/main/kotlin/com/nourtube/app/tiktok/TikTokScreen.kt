package com.nourtube.app.tiktok

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.material.icons.filled.Pause
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import com.nourtube.app.core.ui.text.asString

/**
 * The TikTok tab (Round 10): a full-screen vertical swipe feed. Only the on-screen page plays; the
 * others are paused. A right-side action rail gives favorite / download / share; a top bar switches
 * between Trending / Favorites and offers search + @user / #hashtag lookup. Honest empty/error
 * states reflect TikTok's anti-scraping limits (see TikTokSource/TikTokViewModel).
 */
@Composable
fun TikTokScreen(
    viewModel: TikTokViewModel = hiltViewModel(),
    /**
     * v1.11.8: opens the Links & Shared section. Pasted and shared links live there now -- they are
     * saved items that play in the real player, not one-shot views the next search replaces.
     */
    onOpenLinksAndShared: () -> Unit = {},
    /** Opens the WhatsApp status/chat-media saver — statuses expire, so it lives one tap away. */
    onOpenWhatsAppSaver: () -> Unit = {},
    /** "Download from a link" (paste any public video link, pick a quality). */
    onOpenLinkDownload: () -> Unit = {},
    /** The Download Manager (pause/resume, favorites, settings). */
    onOpenDownloadManager: () -> Unit = {},
    /**
     * v1.11.8: hands a feed video to the SHARED NourTube player, with the position the preview had
     * reached. The screen itself knows nothing about navigation or the external-video registry --
     * it just reports which video was tapped.
     */
    onOpenInPlayer: (TikTokVideo, Long) -> Unit = { _, _ -> },
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val feedKind by viewModel.feedKind.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteIds.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    // Round 11: the search box is open by default — pasting a TikTok link is the primary action.
    var showSearch by remember { mutableStateOf(true) }
    // v1.9.3: the same screen lock as every other player (owner request). Input-only — the feed
    // keeps playing, it just stops reacting, which matters most here: this is a vertical pager, so
    // an accidental brush of the thumb normally skips to another video.
    var isLocked by remember { mutableStateOf(false) }
    // Download opens the quality sheet (all qualities, pause/resume in the Download Manager).
    var qualityFor by remember { mutableStateOf<TikTokVideo?>(null) }
    qualityFor?.let { video ->
        com.nourtube.app.feature.downloads.ytdlp.LinkQualitySheet(
            request = com.nourtube.app.feature.downloads.ytdlp.QualityRequest(
                pageUrl = video.webUrl,
                // The description is the real title (Facebook/Instagram/X items have a site name as "author").
                title = video.description.takeIf { it.isNotBlank() }?.take(120)
                    ?: listOfNotNull("TikTok", video.author.takeIf { it.isNotBlank() }?.let { "@$it" }).joinToString(" "),
                directUrl = video.playUrl,
            ),
            onDismiss = { qualityFor = null },
        )
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when (val state = uiState) {
            TikTokUiState.Loading -> CircularProgressIndicator(
                Modifier.align(Alignment.Center),
                color = Color.White,
            )
            // Round 12 polish: empty/error read as a designed state, not a bare wall of text.
            // Bottom-aligned: the top overlay (actions, tabs, search, hint) is tall now, and a
            // centred card ran under the hint text.
            // NourTube2: keep clear of the tall top overlay (fixed top inset) and scroll if the phone is short.
            is TikTokUiState.Empty -> Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(top = 250.dp, bottom = 16.dp)
                    .verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.Bottom,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TikTokMessageCard(state.message.asString())
                // NourTube2 (item 5): quick actions so the empty area is useful.
                val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
                @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    androidx.compose.material3.OutlinedButton(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp), onClick = {
                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                        if (pasted.isNotEmpty()) query = pasted
                    }) { Text(stringResource(R.string.tiktok_paste_link), maxLines = 1, softWrap = false) }
                    androidx.compose.material3.OutlinedButton(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp), onClick = { viewModel.showFavorites() }) {
                        Text(stringResource(R.string.tiktok_favorites), maxLines = 1, softWrap = false)
                    }
                    androidx.compose.material3.OutlinedButton(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp), onClick = { viewModel.loadTrending() }) {
                        Text(stringResource(R.string.tiktok_for_you), maxLines = 1, softWrap = false)
                    }
                }
            }
            is TikTokUiState.Error -> TikTokMessageCard(
                state.message.asString(),
                Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
            )
            is TikTokUiState.Content -> TikTokPager(
                videos = state.videos,
                favoriteIds = favoriteIds,
                onToggleFavorite = viewModel::toggleFavorite,
                onDownload = { qualityFor = it },
                onOpenInPlayer = onOpenInPlayer,
            )
        }

        // Top overlay: feed switch + search. Hidden while locked, like every other player's chrome.
        if (!isLocked) Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(8.dp)) {
            // Two rows: the actions on top, the four tabs below with the full width. In one row the
            // tabs were squeezed (one letter per line) or pushed off-screen on a 360dp phone.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                IconButton(onClick = onOpenDownloadManager) {
                    Icon(Icons.Filled.Download, stringResource(R.string.tiktok_download_manager), tint = Color.White)
                }
                IconButton(onClick = onOpenWhatsAppSaver) {
                    Icon(
                        Icons.Filled.Bookmark,
                        contentDescription = stringResource(R.string.tiktok_whatsapp_saver),
                        tint = androidx.compose.ui.graphics.Color(0xFF25D366),
                    )
                }
                IconButton(onClick = { showSearch = !showSearch }) {
                    Icon(Icons.Filled.Search, stringResource(R.string.tiktok_search), tint = Color.White)
                }
                com.nourtube.app.core.ui.components.NourLockButton(onClick = { isLocked = true })
            }
            TabRow(
                selectedTabIndex = when (feedKind) {
                    TikTokFeedKind.Favorites -> 1
                    TikTokFeedKind.Imported -> 2
                    else -> 0
                },
                containerColor = Color.Transparent,
                contentColor = Color.White,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Tab(
                    selected = feedKind != TikTokFeedKind.Favorites && feedKind != TikTokFeedKind.Imported,
                    onClick = { viewModel.loadTrending() },
                    modifier = Modifier.height(48.dp),
                ) { TabLabel(stringResource(R.string.tiktok_for_you)) }
                Tab(
                    selected = feedKind == TikTokFeedKind.Favorites,
                    onClick = { viewModel.showFavorites() },
                    modifier = Modifier.height(48.dp),
                ) { TabLabel(stringResource(R.string.tiktok_favorites)) }
                // v1.11.8: "Links" opens the full Links & Shared section, where pasted and
                // shared links live as a proper list -- thumbnail, source, duration, watched
                // state -- and play in the SHARED NourTube player rather than this preview.
                Tab(
                    selected = feedKind == TikTokFeedKind.Imported,
                    onClick = onOpenLinksAndShared,
                    modifier = Modifier.height(48.dp),
                ) { TabLabel(stringResource(R.string.tiktok_links)) }
                Tab(
                    selected = false,
                    onClick = onOpenLinkDownload,
                    modifier = Modifier.height(48.dp),
                ) { TabLabel(stringResource(R.string.tiktok_download_tab)) }
            }
            if (showSearch) {
                // Round 13: searches run on the keyboard's Search action, not on every keystroke
                // (the old 600ms debounce fired a network call per typed character). Pasted LINKS
                // still auto-resolve below — pasting is a single event, not typing.
                fun runQuery() {
                    val q = query.trim()
                    if (q.length < 2) return
                    when {
                        q.contains("http") || q.contains("tiktok.com") -> viewModel.resolveLink(q)
                        q.startsWith("@") -> viewModel.loadUser(q)
                        q.startsWith("#") -> viewModel.loadHashtag(q)
                        else -> viewModel.loadSearch(q)
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = {
                        Text(
                            stringResource(R.string.tiktok_search_placeholder),
                            color = Color.White.copy(alpha = 0.6f),
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { runQuery() }),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // Speak a search or a creator's name instead of typing it.
                            com.nourtube.app.core.ui.voice.VoiceSearchButton(
                                uiLanguage = java.util.Locale.getDefault().language,
                                onResult = { spoken -> query = spoken; runQuery() },
                                tint = Color.White,
                            )
                            IconButton(onClick = { runQuery() }) {
                                Icon(Icons.Filled.Search, stringResource(R.string.tiktok_go), tint = Color.White)
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    stringResource(R.string.tiktok_note),
                    color = Color.White.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }

        // LAST child of the screen Box: covers the pager and the chrome, swallowing every touch.
        if (isLocked) {
            com.nourtube.app.core.ui.components.NourScreenLock(onUnlock = { isLocked = false })
        }
    }

    // Pasted links auto-resolve (a paste lands as one big onValueChange, so this fires once);
    // typed text waits for the explicit Search action above.
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.startsWith("http") || q.contains("tiktok.com/")) {
            delay(400)
            viewModel.resolveLink(q)
        }
    }
}

/** Frosted message card with a music-note medallion — the tab's empty/error state (Round 12). */
@Composable
private fun TikTokMessageCard(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .padding(16.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(Color(0xFFE50914).copy(alpha = 0.25f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.MusicNote,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(26.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            message,
            color = Color.White.copy(alpha = 0.9f),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun TikTokPager(
    videos: List<TikTokVideo>,
    favoriteIds: Set<String>,
    onToggleFavorite: (TikTokVideo) -> Unit,
    onDownload: (TikTokVideo) -> Unit,
    onOpenInPlayer: (TikTokVideo, Long) -> Unit,
) {
    val pagerState = rememberPagerState(pageCount = { videos.size })
    // Feature 3 (Dec 6): leaving the app (Home / screen lock / app-switch = ON_STOP) while the
    // feed plays hands the clip to TikTokAudioService — background AUDIO with a media
    // notification, the feed-side answer to IptvPlaybackService. ON_START stops the service so it
    // never doubles the preview, which resumes from its own position. PiP never reaches ON_STOP.
    val bgContext = LocalContext.current.applicationContext
    val bgLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(bgLifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                    val snap = TikTokBackgroundHandoff.snapshot()
                    if (snap != null) {
                        runCatching {
                            androidx.core.content.ContextCompat.startForegroundService(
                                bgContext,
                                Intent(bgContext, TikTokAudioService::class.java).apply {
                                    action = ACTION_TIKTOK_PLAY_AUDIO
                                    putExtra(EXTRA_TIKTOK_STREAM_URL, snap.url)
                                    putExtra(EXTRA_TIKTOK_TITLE, snap.title)
                                    putExtra(EXTRA_TIKTOK_POSITION_MS, snap.positionMs)
                                },
                            )
                        }
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    runCatching {
                        bgContext.startService(
                            Intent(bgContext, TikTokAudioService::class.java).apply {
                                action = ACTION_TIKTOK_PLAYBACK_STOP
                            },
                        )
                    }
                }
                else -> Unit
            }
        }
        bgLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { bgLifecycleOwner.lifecycle.removeObserver(observer) }
    }
    VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
        val video = videos[page]
        val isActive = pagerState.currentPage == page
        // Round 23: tap the video to pause/resume. Reset to playing whenever the active page changes
        // so a new swiped-to video always starts playing.
        var userPaused by remember(page) { mutableStateOf(false) }
        LaunchedEffect(isActive) { if (!isActive) userPaused = false }
        Box(Modifier.fillMaxSize()) {
            // v1.11.8: tapping the video opens the SHARED NourTube player, carrying the preview's
            // position over so it continues rather than restarts. Pause is now an explicit control
            // on the rail, because tap has the more useful job.
            TikTokVideoPlayer(
                url = video.playUrl,
                // The description is the real title; fall back to the author tag (same rule as the
                // download sheet above).
                title = video.description.takeIf { it.isNotBlank() }?.take(120)
                    ?: listOfNotNull("TikTok", video.author.takeIf { it.isNotBlank() }?.let { "@$it" }).joinToString(" "),
                isActive = isActive,
                paused = userPaused,
                onOpenInPlayer = { positionMs -> onOpenInPlayer(video, positionMs) },
            )

            // Big play glyph while paused (TikTok-style). Tapping it resumes the preview rather
            // than opening the player, so a paused clip can be restarted in place.
            if (isActive && userPaused) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { userPaused = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = stringResource(R.string.tiktok_play),
                        tint = Color.White,
                        modifier = Modifier.size(44.dp),
                    )
                }
            }

            // Bottom-left caption / author.
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(0.8f)
                    .padding(12.dp),
            ) {
                if (video.author.isNotBlank()) {
                    Text("@${video.author}", color = Color.White, fontWeight = FontWeight.Bold)
                }
                if (video.description.isNotBlank()) {
                    Text(
                        video.description,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            // Right action rail.
            Column(
                Modifier.align(Alignment.CenterEnd).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // Round 13: rail icons sit in scrim circles so they stay readable over bright video.
                @Composable
                fun RailButton(onClick: () -> Unit, content: @Composable () -> Unit) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.35f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        IconButton(onClick = onClick) { content() }
                    }
                }

                // Pause/resume the preview. Tap-on-video now opens the shared player, so this is
                // where pausing in place lives.
                RailButton(onClick = { userPaused = !userPaused }) {
                    Icon(
                        if (userPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = stringResource(
                            if (userPaused) R.string.tiktok_play else R.string.tiktok_pause,
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                val isFav = video.id in favoriteIds
                RailButton(onClick = { onToggleFavorite(video) }) {
                    Icon(
                        if (isFav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = stringResource(R.string.tiktok_favorite),
                        tint = if (isFav) Color(0xFFE53935) else Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                RailButton(onClick = { onDownload(video) }) {
                    Icon(
                        Icons.Filled.Download,
                        stringResource(R.string.tiktok_download),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
                val context = LocalContext.current
                RailButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, video.webUrl)
                    }
                    context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) {
                    Icon(
                        Icons.Filled.Share,
                        stringResource(R.string.tiktok_share),
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TikTokVideoPlayer(
    url: String,
    title: String,
    isActive: Boolean,
    paused: Boolean,
    onOpenInPlayer: (positionMs: Long) -> Unit,
) {
    val context = LocalContext.current

    // v1.11.8: Media3, not libVLC. The owner asked for one player everywhere; running a second
    // engine here meant a second set of behaviours -- its own audio focus, its own seek gesture,
    // its own error handling -- for a job the shared player already does.
    //
    // This is a session-less PREVIEW, deliberately. PlaybackService hosts exactly one MediaSession
    // (the notification, PiP, background playback and the queue all key off it) and a VerticalPager
    // keeps about three pages composed. If each page owned the session, swiping would repeatedly
    // hijack the media notification and stop whatever the user actually had playing. So the preview
    // stays local, and TAPPING hands the video to the real shared player -- which is where resume,
    // PiP, background playback, speed, subtitles, the queue and the error messages all live.
    val exoPlayer = remember {
        ExoPlayer.Builder(context)
            // v1.11.12: shared HTTP stack -- browser User-Agent and cross-protocol redirects.
            // NOT a proven fix for "the TikTok section doesn't work": the User-Agent theory was
            // measured and DISPROVEN (both CDNs answer 206 to Media3's default agent). Kept because
            // refusing https->http redirects is a real failure mode. See MediaHttpFactory.
            .setMediaSourceFactory(
                com.nourtube.app.player.MediaHttpFactory.mediaSourceFactory(context),
            )
            .build().apply {
            repeatMode = Player.REPEAT_MODE_ONE // loop the clip, TikTok-style
            // Let Media3 duck/pause for other apps rather than fighting them -- what VlcAudioFocus
            // was hand-rolling on the libVLC path.
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
        }
    }

    DisposableEffect(Unit) {
        onDispose { exoPlayer.release() }
    }

    // Feature 3 (Dec 6): the active page registers itself for the background-audio handoff (see
    // TikTokBackgroundHandoff); a swipe replaces the registration, a disposed page clears only
    // its own.
    DisposableEffect(url, isActive, paused) {
        if (isActive) {
            TikTokBackgroundHandoff.register(
                url = url,
                title = title,
                position = { runCatching { exoPlayer.currentPosition }.getOrDefault(0L) },
                isPlaying = { !paused && runCatching { exoPlayer.isPlaying }.getOrDefault(false) },
            )
        }
        onDispose { if (isActive) TikTokBackgroundHandoff.unregister(url) }
    }

    // Only the on-screen page plays; others pause to save CPU, battery and data. A user pause keeps
    // the active page loaded but stopped.
    LaunchedEffect(isActive, url, paused) {
        if (isActive) {
            if (exoPlayer.currentMediaItem == null) {
                exoPlayer.setMediaItem(MediaItem.fromUri(url))
                exoPlayer.prepare()
            }
            exoPlayer.playWhenReady = !paused
        } else {
            exoPlayer.playWhenReady = false
        }
    }

    // The Round 26 horizontal seek gesture is deliberately GONE. It was a second, ad-hoc player
    // experience -- exactly what v1.11.8 removes -- and seeking now belongs to the shared player a
    // tap opens. Vertical drags still page between videos.
    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false // a preview; controls live in the real player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        // Tap anywhere on the video to open it in the shared NourTube player, continuing from where
        // the preview had got to rather than restarting.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { onOpenInPlayer(runCatching { exoPlayer.currentPosition }.getOrDefault(0L)) },
        )
    }
}

/** One line, never wrapped letter by letter; long words end in "…". */
@Composable
private fun TabLabel(text: String) {
    // Content-slot tabs (no 16dp side padding of the text slot) + labelLarge 14sp: "Favorites"
    // and "Download" fit a quarter of a 360dp row. With the text slot they were cut to "Favorit…".
    Text(
        text,
        color = Color.White,
        style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
        maxLines = 1,
        softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
    )
}

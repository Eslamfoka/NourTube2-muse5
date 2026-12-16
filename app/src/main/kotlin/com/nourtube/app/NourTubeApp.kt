package com.nourtube.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.res.stringResource
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ConnectedTv
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicVideo
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.nourtube.app.browser.BrowserScreen
import com.nourtube.app.whatsapp.WhatsAppStatusScreen
import com.nourtube.app.core.ui.components.MiniPlayerBar
import com.nourtube.app.core.ui.components.NourTubeTopBar
import com.nourtube.app.core.ui.theme.NourTubeTheme
import com.nourtube.app.feature.browse.BrowseScreen
import com.nourtube.app.feature.browse.ChannelScreen
import com.nourtube.app.feature.browse.NotificationsScreen
import com.nourtube.app.feature.browse.SearchScreen
import com.nourtube.app.feature.browse.ReorderChannelsScreen
import com.nourtube.app.feature.browse.SubscriptionsScreen
import com.nourtube.app.feature.downloads.DownloadManagerScreen
import com.nourtube.app.feature.downloads.DownloadsScreen
import com.nourtube.app.feature.library.HistoryScreen
import com.nourtube.app.feature.library.LibraryScreen
import com.nourtube.app.feature.library.LikedScreen
import com.nourtube.app.feature.library.PlaylistDetailScreen
import com.nourtube.app.feature.library.PlaylistsScreen
import com.nourtube.app.feature.library.WatchLaterScreen
import com.nourtube.app.feature.library.WatchedScreen
import com.nourtube.app.iptv.ACTION_IPTV_PLAYBACK_STOP
import com.nourtube.app.iptv.ACTION_IPTV_PLAY_AUDIO
import com.nourtube.app.iptv.EXTRA_IPTV_POSITION_MS
import com.nourtube.app.iptv.EXTRA_IPTV_REOPEN_ROUTE
import com.nourtube.app.iptv.EXTRA_IPTV_STREAM_URL
import com.nourtube.app.iptv.EXTRA_IPTV_TITLE
import com.nourtube.app.iptv.IptvBrowseScreen
import com.nourtube.app.iptv.IptvCatchUpScreen
import com.nourtube.app.iptv.IptvPlaybackService
import com.nourtube.app.iptv.IptvEpgScreen
import com.nourtube.app.iptv.IptvGuideScreen
import com.nourtube.app.iptv.IptvHomeScreen
import com.nourtube.app.iptv.IptvLiveScreen
import com.nourtube.app.iptv.IptvLoginForm
import com.nourtube.app.iptv.IptvMasterSearchScreen
import com.nourtube.app.iptv.IptvMovieDetailScreen
import com.nourtube.app.iptv.IptvMultiScreen
import com.nourtube.app.iptv.IptvPlayerScreen
import com.nourtube.app.iptv.IptvSeriesDetailScreen
import com.nourtube.app.library.api.UserProfile
import com.nourtube.app.onboarding.OnboardingScreen
import com.nourtube.app.player.PlayerScreen
import com.nourtube.app.popup.EXTRA_POPUP_VIDEO_ID
import com.nourtube.app.popup.PopupPlayerService
import com.nourtube.app.popup.shouldRequestOverlayPermission
import com.nourtube.app.record.ACTION_START_SCREEN_RECORD
import com.nourtube.app.record.ACTION_STOP_SCREEN_RECORD
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_DATA
import com.nourtube.app.record.EXTRA_SCREEN_RECORD_RESULT_CODE
import com.nourtube.app.record.ScreenRecordService
import com.nourtube.app.startup.StartupWebsiteLauncher
import com.nourtube.app.update.RemoteUpdateGate
import com.nourtube.app.vip.ui.VipPaywallScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.system.exitProcess

/**
 * How stale a [QueueNavigationRequest] may be and still open the player screen.
 *
 * An advance now completes with no UI at all (v1.11.4), so this request can be sitting there from
 * any point in a long background-listening session. Acting on a fresh one is the auto-advance the
 * user is watching happen; acting on an hour-old one would just hijack wherever they reopened the
 * app to. A minute covers "the app was backgrounded/rotated across the advance" and nothing more.
 */
private const val QUEUE_NAVIGATION_MAX_AGE_MS = 60_000L

private const val ROUTE_HOME = "home"
// Round 10: the Music tab was replaced by a TikTok section (the route key is kept as "music" only
// where TAB_ROUTES back-stack identity matters — the destination + nav item are now TikTok).
private const val ROUTE_TIKTOK = "tiktok"
private const val ROUTE_SUBSCRIPTIONS = "subscriptions"
private const val ROUTE_LIBRARY = "library"
private const val ROUTE_BROWSER = "browser"
private const val ROUTE_IPTV = "iptv"
// Round 16: free/open live TV (iptv-org playlists, no accounts) — separate from the Xtream section.
private const val ROUTE_NOUR_TV = "nourTv"
private const val ROUTE_IPTV_BROWSE = "iptvBrowse/{section}?rowId={rowId}"
// The three partitions' category-divisions screen (owner feedback on build 1027).
private const val ROUTE_IPTV_DIVISIONS = "iptvDivisions/{section}"
private const val ROUTE_IPTV_LIVE = "iptvLive?categoryId={categoryId}&streamId={streamId}"
private const val ROUTE_IPTV_MASTER_SEARCH = "iptvMasterSearch"
private const val ROUTE_IPTV_EPG = "iptvEpg"
private const val ROUTE_IPTV_GUIDE = "iptvGuide"
private const val ROUTE_IPTV_MULTI = "iptvMultiScreen"
private const val ROUTE_IPTV_CATCH_UP = "iptvCatchUp"
private const val ROUTE_IPTV_QUEUE = "iptvQueue"
private const val ROUTE_IPTV_PLAYER =
    "iptvPlayer/{kind}/{id}/{ext}/{title}?seriesId={seriesId}&season={season}"
private const val ROUTE_IPTV_SERIES = "iptvSeries/{seriesId}/{name}?cover={cover}"
private const val ROUTE_IPTV_MOVIE = "iptvMovie/{streamId}/{ext}/{name}?poster={poster}"
private const val ROUTE_SEARCH = "search"
private const val ROUTE_NOTIFICATIONS = "notifications"
private const val ROUTE_DOWNLOADS = "downloads"
private const val ROUTE_WHATSAPP = "whatsapp"
private const val ROUTE_DASHBOARD = "dashboard"
private const val ROUTE_FEEDBACK = "feedback"
private const val ROUTE_QR_TRANSFER = "qrTransfer"
private const val ROUTE_INSTALL_QR = "installQr"
private const val ROUTE_DOWNLOAD_MANAGER = "downloadManager"
/** "Download from a link" (yt-dlp): paste/share any public video link, pick a quality. */
private const val ROUTE_LINK_DOWNLOAD = "linkDownload"
/** Saved links ("Save to favorites" share option, or the Analyze screen's star button). */
private const val ROUTE_LINK_FAVORITES = "linkFavorites"
private const val ROUTE_SETTINGS = "settings"
/** The Services hub -- the tab that took Nour TV's slot on the bottom bar. */
private const val ROUTE_SERVICES = "services"
/** One group of [AppSettingsScreen], opened from a Services card. */
private const val ROUTE_SETTINGS_SECTION = "settingsSection/{section}"
/** The football / live-scores feature, which used to be reachable only from the Nour TV tab. */
private const val ROUTE_FOOTBALL = "football"
/** The Cast to TV hub, opened from Services. */
private const val ROUTE_CAST = "cast"
private const val ROUTE_PAYWALL = "paywall"
private const val ROUTE_PLAYER = "player/{videoId}"
private const val ROUTE_CHANNEL = "channel/{channelId}"
private const val ROUTE_HISTORY = "history"

/** v1.11.8: Library > Watched -- where a video lands when it leaves the 48-hour feed. */
private const val ROUTE_WATCHED = "watched"

/** v1.11.8: the drag-to-reorder screen for subscribed channels. */
private const val ROUTE_REORDER_CHANNELS = "reorderChannels"

/**
 * v1.14.0: the YouTube Kids Mode channel picker.
 *
 * Deliberately **absent** from `KidsModeRules.KIDS_ALLOWED_ROUTE_PREFIXES`, so it stays unreachable
 * under the older PIN-locked navigation kids mode. That rule refuses unknown routes by default and
 * this one is left to be refused: it is a parent's screen, and the whole point of the lock is that
 * a child cannot open parent screens.
 */
private const val ROUTE_KIDS_CHANNELS = "kidsChannels"

/** v1.11.8: Links & Shared -- pasted/shared links + local WhatsApp Status, on the shared player. */
private const val ROUTE_LINKS = "links"

/** v1.16.0: Library > On this phone -- the phone's own videos and audio. */
private const val ROUTE_PHONE_MEDIA = "phone_media"
private const val ROUTE_WATCH_LATER = "watchLater"
private const val ROUTE_LIKED = "liked"
private const val ROUTE_PLAYLISTS = "playlists"
private const val ROUTE_PLAYLIST_DETAIL = "playlist/{playlistId}"

/** The 4 bottom-nav tab routes; the app-level top bar is shown only while one of these is current. */
private val TAB_ROUTES = setOf(ROUTE_HOME, ROUTE_TIKTOK, ROUTE_SUBSCRIPTIONS, ROUTE_LIBRARY, ROUTE_SERVICES)

private fun playerRoute(videoId: String) = "player/$videoId"

/**
 * The ONLY way into the player route. Drops an id [isNavigablePlayerVideoId] rejects (blank, or
 * one that would break route matching) instead of letting `navigate` throw and kill the app — the
 * cold-start crash class from 2026-12-10. Callers that run during the first composition must
 * still `awaitGraphReady()` first.
 */
private fun NavHostController.navigateToPlayer(
    videoId: String,
    builder: androidx.navigation.NavOptionsBuilder.() -> Unit = {},
) {
    if (!isNavigablePlayerVideoId(videoId)) return
    navigate(playerRoute(videoId), builder)
}

/**
 * Deep-link navigation from a cold start (media-notification tap, popup "Expand", share sheet,
 * queue auto-advance) can fire in the very first composition, before the NavHost below has set
 * its graph; `navigate()` then throws IllegalArgumentException ("Navigation graph has not been
 * set") and the app dies on the exact tap that opened it (owner crash report 2026-12-10, build
 * 1080, `player/` deep link). `currentBackStackEntryFlow` emits only once a back-stack entry
 * exists — after the graph is set and the start destination is up — so `first()` returns at once
 * on the warm path and waits out graph setup on the cold path.
 */
private suspend fun NavHostController.awaitGraphReady() {
    currentBackStackEntryFlow.first()
}

/** `channelId` is the canonical channel URL -- URL-encoded here per the plan's channel-id convention, decoded by `ChannelViewModel`. */
private fun channelRoute(channelId: String) = "channel/" + Uri.encode(channelId)

/** `playlistId` is a plain UUID string (see [com.nourtube.app.library.api.PlaylistsRepository.create]) -- no URL-encoding needed. */
private fun playlistRoute(playlistId: String) = "playlist/$playlistId"

/**
 * `kind` is live|movie|series|catchup, `id`/`ext` are path-safe, `title` is URL-encoded (VM reads
 * it raw). `seriesId`/`season` (redesign T11) give a series episode its Episodes/Next-Episode
 * context in the player; both are portal-numeric, so path-safe.
 */
internal fun iptvPlayerRoute(
    kind: String,
    id: String,
    ext: String,
    title: String,
    seriesId: String = "",
    season: String = "",
) = "iptvPlayer/$kind/$id/$ext/" + Uri.encode(title) +
    "?seriesId=$seriesId&season=$season"

/**
 * Catch-up (P6) packs `streamId_startUnixSeconds_durationMinutes` into the `id` segment rather than
 * adding new route path/query segments every other kind would have to carry too -- see
 * [com.nourtube.app.iptv.IptvPlayerViewModel]'s KDoc, which decodes it back apart.
 */
private fun iptvCatchupRoute(streamId: String, startUnixSeconds: Long, durationMinutes: Int, title: String) =
    iptvPlayerRoute("catchup", "${streamId}_${startUnixSeconds}_$durationMinutes", "ts", title)

/** `seriesId` is path-safe; `name`/`cover` are URL-encoded (the detail VM reads them raw). */
private fun iptvSeriesRoute(seriesId: String, name: String, cover: String = "") =
    "iptvSeries/$seriesId/" + Uri.encode(name) +
        "?cover=" + Uri.encode(cover)

/** Nova movie detail route (redesign T9); `poster` rides along for the hero image. */
private fun iptvMovieDetailRoute(streamId: String, ext: String, name: String, poster: String = "") =
    "iptvMovie/$streamId/$ext/" + Uri.encode(name) +
        "?poster=" + Uri.encode(poster)

/** `section` is "live" | "movies" | "series"; [rowId] preselects a division (portal category id). */
private fun iptvBrowseRoute(section: String, rowId: String = "") =
    "iptvBrowse/$section" + if (rowId.isBlank()) "" else "?rowId=$rowId"

/** `section` is "live" | "movies" | "series" — the divisions grid for one IPTV partition. */
private fun iptvDivisionsRoute(section: String) = "iptvDivisions/$section"

private fun settingsSectionRoute(section: com.nourtube.app.SettingsSection) = "settingsSection/${section.name}"

/**
 * The Nova list+preview Live layout (Round 12): opened from a channel tap in the two-pane browser,
 * carrying that channel's category + stream so the layout lands exactly where the user tapped.
 * Both ids are portal-numeric (path-safe).
 */
private fun iptvLiveRoute(categoryId: String = "", streamId: String = "") =
    "iptvLive?categoryId=$categoryId&streamId=$streamId"

@Composable
fun NourTubeApp(
    pendingExpandVideoId: String? = null,
    onExpandVideoIdConsumed: () -> Unit = {},
    pendingIptvRoute: String? = null,
    onIptvRouteConsumed: () -> Unit = {},
    pendingSharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
    pendingLocalMedia: com.nourtube.app.phonemedia.IncomingMediaRequest? = null,
    onLocalMediaConsumed: () -> Unit = {},
    pendingLinkDownload: String? = null,
    onLinkDownloadConsumed: () -> Unit = {},
) {
    // Round 23: resolve the user's theme choice (System/Light/Dark) into the actual dark flag.
    val appSettingsViewModel: AppSettingsViewModel = hiltViewModel()
    val themeMode by appSettingsViewModel.store.themeMode.collectAsStateWithLifecycle()
    val darkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    // NourTube2: the IPTV cinema palette follows the app theme (it was hard-coded dark).
    com.nourtube.app.iptv.IptvPalette.light = themeMode == ThemeMode.LIGHT
    NourTubeTheme(darkTheme = darkTheme) {
        val appShellViewModel: AppShellViewModel = hiltViewModel()
        val profile by appShellViewModel.profile.collectAsStateWithLifecycle()
        val loaded by appShellViewModel.loaded.collectAsStateWithLifecycle()

        when {
            // DataStore's first read hasn't landed yet -- render nothing rather than guessing,
            // so onboarding never flashes for a returning, already-signed-in user.
            !loaded -> Unit
            profile == null -> OnboardingScreen()
            else -> NourTubeScaffold(
                profile = profile,
                darkTheme = darkTheme,
                pendingExpandVideoId = pendingExpandVideoId,
                onExpandVideoIdConsumed = onExpandVideoIdConsumed,
                pendingIptvRoute = pendingIptvRoute,
                onIptvRouteConsumed = onIptvRouteConsumed,
                pendingSharedUrl = pendingSharedUrl,
                pendingLocalMedia = pendingLocalMedia,
                onLocalMediaConsumed = onLocalMediaConsumed,
                onSharedUrlConsumed = onSharedUrlConsumed,
                pendingLinkDownload = pendingLinkDownload,
                onLinkDownloadConsumed = onLinkDownloadConsumed,
            )
        }
        // Auto-opens the configured website in the browser on app start (see StartupWebsiteLauncher /
        // CURRENT_STARTUP_POLICY). Rendered here, alongside the shell, so it runs on every launch
        // regardless of onboarding/loading state.
        StartupWebsiteLauncher()
        // Round 9: owner-controlled remote update/kill gate. Dormant until UPDATE_CONFIG_URL is set;
        // fails open on any error so it can never lock the owner out. Rendered last so its blocking
        // dialog sits above everything.
        RemoteUpdateGate()
    }
}

/**
 * Starts [PopupPlayerService] to show [videoId]'s already-playing session in a small draggable
 * overlay window. Called only after the caller has already confirmed
 * `Settings.canDrawOverlays(context)` (see `NourTubeScaffold`'s `requestOverlayPermission` local
 * function) -- this never races a missing permission at the call site, though the service itself
 * re-checks defensively too, since the permission can be revoked from Settings at any time while it
 * runs (see [PopupPlayerService]'s own class doc).
 */
private fun startPopupPlayerService(context: Context, videoId: String) {
    val intent = Intent(context, PopupPlayerService::class.java).apply {
        putExtra(EXTRA_POPUP_VIDEO_ID, videoId)
    }
    ContextCompat.startForegroundService(context, intent)
}

/**
 * Applies (or clears) the player's fullscreen mode on the hosting Activity (Round 6 Task 7): rotate
 * to sensor landscape and hide the system bars (swipe-to-reveal transient) when [fullscreen], or
 * restore the default orientation and show them again when not. Lives in `:app` because `:player`
 * has no Activity dependency at all (the same reason brightness is a hoisted callback) -- see
 * `PlayerScreen`'s `isFullscreen`/`onToggleFullscreen` params.
 *
 * `MainActivity` declares `configChanges` for orientation/screenSize so this rotation doesn't
 * recreate the Activity (which would drop the Compose fullscreen state and snap straight back out).
 */
private fun Activity.applyPlayerFullscreen(fullscreen: Boolean) {
    requestedOrientation = if (fullscreen) {
        ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    } else {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    val insetsController = WindowCompat.getInsetsController(window, window.decorView)
    if (fullscreen) {
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        insetsController.show(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
private fun NourTubeScaffold(
    profile: UserProfile?,
    darkTheme: Boolean = true,
    pendingExpandVideoId: String? = null,
    onExpandVideoIdConsumed: () -> Unit = {},
    pendingIptvRoute: String? = null,
    onIptvRouteConsumed: () -> Unit = {},
    pendingSharedUrl: String? = null,
    onSharedUrlConsumed: () -> Unit = {},
    pendingLocalMedia: com.nourtube.app.phonemedia.IncomingMediaRequest? = null,
    onLocalMediaConsumed: () -> Unit = {},
    pendingLinkDownload: String? = null,
    onLinkDownloadConsumed: () -> Unit = {},
) {
    val navController = rememberNavController()
    var showAccountSheet by remember { mutableStateOf(false) }
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    val inboxViewModel: InboxViewModel = hiltViewModel()
    val showUnseenDot by inboxViewModel.showUnseenDot.collectAsStateWithLifecycle()
    val videoActionsViewModel: VideoActionsViewModel = hiltViewModel()
    // v1.11.8: hands external videos (TikTok/Facebook/Instagram/links/local) to the SHARED player
    // by registering them under a stable id -- see ExternalMediaHolderViewModel.
    val externalMedia: com.nourtube.app.links.ExternalMediaHolderViewModel = hiltViewModel()
    // Round 6 Task 6's in-app mini-player: a thin projection of the shared PlayerConnection session,
    // shown above the nav bar on every screen except the full player while something is playing.
    val miniPlayerViewModel: MiniPlayerViewModel = hiltViewModel()
    val miniPlayerState by miniPlayerViewModel.uiState.collectAsStateWithLifecycle()
    val miniPlayerSkin by hiltViewModel<AppSettingsViewModel>().store.playerSkin.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    /**
     * 0.20.2 (owner request): tapping a video while another one is playing used to silently stop and
     * replace it — you'd be watching something, tap a thumbnail to see what it was, and lose your
     * place. Now it asks. Null means "no question pending"; a videoId means the prompt is showing
     * for that video.
     *
     * Only when something is *actually* playing, it's a *different* video, and the owner is far
     * enough in for the interruption to cost them something ([PROMPT_AFTER_MS]). Everything else —
     * nothing playing, reopening what's already on, or a video only a few seconds old — stays a
     * single tap with no dialog. 0.20.3 added the 30-second condition (owner's call) after the
     * first version asked on every tap and made fast browsing tedious.
     */
    var pendingOpenVideoId by remember { mutableStateOf<String?>(null) }
    val appScope = rememberCoroutineScope()

    fun goToPlayer(videoId: String) = navController.navigateToPlayer(videoId)

    fun openVideo(videoId: String) {
        val playing = miniPlayerState
        val shouldAsk = playing != null &&
            playing.isPlaying &&
            playing.videoId != videoId &&
            miniPlayerViewModel.hasWatchedEnoughToPrompt()
        if (shouldAsk) pendingOpenVideoId = videoId else goToPlayer(videoId)
    }

    // Queue auto-advance. Round 20 moved the trigger out of the player composable to here; v1.11.4
    // moved it out of Compose entirely (QueueAdvanceTrigger, started from NourTubeApplication),
    // because a video finishing while the Activity is destroyed must still play the next one — a
    // collector living in this composition could only ever advance the queue while the app was on
    // screen. What is left here is the only part that needs a UI: opening the player on whatever
    // the advance started. Both a finished video and the notification's ⏭ arrive this way.
    //
    // Requests older than QUEUE_NAVIGATION_MAX_AGE_MS are ignored: reopening the app long after an
    // advance should leave the user where they were, not yank them onto a player screen.
    val pendingQueueNavigation by miniPlayerViewModel.pendingNavigation.collectAsStateWithLifecycle()
    LaunchedEffect(pendingQueueNavigation) {
        val request = pendingQueueNavigation ?: return@LaunchedEffect
        miniPlayerViewModel.consumeNavigation(request)
        if (System.currentTimeMillis() - request.requestedAtMs > QUEUE_NAVIGATION_MAX_AGE_MS) return@LaunchedEffect
        if (request.video.id.isBlank()) return@LaunchedEffect
        navController.awaitGraphReady()
        navController.navigateToPlayer(request.video.id) {
            popUpTo(ROUTE_PLAYER) { inclusive = true }
            launchSingleTop = true
        }
    }
    val scaffoldContext = LocalContext.current
    val scaffoldCoroutineScope = rememberCoroutineScope()

    // Round 6 Task 7's player fullscreen (landscape) mode. Owned here, above the Scaffold, rather
    // than inside the player route composable, because it has to hide the app's bottom nav +
    // mini-player and drive the hosting Activity's orientation/system bars -- none of which the
    // route composable (or :player) can reach. PlayerScreen just gets isFullscreen (for its layout)
    // and onToggleFullscreen (its fullscreen button); everything Activity-level happens here.
    var isPlayerFullscreen by remember { mutableStateOf(false) }
    val activity = scaffoldContext as? Activity
    // Round 13: pin the system bars to the dark identity (the theme no longer follows system
    // light mode; without this the status/nav bars stayed pale over the dark app).
    // Round 23: system bars follow the theme (dark bars + light icons for dark; light bars + dark
    // icons for light) instead of the pinned-dark of Round 13.
    LaunchedEffect(darkTheme) {
        activity?.window?.let { window ->
            if (darkTheme) {
                window.statusBarColor = android.graphics.Color.parseColor("#0F0F0F")
                window.navigationBarColor = android.graphics.Color.parseColor("#141414")
            } else {
                window.statusBarColor = android.graphics.Color.parseColor("#FAFAFA")
                window.navigationBarColor = android.graphics.Color.parseColor("#FFFFFF")
            }
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }
    // Leaving the player screen (back to a tab, auto-advance, popup expand, etc.) always exits
    // fullscreen so no other screen is ever stuck landscape with the bars hidden.
    LaunchedEffect(currentRoute) {
        // Round 8: the IPTV player route shares the same fullscreen machinery as the main player.
        if (currentRoute != ROUTE_PLAYER && currentRoute != ROUTE_IPTV_PLAYER) isPlayerFullscreen = false
    }
    DisposableEffect(isPlayerFullscreen) {
        activity?.applyPlayerFullscreen(isPlayerFullscreen)
        onDispose { }
    }
    // Safety net: if the whole shell leaves composition while still fullscreen, restore the window.
    DisposableEffect(Unit) {
        onDispose { activity?.applyPlayerFullscreen(false) }
    }
    // In fullscreen, the system back gesture exits fullscreen instead of popping the player.
    BackHandler(enabled = isPlayerFullscreen) { isPlayerFullscreen = false }

    // Round 5 Task 11's popup player: both entry points (this player route's "Popup" button below,
    // and the options sheet's "Start playing in a popup" entry via onRequestPopupPlayer) must check
    // the "draw over other apps" permission before doing anything else -- see the task's design
    // note "Both check overlay permission first". `pendingOverlayGrantedAction` bridges the
    // ActivityResultLauncher's async callback (Settings never returns a trustworthy result code for
    // ACTION_MANAGE_OVERLAY_PERMISSION, so canDrawOverlays is re-checked on return instead) back to
    // whichever caller requested it.
    var pendingOverlayGrantedAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    // True from the moment ACTION_MANAGE_OVERLAY_PERMISSION is launched until its result callback
    // fires -- guards against a rapid repeat tap on the panel's "Popup" button (or the options
    // sheet's "Start playing in a popup" entry) firing overlayPermissionLauncher.launch(...) twice
    // back-to-back, which isn't guaranteed safe on ActivityResultLauncher. Same guard shape as
    // isStartingScreenRecord below (the screen-capture consent launcher) and
    // PlayerDownloadBridge.isDownloadingFullVideo -- see shouldRequestOverlayPermission's doc.
    var isRequestingOverlayPermission by remember { mutableStateOf(false) }
    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        isRequestingOverlayPermission = false
        val onGranted = pendingOverlayGrantedAction
        pendingOverlayGrantedAction = null
        if (onGranted != null) {
            if (Settings.canDrawOverlays(scaffoldContext)) {
                onGranted()
            } else {
                scaffoldCoroutineScope.launch {
                    snackbarHostState.showSnackbar(scaffoldContext.getString(R.string.app_popup_needs_overlay))
                }
            }
        }
    }
    fun requestOverlayPermission(onGranted: () -> Unit) {
        val hasPermission = Settings.canDrawOverlays(scaffoldContext)
        when {
            hasPermission -> onGranted()
            shouldRequestOverlayPermission(hasOverlayPermission = hasPermission, isRequestInFlight = isRequestingOverlayPermission) -> {
                pendingOverlayGrantedAction = onGranted
                isRequestingOverlayPermission = true
                overlayPermissionLauncher.launch(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${scaffoldContext.packageName}")),
                )
                scaffoldCoroutineScope.launch {
                    snackbarHostState.showSnackbar(scaffoldContext.getString(R.string.app_popup_allow_overlay))
                }
            }
            // A request is already in flight from an earlier tap -- ignore this repeat tap rather
            // than launching a second settings screen.
            else -> Unit
        }
    }

    // Consumes the popup player's "Expand" deep link (see MainActivity.pendingExpandVideoId's doc)
    // exactly once per non-null value: navigates to that video's player route, then reports back so
    // the Activity clears its state and this effect doesn't re-fire on the next recomposition.
    LaunchedEffect(pendingExpandVideoId) {
        val videoId = pendingExpandVideoId
        if (videoId != null) {
            // A blank id would navigate to the literal route "player/" — the exact deep link in the
            // 2026-12-10 crash report. Consume and drop it instead.
            if (videoId.isNotBlank()) {
                navController.awaitGraphReady()
                navController.navigateToPlayer(videoId)
            }
            onExpandVideoIdConsumed()
        }
    }

    // Round 9: the IPTV background-audio/floating notification tap deep-links straight to that
    // content's in-app player route. Opening the in-app player stops the service (its own
    // LaunchedEffect), so audio hands off to the visible player cleanly.
    LaunchedEffect(pendingIptvRoute) {
        val route = pendingIptvRoute
        if (route != null) {
            if (route.isNotBlank()) {
                navController.awaitGraphReady()
                navController.navigate(route)
            }
            onIptvRouteConsumed()
        }
    }

    // Round 25: a URL shared into NourTube via the Android share sheet (ACTION_SEND) is auto-run
    // through the resolver engine. Held in this state (it can't be a nav arg -- it's a full URL
    // with slashes/query chars) until the receiving screen consumes it.
    //
    // v1.11.8: it now lands on Links & Shared rather than the swipe feed. A shared link is
    // something the user wants KEPT -- playable in the real player, queueable, downloadable -- and
    // the feed showed it as a one-shot view that the next search replaced.
    var sharedUrlForTikTok by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingSharedUrl) {
        val url = pendingSharedUrl
        if (url != null) {
            sharedUrlForTikTok = url
            navController.awaitGraphReady()
            navController.navigate(ROUTE_LINKS) { launchSingleTop = true }
            onSharedUrlConsumed()
        }
    }

    // "Share > Download (NourTube)": the link goes to the Download-from-a-link screen, which
    // analyzes it at once. Held here, like sharedUrlForTikTok, because a full URL can't be a nav arg.
    var linkDownloadText by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pendingLinkDownload) {
        val text = pendingLinkDownload
        if (text != null) {
            linkDownloadText = text
            navController.awaitGraphReady()
            navController.navigate(ROUTE_LINK_DOWNLOAD) { launchSingleTop = true }
            onLinkDownloadConsumed()
        }
    }

    // v1.16.0: "Open with NourTube" on a phone video/audio file -- straight into the player. No
    // "replace what's playing?" prompt: the user picked this file explicitly, from outside the app.
    val phoneMediaOpener: com.nourtube.app.phonemedia.PhoneMediaOpenViewModel = hiltViewModel()
    val openFailedMessage = stringResource(R.string.phone_media_open_failed)
    LaunchedEffect(pendingLocalMedia) {
        val request = pendingLocalMedia ?: return@LaunchedEffect
        // Consuming nulls this effect's key, which cancels it -- so the (IO, several provider
        // queries) open runs in the scaffold's own scope, not in this effect.
        onLocalMediaConsumed()
        appScope.launch {
            val id = try {
                phoneMediaOpener.openIncoming(request)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            if (id != null) {
                // Cold start via "Open with": the NavHost's graph may not exist yet (see
                // awaitGraphReady's doc on the 2026-12-10 player deep-link crash).
                navController.awaitGraphReady()
                goToPlayer(id)
            } else {
                snackbarHostState.showSnackbar(openFailedMessage)
            }
        }
    }

    Scaffold(
        topBar = {
            if (currentRoute in TAB_ROUTES) {
                NourTubeTopBar(
                    profileInitial = profile?.displayName?.firstOrNull()?.uppercaseChar()?.toString() ?: "N",
                    showUnseenDot = showUnseenDot,
                    onNotificationsClick = { navController.navigate(ROUTE_NOTIFICATIONS) },
                    onSearchClick = { navController.navigate(ROUTE_SEARCH) },
                    onAccountClick = { showAccountSheet = true },
                )
            }
        },
        bottomBar = {
            // Fullscreen (Round 6 Task 7) hides the whole bottom area -- nav bar and mini-player
            // both -- so the landscape video is truly edge-to-edge.
            if (!isPlayerFullscreen) {
                Column {
                    // Cast to TV: while a renderer is playing, the phone is a remote control, so the
                    // transport lives here -- above the nav bar, beside the mini-player, reachable
                    // from every screen. Renders nothing when not casting.
                    com.nourtube.app.cast.CastControlBar()
                    // Hidden on the full player screen itself (you're already watching it there) and
                    // whenever nothing is playing (null state). Tap reopens the player -- a reattach,
                    // since the session keeps running (see PlayerViewModel.init's reattach path).
                    val miniState = miniPlayerState
                    if (miniState != null && currentRoute != ROUTE_PLAYER) {
                        MiniPlayerBar(
                            title = miniState.title,
                            channelName = miniState.channelName,
                            thumbnailUrl = miniState.thumbnailUrl,
                            isPlaying = miniState.isPlaying,
                            onClick = { navController.navigateToPlayer(miniState.videoId) },
                            onPlayPause = miniPlayerViewModel::onPlayPause,
                            onClose = miniPlayerViewModel::onClose,
                            progress = miniState.progress,
                            accent = com.nourtube.app.accent(miniPlayerSkin),
                        )
                    }
                    NourTubeBottomBar(navController, currentRoute)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = ROUTE_HOME,
            modifier = Modifier.padding(padding),
        ) {
            composable(ROUTE_HOME) {
                BrowseScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onOpenDownloads = { navController.navigate(ROUTE_DOWNLOADS) },
                    onChannelClick = { channelId -> navController.navigate(channelRoute(channelId)) },
                    // NourTube2: Subscriptions and Library live under Home chips now.
                    subscriptionsContent = {
                        SubscriptionsScreen(
                            snackbarHostState = snackbarHostState,
                            onChannelClick = { channelId -> navController.navigate(channelRoute(channelId)) },
                            onVideoClick = { videoId -> openVideo(videoId) },
                            onVideoOptions = videoActionsViewModel::open,
                            onReorderChannels = { navController.navigate(ROUTE_REORDER_CHANNELS) },
                            onManageKidsChannels = { navController.navigate(ROUTE_KIDS_CHANNELS) },
                        )
                    },
                    libraryContent = {
                        LibraryScreen(
                            onHistoryClick = { navController.navigate(ROUTE_HISTORY) },
                            onWatchedClick = { navController.navigate(ROUTE_WATCHED) },
                            onWatchLaterClick = { navController.navigate(ROUTE_WATCH_LATER) },
                            onLikedClick = { navController.navigate(ROUTE_LIKED) },
                            onDownloadsClick = { navController.navigate(ROUTE_DOWNLOADS) },
                            onPlaylistsClick = { navController.navigate(ROUTE_PLAYLISTS) },
                            onPlaylistClick = { playlistId -> navController.navigate(playlistRoute(playlistId)) },
                            onVideoClick = { videoId -> openVideo(videoId) },
                            onPhoneMediaClick = { navController.navigate(ROUTE_PHONE_MEDIA) },
                        )
                    },
                )
            }
            composable(ROUTE_TIKTOK) {
                // Round 10: TikTok section replaces Music — vertical swipe feed with download/
                // share/favorites. Honest anonymous scope (no real For-You algorithm).
                // Round 25: a URL shared into NourTube auto-resolves here (see sharedUrlForTikTok).
                com.nourtube.app.tiktok.TikTokScreen(
                    onOpenLinksAndShared = { navController.navigate(ROUTE_LINKS) },
                    // "Videos & Downloads": the downloader lives in this tab too.
                    onOpenLinkDownload = { navController.navigate(ROUTE_LINK_DOWNLOAD) },
                    onOpenDownloadManager = { navController.navigate(ROUTE_DOWNLOAD_MANAGER) },
                    onOpenWhatsAppSaver = { navController.navigate(ROUTE_WHATSAPP) },
                    // v1.11.8: register the resolved stream under its STABLE id (derived from the
                    // page URL, not the expiring media URL) and open the shared player route. From
                    // here on the reel is indistinguishable from a YouTube video to the rest of the
                    // app -- queue, history, watched state, downloads and resume all just work.
                    onOpenInPlayer = { video, positionMs ->
                        navController.navigateToPlayer(externalMedia.openInPlayer(video, positionMs))
                    },
                )
            }
            composable(ROUTE_SUBSCRIPTIONS) {
                SubscriptionsScreen(
                    snackbarHostState = snackbarHostState,
                    onChannelClick = { channelId -> navController.navigate(channelRoute(channelId)) },
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onReorderChannels = { navController.navigate(ROUTE_REORDER_CHANNELS) },
                    onManageKidsChannels = { navController.navigate(ROUTE_KIDS_CHANNELS) },
                )
            }
            composable(ROUTE_KIDS_CHANNELS) { backStackEntry ->
                // Same ViewModel as the Subscriptions tab, for the same reason as the reorder
                // screen below: a channel switched off here has to be reflected in the feed on the
                // way back, and a second hiltViewModel() here would be a second copy of the state.
                val parentEntry = remember(backStackEntry) { navController.getBackStackEntry(ROUTE_HOME) }
                com.nourtube.app.feature.browse.KidsChannelsScreen(
                    viewModel = androidx.hilt.navigation.compose.hiltViewModel(parentEntry),
                )
            }
            composable(ROUTE_REORDER_CHANNELS) { backStackEntry ->
                // Shares the Subscriptions tab's ViewModel so a reorder is reflected the moment the
                // user goes back, rather than after the next refresh.
                val parentEntry = remember(backStackEntry) { navController.getBackStackEntry(ROUTE_HOME) }
                ReorderChannelsScreen(
                    viewModel = androidx.hilt.navigation.compose.hiltViewModel(parentEntry),
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = ROUTE_CHANNEL,
                arguments = listOf(navArgument("channelId") { type = NavType.StringType }),
            ) {
                ChannelScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                    onSearch = { navController.navigate(ROUTE_SEARCH) },
                )
            }
            composable(ROUTE_LIBRARY) {
                LibraryScreen(
                    onHistoryClick = { navController.navigate(ROUTE_HISTORY) },
                    onWatchedClick = { navController.navigate(ROUTE_WATCHED) },
                    onWatchLaterClick = { navController.navigate(ROUTE_WATCH_LATER) },
                    onLikedClick = { navController.navigate(ROUTE_LIKED) },
                    onDownloadsClick = { navController.navigate(ROUTE_DOWNLOADS) },
                    onPlaylistsClick = { navController.navigate(ROUTE_PLAYLISTS) },
                    onPlaylistClick = { playlistId -> navController.navigate(playlistRoute(playlistId)) },
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onPhoneMediaClick = { navController.navigate(ROUTE_PHONE_MEDIA) },
                )
            }
            composable(ROUTE_PHONE_MEDIA) {
                com.nourtube.app.phonemedia.PhoneMediaScreen(
                    onOpenPlayer = { videoId -> openVideo(videoId) },
                    // Play all / Shuffle have already replaced the queue, so asking "replace what's
                    // playing?" there would leave a declined prompt with the queue gone anyway.
                    onStartPlayAll = { videoId -> goToPlayer(videoId) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_BROWSER) {
                // External Browser / "Mrowser" tab (Part B): browse any site, and open a detected
                // video into NourTube's real player (full download/clip/screenshot/queue features).
                BrowserScreen(
                    onOpenVideo = { videoId -> openVideo(videoId) },
                    onOpenLinkDownload = { pageUrl ->
                        linkDownloadText = pageUrl
                        navController.navigate(ROUTE_LINK_DOWNLOAD) { launchSingleTop = true }
                    },
                )
            }
            composable(ROUTE_IPTV) {
                // Round 25 (owner request): opening the IPTV section stops any YouTube video still
                // playing in NourTube, so two NourTube videos never play at the same time.
                LaunchedEffect(Unit) { miniPlayerViewModel.stopPlaybackForIptv() }
                // Nova redesign T10: the Live TV tab lands on the home dashboard (or the login
                // form). Master Search / EPG / Multi-Screen / Catch Up wire up in T13-T16; until
                // each lands its button reports that instead of doing nothing.
                val iptvVm: com.nourtube.app.iptv.IptvViewModel = hiltViewModel()
                val iptvCredentials by iptvVm.credentials.collectAsStateWithLifecycle()
                if (iptvCredentials == null && iptvVm.isPreconfiguredAccount) {
                    // Shared build: credentials are written by the auto-login in IptvViewModel.init,
                    // which is a DataStore write and therefore not instantaneous. Showing the login
                    // form in that gap would flash a sign-in screen — and let the user type into it —
                    // in a build whose whole point is never to ask. Wait it out instead.
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                } else if (iptvCredentials == null) {
                    IptvLoginForm(iptvVm)
                } else {
                    IptvHomeScreen(
                        // Round 12 (user feedback, photos 29-31): Live matches Nova's flow — the
                        // card opens the two-pane category browser; tapping a channel THERE opens
                        // the list+preview layout on that channel's category.
                        // Owner feedback (build 1027): each partition card opens that section's
                        // category divisions (a grid of the portal's own categories), not the
                        // old flat browser.
                        onOpenSection = { section -> navController.navigate(iptvDivisionsRoute(section)) },
                        onMasterSearch = { navController.navigate(ROUTE_IPTV_MASTER_SEARCH) },
                        onEpg = { navController.navigate(ROUTE_IPTV_EPG) },
                        onGuide = { navController.navigate(ROUTE_IPTV_GUIDE) },
                        onMultiScreen = { navController.navigate(ROUTE_IPTV_MULTI) },
                        onCatchUp = { navController.navigate(ROUTE_IPTV_CATCH_UP) },
                        onOpenQueue = { navController.navigate(ROUTE_IPTV_QUEUE) },
                        onOpenAppSettings = { navController.navigate(ROUTE_SETTINGS) },
                        onPlayChannel = { channel ->
                            val categoryId = channel.categoryId
                            if (categoryId != null) {
                                navController.navigate(iptvLiveRoute(categoryId, channel.streamId))
                            } else {
                                navController.navigate(iptvPlayerRoute("live", channel.streamId, "ts", channel.name))
                            }
                        },
                    )
                }
            }
            composable(ROUTE_IPTV_QUEUE) {
                com.nourtube.app.iptv.IptvQueueScreen(
                    onBack = { navController.popBackStack() },
                    onPlay = { item ->
                        navController.navigate(
                            iptvPlayerRoute(item.kind, item.id, item.ext, item.title, item.seriesId ?: "", item.season ?: ""),
                        )
                    },
                )
            }
            composable(ROUTE_NOUR_TV) {
                // Round 16: free/open live TV — iptv-org playlists, no login. A channel tap goes
                // through the SAME IPTV player via the credential-free "direct" kind (the channel's
                // streamId IS its URL in M3U-land, Base64-packed into the id nav arg).
                com.nourtube.app.nourtv.NourTvScreen(
                    // LIVE EVENT's "watch this match on…" opens a channel from the user's own
                    // Xtream subscription, which is the "live" player kind, not Nour TV's "direct".
                    onPlayIptvChannel = { streamId, name ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", name))
                    },
                    onPlayChannel = { channel ->
                        navController.navigate(
                            iptvPlayerRoute(
                                "direct",
                                com.nourtube.app.iptv.encodeDirectStreamId(channel.streamId),
                                "m3u8",
                                channel.name,
                            ),
                        )
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_LIVE,
                arguments = listOf(
                    navArgument("categoryId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("streamId") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { backStackEntry ->
                // Round 12: Nova-style Live layout — opened from a channel tap in the browser,
                // preselecting that channel's category and previewing that channel.
                IptvLiveScreen(
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { streamId, title ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", title))
                    },
                    onSearch = { navController.navigate(ROUTE_IPTV_MASTER_SEARCH) },
                    onOpenGuide = { navController.navigate(ROUTE_IPTV_GUIDE) },
                    initialCategoryId = backStackEntry.arguments?.getString("categoryId")?.takeIf { it.isNotBlank() },
                    initialStreamId = backStackEntry.arguments?.getString("streamId")?.takeIf { it.isNotBlank() },
                )
            }
            composable(
                route = ROUTE_IPTV_DIVISIONS,
                arguments = listOf(navArgument("section") { type = NavType.StringType }),
            ) { backStackEntry ->
                // One partition's category divisions (owner feedback on build 1027). Live tiles
                // open the list+preview layout on that category; Movies/Series tiles open the
                // poster grid with that category preselected.
                val section = backStackEntry.arguments?.getString("section").orEmpty()
                com.nourtube.app.iptv.IptvDivisionsScreen(
                    onBack = { navController.popBackStack() },
                    onSearch = { navController.navigate(ROUTE_IPTV_MASTER_SEARCH) },
                    onOpenCategory = { categoryId ->
                        when {
                            // Special buckets (Favourites) resolve in the browse screen's sidebar;
                            // the live list screen only handles real portal categories.
                            categoryId.startsWith("__") ->
                                navController.navigate(iptvBrowseRoute(section, categoryId))
                            section == "live" ->
                                navController.navigate(iptvLiveRoute(categoryId))
                            else ->
                                navController.navigate(iptvBrowseRoute(section, categoryId))
                        }
                    },
                    onPlayChannel = { channel ->
                        val categoryId = channel.categoryId
                        if (categoryId != null) {
                            navController.navigate(iptvLiveRoute(categoryId, channel.streamId))
                        } else {
                            navController.navigate(iptvPlayerRoute("live", channel.streamId, "ts", channel.name))
                        }
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_BROWSE,
                arguments = listOf(
                    navArgument("section") { type = NavType.StringType },
                    navArgument("rowId") { type = NavType.StringType; defaultValue = "" },
                ),
            ) { backStackEntry ->
                // Nova-style two-pane browser (redesign T7); movie/series taps open the Nova
                // detail pages (T9), carrying the poster along for the hero. A non-blank rowId
                // (from a divisions tile) preselects that category and lands on its grid.
                val initialRowId = backStackEntry.arguments?.getString("rowId").orEmpty()
                IptvBrowseScreen(
                    initialShowGrid = initialRowId.isNotBlank(),
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { channel ->
                        // Round 12 Nova flow: a live channel tap opens the list+preview layout on
                        // that channel's category (photo 31), not the fullscreen player directly.
                        // A channel with no category (rare) skips straight to the player.
                        val categoryId = channel.categoryId
                        if (categoryId != null) {
                            navController.navigate(iptvLiveRoute(categoryId, channel.streamId))
                        } else {
                            navController.navigate(iptvPlayerRoute("live", channel.streamId, "ts", channel.name))
                        }
                    },
                    onOpenMovie = { movie ->
                        navController.navigate(
                            iptvMovieDetailRoute(
                                movie.streamId,
                                movie.containerExtension,
                                movie.name,
                                movie.iconUrl.orEmpty(),
                            ),
                        )
                    },
                    onOpenSeries = { series ->
                        navController.navigate(
                            iptvSeriesRoute(series.seriesId, series.name, series.coverUrl.orEmpty()),
                        )
                    },
                    onPlayCatchup = { streamId, startUnixSeconds, durationMinutes, title ->
                        navController.navigate(iptvCatchupRoute(streamId, startUnixSeconds, durationMinutes, title))
                    },
                )
            }
            composable(ROUTE_IPTV_CATCH_UP) {
                // Catch Up (redesign T16): archive-capable channels → preset → timeshift playback.
                IptvCatchUpScreen(
                    onBack = { navController.popBackStack() },
                    onPlayCatchup = { streamId, startUnixSeconds, durationMinutes, title ->
                        navController.navigate(iptvCatchupRoute(streamId, startUnixSeconds, durationMinutes, title))
                    },
                )
            }
            composable(ROUTE_IPTV_GUIDE) {
                // TV Guide (daily grid): channels x shared timeline, now-line, catch-up on past programs.
                IptvGuideScreen(
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { streamId, title ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", title))
                    },
                    onPlayCatchup = { streamId, startUnixSeconds, durationMinutes, title ->
                        navController.navigate(iptvCatchupRoute(streamId, startUnixSeconds, durationMinutes, title))
                    },
                )
            }
            composable(ROUTE_IPTV_MULTI) {
                // Multi-Screen (redesign T15): up to 4 live cells, tap-to-focus audio.
                IptvMultiScreen(onBack = { navController.popBackStack() })
            }
            composable(ROUTE_IPTV_EPG) {
                // Live-with-EPG list (redesign T14): lazy per-visible-row EPG, capped concurrency.
                IptvEpgScreen(
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { streamId, title ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", title))
                    },
                )
            }
            composable(ROUTE_IPTV_MASTER_SEARCH) {
                // Master Search across live/movies/series (redesign T13).
                IptvMasterSearchScreen(
                    onBack = { navController.popBackStack() },
                    onPlayChannel = { streamId, title ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", title))
                    },
                    onOpenMovie = { movie ->
                        navController.navigate(
                            iptvMovieDetailRoute(
                                movie.streamId, movie.containerExtension, movie.name, movie.iconUrl.orEmpty(),
                            ),
                        )
                    },
                    onOpenSeries = { series ->
                        navController.navigate(
                            iptvSeriesRoute(series.seriesId, series.name, series.coverUrl.orEmpty()),
                        )
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_SERIES,
                arguments = listOf(
                    navArgument("seriesId") { type = NavType.StringType },
                    navArgument("name") { type = NavType.StringType },
                    navArgument("cover") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                // Nova series detail (redesign T9): hero/metadata/cast + seasons/episodes; an
                // episode plays via the shared libVLC route, carrying its series/season context so
                // the player's Episodes picker + Next Episode work (T11).
                val detailSeriesId = it.arguments?.getString("seriesId").orEmpty()
                IptvSeriesDetailScreen(
                    onBack = { navController.popBackStack() },
                    onPlayEpisode = { id, ext, title, season ->
                        navController.navigate(
                            iptvPlayerRoute("series", id, ext, title, detailSeriesId, season),
                        )
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_MOVIE,
                arguments = listOf(
                    navArgument("streamId") { type = NavType.StringType },
                    navArgument("ext") { type = NavType.StringType },
                    navArgument("name") { type = NavType.StringType },
                    navArgument("poster") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                // Nova movie detail (redesign T9).
                IptvMovieDetailScreen(
                    onBack = { navController.popBackStack() },
                    onOpenDownloadManager = { navController.navigate(ROUTE_DOWNLOAD_MANAGER) },
                    onPlayMovie = { streamId, ext, title ->
                        navController.navigate(iptvPlayerRoute("movie", streamId, ext, title))
                    },
                )
            }
            composable(
                route = ROUTE_IPTV_PLAYER,
                arguments = listOf(
                    navArgument("kind") { type = NavType.StringType },
                    navArgument("id") { type = NavType.StringType },
                    navArgument("ext") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                    navArgument("seriesId") { type = NavType.StringType; defaultValue = "" },
                    navArgument("season") { type = NavType.StringType; defaultValue = "" },
                ),
            ) {
                // Round 25 (owner request): starting IPTV / Nour TV playback stops any YouTube video
                // still running in NourTube, so there's never double audio from two NourTube players.
                LaunchedEffect(Unit) { miniPlayerViewModel.stopPlaybackForIptv() }
                // Slim copy of the main player route's screen-record plumbing above (see its
                // detailed comments) -- reuses the same content-agnostic ScreenRecordService, just
                // scoped to this back-stack entry's own PlayerLibraryBridge/isRecording instance
                // instead of the main player's.
                val context = LocalContext.current
                val iptvLibraryBridge: PlayerLibraryBridge = hiltViewModel()
                val isIptvRecording by iptvLibraryBridge.isRecording.collectAsStateWithLifecycle()
                val iptvCoroutineScope = rememberCoroutineScope()
                var isStartingIptvRecord by remember { mutableStateOf(false) }

                val iptvScreenCaptureLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult(),
                ) { result ->
                    isStartingIptvRecord = false
                    val consentData = result.data
                    if (result.resultCode == Activity.RESULT_OK && consentData != null) {
                        val startIntent = Intent(context, ScreenRecordService::class.java).apply {
                            action = ACTION_START_SCREEN_RECORD
                            putExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, result.resultCode)
                            putExtra(EXTRA_SCREEN_RECORD_DATA, consentData)
                        }
                        ContextCompat.startForegroundService(context, startIntent)
                    } else {
                        iptvCoroutineScope.launch {
                            snackbarHostState.showSnackbar(
                                scaffoldContext.getString(R.string.app_screen_record_denied),
                            )
                        }
                    }
                }

                val iptvRecordAudioPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
                    val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
                    iptvScreenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                }

                // Round 8: opening the in-app IPTV player stops any background/popup IPTV playback
                // so the two never play over each other. runCatching so a service-start quirk can
                // never crash the player on open (same defensive guard as the onBack path below).
                LaunchedEffect(Unit) {
                    runCatching {
                        context.startService(
                            Intent(context, IptvPlaybackService::class.java).apply {
                                action = ACTION_IPTV_PLAYBACK_STOP
                            },
                        )
                    }
                }

                val iptvPlayerVm: com.nourtube.app.iptv.IptvPlayerViewModel = hiltViewModel()
                val iptvStreamUrl by iptvPlayerVm.streamUrl.collectAsStateWithLifecycle()
                val iptvReopenRoute = iptvPlayerRoute(
                    iptvPlayerVm.kind, iptvPlayerVm.id, iptvPlayerVm.ext, iptvPlayerVm.title,
                )

                // Round 15: the floating window is gone (owner's call — it never rendered right on
                // device). Leaving the app while playing (Home / screen lock / app switch = ON_STOP)
                // continues this content as background AUDIO instead; the notification tap brings
                // the in-app player back. Back inside the app is a deliberate exit — no auto-audio.
                fun continueInBackgroundAudio(positionMs: Long): Boolean {
                    val url = iptvStreamUrl ?: return false
                    ContextCompat.startForegroundService(
                        context,
                        Intent(context, IptvPlaybackService::class.java).apply {
                            action = ACTION_IPTV_PLAY_AUDIO
                            putExtra(EXTRA_IPTV_STREAM_URL, url)
                            putExtra(EXTRA_IPTV_TITLE, iptvPlayerVm.title)
                            putExtra(EXTRA_IPTV_REOPEN_ROUTE, iptvReopenRoute)
                            // Round 26: hand off the VOD resume position so background audio continues
                            // from where the in-app player was (0 for live channels → no seek).
                            putExtra(EXTRA_IPTV_POSITION_MS, positionMs)
                        },
                    )
                    return true
                }

                IptvPlayerScreen(
                    onBack = {
                        // Leaving the IPTV player ("Close" in the back dialog, the back arrow, or
                        // phone Back): go back to the previous screen AND stop any background-audio
                        // service so its notification clears.
                        //
                        // BUGFIX (owner report: "Close closes the whole app"): navigate back FIRST,
                        // then stop the service inside runCatching. Previously the service call ran
                        // before popBackStack, so if startService threw (Android 14 can reject
                        // starting a foreground-typed service from some states) the exception
                        // propagated out of this click handler, popBackStack never ran, and the
                        // Activity crashed — which looked exactly like the whole app closing instead
                        // of returning to the last page. Popping first guarantees the user always
                        // lands back on the previous screen; runCatching guarantees the best-effort
                        // service stop can never crash the app. The in-app libVLC player itself is
                        // stopped by the screen's onDispose either way. "Keep playing"
                        // (onPlayInBackground) is the only path that keeps the service alive.
                        navController.popBackStack()
                        runCatching {
                            context.startService(
                                Intent(context, IptvPlaybackService::class.java).apply {
                                    action = ACTION_IPTV_PLAYBACK_STOP
                                },
                            )
                        }
                    },
                    isFullscreen = isPlayerFullscreen,
                    onToggleFullscreen = { isPlayerFullscreen = !isPlayerFullscreen },
                    // Round 26: left-half vertical swipe controls screen brightness (same Activity-
                    // window mechanism the YouTube player uses).
                    onSetBrightness = { level ->
                        activity?.window?.let { window ->
                            val attributes = window.attributes
                            attributes.screenBrightness = level.coerceIn(0f, 1f)
                            window.attributes = attributes
                        }
                    },
                    onBackgroundedWhilePlaying = { positionMs -> continueInBackgroundAudio(positionMs) },
                    onPlayInBackground = { url, kind, id, ext, title, positionMs ->
                        ContextCompat.startForegroundService(
                            context,
                            Intent(context, IptvPlaybackService::class.java).apply {
                                action = ACTION_IPTV_PLAY_AUDIO
                                putExtra(EXTRA_IPTV_STREAM_URL, url)
                                putExtra(EXTRA_IPTV_TITLE, title)
                                // Round 9: notification tap reopens THIS content's in-app player.
                                putExtra(EXTRA_IPTV_REOPEN_ROUTE, iptvPlayerRoute(kind, id, ext, title))
                                // Round 26: VOD resume position (0 for live).
                                putExtra(EXTRA_IPTV_POSITION_MS, positionMs)
                            },
                        )
                        navController.popBackStack()
                    },
                    onOpenChannel = { streamId, title ->
                        // Switch to a sibling live channel, replacing the current player entry so
                        // back doesn't stack players (Round 11).
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", title)) {
                            popUpTo(ROUTE_IPTV_PLAYER) { inclusive = true }
                        }
                    },
                    onOpenEpisode = { episodeId, ext, title, seriesId, season ->
                        // Swap to another episode WITHOUT stacking players: pop this one first.
                        navController.navigate(
                            iptvPlayerRoute("series", episodeId, ext, title, seriesId, season),
                        ) {
                            popUpTo(ROUTE_IPTV_PLAYER) { inclusive = true }
                        }
                    },
                    onPlayQueueItem = { item ->
                        // Auto-advance / next / previous through the play queue — replace this player.
                        navController.navigate(
                            iptvPlayerRoute(item.kind, item.id, item.ext, item.title, item.seriesId ?: "", item.season ?: ""),
                        ) {
                            popUpTo(ROUTE_IPTV_PLAYER) { inclusive = true }
                        }
                    },
                    isRecording = isIptvRecording,
                    onVideoRectChanged = iptvLibraryBridge::setVideoRect,
                    onToggleScreenRecord = {
                        when {
                            isIptvRecording -> context.startService(
                                Intent(context, ScreenRecordService::class.java).apply {
                                    action = ACTION_STOP_SCREEN_RECORD
                                },
                            )
                            isStartingIptvRecord -> Unit
                            else -> {
                                isStartingIptvRecord = true
                                iptvRecordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                )
            }
            composable(ROUTE_HISTORY) {
                HistoryScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_LINKS) {
                // v1.11.8: the share-sheet URL now lands HERE rather than on the swipe feed --
                // a shared link is a saved item, not a one-shot view.
                com.nourtube.app.links.LinksScreen(
                    snackbarHostState = snackbarHostState,
                    sharedUrl = sharedUrlForTikTok,
                    onSharedUrlConsumed = { sharedUrlForTikTok = null },
                    onOpenInPlayer = { externalId -> navController.navigateToPlayer(externalId) },
                )
            }
            composable(ROUTE_WATCHED) {
                WatchedScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_WATCH_LATER) {
                WatchLaterScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_LIKED) {
                LikedScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_PLAYLISTS) {
                PlaylistsScreen(
                    onPlaylistClick = { playlistId -> navController.navigate(playlistRoute(playlistId)) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(
                route = ROUTE_PLAYLIST_DETAIL,
                arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
            ) {
                PlaylistDetailScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_NOTIFICATIONS) {
                NotificationsScreen(
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onBack = { navController.popBackStack() },
                )
            }
            composable(ROUTE_SEARCH) {
                SearchScreen(
                    onBackClick = { navController.popBackStack() },
                    onVideoClick = { videoId -> openVideo(videoId) },
                    onVideoOptions = videoActionsViewModel::open,
                )
            }
            composable(ROUTE_WHATSAPP) {
                // Reads only what WhatsApp has already written to shared storage — viewed statuses
                // (which WhatsApp deletes after ~a day) and chat media it saved to the phone.
                WhatsAppStatusScreen(onBack = { navController.popBackStack() })
            }
            composable(ROUTE_DOWNLOADS) {
                DownloadsScreen(
                    onUpgradeClick = { navController.navigate(ROUTE_PAYWALL) },
                    onOpenManager = { navController.navigate(ROUTE_DOWNLOAD_MANAGER) },
                )
            }
            composable(ROUTE_DOWNLOAD_MANAGER) {
                DownloadManagerScreen(
                    onBack = { navController.popBackStack() },
                    onOpenWhatsAppSaver = { navController.navigate(ROUTE_WHATSAPP) },
                    onOpenLinkDownload = { navController.navigate(ROUTE_LINK_DOWNLOAD) },
                    onOpenFavorites = { navController.navigate(ROUTE_LINK_FAVORITES) },
                )
            }
            composable(ROUTE_LINK_FAVORITES) {
                com.nourtube.app.feature.downloads.favorites.FavoritesScreen(onBack = { navController.popBackStack() })
            }
            composable(ROUTE_LINK_DOWNLOAD) {
                com.nourtube.app.feature.downloads.ytdlp.AnalyzeLinkScreen(
                    onBack = { navController.popBackStack() },
                    onOpenManager = { navController.navigate(ROUTE_DOWNLOAD_MANAGER) { launchSingleTop = true } },
                    sharedText = linkDownloadText,
                )
            }
            composable(ROUTE_SETTINGS) {
                AppSettingsScreen(
                    onOpenDashboard = { navController.navigate(ROUTE_DASHBOARD) },
                    onReportProblem = { navController.navigate(ROUTE_FEEDBACK) },
                    onOpenQrTransfer = { navController.navigate(ROUTE_QR_TRANSFER) },
                    onOpenInstallQr = { navController.navigate(ROUTE_INSTALL_QR) },
                )
            }
            composable(ROUTE_SERVICES) {
                // The tab that replaced Nour TV. Every card opens a route that already existed --
                // nothing here re-implements a setting or a service, which is what stops the hub
                // and the Settings screen drifting apart.
                com.nourtube.app.services.ServicesScreen(
                    onReportProblem = { navController.navigate(ROUTE_FEEDBACK) },
                    onOpenQrTransfer = { navController.navigate(ROUTE_QR_TRANSFER) },
                    onOpenInstallQr = { navController.navigate(ROUTE_INSTALL_QR) },
                    onOpenFootball = { navController.navigate(ROUTE_FOOTBALL) },
                    onOpenCast = { navController.navigate(ROUTE_CAST) },
                    onOpenSettingsSection = { navController.navigate(settingsSectionRoute(it)) },
                )
            }
            composable(
                route = ROUTE_SETTINGS_SECTION,
                arguments = listOf(navArgument("section") { type = NavType.StringType }),
            ) { entry ->
                // The SAME settings screen, scoped to one group. An unknown/garbled argument falls
                // back to the whole screen rather than to a blank one.
                val section = com.nourtube.app.SettingsSection.entries
                    .firstOrNull { it.name == entry.arguments?.getString("section") }
                AppSettingsScreen(
                    onOpenDashboard = { navController.navigate(ROUTE_DASHBOARD) },
                    onReportProblem = { navController.navigate(ROUTE_FEEDBACK) },
                    onOpenQrTransfer = { navController.navigate(ROUTE_QR_TRANSFER) },
                    onOpenInstallQr = { navController.navigate(ROUTE_INSTALL_QR) },
                    section = section,
                )
            }
            composable(ROUTE_CAST) {
                // The discoverable door to casting: the Links row menu alone proved impossible to
                // find. Reports what the network has, and what this phone can and cannot do.
                com.nourtube.app.cast.CastScreen()
            }
            composable(ROUTE_FOOTBALL) {
                // v1.11.11's football feature, which was reachable ONLY through the Nour TV tab's
                // LIVE EVENT chip. Dropping that tab without this route would have deleted a
                // working feature by accident -- the reason the dependency check ran before the cut.
                com.nourtube.app.football.FootballMatchesScreen(
                    onOpenChannel = { streamId, name ->
                        navController.navigate(iptvPlayerRoute("live", streamId, "ts", name))
                    },
                    onBrowseSports = { navController.navigate(iptvBrowseRoute("live")) },
                )
            }
            composable(ROUTE_QR_TRANSFER) {
                // Screen-to-camera transfer: one phone animates QR codes, the other reads them.
                com.nourtube.app.qrtransfer.QrTransferScreen()
            }
            composable(ROUTE_INSTALL_QR) {
                // The permanent install code — unrelated to the transfer above: it never changes
                // and is meant to be screenshotted, forwarded and printed.
                com.nourtube.app.qrtransfer.InstallQrScreen()
            }
            composable(ROUTE_FEEDBACK) {
                // Both builds: users report a problem (text + optional screenshot) straight to the
                // owner via Firestore — no owner contact details shown.
                com.nourtube.app.dashboard.FeedbackScreen(onBack = { navController.popBackStack() })
            }
            composable(ROUTE_DASHBOARD) {
                // Owner's build only (the settings entry is hidden in the Shared build). Reads the
                // anonymous usage the Shared installs report to Firestore.
                com.nourtube.app.dashboard.DashboardScreen(onBack = { navController.popBackStack() })
            }
            composable(ROUTE_PAYWALL) { VipPaywallScreen(onDone = { navController.popBackStack() }) }
            composable(
                route = ROUTE_PLAYER,
                arguments = listOf(navArgument("videoId") { type = NavType.StringType }),
            ) { backStackEntry ->
                val videoId = backStackEntry.arguments?.getString("videoId")
                val bridge: PlayerDownloadBridge = hiltViewModel()
                val isDownloadingFullVideo by bridge.isDownloadingFullVideo.collectAsStateWithLifecycle()
                // Music player-skin waveform over the YouTube video (same design as IPTV).
                val ytSkinVm: AppSettingsViewModel = hiltViewModel()
                val ytPlayerSkin by ytSkinVm.store.playerSkin.collectAsStateWithLifecycle()

                // BUGFIX (user report): opening a YouTube video while IPTV was left playing in the
                // background left BOTH playing at once. Stop the IPTV background service here so only
                // one plays. (The IPTV player already stops itself; this covers the background audio.)
                val playerCtx = androidx.compose.ui.platform.LocalContext.current
                LaunchedEffect(Unit) {
                    runCatching {
                        playerCtx.startService(
                            Intent(playerCtx, IptvPlaybackService::class.java).apply {
                                action = ACTION_IPTV_PLAYBACK_STOP
                            },
                        )
                    }
                }

                val libraryBridge: PlayerLibraryBridge = hiltViewModel()
                // Round 20: feed the app-scoped auto-advancer this video's context so a queued/auto-
                // queue next still plays even if the video ends while the user is off the player
                // screen. The actual advance is driven by the scaffold's playbackEnded collector.
                val autoAdvancer = hiltViewModel<AutoAdvanceHolderViewModel>().autoAdvancer
                val isLiked by libraryBridge.isLiked.collectAsStateWithLifecycle()
                val isInWatchLater by libraryBridge.isInWatchLater.collectAsStateWithLifecycle()
                val isRecording by libraryBridge.isRecording.collectAsStateWithLifecycle()
                val queuedVideos by libraryBridge.queuedVideos.collectAsStateWithLifecycle()
                // Round 5 Task 9's "Add To" panel button: the currently open video, needed to call
                // VideoActionsViewModel.addToPlaylist -- see PlayerLibraryBridge.currentVideo's doc.
                val currentVideo by libraryBridge.currentVideo.collectAsStateWithLifecycle()
                // Round 5 Task 8's settings-sheet rows, bridged from :library-api's persisted
                // PlayerPrefs the same way isLiked/isInWatchLater are bridged above -- see
                // PlayerLibraryBridge's class doc on these five.
                val resizeMode by libraryBridge.resizeMode.collectAsStateWithLifecycle()
                val repeatEnabled by libraryBridge.repeatEnabled.collectAsStateWithLifecycle()
                val brightnessGestureEnabled by libraryBridge.brightnessGestureEnabled.collectAsStateWithLifecycle()
                val zoomGestureEnabled by libraryBridge.zoomGestureEnabled.collectAsStateWithLifecycle()
                val holdSpeed by libraryBridge.holdSpeed.collectAsStateWithLifecycle()
                // Round 5 Task 10's GreenTuber-style "Auto-queue" switch -- same PlayerPrefs-bridged
                // shape as the five settings-sheet values above.
                val autoQueueEnabled by libraryBridge.autoQueueEnabled.collectAsStateWithLifecycle()
                val context = LocalContext.current
                val activity = context as? Activity
                val playerCoroutineScope = rememberCoroutineScope()

                // Backs the GreenTuber-style rich info panel (title/views/likes/channel/comments/
                // related videos) under the player. Scoped to this same player/{videoId} back-stack
                // entry, like every other bridge/ViewModel above -- see PlayerDetailsViewModel's
                // class doc for the videoId/SavedStateHandle wiring and the watch-history-upgrade
                // rationale. Its own richer sealed [VideoDetailsUiState]/[CommentsUiState] are
                // flattened here into the plain values/booleans PlayerScreen's params expect --
                // :player has no dependency on this ViewModel's :app-local state types.
                val detailsViewModel: PlayerDetailsViewModel = hiltViewModel()
                val detailsState by detailsViewModel.details.collectAsStateWithLifecycle()
                val commentsState by detailsViewModel.comments.collectAsStateWithLifecycle()
                val isCommentsExpanded by detailsViewModel.commentsExpanded.collectAsStateWithLifecycle()
                val isSubscribedToChannel by detailsViewModel.isSubscribed.collectAsStateWithLifecycle()
                val videoDetails = (detailsState as? VideoDetailsUiState.Success)?.details
                val isDetailsLoading = detailsState is VideoDetailsUiState.Loading
                val detailsErrorMessage = (detailsState as? VideoDetailsUiState.Error)?.message
                val comments = (commentsState as? CommentsUiState.Success)?.comments
                val isCommentsLoading = commentsState is CommentsUiState.Loading
                val commentsErrorMessage = (commentsState as? CommentsUiState.Error)?.message

                // Round 20: keep the app-scoped auto-advancer in sync with this screen's context so a
                // queued/auto-queue next still plays even if the video ends off-screen. The scaffold's
                // playbackEnded collector drives the actual advance.
                LaunchedEffect(currentVideo?.id, videoDetails?.relatedVideos, autoQueueEnabled) {
                    autoAdvancer.updateContext(
                        currentVideoId = currentVideo?.id,
                        relatedVideos = videoDetails?.relatedVideos.orEmpty(),
                        autoQueueEnabled = autoQueueEnabled,
                    )
                }

                // True from the moment the system capture-consent dialog is launched until its
                // result callback fires -- guards against a rapid repeat tap on "Record screen"
                // launching a second consent dialog / a second ACTION_START_SCREEN_RECORD while
                // the first tap's consent flow is still in flight. The service itself also guards
                // against a double-start (see ScreenRecordService.beginRecording), but that guard
                // alone would still let a second consent dialog pop up needlessly; this closes the
                // UI-side gap the same bug class was fixed for on the "Download full video" button.
                var isStartingScreenRecord by remember { mutableStateOf(false) }

                // Records watch history for every player open, regardless of how the user got
                // here (direct VideoCard tap or the options sheet's "Play" action) -- see
                // PlayerLibraryBridge's class doc for why this closes a gap VideoActionsViewModel
                // .recordAndPlay alone leaves.
                LaunchedEffect(videoId) {
                    videoId?.let { libraryBridge.onVideoOpened(it) }
                }

                // Registered here ("app-side") rather than inside PlayerScreen because starting a
                // screen-capture consent flow needs an Activity context and the ActivityResult API,
                // neither of which :player depends on -- consistent with :player staying ignorant
                // of how its "Record screen" button's effects are actually carried out.
                val screenCaptureLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult(),
                ) { result ->
                    isStartingScreenRecord = false
                    val consentData = result.data
                    if (result.resultCode == Activity.RESULT_OK && consentData != null) {
                        val startIntent = Intent(context, ScreenRecordService::class.java).apply {
                            action = ACTION_START_SCREEN_RECORD
                            putExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, result.resultCode)
                            putExtra(EXTRA_SCREEN_RECORD_DATA, consentData)
                        }
                        ContextCompat.startForegroundService(context, startIntent)
                    } else {
                        playerCoroutineScope.launch {
                            snackbarHostState.showSnackbar(
                                scaffoldContext.getString(R.string.app_screen_record_denied),
                            )
                        }
                    }
                }

                // B7: ask for RECORD_AUDIO before the screen-capture consent so the recording can
                // include the video's own audio. Routing every start through this launcher is safe --
                // when the permission is already granted it fires the callback immediately with no
                // dialog. Audio is best-effort: whether granted or denied we proceed to the capture
                // (the service records video-only if audio isn't available).
                val recordAudioPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission(),
                ) {
                    val projectionManager = context.getSystemService(MediaProjectionManager::class.java)
                    screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                }

                var playerQualityRequest by remember { mutableStateOf<com.nourtube.app.feature.downloads.ytdlp.QualityRequest?>(null) }
                playerQualityRequest?.let { req ->
                    com.nourtube.app.feature.downloads.ytdlp.LinkQualitySheet(request = req, onDismiss = { playerQualityRequest = null })
                }

                PlayerScreen(
                    isFullscreen = isPlayerFullscreen,
                    onToggleFullscreen = { isPlayerFullscreen = !isPlayerFullscreen },
                    // v1.9.2: the unified controls are the default layout for every skin — the skin
                    // now only chooses their accent colour.
                    controlsAccent = com.nourtube.app.accent(ytPlayerSkin),
                    onSearch = { navController.navigate(ROUTE_SEARCH) },
                    isDownloadingFullVideo = isDownloadingFullVideo,
                    // Every player download goes through the quality sheet and the link-download engine
                    // (all qualities incl. 1080p+, pause/resume, Download Manager).
                    onDownloadFullVideo = { videoId?.let { playerQualityRequest = bridge.qualityRequestFor(it) } },
                    onDownloadVideoQuality = { _ -> videoId?.let { playerQualityRequest = bridge.qualityRequestFor(it) } },
                    onDownloadAudio = { videoId?.let { playerQualityRequest = bridge.qualityRequestFor(it) } },
                    onUpgradeClick = { navController.navigate(ROUTE_PAYWALL) },
                    isLiked = isLiked,
                    onToggleLike = libraryBridge::toggleLike,
                    isInWatchLater = isInWatchLater,
                    onToggleWatchLater = libraryBridge::toggleWatchLater,
                    isRecording = isRecording,
                    isStartingScreenRecord = isStartingScreenRecord,
                    onVideoRectChanged = libraryBridge::setVideoRect,
                    queuedVideos = queuedVideos,
                    // Round 9: tapping a queued row plays it now — remove it from the queue, then
                    // reuse the same rich record-and-navigate path related videos use.
                    onPlayQueued = { queued ->
                        libraryBridge.removeQueued(queued.id)
                        videoActionsViewModel.recordAndPlay(queued)
                    },
                    onRemoveQueued = libraryBridge::removeQueued,
                    onMoveQueuedUp = libraryBridge::moveQueuedUp,
                    onMoveQueuedDown = libraryBridge::moveQueuedDown,
                    // Round 5 Task 9's "Background" panel button: PlaybackService (:player) is a
                    // real Media3 MediaSessionService that already keeps the session + media
                    // notification running independent of this composable/PlayerViewModel's
                    // lifecycle (see PlaybackService's own class doc) -- nothing here pauses or
                    // releases playback on the way out, so popping this back-stack entry alone is
                    // "leave without stopping playback"; re-entering the same player/{videoId}
                    // route later reattaches to that same running MediaController/session rather
                    // than starting a fresh one.
                    onBackground = { navController.popBackStack() },
                    // Round 5 Task 11's "Popup" panel button: the video is already playing through
                    // this same open player's session, so -- unlike the options sheet's "Start
                    // playing in a popup" entry, which has to start playback itself first -- this
                    // only needs the overlay-permission check before popping out of the player (the
                    // same "leave without stopping playback" as onBackground above) and starting
                    // PopupPlayerService to show it.
                    onPopup = {
                        val id = videoId
                        if (id != null) {
                            requestOverlayPermission {
                                navController.popBackStack()
                                startPopupPlayerService(context, id)
                            }
                        }
                    },
                    // "Add To" panel button -- shares VideoActionsViewModel's playlist-picker
                    // dialog (VideoOptionsHost, mounted once below) with the options sheet's own
                    // "Add to playlist" entry; libraryBridge.currentVideo (Round 5 Task 9) is what
                    // this button knows to add, since the panel button itself has no Video in hand
                    // the way an options-sheet row does.
                    onAddToPlaylist = { currentVideo?.let(videoActionsViewModel::addToPlaylist) },
                    // Auto-advance: record the next queued video (if any) into watch history with
                    // its full metadata, then navigate to it, replacing the current player
                    // back-stack entry (popUpTo this route inclusive + launchSingleTop) so "back"
                    // from the auto-advanced video returns to wherever the *first* video was
                    // opened from, not to the video that just finished playing. Delegated to
                    // libraryBridge.advanceToNext (rather than driven from playerCoroutineScope,
                    // which is scoped to this back-stack entry and would be cancelled by a
                    // concurrent user back-press mid-advance) so the watch-history write can't be
                    // torn apart from removing the video off the queue -- see advanceToNext's doc.
                    // Only ever invoked off a genuine STATE_ENDED transition (PlaybackEndedGuard,
                    // inside PlayerScreen), which never happens while the "Repeat" toggle below is
                    // on (Player.REPEAT_MODE_ONE) -- intentional, documented decision (Round 5 Task
                    // 8 review): see PlayerViewModel.setRepeatEnabled's doc. Repeat silently wins
                    // over auto-advance for as long as it stays on.
                    //
                    // videoDetails?.relatedVideos (Round 5 Task 10's "Auto-queue") is passed straight
                    // through from this same composition's PlayerDetailsViewModel state -- see
                    // advanceToNext's doc for why it's plumbed in here rather than the bridge
                    // reaching into that ViewModel itself. Only ever consulted when the play queue
                    // above is empty and the Auto-queue toggle is on.
                    // Round 20: auto-advance moved to the scaffold's app-scoped playbackEnded
                    // collector (works off-screen + can't be cancelled by leaving the player), so
                    // the screen no longer triggers it — leaving it here too would double-advance.
                    onPlaybackEnded = {},
                    onToggleScreenRecord = {
                        when {
                            isRecording -> context.startService(
                                Intent(context, ScreenRecordService::class.java).apply {
                                    action = ACTION_STOP_SCREEN_RECORD
                                },
                            )
                            // A consent dialog is already in flight from an earlier tap -- no-op
                            // rather than launching a second one.
                            isStartingScreenRecord -> Unit
                            else -> {
                                isStartingScreenRecord = true
                                // Request audio first; its callback launches the capture (B7).
                                recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        }
                    },
                    videoDetails = videoDetails,
                    isDetailsLoading = isDetailsLoading,
                    detailsErrorMessage = detailsErrorMessage,
                    isSubscribed = isSubscribedToChannel,
                    onToggleSubscribe = detailsViewModel::toggleSubscribe,
                    // A6: tapping the player's channel row opens that channel's page (the same
                    // ChannelScreen the Subscriptions tab uses), reusing the existing channel route.
                    onOpenChannel = { channelId -> navController.navigate(channelRoute(channelId)) },
                    onShare = {
                        videoId?.let { id ->
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "https://www.youtube.com/watch?v=$id")
                            }
                            context.startActivity(Intent.createChooser(sendIntent, null))
                        }
                    },
                    isCommentsExpanded = isCommentsExpanded,
                    onToggleComments = detailsViewModel::toggleComments,
                    isCommentsLoading = isCommentsLoading,
                    comments = comments,
                    commentsErrorMessage = commentsErrorMessage,
                    // Tapping (or opening the options sheet for) a related video reuses the exact
                    // same "rich navigation" the options sheet's own "Play" action already gets --
                    // VideoActionsViewModel.recordAndPlay records the full Video into watch history
                    // (not just an id) before navigating, and VideoActionsViewModel.open feeds the
                    // one global VideoOptionsHost sheet mounted at the scaffold level below, exactly
                    // like every other screen's onVideoOptions.
                    onRelatedVideoClick = videoActionsViewModel::recordAndPlay,
                    onRelatedVideoOptions = videoActionsViewModel::open,
                    // Round 5 Task 8's settings sheet + gesture params -- PlayerSettingsSheet
                    // itself lives entirely in :player (opened by local state there), so nothing
                    // about *showing* it is wired here; only the persisted rows' values/callbacks
                    // (bridged above) and the brightness-gesture's Activity-window plumbing are.
                    resizeMode = resizeMode,
                    onSelectResizeMode = libraryBridge::onSelectResizeMode,
                    repeatEnabled = repeatEnabled,
                    onToggleRepeat = libraryBridge::toggleRepeat,
                    brightnessGestureEnabled = brightnessGestureEnabled,
                    onToggleBrightnessGesture = libraryBridge::toggleBrightnessGesture,
                    zoomGestureEnabled = zoomGestureEnabled,
                    onToggleZoomGesture = libraryBridge::toggleZoomGesture,
                    holdSpeed = holdSpeed,
                    onSelectHoldSpeed = libraryBridge::onSelectHoldSpeed,
                    autoQueueEnabled = autoQueueEnabled,
                    onToggleAutoQueue = libraryBridge::toggleAutoQueue,
                    // The one place :player's left-half vertical drag gesture actually reaches the
                    // Activity: :player itself only ever sees this plain (Float) -> Unit callback,
                    // never the Activity/Window/context it closes over here. A null activity (the
                    // LocalContext.current in this composition isn't one, e.g. a preview host)
                    // silently no-ops rather than crashing.
                    onSetBrightness = { level ->
                        activity?.window?.let { window ->
                            val attributes = window.attributes
                            attributes.screenBrightness = level.coerceIn(0f, 1f)
                            window.attributes = attributes
                        }
                    },
                )
            }
        }
    }

    // Round 8 backup/restore: restore unpacks the picked zip over files/datastore and then kills
    // the process — live DataStore instances cache their state, so only a fresh start reads the
    // restored files cleanly. The snackbar shows first so the user knows the restart is deliberate.
    val restoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { pickedUri ->
        if (pickedUri != null) {
            scaffoldCoroutineScope.launch {
                val result = withContext(Dispatchers.IO) { AppBackup.restore(scaffoldContext, pickedUri) }
                result.fold(
                    onSuccess = {
                        snackbarHostState.showSnackbar(
                            scaffoldContext.getString(R.string.app_restored_restarting),
                        )
                        delay(1_200)
                        exitProcess(0)
                    },
                    onFailure = { error ->
                        snackbarHostState.showSnackbar(
                            error.message ?: scaffoldContext.getString(R.string.app_restore_failed),
                        )
                    },
                )
            }
        }
    }

    if (showAccountSheet) {
        AccountSheet(
            profile = profile,
            onVipSettingsClick = {
                showAccountSheet = false
                navController.navigate(ROUTE_SETTINGS)
            },
            onDownloadsClick = {
                showAccountSheet = false
                navController.navigate(ROUTE_DOWNLOADS)
            },
            onServicesClick = {
                showAccountSheet = false
                navController.navigate(ROUTE_SERVICES)
            },
            onBackupClick = {
                showAccountSheet = false
                scaffoldCoroutineScope.launch {
                    val result = withContext(Dispatchers.IO) { AppBackup.backup(scaffoldContext) }
                    snackbarHostState.showSnackbar(
                        result.fold(
                            onSuccess = { name ->
                                scaffoldContext.getString(R.string.app_backup_saved, name)
                            },
                            onFailure = { error ->
                                error.message ?: scaffoldContext.getString(R.string.app_backup_failed)
                            },
                        ),
                    )
                }
            },
            onRestoreClick = {
                showAccountSheet = false
                restoreLauncher.launch(arrayOf("application/zip", "application/octet-stream"))
            },
            onDismiss = { showAccountSheet = false },
        )
    }

    // Global per-video options sheet -- every screen's onVideoOptions above opens it via
    // videoActionsViewModel::open. "Play" from the sheet also records watch history via
    // VideoActionsViewModel.recordAndPlay (redundantly with PlayerLibraryBridge.onVideoOpened
    // below, since both paths land on the same videoId) -- see VideoActionsViewModel's and
    // PlayerLibraryBridge's class docs for the split: the options sheet records with a full Video
    // it already has in hand, while the player route's LaunchedEffect above is what actually
    // closes the gap for every other, videoId-only path (direct VideoCard taps included).
    // 0.20.2 (owner request): "one video is running and I want to browse another — it starts
    // automatically and the running one stops and hides". Tapping a video while another plays now
    // asks what to do instead of hijacking playback. See [pendingOpenVideoId].
    pendingOpenVideoId?.let { targetVideoId ->
        val nowPlayingTitle = miniPlayerState?.title.orEmpty()
        AlertDialog(
            onDismissRequest = { pendingOpenVideoId = null },
            title = { Text(stringResource(R.string.app_already_playing_title)) },
            text = {
                Text(
                    if (nowPlayingTitle.isBlank()) {
                        stringResource(R.string.app_already_playing_body)
                    } else {
                        stringResource(R.string.app_already_playing_named, nowPlayingTitle)
                    },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingOpenVideoId = null
                    goToPlayer(targetVideoId)
                }) { Text(stringResource(R.string.app_play_now)) }
            },
            dismissButton = {
                Row {
                    // Keep browsing is deliberately first: it's the reason this dialog exists, and
                    // it's the safest option — nothing changes, the video keeps playing.
                    TextButton(onClick = { pendingOpenVideoId = null }) {
                        Text(stringResource(R.string.app_keep_watching))
                    }
                    TextButton(onClick = {
                        pendingOpenVideoId = null
                        miniPlayerViewModel.enqueueById(targetVideoId) { message ->
                            appScope.launch { snackbarHostState.showSnackbar(message) }
                        }
                    }) { Text(stringResource(R.string.app_add_to_queue)) }
                }
            },
        )
    }

    VideoOptionsHost(
        snackbarHostState = snackbarHostState,
        onNavigateToPlayer = { videoId -> navController.navigateToPlayer(videoId) },
        onNavigateToChannel = { channelId -> navController.navigate(channelRoute(channelId)) },
        onPaywall = { navController.navigate(ROUTE_PAYWALL) },
        // Round 5 Task 11's "Start playing in a popup" sheet entry: check the overlay permission
        // first (matching the player panel's "Popup" button above), then actually start playback
        // via the T9 background-start path and finally PopupPlayerService once it's playing -- see
        // VideoActionEvent.RequestPopupPlayer's and VideoActionsViewModel.startPopupPlayback's docs.
        onRequestPopupPlayer = { video ->
            requestOverlayPermission {
                videoActionsViewModel.startPopupPlayback(video) {
                    startPopupPlayerService(scaffoldContext, video.id)
                }
            }
        },
        viewModel = videoActionsViewModel,
    )
}

@Composable
private fun NourTubeBottomBar(navController: NavHostController, currentRoute: String?) {
    // ROOT CAUSE (Round 6 Task 1): Home is the graph's *start* destination, so `popUpTo` never
    // actually removes it from the back stack -- `inclusive` defaults to false, so the pop stops
    // just above Home, only clearing whatever secondary/non-tab route(s) sit on top of it (e.g.
    // Downloads, pushed from the account sheet on top of whichever tab was current). That part is
    // fine. The break is in what AndroidX Navigation's `popUpTo(...) { saveState = true }` does as
    // bookkeeping for that pop: `NavController.popBackStackInternal` *also* records the
    // just-popped state under the popUpTo target's own id -- "in case it's a nested graph's start
    // destination" (this is the mechanism the framework's own multiple-back-stacks pattern relies
    // on, where each tab is a nested graph and its start destination needs its own sub-stack
    // restorable). Here, Home is simultaneously the popUpTo target *and* the destination being
    // navigated to in this same call, so that fresh `backStackMap[home.id] -> <just-popped state>`
    // entry is immediately visible to the `restoreState = true` check later in that same
    // `navigate()` invocation -- which matches on it and pushes the just-popped secondary route(s)
    // straight back onto the stack. Net effect: tapping Home from Downloads (or from any secondary
    // route sitting above any tab) pops it, then instantly re-pushes it -- the screen never
    // visibly changes, i.e. the tap "does nothing". Music/Subscriptions/Library don't hit this,
    // since none of them is ever simultaneously the popUpTo target and the navigate target.
    //
    // Fix: Home never needs `restoreState` -- it's never removed from the back stack in the first
    // place (popUpTo's default `inclusive = false` guarantees that), so there is nothing to
    // restore for it. Disabling `restoreState` only when navigating to the start destination
    // closes the self-undo while leaving `saveState`/`restoreState` intact for the other three
    // tabs, so their own scroll position / state is still preserved when switching away and back.
    fun navigateToTab(route: String) {
        val isStartDestination = route == navController.graph.findStartDestination().route
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = !isStartDestination
        }
    }

    // Round 26 NOUR bottom bar (see NourNavBar): نور = light. The user picks one of six light styles
    // in Settings; read it here so switching recomposes the bar instantly. navigateToTab (the
    // save/restore-state wiring) + currentRoute stay here; NourNavBar is purely presentational.
    val settingsVm: AppSettingsViewModel = hiltViewModel()
    val navStyle by settingsVm.store.navStyle.collectAsStateWithLifecycle()
    // Kids mode hides the browser, Live TV and Services from the bar entirely -- a child cannot tap
    // what is not drawn. The route guard in the graph is the real gate; this is what makes the app
    // *look* like a child's app rather than an adult one with locked doors.
    val kidsMode by settingsVm.store.kidsMode.collectAsStateWithLifecycle()
    val visibleTabs = if (kidsMode) {
        com.nourtube.app.kids.kidsModeTabs(BOTTOM_BAR_TAB_ROUTES)
    } else {
        BOTTOM_BAR_TAB_ROUTES
    }
    // A secondary screen lights the tab it belongs to, never Home: every IPTV screen (browse,
    // divisions, live, player...) belongs to Live TV; the download manager and its sub-screens
    // (WhatsApp saver, link download, favourites) belong to Videos. Anything else (Settings,
    // search, feedback...) lights nothing. Root cause of "Home glows on every screen": an
    // unmatched route fell through to tab 0 in NourNavBar.activeIndex; now unmatched = no tab lit.
    val tabRoute = when (currentRoute) {
        null -> null
        in BOTTOM_BAR_TAB_ROUTES -> currentRoute
        else -> when {
            currentRoute.startsWith(ROUTE_IPTV) -> ROUTE_IPTV
            currentRoute == ROUTE_DOWNLOAD_MANAGER || currentRoute == ROUTE_WHATSAPP ||
                currentRoute == ROUTE_LINK_DOWNLOAD || currentRoute == ROUTE_LINK_FAVORITES ||
                currentRoute == ROUTE_DOWNLOADS -> ROUTE_TIKTOK
            else -> null
        }
    }
    NourNavBar(
        style = navStyle,
        currentRoute = tabRoute,
        onNavigate = { navigateToTab(it) },
        tabs = visibleTabs.map { route ->
            NourNavTab(
                route = route,
                icon = bottomBarIcon(route),
                label = stringResource(bottomBarLabelRes(route)),
                contentDescription = bottomBarContentDescription(route),
            )
        },
    )
}

/**
 * The bottom bar, in order — the single source of truth for which destinations have a door there.
 *
 * `nourTv` is deliberately absent. The bar carried **two** TV destinations, Live TV (the real Xtream
 * section) and Nour TV (free iptv-org playlists), and the owner asked for one. Its `ROUTE_NOUR_TV`
 * destination is still registered in the graph, so an existing deep link or a restored back-stack
 * entry still resolves rather than crashing — it simply has no tab any more. `BottomBarTest` pins
 * both halves of that.
 */
internal val BOTTOM_BAR_TAB_ROUTES = listOf(
    ROUTE_HOME,
    ROUTE_BROWSER,
    ROUTE_TIKTOK,
    ROUTE_IPTV,
)

/** The route Nour TV used to occupy, kept resolvable for old deep links. Asserted by `BottomBarTest`. */
internal const val LEGACY_NOUR_TV_ROUTE = ROUTE_NOUR_TV

private fun bottomBarIcon(route: String) = when (route) {
    // NourTube2: letter-shaped icons that spell NOUR: N Home, O Browser, U Videos, R Live TV.
    ROUTE_TIKTOK -> NourLetterIcons.U
    ROUTE_SUBSCRIPTIONS -> Icons.Rounded.Subscriptions
    ROUTE_LIBRARY -> Icons.Rounded.VideoLibrary
    ROUTE_BROWSER -> NourLetterIcons.O
    ROUTE_IPTV -> NourLetterIcons.R
    ROUTE_SERVICES -> Icons.Rounded.Apps
    else -> NourLetterIcons.N
}

private fun bottomBarLabelRes(route: String) = when (route) {
    // The tab is "Videos & Downloads"; the seven-tab bar only has room for "Videos".
    ROUTE_TIKTOK -> R.string.nav_tiktok_short
    ROUTE_SUBSCRIPTIONS -> R.string.nav_subs
    ROUTE_LIBRARY -> R.string.nav_library
    ROUTE_BROWSER -> R.string.nav_browser
    ROUTE_IPTV -> R.string.nav_live_tv
    ROUTE_SERVICES -> R.string.nav_services
    else -> R.string.nav_home
}

/** English, and deliberately so: TalkBack reads this, and it must not depend on the UI locale. */
internal fun bottomBarContentDescription(route: String) = when (route) {
    ROUTE_TIKTOK -> "Videos and Downloads"
    ROUTE_SUBSCRIPTIONS -> "Subscriptions"
    ROUTE_LIBRARY -> "Library"
    ROUTE_BROWSER -> "Browser"
    ROUTE_IPTV -> "Live TV"
    ROUTE_SERVICES -> "Services"
    else -> "Home"
}

package com.nourtube.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.nourtube.app.browser.BrowserSession
import com.nourtube.app.iptv.EXTRA_OPEN_IPTV_ROUTE
import com.nourtube.app.player.EXTRA_OPEN_VIDEO_ID
import android.content.BroadcastReceiver
import android.content.res.Configuration
import com.nourtube.app.player.PipBridge
import com.nourtube.app.player.PlayerConnection
import com.nourtube.app.popup.EXTRA_EXPAND_VIDEO_ID
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    // Round 23: apply the user's chosen language by wrapping the base context in the picked locale.
    // Runs before Hilt, so it reads the setting straight from SharedPreferences (see AppLocale).
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    @Inject
    lateinit var playerConnection: PlayerConnection

    /**
     * Round 15: if the main player was auto-paused because another app took audio focus (e.g. a
     * Facebook video), returning to this app resumes it — the user's "continue running after I
     * leave the other video" ask. A user-initiated pause is untouched (the connection only resumes
     * a focus-loss pause).
     */
    override fun onResume() {
        super.onResume()
        playerConnection.resumeIfPausedByAudioFocusLoss()
    }

    /**
     * System PiP auto-enter: leaving to Home while a registered player screen says it is playing
     * drops the app into the PiP window instead of the background (in which case the IPTV
     * background-audio handoff never fires, because ON_STOP never arrives — the video keeps
     * playing in the window). Nothing playing = unchanged background behavior.
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        PipBridge.onUserLeaveHint(this)
    }

    /** Mirrors PiP mode to the player screens, which hide all chrome and keep only the video. */
    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipBridge.onPictureInPictureModeChanged(isInPictureInPictureMode)
    }

    override fun onDestroy() {
        pipControlReceiver?.let { runCatching { unregisterReceiver(it) } }
        pipControlReceiver = null
        super.onDestroy()
    }

    // Must be registered unconditionally before the Activity reaches STARTED (the Activity Result
    // API's contract), even though it's only ever launched on API 33+ below.
    private val requestNotificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // No-op either way: granted just means PlaybackService's media-session notification
            // can show; denied means playback still works, the notification just won't appear.
        }

    /**
     * The video id whose player screen should be opened on next composition, from one of two
     * deep-link sources that mean the same thing ("show this video's player now"):
     * - Round 5 Task 11's popup player "Expand" button ([EXTRA_EXPAND_VIDEO_ID], see
     *   `com.nourtube.app.popup.PopupPlayerService.onExpandClicked`).
     * - Round 6 Task 5's media-notification tap ([EXTRA_OPEN_VIDEO_ID], set on the [MediaSession]'s
     *   session activity by `com.nourtube.app.player.PlaybackService`).
     *
     * Read in [onCreate] (cold start) and [onNewIntent] (the common case, since both sources are
     * only reachable once `MainActivity` already exists) and surfaced to [NourTubeApp] as plain
     * Compose state, the same "cross the Activity/Compose boundary as a plain value" discipline
     * every other Activity-only concern in this app follows (see `onSetBrightness`'s doc in
     * `NourTubeApp.kt` for the sibling case). `NourTubeScaffold` consumes it once via a
     * `LaunchedEffect` and reports back through `onExpandVideoIdConsumed` so it isn't re-navigated
     * to on every recomposition.
     */
    private var pendingExpandVideoId by mutableStateOf<String?>(null)

    /**
     * The IPTV player route to reopen, from the background-audio/floating notification tap (Round 9,
     * [EXTRA_OPEN_IPTV_ROUTE] set by `com.nourtube.app.iptv.IptvPlaybackService`). Surfaced to
     * [NourTubeApp] the same plain-Compose-state way as [pendingExpandVideoId].
     */
    private var pendingIptvRoute by mutableStateOf<String?>(null)

    /**
     * Round 25: a URL shared to NourTube via the Android share sheet (ACTION_SEND text/plain — see
     * the manifest). Surfaced to [NourTubeApp] the same plain-Compose-state way as
     * [pendingExpandVideoId]; the TikTok route consumes it and auto-runs the resolver engine.
     */
    private var pendingSharedUrl by mutableStateOf<String?>(null)

    /**
     * v1.16.0: a phone video/audio file opened with NourTube ("Open with" = ACTION_VIEW, or "Share"
     * of the file = ACTION_SEND with EXTRA_STREAM). Opened straight in the player by [NourTubeApp].
     */
    private var pendingLocalMedia by mutableStateOf<com.nourtube.app.phonemedia.IncomingMediaRequest?>(null)

    /**
     * Text shared through the "Download (NourTube)" share option (the `.LinkDownloadShare` alias).
     * It opens the Download-from-a-link screen instead of the resolver, see [NourTubeApp].
     */
    private var pendingLinkDownload by mutableStateOf<String?>(null)

    @javax.inject.Inject lateinit var linkDownloadSettings: com.nourtube.app.feature.downloads.ytdlp.LinkDownloadSettings
    @javax.inject.Inject lateinit var bubbleControl: com.nourtube.app.feature.downloads.ytdlp.FloatingBubbleControl

    // System PiP: the remote-action broadcast receiver (see PipBridge), registered for the
    // activity's lifetime; the play/pause/next/previous buttons on the PiP window land here.
    private var pipControlReceiver: BroadcastReceiver? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pipControlReceiver = PipBridge.registerControlReceiver(this)
        // A real launch (not a rotation/config-change recreate): the browser should start over on
        // one fresh home tab rather than restoring last session's tabs. See [BrowserSession].
        if (savedInstanceState == null) BrowserSession.markFreshLaunch()
        requestNotificationPermissionIfNeeded()
        pendingExpandVideoId = intent?.openOrExpandVideoId()
        pendingIptvRoute = intent?.getStringExtra(EXTRA_OPEN_IPTV_ROUTE)
        // Only on a real launch: a recreate (dark mode, language change, restore after process
        // death) re-delivers the same intent and would open the same file again.
        pendingLocalMedia = if (savedInstanceState == null) intent?.localMediaOrNull() else null
        pendingLinkDownload = if (pendingLocalMedia == null) intent?.linkDownloadTextOrNull() else null
        pendingSharedUrl = if (pendingLocalMedia == null && pendingLinkDownload == null) intent?.sharedUrlOrNull() else null
        // The floating download bubble was on last time: bring it back (the service checks the permission).
        if (linkDownloadSettings.bubbleEnabled.value && bubbleControl.canDrawOverlays()) bubbleControl.start()
        // If the last run died, this is the only place the reason survives (see [CrashReporter]).
        val lastCrash = CrashReporter.readAndClear(this)
        // First-run welcome (0.23.x): shown once, before anything else, so a new user (the owner is
        // launching to friends) gets a tour of every feature. Flag in the shared settings prefs.
        val welcomePrefs = getSharedPreferences(SETTINGS_PREFS, MODE_PRIVATE)
        val isArabic = resources.configuration.locales[0].language == "ar"
        // What's-new (owner request, Round 30): shown once per update — the running versionCode is
        // newer than the last stamped one and this build lists changes. Read from PackageInfo (not
        // BuildConfig: this module doesn't generate it), same as CrashReporter.
        val pkgInfo = packageManager.getPackageInfo(packageName, 0)
        val currentVersionCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            pkgInfo.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION") pkgInfo.versionCode
        }
        val lastSeenVersion = welcomePrefs.getInt(KEY_LAST_SEEN_VERSION, 0)
        val whatsNewItems = resources.getStringArray(R.array.whats_new_items).toList()
        setContent {
            var showWelcome by androidx.compose.runtime.remember {
                androidx.compose.runtime.mutableStateOf(!welcomePrefs.getBoolean(KEY_WELCOME_SHOWN, false))
            }
            var showWhatsNew by androidx.compose.runtime.remember {
                // `lastSeenVersion in 1 until current`: a fresh install (0) counts as covered by the
                // first-run welcome, so only real updates trigger this.
                androidx.compose.runtime.mutableStateOf(
                    shouldShowWhatsNew(
                        lastSeenVersion = lastSeenVersion,
                        currentVersionCode = currentVersionCode,
                        hasItems = whatsNewItems.isNotEmpty(),
                        welcomeAlreadyShown = welcomePrefs.getBoolean(KEY_WELCOME_SHOWN, false),
                        updatedSinceFirstInstall = pkgInfo.lastUpdateTime > pkgInfo.firstInstallTime,
                    ),
                )
            }
            // NourTube2 (item 11): force the layout direction from the chosen app language, so a
            // language switch flips RTL/LTR immediately instead of keeping the old direction.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalLayoutDirection provides
                    if (AppLocale.isRtl(this@MainActivity)) androidx.compose.ui.unit.LayoutDirection.Rtl
                    else androidx.compose.ui.unit.LayoutDirection.Ltr,
            ) {
            NourTubeApp(
                pendingExpandVideoId = pendingExpandVideoId,
                onExpandVideoIdConsumed = { pendingExpandVideoId = null },
                pendingIptvRoute = pendingIptvRoute,
                onIptvRouteConsumed = { pendingIptvRoute = null },
                pendingSharedUrl = pendingSharedUrl,
                onSharedUrlConsumed = { pendingSharedUrl = null },
                pendingLocalMedia = pendingLocalMedia,
                onLocalMediaConsumed = { pendingLocalMedia = null },
                pendingLinkDownload = pendingLinkDownload,
                onLinkDownloadConsumed = { pendingLinkDownload = null },
            )
            }
            if (showWelcome) {
                com.nourtube.app.core.ui.theme.NourTubeTheme {
                    WelcomeScreen(isArabic = isArabic, onStart = {
                        welcomePrefs.edit()
                            .putBoolean(KEY_WELCOME_SHOWN, true)
                            .putInt(KEY_LAST_SEEN_VERSION, currentVersionCode)
                            .apply()
                        showWelcome = false
                        // The welcome covers everything new; don't stack What's-new on top of it.
                        showWhatsNew = false
                    })
                }
            } else if (showWhatsNew) {
                com.nourtube.app.core.ui.theme.NourTubeTheme {
                    WhatsNewScreen(items = whatsNewItems, onDone = {
                        welcomePrefs.edit().putInt(KEY_LAST_SEEN_VERSION, currentVersionCode).apply()
                        showWhatsNew = false
                    })
                }
            }
            if (lastCrash != null) CrashReportDialog(report = lastCrash)
        }
    }

    /**
     * Handles the popup player's "Expand" button when `MainActivity` is already running: its
     * `Intent` carries `FLAG_ACTIVITY_SINGLE_TOP`, so with this Activity already on top of its own
     * task, the system reuses the running instance and calls this instead of [onCreate].
     */
    // The floating download bubble hides while NourTube is on screen (see FloatingBubbleService).
    override fun onStart() {
        super.onStart()
        com.nourtube.app.bubble.FloatingBubbleService.appInForeground.value = true
    }

    override fun onStop() {
        com.nourtube.app.bubble.FloatingBubbleService.appInForeground.value = false
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingExpandVideoId = intent.openOrExpandVideoId()
        pendingIptvRoute = intent.getStringExtra(EXTRA_OPEN_IPTV_ROUTE)
        pendingLocalMedia = intent.localMediaOrNull()
        pendingLinkDownload = if (pendingLocalMedia == null) intent.linkDownloadTextOrNull() else null
        pendingSharedUrl = if (pendingLocalMedia == null && pendingLinkDownload == null) intent.sharedUrlOrNull() else null
    }

    /**
     * The phone file handed to NourTube, if this intent is "Open with" / "Share" of a video or audio
     * file. The MIME type can be missing or generic (some file managers send `* / *`), so a `content`
     * or `file` URI on ACTION_VIEW is accepted on the strength of the intent filter that matched.
     */
    private fun Intent.localMediaOrNull(): com.nourtube.app.phonemedia.IncomingMediaRequest? {
        val mime = type.orEmpty()
        val isMedia = mime.startsWith("video/") || mime.startsWith("audio/")
        val uri: android.net.Uri? = when (action) {
            Intent.ACTION_VIEW -> data?.takeIf { it.scheme == "content" || it.scheme == "file" }
            Intent.ACTION_SEND -> if (isMedia) streamExtra() else null
            else -> null
        }
        return uri?.let { com.nourtube.app.phonemedia.IncomingMediaRequest(it, flags, type) }
    }

    @Suppress("DEPRECATION")
    private fun Intent.streamExtra(): android.net.Uri? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java)
        } else {
            getParcelableExtra(Intent.EXTRA_STREAM)
        }

    /**
     * The URL shared into NourTube: for ACTION_SEND text/plain, the first http(s) link inside
     * EXTRA_TEXT (share sheets add surrounding text, so extract the link). Null for any other intent.
     */
    /** The shared text when this intent came through the "Download (NourTube)" alias, else null. */
    private fun Intent.linkDownloadTextOrNull(): String? {
        if (action != Intent.ACTION_SEND) return null
        if (component?.className?.endsWith(".LinkDownloadShare") != true) return null
        return getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.isNotBlank() }
    }

    private fun Intent.sharedUrlOrNull(): String? {
        if (action != Intent.ACTION_SEND) return null
        val text = getStringExtra(Intent.EXTRA_TEXT) ?: return null
        return Regex("""https?://\S+""").find(text)?.value
    }

    /**
     * The video id to open, from either deep-link extra (see [pendingExpandVideoId]'s doc). The
     * notification tap ([EXTRA_OPEN_VIDEO_ID]) and the popup "Expand" ([EXTRA_EXPAND_VIDEO_ID]) can
     * never both be present on one intent, so either-order coalescing is fine.
     */
    private fun Intent.openOrExpandVideoId(): String? =
        // Blank ids are dropped here too: one reached the player route as the literal "player/"
        // deep link in the 2026-12-10 cold-start crash (build 1080).
        getStringExtra(EXTRA_OPEN_VIDEO_ID)?.takeIf(::isNavigablePlayerVideoId)
            ?: getStringExtra(EXTRA_EXPAND_VIDEO_ID)?.takeIf(::isNavigablePlayerVideoId)

    /**
     * `:player`'s manifest declares `POST_NOTIFICATIONS` for [PlaybackService][com.nourtube.app.player.PlaybackService]'s
     * media-session notification, but on API 33+ that declaration alone isn't enough — it also
     * requires a runtime request, or the notification silently never shows. A single ask-once
     * request at app start is sufficient here: no rationale UI or settings-redirect flow.
     */
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val alreadyGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
        if (!alreadyGranted) {
            requestNotificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

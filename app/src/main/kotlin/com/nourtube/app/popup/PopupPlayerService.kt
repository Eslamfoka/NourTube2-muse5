package com.nourtube.app.popup

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.nourtube.app.MainActivity
import com.nourtube.app.R
import com.nourtube.app.player.PlayerConnection
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * `Intent` extra carrying the video id [PopupPlayerService] is currently showing -- purely
 * cosmetic/for the "expand" deep link ([EXTRA_EXPAND_VIDEO_ID]), since the actual playback state
 * always lives on the shared [PlayerConnection] session regardless of this value.
 */
const val EXTRA_POPUP_VIDEO_ID = "com.nourtube.app.popup.extra.VIDEO_ID"

/**
 * `Intent` extra [MainActivity] reads to navigate straight to a video's player route -- set on the
 * [MainActivity] intent launched by [PopupPlayerService]'s "expand" button.
 */
const val EXTRA_EXPAND_VIDEO_ID = "com.nourtube.app.popup.extra.EXPAND_VIDEO_ID"

private const val NOTIFICATION_CHANNEL_ID = "popup_player"
private const val NOTIFICATION_ID = 4401

/** The popup window's fixed width; its height is derived via [popupHeightPx] to keep a 16:9 aspect ratio. */
private const val POPUP_WIDTH_DP = 240

/**
 * Hosts a small draggable [PlayerView] in a [WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY]
 * window over other apps -- GreenTuber's "Popup" mode (Round 5 Task 11). Does **not** create its
 * own player: it injects the same app-wide [PlayerConnection] singleton
 * (`PlayerModule` binds `MediaControllerPlayerConnection` as `@Singleton`, the exact instance
 * `VideoActionsViewModel`/`PlayerViewModel` already share) and attaches its already-connected
 * `MediaController` straight onto the [PlayerView]. There's no second controller to the session at
 * all -- just a second UI surface on the one this process already holds, simpler still than the
 * "a second controller to the same session is legal" fallback this class doc anticipates in case a
 * later change needs it. Playback is always already running by the time this service starts (both
 * call sites -- the player panel's "Popup" button and the options sheet's "Start playing in a
 * popup" entry, both wired in `NourTubeApp.kt` -- start/confirm playback before starting this
 * service), so [PlayerConnection.connect] here is a defensive, idempotent no-op in the common case.
 *
 * Two overlay buttons, both removing the window and stopping this service:
 * - **Close** (`✕`): also [PlayerConnection.pause]s playback -- the simplest, most honest
 *   semantics for a button whose icon and position both say "get rid of this", rather than the
 *   surprising alternative where closing the popup silently leaves audio playing forever with no
 *   visible player anywhere.
 * - **Expand** (`⛶`): leaves playback running -- it's the same session
 *   `com.nourtube.app.player.PlaybackService` already keeps alive independent of any UI, per that
 *   service's own class doc -- and relaunches [MainActivity] with [EXTRA_EXPAND_VIDEO_ID] set, which
 *   navigates straight to that video's player route (see `MainActivity.pendingExpandVideoId`).
 *
 * **Music player mode (final-review Important finding 2):** [showPopup] always re-enables the
 * video track ([PlayerConnection.setVideoTrackDisabled]`(false)`) before attaching the
 * [PlayerView]. Without this, opening the popup while Task 9's Music player mode is active would
 * attach a [PlayerView] to a session with the video track deliberately disabled -- rendering a
 * blank/black overlay with no explanation, unlike the main Player screen, which swaps in
 * `MusicPlayerCard` (artwork + title) for exactly this state. This service has no such
 * artwork-card fallback to draw instead, so the simplest robust fix -- and the documented,
 * deliberate choice here -- is: **entering popup always exits Music player mode.** Audio keeps
 * playing throughout either way; only the video-track setting changes.
 *
 * Robustness:
 * - Double-start guard: [isShowingOrStarting] is set synchronously in [onStartCommand], *before*
 *   the suspending `connect()`/`showPopup()` work runs -- closing a race a synchronous-only guard
 *   (like `ScreenRecordService.beginRecording`'s) wouldn't need to worry about, since here a second
 *   `START` could otherwise land while the first is still mid-connect and never yet "showing".
 * - Permission re-checked on every start (`Settings.canDrawOverlays` can flip from Settings while
 *   this process is alive) via [shouldShowPopup] -- stops cleanly with no lingering notification if
 *   it's missing, rather than crashing on [WindowManager.addView].
 * - [WindowManager.addView] failures (e.g. permission revoked in the split second between the check
 *   above and the actual call) are caught and torn down the same way.
 * - [onDestroy] always removes the overlay view if one was added, so the system killing this
 *   service (or the user swiping away its foreground notification) never leaves a dangling,
 *   unremovable overlay window.
 * - [observeConnectionLoss] watches the shared [PlayerConnection]'s [PlayerConnection.isConnected]
 *   while the popup is showing, and tears down the same way Close does if the underlying
 *   [PlaybackService] session dies out from under it (see that function's doc for the concrete
 *   repro) -- otherwise the popup's [PlayerView] would keep referencing a dead `MediaController`
 *   and freeze silently on its last frame instead of closing.
 */
@AndroidEntryPoint
class PopupPlayerService : Service() {

    /** See [IptvPlaybackService.attachBaseContext]: a Service must re-apply the app language itself. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.nourtube.app.core.ui.locale.AppLocaleWrapper.wrap(base))
    }

    @Inject
    lateinit var playerConnection: PlayerConnection

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var windowManager: WindowManager? = null
    private var popupView: View? = null
    private var isShowingOrStarting = false
    private var expandVideoId: String? = null

    /**
     * Watches [PlayerConnection.isConnected] while the popup is showing -- see
     * [observeConnectionLoss]'s doc for why this exists. Cancelled in [removeOverlay] alongside
     * everything else the popup owns, so it can't outlive the window it was watching for.
     */
    private var connectionJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must be called within Android's foreground-service start window regardless of whether
        // the popup ends up actually showing -- same unconditional-first-call discipline
        // ScreenRecordService.beginRecording documents for its own startForegroundNotification.
        startForegroundNotification()

        if (!shouldShowPopup(hasOverlayPermission = Settings.canDrawOverlays(this), alreadyShowing = isShowingOrStarting)) {
            if (!isShowingOrStarting) {
                // Never got as far as showing anything (permission missing) -- nothing to tear
                // down, just stop.
                stopSelf()
            }
            // Otherwise: a popup is already showing or mid-start -- double-start guard, ignore this
            // second START and leave the existing one untouched.
            return START_NOT_STICKY
        }

        expandVideoId = intent?.getStringExtra(EXTRA_POPUP_VIDEO_ID)
        isShowingOrStarting = true
        serviceScope.launch {
            runCatching { playerConnection.connect() }
            showPopup()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        removeOverlay()
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Round 25 (owner request): swiping NourTube away from the Android recent-apps/overview screen
     * fully stops the shared playback session (so no audio keeps running) and tears the popup down.
     * [stopSelf] -> [onDestroy] removes the overlay window and this service's notification.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching { playerConnection.stop() }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun startForegroundNotification() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(NOTIFICATION_CHANNEL_ID, "Popup player", NotificationManager.IMPORTANCE_LOW),
        )
        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_playing_in_popup))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    // PlayerView and AspectRatioFrameLayout are Media3's view layer, which the library marks
    // @UnstableApi — its own annotation for "this API may change between minor versions", not a
    // warning that it's unsafe. The popup player has used it since Round 5; declaring the opt-in
    // here says that's deliberate, and clears the three lint errors it otherwise raises.
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun showPopup() {
        val player = playerConnection.player
        if (player == null || !Settings.canDrawOverlays(this)) {
            stopCleanly()
            return
        }

        // Final-review fix (Important finding 2): re-enable the video track before attaching the
        // PlayerView -- see the class doc's "Music player mode" paragraph for why. Without this,
        // if Music player mode (Task 9's setVideoTrackDisabled) was left on from the main Player
        // screen, this PlayerView would attach to a session with no video track selected and
        // render a blank/black surface with no explanation (audio would still be audible, but
        // there'd be nothing on screen to say why).
        playerConnection.setVideoTrackDisabled(false)

        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val density = resources.displayMetrics.density
        val widthPx = (POPUP_WIDTH_DP * density).toInt()
        val heightPx = popupHeightPx(widthPx)

        val playerView = PlayerView(this).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            this.player = player
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT).apply {
                gravity = Gravity.TOP or Gravity.END
            }
            addView(overlayButton("⛶") { onExpandClicked() })
            addView(overlayButton("✕") { onCloseClicked() })
        }
        val root = FrameLayout(this).apply {
            addView(playerView)
            addView(buttonRow)
        }

        val screenSize = currentScreenSize(wm)
        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenSize.x - widthPx).coerceAtLeast(0)
            y = screenSize.y / 4
        }

        root.setOnTouchListener(dragTouchListener(wm, root, params) { currentScreenSize(wm) })

        try {
            wm.addView(root, params)
            popupView = root
            observeConnectionLoss()
        } catch (e: Exception) {
            stopCleanly()
        }
    }

    /**
     * Reacts to the shared [PlayerConnection]'s underlying [PlaybackService] session dying while
     * the popup is showing -- see [shouldTearDownOnSessionDisconnect]'s doc for the concrete repro
     * (pause via the media notification, then swipe the app off Recents). Without this, the
     * popup's already-attached `PlayerView` would keep referencing the old, now-dead
     * `MediaController` and freeze silently on its last frame instead of closing itself the same
     * clean way the Close button does.
     *
     * Started only once [showPopup] has actually added the overlay view (so the connection is
     * already known-connected -- [showPopup] bails out via [stopCleanly] before this point if
     * [PlayerConnection.player] is `null`), and cancelled in [removeOverlay] so it can't fire a
     * second, redundant [stopCleanly] after the popup is already torn down another way (Close,
     * Expand, or `onDestroy`).
     */
    private fun observeConnectionLoss() {
        connectionJob = serviceScope.launch {
            playerConnection.isConnected.collect { connected ->
                if (shouldTearDownOnSessionDisconnect(isConnected = connected)) {
                    stopCleanly()
                }
            }
        }
    }

    /**
     * Builds the drag `OnTouchListener`: framework glue only (reads/writes [MotionEvent]/
     * [WindowManager.LayoutParams]), delegating the actual new-position math to the pure,
     * unit-tested [draggedPopupPosition] in `PopupGeometry.kt`. [screenSize] is re-queried per drag
     * start (via the passed lambda) rather than captured once, so a rotation mid-drag doesn't clamp
     * against stale bounds.
     */
    private fun dragTouchListener(
        wm: WindowManager,
        root: View,
        params: WindowManager.LayoutParams,
        screenSize: () -> Point,
    ): View.OnTouchListener {
        var downRawX = 0f
        var downRawY = 0f
        var initialX = params.x
        var initialY = params.y
        return View.OnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    initialX = params.x
                    initialY = params.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val size = screenSize()
                    val (newX, newY) = draggedPopupPosition(
                        initialWindowX = initialX,
                        initialWindowY = initialY,
                        downRawX = downRawX,
                        downRawY = downRawY,
                        currentRawX = event.rawX,
                        currentRawY = event.rawY,
                        popupWidth = params.width,
                        popupHeight = params.height,
                        screenWidth = size.x,
                        screenHeight = size.y,
                    )
                    params.x = newX
                    params.y = newY
                    runCatching { wm.updateViewLayout(root, params) }
                    true
                }
                else -> false
            }
        }
    }

    private fun overlayButton(glyph: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = glyph
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.argb(160, 0, 0, 0))
            setPadding(dpToPx(8), dpToPx(4), dpToPx(8), dpToPx(4))
            setOnClickListener { onClick() }
        }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun currentScreenSize(wm: WindowManager): Point {
        val point = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getSize(point)
        return point
    }

    private fun onCloseClicked() {
        playerConnection.pause()
        stopCleanly()
    }

    private fun onExpandClicked() {
        val expandIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            // Blank ids are dropped (they land as the literal "player/" route — the 2026-12-10
            // cold-start crash); the tap then just opens the app.
            expandVideoId?.takeIf { it.isNotBlank() }?.let { putExtra(EXTRA_EXPAND_VIDEO_ID, it) }
        }
        startActivity(expandIntent)
        // Playback deliberately keeps running -- see the class doc's "Expand" bullet.
        stopCleanly()
    }

    private fun stopCleanly() {
        removeOverlay()
        stopSelf()
    }

    private fun removeOverlay() {
        connectionJob?.cancel()
        connectionJob = null
        popupView?.let { view -> runCatching { windowManager?.removeView(view) } }
        popupView = null
        windowManager = null
        isShowingOrStarting = false
    }
}

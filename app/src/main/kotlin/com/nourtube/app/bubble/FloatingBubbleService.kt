package com.nourtube.app.bubble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import com.nourtube.app.R
import com.nourtube.app.feature.downloads.ytdlp.LinkDownloadSettings
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlin.math.abs
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The floating download bubble: a small round button drawn over other apps. Copy a video link
 * anywhere, tap the bubble, and the Download-from-a-link screen opens with that link.
 *
 * Tapping opens [BubbleClipboardActivity] rather than reading the clipboard here: since Android 10
 * only the app with input focus may read the clipboard, and an overlay never has focus.
 *
 * Drag to move (it snaps to the nearest side). Turned off from its notification or from the
 * Download settings. Uses the same "display over other apps" permission as the popup player.
 */
@AndroidEntryPoint
class FloatingBubbleService : Service() {

    @Inject lateinit var settings: LinkDownloadSettings

    private var windowManager: WindowManager? = null
    private var bubble: ImageView? = null
    private val scope = kotlinx.coroutines.MainScope()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            settings.setBubbleEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            settings.setBubbleEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        if (bubble == null) showBubble()
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        bubble?.let { runCatching { windowManager?.removeView(it) } }
        bubble = null
        super.onDestroy()
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.bubble_channel), NotificationManager.IMPORTANCE_MIN),
        )
        val stop = PendingIntent.getService(
            this, 0, Intent(this, FloatingBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_text))
            .setOngoing(true)
            .addAction(0, getString(R.string.bubble_turn_off), stop)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm
        val sizePx = (BUBBLE_DP * resources.displayMetrics.density).toInt()
        val view = ImageView(this).apply {
            setImageResource(android.R.drawable.stat_sys_download)
            setColorFilter(Color.WHITE)
            val pad = sizePx / 4
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(BUBBLE_RED)
                setStroke((2 * resources.displayMetrics.density).toInt(), Color.WHITE)
            }
            elevation = 8 * resources.displayMetrics.density
            contentDescription = getString(R.string.bubble_content_description)
        }
        val params = WindowManager.LayoutParams(
            sizePx, sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - sizePx
            y = resources.displayMetrics.heightPixels / 3
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY
                    startX = params.x; startY = params.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                    if (dragging) {
                        params.x = (startX + dx).toInt()
                        params.y = (startY + dy).toInt()
                        runCatching { wm.updateViewLayout(view, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        // Snap to the nearer side so it never covers the middle of the screen.
                        val width = resources.displayMetrics.widthPixels
                        params.x = if (params.x + sizePx / 2 < width / 2) 0 else width - sizePx
                        params.y = params.y.coerceIn(0, resources.displayMetrics.heightPixels - sizePx)
                        runCatching { wm.updateViewLayout(view, params) }
                    } else {
                        openClipboardLink(this)
                    }
                    true
                }
                else -> false
            }
        }
        wm.addView(view, params)
        bubble = view
        // Hidden while NourTube itself is on screen: there it only covers the app's own buttons.
        scope.launch {
            appInForeground.collect { inApp -> view.visibility = if (inApp) android.view.View.GONE else android.view.View.VISIBLE }
        }
    }

    companion object {
        /** Set by MainActivity's onStart/onStop. Same process, so a plain flow is enough. */
        val appInForeground = kotlinx.coroutines.flow.MutableStateFlow(false)

        const val ACTION_STOP = "com.nourtube.app.bubble.STOP"
        private const val CHANNEL_ID = "nourtube_download_bubble"
        private const val NOTIFICATION_ID = 7341
        private const val BUBBLE_DP = 56
        private val BUBBLE_RED = Color.parseColor("#F91C23")

        fun openClipboardLink(context: Context) {
            context.startActivity(
                Intent(context, BubbleClipboardActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
    }
}

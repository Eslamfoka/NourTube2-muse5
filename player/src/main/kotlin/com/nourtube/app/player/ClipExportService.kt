package com.nourtube.app.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Runs a clip export in the background with a progress notification, then posts a "done"
 * notification that opens the saved clip. One export at a time; a second request while one runs is
 * ignored (the first notification is still showing).
 */
class ClipExportService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val url = intent?.getStringExtra(EXTRA_URL)
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
        val start = intent?.getLongExtra(EXTRA_START, -1L) ?: -1L
        val end = intent?.getLongExtra(EXTRA_END, -1L) ?: -1L
        if (url == null || start < 0 || end <= start || job?.isActive == true) {
            if (job?.isActive != true) stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel()
        startForegroundCompat(progressNotification(0))
        job = scope.launch {
            val uri = ClipExporter(applicationContext).exportClip(url, title, start, end) { pct ->
                notificationManager().notify(PROGRESS_ID, progressNotification(pct.coerceIn(0, 100)))
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            notificationManager().notify(DONE_ID, doneNotification(uri))
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun notificationManager() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager().createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Clip downloads", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun startForegroundCompat(n: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(PROGRESS_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(PROGRESS_ID, n)
        }
    }

    private fun progressNotification(pct: Int): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("\u062c\u0627\u0631\u064a \u0627\u0644\u062a\u062d\u0645\u064a\u0644 $pct%")
            .setProgress(100, pct, pct == 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun doneNotification(uri: Uri?): Notification {
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        if (uri == null) {
            return b.setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("\u062a\u0639\u0630\u0631 \u062d\u0641\u0638 \u0627\u0644\u0645\u0642\u0637\u0639")
                .build()
        }
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "video/mp4")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        val pi = PendingIntent.getActivity(
            this, 0, view,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return b.setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("\u062a\u0645 \u0627\u0644\u062a\u062d\u0645\u064a\u0644")
            .setContentText("Movies/NourTubeClips")
            .setContentIntent(pi)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "clip_export"
        private const val PROGRESS_ID = 7301
        private const val DONE_ID = 7302
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_START = "start"
        private const val EXTRA_END = "end"

        fun start(context: Context, url: String, title: String, startMs: Long, endMs: Long) {
            val i = Intent(context, ClipExportService::class.java)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_START, startMs).putExtra(EXTRA_END, endMs)
            androidx.core.content.ContextCompat.startForegroundService(context, i)
        }
    }
}

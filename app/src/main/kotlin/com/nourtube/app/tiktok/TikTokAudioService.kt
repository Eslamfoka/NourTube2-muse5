package com.nourtube.app.tiktok

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.nourtube.app.R

/** Start the feed clip as background AUDIO (screen-off / minimized listening). */
const val ACTION_TIKTOK_PLAY_AUDIO = "com.nourtube.app.tiktok.action.PLAY_AUDIO"

/** Stop whatever this service is playing and dismiss it. */
const val ACTION_TIKTOK_PLAYBACK_STOP = "com.nourtube.app.tiktok.action.STOP"

const val ACTION_TIKTOK_PAUSE = "com.nourtube.app.tiktok.action.PAUSE"
const val ACTION_TIKTOK_RESUME = "com.nourtube.app.tiktok.action.RESUME"

const val EXTRA_TIKTOK_STREAM_URL = "streamUrl"
const val EXTRA_TIKTOK_TITLE = "title"
const val EXTRA_TIKTOK_POSITION_MS = "positionMs"

private const val CHANNEL_ID = "tiktok_playback"
private const val NOTIFICATION_ID = 4312

/**
 * Feature 3 (Dec 6 batch): TikTok/Reels feed background AUDIO. The feed preview is a session-less
 * local ExoPlayer that dies with its composition (see TikTokVideoPlayer's doc for why the pager
 * cannot own the shared MediaSession), so leaving the app needs the same answer IPTV already has:
 * a service with its own player and a media notification. Mirrors IptvPlaybackService, but on
 * Media3 — the feed preview is Media3 too, so the handoff keeps one engine on this path.
 *
 * The service loops the clip (REPEAT_MODE_ONE, like the preview). Its notification tap reopens
 * the app; returning to the feed stops the service so audio never doubles, and the preview
 * resumes from its remembered position.
 */
class TikTokAudioService : Service() {

    /** See IptvPlaybackService.attachBaseContext — a Service skips the Application's locale wrap. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.nourtube.app.core.ui.locale.AppLocaleWrapper.wrap(base))
    }

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSessionCompat? = null
    private var title: String = ""

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TIKTOK_PLAY_AUDIO -> {
                val url = intent.getStringExtra(EXTRA_TIKTOK_STREAM_URL).orEmpty()
                if (url.isBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                title = intent.getStringExtra(EXTRA_TIKTOK_TITLE).orEmpty()
                val positionMs = intent.getLongExtra(EXTRA_TIKTOK_POSITION_MS, 0L)
                startPlayback(url, positionMs)
            }
            ACTION_TIKTOK_PAUSE -> {
                player?.pause()
                updateNotification()
            }
            ACTION_TIKTOK_RESUME -> {
                player?.play()
                updateNotification()
            }
            ACTION_TIKTOK_PLAYBACK_STOP, null -> shutdown()
        }
        return START_NOT_STICKY
    }

    private fun startPlayback(url: String, positionMs: Long) {
        val p = player ?: ExoPlayer.Builder(this)
            .setMediaSourceFactory(com.nourtube.app.player.MediaHttpFactory.mediaSourceFactory(this))
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .setUsage(C.USAGE_MEDIA)
                        .build(),
                    /* handleAudioFocus = */ true,
                )
            }.also { player = it }
        mediaSession = mediaSession ?: MediaSessionCompat(this, "TikTokAudio").apply { isActive = true }
        p.setMediaItem(MediaItem.fromUri(url))
        p.prepare()
        if (positionMs > 0L) p.seekTo(positionMs)
        p.play()
        ensureChannel()
        val notification = buildNotification(playing = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.tiktok_bg_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
        }
    }

    private fun actionIntent(action: String): PendingIntent {
        val intent = Intent(this, TikTokAudioService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            action.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildNotification(playing: Boolean): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val session = mediaSession
        session?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .build(),
        )
        session?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_STOP,
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    player?.currentPosition ?: 0L,
                    1f,
                )
                .build(),
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title.ifBlank { getString(R.string.app_name) })
            .setContentText(getString(if (playing) R.string.tiktok_bg_playing else R.string.tiktok_bg_paused))
            .setContentIntent(contentIntent)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setDeleteIntent(actionIntent(ACTION_TIKTOK_PLAYBACK_STOP))
            .addAction(
                NotificationCompat.Action(
                    0,
                    getString(if (playing) R.string.tiktok_bg_pause else R.string.tiktok_bg_resume),
                    actionIntent(if (playing) ACTION_TIKTOK_PAUSE else ACTION_TIKTOK_RESUME),
                ),
            )
            .addAction(
                NotificationCompat.Action(
                    0,
                    getString(R.string.tiktok_bg_stop),
                    actionIntent(ACTION_TIKTOK_PLAYBACK_STOP),
                ),
            )
        session?.let {
            builder.setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(it.sessionToken)
                    .setShowActionsInCompactView(0, 1),
            )
        }
        return builder.build()
    }

    private fun updateNotification() {
        val playing = player?.isPlaying == true
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(playing))
    }

    private fun shutdown() {
        runCatching { mediaSession?.release() }
        mediaSession = null
        runCatching { player?.release() }
        player = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }
}

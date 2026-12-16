package com.nourtube.app.iptv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import com.nourtube.app.R
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer

/** Start playing the given stream as background AUDIO (screen-off / minimized listening). */
const val ACTION_IPTV_PLAY_AUDIO = "com.nourtube.app.iptv.action.PLAY_AUDIO"

/** Stop whatever this service is playing and dismiss it. */
const val ACTION_IPTV_PLAYBACK_STOP = "com.nourtube.app.iptv.action.STOP"

/** Notification transport controls (Round 28): pause/resume the audio and skip ±10s. */
const val ACTION_IPTV_PAUSE = "com.nourtube.app.iptv.action.PAUSE"
const val ACTION_IPTV_RESUME = "com.nourtube.app.iptv.action.RESUME"
const val ACTION_IPTV_SEEK_BACK = "com.nourtube.app.iptv.action.SEEK_BACK"
const val ACTION_IPTV_SEEK_FWD = "com.nourtube.app.iptv.action.SEEK_FWD"

/**
 * v1.9.2: the notification carries NourTube's own control row — repeat · ⏮ · ⏯ · ⏭ · 🔀 — the same
 * five controls as the in-app players. (Android allows no custom layout inside a media notification:
 * it's the standard MediaStyle template only — art, title, seek bar and up to five action buttons —
 * so this is the row, not a copy of the on-screen design.)
 */
const val ACTION_IPTV_PREV = "com.nourtube.app.iptv.action.PREV"
const val ACTION_IPTV_NEXT = "com.nourtube.app.iptv.action.NEXT"
const val ACTION_IPTV_REPEAT = "com.nourtube.app.iptv.action.REPEAT"
const val ACTION_IPTV_SHUFFLE = "com.nourtube.app.iptv.action.SHUFFLE"

const val EXTRA_IPTV_STREAM_URL = "streamUrl"
const val EXTRA_IPTV_TITLE = "title"

/** Round 26: resume position (ms) for VOD (movies/series) background audio; 0 = start/live (no seek). */
const val EXTRA_IPTV_POSITION_MS = "positionMs"

/** The in-app player route to reopen when the notification is tapped (Round 9). */
const val EXTRA_IPTV_REOPEN_ROUTE = "reopenRoute"

/** MainActivity intent extra carrying the IPTV player route to navigate to (background-audio tap). */
const val EXTRA_OPEN_IPTV_ROUTE = "openIptvRoute"

private const val CHANNEL_ID = "iptv_playback"
private const val NOTIFICATION_ID = 4310

/**
 * Round 15: IPTV background-AUDIO playback. The floating/popup window is GONE — the owner asked
 * for its removal after two rounds of on-device aspect problems; leaving the app (Home, screen
 * lock, app switch) now continues live/movies/series as audio instead, MP3-style, with a
 * notification whose tap reopens the in-app player for the same content.
 *
 * Owns its own MediaPlayer on the shared engine, independent of the in-app player composable
 * (whose player dies with its composition — that's why background playback needs a service at
 * all). The in-app IPTV player sends [ACTION_IPTV_PLAYBACK_STOP] when it starts, so the two never
 * play on top of each other.
 */
class IptvPlaybackService : Service() {

    /**
     * A Service gets its own context from the framework, not the Application's wrapped one, so the
     * app language has to be re-applied here or this notification's "Play"/"Pause"/"Close" buttons
     * and its "Playing in background" line stay in the phone's language. See [AppLocaleWrapper].
     */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.nourtube.app.core.ui.locale.AppLocaleWrapper.wrap(base))
    }

    private var libVLC: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null

    /**
     * v1.15.2: this service's own blocking libVLC calls, off the main thread (see [VlcWorkQueue]).
     * Every callback below — onStartCommand, onDestroy, onTaskRemoved — runs on main, and a stop()
     * that joins a demux thread stuck on a dead portal freezes the app from in here just as surely
     * as it did from the player screen.
     */
    private val vlcQueue = VlcWorkQueue.forPlayer("IptvPlaybackService")

    // Kept so the notification's transport buttons can be rebuilt (pause/resume toggle) in place.
    private var currentTitle: String = "IPTV"
    private var currentReopenRoute: String? = null
    private var isPaused: Boolean = false

    // A MediaSession backs the notification's seek bar + elapsed/remaining time (like a music player).
    // The session also lets the lock-screen/notification scrubber seek the stream.
    private var mediaSession: MediaSessionCompat? = null
    private val handler = Handler(Looper.getMainLooper())
    private val positionTicker = object : Runnable {
        override fun run() {
            updatePlaybackState()
            handler.postDelayed(this, 1_000)
        }
    }

    /** Round 15: background audio also yields to other apps' audio and resumes after (transient). */
    private val audioFocus by lazy { VlcAudioFocus(this) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_IPTV_PLAY_AUDIO -> start(intent)
            ACTION_IPTV_PAUSE -> { runCatching { mediaPlayer?.pause() }; isPaused = true; updatePlaybackState(); refreshNotification() }
            ACTION_IPTV_RESUME -> { runCatching { mediaPlayer?.play() }; isPaused = false; updatePlaybackState(); refreshNotification() }
            ACTION_IPTV_SEEK_BACK -> { seekBy(-10_000); updatePlaybackState() }
            ACTION_IPTV_SEEK_FWD -> { seekBy(10_000); updatePlaybackState() }
            ACTION_IPTV_REPEAT -> { QueuePlaybackController.cycleRepeat(); refreshNotification() }
            // No notification button routes here since v1.9.3 (shuffle gave its slot to Close —
            // see buildNotification). Kept wired so putting the button back is a one-line change.
            ACTION_IPTV_SHUFFLE -> { QueuePlaybackController.toggleShuffle(); refreshNotification() }
            ACTION_IPTV_PREV -> skipTo(QueuePlaybackController.previous())
            ACTION_IPTV_NEXT -> skipTo(QueuePlaybackController.next())
            else -> {
                teardown()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    /**
     * Round 25 (owner request): closing NourTube from the Android recent-apps/overview screen must
     * fully stop background playback and remove the notification — so stop the libVLC player and
     * [stopSelf] (which drops the foreground state + dismisses this service's notification).
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        teardown()
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    private fun start(intent: Intent) {
        val url = intent.getStringExtra(EXTRA_IPTV_STREAM_URL)
        val title = intent.getStringExtra(EXTRA_IPTV_TITLE) ?: "IPTV"
        val reopenRoute = intent.getStringExtra(EXTRA_IPTV_REOPEN_ROUTE)
        val positionMs = intent.getLongExtra(EXTRA_IPTV_POSITION_MS, 0L)
        currentTitle = title
        currentReopenRoute = reopenRoute
        isPaused = false
        // This service is only ever started with ContextCompat.startForegroundService, so Android
        // will kill the whole app if startForeground doesn't follow within a few seconds -- the
        // ForegroundServiceDidNotStartInTimeException fixed in :player's PlaybackService in v1.11.4.
        // buildNotification needs the session's token for its MediaStyle, so these two genuinely
        // have to run first; guarding them means a failure in either can't take the notification
        // down with it. (ScreenRecordService and PopupPlayerService already call startForeground
        // first and unconditionally for the same reason.)
        runCatching {
            ensureSession()
            updateMetadata()
        }
        startForegroundNotification(title, reopenRoute)
        if (url.isNullOrBlank()) {
            teardown()
            stopSelf()
            return
        }
        playStream(url, positionMs)
        handler.removeCallbacks(positionTicker)
        handler.postDelayed(positionTicker, 1_000)
    }

    private fun playStream(url: String, resumeMs: Long) {
        teardown()

        // Round 12: shared app-wide engine (SharedLibVlc) — not owned or released by this service.
        val vlc = SharedLibVlc.get(this)
        libVLC = vlc
        val player = MediaPlayer(vlc)
        mediaPlayer = player

        // Round 26: VOD (movies/series) resume — seek to the position handed off from the in-app
        // player, exactly once on the first Playing event (libVLC can only seek a started stream).
        // resumeMs is 0 for live channels, so this no-ops there. Set before the open below is
        // queued, so it is always in place by the time the stream reaches Playing.
        if (resumeMs > 0) {
            var seeked = false
            player.setEventListener { event ->
                if (!seeked && event.type == MediaPlayer.Event.Playing) {
                    seeked = true
                    runCatching { player.time = resumeMs }
                }
            }
        }
        // Queued behind the teardown above: set-media tears the previous stream down before it
        // opens the new one, so on a stalled hand-off this is a blocking call too — and this one
        // runs inside onStartCommand, the very callback whose startForeground Android is timing.
        vlcQueue.post("open") {
            val media = Media(vlc, Uri.parse(playableMrl(url))).apply {
                setHWDecoderEnabled(true, false)
                addOption(":network-caching=1500")
                addOption(":http-user-agent=IPTVSmartersPro")
                // Same drop-is-not-an-ending problem the in-app player has (see IptvEndOfStreamGuard):
                // Xtream VOD is progressive HTTP and libVLC reads a dropped transfer as a clean EOF, so
                // without this a movie handed off to background audio just goes quiet mid-film. There is
                // no overlay out here to explain that, which makes reconnecting matter more, not less.
                addOption(":http-reconnect")
                addOption(":http-continuous")
                // Audio-only: skipping video decoding entirely is a fraction of the battery/CPU.
                addOption(":no-video")
            }
            player.media = media
            media.release()
            player.play()
        }
        audioFocus.acquire(
            onLoss = {
                // Delivered on the main thread: while the queue is working, `isPlaying` would wait
                // on the same libVLC lock the stop/open is holding, and there is nothing to pause.
                if (!vlcQueue.isBusy && player.isPlaying) {
                    runCatching { player.pause() }
                    true
                } else {
                    false
                }
            },
            onResume = { runCatching { player.play() } },
        )
    }

    /**
     * ⏮/⏭ from the notification (v1.9.2). [item] is whatever [QueuePlaybackController] moved to —
     * null means there is no play queue running, in which case "previous" restarts the current
     * stream (the usual music-player behaviour) and "next" has nowhere to go.
     *
     * A queue item is an id + kind, not a URL: building its stream URL needs the stored Xtream
     * credentials and, for series, the episode list — all of which live behind the in-app player.
     * So this hands the item to the app the same way a notification tap already does
     * ([EXTRA_OPEN_IPTV_ROUTE]); the player opens on that item, and stops this service as it starts,
     * exactly like any other in-app play.
     */
    private fun skipTo(item: IptvQueueItem?) {
        if (item == null) {
            runCatching { mediaPlayer?.time = 0 }
            updatePlaybackState()
            return
        }
        val route = com.nourtube.app.iptvPlayerRoute(
            item.kind, item.id, item.ext, item.title, item.seriesId ?: "", item.season ?: "",
        )
        startActivity(
            Intent().apply {
                setClassName(this@IptvPlaybackService, "com.nourtube.app.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_OPEN_IPTV_ROUTE, route)
            },
        )
    }

    /** Skip the audio by [deltaMs] (negative = back). Live streams ignore seeks; VOD honours them. */
    private fun seekBy(deltaMs: Long) {
        mediaPlayer?.let { p ->
            runCatching {
                val len = p.length
                val target = (p.time + deltaMs).coerceAtLeast(0)
                p.time = if (len > 0) target.coerceAtMost(len) else target
            }
        }
    }

    /** Create the MediaSession (once) with a callback so the notification/lock-screen scrubber works. */
    private fun ensureSession(): MediaSessionCompat {
        mediaSession?.let { return it }
        val session = MediaSessionCompat(this, "NourTubeIptv").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { runCatching { mediaPlayer?.play() }; isPaused = false; updatePlaybackState(); refreshNotification() }
                override fun onPause() { runCatching { mediaPlayer?.pause() }; isPaused = true; updatePlaybackState(); refreshNotification() }
                override fun onStop() { teardown(); stopSelf() }
                override fun onSeekTo(pos: Long) { runCatching { mediaPlayer?.time = pos }; updatePlaybackState() }
                // Lock screen / Bluetooth / car head-unit skip buttons land here, not on the
                // notification's PendingIntents — same queue navigation either way.
                override fun onSkipToNext() = skipTo(QueuePlaybackController.next())
                override fun onSkipToPrevious() = skipTo(QueuePlaybackController.previous())
            })
            isActive = true
        }
        mediaSession = session
        return session
    }

    /** Push the current title + duration into the session so the notification shows the track + times. */
    private fun updateMetadata() {
        val len = if (vlcQueue.isBusy) 0L else runCatching { mediaPlayer?.length ?: 0L }.getOrDefault(0L)
        mediaSession?.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, currentTitle)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "NourTube")
                // Duration drives the seek bar + remaining-time; 0/negative (live) = no bar (correct).
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (len > 0) len else 0L)
                .build(),
        )
    }

    /** Update the session's position/state each tick so the notification seek bar + times advance. */
    private fun updatePlaybackState() {
        val player = mediaPlayer ?: return
        // The 1s ticker runs on the main thread. While a stop/open is queued, libVLC's player lock
        // is held by the worker for as long as that call takes, and `time`/`length` wait on it —
        // which is how a blocked main thread got here in the first place. Skip the tick.
        if (vlcQueue.isBusy) return
        val pos = runCatching { player.time }.getOrDefault(0L)
        val len = runCatching { player.length }.getOrDefault(0L)
        if (len > 0) updateMetadata() // refresh duration once it's known
        val state = if (isPaused) PlaybackStateCompat.STATE_PAUSED else PlaybackStateCompat.STATE_PLAYING
        mediaSession?.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_PLAY or
                        PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_STOP or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS,
                )
                .setState(state, pos, if (isPaused) 0f else 1f)
                .build(),
        )
    }

    /** Rebuild the notification in place (e.g. after pause/resume flips the play button). */
    private fun refreshNotification() {
        val notification = buildNotification(currentTitle, currentReopenRoute)
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun action(name: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this, requestCode,
        Intent(this, IptvPlaybackService::class.java).apply { action = name },
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildNotification(title: String, reopenRoute: String?): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(title)
            .setContentText(
                getString(if (isPaused) R.string.iptv_notif_paused else R.string.iptv_notif_playing_background),
            )
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(!isPaused)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            // NourTube's control row, as the five MediaStyle actions Android allows:
            // repeat · ⏮ · ⏯ · ⏭ · ✕. Five is the hard ceiling — a media notification is the
            // system template only — so the owner chose which five (v1.9.3): **shuffle gives up its
            // slot to Close**, since shuffle only does anything while a play queue is running and
            // you would be inside the app to build one, whereas Close always matters. Shuffle is
            // still on the in-app control row. ±10s lives on the seek bar (drag the scrubber),
            // which the MediaSession below provides.
            .addAction(
                when (QueuePlaybackController.repeatMode) {
                    RepeatMode.ONE -> R.drawable.ic_notif_repeat_one
                    else -> R.drawable.ic_notif_repeat
                },
                getString(R.string.action_repeat),
                action(ACTION_IPTV_REPEAT, 6),
            )
            .addAction(
                android.R.drawable.ic_media_previous,
                getString(R.string.action_previous),
                action(ACTION_IPTV_PREV, 7),
            )
            .apply {
                if (isPaused) {
                    addAction(
                        android.R.drawable.ic_media_play,
                        getString(R.string.action_play),
                        action(ACTION_IPTV_RESUME, 3),
                    )
                } else {
                    addAction(
                        android.R.drawable.ic_media_pause,
                        getString(R.string.action_pause),
                        action(ACTION_IPTV_PAUSE, 4),
                    )
                }
            }
            .addAction(
                android.R.drawable.ic_media_next,
                getString(R.string.action_next),
                action(ACTION_IPTV_NEXT, 8),
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.action_close),
                action(ACTION_IPTV_PLAYBACK_STOP, 0),
            )
            // Swiping the notification away stops playback too. Request code 10, not 1 — 1 belongs
            // to the content intent below, and a PendingIntent is keyed on (requestCode, intent).
            .setDeleteIntent(action(ACTION_IPTV_PLAYBACK_STOP, 10))
            // The music-player notification: seek bar + elapsed/remaining time come from the session;
            // the collapsed view shows the middle three (⏮ / play-pause / ⏭).
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession?.sessionToken)
                    .setShowActionsInCompactView(1, 2, 3),
            )
        // Round 9: tapping the notification reopens the in-app IPTV player for this content. Target
        // MainActivity by class name to avoid a circular dependency on :app's Activity type.
        if (reopenRoute != null) {
            val openIntent = Intent().apply {
                setClassName(this@IptvPlaybackService, "com.nourtube.app.MainActivity")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra(EXTRA_OPEN_IPTV_ROUTE, reopenRoute)
            }
            builder.setContentIntent(
                PendingIntent.getActivity(
                    this, 1, openIntent,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        }
        return builder.build()
    }

    private fun startForegroundNotification(title: String, reopenRoute: String?) {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.iptv_notif_channel_playback),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
        val notification = buildNotification(title, reopenRoute)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun teardown() {
        handler.removeCallbacks(positionTicker)
        runCatching { mediaSession?.isActive = false }
        runCatching { mediaSession?.release() }
        mediaSession = null
        mediaPlayer?.let { player ->
            runCatching { player.setEventListener(null) }
            // Queued together so the release can never overtake its own stop.
            vlcQueue.post("teardown") {
                player.stop()
                player.release()
            }
        }
        mediaPlayer = null
        // Shared engine (SharedLibVlc): deliberately NOT released — other players may be using it.
        libVLC = null
        audioFocus.release()
    }
}

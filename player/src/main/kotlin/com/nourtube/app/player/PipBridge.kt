package com.nourtube.app.player

import android.app.Activity
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * System Picture-in-Picture bridge shared by the YouTube player ([PlayerScreen]) and the IPTV
 * player (com.nourtube.app.iptv.IptvPlayerScreen). Lives in :player so both can see it.
 *
 * The currently-visible player screen installs a [Registration] (how to ask it whether it's
 * playing, its video aspect ratio, and how to drive play/pause/next/previous on ITS controller —
 * no parallel playback logic here). MainActivity then:
 *  - auto-enters PiP from onUserLeaveHint when the registered screen says it's playing,
 *  - mirrors PiP mode into [isInPip] so the screens hide their chrome and keep only the video,
 *  - forwards the PiP window's remote-action broadcasts to the registration.
 *
 * The in-app popup player is a different feature and is untouched by this.
 */
object PipBridge {

    /** One player screen's PiP surface. All lambdas run on the main thread. */
    class Registration(
        val isPlaying: () -> Boolean,
        /** Video width/height; clamped to the platform's allowed range. */
        val aspectRatio: () -> Float = { 16f / 9f },
        val togglePlayPause: () -> Unit,
        val playNext: (() -> Unit)? = null,
        val playPrevious: (() -> Unit)? = null,
    )

    /** The screen currently eligible for PiP, or null when no player is on screen. */
    var registration: Registration? = null

    private val _isInPip = MutableStateFlow(false)
    val isInPip: StateFlow<Boolean> = _isInPip.asStateFlow()

    const val ACTION_PIP_CONTROL = "com.nourtube.app.PIP_CONTROL"
    const val EXTRA_CONTROL = "control"
    const val CONTROL_PLAY_PAUSE = "play_pause"
    const val CONTROL_NEXT = "next"
    const val CONTROL_PREVIOUS = "previous"

    private const val REQUEST_PLAY_PAUSE = 1
    private const val REQUEST_NEXT = 2
    private const val REQUEST_PREVIOUS = 3

    /** Mirrors MainActivity's onPictureInPictureModeChanged. */
    fun onPictureInPictureModeChanged(inPip: Boolean) {
        _isInPip.value = inPip
    }

    /**
     * Auto-enter hook for MainActivity.onUserLeaveHint: enters PiP only when a player screen is
     * registered AND says it is playing. When it enters, the activity never reaches ON_STOP, so
     * the IPTV background-audio handoff correctly stays out of the way — the video keeps playing
     * in the PiP window instead.
     */
    fun onUserLeaveHint(activity: Activity) {
        if (registration?.isPlaying() == true) enterPip(activity)
    }

    /** Manual/auto entry. No-op on pre-O devices (PiP needs API 26+). */
    fun enterPip(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching {
            activity.enterPictureInPictureMode(buildParams(activity, playing = registration?.isPlaying() == true))
        }
    }

    /** Re-publishes params (aspect ratio, play/pause action state) while already in PiP. */
    fun updateParams(activity: Activity, playing: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        runCatching { activity.setPictureInPictureParams(buildParams(activity, playing)) }
    }

    private fun buildParams(activity: Activity, playing: Boolean): PictureInPictureParams {
        val aspect = (registration?.aspectRatio?.invoke() ?: (16f / 9f)).coerceIn(0.418f, 2.39f)
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((aspect * 1000).toInt(), 1000))
            .setActions(buildActions(activity, playing))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
        }
        return builder.build()
    }

    private fun buildActions(activity: Activity, playing: Boolean): List<RemoteAction> {
        val actions = mutableListOf<RemoteAction>()
        registration?.playPrevious?.let {
            actions += RemoteAction(
                Icon.createWithResource(activity, android.R.drawable.ic_media_previous),
                "Previous", "Previous", controlIntent(activity, CONTROL_PREVIOUS, REQUEST_PREVIOUS),
            )
        }
        actions += RemoteAction(
            Icon.createWithResource(activity, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
            if (playing) "Pause" else "Play",
            if (playing) "Pause" else "Play",
            controlIntent(activity, CONTROL_PLAY_PAUSE, REQUEST_PLAY_PAUSE),
        )
        registration?.playNext?.let {
            actions += RemoteAction(
                Icon.createWithResource(activity, android.R.drawable.ic_media_next),
                "Next", "Next", controlIntent(activity, CONTROL_NEXT, REQUEST_NEXT),
            )
        }
        return actions
    }

    private fun controlIntent(activity: Activity, control: String, request: Int): PendingIntent =
        PendingIntent.getBroadcast(
            activity,
            request,
            Intent(ACTION_PIP_CONTROL).setPackage(activity.packageName).putExtra(EXTRA_CONTROL, control),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Handles one PiP remote-action broadcast (called from MainActivity's receiver). */
    fun handleControl(control: String?, activity: Activity) {
        val reg = registration ?: return
        when (control) {
            CONTROL_PLAY_PAUSE -> reg.togglePlayPause()
            CONTROL_NEXT -> reg.playNext?.invoke()
            CONTROL_PREVIOUS -> reg.playPrevious?.invoke()
        }
        // Play/pause state just changed: refresh the action icons.
        updateParams(activity, playing = reg.isPlaying())
    }

    /** MainActivity's receiver for the PiP window's remote actions. */
    fun registerControlReceiver(activity: Activity): BroadcastReceiver {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == ACTION_PIP_CONTROL) {
                    handleControl(intent.getStringExtra(EXTRA_CONTROL), activity)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.registerReceiver(receiver, IntentFilter(ACTION_PIP_CONTROL), Context.RECEIVER_NOT_EXPORTED)
        } else {
            activity.registerReceiver(receiver, IntentFilter(ACTION_PIP_CONTROL))
        }
        return receiver
    }
}

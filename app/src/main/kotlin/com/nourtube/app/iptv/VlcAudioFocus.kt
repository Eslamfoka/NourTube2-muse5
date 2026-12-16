package com.nourtube.app.iptv

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/**
 * Round 15 audio focus for the libVLC players (in-app IPTV player, IPTV background-audio service,
 * TikTok feed) — libVLC, unlike Media3, does NOT participate in Android audio focus by itself, so
 * two apps could talk over each other. This wraps the platform [AudioFocusRequest] (minSdk 26):
 *
 * - [acquire] requests media focus and registers callbacks: any LOSS calls [onLoss] (the caller
 *   pauses; return true if something was actually playing so the loss is remembered), a GAIN after
 *   a remembered loss calls the resume callback.
 * - [resumeIfPausedByLoss] is the "user came back to the app" path: a PERMANENT loss never gets a
 *   GAIN callback when the other app finishes (Android only notifies for transient losses), so the
 *   caller invokes this from ON_RESUME to re-request focus and resume.
 */
class VlcAudioFocus(context: Context) {

    private val audioManager: AudioManager? = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null

    /** True while playback is paused because another app took the audio output. */
    @Volatile
    var wasPausedByFocusLoss = false
        private set

    /** Requests media focus (idempotent while held). */
    fun acquire(onLoss: () -> Boolean, onResume: () -> Unit) {
        if (request != null) return
        val manager = audioManager ?: return
        val newRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                    .build(),
            )
            .setOnAudioFocusChangeListener { change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_LOSS,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
                    -> {
                        if (onLoss()) wasPausedByFocusLoss = true
                    }
                    AudioManager.AUDIOFOCUS_GAIN -> {
                        if (wasPausedByFocusLoss) {
                            wasPausedByFocusLoss = false
                            onResume()
                        }
                    }
                }
            }
            .build()
        request = newRequest
        runCatching { manager.requestAudioFocus(newRequest) }
    }

    /** Re-requests focus and runs [onResume] if playback was paused by a focus loss. */
    fun resumeIfPausedByLoss(onResume: () -> Unit) {
        if (!wasPausedByFocusLoss) return
        wasPausedByFocusLoss = false
        val manager = audioManager
        val held = request
        if (manager != null && held != null) runCatching { manager.requestAudioFocus(held) }
        onResume()
    }

    fun release() {
        val manager = audioManager
        request?.let { held -> manager?.let { runCatching { it.abandonAudioFocusRequest(held) } } }
        request = null
        wasPausedByFocusLoss = false
    }
}

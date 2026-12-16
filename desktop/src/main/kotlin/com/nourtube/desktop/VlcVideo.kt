package com.nourtube.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.component.EmbeddedMediaPlayerComponent
import java.io.File

/**
 * Handle onto a live [VlcVideo] player, so a screen can act on what's playing — e.g. take a
 * screenshot. Held by the caller with [rememberVlcController] and handed to [VlcVideo].
 */
class VlcController {
    internal var component: EmbeddedMediaPlayerComponent? = null
    internal var currentMrl: String? = null

    /**
     * The VLC media options the current item was opened with — today, the `:input-slave=` that
     * attaches a separate audio track to an adaptive video stream.
     *
     * Held because [startRecording] and [stopRecording] re-open the stream, and re-opening an
     * adaptive video without its slave would silently drop the sound.
     */
    internal var currentOptions: Array<String> = emptyArray()

    var recording by mutableStateOf(false)
        private set

    /**
     * Bumped every time libVLC reports a playback error.
     *
     * Before this, the desktop had no error handling on the playback stage at all — the same gap
     * the phone had until `onPlayerError` was added in v1.15.0, where the whole stage failed
     * silently. A counter rather than a boolean so a second failure after a recovery is still
     * observable as a change.
     *
     * Written from libVLC's own native callback thread. Compose snapshot state tolerates that; the
     * screen reacts in a `LaunchedEffect` rather than doing work on the VLC thread.
     */
    var errorTick by mutableStateOf(0)
        internal set

    /**
     * Bumped when libVLC reaches the end of an item.
     *
     * This is what autoplay hangs off: the desktop had no play queue at all, so nothing ever asked
     * what should come next. Like [errorTick] it is a counter rather than a flag, so finishing a
     * second video is still observable as a change, and it is written from libVLC's callback thread
     * with the screen reacting in a `LaunchedEffect`.
     *
     * Not fired while repeat-one is on: libVLC loops the item itself in that mode, and advancing
     * the queue would be the opposite of what the button was pressed for.
     */
    var finishedTick by mutableStateOf(0)
        internal set

    /** Save a PNG snapshot of the current frame to [file]. Returns false if nothing is playing. */
    fun snapshot(file: File): Boolean =
        runCatching { component?.mediaPlayer()?.snapshots()?.save(file, 0, 0) == true }.getOrDefault(false)

    /**
     * Start recording the current stream to [file] while it keeps playing. libVLC 3.x has no live
     * record toggle, so this re-opens the stream with a `sout` that duplicates it to the screen and to
     * a `.ts` file — the standard VLC recording trick. Best-effort; returns false if nothing's playing.
     */
    fun startRecording(file: File): Boolean {
        val mrl = currentMrl ?: return false
        val sout = ":sout=#duplicate{dst=display,dst=std{access=file,mux=ts,dst=\"${file.absolutePath}\"}}"
        val options = currentOptions + sout + ":sout-keep"
        val ok = runCatching { component?.mediaPlayer()?.media()?.play(mrl, *options) == true }.getOrDefault(false)
        if (ok) recording = true
        return ok
    }

    /** Stop recording and return to plain playback of the current stream. */
    fun stopRecording() {
        recording = false
        val mrl = currentMrl ?: return
        runCatching { component?.mediaPlayer()?.media()?.play(mrl, *currentOptions) }
    }

    // Playback controls — used by the Movies/Series player bar (seek only makes sense for VOD).
    fun togglePause() = runCatching { component?.mediaPlayer()?.controls()?.pause() }
    fun isPlaying(): Boolean = runCatching { component?.mediaPlayer()?.status()?.isPlaying == true }.getOrDefault(false)
    fun position(): Float = runCatching { component?.mediaPlayer()?.status()?.position() ?: 0f }.getOrDefault(0f)
    fun setPosition(p: Float) { runCatching { component?.mediaPlayer()?.controls()?.setPosition(p.coerceIn(0f, 1f)) } }
    fun timeMs(): Long = runCatching { component?.mediaPlayer()?.status()?.time() ?: 0L }.getOrDefault(0L)
    fun lengthMs(): Long = runCatching { component?.mediaPlayer()?.status()?.length() ?: 0L }.getOrDefault(0L)

    /** Jump [deltaMs] (negative = back). The -10s / +10s buttons. */
    fun skip(deltaMs: Long) { runCatching { component?.mediaPlayer()?.controls()?.skipTime(deltaMs) } }
    fun stop() { runCatching { component?.mediaPlayer()?.controls()?.stop() } }

    /**
     * Repeat-one: when on, the current item restarts instead of ending — the desktop half of the
     * phone's repeat button. libVLC owns the looping, so it survives whatever the UI is doing.
     * Held here as well because vlcj exposes no getter for it.
     */
    var repeatOne: Boolean = false
        private set

    fun toggleRepeatOne() {
        repeatOne = !repeatOne
        runCatching { component?.mediaPlayer()?.controls()?.setRepeat(repeatOne) }
    }

    /** Restart the current item from the beginning — what the phone's prev button does with no queue. */
    fun restart() { runCatching { component?.mediaPlayer()?.controls()?.setPosition(0f) } }
}

@Composable
fun rememberVlcController(): VlcController = remember { VlcController() }

/**
 * A video surface backed by libVLC (via VLCJ) — the same engine the Android app's IPTV player uses,
 * so it handles the same Xtream/HLS/TS streams. The player is a Swing component bridged into Compose
 * with [SwingPanel]; it's released when the composable leaves. Pass a [controller] to take
 * screenshots of what's playing.
 */
@Composable
fun VlcVideo(
    mrl: String,
    modifier: Modifier = Modifier,
    controller: VlcController? = null,
    audioSlaveUrl: String? = null,
    startAtMs: Long = 0L,
) {
    val component = remember { EmbeddedMediaPlayerComponent() }
    DisposableEffect(component) {
        controller?.component = component
        val listener = object : MediaPlayerEventAdapter() {
            override fun error(mediaPlayer: MediaPlayer) {
                controller?.let { it.errorTick = it.errorTick + 1 }
            }

            override fun finished(mediaPlayer: MediaPlayer) {
                controller?.let { if (!it.repeatOne) it.finishedTick = it.finishedTick + 1 }
            }
        }
        component.mediaPlayer().events().addMediaPlayerEventListener(listener)
        onDispose {
            runCatching { component.mediaPlayer().events().removeMediaPlayerEventListener(listener) }
            controller?.component = null
            component.release()
        }
    }
    LaunchedEffect(mrl, audioSlaveUrl) {
        controller?.currentMrl = mrl
        // `:input-slave=` is how libVLC plays a video-only track and a separate audio track as one
        // item — the mechanism that lets the desktop go above YouTube's muxed ceiling. VLC parses
        // the value as a MRL, so the signed googlevideo URL goes through verbatim.
        val slave = if (audioSlaveUrl.isNullOrBlank()) emptyArray() else arrayOf(":input-slave=$audioSlaveUrl")
        // Resuming a quality switch where the last one left off. `:start-time` is applied by VLC as
        // it opens the media, which is reliable in a way that seeking immediately after play() is
        // not — a fresh player ignores a seek until it has started decoding.
        val resume = if (startAtMs > 0L) arrayOf(":start-time=${startAtMs / 1000}") else emptyArray()
        val options = slave + resume
        controller?.currentOptions = options
        if (mrl.isNotBlank()) component.mediaPlayer().media().play(mrl, *options)
    }
    SwingPanel(factory = { component }, modifier = modifier)
}

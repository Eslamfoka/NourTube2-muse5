package com.nourtube.app.cast

import com.nourtube.app.PlayQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/** What is on the TV right now, for the cast bar to render. */
data class CastState(
    val device: CastDevice? = null,
    val title: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    /** Null for a live stream — an IPTV channel has no end. */
    val durationMs: Long? = null,
) {
    val isCasting: Boolean get() = device != null
}

/**
 * The one place that knows a cast is happening: which TV, what is on it, and where it is up to.
 *
 * ## The deliberate boundary
 *
 * **Casting does not replace the app's player.** Starting a cast pauses local playback and hands the
 * already-resolved URL to the renderer; Media3 is never swapped for a "cast player". Deeper
 * integration would mean surgery on the unified player — the component the owner depends on most and
 * the one that has been most fragile — for a feature that works perfectly well beside it. The cost
 * of this choice is that the TV runs its own transport, which is why this class polls.
 *
 * Everything it sends is a URL the app had already resolved for local playback, so YouTube, Live TV
 * and pasted links all cast through one path with no per-source special casing. A **downloaded**
 * file is published first by [LocalMediaServer], since a renderer cannot open a filesystem path.
 *
 * ## Queue mirroring
 *
 * While casting, the poll doubles as the end-of-track signal: when [shouldAdvanceCastQueue] says the
 * TV finished, the next queued item is sent to it. The same [PlayQueue] YouTube and IPTV already
 * use, so a mixed queue needs nothing new.
 */
@Singleton
class CastSession @Inject constructor(
    private val controlPoint: DlnaControlPoint,
    private val playQueue: PlayQueue,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(CastState())
    val state: StateFlow<CastState> = _state.asStateFlow()

    private var pollJob: Job? = null

    /** The file server backing a cast of a downloaded video; closed when the cast ends. */
    private var mediaServer: LocalMediaServer? = null

    /** Guards the queue rule: a renderer reports STOPPED before the first track, too. */
    private var hasStarted = false

    /**
     * Starts [url] on [device].
     *
     * [localFile] is set when the source is a download: it is published over HTTP first, because a
     * TV cannot open a path on the phone. [subtitleFile] rides along the same way.
     */
    fun startCast(
        device: CastDevice,
        url: String,
        title: String,
        localFile: java.io.File? = null,
        subtitleFile: java.io.File? = null,
    ) {
        scope.launch {
            stopServer()
            hasStarted = false

            val (playUrl, subtitleUrl) = if (localFile != null) {
                val server = LocalMediaServer(localFile, castMimeTypeFor(localFile.name), subtitleFile)
                if (!server.start()) {
                    // No usable local address: the phone and the TV are not on one network, and no
                    // amount of retrying at the renderer will fix that.
                    _state.value = CastState()
                    return@launch
                }
                mediaServer = server
                server.videoUrl.orEmpty() to server.subtitleUrl
            } else {
                url to null
            }

            val started = controlPoint.playUrl(device, playUrl, title, subtitleUrl)
            if (!started) {
                stopServer()
                _state.value = CastState()
                return@launch
            }
            _state.value = CastState(device = device, title = title, isPlaying = true)
            startPolling(device)
        }
    }

    fun pause() = withDevice { device ->
        if (controlPoint.pause(device)) _state.value = _state.value.copy(isPlaying = false)
    }

    fun resume() = withDevice { device ->
        if (controlPoint.resume(device)) _state.value = _state.value.copy(isPlaying = true)
    }

    fun seekTo(positionMs: Long) = withDevice { device ->
        if (controlPoint.seekTo(device, positionMs)) _state.value = _state.value.copy(positionMs = positionMs)
    }

    /** Ends the cast: stops the TV, stops polling, and takes the phone off the network. */
    fun stopCast() {
        val device = _state.value.device
        pollJob?.cancel()
        pollJob = null
        scope.launch {
            device?.let { runCatching { controlPoint.stop(it) } }
            stopServer()
            hasStarted = false
            _state.value = CastState()
        }
    }

    private fun withDevice(block: suspend (CastDevice) -> Unit) {
        val device = _state.value.device ?: return
        scope.launch { runCatching { block(device) } }
    }

    /**
     * Mirrors the TV's transport into [state], and advances the queue when a track ends.
     *
     * Polling rather than eventing because UPnP's alternative is GENA — the renderer calling *back*
     * into a subscription server on the phone, which needs another listening socket and survives
     * neither Wi-Fi changes nor Doze reliably. A request every [POLL_INTERVAL_MS] on a device the
     * user is actively watching is the cheaper trade.
     */
    private fun startPolling(device: CastDevice) {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (true) {
                delay(POLL_INTERVAL_MS)
                val position = runCatching { controlPoint.position(device) }.getOrNull()
                val transport = runCatching { controlPoint.transportState(device) }.getOrNull()
                if (position != null) {
                    if (position.positionMs > 0L) hasStarted = true
                    _state.value = _state.value.copy(
                        positionMs = position.positionMs,
                        durationMs = position.durationMs,
                        isPlaying = transport == "PLAYING",
                    )
                }
                if (transport == "PLAYING") hasStarted = true

                val finished = shouldAdvanceCastQueue(
                    transportState = transport,
                    positionMs = position?.positionMs ?: 0L,
                    durationMs = position?.durationMs,
                    hasStarted = hasStarted,
                )
                if (finished) {
                    advanceQueue(device)
                    // The next track resets the end condition; without this the same STOPPED report
                    // would advance repeatedly and race through the whole queue.
                    hasStarted = false
                }
            }
        }
    }

    /** Sends the next queued video to the TV, or ends the cast when the queue is empty. */
    private suspend fun advanceQueue(device: CastDevice) {
        val next = playQueue.items.value.firstOrNull() ?: run {
            stopCast()
            return
        }
        playQueue.remove(next.id)
        val url = nextUrlResolver?.invoke(next.id) ?: return
        stopServer()
        if (controlPoint.playUrl(device, url, next.title)) {
            _state.value = _state.value.copy(title = next.title, positionMs = 0L, isPlaying = true)
        }
    }

    /**
     * How the session turns a queued video id into a playable URL.
     *
     * Injected as a function rather than depending on `StreamResolver` directly, because that lives
     * in `:extractor-impl` and wiring it in here would drag the extraction graph into a class that
     * otherwise only speaks HTTP. Set once from the cast UI, which already has a resolver.
     */
    var nextUrlResolver: (suspend (String) -> String?)? = null

    private fun stopServer() {
        runCatching { mediaServer?.close() }
        mediaServer = null
    }

    private companion object {
        /** Often enough for a progress bar that does not visibly stutter, rare enough to be free. */
        const val POLL_INTERVAL_MS = 2_000L
    }
}

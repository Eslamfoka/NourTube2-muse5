package com.nourtube.app.record

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Surface
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import com.nourtube.app.R
import dagger.hilt.android.AndroidEntryPoint
import java.nio.ByteBuffer
import javax.inject.Inject

/** Intent action requesting that a new screen recording start, given the extras below. */
const val ACTION_START_SCREEN_RECORD = "com.nourtube.app.record.action.START"

/** Intent action requesting that the in-progress screen recording stop. */
const val ACTION_STOP_SCREEN_RECORD = "com.nourtube.app.record.action.STOP"

/** `Int` extra carrying [Activity.RESULT_OK]/the result code from the system's capture-consent dialog. */
const val EXTRA_SCREEN_RECORD_RESULT_CODE = "resultCode"

/** `Intent` extra carrying the consent [Intent] returned by `MediaProjectionManager.createScreenCaptureIntent()`. */
const val EXTRA_SCREEN_RECORD_DATA = "data"

private const val NOTIFICATION_CHANNEL_ID = "screen_record"
private const val NOTIFICATION_ID = 4201
private const val VIRTUAL_DISPLAY_NAME = "NourTubeScreenRecord"
private const val RECORDINGS_SUBDIRECTORY = "NourTube"

private const val VIDEO_MIME = "video/avc"
private const val VIDEO_FRAME_RATE = 30
private const val VIDEO_I_FRAME_INTERVAL = 2

/**
 * Round 20: cap the capture's long edge at ~720p. On device (a 1080×2340 Huawei) capturing at the
 * full native resolution overloaded the H.264 encoder — it dropped frames (recordings looked slow /
 * juddery) and fought the video decoder for the chip (live/movie playback stuttered while
 * recording). ~720p roughly halves the pixels, so the encoder keeps up and playback breathes.
 */
private const val VIDEO_MAX_LONG_EDGE = 1280

/**
 * Even, aspect-preserving capture size whose long edge is ≤ [maxLongEdge] (never upscaling small
 * screens). Even dimensions because H.264 requires them. Pure + unit-tested.
 */
fun cappedCaptureSize(width: Int, height: Int, maxLongEdge: Int = VIDEO_MAX_LONG_EDGE): Pair<Int, Int> {
    if (width <= 0 || height <= 0) return 2 to 2
    val longEdge = maxOf(width, height)
    val scale = if (longEdge > maxLongEdge) maxLongEdge.toFloat() / longEdge else 1f
    fun even(v: Int) = (v.coerceAtLeast(1)).let { if (it % 2 == 0) it else it - 1 }.coerceAtLeast(2)
    return even((width * scale).toInt()) to even((height * scale).toInt())
}

/** Bitrate scaled to the (capped) capture resolution — ~4 Mbps at 720p, clamped to a sane band. */
fun captureBitrateBps(width: Int, height: Int): Int =
    (width.toLong() * height * 6).toInt().coerceIn(2_000_000, 8_000_000)

/**
 * Encoder output size for a recording cropped to [region] (display px): the region scaled by the
 * same factor the full display is scaled by for the capture, rounded to even dimensions (H.264)
 * and clamped into the capture bounds. Pure + unit-testable.
 */
fun regionEncodeSize(
    regionLeft: Int,
    regionTop: Int,
    regionRight: Int,
    regionBottom: Int,
    displayWidth: Int,
    displayHeight: Int,
    captureWidth: Int,
    captureHeight: Int,
): Pair<Int, Int> {
    fun even(v: Int) = v.let { if (it % 2 == 0) it else it - 1 }.coerceAtLeast(2)
    val w = if (displayWidth > 0) even((regionRight - regionLeft) * captureWidth / displayWidth) else captureWidth
    val h = if (displayHeight > 0) even((regionBottom - regionTop) * captureHeight / displayHeight) else captureHeight
    return w.coerceIn(16, captureWidth) to h.coerceIn(16, captureHeight)
}

private const val AUDIO_MIME = "audio/mp4a-latm"
private const val AUDIO_SAMPLE_RATE = 44_100
private const val AUDIO_CHANNEL_COUNT = 2
private const val AUDIO_BITRATE_BPS = 128_000

/** Dequeue/read timeout for the encoder drain loops. */
private const val CODEC_TIMEOUT_US = 10_000L

/**
 * Builds the display filename for a screen recording, mirroring
 * `ScreenshotSaver.screenshotFileName`'s style but with no video title to fold in (a screen
 * recording isn't tied to a single video) -- just a fixed prefix plus the capture timestamp so
 * repeated recordings don't collide.
 *
 * Extracted as a pure function so it's unit-testable without touching MediaStore or any Android
 * runtime API, the same discipline `screenshotFileName`/`downloadFileName`/`clipFileName` follow
 * elsewhere in this codebase.
 */
fun screenRecordingFileName(timestampMillis: Long): String = "NourTube_$timestampMillis.mp4"

/**
 * Records the device screen to an H.264 + AAC MP4 via [MediaProjection] + [MediaCodec] + a shared
 * [MediaMuxer], saving the result into the shared Movies/NourTube directory through [MediaStore] --
 * the video-sibling of `ScreenshotSaver`'s Pictures/NourTube and `ClipExporter`'s Movies/NourTubeClips.
 *
 * B7: the recording now includes the video's **own audio**, captured via [AudioPlaybackCapture]
 * (API 29+) from the app's playback (ExoPlayer / the in-app WebView) rather than being silent. That
 * matters most for live streams and other videos that can't be downloaded as a file, where recording
 * is the only way to keep them. Audio is best-effort: if `RECORD_AUDIO` isn't granted, or the audio
 * encoder/`AudioRecord` can't be set up, the recording silently falls back to **video-only** rather
 * than failing -- so it never regresses the pre-B7 behavior.
 *
 * Round 28 (owner request): when a recording is started from a player page, the capture is cropped
 * to just the playing video instead of mirroring the whole screen with the app's UI in it.
 * MediaProjection has no crop API, so the virtual display mirrors into a [VideoRegionRenderer]
 * (SurfaceTexture + OpenGL) which re-renders only the video region onto the encoder's input
 * surface; the player pages publish the video surface's on-screen bounds through
 * [ScreenRecordController.videoRect], re-read per frame so rotating to fullscreen mid-recording
 * keeps the crop on the video. Outside a player page (no published rect) the capture stays the
 * plain full-screen mirror it always was, and any renderer-setup failure falls back to that same
 * mirror rather than losing the recording.
 *
 * Started via [ACTION_START_SCREEN_RECORD] with the consent [Intent] + result code from
 * `MediaProjectionManager.createScreenCaptureIntent()`'s `ActivityResult`, obtained app-side (this
 * service has no UI/navigation of its own). Stopped via [ACTION_STOP_SCREEN_RECORD], or internally
 * when the system revokes capture consent ([MediaProjection.Callback.onStop]).
 *
 * Requires scoped storage (API 29+) for the [MediaStore] write -- the same floor `ScreenshotSaver` /
 * `ClipExporter` / `DownloadWorker` already enforce; devices below it are unsupported here.
 */
@AndroidEntryPoint
class ScreenRecordService : Service() {

    /** See [IptvPlaybackService.attachBaseContext]: a Service must re-apply the app language itself. */
    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(com.nourtube.app.core.ui.locale.AppLocaleWrapper.wrap(base))
    }

    @Inject
    lateinit var controller: ScreenRecordController

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var outputParcelFileDescriptor: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null

    private var muxer: MediaMuxer? = null
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioRecord: AudioRecord? = null

    /** Active [VideoRegionRenderer] when the recording is cropped to the player page's video. */
    private var regionRenderer: VideoRegionRenderer? = null

    private var videoThread: Thread? = null
    private var audioThread: Thread? = null

    /** Guards all [MediaMuxer] state below -- both the video and audio drain threads touch it. */
    private val muxerLock = Any()
    private var muxerStarted = false
    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var expectedTrackCount = 1
    private var addedTrackCount = 0

    /**
     * First-seen presentation timestamp per muxer track (Round 8 on-device fix). The surface-fed
     * video encoder stamps frames with the device's UPTIME clock (nanoTime-based) while the audio
     * track counts samples from zero — muxing them raw produced files whose duration equalled the
     * phone's uptime (the user's gallery showed "240:36:12") and whose video "started" hours after
     * the audio. Subtracting each track's own first timestamp re-bases both tracks to start at 0.
     */
    private val basePtsUsByTrack = HashMap<Int, Long>()

    @Volatile
    private var stopRequested = false

    /** True once a recording is fully set up and its threads are running (the double-start guard). */
    @Volatile
    private var recording = false

    /**
     * Round 32: every heavy step (MediaStore insert, encoder/muxer/projection setup, the renderer's
     * GL-thread handshake, and on stop the thread joins, encoder flush, muxer finalize and
     * MediaStore update) used to run on the MAIN thread -- this service lives in the app process, so
     * the player stuttered for a second or two at both ends of a recording. All of it now runs on
     * this single worker thread (serialized, so a stop can never overtake a start); only
     * startForeground and stopSelf stay on the main thread.
     */
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "screenrec-control") }
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SCREEN_RECORD -> {
                worker.execute {
                    releaseRecording()
                    mainHandler.post { stopSelf() }
                }
            }
            else -> beginRecording(intent)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        // Queued behind any start/stop in flight, then the worker winds down.
        worker.execute { releaseRecording() }
        worker.shutdown()
        super.onDestroy()
    }

    /**
     * [startForeground] must be called within Android's foreground-service start window regardless
     * of whether the extras below turn out to be usable, so it happens first and unconditionally --
     * a `mediaProjection`-typed foreground service must be running *before*
     * [MediaProjectionManager.getMediaProjection] is called at all.
     *
     * Guarded against a second [ACTION_START_SCREEN_RECORD] arriving while a recording is already
     * active, which would otherwise overwrite (and leak) the encoders/projection/muxer and abandon
     * the first [MediaStore] row stuck at `IS_PENDING = 1` forever.
     */
    private fun beginRecording(intent: Intent?) {
        startForegroundNotification()
        // Everything below is heavy: off the main thread (see [worker]).
        worker.execute { beginRecordingOnWorker(intent) }
    }

    private fun beginRecordingOnWorker(intent: Intent?) {
        if (recording) return

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            stopUnstarted()
            return
        }

        val resultCode = intent?.getIntExtra(EXTRA_SCREEN_RECORD_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = intent?.let { IntentCompat.getParcelableExtra(it, EXTRA_SCREEN_RECORD_DATA, Intent::class.java) }
        if (resultCode != Activity.RESULT_OK || data == null) {
            stopUnstarted()
            return
        }

        val started = runCatching { startCapture(resultCode, data) }.isSuccess
        if (!started) {
            releaseRecording()
            stopSelf()
        }
    }

    private fun stopUnstarted() {
        controller.isRecording.value = false
        stopSelf()
    }

    private fun startForegroundNotification() {
        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(NOTIFICATION_CHANNEL_ID, "Screen recording", NotificationManager.IMPORTANCE_LOW),
        )
        val notification: Notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle(getString(R.string.notif_recording_screen))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // microphone type is declared alongside mediaProjection for the AudioPlaybackCapture path
            // (Android 14+ requires it whenever a FGS touches the audio-input path). The MICROPHONE
            // type constant only exists from API 30, so it's OR'd in only there.
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    /**
     * Sets up the muxer, video encoder (+ virtual display), and -- best-effort -- the internal-audio
     * encoder, then starts the drain threads. Any failure in the *required* video path propagates up
     * to [beginRecording]'s `runCatching`, which unwinds via [releaseRecording]. A failure in the
     * *optional* audio path is swallowed so the recording continues video-only.
     */
    private fun startCapture(resultCode: Int, data: Intent) {
        // Reset per-recording state so a reused service instance starts clean.
        stopRequested = false
        muxerStarted = false
        addedTrackCount = 0
        videoTrackIndex = -1
        audioTrackIndex = -1
        basePtsUsByTrack.clear()

        val resolver = contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, screenRecordingFileName(System.currentTimeMillis()))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$RECORDINGS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: error("MediaStore insert failed")
        outputUri = uri

        val pfd = resolver.openFileDescriptor(uri, "rw") ?: run {
            resolver.delete(uri, null, null)
            outputUri = null
            error("Unable to open an output file descriptor for $uri")
        }
        outputParcelFileDescriptor = pfd

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        // Round 20: capture at a capped resolution (the encoder can't sustain full native res on a
        // mid device); the virtual display scales the mirror down and its density scales with it.
        val (captureWidth, captureHeight) = cappedCaptureSize(metrics.widthPixels, metrics.heightPixels)
        val captureDensity = (metrics.densityDpi.toLong() * captureWidth / metrics.widthPixels.coerceAtLeast(1))
            .toInt().coerceAtLeast(1)

        val muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        this.muxer = muxer

        val projectionManager = getSystemService(MediaProjectionManager::class.java)
        val projection = projectionManager.getMediaProjection(resultCode, data)
        projection.registerCallback(
            object : MediaProjection.Callback() {
                override fun onStop() {
                    // runCatching: the worker is already shut down if the service was destroyed first.
                    runCatching {
                        worker.execute {
                            releaseRecording()
                            mainHandler.post { stopSelf() }
                        }
                    }
                }
            },
            Handler(Looper.getMainLooper()),
        )
        mediaProjection = projection

        // Optional audio path first, so expectedTrackCount is known before the muxer can start.
        val audioReady = runCatching { setUpAudio(projection) }.getOrDefault(false)
        expectedTrackCount = if (audioReady) 2 else 1

        // Required video path: a surface-input encoder fed by the projection's virtual display.
        // When a player page has published its video-surface bounds (ScreenRecordController
        // .videoRect) the recording is cropped to just the video: the virtual display mirrors into
        // a VideoRegionRenderer and only the video region reaches the encoder, whose output size
        // is the region's (at the same capture scale). Otherwise -- and on any renderer-setup
        // failure -- the virtual display feeds the encoder directly (full-screen mirror).
        val regionRect = controller.videoRect.value
        val cropping = regionRect != null && regionRect.width() >= 16 && regionRect.height() >= 16
        val (encodeWidth, encodeHeight) = if (cropping && regionRect != null) {
            regionEncodeSize(
                regionRect.left, regionRect.top, regionRect.right, regionRect.bottom,
                metrics.widthPixels, metrics.heightPixels, captureWidth, captureHeight,
            )
        } else {
            captureWidth to captureHeight
        }

        var vEncoder = createStartedVideoEncoder(encodeWidth, encodeHeight)
        var regionSurface: Surface? = null
        if (cropping) {
            regionSurface = runCatching {
                val renderer = VideoRegionRenderer(
                    encoderSurface = inputSurface!!,
                    outputWidth = encodeWidth,
                    outputHeight = encodeHeight,
                    textureWidth = captureWidth,
                    textureHeight = captureHeight,
                    displayWidth = metrics.widthPixels,
                    displayHeight = metrics.heightPixels,
                    cropRectProvider = { controller.videoRect.value },
                )
                val surface = renderer.start()
                regionRenderer = renderer
                surface
            }.getOrNull()
            if (regionSurface == null) {
                // Crop setup failed -- rebuild the encoder at the full mirror size rather than
                // squashing the full-screen mirror into the crop-sized encoder.
                runCatching { vEncoder.stop() }
                runCatching { vEncoder.release() }
                inputSurface?.release()
                regionRenderer = null
                vEncoder = createStartedVideoEncoder(captureWidth, captureHeight)
            }
        }

        virtualDisplay = projection.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            captureWidth,
            captureHeight,
            captureDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            regionSurface ?: inputSurface,
            null,
            null,
        )

        videoThread = Thread({ drainVideo(vEncoder) }, "screenrec-video").apply { start() }
        if (audioReady) {
            audioRecord?.startRecording()
            audioThread = Thread({ pumpAndDrainAudio() }, "screenrec-audio").apply { start() }
        }

        recording = true
        controller.isRecording.value = true
    }

    /**
     * Configures and starts the surface-input H.264 video encoder at [width]x[height], storing its
     * input surface in [inputSurface] and the encoder itself in [videoEncoder].
     */
    private fun createStartedVideoEncoder(width: Int, height: Int): MediaCodec {
        val videoFormat = MediaFormat.createVideoFormat(VIDEO_MIME, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, captureBitrateBps(width, height))
            setInteger(MediaFormat.KEY_FRAME_RATE, VIDEO_FRAME_RATE)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, VIDEO_I_FRAME_INTERVAL)
            // Ask the encoder to run in real-time priority so it keeps pace with live playback
            // (0 = realtime) rather than best-quality-but-slow.
            setInteger(MediaFormat.KEY_PRIORITY, 0)
        }
        val encoder = MediaCodec.createEncoderByType(VIDEO_MIME)
        encoder.configure(videoFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = encoder.createInputSurface()
        encoder.start()
        videoEncoder = encoder
        return encoder
    }

    /**
     * Builds the internal-audio capture chain: an [AudioRecord] fed by an
     * [AudioPlaybackCaptureConfiguration] over the [projection], plus an AAC [MediaCodec] encoder.
     * Returns `false` (and cleans up any partial setup) if `RECORD_AUDIO` isn't granted -- the
     * caller then records video-only.
     */
    @SuppressLint("MissingPermission") // guarded by the checkSelfPermission below
    private fun setUpAudio(projection: MediaProjection): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) return false

        val captureConfig = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        val audioFormat = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(AUDIO_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_IN_STEREO)
            .build()
        val minBuffer = AudioRecord.getMinBufferSize(
            AUDIO_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(AUDIO_SAMPLE_RATE) // ~0.25s floor so reads are comfortably sized
        val record = AudioRecord.Builder()
            .setAudioPlaybackCaptureConfig(captureConfig)
            .setAudioFormat(audioFormat)
            .setBufferSizeInBytes(minBuffer)
            .build()
        audioRecord = record

        val format = MediaFormat.createAudioFormat(AUDIO_MIME, AUDIO_SAMPLE_RATE, AUDIO_CHANNEL_COUNT).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE_BPS)
        }
        val encoder = MediaCodec.createEncoderByType(AUDIO_MIME)
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()
        audioEncoder = encoder
        return true
    }

    /** Adds [format] as a muxer track, starting the muxer once every expected track has been added. */
    private fun addTrackAndMaybeStart(format: MediaFormat): Int = synchronized(muxerLock) {
        val muxer = muxer ?: return -1
        val index = muxer.addTrack(format)
        addedTrackCount += 1
        if (addedTrackCount >= expectedTrackCount && !muxerStarted) {
            muxer.start()
            muxerStarted = true
        }
        index
    }

    /** Drains the surface-fed video encoder to the muxer until end-of-stream. */
    private fun drainVideo(encoder: MediaCodec) {
        val bufferInfo = MediaCodec.BufferInfo()
        try {
            while (true) {
                val outIndex = encoder.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    videoTrackIndex = addTrackAndMaybeStart(encoder.outputFormat)
                    continue
                }
                if (outIndex < 0) continue
                val encoded = encoder.getOutputBuffer(outIndex)
                writeSample(videoTrackIndex, encoded, bufferInfo)
                encoder.releaseOutputBuffer(outIndex, false)
                if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
        } catch (_: IllegalStateException) {
            // Encoder torn down from under us during stop -- nothing more to drain.
        }
    }

    /** Reads PCM from [AudioRecord], feeds it to the AAC encoder, and drains that to the muxer. */
    private fun pumpAndDrainAudio() {
        val encoder = audioEncoder ?: return
        val record = audioRecord ?: return
        val bufferInfo = MediaCodec.BufferInfo()
        var totalFrames = 0L
        val bytesPerFrame = 2 * AUDIO_CHANNEL_COUNT // 16-bit * channels
        try {
            while (!stopRequested) {
                val inIndex = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                if (inIndex >= 0) {
                    val inBuf = encoder.getInputBuffer(inIndex) ?: continue
                    inBuf.clear()
                    val read = record.read(inBuf, inBuf.capacity())
                    val pts = totalFrames * 1_000_000L / AUDIO_SAMPLE_RATE
                    if (read > 0) {
                        totalFrames += read / bytesPerFrame
                        encoder.queueInputBuffer(inIndex, 0, read, pts, 0)
                    } else {
                        encoder.queueInputBuffer(inIndex, 0, 0, pts, 0)
                    }
                }
                drainAudioOutput(encoder, bufferInfo)
            }
            // End of stream: flush the encoder.
            val inIndex = encoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
            if (inIndex >= 0) {
                val pts = totalFrames * 1_000_000L / AUDIO_SAMPLE_RATE
                encoder.queueInputBuffer(inIndex, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            }
            drainAudioOutput(encoder, bufferInfo, untilEndOfStream = true)
        } catch (_: IllegalStateException) {
            // Encoder/record torn down during stop.
        }
    }

    private fun drainAudioOutput(
        encoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        untilEndOfStream: Boolean = false,
    ) {
        while (true) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, CODEC_TIMEOUT_US)
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                audioTrackIndex = addTrackAndMaybeStart(encoder.outputFormat)
                continue
            }
            if (outIndex < 0) {
                // No output currently available; keep waiting only while flushing to EOS.
                if (untilEndOfStream) continue else break
            }
            val encoded = encoder.getOutputBuffer(outIndex)
            writeSample(audioTrackIndex, encoded, bufferInfo)
            encoder.releaseOutputBuffer(outIndex, false)
            if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
    }

    /** Writes one encoded sample to [trackIndex], skipping codec-config buffers and pre-start data. */
    private fun writeSample(trackIndex: Int, encoded: ByteBuffer?, bufferInfo: MediaCodec.BufferInfo) {
        if (encoded == null) return
        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            bufferInfo.size = 0
        }
        if (bufferInfo.size <= 0) return
        synchronized(muxerLock) {
            if (!muxerStarted || trackIndex < 0) return
            // Re-base this track's clock to its first written sample (see basePtsUsByTrack's doc).
            val base = basePtsUsByTrack.getOrPut(trackIndex) { bufferInfo.presentationTimeUs }
            bufferInfo.presentationTimeUs = (bufferInfo.presentationTimeUs - base).coerceAtLeast(0)
            encoded.position(bufferInfo.offset)
            encoded.limit(bufferInfo.offset + bufferInfo.size)
            muxer?.writeSampleData(trackIndex, encoded, bufferInfo)
        }
    }

    /**
     * Tears down every piece of the pipeline and resolves the pending [MediaStore] entry -- marks it
     * complete (`IS_PENDING = 0`) if the muxer actually started (real frames were written), or deletes
     * it otherwise (a recording too short to produce a valid file). Idempotent -- safe to call from
     * [onDestroy] even when nothing is active.
     */
    private fun releaseRecording() {
        if (stopRequested && !recording && muxer == null) {
            // Already fully released.
            controller.isRecording.value = false
            return
        }
        stopRequested = true

        // Stop the crop renderer (if any) before signalling EOS, so no frame is mid-flight into a
        // surface the encoder is about to close.
        runCatching { regionRenderer?.release() }
        regionRenderer = null

        // Signal end-of-stream on the surface encoder so drainVideo can flush and exit.
        runCatching { videoEncoder?.signalEndOfInputStream() }
        runCatching { videoThread?.join(2_000) }
        runCatching { audioThread?.join(2_000) }
        videoThread = null
        audioThread = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { videoEncoder?.stop() }
        runCatching { videoEncoder?.release() }
        videoEncoder = null

        runCatching { audioEncoder?.stop() }
        runCatching { audioEncoder?.release() }
        audioEncoder = null

        inputSurface?.release()
        inputSurface = null

        virtualDisplay?.release()
        virtualDisplay = null

        mediaProjection?.stop()
        mediaProjection = null

        val wroteRealData = muxerStarted
        synchronized(muxerLock) {
            if (muxerStarted) runCatching { muxer?.stop() }
            runCatching { muxer?.release() }
            muxer = null
            muxerStarted = false
            addedTrackCount = 0
            videoTrackIndex = -1
            audioTrackIndex = -1
            basePtsUsByTrack.clear()
        }

        runCatching { outputParcelFileDescriptor?.close() }
        outputParcelFileDescriptor = null

        outputUri?.let { uri ->
            if (wroteRealData) {
                val doneValues = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                runCatching { contentResolver.update(uri, doneValues, null, null) }
            } else {
                runCatching { contentResolver.delete(uri, null, null) }
            }
        }
        outputUri = null

        recording = false
        controller.isRecording.value = false
    }
}

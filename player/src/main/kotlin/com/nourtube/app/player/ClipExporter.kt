package com.nourtube.app.player

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume

private const val CLIPS_SUBDIRECTORY = "NourTubeClips"
private const val CLIP_MIME_TYPE = "video/mp4"

/**
 * Trims a `[startMs, endMs)` segment out of the stream at `streamUrl` using Media3 [Transformer]
 * and saves the result as its own video file into the shared Movies/NourTubeClips directory via
 * [MediaStore].
 *
 * [Transformer] remuxes without re-encoding when the source codec allows it and transcodes
 * otherwise — its default behavior, requiring no special configuration here. Output is first
 * written to a temporary file under [Context.getCacheDir] (Transformer's file-path output API is
 * simpler to drive correctly than attempting to target a `content://` `Uri` directly), then copied
 * into a MediaStore-inserted `Uri` the same way [ScreenshotSaver] and `DownloadWorker`
 * (`:feature-downloads`) already do — the temp file is always deleted afterward, success or
 * failure.
 *
 * Movies/NourTubeClips is a sibling folder to `:feature-downloads`'s Movies/NourTube, and this
 * class intentionally has no dependency on `:feature-downloads` (or vice versa) — the two modules
 * stay unrelated; a later task decides how clips surface in the Downloads screen, if at all.
 *
 * No `WRITE_EXTERNAL_STORAGE` permission is required: inserting through
 * `MediaStore.Video.Media.EXTERNAL_CONTENT_URI` with a `RELATIVE_PATH` is the scoped-storage
 * compliant approach on API 29+ (this app's targetSdk is 34), the same policy `ScreenshotSaver`
 * and `DownloadWorker` already use elsewhere in this codebase. Devices below that floor (this
 * module's minSdk is 26) are treated as unsupported for this feature, rather than adding a legacy
 * `WRITE_EXTERNAL_STORAGE` fallback.
 */
class ClipExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /**
     * Exports `[startMs, endMs)` of [streamUrl] as a new video and returns its `MediaStore` [Uri],
     * or `null` on any failure (unsupported API level, export failure, or MediaStore write
     * failure). The whole operation — Transformer invocation, temp-file handling and the
     * MediaStore write — is wrapped in a single try/catch/finally so no failure path can leak the
     * temporary file or propagate an exception into the caller's `viewModelScope.launch`.
     *
     * [CancellationException] is deliberately re-thrown rather than caught: [runTransform] and the
     * MediaStore write are real suspension points (the former can suspend for the whole export
     * duration), and swallowing cancellation here would break structured concurrency — the caller
     * (e.g. a cancelled `viewModelScope`) needs to see it propagate, not observe an ordinary `null`
     * result.
     */
    suspend fun exportClip(
        streamUrl: String,
        videoTitle: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Int) -> Unit = {},
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null
        }

        val tempFile = File(context.cacheDir, "clip_${System.currentTimeMillis()}.mp4")
        return try {
            val mediaItem = MediaItem.Builder()
                .setUri(streamUrl)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(endMs)
                        .build(),
                )
                .build()

            val exported = runTransform(mediaItem, tempFile.absolutePath, onProgress)
            if (!exported) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    saveTempFileToMediaStore(tempFile, videoTitle, startMs, endMs)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            null
        } finally {
            tempFile.delete()
        }
    }

    /**
     * Bridges [Transformer]'s listener-based completion callback into a suspend function, the
     * same way [FrameCapture.captureFrame] bridges [android.view.PixelCopy]'s callback. Must be
     * called from a thread with a [android.os.Looper] (e.g. `viewModelScope`'s default
     * `Dispatchers.Main.immediate`) since [Transformer] requires one to schedule its callbacks.
     */
    private suspend fun runTransform(mediaItem: MediaItem, outputFilePath: String, onProgress: (Int) -> Unit): Boolean =
        suspendCancellableCoroutine { continuation ->
            val transformer = Transformer.Builder(context)
                // The app's merge-aware media source factory, so a multi-language video — which plays
                // as "ntmerge://" video-only + ORIGINAL audio — exports the same picture and the same
                // original soundtrack the user was watching (and the CDN gets the app's own headers).
                .setAssetLoaderFactory(
                    androidx.media3.transformer.DefaultAssetLoaderFactory(
                        context,
                        androidx.media3.transformer.DefaultDecoderFactory(context),
                        androidx.media3.common.util.Clock.DEFAULT,
                        MediaHttpFactory.mediaSourceFactory(context),
                        androidx.media3.datasource.DataSourceBitmapLoader(context),
                    ),
                )
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (continuation.isActive) continuation.resume(true)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException,
                    ) {
                        if (continuation.isActive) continuation.resume(false)
                    }
                })
                .build()

            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val holder = androidx.media3.transformer.ProgressHolder()
            val poll = object : Runnable {
                override fun run() {
                    if (!continuation.isActive) return
                    val state = runCatching { transformer.getProgress(holder) }.getOrNull()
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress)
                    handler.postDelayed(this, 300L)
                }
            }
            handler.postDelayed(poll, 300L)

            continuation.invokeOnCancellation {
                handler.removeCallbacks(poll)
                runCatching { transformer.cancel() }
            }

            try {
                transformer.start(mediaItem, outputFilePath)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resume(false)
            }
        }

    /**
     * Copies [tempFile]'s bytes into a newly inserted `MediaStore` entry. Wrapped entirely in
     * [runCatching] — matching [ScreenshotSaver.save]'s discipline exactly, including the nested
     * `runCatching` around just the write so a failed write triggers a best-effort delete of the
     * now-orphaned MediaStore row rather than leaving a zero-byte entry behind.
     */
    private fun saveTempFileToMediaStore(tempFile: File, videoTitle: String, startMs: Long, endMs: Long): Uri? =
        runCatching {
            val contentValues = ContentValues().apply {
                put(
                    MediaStore.Video.Media.DISPLAY_NAME,
                    clipFileName(videoTitle, startMs, endMs, System.currentTimeMillis()),
                )
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$CLIPS_SUBDIRECTORY")
                put(MediaStore.Video.Media.MIME_TYPE, CLIP_MIME_TYPE)
            }

            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
                ?: return@runCatching null

            runCatching {
                val output = resolver.openOutputStream(uri) ?: error("Unable to open output stream for $uri")
                output.use { out -> tempFile.inputStream().use { input -> input.copyTo(out) } }
            }.fold(
                onSuccess = { uri },
                onFailure = {
                    resolver.delete(uri, null, null)
                    null
                },
            )
        }.getOrNull()
}

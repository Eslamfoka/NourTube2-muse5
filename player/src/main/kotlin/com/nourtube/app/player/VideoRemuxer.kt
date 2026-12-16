package com.nourtube.app.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.coroutines.resume

/**
 * Repackages an already-downloaded media file into a real `.mp4` **without re-encoding it**.
 *
 * ### Why this exists
 *
 * IPTV VOD is served as HLS, so `IptvDownloadWorker` builds a movie by concatenating MPEG-TS
 * segments byte-for-byte. That produces a valid, playable `.ts` — ExoPlayer (and therefore NourTube
 * itself) reads it perfectly, which is why the problem stayed invisible for so long. **But MPEG-TS
 * is a broadcast format with no index**: no moov atom, no sample table, no seek points. A player
 * that wants to know the duration, or to jump to 40:00, has to walk the byte stream looking for
 * timestamps. On a 1–2 GB movie the phone's own video player therefore takes an age to open the
 * file, stalls on every seek, and often shows the wrong duration or none at all. The owner reported
 * exactly this: downloads that are "very slow" in the phone's player, while the same file is fine
 * inside NourTube.
 *
 * MP4 stores that index once, up front. Building it is the entire fix.
 *
 * ### The picture is never re-encoded
 *
 * TS and MP4 both typically carry H.264 video — the *packaging* differs, not the encoded samples —
 * so the video is copied across untouched. That means no quality loss, and it runs at disk speed (a
 * minute or two for a full movie) instead of the hour-plus a real transcode of a feature film would
 * take on a phone. [Composition.Builder.setTransmuxVideo] makes that a requirement rather than a
 * preference, so there is no path where this quietly starts an all-night re-encode the owner would
 * experience as a frozen download.
 *
 * Audio gets one concession, and only on the second try: MP4's muxer accepts AAC but not the AC-3
 * or MP3 soundtracks much IPTV carries, which would otherwise reject a perfectly copyable movie
 * over its audio track alone. Re-encoding a soundtrack is minutes of cheap work on a small stream,
 * so it is worth doing rather than giving up. If even that fails the caller still has the file that
 * downloaded successfully — nothing is ever lost to this step.
 */
class VideoRemuxer @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /**
     * Rewrites [source] into [destination] as MP4, reporting 0..100 through [onProgress].
     *
     * Returns true only when [destination] is a non-empty file. Every failure — an unsupported
     * codec, a muxer that rejects the stream, no space left — returns false rather than throwing,
     * because the caller's fallback (keep the file that already downloaded successfully) is always
     * better than losing it. [CancellationException] is deliberately re-thrown so a cancelled
     * download really stops.
     */
    suspend fun remuxToMp4(source: File, destination: File, onProgress: suspend (Int) -> Unit = {}): Boolean {
        if (!source.isFile || source.length() == 0L) return false
        // Copying both streams is the ideal outcome, so it is tried first.
        if (attempt(source, destination, transmuxAudio = true, onProgress = onProgress)) return true

        // It can fail for one specific, common reason: MP4's muxer takes AAC but not the AC-3 or
        // MP3 soundtracks a lot of IPTV carries, so a perfectly copyable H.264 video gets rejected
        // over its audio. Re-encoding just the audio rescues those -- it is a few minutes of cheap
        // work on a small stream, and the video samples are still copied untouched, so the picture
        // is bit-for-bit the original either way.
        return attempt(source, destination, transmuxAudio = false, onProgress = onProgress)
    }

    private suspend fun attempt(
        source: File,
        destination: File,
        transmuxAudio: Boolean,
        onProgress: suspend (Int) -> Unit,
    ): Boolean = try {
        val exported = runExport(source, destination.absolutePath, transmuxAudio, onProgress)
        val ok = exported && destination.isFile && destination.length() > 0L
        if (!ok) destination.delete()
        ok
    } catch (e: CancellationException) {
        destination.delete()
        throw e
    } catch (error: Exception) {
        destination.delete()
        false
    }

    /**
     * Bridges [Transformer]'s listener callbacks into a suspend function, exactly as [ClipExporter]
     * does. Runs on [Dispatchers.Main] because [Transformer] requires a [android.os.Looper] to
     * schedule callbacks on — the actual work happens on its own threads — and the caller here is a
     * `CoroutineWorker`, which has no Looper of its own.
     */
    private suspend fun runExport(
        source: File,
        outputPath: String,
        transmuxAudio: Boolean,
        onProgress: suspend (Int) -> Unit,
    ): Boolean =
        coroutineScope {
            // Polling is Transformer's only progress API, and a movie-sized remux runs for minutes,
            // so without this the download bar would sit frozen at the hand-off point and read as
            // hung. Held outside the export coroutine so it can be stopped the moment the export
            // ends -- a child job would otherwise keep the export waiting for its next tick.
            var poller: Job? = null
            try {
                withContext(Dispatchers.Main) {
                    suspendCancellableCoroutine { continuation ->
                        val transformer = Transformer.Builder(context)
                            .addListener(object : Transformer.Listener {
                                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                    poller?.cancel()
                                    if (continuation.isActive) continuation.resume(true)
                                }

                                override fun onError(
                                    composition: Composition,
                                    exportResult: ExportResult,
                                    exportException: ExportException,
                                ) {
                                    poller?.cancel()
                                    if (continuation.isActive) continuation.resume(false)
                                }
                            })
                            .build()

                        val composition = Composition.Builder(
                            EditedMediaItemSequence(
                                listOf(EditedMediaItem.Builder(MediaItem.fromUri(source.toURI().toString())).build()),
                            ),
                        )
                            .setTransmuxAudio(transmuxAudio)
                            .setTransmuxVideo(true)
                            .build()

                        continuation.invokeOnCancellation {
                            poller?.cancel()
                            runCatching { transformer.cancel() }
                        }

                        val progressHolder = ProgressHolder()
                        poller = launch(Dispatchers.Main) {
                            while (isActive) {
                                delay(PROGRESS_POLL_MILLIS)
                                val state = runCatching { transformer.getProgress(progressHolder) }.getOrNull()
                                if (state == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(progressHolder.progress)
                            }
                        }

                        try {
                            transformer.start(composition, outputPath)
                        } catch (error: Exception) {
                            poller?.cancel()
                            if (continuation.isActive) continuation.resume(false)
                        }
                    }
                }
            } finally {
                poller?.cancel()
            }
        }

    private companion object {
        const val PROGRESS_POLL_MILLIS = 500L
    }
}

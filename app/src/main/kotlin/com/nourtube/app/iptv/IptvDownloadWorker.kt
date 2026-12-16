package com.nourtube.app.iptv

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nourtube.app.player.VideoRemuxer
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL

/** [androidx.work.Data] keys shared between [IptvDownloadManagerImpl] and [IptvDownloadWorker]. */
internal const val KEY_IPTV_DOWNLOAD_URL = "iptvDownloadUrl"
internal const val KEY_IPTV_DOWNLOAD_TITLE = "iptvDownloadTitle"
internal const val KEY_IPTV_COMPLETED_SEGMENTS = "iptvCompletedSegments"
internal const val KEY_IPTV_TOTAL_SEGMENTS = "iptvTotalSegments"
internal const val KEY_IPTV_RANGE_START_MS = "iptvRangeStartMs"
internal const val KEY_IPTV_RANGE_END_MS = "iptvRangeEndMs"

/** True when the URL is a plain direct file (browser download) rather than an HLS stream (Round 9). */
internal const val KEY_IPTV_DIRECT_FILE = "iptvDirectFile"

/**
 * Downloads a movie/series-episode from its HLS stream and saves it as a **playable `.mp4`** into
 * the shared Movies/NourTubeDownloads directory via `MediaStore` (scoped storage, no
 * `WRITE_EXTERNAL_STORAGE` needed -- same policy [com.nourtube.app.feature.downloads.DownloadWorker]
 * follows).
 *
 * VOD here is served as HLS, not a plain file (confirmed on-device: `/movie/.../id.mp4` redirects to
 * an `index.m3u8`) -- see [HlsPlaylist]'s KDoc. MPEG-TS segments are a continuous packet stream
 * designed to be joined by simple byte concatenation, so this: (1) fetches the initial URL,
 * following redirects itself (rather than `instanceFollowRedirects`) so the *final* URL is known --
 * relative segment/variant URIs must resolve against wherever the playlist actually lives, not the
 * original request URL; (2) if that's an HLS *master* playlist, resolves and fetches the first
 * variant *media* playlist; (3) downloads every segment in order into one `.ts` file.
 *
 * ### Why there is then a second stage
 *
 * That concatenated `.ts` plays fine in NourTube, so this looked finished for a long time. It is
 * not: **MPEG-TS carries no index**, so the phone's own video player has to scan the whole file to
 * find the duration or a seek point. On a movie-sized download that means it opens slowly, seeks
 * worse, and often shows no duration -- which is precisely what the owner hit. So the segments are
 * now written to a temporary file and [VideoRemuxer] repackages them into MP4, copying the encoded
 * samples untouched (no quality loss, no transcode). **If anything about that fails the `.ts` is
 * saved as before** -- a download that succeeded must never be lost to a repackaging step.
 */
@HiltWorker
class IptvDownloadWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val remuxer: VideoRemuxer,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val playUrl = inputData.getString(KEY_IPTV_DOWNLOAD_URL) ?: return Result.failure()
        val title = inputData.getString(KEY_IPTV_DOWNLOAD_TITLE) ?: "NourTube Download"

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Result.failure()

        // Local file (the sample catalogue's bundled video): no network exists for it — publish
        // it straight to MediaStore. Without this branch the HLS resolver rejected the scheme-less
        // path ("Failed - Something went wrong" in sample mode).
        if (!playUrl.startsWith("http://") && !playUrl.startsWith("https://")) {
            val localSource = File(playUrl.removePrefix("file://"))
            if (!localSource.exists()) return Result.failure()
            // Direct publish, no remux: the bundled sample is already an MP4, and the remuxer's
            // ffmpeg cannot run everywhere (the x86_64 CI emulator can't link its arm64 binary),
            // so a straight copy keeps the sample download verifiable with no native tools.
            reportProgress(50)
            return if (saveToMediaStore(localSource, title, "mp4", "video/mp4")) {
                Result.success()
            } else {
                if (isStopped) Result.failure() else Result.retry()
            }
        }

        // Round 9 browser download: a plain direct file (mp4/webm from a web page's <video>) isn't
        // an HLS playlist, so it's copied byte-for-byte rather than parsed as segments.
        if (inputData.getBoolean(KEY_IPTV_DIRECT_FILE, false)) return downloadDirectFile(playUrl, title)

        val mediaPlaylist = runCatching { resolveMediaPlaylist(playUrl) }.getOrNull() ?: return Result.failure()
        // Part download (redesign T12): a non-zero range keeps only the segments overlapping
        // [start, end]; an empty selection (range past the stream's end) fails rather than writing
        // a zero-byte file.
        val rangeStartMs = inputData.getLong(KEY_IPTV_RANGE_START_MS, 0L)
        val rangeEndMs = inputData.getLong(KEY_IPTV_RANGE_END_MS, 0L)
        val segments = if (rangeStartMs > 0L || rangeEndMs > 0L) {
            filterHlsSegmentsByRange(
                parseHlsSegmentsWithDurations(mediaPlaylist.body, mediaPlaylist.url),
                rangeStartMs,
                rangeEndMs,
            )
        } else {
            parseHlsMediaPlaylistSegments(mediaPlaylist.body, mediaPlaylist.url)
        }
        if (segments.isEmpty()) return Result.failure()

        val workDir = temporaryDirectory()
        val temporaryTs = File(workDir, "nourtube_dl_${System.currentTimeMillis()}.ts")

        return try {
            withContext(Dispatchers.IO) {
                BufferedOutputStream(temporaryTs.outputStream(), BUFFER_SIZE_BYTES).use { out ->
                    for ((index, segmentUrl) in segments.withIndex()) {
                        if (isStopped) throw IOException("download cancelled")
                        downloadSegmentTo(segmentUrl, out)
                        reportProgress(downloadPercent(index + 1, segments.size))
                    }
                }
            }
            if (temporaryTs.length() == 0L) throw IOException("empty download")
            publish(temporaryTs, title)
        } catch (e: IOException) {
            // A too-short/incomplete file from a failed mid-download isn't worth keeping.
            if (isStopped) Result.failure() else Result.retry()
        } finally {
            temporaryTs.delete()
        }
    }

    /**
     * Repackages [downloaded] into MP4 and inserts the result into MediaStore, falling back to
     * publishing the raw `.ts` when the remux can't run or doesn't succeed.
     *
     * The free-space check is not paranoia: remuxing needs room for a second copy of a file that
     * can be a couple of gigabytes, and discovering that halfway through would waste the minutes
     * already spent and leave nothing behind. Better to skip the improvement and keep the download.
     */
    private suspend fun publish(downloaded: File, title: String): Result {
        val remuxed = File(downloaded.parentFile, downloaded.nameWithoutExtension + ".mp4")
        val haveRoom = usableSpaceFor(downloaded) > downloaded.length() * REMUX_HEADROOM
        val converted = haveRoom && runCatching {
            remuxer.remuxToMp4(downloaded, remuxed) { percent -> reportProgress(remuxPercent(percent)) }
        }.getOrDefault(false)

        // Free the .ts as soon as the mp4 exists. Otherwise a movie briefly needs THREE copies of
        // itself on disk -- the segments, the remux, and the MediaStore write -- and running out on
        // that last step would throw away a download that had already fully succeeded.
        if (converted) downloaded.delete()

        return try {
            val source = if (converted) remuxed else downloaded
            val extension = if (converted) "mp4" else "ts"
            val mimeType = if (converted) "video/mp4" else "video/mp2t"
            if (saveToMediaStore(source, title, extension, mimeType)) Result.success() else Result.retry()
        } finally {
            remuxed.delete()
        }
    }

    /** Copies [source] into a new Movies/NourTubeDownloads entry; true on success. */
    private suspend fun saveToMediaStore(
        source: File,
        title: String,
        extension: String,
        mimeType: String,
    ): Boolean = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, iptvDownloadFileName(title, System.currentTimeMillis(), extension))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$DOWNLOADS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, mimeType)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: return@withContext false
        runCatching {
            val output = resolver.openOutputStream(uri) ?: error("no output stream for $uri")
            BufferedOutputStream(output, BUFFER_SIZE_BYTES).use { out ->
                source.inputStream().use { input -> input.copyTo(out, BUFFER_SIZE_BYTES) }
            }
        }.fold(
            onSuccess = {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                true
            },
            onFailure = {
                resolver.delete(uri, null, null)
                false
            },
        )
    }

    /**
     * Downloads a plain direct video file (Round 9 browser download): streams [url]'s bytes into an
     * .mp4 MediaStore entry in Movies/NourTubeDownloads, following redirects. Progress is
     * byte-based (indeterminate if the server sends no Content-Length).
     *
     * No remux stage: these bytes are already a real container from a web page's `<video>`, so
     * there is nothing to repackage. They are written straight through rather than via a temporary
     * file, which keeps the peak disk cost of this path at one copy.
     */
    private suspend fun downloadDirectFile(url: String, title: String): Result = withContext(Dispatchers.IO) {
        val resolver = applicationContext.contentResolver
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, iptvDownloadFileName(title, System.currentTimeMillis(), "mp4"))
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$DOWNLOADS_SUBDIRECTORY")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)
            ?: return@withContext Result.failure()
        val connection = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: run {
            resolver.delete(uri, null, null)
            return@withContext Result.failure()
        }
        connection.apply {
            connectTimeout = SEGMENT_TIMEOUT_MILLIS
            readTimeout = SEGMENT_TIMEOUT_MILLIS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Android) NourTube")
        }
        try {
            if (connection.responseCode !in 200..299) {
                resolver.delete(uri, null, null)
                return@withContext Result.failure()
            }
            val total = connection.contentLengthLong
            val out = resolver.openOutputStream(uri) ?: run {
                resolver.delete(uri, null, null)
                return@withContext Result.failure()
            }
            BufferedOutputStream(out, BUFFER_SIZE_BYTES).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE_BYTES)
                    var readTotal = 0L
                    while (true) {
                        if (isStopped) throw IOException("download cancelled")
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        readTotal += read
                        if (total > 0) reportProgress((readTotal * 100 / total).toInt())
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            Result.success()
        } catch (e: IOException) {
            resolver.delete(uri, null, null)
            if (isStopped) Result.failure() else Result.retry()
        } finally {
            connection.disconnect()
        }
    }

    /** Resolves [url] to the actual *media* playlist to download segments from, following redirects and one level of master-playlist variant selection. */
    private suspend fun resolveMediaPlaylist(url: String): FetchedPlaylist {
        val fetched = fetchPlaylistFollowingRedirects(url)
        val variantUrl = resolveHlsVariantPlaylistUrl(fetched.body, fetched.url) ?: return fetched
        return fetchPlaylistFollowingRedirects(variantUrl)
    }

    private suspend fun downloadSegmentTo(segmentUrl: String, out: OutputStream) = withContext(Dispatchers.IO) {
        val connection = URL(segmentUrl).openConnection() as HttpURLConnection
        connection.apply {
            connectTimeout = SEGMENT_TIMEOUT_MILLIS
            readTimeout = SEGMENT_TIMEOUT_MILLIS
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "IPTVSmartersPro")
        }
        try {
            if (connection.responseCode !in 200..299) {
                throw IOException("segment fetch failed: HTTP ${connection.responseCode}")
            }
            connection.inputStream.use { input -> input.copyTo(out, BUFFER_SIZE_BYTES) }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Fetches [url]'s body as text, following HTTP redirects manually (not via
     * `instanceFollowRedirects`) so the *final* URL actually serving the playlist is captured --
     * needed to resolve any relative segment/variant URIs inside it.
     */
    private suspend fun fetchPlaylistFollowingRedirects(url: String): FetchedPlaylist = withContext(Dispatchers.IO) {
        var currentUrl = url
        repeat(MAX_REDIRECTS) {
            val connection = URL(currentUrl).openConnection() as HttpURLConnection
            connection.apply {
                connectTimeout = SEGMENT_TIMEOUT_MILLIS
                readTimeout = SEGMENT_TIMEOUT_MILLIS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "IPTVSmartersPro")
            }
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw IOException("redirect with no Location header")
                    currentUrl = URL(URL(currentUrl), location).toString()
                    return@repeat
                }
                if (code !in 200..299) throw IOException("playlist fetch failed: HTTP $code")
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                return@withContext FetchedPlaylist(currentUrl, body)
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("too many redirects fetching playlist")
    }

    /**
     * Where the half-finished download lives. External app storage is preferred over
     * [Context.getCacheDir] because internal storage is the small partition on most phones and
     * these files are movie-sized; both are app-scoped, so neither needs a permission and neither
     * is visible to the user.
     */
    private fun temporaryDirectory(): File =
        (applicationContext.externalCacheDir ?: applicationContext.cacheDir).also { it.mkdirs() }

    private fun usableSpaceFor(file: File): Long =
        runCatching { StatFs(file.parentFile?.absolutePath ?: file.absolutePath).availableBytes }.getOrDefault(0L)

    private suspend fun reportProgress(percent: Int) {
        setProgress(
            workDataOf(
                KEY_IPTV_COMPLETED_SEGMENTS to percent.coerceIn(0, 100),
                KEY_IPTV_TOTAL_SEGMENTS to 100,
            ),
        )
    }

    private data class FetchedPlaylist(val url: String, val body: String)

    private companion object {
        const val SEGMENT_TIMEOUT_MILLIS = 20_000

        /**
         * 8 KB was the old value and it made the copy syscall-bound: every chunk crosses a
         * ContentProvider pipe, so a 1.5 GB movie meant ~200,000 round trips. 256 KB is the same
         * loop with two orders of magnitude fewer crossings.
         */
        const val BUFFER_SIZE_BYTES = 256 * 1024
        const val MAX_REDIRECTS = 5
        const val DOWNLOADS_SUBDIRECTORY = "NourTubeDownloads"

        /** Remuxing writes a second copy; 2.2x leaves the filesystem a little room to breathe. */
        const val REMUX_HEADROOM = 2.2

        /** Fetching segments is the long part, so it owns most of the bar; the remux gets the tail. */
        const val DOWNLOAD_PERCENT_SPAN = 90

        fun downloadPercent(completed: Int, total: Int): Int =
            if (total <= 0) 0 else completed * DOWNLOAD_PERCENT_SPAN / total

        fun remuxPercent(percent: Int): Int =
            DOWNLOAD_PERCENT_SPAN + percent.coerceIn(0, 100) * (100 - DOWNLOAD_PERCENT_SPAN) / 100
    }
}

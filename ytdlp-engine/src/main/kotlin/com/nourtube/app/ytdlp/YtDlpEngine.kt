package com.nourtube.app.ytdlp

import android.content.Context
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlin.concurrent.thread
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Progress of a running download: [percent] 0–100 (or < 0 when unknown), [etaSeconds] or < 0. */
data class YtDlpProgress(val percent: Float, val etaSeconds: Long)

/**
 * NourTube's yt-dlp engine. It works with any public, non-DRM link on the ~1,800 sites yt-dlp supports.
 *
 * Every call runs on [Dispatchers.IO]. The first call unpacks Python + FFmpeg from the APK (a one-off
 * couple of seconds). [ensureReady] is idempotent and safe to call from several jobs at once.
 */
interface YtDlpEngine {
    /** True while yt-dlp updates itself (first use each day, or after a 403). Up to a minute on slow links. */
    val updating: StateFlow<Boolean>

    suspend fun ensureReady()

    /** Reads a link without downloading. Throws [YtDlpException]. */
    suspend fun analyze(url: String, userAgent: String? = null): AnalyzedMedia

    /**
     * Downloads into [workDir] (created if needed) and returns the finished file. [processId] lets
     * [cancel] stop it. Partial `.part` files stay in [workDir], so the same [workDir] resumes later.
     * Throws [YtDlpException].
     */
    suspend fun download(
        request: YtDlpDownloadRequest,
        workDir: File,
        processId: String,
        onProgress: (YtDlpProgress) -> Unit,
    ): File

    /** Stops a running [download]. Returns true when a process was found. */
    fun cancel(processId: String): Boolean

    /** Updates yt-dlp itself (sites change, and the fix is usually a newer yt-dlp). Returns the new version, or null when it was already current. */
    suspend fun update(): String?

    suspend fun version(): String?
}

@Singleton
class YoutubeDlAndroidEngine @Inject constructor(
    @ApplicationContext private val context: Context,
) : YtDlpEngine {

    private val initLock = Mutex()
    private val freshnessLock = Mutex()
    private val _updating = MutableStateFlow(false)
    override val updating: StateFlow<Boolean> = _updating.asStateFlow()
    @Volatile private var ready = false
    private val prefs by lazy { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    /**
     * The yt-dlp bundled in the library is months old by the time it ships, and YouTube answers old
     * versions with HTTP 403 on the actual media download (seen on device: bundled 2025.11.12, 403 on
     * every YouTube download, though analyzing still worked). So before real work the engine updates
     * itself, at most once per [UPDATE_INTERVAL_MS]. A failed update (offline) is ignored, and the
     * current version is used.
     */
    private suspend fun ensureFresh(force: Boolean = false) {
        freshnessLock.withLock {
            val last = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
            if (!force && !updateDue(last, System.currentTimeMillis())) return
            _updating.value = true
            try {
                withContext(Dispatchers.IO) {
                    runCatching { YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE) }
                }
            } finally {
                _updating.value = false
            }
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
        }
    }

    override suspend fun ensureReady() {
        if (ready) return
        initLock.withLock {
            if (ready) return
            withContext(Dispatchers.IO) {
                try {
                    YoutubeDL.getInstance().init(context)
                    FFmpeg.getInstance().init(context)
                } catch (e: Throwable) {
                    throw YtDlpException(YtDlpFailure.ENGINE_NOT_READY, e.message, e)
                }
            }
            ready = true
        }
    }

    override suspend fun analyze(url: String, userAgent: String?): AnalyzedMedia {
        ensureReady()
        ensureFresh()
        return withContext(Dispatchers.IO) {
            val request = YoutubeDLRequest(url).apply {
                addOption("--dump-single-json")
                addOption("--no-playlist")
                addOption("--no-warnings")
                addOption("--socket-timeout", "15")
                userAgent?.let { addOption("--user-agent", it) }
            }
            val output = runCatchingYtDlp { YoutubeDL.getInstance().execute(request).out }
            val infoFile = File(infoDir(), "${url.hashCode().toUInt()}-${System.currentTimeMillis()}.info.json")
            runCatching { infoFile.writeText(output) }
            pruneOldInfoFiles()
            parseAnalyzedMedia(output, url, infoFile.takeIf { it.exists() }?.absolutePath)
        }
    }

    override suspend fun download(
        request: YtDlpDownloadRequest,
        workDir: File,
        processId: String,
        onProgress: (YtDlpProgress) -> Unit,
    ): File {
        ensureReady()
        ensureFresh()
        return try {
            downloadOnce(request, workDir, processId, onProgress)
        } catch (e: YtDlpException) {
            // A 403 or "format not available" usually means the site changed. Force one update now
            // (not waiting for the daily check) and try once more. The .part file resumes.
            if (e.failure != YtDlpFailure.FORBIDDEN && e.failure != YtDlpFailure.FORMAT_UNAVAILABLE) throw e
            ensureFresh(force = true)
            // Re-extract with the new version. The cached info JSON holds the old version's media URLs.
            downloadOnce(request.copy(infoJsonPath = null), workDir, processId, onProgress)
        }
    }

    private suspend fun downloadOnce(
        request: YtDlpDownloadRequest,
        workDir: File,
        processId: String,
        onProgress: (YtDlpProgress) -> Unit,
    ): File {
        return withContext(Dispatchers.IO) {
            workDir.mkdirs()
            val info = request.infoJsonPath?.let(::File)?.takeIf { it.isFile }
            val ytRequest = (if (info != null) YoutubeDLRequest(emptyList()) else YoutubeDLRequest(request.sourceUrl)).apply {
                if (info != null) addOption("--load-info-json", info.absolutePath)
                addOption("-f", request.formatSelector)
                addOption("-o", File(workDir, "$OUTPUT_BASENAME.%(ext)s").absolutePath)
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--continue")
                // One progress update per line, so every update reaches the progress callback.
                addOption("--newline")
                addOption("--socket-timeout", "30")
                addOption("--retries", "10")
                addOption("--fragment-retries", "10")
                addOption("--concurrent-fragments", "8")
                if (request.audioOnly) {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                } else {
                    addOption("--merge-output-format", "mp4")
                }
                request.rateLimitBytesPerSecond?.takeIf { it > 0 }?.let { addOption("-r", it.toString()) }
                request.userAgent?.let { addOption("--user-agent", it) }
            }
            runKillable(processId) {
                runCatchingYtDlp {
                    YoutubeDL.getInstance().execute(ytRequest, processId) { percent, eta, line ->
                        // The library only recognises "… ETA mm:ss" lines. HLS/fragment downloads often
                        // print "ETA Unknown", so read the percent from the line ourselves (seen on
                        // device: an IPTV movie at 280 MB still showed 0%).
                        val p = if (percent >= 0f) percent else percentFromLine(line) ?: -1f
                        onProgress(YtDlpProgress(p, eta))
                    }
                }
            }
            finishedFile(workDir)
                ?: throw YtDlpException(YtDlpFailure.UNKNOWN, "yt-dlp finished but no output file was found")
        }
    }

    /**
     * Runs a blocking yt-dlp call on its own thread and kills the process if this coroutine is
     * cancelled (Pause, Cancel, Wi-Fi lost).
     *
     * `execute` blocks a thread until yt-dlp exits, and cancelling a coroutine does not interrupt
     * a blocking call. Seen on device: after Pause the `.part` file kept growing, and a Resume would
     * have started a second yt-dlp writing the same file.
     */
    private suspend fun <T> runKillable(processId: String, block: () -> T): T {
        val result = CompletableDeferred<T>()
        thread(name = "yt-dlp-$processId", isDaemon = true) {
            try {
                result.complete(block())
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
        try {
            return result.await()
        } catch (e: CancellationException) {
            cancel(processId)
            throw e
        }
    }

    override fun cancel(processId: String): Boolean =
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }.getOrDefault(false)

    override suspend fun update(): String? {
        ensureReady()
        return withContext(Dispatchers.IO) {
            val status = runCatchingYtDlp {
                YoutubeDL.getInstance().updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE)
            }
            prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
            if (status == YoutubeDL.UpdateStatus.DONE) YoutubeDL.getInstance().version(context) else null
        }
    }

    override suspend fun version(): String? {
        ensureReady()
        return withContext(Dispatchers.IO) { runCatching { YoutubeDL.getInstance().version(context) }.getOrNull() }
    }

    private fun infoDir(): File = File(context.cacheDir, "ytdlp-info").apply { mkdirs() }

    /** Info JSONs are only useful for the next few hours (stream URLs expire). Keep the directory small. */
    private fun pruneOldInfoFiles() {
        val cutoff = System.currentTimeMillis() - INFO_JSON_MAX_AGE_MS
        infoDir().listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
    }

    private companion object {
        const val PREFS = "nourtube_ytdlp_engine"
        const val KEY_LAST_UPDATE_CHECK = "lastUpdateCheck"
        const val OUTPUT_BASENAME = "media"
        const val INFO_JSON_MAX_AGE_MS = 6 * 60 * 60 * 1000L
    }
}

private val DOWNLOAD_PERCENT = Regex("""^\[download\]\s+(\d{1,3}(?:\.\d+)?)%""")

/** "[download]  20.3% of ~ 1.2GiB at 7MiB/s ETA Unknown (frag 203/1000)" -> 20.3. Other lines -> null. */
internal fun percentFromLine(line: String?): Float? =
    line?.let { DOWNLOAD_PERCENT.find(it.trim())?.groupValues?.get(1)?.toFloatOrNull() }?.takeIf { it in 0f..100f }

/** How often the engine checks for a newer yt-dlp. */
internal const val UPDATE_INTERVAL_MS = 24 * 60 * 60 * 1000L

/** True when the last check is older than [UPDATE_INTERVAL_MS], never happened, or the clock went backwards. */
internal fun updateDue(lastCheckMs: Long, nowMs: Long): Boolean =
    lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= UPDATE_INTERVAL_MS

/** The merged / converted result: the newest `media.*` that is not a partial or an intermediate stream. */
internal fun finishedFile(workDir: File): File? =
    workDir.listFiles()
        ?.filter { it.isFile && isFinishedOutputName(it.name) }
        ?.maxByOrNull { it.lastModified() }

/** `media.mp4` / `media.mp3` yes; `media.mp4.part`, `media.f137.mp4`, `media.temp.mp4`, `*.ytdl` no. */
internal fun isFinishedOutputName(name: String): Boolean {
    if (!name.startsWith("media.")) return false
    val rest = name.removePrefix("media.")
    return rest.isNotEmpty() && '.' !in rest && rest != "part" && rest != "ytdl"
}

/** Wraps a library call so every failure leaves as a classified [YtDlpException]. */
private inline fun <T> runCatchingYtDlp(block: () -> T): T = try {
    block()
} catch (e: YtDlpException) {
    throw e
} catch (e: YoutubeDL.CanceledException) {
    throw e
} catch (e: Exception) {
    val text = e.message
    throw YtDlpException(classifyYtDlpError(text), text, e)
}

@Module
@InstallIn(SingletonComponent::class)
abstract class YtDlpEngineModule {
    @Binds
    @Singleton
    abstract fun bindEngine(impl: YoutubeDlAndroidEngine): YtDlpEngine
}

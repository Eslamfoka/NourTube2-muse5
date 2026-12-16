package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.SubtitleTrack
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.ytdlp.YtDlpEngine
import com.nourtube.app.ytdlp.YtDlpPlaybackInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** How long a yt-dlp fallback answer stays reusable. Stream URLs are signed per exit address. */
private const val FALLBACK_TTL_MS = 600_000L
private const val MAX_FALLBACK_CACHED = 24

/**
 * Hard ceiling on one fallback fetch, however the engine behaves underneath. The engine bounds
 * each yt-dlp run and the client rotation, but first-run unpacking / self-update sit outside
 * those bounds; without this ceiling a stuck fallback left the player on its spinner forever
 * (owner report). On expiry the caller gets a failure it can show, not an endless wait.
 */
private const val FALLBACK_TIMEOUT_MS = 75_000L

/**
 * Whether a primary-extraction failure is worth a yt-dlp fallback attempt.
 *
 * [NetworkFailureKind.VPN_IP_REJECTED] is the case this exists for: YouTube refused the exit
 * address for the primary client, but another client may still be served from that same
 * address. Rate limiting and unreadable answers are the same shape — the video is fine, the
 * way it was asked for was not. Genuinely unavailable content (private, deleted, region
 * blocked) is deliberately absent: asking again through yt-dlp cannot change that verdict and
 * would only make the user wait through several client attempts for the same answer.
 */
internal fun shouldTryYtDlpFallback(kind: NetworkFailureKind): Boolean = when (kind) {
    NetworkFailureKind.VPN_IP_REJECTED,
    NetworkFailureKind.RATE_LIMITED,
    NetworkFailureKind.EXTRACTION_FAILED,
    // Muse 5 fix (owner report: video stuck on the loading spinner): a primary fetch that
    // hangs ends as TIMED_OUT / CONNECTION_LOST, and those kinds were missing here — so the
    // fallback this build exists for never ran on exactly the failure it was meant to cover.
    // A stall is about how the primary client was answered, not about the video, so asking
    // through yt-dlp is just as worthwhile as after an explicit refusal.
    NetworkFailureKind.TIMED_OUT,
    NetworkFailureKind.CONNECTION_LOST,
    -> true
    else -> false
}

/**
 * Shared, de-duplicating front door to the yt-dlp playback fallback.
 *
 * The player (stream options) and the info panel (details) both need the same answer for the
 * same video at the same moment; without sharing, a VPN-refused open would run yt-dlp twice —
 * Python startup plus several client attempts, twice — for one screen. Concurrent callers join
 * one in-flight fetch and a short TTL cache covers repeat opens, exactly like [StreamInfoCache].
 * Failures are never cached. Entries are dropped on network change (see
 * `NetworkChangeInvalidator`) because the URLs inside are signed against the exit address that
 * fetched them.
 */
@Singleton
class YtDlpPlaybackFallback @Inject constructor(
    private val engine: YtDlpEngine,
) {
    private data class Entry(val info: YtDlpPlaybackInfo, val fetchedAtMs: Long)
    private data class Fetched(val result: Result<YtDlpPlaybackInfo>, val fetchedAtMs: Long)

    private val cache = object : LinkedHashMap<String, Entry>(MAX_FALLBACK_CACHED, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean =
            size > MAX_FALLBACK_CACHED
    }
    private val inFlight = mutableMapOf<String, Deferred<Fetched>>()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun info(videoId: String, forceRefresh: Boolean = false): Result<YtDlpPlaybackInfo> {
        while (true) {
            var fresh: YtDlpPlaybackInfo? = null
            var job: Deferred<Fetched>? = null
            mutex.withLock {
                if (forceRefresh) {
                    cache.remove(videoId)
                    inFlight.remove(videoId)
                }
                val entry = cache[videoId]
                if (entry != null && System.currentTimeMillis() - entry.fetchedAtMs < FALLBACK_TTL_MS) {
                    fresh = entry.info
                } else {
                    if (entry != null) cache.remove(videoId)
                    job = inFlight.getOrPut(videoId) {
                        scope.async {
                            val result = runCatching {
                                engine.playbackInfo("https://www.youtube.com/watch?v=$videoId")
                            }
                            Fetched(result, System.currentTimeMillis())
                        }
                    }
                }
            }
            fresh?.let { return Result.success(it) }
            val running = job ?: continue
            val fetched = withTimeoutOrNull(FALLBACK_TIMEOUT_MS) { running.await() }
                ?: return Result.failure(
                    IOException("yt-dlp fallback timed out after ${FALLBACK_TIMEOUT_MS / 1000}s"),
                )
            val stale = fetched.result.isSuccess &&
                System.currentTimeMillis() - fetched.fetchedAtMs >= FALLBACK_TTL_MS
            mutex.withLock {
                if (inFlight[videoId] === running) inFlight.remove(videoId)
                if (!stale) {
                    fetched.result.getOrNull()?.let {
                        cache[videoId] = Entry(it, fetched.fetchedAtMs)
                    }
                }
            }
            // A result nobody waited for (every caller was cancelled) must not be served or
            // re-cached as if it were fresh; loop and fetch again instead.
            if (!stale) return fetched.result
        }
    }

    /** Drop one entry and forget any in-flight fetch, so the next call really goes to the network. */
    suspend fun invalidate(videoId: String) {
        mutex.withLock {
            cache.remove(videoId)
            inFlight.remove(videoId)
        }
    }

    /** Drop everything: the network (and therefore the signed URLs' exit address) changed. */
    suspend fun invalidateAll() {
        mutex.withLock {
            cache.clear()
            inFlight.clear()
        }
    }
}

/** Maps a fallback answer onto the player's options, reusing the ntmerge pairing the player knows. */
internal fun YtDlpPlaybackInfo.toStreamOptions(): StreamOptions {
    val mapped = variants.map { variant ->
        StreamVariant(
            url = variant.audioUrl?.let { mergeUrl(variant.videoUrl, it) } ?: variant.videoUrl,
            qualityLabel = variant.qualityLabel,
            heightPx = variant.heightPx,
        )
    }.toMutableList()
    // Muse 5 (team review): merged video+audio is preferred, but if one track is refused the
    // player stalls with no way down. Keep the single-file (muxed) URL as a last variant so
    // playback recovery can switch to it. Withheld on multi-language videos (muxedUrl null)
    // because that file may carry a dub.
    muxedUrl?.takeIf { url -> mapped.none { it.url == url } }?.let { url ->
        mapped += StreamVariant(url = url, qualityLabel = "Auto (single file)", heightPx = null)
    }
    return StreamOptions(
        variants = mapped,
        subtitles = subtitles.map {
            SubtitleTrack(it.url, it.languageCode, it.languageName, it.mimeType)
        },
        defaultVariantIndex = defaultVariantIndex(mapped),
        title = title,
        channelName = channelName,
    )
}

/** Maps a fallback answer onto the info panel. Related videos are the one thing it cannot supply. */
internal fun YtDlpPlaybackInfo.toVideoDetails(videoId: String): VideoDetails {
    val video = Video(
        id = videoId,
        title = title.ifBlank { videoId },
        channelName = channelName,
        thumbnailUrl = thumbnailUrl.orEmpty(),
        durationSeconds = (durationSeconds ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
        channelId = channelUrl,
        channelAvatarUrl = null,
        viewCount = viewCount,
        uploadedText = null,
        uploadedAtMillis = null,
    )
    return VideoDetails(
        video = video,
        likeCount = likeCount,
        description = description,
        channel = Channel(id = channelUrl.orEmpty(), name = channelName, avatarUrl = ""),
        channelSubscriberCount = null,
        relatedVideos = emptyList(),
    )
}

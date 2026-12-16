package com.nourtube.desktop

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.networkFailureHeadline
import com.nourtube.app.core.common.networkFailureMessage
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.core.model.Video
import com.nourtube.app.extractor.impl.bestAudioStream
import com.nourtube.app.extractor.impl.bestThumbnailUrl
import com.nourtube.app.extractor.impl.uploadedAtMillis
import com.nourtube.app.extractor.impl.videoIdFromYoutubeUrl
import com.nourtube.app.extractor.impl.classifyExtractionFailure
import com.nourtube.app.extractor.impl.toStreamVariants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.util.concurrent.TimeUnit
import okhttp3.Request as OkRequest
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse

/**
 * One selectable way to play a video.
 *
 * [audioUrl] is what separates this from the phone's [StreamVariant]. When it is non-null the
 * picture and the sound are two different files — YouTube's *adaptive* streams — and libVLC is
 * asked to join them with `:input-slave=`. When it is null this is a progressive-**muxed** stream
 * carrying both, which is all the phone can use.
 *
 * That distinction is the entire reason the desktop can play above 720p and the phone cannot:
 * YouTube stopped publishing muxed streams above 720p years ago (and usually offers only 360p),
 * so every higher quality exists exclusively as video-only.
 */
data class DesktopPlayback(
    val videoUrl: String,
    val audioUrl: String?,
    val qualityLabel: String,
    val heightPx: Int?,
) {
    val isAdaptive: Boolean get() = audioUrl != null
}

/** Everything resolved for one video: the qualities on offer, and which to start on. */
data class DesktopStreamOptions(
    val playbacks: List<DesktopPlayback>,
    val defaultIndex: Int,
    val title: String = "",
    val channelName: String = "",
) {
    val default: DesktopPlayback get() = playbacks[defaultIndex]
}

/**
 * YouTube search + stream extraction via NewPipeExtractor — the same library, at the same version,
 * that the Android app uses.
 *
 * ## Failures are reported, not swallowed
 *
 * Every function here used to end `.getOrDefault(emptyList())`, so a VPN-rejected exit address, a
 * socket timeout and a genuinely private video all rendered identically: an empty list and no
 * explanation. They now return [AppResult], and failures are classified by the **shared**
 * `classifyExtractionFailure` — the same code, compiled from the same source, that decides the
 * wording on the phone.
 *
 * An empty **success** still means "YouTube answered, and had nothing" — that is not a failure and
 * must not be reported as one.
 */
object YouTube {
    /**
     * 20-second timeouts, not OkHttp's bare 10-second defaults.
     *
     * The phone shipped with exactly this mismatch until v1.15.0: the extractor had 10 s while
     * Media3 had 20 s, so the two halves of one open disagreed — and the extractor is the half
     * that downloads multi-megabyte player JavaScript to solve `nsig`, which is the slowest thing
     * either half does. Through a slow tunnel the impatient half gave up first and the failure was
     * then misread as a parsing bug.
     */
    private val http = OkHttpClient.Builder()
        .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    private val cache = StreamUrlCache<DesktopStreamOptions>()

    @Volatile
    private var inited = false

    /**
     * Initialises NewPipeExtractor **without a localization**, and that is load-bearing.
     *
     * NewPipeExtractor detects YouTube's bot challenge by matching the English substring `"a bot"`
     * in the `reason` field. That works only because the one-argument `NewPipe.init` leaves
     * `Localization.DEFAULT` at `en`/`GB`. Measured through a tunnel during the phone's v1.15.0
     * round, `hl=ar` returned `"روبوت دردشة"` and a German exit returned `"kein Bot"` — neither
     * matches, so a localized extractor would silently stop recognising the challenge and every
     * VPN rejection would go back to being called a private video.
     *
     * `looksLikeBotChallenge` in the shared classification file is the net for that day; not
     * localizing here is the first line of defence. **Do not add a localization argument.**
     */
    private fun ensureInit() {
        if (inited) return
        synchronized(this) {
            if (!inited) {
                NewPipe.init(OkHttpDownloader(http))
                inited = true
            }
        }
    }

    suspend fun search(query: String): AppResult<List<Video>> = extraction {
        val extractor = ServiceList.YouTube.getSearchExtractor(query)
        extractor.fetchPage()
        extractor.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideo() }
    }

    /** The YouTube home feed (Trending kiosk). */
    suspend fun trending(): AppResult<List<Video>> = extraction {
        val kiosk = ServiceList.YouTube.kioskList.defaultKioskExtractor
        kiosk.fetchPage()
        kiosk.initialPage.items.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideo() }
    }

    /** Recent videos of a channel — one subscription's uploads. */
    suspend fun channelVideos(channelUrl: String): AppResult<List<Video>> = extraction {
        val info = org.schabi.newpipe.extractor.channel.ChannelInfo.getInfo(ServiceList.YouTube, channelUrl)
        val tab = info.tabs.firstOrNull() ?: return@extraction emptyList()
        val tabInfo = org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo.getInfo(ServiceList.YouTube, tab)
        tabInfo.relatedItems.filterIsInstance<StreamInfoItem>().mapNotNull { it.toVideo() }
    }

    /**
     * Every way [videoUrl] can be played, best first.
     *
     * [forceRefresh] skips the cache. It exists for one caller: the player recovering after libVLC
     * reported an error, which on YouTube usually means the CDN refused an already-issued URL after
     * the exit address changed. Re-resolving *from cache* would hand back the identical dead link
     * and the recovery would be a silent no-op.
     */
    suspend fun resolve(videoId: String, forceRefresh: Boolean = false): AppResult<DesktopStreamOptions> {
        // The cache stores successes only, so a failure has to travel out of the loader beside it.
        var failure: AppResult.Failure? = null
        val cached = cache.get(videoId, forceRefresh) {
            when (val fresh = resolveFresh(watchUrl(videoId))) {
                is AppResult.Success -> fresh.value
                is AppResult.Failure -> { failure = fresh; null }
            }
        }
        return cached?.let { AppResult.Success(it) }
            ?: failure
            ?: AppResult.Failure(AppError("Couldn't work out how to play that video."))
    }

    /** The watch URL NewPipeExtractor wants, from the bare id this app stores. */
    private fun watchUrl(videoId: String): String =
        if (videoId.startsWith("http")) videoId else "https://www.youtube.com/watch?v=$videoId"

    /** Throws away every cached resolution. Called when the network changes — see [StreamUrlCache]. */
    suspend fun invalidateAll() = cache.invalidateAll()

    private suspend fun resolveFresh(videoUrl: String): AppResult<DesktopStreamOptions> = extraction {
        val info = StreamInfo.getInfo(ServiceList.YouTube, videoUrl)
        val playbacks = buildPlaybacks(
            adaptiveVideo = toStreamVariants(info.videoOnlyStreams.orEmpty()),
            audioUrl = bestAudioStream(info.audioStreams.orEmpty())?.content,
            muxed = toStreamVariants(info.videoStreams.orEmpty()),
        )
        if (playbacks.isEmpty()) {
            return@extraction null
        }
        DesktopStreamOptions(
            playbacks = playbacks,
            defaultIndex = desktopDefaultIndex(playbacks),
            title = info.name.orEmpty(),
            channelName = info.uploaderName.orEmpty(),
        )
    }.let { result ->
        // `extraction` maps a null body to "nothing usable", which for a resolve is a real failure
        // with the same contract the phone's resolveOptions has: success always carries a variant.
        when (result) {
            is AppResult.Success -> result.value?.let { AppResult.Success(it) }
                ?: AppResult.Failure(AppError("YouTube returned no playable stream for this video."))
            is AppResult.Failure -> result
        }
    }

    /**
     * Runs [block] and turns anything it throws into a classified, readable failure.
     *
     * [DesktopVpnState] is consulted **at the moment of failure**, not cached, because it changes
     * the advice: with a tunnel up "try another server" is a real remedy, and without one, naming
     * a VPN sends the reader hunting for a setting that isn't on.
     */
    private suspend fun <T> extraction(block: suspend () -> T): AppResult<T> = withContext(Dispatchers.IO) {
        try {
            ensureInit()
            AppResult.Success(block())
        } catch (e: Throwable) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            AppResult.Failure(extractionError(e))
        }
    }

    /**
     * A NewPipeExtractor search/feed item as this app's [Video].
     *
     * Mirrors the phone's `NewPipeContentSource.toVideo` deliberately, down to the `null` returns:
     * every getter here is a Java-interop platform type, and assigning a null into a non-null field
     * trips Kotlin's constructor null-check and crashes — for exactly the degraded item (age- or
     * region-restricted) that a real network path produces. An item with no id or no name is
     * dropped instead; a video that cannot even be named is not worth a blank row.
     *
     * `id` is the **bare video id**, not a URL, so a queue or a cached feed written here means the
     * same thing on the phone.
     */
    private fun StreamInfoItem.toVideo(): Video? {
        val videoId = videoIdFromYoutubeUrl(url) ?: return null
        val itemTitle = name ?: return null
        return Video(
            id = videoId,
            title = itemTitle,
            channelName = uploaderName ?: "",
            thumbnailUrl = bestThumbnailUrl(thumbnails),
            // NewPipeExtractor reports -1 for unknown/livestream durations.
            durationSeconds = duration.toInt().coerceAtLeast(0),
            channelId = uploaderUrl,
            channelAvatarUrl = bestThumbnailUrl(uploaderAvatars ?: emptyList()),
            viewCount = viewCount.takeIf { it >= 0 },
            uploadedText = textualUploadDate,
            uploadedAtMillis = uploadedAtMillis(uploadDate),
        )
    }

    private const val TIMEOUT_SECONDS = 20L
}

/** Builds the readable half of a failure from whatever the extractor threw. */
fun extractionError(error: Throwable, service: String = "YouTube"): AppError {
    val kind = classifyExtractionFailure(error)
    return AppError(
        message = desktopWording(networkFailureMessage(kind, DesktopVpnState.isActive(), service)),
        cause = error,
        headline = networkFailureHeadline(kind),
    )
}

/**
 * Merges YouTube's two kinds of stream into one best-first list of playable options.
 *
 * Takes [StreamVariant]s rather than NewPipeExtractor objects on purpose: the mapping from
 * `VideoStream` to `StreamVariant` is already covered by the inherited `StreamSelectionTest`, so
 * this function can be tested for the thing that is actually new here — the merge — without
 * building extractor fixtures.
 *
 * **Muxed wins a tie.** Where a height is available both ways, the muxed stream is kept: it carries
 * its own audio, so it cannot drift out of sync, and at an identical height the adaptive pair buys
 * nothing to pay for that risk with. Adaptive entries therefore appear only at heights muxed cannot
 * reach — which is the point of having them.
 *
 * [audioUrl] null or blank (a video with no separate audio track at all) drops the adaptive half
 * entirely and leaves exactly today's behaviour.
 */
fun buildPlaybacks(
    adaptiveVideo: List<StreamVariant>,
    audioUrl: String?,
    muxed: List<StreamVariant>,
): List<DesktopPlayback> {
    val muxedPlaybacks = muxed.map { DesktopPlayback(it.url, null, it.qualityLabel, it.heightPx) }
    val adaptivePlaybacks = if (audioUrl.isNullOrBlank()) {
        emptyList()
    } else {
        val heightsCoveredByMuxed = muxed.mapNotNull { it.heightPx }.toSet()
        adaptiveVideo
            .filter { it.heightPx != null && it.heightPx !in heightsCoveredByMuxed }
            .map { DesktopPlayback(it.url, audioUrl, it.qualityLabel, it.heightPx) }
    }
    return (muxedPlaybacks + adaptivePlaybacks)
        .sortedByDescending { it.heightPx ?: -1 }
}

/**
 * Which entry playback starts on: the best at or below [preferredMaxHeightPx], else the smallest
 * available.
 *
 * The phone's `defaultVariantIndex` caps at 720 because that is all a muxed stream ever offers.
 * Here the ceiling is lifted to 1080 rather than removed: 1440p and 4K are decoded in software by
 * libVLC on whatever PC this runs on, and starting every video at 4K would trade the owner's
 * "it plays" for "it stutters". Higher entries stay one click away in the quality selector.
 *
 * Returns 0 for an empty list; callers must check for empty first, matching the phone's contract.
 */
fun desktopDefaultIndex(playbacks: List<DesktopPlayback>, preferredMaxHeightPx: Int = 1080): Int {
    if (playbacks.isEmpty()) return 0
    val atOrBelow = playbacks.indexOfFirst { (it.heightPx ?: Int.MAX_VALUE) <= preferredMaxHeightPx }
    return if (atOrBelow >= 0) atOrBelow else playbacks.lastIndex
}

/** NewPipe's HTTP bridge, backed by okhttp. */
private class OkHttpDownloader(private val client: OkHttpClient) : Downloader() {
    override fun execute(request: NpRequest): NpResponse {
        val builder = OkRequest.Builder().url(request.url())
        val data = request.dataToSend()
        if (data != null) builder.method(request.httpMethod(), data.toRequestBody()) else builder.method(request.httpMethod(), null)
        request.headers().forEach { (key, values) -> values.forEach { builder.addHeader(key, it) } }
        client.newCall(builder.build()).execute().use { resp ->
            return NpResponse(
                resp.code,
                resp.message,
                resp.headers.toMultimap(),
                resp.body?.string(),
                resp.request.url.toString(),
            )
        }
    }
}

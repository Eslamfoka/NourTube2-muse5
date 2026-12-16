package com.nourtube.app.extractor.impl

import android.util.Log
import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.extractor.api.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject

/**
 * Shown when YouTube serves this video only as separate video-and-audio (DASH) tracks.
 *
 * Not a rare edge case: a 25-video census across the owner's real content mix (Arabic news, Al Ahly
 * matches, Quran, music) hit it twice, and both were live broadcasts. The old text was
 * `No usable progressive (muxed) video stream for videoId=abc123` — an internal term and an id,
 * which told the owner nothing and, worse, looked identical to a genuine breakage. Combining those
 * tracks is the DASH merging feature that is deliberately out of scope (see the class docs).
 */
/** Ceiling on the primary (NewPipe) fetch before the yt-dlp fallback takes over. */
private const val PRIMARY_FETCH_TIMEOUT_MS = 20_000L

private const val NO_MUXED_STREAM_MESSAGE =
    "YouTube is only offering this one as separate video and audio, which this player can't " +
        "combine yet. Live broadcasts are usually like this."

/**
 * Real [StreamResolver] backed by NewPipeExtractor. Replaces `FakeStreamResolver`.
 *
 * Full-video resolution deliberately uses [StreamInfo.getVideoStreams] (progressive/muxed
 * video+audio-in-one-file streams), **not** `getVideoOnlyStreams()`: this app's player
 * (`:player`'s `PlayerConnection`) and downloader (`:feature-downloads`' `DownloadWorker`) both
 * play/save a single URL with no DASH adaptive-set video+audio merging, so a video-only stream
 * would produce picture with no sound. This caps real playback/download resolution to whatever
 * muxed/progressive formats YouTube still serves -- commonly up to 720p, since YouTube deprecated
 * higher-resolution progressive formats years ago. True 1080p+ is DASH-only and would require
 * separate video+audio stream merging, a materially bigger feature that is explicitly out of
 * scope for this task.
 *
 * [resolveStream] and [resolveOptions] each make their own independent call to
 * [StreamInfo.getInfo] (via the shared [fetchStreamInfo] helper) -- they are never both called for
 * the same player-open in this app (the player screen's initial load now calls only
 * [resolveOptions]; downloads/clips call only [resolveStream]), so this doesn't add a further
 * double-fetch on top of the one already documented on `NewPipeContentSource.fetchVideoDetails`.
 * [resolveStream]'s video (non-audio-only) branch intentionally keeps its own
 * [bestVideoStream]-based selection rather than delegating to [resolveOptions] and picking
 * `variants[defaultVariantIndex]`: [StreamOptions.variants] doesn't carry a MIME type (the player's
 * quality/caption selectors have no use for one), and re-deriving [Stream.mimeType] from a
 * [com.nourtube.app.core.model.StreamVariant] would either lose the real per-stream MIME type or
 * require growing that model type for a field only this one compatibility path would ever read.
 * The two methods still share the actual network call and its exception handling via
 * [fetchStreamInfo], which is the meaningful duplication to avoid.
 *
 * [newPipeInitializer] is never called directly -- it's a constructor dependency purely so Hilt
 * constructs it (and thus runs `NewPipe.init(...)`) before this class does any extraction. See
 * [NewPipeInitializer].
 */
class NewPipeStreamResolver @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
    private val externalVideoRegistry: ExternalVideoRegistry,
    private val streamInfoCache: StreamInfoCache,
    private val vpnState: VpnState,
    private val ytDlpFallback: YtDlpPlaybackFallback,
) : StreamResolver {

    override suspend fun resolveStream(videoId: String, audioOnly: Boolean): AppResult<Stream> {
        // Raw-URL player path: an external-browser video id resolves straight to its grabbed URL,
        // so download/audio work off it exactly like any other stream -- no NewPipe extraction.
        //
        // A MISSING entry no longer falls through to extraction. It used to, and that was the cause
        // of "TikTok/Facebook/Instagram links download but do not play": the registry is in-memory,
        // so after the app was killed this handed NewPipe an id like `ext_9f2a1c...` and reported
        // the resulting YouTube failure. See [externalIdOutcome].
        when (val outcome = externalIdOutcome(videoId, externalVideoRegistry::resolve)) {
            is ExternalIdOutcome.Registered -> return AppResult.Success(
                Stream(
                    videoId = videoId,
                    streamUrl = outcome.video.url,
                    mimeType = "video/mp4",
                    isAudioOnly = audioOnly,
                    isAudioFile = outcome.video.isAudio,
                ),
            )
            ExternalIdOutcome.MissingFromRegistry ->
                return AppResult.Failure(AppError(externalStreamMissingMessage(), null))
            ExternalIdOutcome.NotExternal -> Unit
        }
        return withContext(Dispatchers.IO) {
            val fetched = fetchStreamInfo(videoId)
            val primary = fetched.fold(
                onSuccess = { streamInfo -> streamFromInfo(videoId, streamInfo, audioOnly) },
                onFailure = { failureResult(it) },
            )
            if (primary is AppResult.Success) return@withContext primary
            // Muse 5: YouTube refusing the primary client (VPN exit address, rate limit,
            // unreadable answer) is not the end — yt-dlp asks as other clients and often
            // still gets playable URLs from the same address. See YtDlpPlaybackFallback.
            // A genuinely unavailable video keeps its honest failure without the long wait.
            val kind = fetched.exceptionOrNull()?.let { classifyExtractionFailure(it) }
            if (kind != null && !shouldTryYtDlpFallback(kind)) return@withContext primary
            fallbackStream(videoId, audioOnly) ?: bothFailed(primary, kind)
        }
    }

    private fun failureResult(error: Throwable): AppResult.Failure = AppResult.Failure(
        AppError(
            videoDetailsErrorMessage(error, vpnState.isActive()),
            error as? Exception,
            videoDetailsErrorHeadline(error),
            // Carried so the player can show this in the app's language rather
            // than the English these two helpers must return (see AppError).
            classifyExtractionFailure(error),
        ),
    )

    /**
     * One stream from the yt-dlp fallback, or null when the fallback also has nothing.
     * Audio-only takes the original-language track. Video takes the single-file URL only:
     * this path feeds cast and direct download, which cannot merge separate video+audio
     * files, and on a multi-language video that file is withheld rather than risk a dub.
     */
    private suspend fun fallbackStream(videoId: String, audioOnly: Boolean): AppResult<Stream>? {
        val info = ytDlpFallback.info(videoId).getOrNull() ?: return null
        return if (audioOnly) {
            info.audioUrl?.let { url ->
                AppResult.Success(
                    Stream(
                        videoId = videoId,
                        streamUrl = url,
                        mimeType = info.audioMimeType ?: "audio/mp4",
                        isAudioOnly = true,
                    ),
                )
            }
        } else {
            info.muxedUrl?.let { url ->
                AppResult.Success(
                    Stream(videoId = videoId, streamUrl = url, mimeType = "video/mp4", isAudioOnly = false),
                )
            }
        }
    }

    override suspend fun resolveOptions(videoId: String, forceRefresh: Boolean): AppResult<StreamOptions> {
        // Same rule as resolveStream: a missing external entry is reported honestly, never handed
        // to the YouTube extractor.
        when (val outcome = externalIdOutcome(videoId, externalVideoRegistry::resolve)) {
            is ExternalIdOutcome.Registered -> return AppResult.Success(
                StreamOptions(
                    variants = listOf(StreamVariant(url = outcome.video.url, qualityLabel = "Video", heightPx = null)),
                    subtitles = emptyList(),
                    defaultVariantIndex = 0,
                    title = outcome.video.title,
                    isAudioFile = outcome.video.isAudio,
                    channelName = "",
                ),
            )
            ExternalIdOutcome.MissingFromRegistry ->
                return AppResult.Failure(AppError(externalStreamMissingMessage(), null))
            ExternalIdOutcome.NotExternal -> Unit
        }
        return withContext(Dispatchers.IO) {
            // Drop the cached entry first when the caller demands a genuinely fresh fetch, so the
            // re-resolve cannot be served the very links that were just refused.
            if (forceRefresh) {
                streamInfoCache.invalidate(videoId)
                ytDlpFallback.invalidate(videoId)
            }
            val fetched = fetchStreamInfo(videoId)
            val primary = fetched.fold(
                onSuccess = { streamInfo -> optionsFromInfo(streamInfo) },
                onFailure = { failureResult(it) },
            )
            if (primary is AppResult.Success) {
                runCatching { Log.i("NourTubeExtract", "playback path=primary videoId=$videoId") }
                return@withContext primary
            }
            // Muse 5: fall back to yt-dlp when the primary client was refused (VPN exit
            // address / rate limit / unreadable answer) or offered nothing playable. A
            // genuinely unavailable video keeps its honest failure without the long wait.
            val kind = fetched.exceptionOrNull()?.let { classifyExtractionFailure(it) }
            if (kind != null && !shouldTryYtDlpFallback(kind)) return@withContext primary
            val info = ytDlpFallback.info(videoId, forceRefresh).getOrNull()
                ?: return@withContext bothFailed(primary, kind)
            if (info.variants.isEmpty()) bothFailed(primary, kind)
            else {
                runCatching { Log.i("NourTubeExtract", "playback path=yt-dlp-fallback videoId=$videoId kind=$kind") }
                AppResult.Success(info.toStreamOptions())
            }
        }
    }

    private fun streamFromInfo(videoId: String, streamInfo: StreamInfo, audioOnly: Boolean): AppResult<Stream> =
        if (audioOnly) {
            val audioStream = bestAudioStream(streamInfo.audioStreams.orEmpty())
            if (audioStream == null) {
                AppResult.Failure(AppError("This one has no audio-only version to play or download."))
            } else {
                AppResult.Success(
                    Stream(
                        videoId = videoId,
                        streamUrl = audioStream.content,
                        mimeType = audioStream.format?.getMimeType() ?: "audio/mp4",
                        isAudioOnly = true,
                    ),
                )
            }
        } else {
            val videoStream = bestVideoStream(streamInfo.videoStreams.orEmpty())
            if (videoStream == null) {
                AppResult.Failure(AppError(NO_MUXED_STREAM_MESSAGE))
            } else {
                AppResult.Success(
                    Stream(
                        videoId = videoId,
                        streamUrl = videoStream.content,
                        mimeType = videoStream.format?.getMimeType() ?: "video/mp4",
                        isAudioOnly = false,
                    ),
                )
            }
        }

    // No longer takes the videoId: the only thing it was used for was interpolating into the
    // "No usable progressive (muxed) video stream for videoId=…" failure text, which is now the
    // person-readable NO_MUXED_STREAM_MESSAGE.
    private fun optionsFromInfo(streamInfo: StreamInfo): AppResult<StreamOptions> {
        val variants = playbackVariants(streamInfo)
        return if (variants.isEmpty()) {
            AppResult.Failure(AppError(NO_MUXED_STREAM_MESSAGE))
        } else {
            val subtitles = toSubtitleTracks(streamInfo.subtitles ?: emptyList())
            AppResult.Success(
                StreamOptions(
                    variants = variants,
                    subtitles = subtitles,
                    defaultVariantIndex = defaultVariantIndex(variants),
                    // StreamInfo.getName()/getUploaderName() are Java platform types (nullable) --
                    // orEmpty() keeps a null out of the non-null model fields, mirroring the same
                    // guard toVideo()/streamFromInfo already apply to uploaderName elsewhere. The
                    // player falls back to the videoId when title is blank (see PlayerViewModel.init).
                    title = streamInfo.name.orEmpty(),
                    channelName = streamInfo.uploaderName.orEmpty(),
                ),
            )
        }
    }

    /**
     * Backup path only — see [StreamResolver.resolveOptionsViaFallback]. Always a fresh
     * yt-dlp fetch: the cached fallback answer may be the very links that just stalled.
     */
    override suspend fun resolveOptionsViaFallback(videoId: String): AppResult<StreamOptions> =
        withContext(Dispatchers.IO) {
            val info = ytDlpFallback.info(videoId, forceRefresh = true).getOrNull()
            if (info == null || info.variants.isEmpty()) {
                runCatching { Log.w("NourTubeExtract", "playback path=yt-dlp-fallback FAILED videoId=$videoId") }
                AppResult.Failure(
                    AppError(
                        "The backup path couldn't get this video either. Check the " +
                            "connection (or try another VPN server / turn VPN off) and tap to try again.",
                    ),
                )
            } else {
                runCatching { Log.i("NourTubeExtract", "playback path=yt-dlp-fallback(forced) videoId=$videoId") }
                AppResult.Success(info.toStreamOptions())
            }
        }

    /**
     * The shared fetch for both [resolveStream] and [resolveOptions], now delegated to
     * [StreamInfoCache] rather than calling `StreamInfo.getInfo()` here.
     *
     * That's what makes opening a video **one** request instead of two: the info panel's fetch
     * (`NewPipeContentSource.fetchVideoDetails`) and this one arrive within milliseconds of each
     * other for the same id, and the cache collapses them. The retry-with-backoff and the short TTL
     * come along for free. Exception handling moved there too — the cache decides what's worth
     * retrying and what's a definitive no from YouTube.
     */
    private suspend fun fetchStreamInfo(videoId: String): Result<StreamInfo> =
        // Muse 5 fix (owner report: video stuck on the loading spinner, fallback never ran):
        // the primary fetch had NO overall ceiling — three attempts, each made of several
        // HTTP calls with a 90s per-call timeout, could hold the spinner for many minutes,
        // and the yt-dlp fallback only starts after an explicit failure. A hang therefore
        // never reached it. Bound the wait here; on expiry report TIMED_OUT so the caller
        // hands over to the fallback. The abandoned fetch keeps running inside the cache
        // (its scope is independent) and may still populate it for a later open.
        withTimeoutOrNull(PRIMARY_FETCH_TIMEOUT_MS) { streamInfoCache.get(videoId) }
            ?: Result.failure(
                SocketTimeoutException(
                    "Primary extraction did not answer within ${PRIMARY_FETCH_TIMEOUT_MS / 1000}s",
                ),
            )

    /**
     * Both paths failed: say so plainly instead of showing only the primary refusal, which
     * read as if nothing else had been tried. The classification kind is kept so the screen
     * still shows its localized wording for the underlying cause.
     */
    private fun bothFailed(
        primary: AppResult<*>,
        kind: com.nourtube.app.core.common.NetworkFailureKind?,
    ): AppResult.Failure {
        val failure = primary as? AppResult.Failure
            ?: return AppResult.Failure(AppError("This video couldn't be loaded."))
        return if (kind == null) failure else AppResult.Failure(
            AppError(
                "YouTube didn't answer through the normal path, and the backup path " +
                    "couldn't get this video either. Check the connection (or try another " +
                    "VPN server / turn VPN off) and tap to try again.",
                failure.error.cause,
                failure.error.headline,
                kind,
            ),
        )
    }
}

/**
 * Which playable variants a resolved video gets, best first. Pure (no network, no class state) so
 * the original-audio rule is unit-testable against a hand-built [StreamInfo].
 *
 * Order: live -> HLS; multi-language VOD -> video-only + ORIGINAL audio (the muxed stream's one
 * baked-in track can be a dub); otherwise progressive/muxed; then any merge; then HLS.
 */
internal fun playbackVariants(streamInfo: StreamInfo): List<StreamVariant> {
    val isLive = streamInfo.streamType == org.schabi.newpipe.extractor.stream.StreamType.LIVE_STREAM ||
        streamInfo.streamType == org.schabi.newpipe.extractor.stream.StreamType.AUDIO_LIVE_STREAM
    // A live broadcast must play its HLS manifest: its separate tracks are endless live
    // segments that a merged progressive pair cannot follow (picture freezes on one frame).
    var variants = if (isLive) liveVariants(streamInfo) else emptyList()
    // Multi-language video (original + dubs): the muxed stream's single baked-in track is
    // YouTube's default, which can be a dub — so play video-only + the ORIGINAL audio track.
    // Progressive stays the fallback below if that pairing cannot be built.
    if (variants.isEmpty() && !isLive && hasAlternateAudioTracks(streamInfo.audioStreams.orEmpty())) {
        variants = mergedVariants(streamInfo)
    }
    if (variants.isEmpty()) variants = toStreamVariants(streamInfo.videoStreams ?: emptyList())
    if (variants.isEmpty()) variants = mergedVariants(streamInfo)
    if (variants.isEmpty()) variants = liveVariants(streamInfo)
    return variants
}

/**
 * No muxed stream: pair each video-only stream with the best audio-only stream. The player
 * recognises the "ntmerge" scheme and plays the two together (MergingMediaSource).
 * Prefers MP4/H.264 + M4A, which every phone decodes; falls back to whatever is offered.
 */
internal fun mergedVariants(streamInfo: StreamInfo): List<StreamVariant> {
    val videoOnly = streamInfo.videoOnlyStreams.orEmpty()
    val audios = streamInfo.audioStreams.orEmpty()
    if (videoOnly.isEmpty() || audios.isEmpty()) return emptyList()
    val mp4Video = videoOnly.filter { it.format?.getMimeType()?.contains("mp4") == true }
    val videoPool = mp4Video.ifEmpty { videoOnly }
    // Language first, container second: the track is chosen across ALL formats, and only then
    // is an M4A copy of that same track preferred. Filtering to M4A first would let an M4A dub
    // beat an original that is only offered as WebM/Opus.
    val audio = mergeAudioChoice(audios) ?: return emptyList()
    // One entry per height (highest frame rate wins), best first.
    val perHeight = videoPool
        .sortedByDescending { parseVideoResolution(it.getResolution()) ?: -1 }
        .distinctBy { it.height }
    return toStreamVariants(perHeight).mapIndexed { i, v ->
        v.copy(url = mergeUrl(perHeight[i].content, audio.content))
    }
}

/** Live broadcasts (and some premieres) carry an HLS manifest instead of file streams. */
internal fun liveVariants(streamInfo: StreamInfo): List<StreamVariant> {
    val hls = streamInfo.hlsUrl
    return if (hls.isNullOrBlank()) emptyList()
    else listOf(StreamVariant(url = hls, qualityLabel = "Auto", heightPx = null))
}

internal fun mergeUrl(video: String, audio: String): String =
    "ntmerge://x?v=" + java.net.URLEncoder.encode(video, "UTF-8") +
        "&a=" + java.net.URLEncoder.encode(audio, "UTF-8")


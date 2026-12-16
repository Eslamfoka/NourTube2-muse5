package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions
import com.nourtube.app.core.model.StreamVariant
import com.nourtube.app.extractor.api.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.IOException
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
            fetchStreamInfo(videoId).fold(
                onSuccess = { streamInfo -> streamFromInfo(videoId, streamInfo, audioOnly) },
                onFailure = {
                    AppResult.Failure(
                        AppError(
                            videoDetailsErrorMessage(it, vpnState.isActive()),
                            it as? Exception,
                            videoDetailsErrorHeadline(it),
                            // Carried so the player can show this in the app's language rather
                            // than the English these two helpers must return (see AppError).
                            classifyExtractionFailure(it),
                        ),
                    )
                },
            )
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
            if (forceRefresh) streamInfoCache.invalidate(videoId)
            fetchStreamInfo(videoId).fold(
                onSuccess = { streamInfo -> optionsFromInfo(streamInfo) },
                onFailure = {
                    AppResult.Failure(
                        AppError(
                            videoDetailsErrorMessage(it, vpnState.isActive()),
                            it as? Exception,
                            videoDetailsErrorHeadline(it),
                            // Carried so the player can show this in the app's language rather
                            // than the English these two helpers must return (see AppError).
                            classifyExtractionFailure(it),
                        ),
                    )
                },
            )
        }
    }

    private fun streamFromInfo(videoId: String, streamInfo: StreamInfo, audioOnly: Boolean): AppResult<Stream> =
        if (audioOnly) {
            val audioStream = bestAudioStream(streamInfo.audioStreams)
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
            val videoStream = bestVideoStream(streamInfo.videoStreams)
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
        streamInfoCache.get(videoId)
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


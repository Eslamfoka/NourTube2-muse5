package com.nourtube.app.extractor.api

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Stream
import com.nourtube.app.core.model.StreamOptions

interface StreamResolver {
    /**
     * Resolves playback/download info for [videoId].
     *
     * [audioOnly] requests the audio-only variant of the stream when the extractor can provide
     * one as a genuinely separate track. Defaults to `false` (full video+audio) so existing
     * callers (e.g. playback) are source- and binary-compatible with the single-arg signature.
     * An implementation without a real separate audio-only track (see `FakeStreamResolver`) may
     * honestly return the same underlying media while still setting `Stream.isAudioOnly` to
     * reflect what was requested, so downstream code (destination folder, file extension) can be
     * wired correctly ahead of a real extractor providing a genuinely distinct audio stream.
     */
    suspend fun resolveStream(videoId: String, audioOnly: Boolean = false): AppResult<Stream>

    /**
     * Resolves every progressive-muxed playback quality and every caption track available for
     * [videoId] -- the richer sibling of [resolveStream] that backs the player's quality/caption
     * selectors. A [AppResult.Success] always carries a non-empty
     * [StreamOptions.variants] list; a video with no usable progressive stream is a
     * [AppResult.Failure], mirroring [resolveStream]'s own "no usable stream" failure contract.
     * [StreamOptions.subtitles] is commonly empty -- most videos have no captions at all.
     *
     * [forceRefresh] skips any cached result and goes back to the network. It exists for exactly
     * one caller: the player re-resolving after the CDN refused an already-issued stream URL.
     * YouTube signs `googlevideo` URLs against the exit address that requested them, so when the
     * network changes (a VPN connecting or dropping) the cached links are dead — and re-resolving
     * *from that same cache* would hand back the identical dead links, making the recovery a no-op.
     * Defaults to `false`, so every ordinary open still gets the de-duplication and caching that
     * make a repeat open fast.
     */
    suspend fun resolveOptions(videoId: String, forceRefresh: Boolean = false): AppResult<StreamOptions>

    /**
     * Muse 5: options from the backup (yt-dlp) path ONLY, skipping the primary extractor.
     * Exists for playback-stage failure: extraction can succeed while the issued stream URL
     * is refused/throttled by the CDN, and re-running the primary path just issues the same
     * kind of link again — the fallback must be reachable without a primary failure first.
     * Default: no backup path (fakes, other implementations).
     */
    suspend fun resolveOptionsViaFallback(videoId: String): AppResult<StreamOptions> =
        AppResult.Failure(AppError("No backup playback path is available."))
}

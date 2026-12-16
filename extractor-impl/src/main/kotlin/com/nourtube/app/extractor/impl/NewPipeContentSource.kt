package com.nourtube.app.extractor.impl

import com.nourtube.app.core.common.AppError
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Channel
import com.nourtube.app.core.model.ChannelContent
import com.nourtube.app.core.model.CommentItem
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.VideoDetails
import com.nourtube.app.extractor.api.ContentSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabs
import org.schabi.newpipe.extractor.comments.CommentsInfo
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingGamingVideosLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingMoviesAndShowsTrailersLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingMusicLinkHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingPodcastsEpisodesLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import java.io.IOException
import java.net.SocketTimeoutException
import javax.inject.Inject

/**
 * Real [ContentSource] backed by NewPipeExtractor, talking to YouTube's own (undocumented, and --
 * for a third party -- against-ToS) internal API. That tradeoff is accepted app-wide for this
 * personal-use-only app; see the task brief for the full rationale, not re-litigated here.
 * Replaces `FakeContentSource`.
 *
 * As of the resolved NewPipeExtractor version (v0.26.3), YouTube's classic generic "Trending"
 * kiosk is deprecated (removed from YouTube's own interface since July 2025, per that
 * dependency's own source comments) and NewPipeExtractor's registered *default* kiosk for
 * YouTube is now "Live" -- i.e. currently-live streams. Neither of those is usable here: the
 * deprecated kiosk's underlying endpoint no longer exists, and live streams have no fixed
 * duration, which would make this app's clip-trimming/download features behave oddly, plus a
 * "Home" feed of only live streams doesn't read like a normal YouTube browsing experience.
 *
 * So [fetchHome] instead fetches four of YouTube's still-registered, non-deprecated
 * category-specific trending kiosks (music, gaming, movies & shows trailers, podcasts episodes)
 * concurrently and merges their results into one list. Surfacing genuine watchable-duration
 * videos across a few varied categories reads much closer to a real YouTube home feed than either
 * a single narrow category or live-only streams. Each category is fetched independently and a
 * failure in one (rate limiting, region restriction, a response shape NewPipeExtractor hasn't
 * caught up to) doesn't fail the whole call -- only every category failing does.
 *
 * [newPipeInitializer] is never called directly -- it's a constructor dependency purely so Hilt
 * constructs it (and thus runs `NewPipe.init(...)`) before this class does any extraction. See
 * [NewPipeInitializer].
 */
class NewPipeContentSource @Inject constructor(
    private val newPipeInitializer: NewPipeInitializer,
    private val streamInfoCache: StreamInfoCache,
    private val vpnState: VpnState,
    private val ytDlpFallback: YtDlpPlaybackFallback,
) : ContentSource {

    override suspend fun fetchHome(): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        val service = ServiceList.YouTube
        // Fixed category order (music, gaming, movies & shows, podcasts) -- not shuffled or
        // interleaved. That would read slightly more "home feed"-like but is a nice-to-have, not
        // required for this to stop looking like a live-only feed.
        val kioskIds = listOf(
            YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingGamingVideosLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingMoviesAndShowsTrailersLinkHandlerFactory.KIOSK_ID,
            YoutubeTrendingPodcastsEpisodesLinkHandlerFactory.KIOSK_ID,
        )
        // Each category is an independent network call to YouTube's internal API, so fetch them
        // concurrently rather than sequentially -- there's no dependency between them.
        val results = kioskIds.map { kioskId ->
            async { fetchKiosk(service, kioskId) }
        }.awaitAll()

        if (results.all { it.isFailure }) {
            // Every category failed -- surface the first error rather than silently returning an
            // empty home feed.
            AppResult.Failure(AppError("Failed to fetch home feed", results.first().exceptionOrNull()))
        } else {
            AppResult.Success(results.mapNotNull { it.getOrNull() }.flatten())
        }
    }

    /**
     * Fetches YouTube's music trending kiosk on its own -- the same category [fetchHome] merges in
     * alongside gaming/movies/podcasts, but surfaced here as a dedicated feed for a "Music" tab.
     */
    override suspend fun fetchMusic(): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        val service = ServiceList.YouTube
        fetchKiosk(service, YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID).fold(
            onSuccess = { AppResult.Success(it) },
            onFailure = { AppResult.Failure(AppError("Failed to fetch music feed", it)) },
        )
    }

    override suspend fun search(query: String): AppResult<List<Video>> = withContext(Dispatchers.IO) {
        try {
            val service = ServiceList.YouTube
            val searchQuery = service.searchQHFactory.fromQuery(query, emptyList(), "")
            val searchInfo = SearchInfo.getInfo(service, searchQuery)
            // Search results can include non-video items (channels, playlists); this app's Video
            // model has no representation for those, so they're filtered out and discarded here.
            val items = searchInfo.relatedItems.orEmpty()
            AppResult.Success(items.filterIsInstance<StreamInfoItem>().mapNotNull(::toVideo))
        } catch (e: IOException) {
            AppResult.Failure(AppError("Search failed for query=\"$query\"", e))
        } catch (e: ExtractionException) {
            AppResult.Failure(AppError("Search failed for query=\"$query\"", e))
        }
    }

    /**
     * Fetches live query suggestions for [query] via NewPipeExtractor's
     * `SuggestionExtractor.suggestionList()`. A [query] shorter than two characters (after
     * trimming) returns an empty list without making a network call -- there's nothing useful to
     * suggest from a single character, and this avoids firing a request on every keystroke.
     *
     * `suggestionList()` returns a Java-interop `List<String>` -- nullable-safe per the class-level
     * rationale on [toVideo]'s handling of `item.name`: individual elements are treated as
     * possibly-null platform types and filtered out rather than trusted, even though
     * NewPipeExtractor's own implementation only ever populates non-null/non-blank strings today.
     *
     * Each suggestion is run through [decodeHtmlEntities] before being returned: YouTube's suggest
     * endpoint HTML-entity-escapes non-Latin-script suggestion text (e.g. Arabic) inside its JSON
     * response, and NewPipeExtractor passes that text through undecoded -- see [decodeHtmlEntities]'s
     * KDoc for the full root-cause writeup and why this is the only NewPipe-sourced text field that
     * needs it.
     */
    override suspend fun searchSuggestions(query: String): AppResult<List<String>> = withContext(Dispatchers.IO) {
        val trimmedQuery = query.trim()
        if (trimmedQuery.length < 2) {
            return@withContext AppResult.Success(emptyList())
        }
        try {
            val service = ServiceList.YouTube
            val suggestions = service.suggestionExtractor.suggestionList(trimmedQuery)
            AppResult.Success(
                suggestions.filterNotNull().filter { it.isNotBlank() }.map(::decodeHtmlEntities),
            )
        } catch (e: IOException) {
            AppResult.Failure(AppError("Failed to fetch search suggestions for query=\"$trimmedQuery\"", e))
        } catch (e: ExtractionException) {
            AppResult.Failure(AppError("Failed to fetch search suggestions for query=\"$trimmedQuery\"", e))
        }
    }

    /**
     * Fetches a channel's own metadata (name, avatar) plus its "Videos" tab, per the channel-id
     * convention: [channelId] is the canonical channel URL NewPipeExtractor returns elsewhere (e.g.
     * `StreamInfoItem.uploaderUrl`), not a bare channel id.
     *
     * A channel that has no "Videos" tab at all (verified against [ChannelTabs.VIDEOS] in
     * [ChannelInfo.getTabs]) degrades to an empty video list rather than a failure -- the channel
     * itself still resolved fine, it just has nothing NewPipeExtractor's `Video` model can show.
     */
    override suspend fun fetchChannel(channelId: String): AppResult<ChannelContent> = withContext(Dispatchers.IO) {
        try {
            val service = ServiceList.YouTube
            val info = ChannelInfo.getInfo(service, channelId)
            // info.name is a Java-interop platform type -- see the class-level nullability note on
            // toVideo()'s handling of item.name for why this can't be trusted non-null.
            val name = info.name ?: return@withContext AppResult.Failure(
                AppError("Channel has no name for channelId=\"$channelId\""),
            )
            val channel = Channel(
                id = channelId,
                name = name,
                avatarUrl = bestThumbnailUrl(info.avatars ?: emptyList()),
            )
            val videosTab = (info.tabs ?: emptyList()).firstOrNull { tab ->
                tab.contentFilters?.contains(ChannelTabs.VIDEOS) == true
            }
            val videos = if (videosTab == null) {
                emptyList()
            } else {
                val tabInfo = ChannelTabInfo.getInfo(service, videosTab)
                (tabInfo.relatedItems ?: emptyList())
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull(::toVideo)
                    // 0.20.2: newest upload first ("posted now, then 1 min ago, then 2 min ago…").
                    // YouTube's Videos tab is *usually* already in that order, but not reliably —
                    // it promotes pinned and popular uploads — and the subscriptions feed builds on
                    // this same call, so sorting here fixes the channel screen and the home feed at
                    // once. Videos whose upload date didn't parse sort last rather than to the top.
                    .sortedWith(compareByDescending(nullsLast()) { it.uploadedAtMillis })
            }
            AppResult.Success(ChannelContent(channel, videos))
        } catch (e: IOException) {
            AppResult.Failure(AppError("Failed to fetch channel channelId=\"$channelId\"", e))
        } catch (e: ExtractionException) {
            AppResult.Failure(AppError("Failed to fetch channel channelId=\"$channelId\"", e))
        }
    }

    /**
     * Fetches the player screen's rich info-panel payload for [videoId] via
     * [StreamInfo.getInfo] -- the same NewPipeExtractor entry point [NewPipeStreamResolver] calls
     * to resolve the actual playable stream URL for the same video.
     *
     * **The double-fetch is gone (Round 26).** This used to call `StreamInfo.getInfo()` directly,
     * which meant opening a video fired two independent requests for the same id — one here for the
     * info panel, one in [NewPipeStreamResolver] for the playable stream. The old comment here called
     * that an acceptable tradeoff. It wasn't: YouTube throttles repeated identical requests, and the
     * second one was the one that got refused, which is why the owner saw a video playing happily
     * with "Failed to fetch video details" printed under it. Both paths now go through
     * [StreamInfoCache], which collapses concurrent callers into one request, caches the result
     * briefly, and retries genuine transient failures.
     *
     * The actual field-by-field mapping (including the "unknown" `-1` sentinel handling and the
     * null-title drop) lives in the pure, directly-unit-testable [toVideoDetails] -- this method's
     * own job is just the network call plus [IOException]/[ExtractionException] handling, the same
     * split every other method in this class uses between "fetch" and "map".
     */
    override suspend fun fetchVideoDetails(videoId: String): AppResult<VideoDetails> =
        withContext(Dispatchers.IO) {
            // Same 30s ceiling as the resolver: a hanging primary fetch must reach the
            // yt-dlp fallback (TIMED_OUT is a fallback kind), not spin here forever.
            val streamInfo = (withTimeoutOrNull(30_000L) { streamInfoCache.get(videoId) }
                ?: Result.failure<StreamInfo>(
                    SocketTimeoutException("Primary extraction did not answer within 30s"),
                ))
                .getOrElse { error ->
                    // Muse 5: when the primary client was refused (VPN exit address and
                    // friends), the player now plays through the yt-dlp fallback — the info
                    // panel must not keep showing the refusal underneath a playing video.
                    // The fallback answer is shared with the resolver, so this is one fetch.
                    val kind = classifyExtractionFailure(error)
                    if (shouldTryYtDlpFallback(kind)) {
                        ytDlpFallback.info(videoId).getOrNull()?.let { info ->
                            return@withContext AppResult.Success(info.toVideoDetails(videoId))
                        }
                    }
                    return@withContext AppResult.Failure(
                        AppError(
                            videoDetailsErrorMessage(error, vpnState.isActive()),
                            error as? Exception,
                            videoDetailsErrorHeadline(error),
                            // Carried so the screen can show this in the app's language (AppError).
                            kind,
                        ),
                    )
                }
            val details = toVideoDetails(videoId, streamInfo, ::toVideo)
            if (details == null) {
                AppResult.Failure(AppError("This video didn't come back with any details."))
            } else {
                AppResult.Success(details)
            }
        }

    /**
     * Fetches the first page of top-level comments for [videoId] via [CommentsInfo.getInfo].
     * [CommentsInfo.isCommentsDisabled] -- true for a video whose uploader turned comments off,
     * rather than a genuine extraction error -- is folded into the same [AppResult.Failure] path as
     * an actual failure, matching [ContentSource.fetchComments]'s documented "both render the same"
     * contract; there's no dedicated "disabled" state for the UI to special-case. Per-item mapping
     * is delegated to the pure, directly-unit-testable [toCommentItem].
     */
    override suspend fun fetchComments(videoId: String): AppResult<List<CommentItem>> =
        withContext(Dispatchers.IO) {
            try {
                val watchUrl = "https://www.youtube.com/watch?v=$videoId"
                val commentsInfo = CommentsInfo.getInfo(ServiceList.YouTube, watchUrl)
                if (commentsInfo.isCommentsDisabled) {
                    AppResult.Failure(AppError("Comments are disabled for videoId=\"$videoId\""))
                } else {
                    val comments = (commentsInfo.relatedItems ?: emptyList()).mapNotNull(::toCommentItem)
                    AppResult.Success(comments)
                }
            } catch (e: IOException) {
                AppResult.Failure(
                    AppError(videoDetailsErrorMessage(e, vpnState.isActive()), e, failureKind = classifyExtractionFailure(e)),
                )
            } catch (e: ExtractionException) {
                AppResult.Failure(
                    AppError(videoDetailsErrorMessage(e, vpnState.isActive()), e, failureKind = classifyExtractionFailure(e)),
                )
            }
        }

    /**
     * Fetches a single category kiosk's first page of videos, catching (rather than propagating)
     * [IOException]/[ExtractionException] so one bad category can't fail the whole [fetchHome]
     * call -- see the aggregation logic there.
     */
    private fun fetchKiosk(service: StreamingService, kioskId: String): Result<List<Video>> = try {
        val kioskExtractor = service.kioskList.getExtractorById(kioskId, null)
        kioskExtractor.fetchPage()
        // The concrete kiosk extractors are all `KioskExtractor<StreamInfoItem>`, but
        // `getExtractorById()` returns a raw (unparameterized) `KioskExtractor`, so filtering
        // defensively here (rather than trusting the erased/raw item type) is both necessary from
        // Kotlin's point of view and matches this app's `search` handling.
        val items = kioskExtractor.initialPage.items.orEmpty()
        Result.success(items.filterIsInstance<StreamInfoItem>().mapNotNull(::toVideo))
    } catch (e: IOException) {
        Result.failure(e)
    } catch (e: ExtractionException) {
        Result.failure(e)
    }

    private fun toVideo(item: StreamInfoItem): Video? {
        val videoId = videoIdFromYoutubeUrl(item.url) ?: return null
        // item.name is a Java-interop platform type (nullability unknown to Kotlin). Assigning a
        // null straight into Video.title (a non-null String) triggers Kotlin's constructor
        // null-check intrinsic -> an uncaught crash, exactly for a degraded/partially-extractable
        // item (age/region-restricted, etc.) that this app's real-network path can surface. Drop
        // such an item rather than crash -- a video we can't even name isn't worth a blank row.
        val title = item.name ?: return null
        return Video(
            id = videoId,
            title = title,
            channelName = item.uploaderName ?: "",
            thumbnailUrl = bestThumbnailUrl(item.thumbnails),
            // NewPipeExtractor reports -1 for unknown/livestream durations; floor to 0 so it never
            // renders as a negative time now that BrowseScreen shows a mm:ss duration label.
            durationSeconds = item.duration.toInt().coerceAtLeast(0),
            // Every getter below is a Java-interop platform type -- nullable-safe per the class-level
            // rationale on item.name above, even where NewPipeExtractor's own field is non-null by
            // convention in practice.
            channelId = item.uploaderUrl,
            channelAvatarUrl = bestThumbnailUrl(item.uploaderAvatars ?: emptyList()),
            viewCount = item.viewCount.takeIf { it >= 0 },
            uploadedText = item.textualUploadDate,
            uploadedAtMillis = uploadedAtMillis(item.uploadDate),
        )
    }
}

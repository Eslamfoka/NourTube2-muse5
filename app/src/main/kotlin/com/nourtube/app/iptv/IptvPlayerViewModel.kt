package com.nourtube.app.iptv

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.NetworkFailureKind
import com.nourtube.app.core.common.NoVpnState
import com.nourtube.app.core.common.VpnState
import com.nourtube.app.core.model.Video
import com.nourtube.app.library.api.WatchedVideosRepository
import com.nourtube.app.player.isMeaningfullyWatched
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.R
import com.nourtube.app.core.ui.failure.networkFailureHeadlineRes

/**
 * The playing episode's place within its season (redesign T11): drives the player's Episodes
 * picker and Next Episode button. [next] is null on the season's last episode.
 */
data class EpisodeContext(
    val episodes: List<IptvEpisode>,
    val currentIndex: Int,
    val next: IptvEpisode?,
)

/**
 * Backs the dedicated libVLC IPTV player (Phase 1, generalized in Phase 2 to live/movie/series;
 * redesign T11 adds series episode context + Continue Watching positions). It does not hold the
 * native player (that lives in the composable, tied to composition) — it rebuilds the stream's
 * playable URL from the persisted credentials + the `kind`/`id`/`ext` nav args, resolves the
 * episode list for series, and persists playback positions.
 */
@HiltViewModel
class IptvPlayerViewModel @Inject constructor(
    credentialStore: IptvCredentialStore,
    savedStateHandle: SavedStateHandle,
    private val sourceFactory: IptvSourceFactory? = null,
    private val positionStore: IptvPositionStore = InMemoryIptvPositionStore(),
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
    private val catalogRepository: IptvCatalogRepository? = null,
    private val watchedVideosRepository: WatchedVideosRepository? = null,
    private val vpnState: VpnState = NoVpnState,
) : ViewModel() {

    /**
     * What to say when playback never starts.
     *
     * Previously one sentence for every cause: *"Couldn't play … The channel may be offline."* —
     * which is a guess, and was wrong for the report that produced this code path (the channel was
     * fine; the player was opening a live stream with VOD options). These reuse the app-wide
     * vocabulary so the player, the extractor and the portal client cannot drift.
     *
     * [vpnState] is read at the moment of failure because it changes the advice: with a tunnel up,
     * "try another server" is a real remedy; without one, naming a VPN sends the viewer hunting for
     * a setting that isn't on.
     */
    fun stallHeadline(): UiText = UiText.res(networkFailureHeadlineRes(NetworkFailureKind.TIMED_OUT))

    fun stallMessage(): UiText =
        UiText.Failure(NetworkFailureKind.TIMED_OUT, vpnState.isActive(), R.string.iptv_portal_service_name)

    /**
     * The portal credentials never arrived.
     *
     * A separate case from a stall on purpose: nothing was ever attempted, so "the channel may be
     * offline" would be doubly wrong. This is the state that used to leave an endless spinner — the
     * play effect returned early on a null URL, before the stall watchdog was armed.
     */
    fun missingCredentialsMessage(): UiText = UiText.res(
        if (kind == "direct") {
            R.string.iptv_player_stream_unreadable
        } else {
            R.string.iptv_player_not_signed_in
        },
    )

    /**
     * One of "live" | "movie" | "series" | "catchup" | "direct" -- see
     * [iptvPlayerRoute][com.nourtube.app.iptvPlayerRoute]. "direct" (Round 16, Nour TV) carries a
     * Base64-encoded raw stream URL in [id] and needs NO portal credentials.
     */
    val kind: String = checkNotNull(savedStateHandle["kind"]) { "kind nav arg missing" }
    val id: String = checkNotNull(savedStateHandle["id"]) { "id nav arg missing" }
    val ext: String = savedStateHandle["ext"] ?: "ts"

    // AndroidX Navigation already URI-decodes route args before they reach SavedStateHandle
    // (see ChannelViewModel), so decoding again would corrupt a title with a literal '+' and
    // throw on a literal '%'. Read it as-is.
    val title: String = savedStateHandle["title"] ?: ""

    /** Series episode-context nav args (optional; "" when absent). */
    val seriesId: String = savedStateHandle["seriesId"] ?: ""
    val seasonNumber: String = savedStateHandle["season"] ?: ""

    /**
     * Only a genuinely live channel reaching [org.videolan.libvlc.MediaPlayer.Event.EndReached]
     * unexpectedly is a failure -- a movie, episode, or catch-up window finishing is normal completion
     * (see [IptvPlayerScreen][com.nourtube.app.iptv.IptvPlayerScreen]'s handling of that event).
     */
    val isLiveChannel: Boolean = kind == "live" || kind == "direct"

    /** Whether this content kind supports seeking/positions (movies, episodes, catch-up windows). */
    val isSeekable: Boolean = kind == "movie" || kind == "series" || kind == "catchup"

    private val hasPosition: Boolean = kind == "movie" || kind == "series"
    private val positionKey: String = "$kind:$id"

    /** Injectable clock so the 10s persistence throttle is unit-testable. */
    internal var nowProvider: () -> Long = System::currentTimeMillis
    private var lastSaveMs = 0L

    /** Set on natural completion so a racing dispose-time save can't resurrect the removed entry. */
    private var playbackEnded = false

    /**
     * The playable URL for this [kind] of content, or null until (or unless) credentials are
     * available. The "direct" kind (Nour TV) decodes its URL straight from the [id] nav arg and
     * needs no credentials at all — Nour TV has no login.
     */
    val streamUrl: StateFlow<String?> = credentialStore.credentials
        .map { creds ->
            when {
                kind == "direct" -> decodeDirectStreamId(id)
                creds == null -> null
                // A source that knows its own URLs (the sample catalogue, whose credentials are
                // synthetic) answers first; everyone else keeps the Xtream builders.
                else -> sourceFactory?.create(creds)?.playUrl(kind, id, ext) ?: when (kind) {
                    "movie" -> xtreamMovieUrl(creds, id, ext)
                    "series" -> xtreamSeriesEpisodeUrl(creds, id, ext)
                    "catchup" -> catchupUrlFromEncodedId(creds)
                    else -> xtreamLiveStreamUrl(creds, id) // "live"
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _episodeContext = MutableStateFlow<EpisodeContext?>(null)
    val episodeContext: StateFlow<EpisodeContext?> = _episodeContext.asStateFlow()

    /** Saved Continue Watching position for this content (ms), 0 = start from the beginning. */
    private val _resumeFromMs = MutableStateFlow(0L)
    val resumeFromMs: StateFlow<Long> = _resumeFromMs.asStateFlow()

    /** For a live channel: the previous/next channel in the SAME category (Round 11), or null. */
    private val _prevChannel = MutableStateFlow<IptvChannel?>(null)
    val prevChannel: StateFlow<IptvChannel?> = _prevChannel.asStateFlow()

    private val _nextChannel = MutableStateFlow<IptvChannel?>(null)
    val nextChannel: StateFlow<IptvChannel?> = _nextChannel.asStateFlow()

    init {
        if (kind == "live" && catalogRepository != null) {
            viewModelScope.launch {
                val channels = runCatching { catalogRepository.liveCatalog().channels }.getOrDefault(emptyList())
                val currentIndex = channels.indexOfFirst { it.streamId == id }
                if (currentIndex >= 0) {
                    // Siblings within the SAME category (quality group), e.g. bein 1 SD -> bein 2 SD.
                    val current = channels[currentIndex]
                    val sameCategory = channels.filter { it.categoryId == current.categoryId }
                    val idxInCategory = sameCategory.indexOfFirst { it.streamId == id }
                    _prevChannel.value = sameCategory.getOrNull(idxInCategory - 1)
                    _nextChannel.value = sameCategory.getOrNull(idxInCategory + 1)
                }
            }
        }
        if (hasPosition) {
            viewModelScope.launch {
                _resumeFromMs.value =
                    positionStore.positions.first().firstOrNull { it.key == positionKey }?.positionMs ?: 0L
            }
        }
        if (kind == "series" && seriesId.isNotBlank() && sourceFactory != null) {
            viewModelScope.launch {
                val creds = credentialStore.credentials.first { it != null } ?: return@launch
                val info = runCatching { sourceFactory.create(creds).seriesInfo(seriesId) }.getOrNull()
                    ?: return@launch
                val episodes = (info.episodesBySeason[seasonNumber] ?: info.episodesBySeason.values.firstOrNull())
                    .orEmpty()
                    .sortedBy { it.episodeNum }
                if (episodes.isEmpty()) return@launch
                val index = episodes.indexOfFirst { it.id == id }
                _episodeContext.value = EpisodeContext(
                    episodes = episodes,
                    currentIndex = index,
                    next = if (index >= 0 && index + 1 < episodes.size) episodes[index + 1] else null,
                )
            }
        }
    }

    /**
     * Called by the player's position poll (~every 500ms). Persists at most once per 10s so a long
     * movie doesn't hammer DataStore; the store itself clears the entry at >=95% watched.
     */
    fun onProgress(positionMs: Long, durationMs: Long) {
        if (!hasPosition || playbackEnded || durationMs <= 0 || positionMs < MIN_SAVE_POSITION_MS) return

        // v1.11.8: the same poll that persists a resume position also decides whether this counts
        // as meaningfully watched, using the SAME rule as the YouTube player. Checked before the
        // 10s save throttle -- the throttle exists to spare DataStore repeated position writes, and
        // this fires at most once per playback run anyway. Live channels never reach here
        // (hasPosition is false) and have no duration to judge.
        //
        // Deliberately does NOT touch the saved position: watched and resumable are independent, so
        // a film 60% through stays in Continue Watching. This is also why it is separate from the
        // v1.11.6 EndReached handling, which is untouched.
        markWatchedIfEarned(positionMs, durationMs)

        val now = nowProvider()
        if (now - lastSaveMs < SAVE_THROTTLE_MS) return
        lastSaveMs = now
        savePosition(positionMs, durationMs, now)
    }

    /** Fires at most once per playback run; set before the call so a slow write cannot double-fire. */
    private var hasMarkedWatched = false

    private fun markWatchedIfEarned(positionMs: Long, durationMs: Long) {
        val repository = watchedVideosRepository ?: return
        if (hasMarkedWatched || !isMeaningfullyWatched(positionMs, durationMs)) return
        hasMarkedWatched = true
        viewModelScope.launch {
            runCatching {
                repository.markWatched(
                    // Namespaced so an IPTV movie id can never collide with a YouTube video id in
                    // the shared Watched list.
                    Video(
                        id = "iptv:$positionKey",
                        title = title.ifBlank { "IPTV $kind" },
                        channelName = "IPTV",
                        thumbnailUrl = "",
                        durationSeconds = (durationMs / 1000L).toInt(),
                    ),
                    System.currentTimeMillis(),
                )
            }
        }
    }

    /**
     * Called when the player is torn down (back/dispose) — saves immediately, bypassing the
     * throttle. Positions under [MIN_SAVE_POSITION_MS] aren't worth continuing (review finding:
     * opening a movie for a second was cluttering CONTINUE WATCHING with position-zero entries),
     * and a playback that already ENDED must not resurrect its just-removed entry (race fix).
     */
    fun onStopped(positionMs: Long, durationMs: Long) {
        if (!hasPosition || playbackEnded || durationMs <= 0 || positionMs < MIN_SAVE_POSITION_MS) return
        savePosition(positionMs, durationMs, nowProvider())
    }

    /** Whether the Download button appears in the player (T12): movies and episodes only. */
    val canDownload: Boolean = hasPosition

    /**
     * Downloads this movie/episode via the shared HLS pipeline (T12). A non-zero range captures
     * only that window; the filename then carries the range too.
     */
    fun download(startMs: Long = 0, endMs: Long = 0) {
        if (!canDownload) return
        val url = streamUrl.value ?: return
        val downloadTitle = title.ifBlank { id } +
            if (startMs > 0 || endMs > 0) partSuffix(startMs, endMs) else ""
        downloadManager.enqueueDownload(url, downloadTitle, startMs, endMs)
    }

    /** Natural end of a movie/episode — nothing left to continue. */
    fun onPlaybackEnded() {
        if (!hasPosition) return
        playbackEnded = true
        viewModelScope.launch { positionStore.remove(positionKey) }
    }

    private fun savePosition(positionMs: Long, durationMs: Long, now: Long) {
        viewModelScope.launch {
            positionStore.save(
                IptvPlaybackPosition(
                    key = positionKey,
                    kind = kind,
                    contentId = id,
                    title = title,
                    posterUrl = null,
                    ext = ext,
                    positionMs = positionMs,
                    durationMs = durationMs,
                    updatedAt = now,
                    seriesId = seriesId,
                ),
            )
        }
    }

    /**
     * Catch-up's `id` nav arg packs `streamId_startUnixSeconds_durationMinutes` (rather than adding
     * new route path/query segments every other kind would have to carry too -- see
     * [iptvPlayerRoute][com.nourtube.app.iptvPlayerRoute]'s KDoc).
     */
    private fun catchupUrlFromEncodedId(creds: IptvCredentials): String {
        val parts = id.split("_")
        val streamId = parts.getOrNull(0) ?: id
        val start = parts.getOrNull(1)?.toLongOrNull() ?: 0L
        val durationMinutes = parts.getOrNull(2)?.toIntOrNull() ?: 60
        return xtreamCatchupUrl(creds, streamId, start, durationMinutes, ext)
    }

    private companion object {
        const val SAVE_THROTTLE_MS = 10_000L

        /** Watch at least 30s before a Continue Watching entry is worth creating. */
        const val MIN_SAVE_POSITION_MS = 30_000L
    }
}

/**
 * Round 16 (Nour TV): packs a raw stream URL into the player route's `id` nav arg for the
 * "direct" kind. URL-safe Base64 without padding is nav-path-safe (only [A-Za-z0-9_-]), unlike
 * the URL itself (slashes/colons would break route matching).
 */
fun encodeDirectStreamId(streamUrl: String): String =
    java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(streamUrl.toByteArray(Charsets.UTF_8))

/** Counterpart to [encodeDirectStreamId]; null for an id that isn't valid Base64. */
fun decodeDirectStreamId(encodedId: String): String? =
    runCatching { String(java.util.Base64.getUrlDecoder().decode(encodedId), Charsets.UTF_8) }.getOrNull()

// What the shared failure sentences call the far end for IPTV is now a string resource,
// R.string.iptv_portal_service_name, so it is translated like the sentence around it.

package com.nourtube.app.tiktok

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvDownloadManager
import com.nourtube.app.iptv.InMemoryIptvDownloadManager
import com.nourtube.app.links.mediaSourceFor
import com.nourtube.app.resolver.ResolveFailure
import com.nourtube.app.resolver.ResolveOutcome
import com.nourtube.app.resolver.ResolverEngine
import com.nourtube.app.resolver.resolveFailureMessageWithInstanceHint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.R

/** Which feed the TikTok tab is showing. */
enum class TikTokFeedKind { Trending, User, Hashtag, Search, Favorites, Imported }

/** The TikTok feed's UI state. */
sealed interface TikTokUiState {
    data object Loading : TikTokUiState
    data class Content(val videos: List<TikTokVideo>) : TikTokUiState
    /**
     * [message] is a [UiText], not a finished sentence: a `ViewModel` has no `Context` and so
     * cannot resolve the user's chosen language. The screen resolves it when it draws it.
     *
     * The resolver-failure cases below arrive as [UiText.Raw] — the diagnostic vocabulary in
     * `TikTokLookupPlan` / `ResolveOutcome` is pure Kotlin with its own unit tests and stays
     * English for now; see `docs/LOCALIZATION.md` for what remains.
     */
    data class Empty(val message: UiText) : TikTokUiState
    data class Error(val message: UiText) : TikTokUiState
}

/**
 * Backs the TikTok tab (Round 10): a vertical swipe feed of TikTok videos with trending / user /
 * hashtag / search / favorites, plus download / share / favorite per video. Trending is re-ranked
 * locally (NOT a real personalized For-You feed — see [TikTokSource]'s caveats).
 */
@HiltViewModel
class TikTokViewModel @Inject constructor(
    private val source: TikTokSource,
    private val resolver: ResolverEngine,
    private val favoritesStore: TikTokFavoritesStore = InMemoryTikTokFavoritesStore(),
    private val importedStore: TikTokImportedStore = InMemoryTikTokImportedStore(),
    private val downloadManager: IptvDownloadManager = InMemoryIptvDownloadManager(),
) : ViewModel() {

    private val _uiState = MutableStateFlow<TikTokUiState>(TikTokUiState.Loading)
    val uiState: StateFlow<TikTokUiState> = _uiState.asStateFlow()

    private val _feedKind = MutableStateFlow(TikTokFeedKind.Trending)
    val feedKind: StateFlow<TikTokFeedKind> = _feedKind.asStateFlow()

    val favoriteIds: StateFlow<Set<String>> = favoritesStore.favoriteIds
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    init {
        // TikTok blocks anonymous feed scraping (WAF), so we don't fire a doomed trending fetch on
        // open — instead prompt the reliable path: paste a link. The "For you" tab still tries
        // trending best-effort if the user taps it.
        _uiState.value = TikTokUiState.Empty(
            UiText.res(R.string.tiktok_empty_search),
        )
    }

    fun loadTrending() = load(TikTokFeedKind.Trending) {
        // Best-effort trending; re-ranked locally would go here (kept simple: page order for now).
        source.trending()
    }

    fun loadUser(handle: String) = load(TikTokFeedKind.User) { source.userVideos(handle) }
    fun loadHashtag(tag: String) = load(TikTokFeedKind.Hashtag) { source.hashtagVideos(tag) }
    fun loadSearch(query: String) = load(TikTokFeedKind.Search) { source.search(query) }

    /**
     * Resolves a pasted/shared video LINK to a single playable video through the [ResolverEngine]
     * (Round 25): TikTok → tikwm no-watermark; Facebook Reels / Instagram / X / other public sites →
     * the cobalt-style server-side engine (with an Open-Graph scrape fallback). Shows it as a
     * one-item feed and remembers it in the External Reels tab.
     *
     * **This path reports WHY a link failed, and that is a fix, not a tidy-up.** It was the last
     * caller of the legacy [ResolverEngine.resolve], which collapses every outcome to `null` — a
     * dead instance, a timeout, an unknown code and a genuinely private video alike — and it printed
     * one fixed sentence naming "private" for all of them. So the exact defect [ResolveOutcome]'s
     * KDoc records as fixed in v1.11.9 was still shipping here, on the paste box, telling the owner
     * their PUBLIC Facebook and Instagram videos were private on evidence the app never had.
     * [resolveFailureMessageWithInstanceHint] now carries the resolver's own diagnosis, and only a
     * [ResolveFailure.LoginRequired] answer is allowed to say "private".
     */
    fun resolveLink(url: String) {
        _feedKind.value = TikTokFeedKind.Search
        _uiState.value = TikTokUiState.Loading
        viewModelScope.launch {
            val outcome = runCatching { resolver.resolveDetailed(url) }.getOrElse {
                ResolveOutcome.Failed(ResolveFailure.Temporary, it.javaClass.simpleName)
            }
            _uiState.value = when (outcome) {
                is ResolveOutcome.Resolved -> {
                    // Every successfully pulled link is remembered in the External Reels tab.
                    importedStore.add(outcome.video)
                    TikTokUiState.Content(listOf(outcome.video))
                }
                is ResolveOutcome.Failed -> TikTokUiState.Empty(
                    UiText.Raw(resolveFailureMessageWithInstanceHint(outcome.reason, mediaSourceFor(url).label)),
                )
            }
        }
    }

    fun showFavorites() {
        _feedKind.value = TikTokFeedKind.Favorites
        viewModelScope.launch {
            val favs = favoritesStore.favorites.first()
            _uiState.value = if (favs.isEmpty()) {
                TikTokUiState.Empty(UiText.res(R.string.tiktok_empty_favorites))
            } else {
                TikTokUiState.Content(favs)
            }
        }
    }

    /** The Reels tab (Round 25): every external video pulled in by pasting/sharing a link, newest first. */
    fun showImported() {
        _feedKind.value = TikTokFeedKind.Imported
        viewModelScope.launch {
            val videos = importedStore.imported.first()
            _uiState.value = if (videos.isEmpty()) {
                TikTokUiState.Empty(
                    UiText.res(R.string.tiktok_empty_links),
                )
            } else {
                TikTokUiState.Content(videos)
            }
        }
    }

    private fun load(kind: TikTokFeedKind, fetch: suspend () -> TikTokListResult) {
        _feedKind.value = kind
        _uiState.value = TikTokUiState.Loading
        viewModelScope.launch {
            val result = runCatching { fetch() }
                .getOrElse { TikTokListResult(emptyList(), it.message ?: "unexpected error") }
            _uiState.value = when {
                result.videos.isNotEmpty() -> TikTokUiState.Content(result.videos)
                // Round 14: a failure now says WHY (rate limit / blocked network / resolver error)
                // instead of a silent empty feed — that silence was the "search not working" report.
                // Round 23: the reason is now translated into something actionable rather than one
                // fixed sentence that blamed the user's network for the resolver's bot protection.
                result.failure != null -> TikTokUiState.Error(UiText.Raw(tikTokFailureMessage(result.failure)))
                else -> TikTokUiState.Empty(
                    UiText.res(R.string.tiktok_empty_no_results),
                )
            }
        }
    }

    fun toggleFavorite(video: TikTokVideo) {
        viewModelScope.launch { favoritesStore.toggle(video) }
    }

    /** Downloads the video's mp4 to the gallery via the shared direct-file download path. */
    fun download(video: TikTokVideo) {
        val title = buildString {
            append("TikTok")
            if (video.author.isNotBlank()) append(" @${video.author}")
        }
        downloadManager.enqueueDirectDownload(video.playUrl, title)
    }
}

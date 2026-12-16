package com.nourtube.app.feature.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.core.common.AppResult
import com.nourtube.app.core.model.Video
import com.nourtube.app.core.model.withoutPlaceholders
import com.nourtube.app.extractor.api.ContentSource
import com.nourtube.app.library.api.HiddenContentRepository
import com.nourtube.app.library.api.KidsModeSettings
import com.nourtube.app.library.api.SearchHistoryRepository
import com.nourtube.app.library.api.SubscriptionsRepository
import com.nourtube.app.library.api.WatchHistoryRepository
import com.nourtube.app.library.api.WatchProgressStore
import com.nourtube.app.library.api.WatchedVideosRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * How many videos the "From your subscriptions" section shows at once.
 *
 * v1.11.8 removed the two constants that used to sit here (`MAX_SUBSCRIBED_CHANNELS = 15` and
 * `SUBSCRIPTIONS_RECENT_POOL = 45`). Home no longer runs its own channel fetch at all -- it takes a
 * prefix of the shared 48-hour feed, which covers every subscribed channel rather than the 15
 * most recently subscribed.
 */
private const val MAX_SUBSCRIPTIONS_SECTION_VIDEOS = 15

/**
 * Cap on per-session channel fetches when backfilling subscription avatars (NourTube2): enough to
 * cover the channels the feed didn't, without turning one Home open into dozens of network calls.
 */
private const val MAX_AVATAR_CHANNEL_FETCHES = 8

/** Cap on how many interest keywords drive the "For you" ranking (Round 6 Task 8) -- enough to cover a user's top topics without long-tail noise. */
private const val MAX_INTEREST_KEYWORDS = 15

/**
 * Round 24: the YouTube-style filter chips on Home. ALL is the default two-section feed; NEW shows
 * the newest subscription uploads; DOWNLOADS is handled by the screen (navigates to the Downloads
 * page); the rest run a category search and re-rank it by the user's interests + subscriptions.
 */
enum class HomeFilter { ALL, CONTINUE, NEW, LIVE, PODCASTS, FOOTBALL, RELIGIOUS, DOWNLOADS, LIBRARY, SUBS }

/**
 * The Home chips a child may use (v1.14.0). Everything absent is refused by [BrowseViewModel.selectFilter].
 *
 * ALL and NEW are built from the kids-filtered subscriptions feed. CONTINUE is local watch history,
 * which is allowed **only because its result is itself run through the kids allowlist** -- the
 * history predates Kids Mode and will contain the parent's own viewing otherwise.
 *
 * DOWNLOADS is deliberately **not** here: it navigates to a library of files saved before the mode
 * existed, which no channel filter on this screen governs.
 */
private val KIDS_SAFE_HOME_FILTERS = setOf(HomeFilter.ALL, HomeFilter.NEW, HomeFilter.CONTINUE, HomeFilter.LIBRARY, HomeFilter.SUBS)

/** The search query each category chip runs (bilingual terms so it works for Arabic + English content). */
internal fun homeFilterQuery(filter: HomeFilter): String = when (filter) {
    HomeFilter.LIVE -> "بث مباشر live"
    HomeFilter.PODCASTS -> "بودكاست podcast"
    HomeFilter.FOOTBALL -> "كرة القدم مباراة football"
    HomeFilter.RELIGIOUS -> "قرآن خطبة محاضرة اسلامية"
    else -> ""
}

/**
 * Home tab's view model: a personalized, two-section feed.
 *
 * "From your subscriptions" is, since v1.11.8, a prefix of the shared 48-hour feed held by
 * [SubscriptionsFeedRefresher] -- the same cached, channel-ordered, unwatched-only list the
 * Subscriptions page shows. Home used to run its own fetch across the 15 most-recently-subscribed
 * channels and draw from it at random; it now covers *every* subscribed channel, applies the user's
 * manual channel ordering, and costs no network of its own when the shared cache is fresh.
 * "Trending" is the existing [ContentSource.fetchHome] feed, which *can* fail outright
 * (all of its categories failing) -- that's still surfaced via [errorMessage], preserving this
 * screen's original loading/error convention (a plain nullable message, no dedicated loading
 * state -- see the original single-section version this replaces).
 *
 * Both sections drop any video whose id is in [HiddenContentRepository.hiddenVideoIds] or whose
 * [Video.channelId] is in [HiddenContentRepository.hiddenChannelIds] -- applied as a final filter
 * over each section's already-assembled/capped list, not baked into the assembly itself, so a
 * hidden video never "frees up a slot" for another one to replace it within, e.g., a channel's
 * per-channel cap.
 *
 * The bell-dot's newest-upload timestamp is now recorded once by [SubscriptionsFeedRefresher] on
 * behalf of all three subscription-backed screens, rather than by each of them separately.
 */
@HiltViewModel
class BrowseViewModel @Inject constructor(
    private val contentSource: ContentSource,
    private val subscriptionsRepository: SubscriptionsRepository,
    private val hiddenContentRepository: HiddenContentRepository,
    private val feedRefresher: SubscriptionsFeedRefresher,
    private val watchedVideosRepository: WatchedVideosRepository,
    private val watchHistoryRepository: WatchHistoryRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val watchProgressStore: WatchProgressStore,
    private val kidsModeSettings: KidsModeSettings,
) : ViewModel() {

    /**
     * YouTube Kids Mode (v1.14.0), for [BrowseScreen] to hide what a child must not reach.
     *
     * Home is two sections plus a chip row, and only the *first* section is built from
     * subscriptions. "From your subscriptions" is filtered upstream in
     * [SubscriptionsFeedRefresher.feed] and needs nothing here -- but Trending/"For you" comes from
     * `ContentSource.fetchHome()`, which is general YouTube with no channel restriction whatsoever,
     * and the category chips run open-ended searches. Both are suppressed below while the mode is
     * on, because a kids feed with a general trending shelf underneath it is not a kids feed.
     */
    val kidsMode: StateFlow<Boolean> = kidsModeSettings.kidsModeEnabled
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, false)

    /** Home header: subscribed channels, shown as red-ringed circles. */
    val homeChannels: StateFlow<List<com.nourtube.app.library.api.SubscribedChannel>> =
        subscriptionsRepository.subscriptions
            .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    /** Home header: started-but-unfinished videos with their watched fraction (0..1). */
    val continueItems: StateFlow<List<Pair<Video, Float>>> =
        combine(watchHistoryRepository.history, watchProgressStore.progress) { history, positions ->
            history.map { it.video }
                .filter { it.id in positions.keys && it.durationSeconds > 0 }
                .distinctBy { it.id }
                .take(12)
                .map { v ->
                    val frac = ((positions[v.id] ?: 0L).toFloat() / (v.durationSeconds * 1000f)).coerceIn(0.03f, 1f)
                    v to frac
                }
        }.stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList())

    private val _subscriptionsVideos = MutableStateFlow<List<Video>>(emptyList())
    val subscriptionsVideos: StateFlow<List<Video>> = _subscriptionsVideos.asStateFlow()

    /**
     * The **New** category (v1.11.9): the unwatched last 48 hours from subscribed channels, in the
     * user's channel order. What the [HomeFilter.NEW] chip shows.
     *
     * Uncapped, unlike [subscriptionsVideos] -- the chip is a dedicated destination for "show me
     * everything recent", so taking a prefix of it would defeat its purpose. Derived from the same
     * cached feed, so it costs no network.
     */
    private val _newCategoryVideos = MutableStateFlow<List<Video>>(emptyList())
    val newCategoryVideos: StateFlow<List<Video>> = _newCategoryVideos.asStateFlow()

    private val _trendingVideos = MutableStateFlow<List<Video>>(emptyList())
    val trendingVideos: StateFlow<List<Video>> = _trendingVideos.asStateFlow()

    /**
     * Whether the "Trending" section is currently being re-ranked by the user's interests (Round 6
     * Task 8) -- `true` once there's any watch/search/subscription signal to personalize by, which
     * [BrowseScreen] uses to relabel the section "For you" (and `false`, showing "Trending", for a
     * brand-new user with no signals yet). See [ForYouRanking].
     */
    private val _isTrendingPersonalized = MutableStateFlow(false)
    val isTrendingPersonalized: StateFlow<Boolean> = _isTrendingPersonalized.asStateFlow()

    /**
     * Set to a user-facing message when [ContentSource.fetchHome] fails outright (no internet,
     * YouTube extraction breaking, rate-limiting, etc.), `null` otherwise. A per-channel failure
     * in the subscriptions section never sets this -- see the class-level doc.
     */
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    /**
     * True from the moment [refresh] is called (a pull-to-refresh gesture on [BrowseScreen])
     * until the re-fetch it triggers lands -- drives that screen's `PullToRefreshBox` spinner.
     * Never true for the automatic initial load, only for an explicit [refresh] call.
     */
    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    // Round 24: the selected Home filter chip + the videos it produces (for non-ALL/DOWNLOADS chips).
    private val _selectedFilter = MutableStateFlow(HomeFilter.ALL)
    val selectedFilter: StateFlow<HomeFilter> = _selectedFilter.asStateFlow()

    private val _filterVideos = MutableStateFlow<List<Video>>(emptyList())
    val filterVideos: StateFlow<List<Video>> = _filterVideos.asStateFlow()

    private val _isFilterLoading = MutableStateFlow(false)
    val isFilterLoading: StateFlow<Boolean> = _isFilterLoading.asStateFlow()

    /** Latest personalization signals, snapshotted from the main combine so [selectFilter] can rank. */
    @Volatile
    private var latestSignals = ForYouSignals(emptyList(), emptySet(), emptySet())
    private var filterJob: Job? = null

    /**
     * Bumped by [refresh] to force both [homeResultFlow] and the subscriptions feed below to
     * re-fetch. `combine()`'s other upstream flows only emit reactively on a genuine change
     * (`hiddenContentRepository`'s flows) or when the subscription list itself changes -- neither
     * of which a pull-to-refresh gesture causes on its own, so this is what actually retriggers
     * the fetch. Also serves as the initial-load trigger (its starting value 0), replacing the
     * previous single-shot `flow { emit(...) }` wrapper.
     */
    private val refreshSignal = MutableStateFlow(0)

    init {
        // v1.14.0: in Kids Mode the general Home feed is not fetched at all -- not fetched and
        // then hidden, not fetched and then filtered. There is no allowlist that makes YouTube's
        // trending shelf child-safe, and a request that is never sent cannot leak through a later
        // mistake. Home is left showing only the (already kids-filtered) subscriptions block.
        val homeResultFlow = combine(refreshSignal, kidsModeSettings.kidsModeEnabled) { _, kids -> kids }
            .map { kids -> if (kids) AppResult.Success(emptyList()) else contentSource.fetchHome() }
        // v1.11.8: Home no longer runs its own 15-channel fetch. It reads the same cached, ordered,
        // 48-hour feed the Subscriptions page shows, minus anything already watched -- one source of
        // truth, one network cost shared between the two screens, and the user's channel ordering
        // applied on Home too, as they asked.
        // v1.11.9: the section narrows to 24 hours, matching the Subscriptions page's main feed.
        // The 24-to-48-hour band is not lost -- it is what the NEW filter chip now shows.
        val subscriptionsFeedFlow = combine(
            feedRefresher.feed,
            watchedVideosRepository.watchedIds,
        ) { feed, watchedIds ->
            val now = System.currentTimeMillis()
            val unwatched = feed.filterNot { it.id in watchedIds }
            _newCategoryVideos.value = newCategoryWindow(unwatched, now).withoutPlaceholders()
            recencyShuffledFeed(subscriptionsWindow(unwatched, now))
        }

        // The "For you" signals (interest keywords + subscribed-channel ids), recomputed whenever any
        // signal source changes (a new watch, a new search, a subscribe/unsubscribe). No network --
        // all local repos -- so it re-ranks reactively without a refresh. Empty for a brand-new user.
        val forYouSignalsFlow = combine(
            watchHistoryRepository.history,
            searchHistoryRepository.history,
            subscriptionsRepository.subscriptions,
        ) { watchHistory, searchQueries, subscriptions ->
            ForYouSignals(
                keywords = extractInterestKeywords(
                    watchTitles = watchHistory.map { it.video.title },
                    watchChannels = watchHistory.map { it.video.channelName },
                    searchQueries = searchQueries,
                    subscribedChannelNames = subscriptions.map { it.name },
                    max = MAX_INTEREST_KEYWORDS,
                ),
                subscribedChannelIds = subscriptions.map { it.channelId }.toSet(),
                // Already-watched videos are sunk to the bottom of "For you" (A1/A5) so Home stops
                // replaying videos the user has already seen many times.
                watchedVideoIds = watchHistory.map { it.video.id }.toSet(),
            )
        }

        // First construction is also a Home open: warm the shared feed if it's stale. Separate from
        // autoRefresh() so it does not also re-trigger the trending fetch, which the refreshSignal's
        // initial value of 0 has already started.
        viewModelScope.launch { feedRefresher.refreshIfStale() }

        viewModelScope.launch { backfillSubscriptionAvatars() }

        viewModelScope.launch {
            combine(
                homeResultFlow,
                subscriptionsFeedFlow,
                hiddenContentRepository.hiddenVideoIds,
                hiddenContentRepository.hiddenChannelIds,
                forYouSignalsFlow,
            ) { homeResult, subscriptionsFeed, hiddenVideoIds, hiddenChannelIds, signals ->
                latestSignals = signals // Round 24: keep for the filter-chip ranking.
                fun isVisible(video: Video) =
                    video.id !in hiddenVideoIds && (video.channelId == null || video.channelId !in hiddenChannelIds)

                // Top block: newest uploads from subscribed channels (A1) -- already newest-first.
                val subscriptionsVideos = subscriptionsFeed.filter(::isVisible)
                _subscriptionsVideos.value = subscriptionsVideos.withoutPlaceholders()
                val subscriptionsFeedIds = subscriptionsVideos.mapTo(HashSet()) { it.id }
                when (homeResult) {
                    is AppResult.Success -> {
                        // "For you" (A1 + Round 6 Task 8): drop hidden content and anything already
                        // shown in the subscriptions block above (no duplicates), then rank with
                        // subscribed channels prioritized and interest keywords floating matches up.
                        // A no-op when there are no signals, so a fresh user still sees plain trending.
                        val forYouCandidates = homeResult.value
                            .filter(::isVisible)
                            .filter { it.id !in subscriptionsFeedIds }
                        _trendingVideos.value = rankByInterest(forYouCandidates, signals.keywords, signals.subscribedChannelIds, signals.watchedVideoIds).withoutPlaceholders()
                        _isTrendingPersonalized.value = signals.keywords.isNotEmpty() || signals.subscribedChannelIds.isNotEmpty()
                        _errorMessage.value = null
                    }
                    is AppResult.Failure -> {
                        _trendingVideos.value = emptyList()
                        _isTrendingPersonalized.value = false
                        _errorMessage.value = homeResult.error.message
                    }
                }
                _isRefreshing.value = false
            }.collect {}
        }
    }

    /**
     * Round 24: switch the Home filter chip. ALL/DOWNLOADS produce no filter list here (ALL shows
     * the normal two-section feed; DOWNLOADS is a navigation the screen handles). NEW mirrors the
     * newest-subscriptions block; the category chips run a search re-ranked by the user's interests
     * + subscriptions, so the results lean toward channels/topics the user cares about.
     */
    fun selectFilter(filter: HomeFilter) {
        // v1.14.0: the category chips (LIVE/PODCASTS/FOOTBALL/RELIGIOUS) are `contentSource.search`
        // calls against all of YouTube, so in Kids Mode they are refused here as well as hidden by
        // the screen. Hiding a control is a UI decision that a restored state, a rotation or a
        // future caller can undo; refusing it in the view model cannot be bypassed that way.
        // CONTINUE, NEW and the subscriptions feed stay available -- they are built from the
        // already-filtered kids feed and local history, never from a search.
        if (kidsMode.value && filter !in KIDS_SAFE_HOME_FILTERS) {
            _selectedFilter.value = HomeFilter.ALL
            _filterVideos.value = emptyList()
            _isFilterLoading.value = false
            return
        }
        _selectedFilter.value = filter
        filterJob?.cancel()
        _isFilterLoading.value = false
        when (filter) {
            HomeFilter.ALL, HomeFilter.DOWNLOADS, HomeFilter.LIBRARY, HomeFilter.SUBS -> _filterVideos.value = emptyList()
            // v1.11.9: NEW is now the 48-hour category rather than a copy of the 24-hour Home
            // block -- a chip called "New" that showed exactly what was already above it was doing
            // no work. Hidden content is still filtered, matching the main sections.
            HomeFilter.NEW -> _filterVideos.value = _newCategoryVideos.value.withoutPlaceholders()
            // Round 21: "Continue watching" — videos the user started but hasn't finished. Purely
            // local: watch-history videos (newest first) whose id still has a saved resume position
            // (finished videos are cleared from the store, so every remaining id is resumable).
            HomeFilter.CONTINUE -> {
                _isFilterLoading.value = true
                filterJob = viewModelScope.launch {
                    val positions = watchProgressStore.progress.first()
                    val history = watchHistoryRepository.history.first()
                    val resumable = history.map { it.video }.filter { it.id in positions.keys }
                    // Watch history is older than Kids Mode and holds whatever the parent watched,
                    // so "Continue watching" is filtered by the same allowlist as the feed. Without
                    // this, the one chip built from local state would be the way past the mode.
                    _filterVideos.value = kidsFilteredFeed(
                        resumable,
                        kidsMode.value,
                        allowedKidsChannelIds(kidsModeSettings.disabledChannelIds.first()),
                    )
                    _isFilterLoading.value = false
                }
            }
            else -> {
                _isFilterLoading.value = true
                filterJob = viewModelScope.launch {
                    val result = runCatching { contentSource.search(homeFilterQuery(filter)) }.getOrNull()
                    val videos = (result as? AppResult.Success)?.value.orEmpty()
                    val signals = latestSignals
                    _filterVideos.value = rankByInterest(
                        videos, signals.keywords, signals.subscribedChannelIds, signals.watchedVideoIds,
                    )
                    _isFilterLoading.value = false
                }
            }
        }
    }

    /** Pull-to-refresh: re-fetches both sections from scratch, with the spinner. See [refreshSignal]'s doc. */
    fun refresh() {
        _isRefreshing.value = true
        refreshSignal.value += 1
    }

    /**
     * NourTube2 (owner request): the Home channel circles should show each channel's real profile
     * picture, fetched once and kept steady, not a letter. Imported/seeded subscriptions are
     * stored with a blank avatarUrl (the Takeout/seed formats carry no image), so blanks are
     * backfilled here from data Home already has -- the shared feed's per-video channelAvatarUrl
     * -- and, for channels the feed doesn't cover, a bounded number of fetchChannel calls per
     * session. A stored URL is also refreshed when the feed shows a different non-blank one (the
     * channel changed its picture). Coil disk-caches images by URL, so a filled avatar costs no
     * repeat network on redraw.
     */
    private suspend fun backfillSubscriptionAvatars() {
        val subscriptions = subscriptionsRepository.subscriptions.first()
        if (subscriptions.isEmpty()) return
        val feedVideos = runCatching { feedRefresher.feed.first() }.getOrDefault(emptyList())
        val avatarByChannel = HashMap<String, String>()
        for (video in feedVideos + _trendingVideos.value) {
            val channelId = video.channelId ?: continue
            val avatar = video.channelAvatarUrl ?: continue
            if (avatar.isNotBlank() && !avatarByChannel.containsKey(channelId)) {
                avatarByChannel[channelId] = avatar
            }
        }
        val stillBlank = mutableListOf<com.nourtube.app.library.api.SubscribedChannel>()
        for (sub in subscriptions) {
            val fromFeed = avatarByChannel[sub.channelId]
            when {
                fromFeed != null && fromFeed != sub.avatarUrl ->
                    // subscribe() is idempotent-by-channelId; the copy keeps name and
                    // subscribedAtMillis, so the list order is untouched.
                    subscriptionsRepository.subscribe(sub.copy(avatarUrl = fromFeed))
                sub.avatarUrl.isBlank() -> stillBlank.add(sub)
            }
        }
        var fetched = 0
        for (sub in stillBlank) {
            if (fetched >= MAX_AVATAR_CHANNEL_FETCHES) break
            fetched++
            val avatar = (runCatching { contentSource.fetchChannel(sub.channelId) }.getOrNull()
                as? AppResult.Success)?.value?.channel?.avatarUrl
            if (!avatar.isNullOrBlank()) {
                subscriptionsRepository.subscribe(sub.copy(avatarUrl = avatar))
            }
        }
    }

    /**
     * Silent re-fetch + re-rank (no pull spinner) -- called every time Home is entered/resumed (N4:
     * returning from another tab, coming back to the app), so the feed (especially new subscribed-
     * channel uploads) is always fresh and re-ranked, never a stale cached list.
     */
    /**
     * Re-entering Home. Trending is re-fetched unconditionally (it has no cache); the subscriptions
     * half is shared and cached, so it re-fetches only when actually stale -- see
     * [SubscriptionsFeedRefresher] for why an unconditional fetch per screen entry is expensive.
     */
    fun autoRefresh() {
        refreshSignal.value += 1
        viewModelScope.launch { feedRefresher.refreshIfStale() }
    }

}

/**
 * The shown "From your subscriptions" list: the first [MAX_SUBSCRIPTIONS_SECTION_VIDEOS] of [pool],
 * which arrives already ordered.
 *
 * **v1.11.8 — this no longer re-sorts.** [pool] is now the shared 48-hour feed, ordered by the
 * user's own channel ordering and then by recency (see `orderFeed`). Re-sorting by recency here
 * would throw that ordering away, and the owner asked for their channel order to apply on Home as
 * well as on Subscriptions. Taking a prefix is therefore the whole operation.
 *
 * **Round 23 history, kept so it isn't reintroduced:** this once shuffled, drawing at random from a
 * recent pool so the section would visibly change on every refresh. The cost was that the newest
 * upload was rarely at the top and could be missing entirely, which is not what someone checking
 * for new uploads wants.
 *
 * Pure, so the selection is directly testable. The [random] parameter is retained only so existing
 * callers/tests compile; it is deliberately unused.
 */
internal fun recencyShuffledFeed(
    pool: List<Video>,
    @Suppress("UNUSED_PARAMETER") random: kotlin.random.Random = kotlin.random.Random.Default,
): List<Video> = pool.take(MAX_SUBSCRIPTIONS_SECTION_VIDEOS)

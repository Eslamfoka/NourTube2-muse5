package com.nourtube.app.football

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvCatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import com.nourtube.app.core.ui.text.UiText
import com.nourtube.app.R

/** Which slice of the schedule is showing. */
enum class MatchFilter { Live, Today, Upcoming }

sealed interface FootballUiState {
    data object Loading : FootballUiState

    /** [reason] is shown to the user — an empty screen with no explanation reads as broken. */
    /** [reason] is a [UiText] so the empty screen follows the app language — see `UiText`. */
    data class Empty(val reason: UiText) : FootballUiState

    /**
     * [sections] is the FotMob-style per-league grouping (v1.11.11); [matches] is the same fixtures
     * flat, kept so existing callers and tests are unaffected.
     */
    data class Content(
        val matches: List<FootballMatch>,
        val sections: List<LeagueSection> = emptyList(),
    ) : FootballUiState
}

/** How often live scores refresh while the user is actually looking at the Live tab. */
private const val LIVE_REFRESH_MS = 30_000L

/** How many days ahead "Upcoming" covers. */
private const val UPCOMING_DAYS = 7

/**
 * Backs the football schedule + live scores screen.
 *
 * Live polling runs ONLY while [filter] is [MatchFilter.Live] and the screen is on — started by
 * [startLivePolling] and cancelled by [stopLivePolling] from the composable's lifecycle. The API key
 * is baked into a sideloaded APK, so every install shares one quota; a poll that keeps running in
 * the background, or across all three tabs, would spend it on nothing anyone is reading.
 */
@HiltViewModel
class FootballViewModel @Inject constructor(
    private val repository: FootballRepository,
    private val followStore: FootballFollowStore,
    private val catalogRepository: IptvCatalogRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow<FootballUiState>(FootballUiState.Loading)
    val uiState: StateFlow<FootballUiState> = _uiState.asStateFlow()

    private val _filter = MutableStateFlow(MatchFilter.Today)
    val filter: StateFlow<MatchFilter> = _filter.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    /** Null until a match is tapped; then the ranked channels to watch it on (possibly empty). */
    private val _channelPicker = MutableStateFlow<ChannelPicker?>(null)
    val channelPicker: StateFlow<ChannelPicker?> = _channelPicker.asStateFlow()

    data class ChannelPicker(val match: FootballMatch, val suggestions: List<ChannelSuggestion>)

    /** Whether live scores are possible at all — the UI says so plainly rather than showing nothing. */
    val hasLiveScoreKey: Boolean get() = repository.hasLiveScoreKey()

    val followedTeams: Set<String> get() = followStore.followedTeams
    val followedCompetitions: Set<String> get() = followStore.followedCompetitions

    private var allMatches: List<FootballMatch> = emptyList()

    /** Everything the feed returned, followed or not — needed to explain an empty screen honestly. */
    private var feedTotal: Int = 0
    private var loadJob: Job? = null
    private var livePollJob: Job? = null

    /**
     * "Show everything the feed has, not just what I follow." Off by default, but the escape hatch
     * matters on the free key, where the feed carries so little that the follow filter legitimately
     * leaves nothing — an empty screen with no way to look behind it reads as a broken feature.
     */
    private val _showAll = MutableStateFlow(false)
    val showAll: StateFlow<Boolean> = _showAll.asStateFlow()

    fun toggleShowAll() {
        _showAll.value = !_showAll.value
        applyFilter()
    }

    // ---- v1.11.11: FotMob-style date browsing --------------------------------------------------

    private val _selectedDate = MutableStateFlow(LocalDate.now())

    /** Which day the strip is showing. Changing it costs at most ONE request (then it is cached). */
    val selectedDate: StateFlow<LocalDate> = _selectedDate.asStateFlow()

    /** The date strip itself: a week back, a fortnight forward. */
    val dayTabs: List<MatchDayTab> get() = matchDayTabs(LocalDate.now())

    /** Remaining daily API allowance, once known — the free plan is 100/day and users can't see it. */
    private val _quotaRemaining = MutableStateFlow<Int?>(null)
    val quotaRemaining: StateFlow<Int?> = _quotaRemaining.asStateFlow()

    /**
     * Shows [date] and fetches it if it isn't cached.
     *
     * Deliberately fetches **one day**, not a week. The previous `upcoming(7)` load spent EIGHT of
     * the 100 daily requests on every refresh, most of them on days nobody was looking at; browsing
     * a day at a time is both what the date strip needs and what keeps the quota alive.
     */
    fun selectDate(date: LocalDate) {
        if (_selectedDate.value == date && _uiState.value is FootballUiState.Content) return
        _selectedDate.value = date
        refresh()
    }

    init {
        refresh()
    }

    fun selectFilter(filter: MatchFilter) {
        _filter.value = filter
        applyFilter()
        if (filter == MatchFilter.Live) startLivePolling() else stopLivePolling()
    }

    fun refresh() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _isRefreshing.value = true
            val date = _selectedDate.value
            val day = runCatching { repository.fixturesOn(date) }.getOrDefault(emptyList())
            // Only merge live scores when the day on screen could actually have any -- a past or
            // future date cannot, and the live call is a request like any other.
            val merged = if (date == LocalDate.now()) {
                val live = runCatching { repository.liveScores() }.getOrDefault(emptyList())
                mergeLive(day, live)
            } else {
                day
            }
            allMatches = merged.sortedBy { it.kickoffUtc ?: Instant.MAX }
            feedTotal = allMatches.size
            _isRefreshing.value = false
            applyFilter()
            // Cheap and useful: one status call tells the user how much of the day's allowance is
            // left, instead of the feature silently going dark at request 101.
            _quotaRemaining.value = runCatching { repository.quotaRemaining() }.getOrNull()
        }
    }

    fun toggleTeam(team: String) {
        followStore.toggleTeam(team)
        refresh()
    }

    fun toggleCompetition(id: String) {
        followStore.toggleCompetition(id)
        refresh()
    }

    /**
     * Refreshes live scores on a timer while the Live tab is open. Cancels any previous loop so
     * flipping tabs can't leave two running.
     */
    fun startLivePolling() {
        if (!repository.hasLiveScoreKey()) return
        livePollJob?.cancel()
        livePollJob = viewModelScope.launch {
            while (true) {
                delay(LIVE_REFRESH_MS)
                val live = runCatching { repository.liveScores() }.getOrDefault(emptyList())
                if (live.isNotEmpty()) {
                    allMatches = mergeLive(allMatches, live)
                    applyFilter()
                }
            }
        }
    }

    fun stopLivePolling() {
        livePollJob?.cancel()
        livePollJob = null
    }

    /**
     * Tapping a match asks "where can I watch this?" and ranks the user's own live channels. The
     * suggestion list can legitimately be empty — the sheet then says so instead of guessing.
     */
    fun onMatchTapped(match: FootballMatch) {
        viewModelScope.launch {
            val channels = runCatching { catalogRepository.liveCatalog().channels }.getOrDefault(emptyList())
            val suggestions = findMatchChannels(
                match,
                channels.map { ChannelCandidate(it.streamId, it.name) },
            )
            _channelPicker.value = ChannelPicker(match, suggestions)
        }
    }

    fun dismissChannelPicker() {
        _channelPicker.value = null
    }

    private fun applyFilter() {
        val teams = followStore.followedTeams
        val competitions = followStore.followedCompetitions
        val source = if (_showAll.value) {
            allMatches
        } else {
            allMatches.filter {
                matchesFollow(it.homeTeam, it.awayTeam, it.league, teams, competitions, it.leagueId)
            }
        }
        // v1.11.11: the list is already scoped to the selected day, so Today/Upcoming no longer
        // filter by date -- doing so would empty the screen the moment the user picked any other
        // day. Live still narrows to matches actually being played.
        val filtered = when (_filter.value) {
            MatchFilter.Live -> source.filter {
                it.status == MatchStatus.Live || it.status == MatchStatus.HalfTime
            }
            MatchFilter.Today, MatchFilter.Upcoming -> source
        }
        _uiState.value = if (filtered.isEmpty()) {
            FootballUiState.Empty(emptyReason(_filter.value))
        } else {
            FootballUiState.Content(
                matches = filtered,
                sections = groupByLeague(filtered, followStore.followedCompetitions),
            )
        }
    }

    /**
     * Why the list is empty, in the user's terms.
     *
     * The distinction that matters most (v1.9.7, after measuring the free tier): when the feed
     * itself returned almost nothing, say THAT. The earlier wording — "no matches for the teams and
     * competitions you follow" — blamed the user's follow list for a data-source limit, sending
     * them to fiddle with a setting that was never the problem. The free key returns roughly three
     * events a DAY worldwide; on it, an empty screen is the normal case, not a misconfiguration.
     */
    private fun emptyReason(filter: MatchFilter): UiText {
        val starved = feedTotal <= FREE_TIER_SUSPICIOUS_TOTAL && !repository.hasLiveScoreKey()
        val quota = _quotaRemaining.value
        return when {
            // v1.11.11: the likeliest cause of a suddenly-empty screen on a working key is now the
            // 100-a-day ceiling, and it recovers by itself at midnight UTC. Saying so beats letting
            // the user conclude the feature is broken.
            quota != null && quota <= 0 ->
                UiText.res(R.string.fb_quota_used)
            starved ->
                UiText.res(R.string.fb_sportsdb_limited)
            filter == MatchFilter.Live && !repository.hasLiveScoreKey() ->
                UiText.res(R.string.fb_live_needs_key)
            filter == MatchFilter.Live -> UiText.res(R.string.fb_no_live_now)
            _showAll.value -> UiText.res(R.string.fb_no_matches_day)
            else ->
                UiText.res(R.string.fb_no_followed_matches)
        }
    }

    private companion object {
        /**
         * Below this many fixtures across a whole week, the feed — not the filter — is the problem.
         * The free key measured at 3 events/day worldwide, so a real week should be far above this.
         */
        const val FREE_TIER_SUSPICIOUS_TOTAL = 40
    }

    override fun onCleared() {
        stopLivePolling()
    }
}

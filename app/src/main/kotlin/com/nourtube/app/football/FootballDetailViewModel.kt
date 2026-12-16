package com.nourtube.app.football

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nourtube.app.iptv.IptvCatalogRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * What the match-detail pane knows (v1.11.11).
 *
 * Every part is independently nullable/empty because each comes from its own request against a
 * 100-a-day ceiling: a detail screen showing the score, the venue and the channel to watch it on,
 * but no league table, is genuinely useful. One that shows an error instead of the score because
 * the standings call failed is not.
 */
data class MatchDetail(
    val match: FootballMatch,
    val headToHead: List<FootballMatch> = emptyList(),
    val standings: List<StandingRow> = emptyList(),
    val channels: List<ChannelSuggestion> = emptyList(),
    val isLoading: Boolean = true,
    /**
     * Set when the API refused a section because of the plan rather than because there is no data.
     * Shown verbatim, so a blank table reads as "the free plan stops here", not "the app is broken".
     */
    val standingsNote: String? = null,
)

/** What the team pane knows. */
data class TeamDetail(
    val teamId: String,
    val teamName: String,
    val logoUrl: String?,
    val nextMatches: List<FootballMatch> = emptyList(),
    val recentMatches: List<FootballMatch> = emptyList(),
    val standings: List<StandingRow> = emptyList(),
    val isLoading: Boolean = true,
    val planNote: String? = null,
)

/**
 * Backs the match-detail and team panes.
 *
 * Separate from [FootballViewModel] so opening a match never disturbs the day list behind it, and so
 * the detail requests are made once per open rather than on every recomposition of the list.
 *
 * **Request budget per match opened: at most three** — head-to-head, standings, and the IPTV catalog
 * (which is local, not an API call). Both remote ones are cached for six hours by the repository, so
 * reopening the same match, or another match in the same league, costs nothing.
 */
@HiltViewModel
class FootballDetailViewModel @Inject constructor(
    private val repository: FootballRepository,
    private val catalogRepository: IptvCatalogRepository,
    private val followStore: FootballFollowStore,
) : ViewModel() {

    private val _matchDetail = MutableStateFlow<MatchDetail?>(null)
    val matchDetail: StateFlow<MatchDetail?> = _matchDetail.asStateFlow()

    private val _teamDetail = MutableStateFlow<TeamDetail?>(null)
    val teamDetail: StateFlow<TeamDetail?> = _teamDetail.asStateFlow()

    private var matchJob: Job? = null
    private var teamJob: Job? = null

    /** Whether [team] is followed, for the star in the team header. */
    fun isFollowed(team: String): Boolean = team in followStore.followedTeams

    fun toggleFollow(team: String) {
        followStore.toggleTeam(team)
        // Re-emit so the star updates; the store is not itself observable.
        _teamDetail.value = _teamDetail.value?.copy()
    }

    /**
     * Opens [match]. Renders the header immediately from what the list already knew, then fills in
     * the rest as each request lands — so the screen is never blank while the network runs.
     */
    fun openMatch(match: FootballMatch) {
        matchJob?.cancel()
        _matchDetail.value = MatchDetail(match = match, isLoading = true)
        matchJob = viewModelScope.launch {
            // The channel list first: it is LOCAL (the user's own Xtream catalog), so it costs no
            // API quota and is the single most valuable thing on this screen -- "which of MY
            // channels is this on" is the part no score app can do.
            val channels = runCatching {
                findMatchChannels(
                    match,
                    catalogRepository.liveCatalog().channels.map { ChannelCandidate(it.streamId, it.name) },
                )
            }.getOrDefault(emptyList())
            _matchDetail.value = _matchDetail.value?.copy(channels = channels)

            val h2h = if (match.homeTeamId != null && match.awayTeamId != null) {
                runCatching { repository.headToHead(match.homeTeamId, match.awayTeamId) }
                    .getOrDefault(FootballRepository.Detail(emptyList()))
            } else {
                FootballRepository.Detail(emptyList())
            }
            _matchDetail.value = _matchDetail.value?.copy(headToHead = h2h.value)

            val table = if (match.leagueId != null && match.season != null) {
                runCatching { repository.standings(match.leagueId, match.season) }
                    .getOrDefault(FootballRepository.Detail(emptyList()))
            } else {
                FootballRepository.Detail(emptyList())
            }
            _matchDetail.value = _matchDetail.value?.copy(
                standings = table.value,
                standingsNote = table.planNote,
                isLoading = false,
            )
        }
    }

    fun closeMatch() {
        matchJob?.cancel()
        _matchDetail.value = null
    }

    /**
     * Opens a team page. [leagueId]/[season] come from the match the user tapped through from, so
     * the table shown is the one that match belongs to rather than a guess at the team's "main"
     * competition.
     */
    fun openTeam(teamId: String, teamName: String, logoUrl: String?, leagueId: String?, season: Int?) {
        teamJob?.cancel()
        _teamDetail.value = TeamDetail(teamId = teamId, teamName = teamName, logoUrl = logoUrl, isLoading = true)
        teamJob = viewModelScope.launch {
            // ONE request for the whole season, split here into played and upcoming. `last`/`next`
            // are refused on free plans, so asking for them separately would cost two requests and
            // return nothing at all.
            val fixtures = if (season != null) {
                runCatching { repository.teamFixtures(teamId, season) }
                    .getOrDefault(FootballRepository.Detail(emptyList()))
            } else {
                FootballRepository.Detail(emptyList())
            }
            val played = fixtures.value.filter { it.hasScore }.take(5)
            val upcoming = fixtures.value
                .filterNot { it.hasScore }
                .sortedBy { it.kickoffUtc }
                .take(3)
            _teamDetail.value = _teamDetail.value?.copy(
                recentMatches = played,
                nextMatches = upcoming,
                planNote = fixtures.planNote,
            )

            val table = if (leagueId != null && season != null) {
                runCatching { repository.standings(leagueId, season) }
                    .getOrDefault(FootballRepository.Detail(emptyList()))
            } else {
                FootballRepository.Detail(emptyList())
            }
            _teamDetail.value = _teamDetail.value?.copy(
                standings = table.value,
                planNote = _teamDetail.value?.planNote ?: table.planNote,
                isLoading = false,
            )
        }
    }

    fun closeTeam() {
        teamJob?.cancel()
        _teamDetail.value = null
    }

    override fun onCleared() {
        matchJob?.cancel()
        teamJob?.cancel()
    }
}

package com.nourtube.app.football

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.iptv.IptvFrostedCard
import com.nourtube.app.iptv.IptvPalette
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R
import com.nourtube.app.core.ui.text.asString

/**
 * The FotMob-style date strip (v1.11.11): a week back, a fortnight forward, Yesterday/Today/Tomorrow
 * named rather than dated.
 *
 * Auto-scrolls so the selected day is visible, because "Today" sits in the middle of the range and
 * a strip that opened on "7 days ago" would look like the wrong data.
 */
@Composable
private fun DateStrip(
    tabs: List<MatchDayTab>,
    selected: java.time.LocalDate,
    onSelect: (java.time.LocalDate) -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val selectedIndex = tabs.indexOfFirst { it.date == selected }
    androidx.compose.runtime.LaunchedEffect(selectedIndex) {
        if (selectedIndex >= 0) listState.animateScrollToItem(maxOf(0, selectedIndex - 1))
    }
    LazyRow(
        state = listState,
        contentPadding = PaddingValues(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    ) {
        items(tabs, key = { it.date.toString() }) { tab ->
            val isSelected = tab.date == selected
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelect(tab.date) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = tab.label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = when {
                        isSelected -> Color.White
                        tab.isToday -> IptvPalette.AccentGold
                        else -> Color.White.copy(alpha = 0.55f)
                    },
                    maxLines = 1,
                )
                // The underline is the selection cue, matching the reference app's chrome.
                Box(
                    Modifier
                        .padding(top = 4.dp)
                        .height(2.dp)
                        .width(if (isSelected) 28.dp else 0.dp)
                        .background(IptvPalette.AccentRed, RoundedCornerShape(1.dp)),
                )
            }
        }
    }
}

/** A league section header: competition logo + "Country · Competition", as FotMob groups its day. */
@Composable
private fun LeagueHeader(section: LeagueSection) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!section.logoUrl.isNullOrBlank()) {
            AsyncImage(model = section.logoUrl, contentDescription = null, modifier = Modifier.size(20.dp))
        } else {
            Icon(Icons.Filled.SportsSoccer, null, tint = IptvPalette.AccentGold, modifier = Modifier.size(20.dp))
        }
        Text(
            section.league,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = IptvPalette.AccentGold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Live scores + schedule, FotMob-shaped since v1.11.11: a date strip (a week back, a fortnight
 * forward), matches grouped by competition with followed leagues first, and a match-detail pane
 * carrying head-to-head, the league table and the venue.
 *
 * Tapping a match asks "where do I watch this?" and offers the user's OWN channels ranked by
 * likelihood ([findMatchChannels]), which is the part a general score app can't do.
 *
 * [onOpenChannel] plays a channel; [onBrowseSports] is the honest fallback when no channel looks
 * like a match for the fixture.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FootballMatchesScreen(
    onOpenChannel: (streamId: String, name: String) -> Unit,
    onBrowseSports: () -> Unit,
    modifier: Modifier = Modifier,
    vm: FootballViewModel = hiltViewModel(),
) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val picker by vm.channelPicker.collectAsStateWithLifecycle()
    val selectedDate by vm.selectedDate.collectAsStateWithLifecycle()
    val quotaRemaining by vm.quotaRemaining.collectAsStateWithLifecycle()
    val detailVm: FootballDetailViewModel = hiltViewModel()
    val matchDetail by detailVm.matchDetail.collectAsStateWithLifecycle()
    val teamDetail by detailVm.teamDetail.collectAsStateWithLifecycle()

    // v1.11.11: match detail and team pages are panes over the list rather than global routes --
    // they are only ever reached from here, so the app's route table stays untouched.
    teamDetail?.let { team ->
        TeamDetailPane(
            detail = team,
            isFollowed = detailVm.isFollowed(team.teamName),
            onBack = detailVm::closeTeam,
            onToggleFollow = { detailVm.toggleFollow(team.teamName) },
            onOpenMatch = { detailVm.openMatch(it); detailVm.closeTeam() },
            modifier = modifier,
        )
        return
    }
    matchDetail?.let { detail ->
        MatchDetailPane(
            detail = detail,
            onBack = detailVm::closeMatch,
            onOpenChannel = onOpenChannel,
            onBrowseSports = onBrowseSports,
            onOpenTeam = { teamId, teamName, logoUrl ->
                detailVm.openTeam(teamId, teamName, logoUrl, detail.match.leagueId, detail.match.season)
            },
            modifier = modifier,
        )
        return
    }

    // Live polling costs quota on a key every install shares, so it runs only while this screen is
    // actually composed AND the Live tab is the one showing.
    DisposableEffect(filter) {
        if (filter == MatchFilter.Live) vm.startLivePolling()
        onDispose { vm.stopLivePolling() }
    }

    Column(modifier = modifier.fillMaxSize()) {
        FilterRow(
            selected = filter,
            isRefreshing = isRefreshing,
            onSelect = vm::selectFilter,
            onRefresh = vm::refresh,
        )
        DateStrip(
            tabs = vm.dayTabs,
            selected = selectedDate,
            onSelect = vm::selectDate,
        )
        val showAll by vm.showAll.collectAsStateWithLifecycle()
        CompetitionChips(
            followed = vm.followedCompetitions,
            onToggle = vm::toggleCompetition,
            showAll = showAll,
            onToggleShowAll = vm::toggleShowAll,
        )
        // The free plan is 100 requests a day and nothing else in the app can show how close the
        // user is. Only surfaced when it starts to matter, so it isn't permanent clutter.
        quotaRemaining?.takeIf { it in 1..15 }?.let { left ->
            Text(
                stringResource(R.string.fb_requests_left, left),
                style = MaterialTheme.typography.labelSmall,
                color = IptvPalette.AccentGold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 2.dp),
            )
        }

        when (val state = uiState) {
            is FootballUiState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = IptvPalette.AccentRed)
            }
            is FootballUiState.Empty -> EmptyState(state.reason.asString(), onRefresh = vm::refresh)
            // v1.11.11: grouped by league, FotMob-style, with followed competitions first. Tapping
            // a match now opens the detail pane (which carries the channel picker inside it) rather
            // than jumping straight to a channel sheet.
            is FootballUiState.Content -> LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                state.sections.forEach { section ->
                    item(key = "header-" + section.league) { LeagueHeader(section) }
                    items(section.matches, key = { it.id }) { match ->
                        MatchCard(match, onClick = { detailVm.openMatch(match) })
                    }
                }
            }
        }
    }

    picker?.let { current ->
        ModalBottomSheet(onDismissRequest = vm::dismissChannelPicker) {
            ChannelPickerSheet(
                picker = current,
                onOpenChannel = { id, name ->
                    vm.dismissChannelPicker()
                    onOpenChannel(id, name)
                },
                onBrowseSports = {
                    vm.dismissChannelPicker()
                    onBrowseSports()
                },
            )
        }
    }
}

@Composable
private fun FilterRow(
    selected: MatchFilter,
    isRefreshing: Boolean,
    onSelect: (MatchFilter) -> Unit,
    onRefresh: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        MatchFilter.entries.forEach { entry ->
            val active = entry == selected
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) IptvPalette.AccentRed else IptvPalette.CardWhite)
                    .clickable { onSelect(entry) }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(
                    entry.name,
                    color = if (active) Color.White else IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        if (isRefreshing) {
            CircularProgressIndicator(Modifier.size(20.dp), color = IptvPalette.AccentRed, strokeWidth = 2.dp)
        } else {
            IconButton(onClick = onRefresh, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Filled.Refresh, stringResource(R.string.fb_refresh), tint = IptvPalette.TextSecondary)
            }
        }
    }
}

/**
 * One-tap follow/unfollow per competition — the filter that keeps the list readable — plus a
 * leading "Show all" escape hatch. That one matters on the free key, where the feed carries so
 * little that following anything legitimately empties the screen; without a way to look behind the
 * filter, a correct empty state is indistinguishable from a broken feature.
 */
@Composable
private fun CompetitionChips(
    followed: Set<String>,
    onToggle: (String) -> Unit,
    showAll: Boolean,
    onToggleShowAll: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "show_all") {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (showAll) IptvPalette.AccentRed else IptvPalette.CardWhite)
                    .clickable { onToggleShowAll() }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    stringResource(R.string.fb_show_all),
                    color = if (showAll) Color.White else IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (showAll) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        }
        items(FOOTBALL_COMPETITIONS, key = { it.id }) { competition ->
            val active = competition.id in followed
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (active) IptvPalette.AccentGold.copy(alpha = 0.25f) else IptvPalette.CardWhite)
                    .clickable { onToggle(competition.id) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    competition.label,
                    color = if (active) IptvPalette.AccentGold else IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun EmptyState(reason: String, onRefresh: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Filled.SportsSoccer, null, tint = IptvPalette.TextSecondary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(reason, color = IptvPalette.TextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(12.dp))
        com.nourtube.app.iptv.IptvPrimaryButton(stringResource(R.string.fb_refresh), onClick = onRefresh)
    }
}

/**
 * One fixture: badges and names either side, and in the middle either the SCORE (when the match has
 * one) or the kick-off time. A live match gets a red pulse-free "LIVE 62'" line — deliberately not
 * animated, because a list of blinking badges is unreadable.
 */
@Composable
private fun MatchCard(match: FootballMatch, onClick: () -> Unit) {
    IptvFrostedCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TeamColumn(match.homeTeam, match.homeBadgeUrl, Modifier.weight(1f))
                CentrePanel(match)
                TeamColumn(match.awayTeam, match.awayBadgeUrl, Modifier.weight(1f))
            }
            if (match.league.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    match.league,
                    color = IptvPalette.TextSecondary,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (match.broadcaster.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.Center, Alignment.CenterVertically) {
                    Icon(Icons.Filled.Tv, null, tint = IptvPalette.TextSecondary, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(
                        match.broadcaster,
                        color = IptvPalette.TextSecondary,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** Score when there is one, kick-off time otherwise — never both, never a fake "0-0". */
@Composable
private fun CentrePanel(match: FootballMatch) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(IptvPalette.CardWhite)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(
                text = when {
                    match.hasScore ->
                        stringResource(R.string.fb_score, match.homeScore.toString(), match.awayScore.toString())
                    match.kickoffLabel().isNotBlank() -> match.kickoffLabel()
                    else -> stringResource(R.string.fb_vs)
                },
                color = if (match.hasScore) Color.White else IptvPalette.AccentGold,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
        }
        val badge = when (match.status) {
            MatchStatus.Live -> match.minute
                ?.let { stringResource(R.string.fb_live_minute, it.toString()) }
                ?: stringResource(R.string.fb_live)
            MatchStatus.HalfTime -> stringResource(R.string.fb_half_time)
            MatchStatus.Finished -> stringResource(R.string.fb_full_time)
            MatchStatus.Postponed -> stringResource(R.string.fb_postponed)
            MatchStatus.Scheduled -> null
        }
        if (badge != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                badge,
                color = if (match.status == MatchStatus.Live) IptvPalette.AccentRed else IptvPalette.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun TeamColumn(name: String, badgeUrl: String?, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (badgeUrl != null) {
            AsyncImage(model = badgeUrl, contentDescription = null, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(6.dp))
        }
        Text(
            name,
            color = Color.White,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * "Where do I watch this?" — the user's own channels, best guess first.
 *
 * When nothing scores, this says so rather than opening something arbitrary; guessing wrong here is
 * worse than admitting we don't know, because the user finds out by missing the match.
 */
@Composable
private fun ChannelPickerSheet(
    picker: FootballViewModel.ChannelPicker,
    onOpenChannel: (String, String) -> Unit,
    onBrowseSports: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
        Text(
            stringResource(R.string.fb_match_title, picker.match.homeTeam, picker.match.awayTeam),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            if (picker.suggestions.isEmpty()) {
                stringResource(R.string.fb_no_channel_match)
            } else {
                stringResource(R.string.fb_most_likely_on)
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))
        picker.suggestions.forEach { suggestion ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onOpenChannel(suggestion.streamId, suggestion.name) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Tv, null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(12.dp))
                Text(suggestion.name, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        com.nourtube.app.iptv.IptvPrimaryButton(
            stringResource(R.string.fb_browse_sports),
            onClick = onBrowseSports,
        )
    }
}

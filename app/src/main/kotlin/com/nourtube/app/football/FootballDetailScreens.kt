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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.nourtube.app.iptv.IptvFrostedCard
import com.nourtube.app.iptv.IptvPalette
import androidx.compose.ui.res.stringResource
import com.nourtube.app.R

/**
 * The match-detail and team panes (v1.11.11) — the FotMob-shaped screens the owner asked for.
 *
 * Rendered as panes *inside* the football screen rather than as global navigation destinations:
 * they are only ever reached from the match list, they carry their state in
 * [FootballDetailViewModel], and keeping them local means the whole feature needs no change to the
 * app's route table.
 *
 * **The part that is NourTube's and not FotMob's** is the "Watch on" block: the user's own IPTV
 * channels, ranked by how likely each is to be showing this match ([findMatchChannels]), tappable
 * to play straight away. A score app can tell you a match is on; only this one can open it.
 */

@Composable
fun MatchDetailPane(
    detail: MatchDetail,
    onBack: () -> Unit,
    onOpenChannel: (streamId: String, name: String) -> Unit,
    onBrowseSports: () -> Unit,
    onOpenTeam: (teamId: String, teamName: String, logoUrl: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val match = detail.match
    Column(modifier.fillMaxSize()) {
        DetailTopBar(title = match.league, onBack = onBack)

        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item { MatchHeaderCard(match, onOpenTeam) }

            // The channel block sits directly under the header, above every statistic: it is the
            // reason this screen exists in a TV app rather than a score app.
            item {
                WatchOnCard(
                    suggestions = detail.channels,
                    onOpenChannel = onOpenChannel,
                    onBrowseSports = onBrowseSports,
                )
            }

            item { MatchFactsCard(match) }

            if (detail.headToHead.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.fb_head_to_head)) }
                items(detail.headToHead.size) { index ->
                    val past = detail.headToHead[index]
                    PastMeetingRow(past)
                }
            }

            if (detail.standings.isNotEmpty()) {
                item { SectionTitle(match.league) }
                item {
                    StandingsTable(
                        rows = detail.standings,
                        highlightTeamIds = setOfNotNull(match.homeTeamId, match.awayTeamId),
                    )
                }
            } else if (detail.standingsNote != null) {
                // The API refused the table because of the plan, not because there is no table.
                // Saying so is the difference between a documented limit and an apparent bug.
                item { SectionTitle("Table") }
                item { PlanNoteCard(detail.standingsNote) }
            }

            if (detail.isLoading) {
                item {
                    Text(
                        stringResource(R.string.fb_loading_match),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

/** Big scoreline header: both badges (tappable through to the team page), score or kick-off. */
@Composable
private fun MatchHeaderCard(
    match: FootballMatch,
    onOpenTeam: (teamId: String, teamName: String, logoUrl: String?) -> Unit,
) {
    IptvFrostedCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TeamColumn(
                name = match.homeTeam,
                logoUrl = match.homeBadgeUrl,
                modifier = Modifier.weight(1f),
                onClick = match.homeTeamId?.let { id ->
                    { onOpenTeam(id, match.homeTeam, match.homeBadgeUrl) }
                },
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
                Text(
                    text = matchCardLabel(match, match.kickoffLabel()),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                val statusLabel = when (match.status) {
                    MatchStatus.Live -> match.minute?.let { "$it'" } ?: stringResource(R.string.fb_live)
                    MatchStatus.HalfTime -> stringResource(R.string.fb_ht)
                    MatchStatus.Finished -> stringResource(R.string.fb_ft)
                    MatchStatus.Postponed -> stringResource(R.string.fb_postponed_short)
                    MatchStatus.Scheduled -> ""
                }
                if (statusLabel.isNotBlank()) {
                    Text(
                        statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (match.status == MatchStatus.Live || match.status == MatchStatus.HalfTime) {
                            IptvPalette.AccentRed
                        } else {
                            Color.White.copy(alpha = 0.7f)
                        },
                    )
                }
            }
            TeamColumn(
                name = match.awayTeam,
                logoUrl = match.awayBadgeUrl,
                modifier = Modifier.weight(1f),
                onClick = match.awayTeamId?.let { id ->
                    { onOpenTeam(id, match.awayTeam, match.awayBadgeUrl) }
                },
            )
        }
    }
}

@Composable
private fun TeamColumn(
    name: String,
    logoUrl: String?,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)?,
) {
    Column(
        modifier = modifier.then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        TeamBadge(logoUrl, size = 48)
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TeamBadge(logoUrl: String?, size: Int) {
    if (logoUrl.isNullOrBlank()) {
        Box(
            Modifier.size(size.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Tv, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size((size / 2).dp))
        }
    } else {
        AsyncImage(model = logoUrl, contentDescription = null, modifier = Modifier.size(size.dp))
    }
}

/**
 * "Watch on" — the user's own channels, ranked.
 *
 * An empty list is stated plainly and offered a way forward (browse the Sports category) rather
 * than opening an arbitrary channel: guessing wrong here costs the user the start of the match.
 */
@Composable
private fun WatchOnCard(
    suggestions: List<ChannelSuggestion>,
    onOpenChannel: (String, String) -> Unit,
    onBrowseSports: () -> Unit,
) {
    IptvFrostedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.fb_watch_on_channels),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = IptvPalette.AccentGold,
            )
            if (suggestions.isEmpty()) {
                Text(
                    stringResource(R.string.fb_no_channel_match_short),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.7f),
                )
                Text(
                    stringResource(R.string.fb_browse_sports_short),
                    style = MaterialTheme.typography.labelLarge,
                    color = IptvPalette.AccentRed,
                    modifier = Modifier.clickable(onClick = onBrowseSports).padding(vertical = 4.dp),
                )
            } else {
                suggestions.forEach { suggestion ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenChannel(suggestion.streamId, suggestion.name) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Filled.Tv, null, tint = IptvPalette.AccentRed, modifier = Modifier.size(20.dp))
                        Text(
                            suggestion.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Kick-off, competition + round, and venue — the FotMob "facts" block. */
@Composable
private fun MatchFactsCard(match: FootballMatch) {
    val facts = buildList {
        match.kickoffUtc?.let {
            add(
                java.time.format.DateTimeFormatter
                    .ofPattern("EEE, d MMM yyyy, HH:mm")
                    .format(it.atZone(java.time.ZoneId.systemDefault())),
            )
        }
        val competition = listOf(match.league, match.round).filter { it.isNotBlank() }.joinToString(" · ")
        if (competition.isNotBlank()) add(competition)
        if (match.venue.isNotBlank()) add(match.venue)
    }
    if (facts.isEmpty()) return
    IptvFrostedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            facts.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.85f))
            }
        }
    }
}

@Composable
private fun PastMeetingRow(match: FootballMatch) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            match.homeTeam,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "  ${match.homeScore ?: "-"} - ${match.awayScore ?: "-"}  ",
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = IptvPalette.AccentGold,
        )
        Text(
            match.awayTeam,
            style = MaterialTheme.typography.bodySmall,
            color = Color.White,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The league table, with the teams in the current match highlighted. */
@Composable
private fun StandingsTable(rows: List<StandingRow>, highlightTeamIds: Set<String>) {
    IptvFrostedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(10.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("#", Modifier.width(24.dp), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                Text(
                    stringResource(R.string.fb_col_team),
                    Modifier.weight(1f),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 11.sp,
                )
                listOf("Pl", "GD", "Pts").forEach {
                    Text(
                        it,
                        Modifier.width(30.dp),
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        textAlign = TextAlign.End,
                    )
                }
            }
            rows.forEach { row ->
                val highlighted = row.teamId in highlightTeamIds
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            if (highlighted) IptvPalette.AccentGold.copy(alpha = 0.15f) else Color.Transparent,
                            RoundedCornerShape(6.dp),
                        )
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${row.rank}",
                        Modifier.width(24.dp),
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp,
                    )
                    Text(
                        row.teamName,
                        Modifier.weight(1f),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    listOf(
                        row.played.toString(),
                        (if (row.goalDifference > 0) "+" else "") + row.goalDifference,
                        row.points.toString(),
                    ).forEach {
                        Text(
                            it,
                            Modifier.width(30.dp),
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 12.sp,
                            textAlign = TextAlign.End,
                        )
                    }
                }
            }
        }
    }
}

// ---- team pane ---------------------------------------------------------------------------------

@Composable
fun TeamDetailPane(
    detail: TeamDetail,
    isFollowed: Boolean,
    onBack: () -> Unit,
    onToggleFollow: () -> Unit,
    onOpenMatch: (FootballMatch) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize()) {
        DetailTopBar(
            title = detail.teamName,
            onBack = onBack,
            action = {
                IconButton(onClick = onToggleFollow) {
                    Icon(
                        if (isFollowed) Icons.Filled.Star else Icons.Filled.StarBorder,
                        contentDescription = stringResource(
                            if (isFollowed) R.string.fb_unfollow else R.string.fb_follow,
                        ),
                        tint = IptvPalette.AccentGold,
                    )
                }
            },
        )

        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item {
                IptvFrostedCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        TeamBadge(detail.logoUrl, size = 56)
                        Column {
                            Text(
                                detail.teamName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            val form = teamForm(detail.teamId, detail.recentMatches)
                            if (form.isNotEmpty()) {
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    // Newest first, matching how the results list below reads.
                                    form.forEach { result ->
                                        Box(
                                            Modifier
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when (result) {
                                                        'W' -> Color(0xFF2E7D32)
                                                        'L' -> Color(0xFFB3261E)
                                                        else -> Color(0xFF5F6368)
                                                    },
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                result.toString(),
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (detail.nextMatches.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.fb_next_match)) }
                items(detail.nextMatches.size) { index ->
                    val match = detail.nextMatches[index]
                    TeamFixtureRow(match, onClick = { onOpenMatch(match) })
                }
            }

            if (detail.recentMatches.isNotEmpty()) {
                item { SectionTitle(stringResource(R.string.fb_last_matches)) }
                items(detail.recentMatches.size) { index ->
                    val match = detail.recentMatches[index]
                    TeamFixtureRow(match, onClick = { onOpenMatch(match) })
                }
            }

            if (detail.standings.isNotEmpty()) {
                item { SectionTitle("Table") }
                item { StandingsTable(detail.standings, highlightTeamIds = setOf(detail.teamId)) }
            }

            if (detail.planNote != null &&
                detail.standings.isEmpty() &&
                detail.recentMatches.isEmpty() &&
                detail.nextMatches.isEmpty()
            ) {
                item { PlanNoteCard(detail.planNote) }
            }

            if (detail.isLoading) {
                item {
                    Text(
                        stringResource(R.string.fb_loading_team),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun TeamFixtureRow(match: FootballMatch, onClick: () -> Unit) {
    IptvFrostedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${match.homeTeam} — ${match.awayTeam}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    match.league,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                matchCardLabel(match, match.kickoffLabel()),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = IptvPalette.AccentGold,
            )
        }
    }
}

// ---- shared bits -------------------------------------------------------------------------------

@Composable
private fun DetailTopBar(title: String, onBack: () -> Unit, action: @Composable (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.fb_back),
                tint = Color.White,
            )
        }
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        action?.invoke()
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = IptvPalette.AccentGold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
    )
}

/**
 * States a plan restriction in the user's terms.
 *
 * The API reports these with **HTTP 200** and an empty result set, so without this the section just
 * renders blank and reads as a broken feature. The free plan genuinely covers the match list, the
 * scores and head-to-head; it is tables and per-team season history that stop.
 */
@Composable
private fun PlanNoteCard(note: String) {
    IptvFrostedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                stringResource(R.string.fb_not_on_free_plan),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = IptvPalette.AccentGold,
            )
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.75f),
            )
            Text(
                stringResource(R.string.fb_free_plan_note),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.55f),
            )
        }
    }
}

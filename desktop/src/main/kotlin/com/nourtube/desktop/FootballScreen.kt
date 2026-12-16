package com.nourtube.desktop

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nourtube.app.core.common.AppError
import com.nourtube.app.football.ChannelSuggestion
import com.nourtube.app.football.FootballMatch
import com.nourtube.app.football.MatchStatus
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Football fixtures, and — the part that earns the screen — **which Live TV channel is showing it**.
 *
 * The owner's verdict on the phone's version was that the channel picker is the real value: knowing
 * a match is on is easy, finding the channel among hundreds is not. That matcher is the phone's
 * `findMatchChannels`, and it works here because the desktop carries the same Xtream channel list.
 */
@Composable
fun FootballScreen(state: NourTubeState, onPlayChannel: () -> Unit) {
    val football = remember(state.apiFootballKey) { DesktopFootball { state.apiFootballKey } }
    var dayOffset by remember { mutableStateOf(0) }
    var matches by remember { mutableStateOf<List<FootballMatch>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<AppError?>(null) }
    var selected by remember { mutableStateOf<FootballMatch?>(null) }
    var suggestions by remember { mutableStateOf<List<ChannelSuggestion>>(emptyList()) }
    var channels by remember { mutableStateOf<List<IptvChannel>>(emptyList()) }

    // The channel list the matcher works against. Fetched once: it is the same list Live TV shows,
    // and matching happens locally, so this costs one request rather than one per match.
    LaunchedEffect(state.credentials) {
        val creds = state.credentials ?: return@LaunchedEffect
        val cats = XtreamClient.liveCategories(creds).valueOrNull().orEmpty()
        val sports = cats.filter { it.name.contains("sport", ignoreCase = true) }.ifEmpty { cats }
        channels = sports.take(SPORTS_CATEGORIES_SCANNED)
            .flatMap { XtreamClient.liveChannels(creds, it.id).valueOrNull().orEmpty() }
    }

    LaunchedEffect(dayOffset, state.apiFootballKey) {
        loading = true
        failure = null
        selected = null
        when (val result = football.fixturesOn(LocalDate.now().plusDays(dayOffset.toLong()))) {
            is com.nourtube.app.core.common.AppResult.Success -> matches = result.value
            is com.nourtube.app.core.common.AppResult.Failure -> {
                matches = emptyList()
                failure = result.error
            }
        }
        loading = false
    }

    Column(Modifier.fillMaxSize()) {
        Text("Football", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(bottom = 8.dp))
        Text(
            when (football.provider) {
                DesktopFootballProvider.ApiFootball -> "API-Football (key set in Settings)"
                DesktopFootballProvider.SportsDb -> "TheSportsDB free data — add an API-Football key in Settings for more"
            },
            style = MaterialTheme.typography.labelSmall,
            color = NourColors.TextDim,
            modifier = Modifier.padding(bottom = 8.dp),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
            (-1..3).forEach { offset ->
                FilterChip(
                    selected = dayOffset == offset,
                    onClick = { dayOffset = offset },
                    label = { Text(dayLabel(offset)) },
                )
            }
        }

        failure?.let { FailureNote(it) }

        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when {
                    loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
                    matches.isEmpty() && failure == null -> Text(
                        "No matches listed for this day.",
                        color = NourColors.TextDim,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(matches, key = { it.id }) { match ->
                            MatchRow(
                                match = match,
                                selected = selected?.id == match.id,
                                onClick = {
                                    selected = match
                                    suggestions = suggestChannelsFor(match, channels)
                                },
                            )
                        }
                    }
                }
            }

            val current = selected
            if (current != null) {
                Column(Modifier.width(320.dp).padding(start = 14.dp)) {
                    Text("Where to watch", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "${current.homeTeam} v ${current.awayTeam}",
                        style = MaterialTheme.typography.labelSmall,
                        color = NourColors.TextDim,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    when {
                        channels.isEmpty() -> Text(
                            "Sign in to Nour TV to match this to a channel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NourColors.TextDim,
                        )
                        suggestions.isEmpty() -> Text(
                            // The matcher returning nothing is reported as nothing, rather than
                            // opening an arbitrary channel and pretending it is the right one.
                            "No channel matched this match. Browse the Sports categories in Live TV.",
                            style = MaterialTheme.typography.bodySmall,
                            color = NourColors.TextDim,
                        )
                        else -> LazyColumn {
                            items(suggestions, key = { it.streamId }) { suggestion ->
                                TextButton(onClick = {
                                    state.play(suggestion.streamId, suggestion.name)
                                    onPlayChannel()
                                }) {
                                    Text(suggestion.name, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MatchRow(match: FootballMatch, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) NourColors.SurfaceVariant else NourColors.Surface,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "${match.homeTeam}  v  ${match.awayTeam}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(match.league, style = MaterialTheme.typography.labelSmall, color = NourColors.TextDim)
            }
            Text(scoreOrKickoff(match), style = MaterialTheme.typography.bodySmall, color = NourColors.Gold)
        }
    }
}

/** The score when there is one, otherwise the local kick-off time. */
fun scoreOrKickoff(match: FootballMatch): String {
    val home = match.homeScore
    val away = match.awayScore
    if (home != null && away != null) {
        val suffix = match.minute?.takeIf { match.status == MatchStatus.Live }?.let { "  $it'" } ?: ""
        return "$home – $away$suffix"
    }
    val kickoff = match.kickoffUtc ?: return "—"
    return KICKOFF_FORMAT.format(kickoff.atZone(ZoneId.systemDefault()))
}

private val KICKOFF_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/** "Today", "Tomorrow", or a weekday — a date row is easier to scan than five ISO dates. */
fun dayLabel(offset: Int): String = when (offset) {
    -1 -> "Yesterday"
    0 -> "Today"
    1 -> "Tomorrow"
    else -> LocalDate.now().plusDays(offset.toLong()).dayOfWeek
        .getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
}

/**
 * How many Live TV categories are scanned for candidate channels.
 *
 * Sports categories first; if a portal names none of them "sport", every category is a candidate
 * and this cap keeps that from becoming a hundred requests on opening a football screen.
 */
private const val SPORTS_CATEGORIES_SCANNED = 4
